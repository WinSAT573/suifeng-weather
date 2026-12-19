package com.winset.weather.ui

import com.winset.weather.data.WeatherBundle
import kotlin.math.roundToInt

/** Format a Celsius value in the chosen unit. */
fun fmtTemp(celsius: Double?, fahrenheit: Boolean): String {
    if (celsius == null) return "--°"
    val v = if (fahrenheit) celsius * 9 / 5 + 32 else celsius
    return "${v.roundToInt()}°"
}

fun fmtTempDecimal(celsius: Double?, fahrenheit: Boolean): String {
    if (celsius == null) return "--"
    val v = if (fahrenheit) celsius * 9 / 5 + 32 else celsius
    return if (v == v.roundToInt().toDouble()) "${v.roundToInt()}" else String.format("%.1f", v)
}

/** One-line going-out advice from current feels-like + near-term precipitation. */
fun goingOutAdvice(bundle: WeatherBundle): String {
    val feels = bundle.now.feelsLike ?: bundle.now.temp
    val condition = bundle.now.condition
    val adjusted = feels

    val clothing = when {
        adjusted == null -> null
        adjusted < 0 -> "羽绒服裹严实"
        adjusted < 5 -> "厚外套别省"
        adjusted < 10 -> "大衣或厚夹克"
        adjusted < 15 -> "薄外套正好"
        adjusted < 20 -> "长袖加薄外套"
        adjusted < 26 -> "短袖就行"
        adjusted < 32 -> "短袖短裤，注意防暑"
        else -> "尽量少在户外久待"
    }

    val precipSoon = bundle.hourly.take(6).any {
        (it.precipMm ?: 0.0) >= 0.1 || it.condition.contains("雨") || it.condition.contains("雪")
    }
    val rainingNow = condition.contains("雨") || condition.contains("雪")
    // Rain turning to snow later today changes the advice, not just
    // the umbrella: say so in the hero line.
    val transition = com.winset.weather.data.phaseTransition(bundle)
    val turnsSnow = transition != null &&
        transition.to == com.winset.weather.data.PrecipPhase.SNOW &&
        transition.atEpochMs - System.currentTimeMillis() < 18 * 3600_000L
    val snowWhen = transition?.let {
        val hour = java.util.Calendar.getInstance(
            java.util.TimeZone.getTimeZone("Asia/Shanghai")
        ).apply { timeInMillis = it.atEpochMs }.get(java.util.Calendar.HOUR_OF_DAY)
        when (hour) {
            in 5..11 -> "上午"
            in 12..17 -> "下午"
            else -> "今晚"
        }
    } ?: "下午"
    val umbrella = when {
        condition.contains("雨夹雪") -> "带伞，路面防滑"
        condition.contains("雪") -> "路面防滑"
        rainingNow && turnsSnow -> "带伞，${snowWhen}转雪防滑"
        rainingNow -> "带伞"
        precipSoon -> "记得带伞"
        else -> "不用带伞"
    }

    val wind = bundle.now.windSpeed
    val windNote = if ((wind ?: 0.0) >= 8.0) "，风大注意防风" else ""

    return listOfNotNull(umbrella, clothing).joinToString("；") + windNote + "。"
}

/** Dew point (Magnus formula), a calculated value — label it as such in UI. */
fun dewPoint(tempC: Double?, humidityPct: Double?): Double? {
    if (tempC == null || humidityPct == null || humidityPct <= 0) return null
    val a = 17.27
    val b = 237.7
    val alpha = (a * tempC) / (b + tempC) + kotlin.math.ln(humidityPct / 100.0)
    return (b * alpha) / (a - alpha)
}

