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
 * Open-Meteo: global cities only. Domestic cities use CMA + 中国天气网
 * (sojson) and never appear as Open-Meteo search results.
 */
object OpenMeteoApi {
    suspend fun searchPlaces(query: String): List<Station> = coroutineScope {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        // zh + en in parallel: sequential was a big chunk of search latency.
        val perLang = listOf("zh", "en").map { lang ->
            async(Dispatchers.IO) {
                val root = runCatching {
                    JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=10&language=$lang&format=json"))
                }.getOrNull() ?: return@async emptyList()
                val arr = root.optJSONArray("results") ?: JSONArray()
                (0 until arr.length()).map { i ->
                    val r = arr.getJSONObject(i)
                    val lat = r.optDouble("latitude"); val lon = r.optDouble("longitude")
                    Station(
                        id = omId(lat, lon),
                        name = r.optString("name"),
                        province = r.optString("admin1"),
                        city = r.optString("country"),
                        lat = lat, lon = lon,
                        source = "om",
                        country = r.optString("country"),
                        tz = r.optString("timezone").ifBlank { "auto" },
                        population = r.optLong("population"),
                        featureCode = r.optString("feature_code"),
                    )
                }
            }
        }
        perLang.flatMap { it.await() }.distinctBy { it.id }
    }

    fun omId(lat: Double, lon: Double) = "om_${"%.3f".format(lat)}_${"%.3f".format(lon)}"

    suspend fun fetchBundle(station: Station): WeatherBundle = withContext(Dispatchers.IO) {
        val root = JSONObject(get(forecastUrl(station.lat!!, station.lon!!, station.tz)))
        val bundle = parseBundle(station, root)
        val air = runCatching { fetchAir(station.lat, station.lon, bundle.station.tz) }.getOrNull()
        if (air != null) bundle.copy(air = air) else bundle
    }

    /** Open-Meteo air quality (US AQI + particulates), labelled in UI. */
    fun fetchAir(lat: Double, lon: Double, tz: String): AirQuality {
        val t = URLEncoder.encode(tz.ifBlank { "auto" }, "UTF-8")
        val vars = "pm10,pm2_5,carbon_monoxide,nitrogen_dioxide,sulphur_dioxide,ozone,us_aqi"
        val root = JSONObject(get(
            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon" +
                "&current=$vars&hourly=us_aqi,pm2_5&timezone=$t&forecast_days=3"
        ))
        val cur = root.optJSONObject("current") ?: JSONObject()
        val hourly = root.optJSONObject("hourly")
        val times = hourly?.optJSONArray("time")
        val aqiArr = hourly?.optJSONArray("us_aqi")
        val labels = mutableListOf<String>(); val values = mutableListOf<Double?>()
        if (times != null && aqiArr != null) {
            // 48 hourly labels span days: mark tomorrow / later dates like
            // hourDisplayLabel does, so the axis never repeats a bare 08时.
            val zone = TimeZone.getTimeZone(tz.ifBlank { "Asia/Shanghai" })
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US)
                .apply { timeZone = zone }
            fun dayStart(ms: Long) = Calendar.getInstance(zone).apply {
                timeInMillis = ms
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val todayStart = dayStart(System.currentTimeMillis())
            for (i in 0 until times.length()) {
                val raw = times.optString(i)
                val hour = raw.substringAfter("T").substringBefore(":") + "时"
                val epoch = runCatching { fmt.parse(raw)?.time }.getOrNull()
                labels += if (epoch == null) hour else {
                    val diffDays = kotlin.math.round(
                        (dayStart(epoch) - todayStart) / 86_400_000.0,
                    ).toInt()
                    val cal = Calendar.getInstance(zone).apply { timeInMillis = epoch }
                    when {
                        diffDays <= 0 -> hour
                        diffDays == 1 -> "明$hour"
                        else -> "${cal.get(Calendar.MONTH) + 1}/" +
                            "${cal.get(Calendar.DAY_OF_MONTH)} $hour"
                    }
                }
                values += if (aqiArr.isNull(i)) null else aqiArr.optDouble(i)
            }
        }
        return AirQuality(
            usAqi = cur.numOrNull("us_aqi"),
            pm25 = cur.numOrNull("pm2_5"),
            pm10 = cur.numOrNull("pm10"),
            ozone = cur.numOrNull("ozone"),
            no2 = cur.numOrNull("nitrogen_dioxide"),
            so2 = cur.numOrNull("sulphur_dioxide"),
            co = cur.numOrNull("carbon_monoxide"),
            hourlyAqi = values.take(48),
            hourlyLabels = labels.take(48),
        )
    }

