package com.winset.weather.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * China Meteorological Administration public endpoints (weather.cma.cn),
 * verified live 2026-12-17:
 *  - GET /api/weather/view?stationid={id}  location + now + daily(7) + alarm + lastUpdate
 *  - GET /api/hourly/{id}                  3-hourly forecast grouped by date (7 days)
 *  - GET /api/autocomplete?q={name}        ["58606|南昌|Nanchang|中国", ...]
 *  - GET /api/alarm/{id}                   warning full text (description/guide)
 * Daily forecast is 7 days; days 8-15 and domestic AQI come from
 * 中国天气网 (sojson) and are labelled. Open-Meteo is global-only.
 */
object CmaApi {
    private const val BASE = "https://weather.cma.cn"

    suspend fun searchStations(query: String): List<Station> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val root = JSONObject(get("$BASE/api/autocomplete?q=$q"))
        val arr = root.optJSONArray("data") ?: JSONArray()
        val out = mutableListOf<Station>()
        for (i in 0 until arr.length()) {
            val parts = arr.optString(i).split("|")
            if (parts.size < 2) continue
            val country = parts.getOrNull(3) ?: ""
            if (country.isNotBlank() && country != "中国") continue
            out += Station(id = parts[0].trim(), name = parts[1].trim())
        }
        out.distinctBy { it.id }
    }

    suspend fun fetchBundle(
        station: Station,
        mode: DataSourceMode = DataSourceMode.MIXED,
    ): WeatherBundle {
        if (mode == DataSourceMode.SOJSON_ONLY) {
            return SojsonApi.fetchBundle(station)
                ?: throw IllegalStateException("sojson unavailable")
        }
        return coroutineScope {
        val viewDeferred = async(Dispatchers.IO) {
            JSONObject(get("$BASE/api/weather/view?stationid=${station.id}"))
        }
        val hourlyDeferred = async(Dispatchers.IO) {
            runCatching { JSONObject(get("$BASE/api/hourly/${station.id}")) }.getOrNull()
        }
        // Supplement races in parallel too (code lookup works from the
        // search-result station name), instead of waiting for CMA first —
        // this was the preview page's main serial delay.
        val supplementDeferred = if (mode == DataSourceMode.MIXED) {
            async(Dispatchers.IO) { SojsonApi.fetchSupplement(station) }
        } else null
        // Phase cross-check (mixed mode): Open-Meteo hourly rain/snowfall
        // amounts vote against CMA labels near freezing. Starts in
        // parallel when coordinates are already known; otherwise it
        // starts from the resolved station below, still overlapping the
        // supplement wait. Failure degrades to plain CMA.
        var auxDeferred = if (mode == DataSourceMode.MIXED &&
            station.lat != null && station.lon != null
        ) {
            async(Dispatchers.IO) {
                runCatching {
                    OpenMeteoApi.fetchAuxHourly(station.lat, station.lon)
                }.getOrDefault(emptyList())
            }
        } else null
        val view = viewDeferred.await()
        val hourlyRoot = hourlyDeferred.await()
        var bundle = parseBundle(station, view, hourlyRoot)
        if (auxDeferred == null && mode == DataSourceMode.MIXED &&
            bundle.station.lat != null && bundle.station.lon != null
        ) {
            val lat = bundle.station.lat; val lon = bundle.station.lon
            auxDeferred = async(Dispatchers.IO) {
                runCatching {
                    OpenMeteoApi.fetchAuxHourly(lat, lon)
                }.getOrDefault(emptyList())
            }
        }
        // Domestic supplement from 中国天气网 (sojson): days 8-15 + China AQI.
        // No city-code match or network failure degrades gracefully to CMA 7 days.
        // When the CMA station forecast is stale/missing (e.g. Changsha stuck
        // at 2026/10/22), sojson's full 15-day forecast takes over instead.
        var supplement = supplementDeferred?.await()
        if (supplement == null && mode == DataSourceMode.MIXED &&
            bundle.station.name != station.name
        ) {
            // Search name had no code match; retry with the resolved name.
            supplement = SojsonApi.fetchSupplement(bundle.station)
        }
        if (supplement != null) {
            if (supplement.air != null) bundle = bundle.copy(air = supplement.air)
            val forecastMissing = bundle.forecastStale || bundle.daily.isEmpty()
            if (forecastMissing && supplement.fullDaily.isNotEmpty()) {
                // Fallback succeeded: silent, no banner on the home screen.
                bundle = bundle.copy(
                    daily = supplement.fullDaily,
                    forecastStale = false,
                    staleNote = null,
                    now = if (bundle.now.condition.isBlank() &&
                        !supplement.todayCondition.isNullOrBlank()
                    ) {
                        bundle.now.copy(condition = supplement.todayCondition)
                    } else {
                        bundle.now
                    },
                )
            } else {
                if (bundle.now.condition.isBlank() &&
                    !supplement.todayCondition.isNullOrBlank()
                ) {
                    bundle = bundle.copy(
                        now = bundle.now.copy(condition = supplement.todayCondition)
                    )
                }
                if (!bundle.forecastStale && bundle.daily.size == 7 &&
                    supplement.extendedDaily.isNotEmpty()
                ) {
                    bundle = bundle.copy(daily = bundle.daily + supplement.extendedDaily)
                }
            }
        }
        // Three-source phase/temperature cross-check (see Fusion.kt).
        if (mode == DataSourceMode.MIXED) {
            val aux = auxDeferred?.await() ?: emptyList()
            bundle = fuseBundle(bundle, aux, supplement?.todayCondition)
        }
        bundle
        }
    }

    suspend fun fetchWarningDetail(id: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val data = JSONObject(get("$BASE/api/alarm/$id")).optJSONObject("data")
            val desc = data?.optString("description")?.takeIf { it.isNotBlank() }
            val guide = data?.optString("guide")?.takeIf { it.isNotBlank() }
            listOfNotNull(desc, guide?.let { "防御指南：$it" }).joinToString("\n\n")
                .takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 6_000
        conn.readTimeout = 8_000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) WeatherApp/0.1")
        conn.setRequestProperty("Accept", "application/json")
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return text
        } finally {
            conn.disconnect()
        }
    }

    // ---- parsing (also used by the data-layer verification script) ----

    fun parseBundle(station: Station, view: JSONObject, hourlyRoot: JSONObject?): WeatherBundle {
        val data = view.optJSONObject("data") ?: JSONObject()
        val loc = data.optJSONObject("location") ?: JSONObject()
        val pathParts = loc.optString("path").split(",").map { it.trim() }
        val resolved = Station(
            id = loc.optString("id").ifBlank { station.id },
            name = if (station.province == station.name) station.name
                else loc.optString("name").ifBlank { station.name },
            province = pathParts.getOrNull(1) ?: station.province,
            city = pathParts.getOrNull(2) ?: station.city,
            lat = loc.numOrNull("latitude") ?: station.lat,
            lon = loc.numOrNull("longitude") ?: station.lon,
            note = station.note,
        )

        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val today = SimpleDateFormat("yyyy/MM/dd", Locale.CHINA).apply { timeZone = tz }
            .format(Calendar.getInstance(tz).time)

        // Daily: intercept stale forecasts (e.g. Changsha stuck at 2026/10/22).
        val dailyArr = data.optJSONArray("daily") ?: JSONArray()
        val firstDate = if (dailyArr.length() > 0) dailyArr.optJSONObject(0)?.optString("date") else null
        val stale = firstDate != null && firstDate != today
        val daily = if (stale) emptyList() else List(dailyArr.length()) { i ->
            val d = dailyArr.getJSONObject(i)
            DayForecast(
                dateLabel = d.optString("date").substringAfter("/").replace("/", "/"),
                weekday = weekdayOf(d.optString("date"), i),
                dayCondition = cleanText(d.optString("dayText")),
                dayCode = d.optInt("dayCode", -1).takeIf { it >= 0 }?.toString(),
                nightCondition = cleanText(d.optString("nightText")),
                nightCode = d.optInt("nightCode", -1).takeIf { it >= 0 }?.toString(),
                high = d.numOrNull("high"),
                low = d.numOrNull("low"),
                dayWind = listOf(d.optString("dayWindDirection"), d.optString("dayWindScale"))
                    .filter { it.isNotBlank() }.joinToString(" "),
                nightWind = listOf(d.optString("nightWindDirection"), d.optString("nightWindScale"))
                    .filter { it.isNotBlank() }.joinToString(" "),
            )
        }

        // Hourly (3-hourly). Drop entirely when the daily forecast is stale.
        val hourly = if (stale) emptyList() else parseHourly(hourlyRoot)

        // Now: CMA "now" has no condition text / visibility / cloud cover;
        // take those from the nearest hourly forecast point.
        val n = data.optJSONObject("now") ?: JSONObject()
        val nearest = nearestHour(hourlyRoot)
        val now = NowWeather(
            temp = n.numOrNull("temperature"),
            feelsLike = n.numOrNull("feelst"),
            condition = nearest?.optString("text")?.takeIf { it.isNotBlank() && it != "9999" }
                ?: daily.firstOrNull()?.dayCondition ?: "",
            conditionCode = nearest?.optInt("weather", -1)?.takeIf { it >= 0 }?.toString(),
            humidity = n.numOrNull("humidity"),
            windDir = n.optString("windDirection").takeIf { it.isNotBlank() },
            windDirDeg = n.numOrNull("windDirectionDegree"),
            windSpeed = n.numOrNull("windSpeed"),
            pressure = n.numOrNull("pressure"),
            precip = n.numOrNull("precipitation"),
            visibilityKm = nearest?.numOrNull("visibility"),
            cloudCover = nearest?.numOrNull("totalCloudCover"),
            observedAt = data.optString("lastUpdate").takeIf { it.isNotBlank() },
        )

        val alarmArr = data.optJSONArray("alarm") ?: JSONArray()
        val warnings = List(alarmArr.length()) { i ->
            val a = alarmArr.getJSONObject(i)
            WeatherWarning(
                title = a.optString("title"),
                level = a.optString("signallevel"),
                type = a.optString("signaltype"),
                content = "",
                issuedAt = a.optString("effective").takeIf { it.isNotBlank() },
                id = a.optString("id"),
            )
        }.filter { it.title.isNotBlank() }

        return WeatherBundle(
            station = resolved,
            now = now,
            hourly = hourly,
            daily = daily,
            warnings = warnings,
            fetchedAtMs = System.currentTimeMillis(),
            forecastStale = stale,
            staleNote = if (stale) "预报暂不可用，仅显示实时观测" else null,
        )
    }

    private fun parseHourly(root: JSONObject?): List<HourForecast> {
        val days = root?.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<HourForecast>()
        val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        }
        for (d in 0 until days.length()) {
            val list = days.optJSONObject(d)?.optJSONArray("list") ?: continue
            for (i in 0 until list.length()) {
                val h = list.getJSONObject(i)
                val forecastTime = h.optString("forecastTime")
                val epoch = runCatching { fmt.parse(forecastTime)?.time }.getOrNull()
                out += HourForecast(
                    timeLabel = forecastTime.substringAfter(" ").substringBefore(":") + "时",
                    epochMs = epoch,
                    temp = h.numOrNull("temperature"),
                    condition = cleanText(h.optString("text")),
                    conditionCode = h.optInt("weather", -1).takeIf { it >= 0 }?.toString(),
                    precipMm = h.numOrNull("precipitation"),
                    precipProb = null,
                    windSpeed = h.numOrNull("windSpeed"),
                    humidity = h.numOrNull("humidity"),
                    pressure = h.numOrNull("pressure"),
                    cloudCover = h.numOrNull("totalCloudCover"),
                    visibilityKm = h.numOrNull("visibility"),
                    windDirDeg = h.numOrNull("windDirection"),
                    dateLabel = days.optJSONObject(d)?.optString("date") ?: "",
                )
            }
        }
        val nowMs = System.currentTimeMillis()
        // CMA sometimes repeats the same forecastTime (two 08时 in a row);
        // dedupe by epoch so labels never repeat adjacently.
        return out.filter { (it.epochMs ?: Long.MAX_VALUE) >= nowMs - 3 * 3600_000L }
            .sortedBy { it.epochMs ?: Long.MAX_VALUE }
            .distinctBy { it.epochMs ?: it.timeLabel }
            .take(56)
    }

    private fun nearestHour(root: JSONObject?): JSONObject? {
        val days = root?.optJSONArray("data") ?: return null
        val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        }
        val nowMs = System.currentTimeMillis()
        var best: JSONObject? = null
        var bestDiff = Long.MAX_VALUE
        for (d in 0 until days.length()) {
            val list = days.optJSONObject(d)?.optJSONArray("list") ?: continue
            for (i in 0 until list.length()) {
                val h = list.getJSONObject(i)
                val epoch = runCatching { fmt.parse(h.optString("forecastTime"))?.time }
                    .getOrNull() ?: continue
                val diff = kotlin.math.abs(epoch - nowMs)
                if (diff < bestDiff) {
                    bestDiff = diff
                    best = h
                }
            }
        }
        // Only trust it when reasonably fresh (within a day).
        return if (bestDiff <= 24 * 3600_000L) best else null
    }

    private fun weekdayOf(date: String, index: Int): String {
        if (index == 0) return "今天"
        val fmt = SimpleDateFormat("yyyy/MM/dd", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        }
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        runCatching { fmt.parse(date)?.let { cal.time = it } }
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "周一"
            Calendar.TUESDAY -> "周二"
            Calendar.WEDNESDAY -> "周三"
            Calendar.THURSDAY -> "周四"
            Calendar.FRIDAY -> "周五"
            Calendar.SATURDAY -> "周六"
            else -> "周日"
        }
    }

    private fun cleanText(s: String): String =
        if (s.isBlank() || s.contains("9999")) "" else s.trim()
}

/** Numeric field or null; CMA missing-value sentinel 9999 (and negatives) filtered. */
fun JSONObject.numOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val v = optDouble(key, Double.NaN)
    if (v.isNaN() || v >= 9999.0 || v <= -9999.0) return null
    return v
}
