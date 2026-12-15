package app.rigremote

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rigremote.data.AppDatabase
import app.rigremote.data.HeatCycle
import app.rigremote.device.CycleTracker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A cycle left open when the app was killed must not show "In progress" forever. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class OrphanCycleTest {
    @Test fun startupClosesEveryOpenCycleHoweverRecent() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val now = 10_000_000L
        // Killed one minute into a cycle, reopened right away.
        db.cycles().insert(HeatCycle(deviceAddress = "AA", startedAt = now - 60_000, presetSlot = 1, targetTempF = 500, batteryStart = 80))
        // An older orphan, and a finished cycle that must be left alone.
        db.cycles().insert(HeatCycle(deviceAddress = "AA", startedAt = now - 3_600_000, presetSlot = 1, targetTempF = 500, batteryStart = 90))
        db.cycles().insert(HeatCycle(deviceAddress = "AA", startedAt = now - 7_200_000, endedAt = now - 7_150_000,
            presetSlot = 1, targetTempF = 500, batteryStart = 95, batteryEnd = 93, complete = true))

        CycleTracker.closeOrphans(db.cycles(), now)

        val all = db.cycles().all()
        assertEquals("nothing left open", 0, all.count { it.endedAt == null })
        all.filter { it.batteryEnd == null }.forEach { assertFalse("orphans never count", it.complete) }
        val finished = all.single { it.complete }
        assertEquals(now - 7_150_000, finished.endedAt)
        db.close()
    }
}