/** Sunrise/sunset (NOAA approximation), calculated values — label as such. */
fun sunTimes(lat: Double, lon: Double, tzId: String = "Asia/Shanghai"): Pair<String, String>? {
    val tz = java.util.TimeZone.getTimeZone(tzId)
    val cal = java.util.Calendar.getInstance(tz)
    val dayOfYear = cal.get(java.util.Calendar.DAY_OF_YEAR)
    val lngHour = lon / 15.0
    fun calc(isSunrise: Boolean): String? {
        val t = dayOfYear + ((if (isSunrise) 6.0 else 18.0) - lngHour) / 24.0
        val m = (0.9856 * t) - 3.289
        var l = m + (1.916 * sinDeg(m)) + (0.020 * sinDeg(2 * m)) + 282.634
        l = norm360(l)
        var ra = Math.toDegrees(kotlin.math.atan(0.91764 * kotlin.math.tan(Math.toRadians(l))))
        ra = norm360(ra)
        ra += (kotlin.math.floor(l / 90) * 90 - kotlin.math.floor(ra / 90) * 90)
        ra /= 15.0
        val sinDec = 0.39782 * sinDeg(l)
        val cosDec = kotlin.math.cos(kotlin.math.asin(sinDec))
        val cosH = (cosDeg(90.833) - (sinDec * sinDeg(lat))) / (cosDec * cosDeg(lat))
        if (cosH > 1 || cosH < -1) return null
        var h = if (isSunrise) 360 - Math.toDegrees(kotlin.math.acos(cosH))
        else Math.toDegrees(kotlin.math.acos(cosH))
        h /= 15.0
        val localT = h + ra - (0.06571 * t) - 6.622
        var ut = localT - lngHour
        ut = ((ut % 24) + 24) % 24
        val offsetH = tz.getOffset(System.currentTimeMillis()) / 3600000.0
        val local = ((ut + offsetH) % 24 + 24) % 24
        val hh = local.toInt()
        val mm = ((local - hh) * 60).toInt()
        return String.format("%02d:%02d", hh, mm)
    }
    val rise = calc(true) ?: return null
    val set = calc(false) ?: return null
    return rise to set
}

private fun sinDeg(d: Double) = kotlin.math.sin(Math.toRadians(d))
private fun cosDeg(d: Double) = kotlin.math.cos(Math.toRadians(d))
private fun norm360(d: Double): Double {
    var v = d % 360
    if (v < 0) v += 360
    return v
}

/**
 * 预警翻译器: turn an official warning into at most 3 plain action items
 * by type template. Actions are generic precautions for that warning type;
 * they never invent a risk the original does not mention, and the card
 * still expands to the full official text.
 */
fun warningActions(warning: com.winset.weather.data.WeatherWarning, hour: Int): List<String> {
    val text = warning.type + warning.title + warning.content
    val night = hour >= 17 || hour < 6
    val actions = when {
        listOf("地质灾害", "滑坡", "泥石流", "崩塌").any { text.contains(it) } -> listOf(
            if (night) "今晚别去山区" else "别去山区和沟谷",
            "避开边坡、沟谷和临山路段",
            "临睡前看一眼更新",
        )
        text.contains("山洪") -> listOf(
            "别去山区河道和沟谷",
            "避开低洼和临水路段",
            "留意后续更新",
        )
        listOf("暴雨", "强降水", "内涝", "积水").any { text.contains(it) } -> listOf(
            "出门带伞，避开低洼积水路段",
            "别在桥下、涵洞等低处停留",
            "留意后续更新",
        )
        listOf("雷电", "雷暴", "强对流").any { text.contains(it) } -> listOf(
            "避免在户外空旷处停留",
            "远离大树和金属构筑物",
            "留意后续更新",
        )
        text.contains("冰雹") -> listOf(
            "尽量待在室内，远离窗边",
            "车辆尽量停到遮蔽处",
            "留意后续更新",
        )
        listOf("台风", "大风", "阵风").any { text.contains(it) } -> listOf(
            "收好阳台和窗外物品",
            "远离广告牌、大树和临时搭建物",
            "留意后续更新",
        )
        listOf("暴雪", "大雪", "道路结冰", "冰冻").any { text.contains(it) } -> listOf(
            "出门防滑，慢行",
            "开车拉大车距",
            "加衣保暖，留意更新",
        )
        listOf("寒潮", "低温", "霜冻", "冷空气").any { text.contains(it) } -> listOf(
            "加衣保暖，注意手脚防冻",
            "关好门窗，留意水管防冻",
            "留意后续更新",
        )
        listOf("大雾", "浓雾", "雾").any { text.contains(it) } -> listOf(
            "开车慢行，开雾灯",
            "拉大车距，别急刹",
            "留意后续更新",
        )
        text.contains("高温") -> listOf(
            "避开正午户外久待",
            "多喝水，注意防暑",
            "留意后续更新",
        )
        text.contains("沙尘") -> listOf(
            "出门戴口罩，关好门窗",
            "开车慢行，注意能见度",
            "留意后续更新",
        )
        text.contains("干旱") -> listOf(
            "注意节约用水",
            "留意后续更新",
        )
        text.contains("雨") -> listOf(
            "出门带伞",
            "避开积水路段",
            "留意后续更新",
        )
        else -> listOf(
            "留意天气变化，提前安排出行",
            "点开查看官方原文",
        )
    }
    return actions.distinct().take(3)
}

data class LaundryWindow(
    val startHour: Int,
    val endHour: Int,
    val collectByHour: Int,
    val reason: String,
)

