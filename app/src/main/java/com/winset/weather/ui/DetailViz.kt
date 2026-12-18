package com.winset.weather.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.winset.weather.data.WeatherBundle
import kotlin.math.cos
import kotlin.math.sin

/** Per-metric visualizations (iOS-weather style), one distinct viz per metric. */

@Composable
fun MetricViz(bundle: WeatherBundle, kind: DetailKind, fahrenheit: Boolean) {
    Column {
    when (kind) {
        DetailKind.FEELS -> AxisChart(
            title = "逐小时体感温度", icon = "thermometer.medium",
            points = hourlyPoints(bundle) { it.feelsLike ?: it.temp }
                .map { it.copy(value = if (fahrenheit) it.value * 9 / 5 + 32 else it.value) },
            color = Color(0xFFE3A857), unit = "°", tzId = bundle.station.tz,
        )
        DetailKind.HUMIDITY -> Column {
            RingGauge("湿度", bundle.now.humidity, "%", Color(0xFF7FB2D9))
            Spacer(Modifier.height(18.dp))
            AxisChart("逐小时湿度", "humidity.fill",
                hourlyPoints(bundle) { it.humidity }, Color(0xFF7FB2D9), "%", tzId = bundle.station.tz)
        }
        DetailKind.WIND -> Column {
            WindCompass(bundle)
            Spacer(Modifier.height(18.dp))
            AxisChart("逐小时风速", "wind",
                hourlyPoints(bundle) { it.windSpeed }, Color(0xFF81D4FA), "\u202Fm/s", tzId = bundle.station.tz)
        }
        DetailKind.PRESSURE -> Column {
            PressureGauge(bundle.now.pressure)
            Spacer(Modifier.height(18.dp))
            AxisChart("逐小时气压", "gauge.with.dots.needle.50percent",
                hourlyPoints(bundle) { it.pressure }, Color(0xFFB39DDB), "\u202FhPa", tzId = bundle.station.tz)
        }
        DetailKind.PRECIP -> PrecipBars(bundle)
        DetailKind.VISIBILITY -> AxisChart(
            "逐小时能见度", "eye.fill",
            hourlyPoints(bundle) { it.visibilityKm }, Color(0xFFA5D6A7), "\u202Fkm", tzId = bundle.station.tz,
        )
        DetailKind.SUN -> SunArc(bundle)
        DetailKind.AQI -> AqiViz(bundle)
        DetailKind.CLOUD -> Column {
            RingGauge("总云量", bundle.now.cloudCover, "%", Color(0xFFCFD8DC))
            Spacer(Modifier.height(18.dp))
            AxisChart("逐小时云量", "cloud.fill",
                hourlyPoints(bundle) { it.cloudCover }, Color(0xFFCFD8DC), "%", tzId = bundle.station.tz)
        }
    }
    }
}

