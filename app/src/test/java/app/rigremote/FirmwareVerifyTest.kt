package app.rigremote

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rigremote.firmware.FirmwareManager
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest

/** Nothing reaches the rig as firmware unless it matches the server's checksum and looks like an image. */
@RunWith(AndroidJUnit4::class)
class FirmwareVerifyTest {
    private val image = ByteArray(190_000) { (it * 7 % 253).toByte() }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private var body: ByteArray = image
    private lateinit var server: HttpServer
    private val app get() = ApplicationProvider.getApplicationContext<RigApp>()
    private val url get() = "http://127.0.0.1:${server.address.port}/fw/image.bin"

    @Before fun start() {
        File(app.cacheDir, "fw-image.bin").delete()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/fw/") { ex -> ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) } }
        server.start()
    }

    @After fun stop() = server.stop(0)

    private fun download(expected: String?): ByteArray = runBlocking { app.firmware.download(url, expected) }

    private fun assertRefused(expected: String?) {
        try { download(expected); fail("should have been refused") } catch (e: IllegalStateException) { assertNotNull(e.message) }
    }

    @Test fun goodImageIsAccepted() {
        assertArrayEquals(image, download(sha(image)))
        // The saved copy is checked again on the next use, and still passes.
        assertArrayEquals(image, download(sha(image)))
    }

    @Test fun noChecksumMeansNoInstall() {
        assertRefused(null)
        assertRefused("not-a-checksum")
    }

    @Test fun wrongChecksumIsRefused() = assertRefused("0".repeat(64))

    @Test fun aWifiSignInPageIsRefusedEvenIfItsChecksumIsListed() {
        val page = ("<!DOCTYPE html><html><body>Sign in to Cafe Wi-Fi</body></html>" + " ".repeat(40_000)).toByteArray()
        body = page
        assertRefused(sha(page))
    }

    @Test fun tooSmallIsRefused() {
        body = ByteArray(500) { 1 }
        assertRefused(sha(body))
    }

    @Test fun aTamperedSavedCopyIsDownloadedAgain() {
        download(sha(image))
        File(app.cacheDir, "fw-image.bin").writeBytes(ByteArray(190_000) { 9 })
        assertArrayEquals(image, download(sha(image)))
    }

    @Test fun rejectReasonDirectly() {
        assertNull(FirmwareManager.rejectReason(image, sha(image)))
        assertTrue(FirmwareManager.rejectReason(image, null)!!.contains("checksum"))
    }
}
