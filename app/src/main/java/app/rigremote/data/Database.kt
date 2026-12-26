package app.rigremote.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "heat_cycles")
data class HeatCycle(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceAddress: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val presetSlot: Int,
    /** Target temperature in °F at the start of the cycle (preset + any offset). */
    val targetTempF: Int,
    val batteryStart: Int,
    val batteryEnd: Int? = null,
    /** True if charging was seen at any point during the cycle. */
    val charging: Boolean = false,
    /** True when the cycle ended normally while we were connected. */
    val complete: Boolean = false,
    /** True if the temperature was changed live during the cycle. */
    val liveAdjusted: Boolean = false,
)

@Entity(tableName = "library_presets")
data class LibraryPreset(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val tempF: Int,
    val tempC: Int,
    val holdSeconds: Int,
    val profileId: Int,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Names for the device's 5 preset slots. The rig itself has no name field. */
@Entity(tableName = "slot_names", primaryKeys = ["deviceAddress", "slot"])
data class SlotName(val deviceAddress: String, val slot: Int, val name: String)

@Dao
interface CycleDao {
    @Insert suspend fun insert(c: HeatCycle): Long
    @Query("SELECT * FROM heat_cycles WHERE id = :id") suspend fun get(id: Long): HeatCycle?
    @Query("UPDATE heat_cycles SET endedAt = :endedAt, batteryEnd = :batteryEnd, complete = :complete, charging = :charging, liveAdjusted = :liveAdjusted WHERE id = :id")
    suspend fun finish(id: Long, endedAt: Long, batteryEnd: Int?, complete: Boolean, charging: Boolean, liveAdjusted: Boolean)
    @Query("UPDATE heat_cycles SET batteryEnd = :batteryEnd WHERE id = :id") suspend fun updateBatteryEnd(id: Long, batteryEnd: Int)
    @Query("UPDATE heat_cycles SET charging = 1 WHERE id = :id") suspend fun markCharging(id: Long)
    @Query("UPDATE heat_cycles SET liveAdjusted = 1 WHERE id = :id") suspend fun markAdjusted(id: Long)
    @Query("UPDATE heat_cycles SET endedAt = :now WHERE endedAt IS NULL AND startedAt < :olderThan")
    suspend fun abandonStale(now: Long, olderThan: Long)
    @Query("SELECT * FROM heat_cycles ORDER BY startedAt DESC LIMIT 500") fun recent(): Flow<List<HeatCycle>>
    @Query("SELECT * FROM heat_cycles WHERE complete = 1 AND charging = 0 AND batteryEnd IS NOT NULL ORDER BY startedAt DESC LIMIT 1000")
    fun usable(): Flow<List<HeatCycle>>
    @Query("DELETE FROM heat_cycles") suspend fun clear()
    @Query("DELETE FROM heat_cycles WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT * FROM heat_cycles ORDER BY startedAt") suspend fun all(): List<HeatCycle>
    @Insert suspend fun insertAll(c: List<HeatCycle>)
}

@Dao
interface PresetDao {
    @Query("SELECT * FROM library_presets ORDER BY name COLLATE NOCASE") fun library(): Flow<List<LibraryPreset>>
    @Upsert suspend fun upsert(p: LibraryPreset): Long
    @Query("DELETE FROM library_presets WHERE id = :id") suspend fun delete(id: Long)

    @Query("SELECT * FROM slot_names WHERE deviceAddress = :address") fun slotNames(address: String): Flow<List<SlotName>>
    @Upsert suspend fun setSlotName(n: SlotName)

    @Query("SELECT * FROM library_presets") suspend fun allLibrary(): List<LibraryPreset>
    @Query("SELECT * FROM slot_names") suspend fun allSlotNames(): List<SlotName>
    @Insert suspend fun insertLibrary(p: List<LibraryPreset>): List<Long>
    @Upsert suspend fun upsertSlotNames(n: List<SlotName>)
    @Query("DELETE FROM library_presets") suspend fun clearLibrary()
    @Query("DELETE FROM slot_names") suspend fun clearSlotNames()
}

@Database(entities = [HeatCycle::class, LibraryPreset::class, SlotName::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cycles(): CycleDao
    abstract fun presets(): PresetDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "rigremote.db").build()
    }
}
