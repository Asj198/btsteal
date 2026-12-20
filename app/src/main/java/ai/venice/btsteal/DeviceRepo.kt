package ai.venice.btsteal

import android.content.Context
import android.content.SharedPreferences
import ai.venice.btsteal.model.DeviceEntry
import org.json.JSONObject

class DeviceRepo(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("btsteal_devices", Context.MODE_PRIVATE)

    fun persist(entry: DeviceEntry) {
        val mac = entry.mac.uppercase()
        val json = JSONObject()
            .put("name", entry.name)
            .put("mac", mac)
            .put("rssi", entry.rssi)
            .put("lastSeen", entry.lastSeen)
            .put("bonded", entry.bonded)
            .put("transport", entry.transport)
        entry.cod?.let { json.put("cod", it) }
        prefs.edit().apply {
            if (!entry.mac.equals(mac, ignoreCase = false)) remove(entry.mac)
            putString(mac, json.toString())
        }.apply()
    }

    fun all(): List<DeviceEntry> =
        prefs.all.mapNotNull { (mac, value) ->
            if (value !is String) return@mapNotNull null
            try {
                val json = JSONObject(value)
                DeviceEntry(
                    mac = mac.uppercase(),
                    name = json.optString("name", mac.uppercase()),
                    rssi = json.optInt("rssi", -127),
                    transport = json.optString("transport", "cache")
                        .let { transport ->
                            when (transport.uppercase()) {
                                "LE", "BLE", "LE-ONLY", "LE_ONLY" -> "LE-ONLY"
                                else -> transport
                            }
                        },
                    bonded = json.optBoolean("bonded", false),
                    currentlyVisible = false,
                    lastSeen = json.optLong("lastSeen", 0L),
                    cod = if (json.has("cod")) json.optInt("cod") else null
                )
            } catch (_: Exception) {
                null
            }
        }

    fun forget(mac: String) {
        prefs.edit().remove(mac.uppercase()).apply()
    }

    fun macs(): List<String> = all().map { it.mac }.sorted()
}