/**
 * 晾衣窗口: score today's remaining 3-hourly slots (humidity, wind, cloud,
 * precipitation, temperature) and return the best contiguous dry window.
 * Null when there is no usable window (all-day rain / high humidity /
 * no hourly data) so the card hides instead of nagging.
 */
fun laundryWindow(bundle: WeatherBundle, nowMs: Long = System.currentTimeMillis()): LaundryWindow? {
    val tz = java.util.TimeZone.getTimeZone(bundle.station.tz)
    val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = nowMs }
    val todayY = cal.get(java.util.Calendar.YEAR)
    val todayD = cal.get(java.util.Calendar.DAY_OF_YEAR)
    val nowHour = cal.get(java.util.Calendar.HOUR_OF_DAY)

    data class Slot(val start: Int, val score: Double, val humidity: Double?, val wind: Double?, val cloud: Double?)
    val slots = bundle.hourly.mapNotNull { h ->
        val epoch = h.epochMs ?: return@mapNotNull null
        val c = java.util.Calendar.getInstance(tz).apply { timeInMillis = epoch }
        if (c.get(java.util.Calendar.YEAR) != todayY ||
            c.get(java.util.Calendar.DAY_OF_YEAR) != todayD
        ) return@mapNotNull null
        val start = c.get(java.util.Calendar.HOUR_OF_DAY)
        if (start < 6 || start > 17) return@mapNotNull null
        if (start + 3 <= nowHour) return@mapNotNull null // already over
        val wet = (h.precipMm ?: 0.0) >= 0.1 ||
            h.condition.contains("雨") || h.condition.contains("雪")
        if (wet) return@mapNotNull Slot(start, -1.0, h.humidity, h.windSpeed, h.cloudCover)
        var score = 100.0
        val hum = h.humidity
        if (hum != null) score -= when {
            hum >= 90 -> 70.0
            hum >= 80 -> 45.0
            hum >= 70 -> 25.0
            hum >= 60 -> 12.0
            else -> 0.0
        }
        val cloud = h.cloudCover
        if (cloud != null) score -= when {
            cloud >= 90 -> 35.0
            cloud >= 70 -> 20.0
            cloud >= 40 -> 8.0
            else -> 0.0
        }
        val wind = h.windSpeed
        if (wind != null) score -= when {
            wind < 0.5 -> 15.0        // still air dries slowly
            wind <= 5.5 -> 0.0        // ideal breeze
            wind <= 8.0 -> 12.0
            else -> 30.0              // too windy, clothes at risk
        }
        val temp = h.temp
        if (temp != null && temp < 5) score -= 15.0
        if (hum == null && cloud == null) score -= 20.0 // unknown, be conservative
        Slot(start, score, hum, wind, cloud)
    }.sortedBy { it.start }.distinctBy { it.start }
    if (slots.isEmpty()) return null

    // Best contiguous run of good slots (score >= 55), prefer longer/higher.
    var best: List<Slot>? = null
    var bestValue = 0.0
    var run = mutableListOf<Slot>()
    fun flush() {
        if (run.isNotEmpty()) {
            val value = run.sumOf { it.score } + run.size * 20.0
            if (value > bestValue) { bestValue = value; best = run.toList() }
        }
        run = mutableListOf()
    }
    for (slot in slots) {
        if (slot.score >= 55.0 && (run.isEmpty() || slot.start == run.last().start + 3)) {
            run += slot
        } else {
            flush()
            if (slot.score >= 55.0) run += slot
        }
    }
    flush()
    val window = best ?: return null
    val startHour = maxOf(window.first().start, nowHour)
    val endHour = window.last().start + 3
    if (endHour - startHour < 2) return null
    // Collect before the next wet slot, and by early evening at the latest.
    val nextWet = slots.firstOrNull { it.start >= endHour && it.score < 0 }
    val collectBy = minOf(nextWet?.start ?: 18, 18).coerceAtLeast(endHour)
    val avgHum = window.mapNotNull { it.humidity }.average().takeIf { !it.isNaN() }
    val avgCloud = window.mapNotNull { it.cloud }.average().takeIf { !it.isNaN() }
    val reason = when {
        avgHum != null && avgHum < 60 -> "湿度低，干得快"
        avgCloud != null && avgCloud < 40 -> "日照好，适合晾晒"
        else -> "无雨微风，适合晾晒"
    }
    return LaundryWindow(startHour, endHour, collectBy, reason)
}

