package app.rigremote.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import app.rigremote.protocol.Uuids
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Real BLE transport on android.bluetooth.
 *
 * Android allows only one outstanding GATT operation at a time, so every operation goes through
 * [opMutex] and waits for its callback (with a timeout) before the next one starts.
 * Permission checks happen in the UI before anything here is called.
 */
@SuppressLint("MissingPermission")
class AndroidBleTransport(private val context: Context) : RigTransport {
    override val isMock = false
    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 256)
    override val events: SharedFlow<TransportEvent> = _events

    private val manager = context.getSystemService(BluetoothManager::class.java)
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private val opMutex = Mutex()

    private var connectWaiter: CompletableDeferred<Boolean>? = null
    private var servicesWaiter: CompletableDeferred<Boolean>? = null
    private var opWaiter: CompletableDeferred<Pair<Int, ByteArray?>>? = null
    @Volatile private var userDisconnect = false

    private fun log(t: String) { _events.tryEmit(TransportEvent.Log(t)) }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connectWaiter?.complete(true)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectWaiter?.complete(false)
                servicesWaiter?.complete(false)
                opWaiter?.complete(-1 to null)
                if (gatt === g) {
                    g.close(); gatt = null; writeChar = null
                    _events.tryEmit(TransportEvent.Disconnected(if (userDisconnect) "user" else "link lost (status $status)"))
                } else g.close()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            servicesWaiter?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Deprecated("pre-33")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            opWaiter?.complete(status to c.value)
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            opWaiter?.complete(status to value)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            opWaiter?.complete(status to null)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            opWaiter?.complete(status to null)
        }

        @Deprecated("pre-33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) {
                @Suppress("DEPRECATION")
                c.value?.let { _events.tryEmit(TransportEvent.Notification(it.copyOf())) }
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            _events.tryEmit(TransportEvent.Notification(value.copyOf()))
        }
    }

    override suspend fun connect(address: String): DeviceInfo {
        userDisconnect = false
        disconnectInternal()
        val adapter = manager?.adapter ?: error("Bluetooth not available")
        if (!adapter.isEnabled) error("Bluetooth is off")
        val device: BluetoothDevice = adapter.getRemoteDevice(address)

        var attempt = 0
        while (true) {
            attempt++
            val waiter = CompletableDeferred<Boolean>().also { connectWaiter = it }
            val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            gatt = g
            val ok = runCatching { withTimeout(12_000) { waiter.await() } }.getOrDefault(false)
            if (ok) break
            g.close(); if (gatt === g) gatt = null
            // Status 133 and similar transient failures often succeed on a quick second try.
            if (attempt >= 2) error("Could not connect")
            log("connect attempt $attempt failed, retrying")
        }
        val g = gatt ?: error("Disconnected")
        // From here the link is up: if setup fails, drop it so the rig isn't left tied to a half-open
        // connection (a connected rig stops advertising, so nothing could find it again).
        try {
            return setUp(g)
        } catch (e: Exception) {
            if (gatt === g) disconnectInternal()
            throw e
        }
    }

    private suspend fun setUp(g: BluetoothGatt): DeviceInfo {
        g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)

        val sw = CompletableDeferred<Boolean>().also { servicesWaiter = it }
        if (!g.discoverServices()) error("discoverServices refused")
        // withTimeoutOrNull, not withTimeout: a timeout must be an ordinary failure, not a cancellation.
        val found = withTimeoutOrNull(10_000) { sw.await() }
            ?: error("The rig didn't list its services in time")
        if (!found) error("Service discovery failed")

        val svc = g.getService(Uuids.COMMAND_SERVICE) ?: error("Not a Switch 2: service FEE7 missing")
        writeChar = svc.getCharacteristic(Uuids.COMMAND_WRITE) ?: error("FEC1 missing")
        val notify = svc.getCharacteristic(Uuids.COMMAND_NOTIFY) ?: error("FEC2 missing")
        enableNotify(g, notify)
        log("notifications enabled on FEC2")

        val di = g.getService(Uuids.DEVICE_INFO_SERVICE)
        suspend fun str(u: UUID): String? = di?.getCharacteristic(u)?.let { c ->
            readChar(g, c)?.let { String(it, Charsets.UTF_8).filter { ch -> !ch.isISOControl() }.trim() }
        }
        return DeviceInfo(
            model = str(Uuids.MODEL), serial = str(Uuids.SERIAL), hardwareRev = str(Uuids.HW_REV),
            softwareRev = str(Uuids.SW_REV), manufacturer = str(Uuids.MANUFACTURER),
        )
    }

    private suspend fun enableNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic) = opMutex.withLock {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(Uuids.CCCD) ?: return@withLock
        val w = CompletableDeferred<Pair<Int, ByteArray?>>().also { opWaiter = it }
        val started = if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            g.writeDescriptor(d)
        }
        if (started) runCatching { withTimeout(5_000) { w.await() } }
    }

    private suspend fun readChar(g: BluetoothGatt, c: BluetoothGattCharacteristic): ByteArray? = opMutex.withLock {
        val w = CompletableDeferred<Pair<Int, ByteArray?>>().also { opWaiter = it }
        if (!g.readCharacteristic(c)) return@withLock null
        runCatching { withTimeout(3_000) { w.await() } }.getOrNull()
            ?.takeIf { it.first == BluetoothGatt.GATT_SUCCESS }?.second
    }

    override suspend fun write(bytes: ByteArray): Boolean = opMutex.withLock {
        val g = gatt ?: return@withLock false
        val c = writeChar ?: return@withLock false
        val w = CompletableDeferred<Pair<Int, ByteArray?>>().also { opWaiter = it }
        val type = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val started = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, bytes, type) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            c.writeType = type
            @Suppress("DEPRECATION")
            c.value = bytes
            @Suppress("DEPRECATION")
            g.writeCharacteristic(c)
        }
        if (!started) return@withLock false
        // Android reports write-without-response once the packet is queued; that gives us flow control.
        runCatching { withTimeout(2_000) { w.await() } }.getOrNull()?.first == BluetoothGatt.GATT_SUCCESS
    }

    override suspend fun readBatteryService(): Int? {
        val g = gatt ?: return null
        val c = g.getService(Uuids.BATTERY_SERVICE)?.getCharacteristic(Uuids.BATTERY_LEVEL) ?: return null
        return readChar(g, c)?.firstOrNull()?.toInt()?.and(0xFF)
    }

    override suspend fun disconnect() {
        userDisconnect = true
        disconnectInternal()
    }

    private fun disconnectInternal() {
        gatt?.let { g ->
            g.disconnect()
            g.close()
            if (userDisconnect) _events.tryEmit(TransportEvent.Disconnected("user"))
        }
        gatt = null; writeChar = null
    }

    override fun scan(): Flow<FoundDevice> = callbackFlow {
        val scanner = manager?.adapter?.bluetoothLeScanner
        if (scanner == null) { close(IllegalStateException("Bluetooth is off")); return@callbackFlow }
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                trySend(FoundDevice(result.device.address, result.scanRecord?.deviceName ?: result.device.name, result.rssi))
            }
            override fun onScanFailed(errorCode: Int) { close(IllegalStateException("Scan failed ($errorCode)")) }
        }
        val filters = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(Uuids.COMMAND_SERVICE)).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(filters, settings, cb)
        awaitClose { runCatching { scanner.stopScan(cb) } }
    }
}
