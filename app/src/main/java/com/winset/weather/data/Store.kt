package com.winset.weather.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Small persistent store: preferences + saved cities + weather cache snapshots. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("weather", Context.MODE_PRIVATE)
    private val cacheDir = File(context.filesDir, "cache").apply { mkdirs() }

    var useFahrenheit: Boolean
        get() = prefs.getBoolean("fahrenheit", false)
        set(v) = prefs.edit().putBoolean("fahrenheit", v).apply()

    var autoLocate: Boolean
        get() = prefs.getBoolean("auto_locate", true)
        set(v) = prefs.edit().putBoolean("auto_locate", v).apply()

    var warningNotify: Boolean
        get() = prefs.getBoolean("warning_notify", true)
        set(v) = prefs.edit().putBoolean("warning_notify", v).apply()

    /** Morning care summary for cities with a remark (妈家 etc.). Opt-in. */
    var careNotify: Boolean
        get() = prefs.getBoolean("care_notify", false)
        set(v) = prefs.edit().putBoolean("care_notify", v).apply()

    var lastCareDate: String?
        get() = prefs.getString("last_care_date", null)
        set(v) = prefs.edit().putString("last_care_date", v).apply()

    var dataSourceMode: DataSourceMode
        get() = runCatching {
            DataSourceMode.valueOf(prefs.getString("data_source", null) ?: "MIXED")
        }.getOrDefault(DataSourceMode.MIXED)
        set(v) = prefs.edit().putString("data_source", v.name).apply()

    /** True once the user manually picks a city; manual choice wins over auto-location. */
    /**
     * Weather-scene preview override: 0 auto, 1 clear ... 9 fog.
     * Migrates the old rain-only preview (1 rain -> 5, 2 storm -> 6).
     */
    var weatherPreviewMode: Int
        get() = if (prefs.contains("weather_preview")) {
            prefs.getInt("weather_preview", 0)
        } else when (prefs.getInt("rain_preview", 0)) {
            1 -> 5; 2 -> 6; else -> 0
        }
        set(v) = prefs.edit().putInt("weather_preview", v).apply()

    var manualCityChosen: Boolean
        get() = prefs.getBoolean("manual_city", false)
        set(v) = prefs.edit().putBoolean("manual_city", v).apply()

    /** Tile layout "KIND:span,..." span 1 small / 2 wide; null = default. */
    var tileLayout: String?
        get() = prefs.getString("tile_layout", null)
        set(v) = prefs.edit().putString("tile_layout", v).apply()

    /** Home card layout "CARD:visible,..." in display order; null = default. */
    var cardLayout: String?
        get() = prefs.getString("card_layout", null)
        set(v) = prefs.edit().putString("card_layout", v).apply()

    /** Station id of the auto-located city: pinned first, cannot delete/move. */
    var locatedStationId: String?
        get() = prefs.getString("located_station", null)
        set(v) = prefs.edit().putString("located_station", v).apply()

    var currentStationId: String?
        get() = prefs.getString("current_station", null)
        set(v) = prefs.edit().putString("current_station", v).apply()

    fun savedCities(): List<Station> {
        val raw = prefs.getString("cities", null) ?: return listOf(DEFAULT_STATION)
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i -> stationFromJson(arr.getJSONObject(i)) }
        }.getOrElse { listOf(DEFAULT_STATION) }.ifEmpty { listOf(DEFAULT_STATION) }
    }

    fun saveCities(cities: List<Station>) {
        val arr = JSONArray()
        cities.forEach { arr.put(stationToJson(it)) }
        prefs.edit().putString("cities", arr.toString()).apply()
    }

    fun notifiedWarningIds(): Set<String> =
        prefs.getStringSet("notified_warnings", emptySet()) ?: emptySet()

    fun markWarningsNotified(ids: Set<String>) {
        prefs.edit().putStringSet("notified_warnings", ids).apply()
    }

    // ---- weather cache (stale-while-revalidate) ----

    fun readCache(stationId: String): WeatherBundle? {
        val f = File(cacheDir, "$stationId.json")
        if (!f.exists()) return null
        return runCatching { bundleFromJson(JSONObject(f.readText())) }.getOrNull()
    }

    fun writeCache(bundle: WeatherBundle) {
        runCatching {
            File(cacheDir, "${bundle.station.id}.json")
                .writeText(bundleToJson(bundle).toString())
        }
    }

    companion object {
        val DEFAULT_STATION = Station(id = "58606", name = "南昌", province = "江西", city = "南昌")
    }
}