/** One care-summary line for a remarked city, e.g. 妈家. */
fun careLine(note: String, bundle: WeatherBundle): String {
    val today = bundle.daily.firstOrNull()
    val tempText = listOfNotNull(
        bundle.now.temp?.let { "${it.roundToInt()}°" },
        today?.let { "最高 ${fmtTemp(it.high, false)}" },
    ).joinToString("，")
    val condition = bundle.now.condition.ifBlank { today?.dayCondition ?: "" }
    val tips = mutableListOf<String>()
    val low = today?.low ?: bundle.now.temp
    if (low != null && low <= 5) tips += "记得让她加衣"
    else if (low != null && low <= 12) tips += "提醒添件外套"
    if (condition.contains("雨") || condition.contains("雪") ||
        (today?.dayCondition?.contains("雨") == true)
    ) tips += "出门带伞"
    if (bundle.warnings.isNotEmpty()) tips += "有${bundle.warnings.first().type}预警，留意一下"
    val head = "$note（${bundle.station.name}）$tempText $condition".trim()
    return if (tips.isEmpty()) head else "$head，${tips.joinToString("，")}"
}

data class LifeIndices(
    val clothing: String,
    val clothingDetail: String,
    val uvLevel: String,
    val uvDetail: String,
    val carWash: String,
    val carWashDetail: String,
    val exercise: String,
    val exerciseDetail: String,
)

/**
 * 生活指数: clothing (specific garments), UV level (estimated from solar
 * elevation + cloud cover — level only, never a fabricated exact index),
 * car wash (next-48h precipitation), and today's best exercise window
 * scored from hourly temperature / precipitation / wind / AQI.
 */
