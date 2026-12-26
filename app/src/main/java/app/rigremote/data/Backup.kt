package app.rigremote.data

import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything worth keeping when moving to a new phone or reinstalling: the preset library,
 * preset names, the heat-cycle log (which drives the battery estimates), learned charging speed
 * and the app's preferences. Written as plain JSON so a backup can live anywhere, such as Google
 * Drive through the system file picker.
 *
 * Not included: the GitHub token (a secret) and debug-only switches.
 */
class Backup(private val db: AppDatabase, private val settings: SettingsStore) {

    data class Summary(val presets: Int, val names: Int, val cycles: Int)

    suspend fun export(): String {
        val s = settings.current()
        val root = JSONObject()
            .put("format", "rigremote-backup")
            .put("version", 1)
            .put("createdAt", System.currentTimeMillis())
        root.put("library", JSONArray(db.presets().allLibrary().map {
            JSONObject().put("name", it.name).put("tempF", it.tempF).put("tempC", it.tempC)
                .put("hold", it.holdSeconds).put("profile", it.profileId).put("createdAt", it.createdAt)
                .apply { s.favorites.indexOf(it.id).takeIf { i -> i >= 0 }?.let { i -> put("favorite", i) } }
        }))
        root.put("slotNames", JSONArray(db.presets().allSlotNames().map {
            JSONObject().put("device", it.deviceAddress).put("slot", it.slot).put("name", it.name)
        }))
        root.put("cycles", JSONArray(db.cycles().all().map {
            JSONObject().put("device", it.deviceAddress).put("startedAt", it.startedAt).putOpt("endedAt", it.endedAt)
                .put("slot", it.presetSlot).put("tempF", it.targetTempF).put("batteryStart", it.batteryStart)
                .putOpt("batteryEnd", it.batteryEnd).put("charging", it.charging).put("complete", it.complete)
                .put("liveAdjusted", it.liveAdjusted)
        }))
        root.put("settings", JSONObject()
            .putOpt("lastAddress", s.lastAddress).putOpt("lastName", s.lastName)
            .put("autoReconnect", s.autoReconnect)
            .put("firmwareAutoCheck", s.firmwareAutoCheck)
            .put("vibrateOnTap", s.vibrateOnTap).put("vibrateOnCharger", s.vibrateOnCharger)
            .put("autoInstallUpdates", s.autoInstallUpdates)
            .put("showLeaderboard", s.showLeaderboard).put("joinLeaderboard", s.joinLeaderboard)
            .put("showGlobe", s.showGlobe).put("joinGlobe", s.joinGlobe)
            .putOpt("communityName", s.communityName)
            .put("autoCloudBackup", s.autoCloudBackup)
            .put("alertVibrate", s.alertVibrate).put("alertSound", s.alertSound)
            .put("sessionNotification", s.sessionNotification)
            .putOpt("chargeRateLow", s.chargeRates.low).putOpt("chargeRateHigh", s.chargeRates.high))
        return root.toString(2)
    }

    /** Peeks at a backup without changing anything. */
    fun summarize(json: String): Summary {
        val root = parse(json)
        return Summary(
            root.optJSONArray("library")?.length() ?: 0,
            root.optJSONArray("slotNames")?.length() ?: 0,
            root.optJSONArray("cycles")?.length() ?: 0,
        )
    }

