package app.rigremote

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rigremote.data.AppDatabase
import app.rigremote.data.Backup
import app.rigremote.data.ChargeEstimator
import app.rigremote.data.HeatCycle
import app.rigremote.data.LibraryPreset
import app.rigremote.data.SettingsStore
import app.rigremote.data.SlotName
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Export on one "phone", restore on a fresh one: everything comes back, the token doesn't travel. */
@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun memDb() = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()

    @Test fun roundTrip() = runBlocking {
        val settings = SettingsStore(ctx)
        val a = memDb()
        a.presets().upsert(LibraryPreset(name = "Low & slow", tempF = 480, tempC = 249, holdSeconds = 45, profileId = 0xA1))
        a.presets().setSlotName(SlotName("AA:BB", 2, "Flavor"))
        a.cycles().insert(HeatCycle(deviceAddress = "AA:BB", startedAt = 1000, endedAt = 61_000, presetSlot = 2, targetTempF = 500, batteryStart = 80, batteryEnd = 77, complete = true))
        settings.setVibrateOnTap(false)
        settings.learnChargeRates(ChargeEstimator.Rates(1.5, 0.6))
        settings.setGithubToken("secret-token")

        val json = Backup(a, settings).export()
        assertFalse("token must not be in a backup", json.contains("secret-token"))

        // A fresh phone.
        val b = memDb()
        settings.setVibrateOnTap(true)
        settings.setChargeRates(ChargeEstimator.Rates())
        val backup = Backup(b, settings)
        assertEquals(Backup.Summary(1, 1, 1), backup.summarize(json))
        backup.restore(json)

        val lib = b.presets().allLibrary()
        assertEquals("Low & slow", lib.single().name)
        assertEquals(45, lib.single().holdSeconds)
        assertEquals("Flavor", b.presets().allSlotNames().single().name)
        assertEquals(77, b.cycles().all().single().batteryEnd)
        val s = settings.current()
        assertFalse(s.vibrateOnTap)
        assertEquals(1.5, s.chargeRates.low!!, 1e-9)
        settings.setGithubToken(null)
        a.close(); b.close()
    }

    /** Restore replaces this phone's preset names too, like the library and history: no leftovers. */
    @Test fun restoreReplacesNames() = runBlocking {
        val settings = SettingsStore(ctx)
        val old = memDb()
        old.presets().setSlotName(SlotName("AA:BB", 1, "Backed up"))
        val json = Backup(old, settings).export()

        val phone = memDb()
        phone.presets().setSlotName(SlotName("AA:BB", 1, "Renamed later"))
        phone.presets().setSlotName(SlotName("AA:BB", 4, "Only on this phone"))
        Backup(phone, settings).restore(json)

        val names = phone.presets().allSlotNames()
        assertEquals(listOf("Backed up"), names.map { it.name })
        old.close(); phone.close()
    }

    @Test fun rejectsOtherFiles() {
        val b = Backup(memDb(), SettingsStore(ctx))
        val e = runCatching { b.summarize("""{"hello":1}""") }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
    }
}