// ---- JSON (org.json, no extra dependency) ----

private fun JSONObject.optDoubleOrNull(key: String): Double? =
    if (has(key) && !isNull(key)) optDouble(key).takeIf { !it.isNaN() } else null

private fun JSONObject.putOrNull(key: String, value: Double?) {
    if (value != null) put(key, value)
}

fun stationToJson(s: Station): JSONObject = JSONObject().apply {
    put("id", s.id); put("name", s.name); put("province", s.province); put("city", s.city)
    putOrNull("lat", s.lat); putOrNull("lon", s.lon)
    put("source", s.source); put("country", s.country); put("tz", s.tz); put("note", s.note)
}

fun stationFromJson(o: JSONObject): Station = Station(
    id = o.optString("id"),
    name = o.optString("name"),
    province = o.optString("province"),
    city = o.optString("city"),
    lat = o.optDoubleOrNull("lat"),
    lon = o.optDoubleOrNull("lon"),
    source = o.optString("source").ifBlank { "cma" },
    country = o.optString("country"),
    tz = o.optString("tz").ifBlank { "Asia/Shanghai" },
    note = o.optString("note"),
)

fun bundleToJson(b: WeatherBundle): JSONObject = JSONObject().apply {
    put("station", stationToJson(b.station))
    b.air?.let { a ->
        put("air", JSONObject().apply {
            putOrNull("usAqi", a.usAqi); putOrNull("pm25", a.pm25); putOrNull("pm10", a.pm10)
            putOrNull("ozone", a.ozone); putOrNull("no2", a.no2); putOrNull("so2", a.so2)
            putOrNull("co", a.co)
            put("hourlyAqi", JSONArray(a.hourlyAqi.map { it ?: JSONObject.NULL }))
            put("hourlyLabels", JSONArray(a.hourlyLabels))
        })
    }
    put("fetchedAtMs", b.fetchedAtMs)
    put("forecastStale", b.forecastStale)
    b.staleNote?.let { put("staleNote", it) }
    put("now", JSONObject().apply {
        putOrNull("temp", b.now.temp); putOrNull("feelsLike", b.now.feelsLike)
        put("condition", b.now.condition); b.now.conditionCode?.let { put("code", it) }
        putOrNull("humidity", b.now.humidity)
        b.now.windDir?.let { put("windDir", it) }
        putOrNull("windDirDeg", b.now.windDirDeg); putOrNull("windSpeed", b.now.windSpeed)
        putOrNull("pressure", b.now.pressure); putOrNull("precip", b.now.precip)
        putOrNull("visibilityKm", b.now.visibilityKm); putOrNull("cloudCover", b.now.cloudCover)
        b.now.observedAt?.let { put("observedAt", it) }
    })
    put("hourly", JSONArray().apply {
        b.hourly.forEach { h ->
            put(JSONObject().apply {
                put("label", h.timeLabel); h.epochMs?.let { put("epochMs", it) }
                putOrNull("temp", h.temp); put("condition", h.condition)
                h.conditionCode?.let { put("code", it) }
                putOrNull("precipMm", h.precipMm); putOrNull("precipProb", h.precipProb)
                putOrNull("windSpeed", h.windSpeed); putOrNull("humidity", h.humidity)
                put("dateLabel", h.dateLabel); putOrNull("pressure", h.pressure)
                putOrNull("cloudCover", h.cloudCover); putOrNull("visibilityKm", h.visibilityKm)
                putOrNull("windDirDeg", h.windDirDeg); putOrNull("feelsLike", h.feelsLike)
            })
        }
    })
    put("daily", JSONArray().apply {
        b.daily.forEach { d ->
            put(JSONObject().apply {
                put("date", d.dateLabel); put("weekday", d.weekday)
                put("day", d.dayCondition); d.dayCode?.let { put("dayCode", it) }
                put("night", d.nightCondition); d.nightCode?.let { put("nightCode", it) }
                putOrNull("high", d.high); putOrNull("low", d.low)
                d.dayWind?.let { put("dayWind", it) }; d.nightWind?.let { put("nightWind", it) }
                put("extended", d.extended); putOrNull("precipMm", d.precipMm)
            })
        }
    })
    put("warnings", JSONArray().apply {
        b.warnings.forEach { w ->
            put(JSONObject().apply {
                put("title", w.title); put("level", w.level); put("type", w.type)
                put("content", w.content); w.issuedAt?.let { put("issuedAt", it) }
                put("id", w.id)
            })
        }
    })
}