    /** Replaces this phone's library, names and history with the backup's, and applies its preferences. */
    suspend fun restore(json: String): Summary {
        val root = parse(json)
        val libraryJson = root.optJSONArray("library").objects()
        val library = libraryJson.map {
            LibraryPreset(
                name = it.getString("name"), tempF = it.getInt("tempF"), tempC = it.getInt("tempC"),
                holdSeconds = it.getInt("hold"), profileId = it.getInt("profile"),
                createdAt = it.optLong("createdAt", System.currentTimeMillis()),
            )
        }
        val names = root.optJSONArray("slotNames").objects().map {
            SlotName(it.getString("device"), it.getInt("slot"), it.getString("name"))
        }
        val cycles = root.optJSONArray("cycles").objects().map {
            HeatCycle(
                deviceAddress = it.getString("device"), startedAt = it.getLong("startedAt"),
                endedAt = it.optLongOrNull("endedAt"), presetSlot = it.getInt("slot"), targetTempF = it.getInt("tempF"),
                batteryStart = it.getInt("batteryStart"), batteryEnd = it.optIntOrNull("batteryEnd"),
                charging = it.optBoolean("charging"), complete = it.optBoolean("complete"),
                liveAdjusted = it.optBoolean("liveAdjusted"),
            )
        }
        var favs: List<Long> = emptyList()
        db.withTransaction {
            db.presets().clearLibrary()
            val ids = db.presets().insertLibrary(library)
            // Favourites are kept by position in the backup, since ids change on a new phone.
            favs = libraryJson.mapIndexedNotNull { i, o -> if (o.has("favorite")) o.getInt("favorite") to ids[i] else null }
                .sortedBy { it.first }.map { it.second }
            db.presets().clearSlotNames()
            db.presets().upsertSlotNames(names)
            db.cycles().clear()
            db.cycles().insertAll(cycles)
        }
        settings.setFavorites(favs)
        root.optJSONObject("settings")?.let { s ->
            if (s.has("lastAddress")) settings.setLastDevice(s.getString("lastAddress"), s.optString("lastName").ifEmpty { null })
            if (s.has("autoReconnect")) settings.setAutoReconnect(s.getBoolean("autoReconnect"))
            if (s.has("firmwareAutoCheck")) settings.setFirmwareAutoCheck(s.getBoolean("firmwareAutoCheck"))
            if (s.has("vibrateOnTap")) settings.setVibrateOnTap(s.getBoolean("vibrateOnTap"))
            if (s.has("vibrateOnCharger")) settings.setVibrateOnCharger(s.getBoolean("vibrateOnCharger"))
            if (s.has("autoInstallUpdates")) settings.setAutoInstallUpdates(s.getBoolean("autoInstallUpdates"))
            // "show" before "join": hiding a section also clears its "join".
            if (s.has("showLeaderboard")) settings.setShowLeaderboard(s.getBoolean("showLeaderboard"))
            if (s.has("joinLeaderboard")) settings.setJoinLeaderboard(s.getBoolean("joinLeaderboard"))
            if (s.has("showGlobe")) settings.setShowGlobe(s.getBoolean("showGlobe"))
            if (s.has("joinGlobe")) settings.setJoinGlobe(s.getBoolean("joinGlobe"))
            if (s.has("communityName")) settings.setCommunityName(s.getString("communityName"))
            if (s.has("autoCloudBackup")) settings.setAutoCloudBackup(s.getBoolean("autoCloudBackup"))
            if (s.has("alertVibrate")) settings.setAlertVibrate(s.getBoolean("alertVibrate"))
            if (s.has("alertSound")) settings.setAlertSound(s.getBoolean("alertSound"))
            if (s.has("sessionNotification")) settings.setSessionNotification(s.getBoolean("sessionNotification"))
            settings.setChargeRates(ChargeEstimator.Rates(s.optDoubleOrNull("chargeRateLow"), s.optDoubleOrNull("chargeRateHigh")))
        }
        return Summary(library.size, names.size, cycles.size)
    }

    private fun parse(json: String): JSONObject {
        val root = try { JSONObject(json) } catch (e: Exception) { throw IllegalArgumentException("That file isn't a Rig Remote backup") }
        require(root.optString("format") == "rigremote-backup") { "That file isn't a Rig Remote backup" }
        require(root.optInt("version") in 1..1) { "This backup is from a newer version of the app" }
        return root
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.optLongOrNull(k: String) = if (has(k) && !isNull(k)) getLong(k) else null
    private fun JSONObject.optIntOrNull(k: String) = if (has(k) && !isNull(k)) getInt(k) else null
    private fun JSONObject.optDoubleOrNull(k: String) = if (has(k) && !isNull(k)) getDouble(k) else null
}