fun lifeIndices(bundle: WeatherBundle, nowMs: Long = System.currentTimeMillis()): LifeIndices {
    val tz = java.util.TimeZone.getTimeZone(bundle.station.tz)
    val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = nowMs }
    val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
    val feels = bundle.now.feelsLike ?: bundle.now.temp
    val condition = bundle.now.condition
    val wetToday = condition.contains("雨") || condition.contains("雪") ||
        bundle.hourly.take(8).any { (it.precipMm ?: 0.0) >= 0.1 || it.condition.contains("雨") || it.condition.contains("雪") }

    val clothing = when {
        feels == null -> "按体感添衣"
        feels < 0 -> "羽绒服 + 保暖内衣"
        feels < 5 -> "羽绒服 / 厚棉服 + 毛衣"
        feels < 10 -> "大衣 / 厚夹克 + 针织衫"
        feels < 15 -> "风衣 / 薄外套 + 长袖"
        feels < 20 -> "卫衣 / 薄外套 + 长裤"
        feels < 26 -> "短袖 + 薄长裤"
        feels < 32 -> "短袖短裤，透气面料"
        else -> "速干短袖，注意防暑"
    }
    val clothingDetail = listOfNotNull(
        when {
            feels == null -> null
            feels < 0 -> "围巾手套别落下"
            feels < 5 -> "下身加秋裤"
            feels < 10 -> "早晚偏凉"
            feels >= 32 -> "避开正午暴晒"
            else -> null
        },
        if (wetToday) "防水鞋 + 带伞" else null,
        if ((bundle.now.windSpeed ?: 0.0) >= 8.0) "外层选防风的" else null,
    ).joinToString("，").ifBlank { "体感舒适" }

    // UV estimate: solar elevation from latitude / day-of-year / hour,
    // damped by cloud cover. Level only, labeled 估算 in the UI.
    val lat = bundle.station.lat ?: 30.0
    val doy = cal.get(java.util.Calendar.DAY_OF_YEAR)
    val decl = -23.44 * cosDeg(360.0 / 365.0 * (doy + 10))
    val hourAngle = 15.0 * (hour + cal.get(java.util.Calendar.MINUTE) / 60.0 - 12.0)
    val sinElev = sinDeg(lat) * sinDeg(decl) + cosDeg(lat) * cosDeg(decl) * cosDeg(hourAngle)
    val cloud = (bundle.now.cloudCover ?: when {
        condition.contains("阴") || condition.contains("雨") || condition.contains("雪") -> 90.0
        condition.contains("多云") -> 55.0
        else -> 15.0
    }).coerceIn(0.0, 100.0)
    val uvScore = if (sinElev <= 0.02) 0.0
        else Math.pow(sinElev, 1.2) * (1.0 - cloud / 100.0 * 0.75)
    val uvLevel = when {
        uvScore < 0.06 -> "最弱"
        uvScore < 0.18 -> "弱"
        uvScore < 0.38 -> "中等"
        uvScore < 0.62 -> "强"
        else -> "很强"
    }
    val uvDetail = when (uvLevel) {
        "最弱", "弱" -> "无需特别防晒 · 估算"
        "中等" -> "外出可涂防晒 · 估算"
        "强" -> "防晒霜 + 遮阳帽 · 估算"
        else -> "尽量避开暴晒 · 估算"
    }

    val next48 = bundle.hourly.take(16)
    val rain48 = next48.any { (it.precipMm ?: 0.0) >= 0.1 || it.condition.contains("雨") || it.condition.contains("雪") }
    val rainSoon = bundle.hourly.take(4).any { (it.precipMm ?: 0.0) >= 0.1 || it.condition.contains("雨") || it.condition.contains("雪") }
    val aqi = bundle.air?.usAqi
    val (carWash, carWashDetail) = when {
        rainSoon -> "不宜" to "近几小时有降水"
        rain48 -> "较不宜" to "未来两天有降水"
        aqi != null && aqi > 150 -> "较不宜" to "空气较差，易落灰"
        condition.contains("雾") || condition.contains("霾") -> "较不宜" to "雾霾天洗了也易脏"
        else -> "适宜" to "未来两天无明显降水"
    }

    // Exercise window: best remaining slot today (3-hourly data).
    val todayY = cal.get(java.util.Calendar.YEAR)
    val todayD = cal.get(java.util.Calendar.DAY_OF_YEAR)
    data class ExSlot(val start: Int, val score: Double, val wet: Boolean)
    val exSlots = bundle.hourly.mapNotNull { h ->
        val epoch = h.epochMs ?: return@mapNotNull null
        val c = java.util.Calendar.getInstance(tz).apply { timeInMillis = epoch }
        if (c.get(java.util.Calendar.YEAR) != todayY ||
            c.get(java.util.Calendar.DAY_OF_YEAR) != todayD
        ) return@mapNotNull null
        val start = c.get(java.util.Calendar.HOUR_OF_DAY)
        if (start + 3 <= hour) return@mapNotNull null
        // Reasonable exercise hours only: the 3-hour window must end by
        // 22:00 and start no earlier than 05:00 — never recommend a
        // 23:00-26:00 run.
        if (start < 5 || start > 19) return@mapNotNull null
        val wet = (h.precipMm ?: 0.0) >= 0.1 || h.condition.contains("雨") || h.condition.contains("雪")
        var score = 100.0
        // Prefer morning / early-evening; penalize the edges of the day.
        score += when (start) {
            in 6..8 -> 10.0
            in 16..18 -> 10.0
            5, 19 -> -12.0
            in 11..14 -> -6.0
            else -> 0.0
        }
        if (wet) score -= 80.0
        val t = h.temp
        if (t != null) score -= when {
            t in 10.0..22.0 -> 0.0
            t in 5.0..27.0 -> 15.0
            t in 0.0..32.0 -> 35.0
            else -> 60.0
        }
        val w = h.windSpeed
        if (w != null) score -= when {
            w <= 5.5 -> 0.0
            w <= 8.0 -> 15.0
            w <= 10.8 -> 35.0
            else -> 60.0
        }
        if (aqi != null) score -= when {
            aqi <= 100 -> 0.0
            aqi <= 150 -> 20.0
            aqi <= 200 -> 45.0
            else -> 80.0
        }
        val hum = h.humidity
        if (hum != null && hum >= 85) score -= 12.0
        ExSlot(start, score, wet)
    }.sortedBy { it.start }.distinctBy { it.start }
    val bestEx = exSlots.maxByOrNull { it.score }
    fun fmtHour(h: Int): String =
        (if (h >= 24) "次日" else "") + "%02d:00".format(h % 24)
    val (exercise, exerciseDetail) = when {
        bestEx == null && bundle.hourly.isEmpty() -> "暂无数据" to "逐小时预报不可用"
        bestEx == null -> "不宜户外" to
            if (hour >= 22 || hour < 5) "太晚了，明早再运动" else "今天没有合适的运动时段"
        bestEx.score < 35 -> "不宜户外" to when {
            bestEx.wet -> "今天有降水，改室内活动"
            aqi != null && aqi > 150 -> "空气较差，减少户外运动"
            else -> "温度或风力不合适"
        }
        else -> {
            val start = maxOf(bestEx.start, hour)
            val level = if (bestEx.score >= 75) "适宜" else "较适宜"
            "${fmtHour(start)}–${fmtHour(bestEx.start + 3)}" to "$level · 今日最佳跑步时段"
        }
    }

    return LifeIndices(
        clothing, clothingDetail, uvLevel, uvDetail,
        carWash, carWashDetail, exercise, exerciseDetail,
    )
}