/** Segmented level scale with current segment highlighted (web-detail style). */
@Composable
fun LevelScale(bundle: WeatherBundle, kind: DetailKind) {
    val n = bundle.now
    val (labels, index) = when (kind) {
        DetailKind.VISIBILITY -> listOf("很差", "较差", "一般", "良好", "通透") to when {
            (n.visibilityKm ?: 0.0) < 1 -> 0; (n.visibilityKm ?: 0.0) < 4 -> 1
            (n.visibilityKm ?: 0.0) < 10 -> 2; (n.visibilityKm ?: 0.0) < 20 -> 3; else -> 4
        }
        DetailKind.HUMIDITY -> listOf("干燥", "舒适", "湿润", "潮湿") to when {
            (n.humidity ?: 0.0) < 30 -> 0; (n.humidity ?: 0.0) < 60 -> 1
            (n.humidity ?: 0.0) < 80 -> 2; else -> 3
        }
        DetailKind.WIND -> listOf("无风", "微风", "和风", "清风", "大风") to when {
            (n.windSpeed ?: 0.0) < 0.3 -> 0; (n.windSpeed ?: 0.0) < 3.4 -> 1
            (n.windSpeed ?: 0.0) < 8.0 -> 2; (n.windSpeed ?: 0.0) < 13.9 -> 3; else -> 4
        }
        DetailKind.PRESSURE -> listOf("低压", "偏低", "正常", "偏高", "高压") to when {
            (n.pressure ?: 1013.0) < 990 -> 0; (n.pressure ?: 1013.0) < 1005 -> 1
            (n.pressure ?: 1013.0) < 1020 -> 2; (n.pressure ?: 1013.0) < 1035 -> 3; else -> 4
        }
        DetailKind.CLOUD -> listOf("晴空", "少云", "多云", "阴沉", "满天云") to when {
            (n.cloudCover ?: 0.0) < 10 -> 0; (n.cloudCover ?: 0.0) < 40 -> 1
            (n.cloudCover ?: 0.0) < 70 -> 2; (n.cloudCover ?: 0.0) < 90 -> 3; else -> 4
        }
        DetailKind.AQI -> listOf("优", "良", "轻度", "中度", "重度", "严重") to when {
            (bundle.air?.usAqi ?: 0.0) <= 50 -> 0; (bundle.air?.usAqi ?: 0.0) <= 100 -> 1
            (bundle.air?.usAqi ?: 0.0) <= 150 -> 2; (bundle.air?.usAqi ?: 0.0) <= 200 -> 3
            (bundle.air?.usAqi ?: 0.0) <= 300 -> 4; else -> 5
        }
        DetailKind.FEELS -> listOf("严寒", "寒冷", "凉爽", "舒适", "炎热") to when {
            (n.feelsLike ?: 0.0) < 0 -> 0; (n.feelsLike ?: 0.0) < 10 -> 1
            (n.feelsLike ?: 0.0) < 20 -> 2; (n.feelsLike ?: 0.0) < 28 -> 3; else -> 4
        }
        DetailKind.PRECIP -> listOf("无雨", "小雨", "中雨", "大雨") to when {
            (n.precip ?: 0.0) < 0.1 -> 0; (n.precip ?: 0.0) < 2.5 -> 1
            (n.precip ?: 0.0) < 8.0 -> 2; else -> 3
        }
        DetailKind.SUN -> return
    }
    Column(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            labels.forEachIndexed { i, _ ->
                Box(
                    Modifier.weight(1f).height(6.dp)
                        .background(
                            if (i == index) Color.White else Color.White.copy(alpha = 0.18f),
                            androidx.compose.foundation.shape.RoundedCornerShape(3.dp),
                        )
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, label ->
                Text(
                    label,
                    color = if (i == index) TextPrimary else TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (i == index) FontWeight.Medium else FontWeight.Normal,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

/** Bottom info rows, web-detail style. */
@Composable
fun InfoRows(bundle: WeatherBundle, kind: DetailKind, fahrenheit: Boolean) {
    val n = bundle.now
    val rows: List<Pair<String, String>> = when (kind) {
        DetailKind.FEELS -> listOf(
            "实际气温" to fmtTemp(n.temp, fahrenheit),
            "体感温度" to fmtTemp(n.feelsLike, fahrenheit),
            "相对湿度" to (n.humidity?.let { "${it.toInt()}%" } ?: "--"),
            "风速" to (n.windSpeed?.let { String.format("%.1f\u202Fm/s", it) } ?: "--"),
        )
        DetailKind.HUMIDITY -> listOf(
            "相对湿度" to (n.humidity?.let { "${it.toInt()}%" } ?: "--"),
            "露点" to fmtTemp(dewPoint(n.temp, n.humidity), fahrenheit),
            "气温" to fmtTemp(n.temp, fahrenheit),
        )
        DetailKind.WIND -> listOf(
            "风向" to (n.windDir ?: "--"),
            "风速" to (n.windSpeed?.let { String.format("%.1f\u202Fm/s", it) } ?: "--"),
            "风力" to windScaleText(n.windSpeed),
            "风向角" to (n.windDirDeg?.let { "${it.toInt()}°" } ?: "--"),
        )
        DetailKind.PRESSURE -> listOf(
            "海平面气压" to (n.pressure?.let { "${it.toInt()}\u202FhPa" } ?: "--"),
            "标准气压" to "1013\u202FhPa",
            "趋势" to when {
                (n.pressure ?: 0.0) >= 1020 -> "高压稳定"
                (n.pressure ?: 9999.0) <= 1000 -> "低压，可能降水"
                else -> "正常"
            },
        )
        DetailKind.PRECIP -> listOf(
            "当前降水" to (n.precip?.let { String.format("%.1f\u202Fmm", it) } ?: "--"),
            "未来 24 小时" to String.format("%.1f\u202Fmm", bundle.hourly.take(8).sumOf { it.precipMm ?: 0.0 }),
            "天气" to n.condition,
        )
        DetailKind.VISIBILITY -> listOf(
            "能见度" to (n.visibilityKm?.let { String.format("%.1f\u202Fkm", it) } ?: "--"),
            "等级" to visibilityText(n.visibilityKm),
            "天气" to n.condition,
        )
        DetailKind.CLOUD -> listOf(
            "总云量" to (n.cloudCover?.let { "${it.toInt()}%" } ?: "--"),
            "等级" to cloudText(n.cloudCover),
            "天气" to n.condition,
        )
        DetailKind.AQI -> listOf(
            "AQI" to (bundle.air?.usAqi?.let { "${it.toInt()} ${aqiLevelText(it)}" } ?: "--"),
            "PM2.5" to (bundle.air?.pm25?.let { "${it.toInt()}\u202Fµg/m³" } ?: "--"),
            "PM10" to (bundle.air?.pm10?.let { "${it.toInt()}\u202Fµg/m³" } ?: "--"),
            "更新时间" to (bundle.now.observedAt ?: "--"),
        )
        DetailKind.SUN -> {
            val sun = if (bundle.station.lat != null && bundle.station.lon != null)
                sunTimes(bundle.station.lat, bundle.station.lon, bundle.station.tz) else null
            if (sun == null) emptyList() else {
                fun toMin(s: String) = s.substringBefore(":").toInt() * 60 + s.substringAfter(":").toInt()
                val noon = (toMin(sun.first) + toMin(sun.second)) / 2
                val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone(bundle.station.tz))
                val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
                val toSet = toMin(sun.second) - nowMin
                listOf(
                    "日出" to sun.first,
                    "正午（太阳最高）" to String.format("%02d:%02d", noon / 60, noon % 60),
                    "日落" to sun.second,
                    "距日落" to if (toSet > 0) "${toSet / 60} 小时 ${toSet % 60} 分" else "已日落",
                    "白昼时长" to "${(toMin(sun.second) - toMin(sun.first)) / 60} 小时 ${(toMin(sun.second) - toMin(sun.first)) % 60} 分",
                )
            }
        }
    }
    if (rows.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        rows.forEachIndexed { i, (label, value) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, color = TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                Text(value, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            if (i != rows.lastIndex) {
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.12f)))
            }
        }
    }
}

/** One real data point: epoch (when known), axis label, value. */
data class ChartPoint(val epochMs: Long?, val label: String, val value: Double)

/**
 * Hourly points in true chronological order (sorted by epoch, deduped),
 * windowed to the next ~48 hours so the axis stays readable and honest.
 */
private fun hourlyPoints(
    bundle: WeatherBundle,
    value: (com.winset.weather.data.HourForecast) -> Double?,
): List<ChartPoint> {
    val sorted = bundle.hourly
        .sortedBy { it.epochMs ?: Long.MAX_VALUE }
        .distinctBy { it.epochMs ?: it.timeLabel.hashCode().toLong() }
    val firstEpoch = sorted.firstOrNull()?.epochMs
    val windowed = if (firstEpoch != null) {
        sorted.filter { (it.epochMs ?: firstEpoch) <= firstEpoch + 48L * 3600_000L }
    } else sorted.take(17)
    return windowed.mapNotNull { hf ->
        value(hf)?.let { ChartPoint(hf.epochMs, hf.timeLabel, it) }
    }
}

/**
 * Detail chart with real axes: monotone-cubic curve through the actual data
 * points (Fritsch-Carlson, never overshoots between points), gradient fill,
 * nice-number y ticks with unit, faint gridlines, x ticks in true time
 * order aligned to clock hours with the date shown at day boundaries, and
 * a marked current point.
 */
@Composable
private fun AxisChart(
    title: String,
    icon: String,
    points: List<ChartPoint>,
    color: Color,
    unit: String,
    bars: Boolean = false,
    tzId: String = "Asia/Shanghai",
) {
    Column(Modifier.fillMaxWidth()) {
        CardTitle(icon, title)
        Spacer(Modifier.height(10.dp))
        val pts = points.sortedBy { it.epochMs ?: Long.MAX_VALUE }
        if (pts.size < 2) {
            Text("趋势数据暂不可用", color = TextSecondary, fontSize = 15.sp)
            return@Column
        }
        Row(Modifier.fillMaxWidth()) {
            Text("最高 ${fmtNum(pts.maxOf { it.value })}$unit", color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text("当前 ${fmtNum(pts.first().value)}$unit", color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("最低 ${fmtNum(pts.minOf { it.value })}$unit", color = TextSecondary, fontSize = 12.sp)
        }
        Spacer(Modifier.height(4.dp))
        val measurer = rememberTextMeasurer()
        val axisStyle = TextStyle(color = TextSecondary, fontSize = 11.sp)
        Canvas(Modifier.fillMaxWidth().height(196.dp)) {
            val leftPad = 46.dp.toPx()
            val rightPad = 10.dp.toPx()
            val topPad = 12.dp.toPx()
            val bottomPad = 30.dp.toPx()
            val plotW = size.width - leftPad - rightPad
            val plotH = size.height - topPad - bottomPad
            val bottom = topPad + plotH

            // X scale by real time when epochs exist, else by index.
            val hasEpoch = pts.all { it.epochMs != null }
            val x0 = if (hasEpoch) pts.first().epochMs!!.toDouble() else 0.0
            val x1 = if (hasEpoch) pts.last().epochMs!!.toDouble() else (pts.size - 1).toDouble()
            fun xOf(i: Int): Float {
                val xv = if (hasEpoch) pts[i].epochMs!!.toDouble() else i.toDouble()
                return leftPad + ((xv - x0) / (x1 - x0).coerceAtLeast(1.0)).toFloat() * plotW
            }
            fun xAtEpoch(epoch: Long): Float =
                leftPad + ((epoch - x0) / (x1 - x0).coerceAtLeast(1.0)).toFloat() * plotW

            // Y scale: nice-number ticks covering the data (bars start at 0).
            var lo = pts.minOf { it.value }
            var hi = pts.maxOf { it.value }
            if (bars) lo = minOf(lo, 0.0)
            if (hi - lo < 1e-6) { hi += 0.5; lo -= 0.5 }
            val step = niceStep((hi - lo) / 4.0)
            val yMin = kotlin.math.floor(lo / step) * step
            val yMax = kotlin.math.ceil(hi / step) * step
            fun yOf(v: Double): Float =
                bottom - ((v - yMin) / (yMax - yMin)).toFloat() * plotH

            // Gridlines + y tick labels (with unit on the top tick).
            var tick = yMin
            while (tick <= yMax + step * 0.01) {
                val gy = yOf(tick)
                drawLine(
                    Color.White.copy(alpha = if (tick == yMin) 0.22f else 0.09f),
                    Offset(leftPad, gy), Offset(leftPad + plotW, gy), 1f,
                )
                val label = fmtTick(tick, step) + if (tick >= yMax - step * 0.01) unit else ""
                val layout = measurer.measure(label, axisStyle)
                drawText(
                    layout,
                    topLeft = Offset(leftPad - layout.size.width - 6.dp.toPx(), gy - layout.size.height / 2f),
                )
                tick += step
            }
            // Y axis line.
            drawLine(
                Color.White.copy(alpha = 0.22f),
                Offset(leftPad, topPad), Offset(leftPad, bottom), 1f,
            )

            val offsets = pts.indices.map { Offset(xOf(it), yOf(pts[it].value)) }
            if (bars) {
                val slot = if (pts.size > 1) {
                    (offsets[1].x - offsets[0].x).coerceAtLeast(6f)
                } else 24f
                val barW = (slot * 0.55f).coerceIn(4f, 26f)
                offsets.forEach { o ->
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(color, color.copy(alpha = 0.45f)),
                            startY = o.y, endY = bottom,
                        ),
                        topLeft = Offset(o.x - barW / 2, o.y),
                        size = Size(barW, (bottom - o.y).coerceAtLeast(2f)),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
                    )
                }
            } else {
                val line = monotonePath(offsets)
                val fill = Path().apply {
                    addPath(line)
                    lineTo(offsets.last().x, bottom); lineTo(offsets.first().x, bottom); close()
                }
                drawPath(
                    fill,
                    Brush.verticalGradient(
                        listOf(color.copy(alpha = 0.34f), color.copy(alpha = 0.02f)),
                        startY = topPad, endY = bottom,
                    ),
                )
                drawPath(line, color, style = Stroke(2.6f, cap = StrokeCap.Round))
                // Real data points, small and honest.
                offsets.forEach { o ->
                    drawCircle(Color.White.copy(alpha = 0.75f), 2.6f, o)
                }
                // Min / max dots.
                val maxI = pts.indices.maxByOrNull { pts[it].value } ?: 0
                val minI = pts.indices.minByOrNull { pts[it].value } ?: 0
                drawCircle(Color.White, 4f, offsets[maxI])
                drawCircle(Color.White, 4f, offsets[minI])
            }
            // Current point marker (first = nearest forecast point).
            drawCircle(color.copy(alpha = 0.30f), 11f, offsets.first())
            drawCircle(Color.White, 5.5f, offsets.first())
            drawCircle(color, 3.4f, offsets.first())

            // X ticks: clock-aligned hours with date at day boundaries,
            // strictly increasing left to right.
            val xTicks: List<Pair<Float, String>> = if (hasEpoch) {
                val tz = java.util.TimeZone.getTimeZone(tzId)
                val spanH = (x1 - x0) / 3600_000.0
                val stepH = when { spanH <= 30 -> 6L; spanH <= 60 -> 12L; else -> 24L }
                val cal = java.util.Calendar.getInstance(tz).apply {
                    timeInMillis = pts.first().epochMs!!
                    set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }
                // Advance to the next step-aligned hour.
                while (cal.timeInMillis < pts.first().epochMs!! ||
                    cal.get(java.util.Calendar.HOUR_OF_DAY) % stepH.toInt() != 0
                ) cal.add(java.util.Calendar.HOUR_OF_DAY, 1)
                val out = mutableListOf<Pair<Float, String>>()
                var first = true
                while (cal.timeInMillis <= pts.last().epochMs!!) {
                    val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
                    val label = if (hour == 0 || first) {
                        "${cal.get(java.util.Calendar.MONTH) + 1}/${cal.get(java.util.Calendar.DAY_OF_MONTH)} ${hour}时"
                    } else "${hour}时"
                    out += xAtEpoch(cal.timeInMillis) to label
                    first = false
                    cal.add(java.util.Calendar.HOUR_OF_DAY, stepH.toInt())
                }
                out
            } else {
                val idx = listOf(0, pts.size / 4, pts.size / 2, pts.size * 3 / 4, pts.lastIndex)
                    .distinct().filter { it in pts.indices }
                idx.map { xOf(it) to pts[it].label }
            }
            for ((tx, label) in xTicks) {
                drawLine(
                    Color.White.copy(alpha = 0.18f),
                    Offset(tx, bottom), Offset(tx, bottom + 5.dp.toPx()), 1f,
                )
                val layout = measurer.measure(label, axisStyle)
                val lx = (tx - layout.size.width / 2f)
                    .coerceIn(0f, size.width - layout.size.width)
                drawText(layout, topLeft = Offset(lx, bottom + 8.dp.toPx()))
            }
        }
    }
}

private fun fmtNum(v: Double): String =
    if (v == v.toInt().toDouble()) "${v.toInt()}" else String.format("%.1f", v)

/** Nice axis step: 1/2/5 x 10^n. */
private fun niceStep(raw: Double): Double {
    if (raw <= 0) return 1.0
    val mag = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(raw)))
    val norm = raw / mag
    val nice = when { norm < 1.5 -> 1.0; norm < 3.5 -> 2.0; norm < 7.5 -> 5.0; else -> 10.0 }
    return nice * mag
}

