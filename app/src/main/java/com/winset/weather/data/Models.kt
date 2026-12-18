package com.winset.weather.data

/** A CMA weather station / city. */
data class Station(
    val id: String,          // CMA station id, e.g. "58606"
    val name: String,        // e.g. 南昌
    val province: String = "",
    val city: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    val source: String = "cma",   // "cma" domestic, "om" Open-Meteo global
    val country: String = "",
    val tz: String = "Asia/Shanghai",
    val population: Long = 0,       // geocoding only, for search ranking
    val featureCode: String = "",   // geocoding only: PPLC/PPLA = major city
    val note: String = "",          // user remark, e.g. 妈家 (care reminders)
) {
    val displayName: String get() = name
    val regionText: String
        get() = listOf(province, city).filter { it.isNotBlank() && it != name }
            .distinct().joinToString(" · ")
}

enum class SkyKind { CLEAR, CLOUDY, OVERCAST, RAIN, THUNDER, SNOW, FOG, NIGHT }

/** Domestic data source choice (global cities always Open-Meteo). */
enum class DataSourceMode { MIXED, CMA_ONLY, SOJSON_ONLY }

data class NowWeather(
    val temp: Double?,
    val feelsLike: Double?,
    val condition: String,
    val conditionCode: String?,
    val humidity: Double?,
    val windDir: String?,
    val windDirDeg: Double?,
    val windSpeed: Double?,      // m/s
    val pressure: Double?,       // hPa
    val precip: Double?,         // mm (last hour / accumulated as reported)
    val visibilityKm: Double?,
    val cloudCover: Double?,     // %
    val observedAt: String?,
)

data class HourForecast(
    val timeLabel: String,
    val epochMs: Long?,
    val temp: Double?,
    val condition: String,
    val conditionCode: String?,
    val precipMm: Double?,
    val precipProb: Double?,
    val windSpeed: Double?,
    val humidity: Double?,
    val dateLabel: String = "",
    val pressure: Double? = null,
    val cloudCover: Double? = null,
    val visibilityKm: Double? = null,
    val windDirDeg: Double? = null,
    val feelsLike: Double? = null,
)

data class DayForecast(
    val dateLabel: String,
    val weekday: String,
    val dayCondition: String,
    val dayCode: String?,
    val nightCondition: String,
    val nightCode: String?,
    val high: Double?,
    val low: Double?,
    val dayWind: String?,
    val nightWind: String?,
    val extended: Boolean = false,  // day 8+ from Open-Meteo model forecast
    val precipMm: Double? = null,
)

data class WeatherWarning(
    val title: String,
    val level: String,       // 蓝色 / 黄色 / 橙色 / 红色 / ""
    val type: String,
    val content: String,
    val issuedAt: String?,
    val id: String,
)

data class AirQuality(
    val usAqi: Double?,
    val pm25: Double?,
    val pm10: Double?,
    val ozone: Double?,
    val no2: Double?,
    val so2: Double?,
    val co: Double?,
    val hourlyAqi: List<Double?> = emptyList(),
    val hourlyLabels: List<String> = emptyList(),
    val sourceLabel: String = "Open-Meteo",
    val standardLabel: String = "美国标准",
    val dailyAqi: List<Double?> = emptyList(),
)

data class WeatherBundle(
    val station: Station,
    val now: NowWeather,
    val hourly: List<HourForecast>,
    val daily: List<DayForecast>,
    val warnings: List<WeatherWarning>,
    val fetchedAtMs: Long,
    val air: AirQuality? = null,
    val forecastStale: Boolean = false,
    val staleNote: String? = null,
) {
    /** Weather condition only, no time-of-day override (sky scene handles time). */
    val conditionKind: SkyKind
        get() {
            val text = now.condition
            return when {
                text.contains("雷") -> SkyKind.THUNDER
                text.contains("雪") || text.contains("冰雹") -> SkyKind.SNOW
                text.contains("雨") -> SkyKind.RAIN
                text.contains("雾") || text.contains("霾") -> SkyKind.FOG
                text.contains("阴") -> SkyKind.OVERCAST
                text.contains("多云") -> SkyKind.CLOUDY
                text.contains("晴") -> SkyKind.CLEAR
                else -> SkyKind.CLOUDY
            }
        }

    val skyKind: SkyKind
        get() {
            val hour = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone(station.tz)
            ).get(java.util.Calendar.HOUR_OF_DAY)
            val night = hour >= 19 || hour < 6
            val kind = conditionKind
            return if (night && (kind == SkyKind.CLEAR || kind == SkyKind.CLOUDY)) {
                SkyKind.NIGHT
            } else kind
        }
}