fun bundleFromJson(o: JSONObject): WeatherBundle {
    val n = o.getJSONObject("now")
    val hourlyArr = o.optJSONArray("hourly") ?: JSONArray()
    val dailyArr = o.optJSONArray("daily") ?: JSONArray()
    val warnArr = o.optJSONArray("warnings") ?: JSONArray()
    return WeatherBundle(
        station = stationFromJson(o.getJSONObject("station")),
        now = NowWeather(
            temp = n.optDoubleOrNull("temp"),
            feelsLike = n.optDoubleOrNull("feelsLike"),
            condition = n.optString("condition"),
            conditionCode = n.optString("code").ifBlank { null },
            humidity = n.optDoubleOrNull("humidity"),
            windDir = n.optString("windDir").ifBlank { null },
            windDirDeg = n.optDoubleOrNull("windDirDeg"),
            windSpeed = n.optDoubleOrNull("windSpeed"),
            pressure = n.optDoubleOrNull("pressure"),
            precip = n.optDoubleOrNull("precip"),
            visibilityKm = n.optDoubleOrNull("visibilityKm"),
            cloudCover = n.optDoubleOrNull("cloudCover"),
            observedAt = n.optString("observedAt").ifBlank { null },
        ),
        hourly = List(hourlyArr.length()) { i ->
            val h = hourlyArr.getJSONObject(i)
            HourForecast(
                timeLabel = h.optString("label"),
                epochMs = if (h.has("epochMs")) h.optLong("epochMs") else null,
                temp = h.optDoubleOrNull("temp"),
                condition = h.optString("condition"),
                conditionCode = h.optString("code").ifBlank { null },
                precipMm = h.optDoubleOrNull("precipMm"),
                precipProb = h.optDoubleOrNull("precipProb"),
                windSpeed = h.optDoubleOrNull("windSpeed"),
                humidity = h.optDoubleOrNull("humidity"),
                dateLabel = h.optString("dateLabel"),
                pressure = h.optDoubleOrNull("pressure"),
                cloudCover = h.optDoubleOrNull("cloudCover"),
                visibilityKm = h.optDoubleOrNull("visibilityKm"),
                windDirDeg = h.optDoubleOrNull("windDirDeg"),
                feelsLike = h.optDoubleOrNull("feelsLike"),
            )
        },
        daily = List(dailyArr.length()) { i ->
            val d = dailyArr.getJSONObject(i)
            DayForecast(
                dateLabel = d.optString("date"),
                weekday = d.optString("weekday"),
                dayCondition = d.optString("day"),
                dayCode = d.optString("dayCode").ifBlank { null },
                nightCondition = d.optString("night"),
                nightCode = d.optString("nightCode").ifBlank { null },
                high = d.optDoubleOrNull("high"),
                low = d.optDoubleOrNull("low"),
                dayWind = d.optString("dayWind").ifBlank { null },
                nightWind = d.optString("nightWind").ifBlank { null },
                extended = d.optBoolean("extended"),
                precipMm = d.optDoubleOrNull("precipMm"),
            )
        },
        warnings = List(warnArr.length()) { i ->
            val w = warnArr.getJSONObject(i)
            WeatherWarning(
                title = w.optString("title"),
                level = w.optString("level"),
                type = w.optString("type"),
                content = w.optString("content"),
                issuedAt = w.optString("issuedAt").ifBlank { null },
                id = w.optString("id"),
            )
        },
        air = o.optJSONObject("air")?.let { a ->
            val vals = a.optJSONArray("hourlyAqi"); val labs = a.optJSONArray("hourlyLabels")
            AirQuality(
                usAqi = a.optDoubleOrNull("usAqi"), pm25 = a.optDoubleOrNull("pm25"),
                pm10 = a.optDoubleOrNull("pm10"), ozone = a.optDoubleOrNull("ozone"),
                no2 = a.optDoubleOrNull("no2"), so2 = a.optDoubleOrNull("so2"),
                co = a.optDoubleOrNull("co"),
                hourlyAqi = if (vals == null) emptyList() else List(vals.length()) {
                    if (vals.isNull(it)) null else vals.optDouble(it)
                },
                hourlyLabels = if (labs == null) emptyList() else List(labs.length()) { labs.optString(it) },
            )
        },
        fetchedAtMs = o.optLong("fetchedAtMs"),
        forecastStale = o.optBoolean("forecastStale"),
        staleNote = o.optString("staleNote").ifBlank { null },
    )
}