private fun fmtTick(v: Double, step: Double): String = when {
    step >= 1.0 -> "${v.toInt()}"
    step >= 0.1 -> String.format("%.1f", v)
    else -> String.format("%.2f", v)
}

/**
 * Fritsch-Carlson monotone cubic: smooth through every data point and
 * mathematically unable to overshoot between neighbouring points, so the
 * curve never invents peaks or dips the data does not contain.
 */
private fun monotonePath(pts: List<Offset>): Path {
    val path = Path()
    if (pts.isEmpty()) return path
    path.moveTo(pts[0].x, pts[0].y)
    if (pts.size == 2) {
        path.lineTo(pts[1].x, pts[1].y)
        return path
    }
    val n = pts.size
    val dx = FloatArray(n - 1) { (pts[it + 1].x - pts[it].x).coerceAtLeast(0.001f) }
    val slope = FloatArray(n - 1) { (pts[it + 1].y - pts[it].y) / dx[it] }
    val m = FloatArray(n)
    m[0] = slope[0]
    m[n - 1] = slope[n - 2]
    for (i in 1 until n - 1) {
        m[i] = if (slope[i - 1] * slope[i] <= 0f) 0f else (slope[i - 1] + slope[i]) / 2f
    }
    for (i in 0 until n - 1) {
        if (slope[i] == 0f) {
            m[i] = 0f; m[i + 1] = 0f
        } else {
            val a = m[i] / slope[i]
            val b = m[i + 1] / slope[i]
            val s = a * a + b * b
            if (s > 9f) {
                val t = 3f / kotlin.math.sqrt(s)
                m[i] = t * a * slope[i]
                m[i + 1] = t * b * slope[i]
            }
        }
    }
    for (i in 0 until n - 1) {
        val c1 = Offset(pts[i].x + dx[i] / 3f, pts[i].y + m[i] * dx[i] / 3f)
        val c2 = Offset(pts[i + 1].x - dx[i] / 3f, pts[i + 1].y - m[i + 1] * dx[i] / 3f)
        path.cubicTo(c1.x, c1.y, c2.x, c2.y, pts[i + 1].x, pts[i + 1].y)
    }
    return path
}