    /**
     * Hourly rain/snowfall amounts for domestic phase cross-checking
     * (mixed mode). Condition text is derived from the amounts, so a
     * rain-to-snow change shows up at the hour it happens instead of
     * being flattened by a 3-hourly label. Never shown as a source.
     */
    suspend fun fetchAuxHourly(lat: Double, lon: Double): List<HourForecast> =
        withContext(Dispatchers.IO) {
            val root = JSONObject(get(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&hourly=temperature_2m,precipitation,rain,snowfall,weather_code" +
                    "&timezone=Asia%2FShanghai&forecast_days=3"
            ))
            val h = root.optJSONObject("hourly") ?: return@withContext emptyList()
            val times = h.optJSONArray("time") ?: return@withContext emptyList()
            fun num(k: String, i: Int): Double? {
                val a = h.optJSONArray(k) ?: return null
                return if (a.isNull(i)) null else a.optDouble(i).takeIf { !it.isNaN() }
            }
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("Asia/Shanghai") }
            (0 until times.length()).mapNotNull { i ->
                val epoch = runCatching { fmt.parse(times.optString(i))?.time }
                    .getOrNull() ?: return@mapNotNull null
                val rain = num("rain", i) ?: 0.0
                val snowCm = num("snowfall", i) ?: 0.0
                val precip = num("precipitation", i)
                val temp = num("temperature_2m", i)
                // snowfall is cm/h; ~1cm snow ≈ 1mm water.
                val condition = when {
                    snowCm >= 0.05 && rain >= 0.1 -> "雨夹雪"
                    snowCm >= 0.4 -> "中雪"
                    snowCm >= 0.05 -> "小雪"
                    rain >= 2.5 -> "中雨"
                    rain >= 0.1 -> "小雨"
                    else -> wmoText(num("weather_code", i)?.toInt() ?: -1)
                }
                HourForecast(
                    timeLabel = times.optString(i).substringAfter("T")
                        .substringBefore(":") + "时",
                    epochMs = epoch,
                    temp = temp,
                    condition = condition,
                    conditionCode = num("weather_code", i)?.toInt()?.toString(),
                    precipMm = precip,
                    precipProb = null,
                    windSpeed = null,
                    humidity = null,
                )
            }
        }

    /** Days 8..16 only, for appending to a CMA 7-day forecast. */
    suspend fun fetchExtendedDaily(lat: Double, lon: Double): List<DayForecast> =
        withContext(Dispatchers.IO) {
            val root = JSONObject(get(forecastUrl(lat, lon, "Asia/Shanghai", dailyOnly = true)))
            parseDaily(root).drop(7)
        }

    private fun forecastUrl(lat: Double, lon: Double, tz: String, dailyOnly: Boolean = false): String {
        val t = URLEncoder.encode(tz.ifBlank { "auto" }, "UTF-8")
        val daily = "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum," +
            "wind_speed_10m_max,wind_direction_10m_dominant"
        return if (dailyOnly) {
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&daily=$daily&timezone=$t&forecast_days=16"
        } else {
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day," +
                "precipitation,weather_code,cloud_cover,pressure_msl,wind_speed_10m,wind_direction_10m" +
                "&hourly=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation," +
                "precipitation_probability,weather_code,pressure_msl,cloud_cover,visibility," +
                "wind_speed_10m,wind_direction_10m" +
                "&daily=$daily&timezone=$t&forecast_days=16"
        }
    }

    fun parseBundle(station: Station, root: JSONObject): WeatherBundle {
        val tzId = root.optString("timezone").ifBlank { station.tz }
        val tz = TimeZone.getTimeZone(tzId)
        val cur = root.optJSONObject("current") ?: JSONObject()
        val hourly = parseHourly(root, tz)
        val nearest = hourly.minByOrNull {
            kotlin.math.abs((it.epochMs ?: 0) - System.currentTimeMillis())
        }
        val code = cur.optInt("weather_code", -1)
        val now = NowWeather(
            temp = cur.numOrNull("temperature_2m"),
            feelsLike = cur.numOrNull("apparent_temperature"),
            condition = wmoText(code),
            conditionCode = code.takeIf { it >= 0 }?.toString(),
            humidity = cur.numOrNull("relative_humidity_2m"),
            windDir = windDirText(cur.numOrNull("wind_direction_10m")),
            windDirDeg = cur.numOrNull("wind_direction_10m"),
            windSpeed = cur.numOrNull("wind_speed_10m")?.div(3.6),
            pressure = cur.numOrNull("pressure_msl"),
            precip = cur.numOrNull("precipitation"),
            visibilityKm = nearest?.visibilityKm,
            cloudCover = cur.numOrNull("cloud_cover"),
            observedAt = cur.optString("time").replace("T", " ").takeIf { it.isNotBlank() },
        )
        return WeatherBundle(
            station = station.copy(tz = tzId),
            now = now,
            hourly = hourly,
            daily = parseDaily(root),
            warnings = emptyList(),
            fetchedAtMs = System.currentTimeMillis(),
        )
    }

    private fun parseHourly(root: JSONObject, tz: TimeZone): List<HourForecast> {
        val h = root.optJSONObject("hourly") ?: return emptyList()
        val times = h.optJSONArray("time") ?: return emptyList()
        fun arr(k: String) = h.optJSONArray(k)
        fun num(a: JSONArray?, i: Int): Double? =
            if (a == null || a.isNull(i)) null else a.optDouble(i).takeIf { !it.isNaN() }
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply { timeZone = tz }
        val out = mutableListOf<HourForecast>()
        for (i in 0 until times.length()) {
            val t = times.optString(i)
            val epoch = runCatching { fmt.parse(t)?.time }.getOrNull() ?: continue
            if (epoch < System.currentTimeMillis() - 3600_000L) continue
            val code = num(arr("weather_code"), i)?.toInt() ?: -1
            out += HourForecast(
                timeLabel = t.substringAfter("T").substringBefore(":") + "时",
                epochMs = epoch,
                temp = num(arr("temperature_2m"), i),
                condition = wmoText(code),
                conditionCode = code.takeIf { it >= 0 }?.toString(),
                precipMm = num(arr("precipitation"), i),
                precipProb = num(arr("precipitation_probability"), i),
                windSpeed = num(arr("wind_speed_10m"), i)?.div(3.6),
                humidity = num(arr("relative_humidity_2m"), i),
                dateLabel = t.substringBefore("T").replace("-", "/").substringAfter("/"),
                pressure = num(arr("pressure_msl"), i),
                cloudCover = num(arr("cloud_cover"), i),
                visibilityKm = num(arr("visibility"), i)?.div(1000.0),
                windDirDeg = num(arr("wind_direction_10m"), i),
                feelsLike = num(arr("apparent_temperature"), i),
            )
        }
        // Keep the strip 3-hourly like CMA, but retain full resolution first day.
        return out.filterIndexed { idx, _ -> idx < 24 || idx % 3 == 0 }.take(72)
    }

    fun parseDaily(root: JSONObject): List<DayForecast> {
        val d = root.optJSONObject("daily") ?: return emptyList()
        val times = d.optJSONArray("time") ?: return emptyList()
        fun num(k: String, i: Int): Double? {
            val a = d.optJSONArray(k) ?: return null
            return if (a.isNull(i)) null else a.optDouble(i).takeIf { !it.isNaN() }
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return List(times.length()) { i ->
            val date = times.optString(i)
            val cal = Calendar.getInstance()
            runCatching { fmt.parse(date)?.let { cal.time = it } }
            val code = num("weather_code", i)?.toInt() ?: -1
            DayForecast(
                dateLabel = date.substringAfter("-").replace("-", "/"),
                weekday = if (i == 0) "今天" else when (cal.get(Calendar.DAY_OF_WEEK)) {
                    Calendar.MONDAY -> "周一"; Calendar.TUESDAY -> "周二"
                    Calendar.WEDNESDAY -> "周三"; Calendar.THURSDAY -> "周四"
                    Calendar.FRIDAY -> "周五"; Calendar.SATURDAY -> "周六"
                    else -> "周日"
                },
                dayCondition = wmoText(code),
                dayCode = code.takeIf { it >= 0 }?.toString(),
                nightCondition = wmoText(code),
                nightCode = code.takeIf { it >= 0 }?.toString(),
                high = num("temperature_2m_max", i),
                low = num("temperature_2m_min", i),
                dayWind = windDirText(num("wind_direction_10m_dominant", i)),
                nightWind = null,
                extended = i >= 7,
                precipMm = num("precipitation_sum", i),
            )
        }
    }

    fun wmoText(code: Int): String = when (code) {
        0 -> "晴"; 1 -> "晴间多云"; 2 -> "多云"; 3 -> "阴"
        45, 48 -> "雾"; 51, 53, 55 -> "毛毛雨"; 56, 57 -> "冻毛毛雨"
        61 -> "小雨"; 63 -> "中雨"; 65 -> "大雨"; 66, 67 -> "冻雨"
        71 -> "小雪"; 73 -> "中雪"; 75 -> "大雪"; 77 -> "雪粒"
        80 -> "阵雨"; 81 -> "中阵雨"; 82 -> "暴雨"; 85, 86 -> "阵雪"
        95 -> "雷阵雨"; 96, 99 -> "雷阵雨伴冰雹"
        else -> "多云"
    }

    fun windDirText(deg: Double?): String? {
        if (deg == null) return null
        val dirs = listOf("北风", "东北风", "东风", "东南风", "南风", "西南风", "西风", "西北风")
        return dirs[(((deg % 360) + 360) % 360 / 45.0 + 0.5).toInt() % 8]
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 6_000
        conn.readTimeout = 8_000
        conn.setRequestProperty("User-Agent", "SuifengWeather/0.1 (Android)")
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
}
