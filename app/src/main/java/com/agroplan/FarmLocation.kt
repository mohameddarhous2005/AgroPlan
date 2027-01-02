package com.agroplan

import android.content.SharedPreferences
import org.json.JSONException
import org.json.JSONObject

data class FarmLocation(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val source: Source = Source.MAP
) {
    enum class Source(val value: String) { MAP("map"), GPS("gps"), SEARCH("search"), LEGACY("legacy") }

    init {
        require(name.isNotBlank())
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
    }

    fun toJson(): String = JSONObject()
        .put("name", name.trim())
        .put("latitude", latitude)
        .put("longitude", longitude)
        .put("source", source.value)
        .toString()

    fun aiRegionalContext(arabic: Boolean): String =
        if (arabic) "الموقع التقريبي للأرض: خط عرض $latitude وخط طول $longitude."
        else "Approximate plot location: latitude $latitude, longitude $longitude."

    companion object {
        const val PREFERENCE_KEY = "farm_location_v1"

        fun fromJson(json: String?): FarmLocation? {
            if (json.isNullOrBlank()) return null
            return try {
                val objectValue = JSONObject(json)
                val source = Source.entries.firstOrNull { it.value == objectValue.optString("source") }
                    ?: Source.MAP
                FarmLocation(
                    name = objectValue.optString("name").ifBlank { "Farm location" },
                    latitude = objectValue.getDouble("latitude"),
                    longitude = objectValue.getDouble("longitude"),
                    source = source
                )
            } catch (_: JSONException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        fun defaultEgypt(): FarmLocation =
            FarmLocation("10th of Ramadan / العاشر من رمضان، مصر", 30.30, 31.74, Source.LEGACY)
    }
}

internal class FarmLocationRepository(private val preferences: FarmLocationStorage) {
    fun load(): FarmLocation? = FarmLocation.fromJson(preferences.get(FarmLocation.PREFERENCE_KEY))

    fun save(location: FarmLocation) {
        preferences.put(FarmLocation.PREFERENCE_KEY, location.toJson())
    }
}

internal interface FarmLocationStorage {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

internal class SharedPreferencesFarmLocationStorage(
    private val preferences: SharedPreferences
) : FarmLocationStorage {
    override fun get(key: String): String? = preferences.getString(key, null)
    override fun put(key: String, value: String) {
        preferences.edit().putString(key, value).apply()
    }
}

internal fun android.content.Context.farmLocationRepository(): FarmLocationRepository =
    FarmLocationRepository(SharedPreferencesFarmLocationStorage(prefs()))

fun android.content.Context.farmLocationOrLegacy(): FarmLocation =
    farmLocationRepository().load()
        ?: regionForId(prefs().getString("region_id", "sharqia") ?: "sharqia").toFarmLocation()

internal fun Region.toFarmLocation(): FarmLocation = FarmLocation(
    name = "$en / $ar",
    latitude = lat.toDouble(),
    longitude = lon.toDouble(),
    source = FarmLocation.Source.LEGACY
)