/** Ring gauge for percentage metrics (humidity / cloud cover). */
@Composable
private fun RingGauge(title: String, pct: Double?, unit: String, color: Color) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        CardTitle("chart.bar.fill", title)
        Spacer(Modifier.height(14.dp))
        Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 15.dp.toPx()
                val inset = stroke / 2 + 4f
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(
                    Color.White.copy(alpha = 0.13f), 135f, 270f, false,
                    topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
                val frac = ((pct ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
                if (frac > 0f) drawArc(
                    Brush.sweepGradient(listOf(color.copy(alpha = 0.55f), color)),
                    135f, 270f * frac, false,
                    topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    pct?.let { "${it.toInt()}$unit" } ?: "--",
                    color = TextPrimary, fontSize = 40.sp, fontWeight = FontWeight.Light, style = WeatherType.Tabular,
                )
                Text(title, color = TextSecondary, fontSize = 13.sp)
            }
        }
    }
}

/** Barometric gauge: 960-1060\u202FhPa arc with ticks and needle. */
@Composable
private fun PressureGauge(pressure: Double?) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        CardTitle("gauge.with.dots.needle.50percent", "气压表")
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.fillMaxWidth().height(150.dp)) {
                val cx = size.width / 2; val cy = size.height - 12f
                val r = minOf(size.width / 2, size.height) - 26f
                fun pt(deg: Double, rad: Float): Offset {
                    val a = Math.toRadians(deg)
                    return Offset(cx + (rad * cos(a)).toFloat(), cy - (rad * sin(a)).toFloat())
                }
                // arc 180..0 maps 960..1060
                for (i in 0..20) {
                    val deg = 180.0 - i * 9.0
                    val major = i % 5 == 0
                    drawLine(
                        Color.White.copy(alpha = if (major) 0.55f else 0.22f),
                        pt(deg, r - if (major) 18f else 10f), pt(deg, r),
                        strokeWidth = if (major) 2.4f else 1.4f,
                    )
                }
                drawArc(
                    Color.White.copy(alpha = 0.16f), 180f, 180f, false,
                    topLeft = Offset(cx - r, cy - r), size = Size(r * 2, r * 2),
                    style = Stroke(7f, cap = StrokeCap.Round),
                )
                val frac = (((pressure ?: 1013.0) - 960.0) / 100.0).coerceIn(0.0, 1.0)
                drawArc(
                    Color(0xFFB39DDB), 180f, (180.0 * frac).toFloat(), false,
                    topLeft = Offset(cx - r, cy - r), size = Size(r * 2, r * 2),
                    style = Stroke(7f, cap = StrokeCap.Round),
                )
                val needleDeg = 180.0 - frac * 180.0
                drawLine(Color.White, Offset(cx, cy), pt(needleDeg, r - 34f), 3.4f, cap = StrokeCap.Round)
                drawCircle(Color.White, 6f, Offset(cx, cy))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            pressure?.let { "${it.toInt()}\u202FhPa" } ?: "--",
            color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Light, style = WeatherType.Tabular,
            maxLines = 1, softWrap = false,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Text("960 低压", color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text("1013 标准", color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text("1060 高压", color = TextSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun PrecipBars(bundle: WeatherBundle) {
    val points = hourlyPoints(bundle) { it.precipMm }
    val probs = bundle.hourly.mapNotNull { it.precipProb }
    Column(Modifier.fillMaxWidth()) {
        if (points.isEmpty() || points.all { it.value <= 0.0 }) {
            CardTitle("umbrella.fill", "逐小时降水量")
            Spacer(Modifier.height(14.dp))
            Text("未来时段无明显降水", color = TextSecondary, fontSize = 15.sp)
            return@Column
        }
        AxisChart(
            "逐小时降水量", "umbrella.fill", points,
            Color(0xFF7FB2D9), "\u202Fmm", bars = true, tzId = bundle.station.tz,
        )
        val maxProb = probs.maxOrNull()
        if (maxProb != null) {
            Spacer(Modifier.height(2.dp))
            Text("最高降水概率 ${maxProb.toInt()}%", color = TextSecondary, fontSize = 12.sp)
        }
    }
}


/**
 * Device heading: azimuth (deg from magnetic north, clockwise) of the
 * direction the user faces, from raw accelerometer + magnetometer vectors
 * in device coordinates — no rotation-matrix sign ambiguity:
 *   up      = normalize(accelerometer)          (at rest it points up)
 *   north   = horizontal component of the magnetic field, normalized
 *   east    = north x up
 *   facing  = device (0,1,-1): top edge + back-of-phone. Its horizontal
 *             projection points along the facing azimuth at ANY tilt
 *             (flat: top edge dominates; upright: back dominates), which
 *             is exactly where plain getOrientation azimuth degenerates
 *             and spins when the phone is held upright.
 *   heading = atan2(facing . east, facing . north)
 * Face north -> 0 (north label up); face east -> 90 (east label up).
 * Strong vector low-pass + circular smoothing + 0.5-degree dead zone.
 * Low magnetometer accuracy -> heading null (static north-up) and
 * calibrationNeeded, rather than a dial that wanders. Magnetic north;
 * declination (a few degrees in China) is ignored.
 */
private class HeadingState(val heading: Float?, val calibrationNeeded: Boolean)

@Composable
private fun rememberDeviceHeading(): HeadingState {
    val context = LocalContext.current
    var state by remember { mutableStateOf(HeadingState(null, false)) }
    DisposableEffect(context) {
        val manager = context.getSystemService(android.hardware.SensorManager::class.java)
        val magnetic = manager?.getDefaultSensor(android.hardware.Sensor.TYPE_MAGNETIC_FIELD)
        val accel = manager?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
        if (manager == null || magnetic == null || accel == null) {
            return@DisposableEffect onDispose { }
        }
        var accelVec: FloatArray? = null
        var magVec: FloatArray? = null
        var smoothed: Float? = null
        var unreliable = false
        fun lowPass(prev: FloatArray?, next: FloatArray, alpha: Float): FloatArray =
            if (prev == null) next.clone()
            else FloatArray(3) { prev[it] + (next[it] - prev[it]) * alpha }
        fun publish() {
            if (unreliable) {
                if (state.heading != null || !state.calibrationNeeded) {
                    state = HeadingState(null, true)
                }
                smoothed = null
                return
            }
            val a = accelVec ?: return
            val m = magVec ?: return
            val aLen = kotlin.math.sqrt(a[0]*a[0] + a[1]*a[1] + a[2]*a[2])
            if (aLen < 1f) return
            val up = floatArrayOf(a[0]/aLen, a[1]/aLen, a[2]/aLen)
            val mDotUp = m[0]*up[0] + m[1]*up[1] + m[2]*up[2]
            var north = floatArrayOf(m[0]-mDotUp*up[0], m[1]-mDotUp*up[1], m[2]-mDotUp*up[2])
            val nLen = kotlin.math.sqrt(north[0]*north[0] + north[1]*north[1] + north[2]*north[2])
            if (nLen < 1f) return
            north = floatArrayOf(north[0]/nLen, north[1]/nLen, north[2]/nLen)
            val east = floatArrayOf(
                north[1]*up[2] - north[2]*up[1],
                north[2]*up[0] - north[0]*up[2],
                north[0]*up[1] - north[1]*up[0],
            )
            val dEast = east[1] - east[2]
            val dNorth = north[1] - north[2]
            if (kotlin.math.hypot(dEast, dNorth) < 0.05f) return
            var azimuth = Math.toDegrees(kotlin.math.atan2(dEast, dNorth).toDouble()).toFloat()
            val rotation = context.display?.rotation ?: android.view.Surface.ROTATION_0
            azimuth += when (rotation) {
                android.view.Surface.ROTATION_90 -> 90f
                android.view.Surface.ROTATION_180 -> 180f
                android.view.Surface.ROTATION_270 -> 270f
                else -> 0f
            }
            azimuth = ((azimuth % 360f) + 360f) % 360f
            val prev = smoothed
            val next = if (prev == null) azimuth else {
                var delta = (azimuth - prev) % 360f
                if (delta > 180f) delta -= 360f
                if (delta < -180f) delta += 360f
                if (kotlin.math.abs(delta) > 90f) return
                ((prev + delta * 0.10f) % 360f + 360f) % 360f
            }
            smoothed = next
            val shown = state.heading
            if (shown == null || state.calibrationNeeded ||
                kotlin.math.abs(((next - shown + 540f) % 360f) - 180f) > 0.5f
            ) {
                state = HeadingState(next, false)
            }
        }
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent) {
                if (event.sensor.type == android.hardware.Sensor.TYPE_MAGNETIC_FIELD) {
                    unreliable = event.accuracy <=
                        android.hardware.SensorManager.SENSOR_STATUS_ACCURACY_LOW
                    magVec = lowPass(magVec, event.values, 0.10f)
                } else if (event.sensor.type == android.hardware.Sensor.TYPE_ACCELEROMETER) {
                    accelVec = lowPass(accelVec, event.values, 0.10f)
                }
                publish()
            }
            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {
                if (sensor?.type == android.hardware.Sensor.TYPE_MAGNETIC_FIELD) {
                    unreliable = accuracy <=
                        android.hardware.SensorManager.SENSOR_STATUS_ACCURACY_LOW
                    publish()
                }
            }
        }
        val delay = android.hardware.SensorManager.SENSOR_DELAY_UI
        manager.registerListener(listener, magnetic, delay)
        manager.registerListener(listener, accel, delay)
        onDispose { manager.unregisterListener(listener) }
    }
    return state
}

@Composable
private fun WindCompass(bundle: WeatherBundle) {
    val deg = bundle.now.windDirDeg ?: 0.0
    // North rotates with the phone; the wind arrow keeps its true bearing.
    val headingState = rememberDeviceHeading()
    val heading = headingState.heading ?: 0f
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        CardTitle("wind", "风向罗盘")
        Spacer(Modifier.height(14.dp))
        Box(Modifier.size(216.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2, size.height / 2)
                val r = size.minDimension / 2 - 26.dp.toPx()
                fun pt(dist: Float, bearingDeg: Double): Offset {
                    val a = Math.toRadians(bearingDeg - heading)
                    return Offset(
                        c.x + (dist * sin(a)).toFloat(),
                        c.y - (dist * cos(a)).toFloat(),
                    )
                }
                // One hairline ring, nothing else. The dial is mostly
                // empty space; ticks are short and quiet.
                drawCircle(Color.White.copy(alpha = 0.16f), r, c, style = Stroke(1f))
                drawCircle(Color.White.copy(alpha = 0.05f), r * 0.72f, c, style = Stroke(1f))
                for (i in 0 until 24) {
                    val bearing = i * 15.0
                    val cardinal = i % 6 == 0
                    val len = if (cardinal) 9.dp.toPx() else 4.5.dp.toPx()
                    drawLine(
                        Color.White.copy(alpha = if (cardinal) 0.55f else 0.22f),
                        pt(r - len, bearing), pt(r, bearing),
                        strokeWidth = if (cardinal) 1.6f else 1f,
                        cap = StrokeCap.Round,
                    )
                }
                // North: a single small dot on the ring, no triangle.
                drawCircle(Color(0xFF9FD0F2), 2.6.dp.toPx(), pt(r, 0.0))
                // Wind needle: one slim tapered line toward where the
                // wind goes, a shorter fainter tail behind the hub.
                val to = deg + 180
                val tip = pt(r * 0.82f, to)
                val baseHalf = 3.2.dp.toPx()
                val perp = to + 90
                val needle = Path().apply {
                    moveTo(tip.x, tip.y)
                    lineTo(pt(baseHalf, perp).x, pt(baseHalf, perp).y)
                    lineTo(pt(baseHalf, perp + 180).x, pt(baseHalf, perp + 180).y)
                    close()
                }
                drawPath(
                    needle,
                    Brush.linearGradient(
                        listOf(Color(0xFFD8EEFB), Color(0xFF8FC3E4)),
                        start = tip, end = c,
                    ),
                )
                drawLine(
                    Color.White.copy(alpha = 0.30f),
                    c, pt(r * 0.42f, to + 180),
                    strokeWidth = 1.6f, cap = StrokeCap.Round,
                )
                // Hub: small filled dot with a hairline ring.
                drawCircle(Color.White, 3.dp.toPx(), c)
                drawCircle(Color.White.copy(alpha = 0.35f), 6.5.dp.toPx(), c, style = Stroke(1f))
            }
            // Four cardinal labels only, upright, riding the dial.
            for ((label, bearing) in listOf(
                "北" to 0.0, "东" to 90.0, "南" to 180.0, "西" to 270.0,
            )) {
                val a = Math.toRadians(bearing - heading)
                Text(
                    label,
                    color = if (label == "北") Color(0xFFBFE1F5) else TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = if (label == "北") FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.align(Alignment.Center).offset(
                        x = (97f * sin(a)).toFloat().dp,
                        y = (-97f * cos(a)).toFloat().dp,
                    ),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "风从${bundle.now.windDir ?: ""}吹来（${deg.toInt()}°），箭头指向风去的方向",
            color = TextSecondary, fontSize = 13.sp,
        )
        if (headingState.calibrationNeeded) {
            Spacer(Modifier.height(6.dp))
            Text(
                "指南针精度低，罗盘已固定北向上；挥动画 8 字可校准",
                color = TextTertiary, fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun SunArc(bundle: WeatherBundle) {
    val sun = if (bundle.station.lat != null && bundle.station.lon != null) {
        sunTimes(bundle.station.lat, bundle.station.lon, bundle.station.tz)
    } else null
    Column(Modifier.fillMaxWidth()) {
        CardTitle("sunrise.fill", "太阳轨迹")
        Spacer(Modifier.height(14.dp))
        if (sun == null) {
            Text("暂无站点坐标，无法计算", color = TextSecondary, fontSize = 15.sp)
            return@Column
        }
        val nowMin = run {
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone(bundle.station.tz))
            cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        }
        fun toMin(s: String) = s.substringBefore(":").toInt() * 60 + s.substringAfter(":").toInt()
        val rise = toMin(sun.first); val set = toMin(sun.second)
        val progress = ((nowMin - rise).toFloat() / (set - rise).coerceAtLeast(1)).coerceIn(0f, 1f)
        val dayLen = set - rise
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            val w = size.width; val hh = size.height
            val horizon = hh - 16f
            // day arc (filled) + night arc below horizon, faint
            val arc = Path().apply {
                moveTo(10f, horizon)
                cubicTo(w * 0.25f, -hh * 0.28f, w * 0.75f, -hh * 0.28f, w - 10f, horizon)
            }
            val fill = Path().apply {
                addPath(arc); lineTo(w - 10f, horizon); lineTo(10f, horizon); close()
            }
            drawPath(
                fill,
                Brush.verticalGradient(
                    listOf(Color(0xFFE8C766).copy(alpha = 0.20f), Color(0xFFF09A4A).copy(alpha = 0.02f))
                ),
            )
            drawPath(arc, Color(0xFFE8C766).copy(alpha = 0.75f), style = Stroke(2.4f, cap = StrokeCap.Round))
            drawLine(Color.White.copy(alpha = 0.22f), Offset(0f, horizon), Offset(w, horizon), 1.4f)
            // sun position on cubic bezier
            val t = progress
            val mt = 1 - t
            val x = mt * mt * mt * 10f + 3 * mt * mt * t * (w * 0.25f) +
                3 * mt * t * t * (w * 0.75f) + t * t * t * (w - 10f)
            val y = mt * mt * mt * horizon + 3 * mt * mt * t * (-hh * 0.28f) +
                3 * mt * t * t * (-hh * 0.28f) + t * t * t * horizon
            drawCircle(Color(0xFFE8C766).copy(alpha = 0.22f), 22.dp.toPx(), Offset(x, y))
            drawCircle(Color(0xFFE8C766), 9.dp.toPx(), Offset(x, y))
            drawCircle(Color.White, 3.5.dp.toPx(), Offset(x, y))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("日出", color = TextSecondary, fontSize = 12.sp)
                Text(sun.first, color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Medium, style = WeatherType.Tabular)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("白昼时长", color = TextSecondary, fontSize = 12.sp)
                Text(
                    "${dayLen / 60} 小时 ${dayLen % 60} 分",
                    color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("日落", color = TextSecondary, fontSize = 12.sp)
                Text(sun.second, color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Medium, style = WeatherType.Tabular)
            }
        }
    }
}

@Composable
private fun AqiViz(bundle: WeatherBundle) {
    val air = bundle.air
    Column(Modifier.fillMaxWidth()) {
        CardTitle("leaf.fill", "空气质量")
        Spacer(Modifier.height(14.dp))
        if (air == null) {
            Text("空气质量数据暂不可用", color = TextSecondary, fontSize = 15.sp)
            return@Column
        }
        val aqi = air.usAqi ?: 0.0
        val color = when {
            aqi <= 50 -> Color(0xFF66BB6A); aqi <= 100 -> Color(0xFFFFEE58)
            aqi <= 150 -> Color(0xFFFFA726); aqi <= 200 -> Color(0xFFEF5350)
            aqi <= 300 -> Color(0xFFAB47BC); else -> Color(0xFF8D6E63)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("${aqi.toInt()}", color = color, fontSize = 52.sp, fontWeight = FontWeight.Light, style = WeatherType.Tabular)
                Text(aqiLevelText(aqi), color = TextSecondary, fontSize = 14.sp)
            }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text("PM2.5  ${air.pm25?.toInt() ?: "--"}\u202Fµg/m³", color = TextPrimary, fontSize = 15.sp)
                Text("PM10  ${air.pm10?.toInt() ?: "--"}\u202Fµg/m³", color = TextPrimary, fontSize = 15.sp)
                if (air.ozone != null) {
                    Text("臭氧  ${air.ozone.toInt()}\u202Fµg/m³", color = TextSecondary, fontSize = 14.sp)
                }
                if (air.no2 != null || air.so2 != null) {
                    Text("NO₂ ${air.no2?.toInt() ?: "--"} · SO₂ ${air.so2?.toInt() ?: "--"}\u202Fµg/m³",
                        color = TextSecondary, fontSize = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        // AQI scale bar with marker
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val w = size.width
            val stops = listOf(
                Color(0xFF66BB6A), Color(0xFFFFEE58), Color(0xFFFFA726),
                Color(0xFFEF5350), Color(0xFFAB47BC), Color(0xFF8D6E63),
            )
            drawRoundRect(
                brush = Brush.horizontalGradient(stops),
                topLeft = Offset(0f, 5f), size = Size(w, 8f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
            )
            val x = (aqi / 300.0).toFloat().coerceIn(0f, 1f) * w
            drawCircle(Color.White, 8f, Offset(x, 9f))
            drawCircle(color, 5.5f, Offset(x, 9f))
        }
        Row(Modifier.fillMaxWidth()) {
            Text("0 优", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.weight(1f)); Text("100", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.weight(1f)); Text("200", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.weight(1f)); Text("300+", color = TextSecondary, fontSize = 11.sp)
        }
        if (air.dailyAqi.size >= 2) {
            Spacer(Modifier.height(18.dp))
            AxisChart(
                "未来 ${air.dailyAqi.size} 天 AQI", "leaf.fill",
                air.dailyAqi.mapIndexedNotNull { i, v ->
                    v?.let { ChartPoint(null, bundle.daily.getOrNull(i)?.dateLabel ?: "", it) }
                }, color, "",
            )
        } else if (air.hourlyAqi.size >= 2) {
            Spacer(Modifier.height(18.dp))
            AxisChart(
                "逐小时 AQI", "leaf.fill",
                air.hourlyAqi.mapIndexedNotNull { i, v ->
                    v?.let { ChartPoint(null, air.hourlyLabels.getOrNull(i) ?: "", it) }
                }, color, "",
            )
        }
    }
}
