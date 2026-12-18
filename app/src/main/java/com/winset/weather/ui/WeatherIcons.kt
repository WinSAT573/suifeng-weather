package com.winset.weather.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.icons.GlasmioIconResolver
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hand-drawn thin-line icon set (24x24 viewport, 1.8 stroke) supplied through
 * Glasmio's official GlasmioIconResolver hook. Because a custom resolver is
 * installed, SfIcon renders these vectors and never touches the bundled
 * SFCompose catalog, so the ~76MB of .sfc assets are excluded from the APK
 * (see packaging excludes in app/build.gradle.kts). Glasmio's own internal
 * controls resolve through the same table, with a generic fallback so no
 * icon name can ever come back empty.
 */
object WeatherIconResolver : GlasmioIconResolver {
    override fun resolve(systemName: String): ImageVector = iconFor(systemName)
}

private fun strokeIcon(name: String, block: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero,
            pathBuilder = block,
        )
    }.build()

private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
    moveTo(cx - r, cy)
    arcTo(r, r, 0f, true, true, cx + r, cy)
    arcTo(r, r, 0f, true, true, cx - r, cy)
    close()
}

private fun PathBuilder.dot(cx: Float, cy: Float) {
    // Short round-capped segment renders as a dot at this stroke width.
    moveTo(cx - 0.01f, cy)
    lineTo(cx + 0.01f, cy)
}

private fun PathBuilder.cloud(cx: Float = 12f, cy: Float = 13f, s: Float = 1f) {
    // Simple rounded cloud outline centred near (cx, cy).
    moveTo(cx - 6.5f * s, cy + 3.5f * s)
    curveTo(cx - 9f * s, cy + 3.5f * s, cx - 9.5f * s, cy - 0.5f * s, cx - 7f * s, cy - 1.5f * s)
    curveTo(cx - 6f * s, cy - 5f * s, cx - 2f * s, cy - 6.5f * s, cx + 0.5f * s, cy - 5f * s)
    curveTo(cx + 3.5f * s, cy - 6f * s, cx + 7f * s, cy - 4f * s, cx + 7.5f * s, cy - 1f * s)
    curveTo(cx + 9.5f * s, cy, cx + 9f * s, cy + 3.5f * s, cx + 6.5f * s, cy + 3.5f * s)
    close()
}

/** Six-arm snowflake: three crossed axes, readable at small sizes and
 *  unmistakably different from slanted rain strokes. */
private fun PathBuilder.snowflake(cx: Float, cy: Float, r: Float) {
    for (i in 0 until 3) {
        val a = i * PI / 3.0 + PI / 6.0
        val dx = (r * cos(a)).toFloat()
        val dy = (r * sin(a)).toFloat()
        moveTo(cx - dx, cy - dy)
        lineTo(cx + dx, cy + dy)
    }
    dot(cx, cy)
}

private fun PathBuilder.sun(cx: Float, cy: Float, r: Float, ray: Float) {
    circle(cx, cy, r)
    for (i in 0 until 8) {
        val a = i * PI / 4.0
        val dx = cos(a).toFloat()
        val dy = sin(a).toFloat()
        moveTo(cx + (r + 1.6f) * dx, cy + (r + 1.6f) * dy)
        lineTo(cx + (r + 1.6f + ray) * dx, cy + (r + 1.6f + ray) * dy)
    }
}

private fun PathBuilder.moon(cx: Float, cy: Float, r: Float) {
    moveTo(cx + r * 0.75f, cy - r * 0.85f)
    curveTo(cx - r * 0.4f, cy - r * 0.55f, cx - r * 0.85f, cy + r * 0.1f, cx - r * 0.55f, cy + r * 0.75f)
    curveTo(cx - r * 0.3f, cy + r * 1.15f, cx + r * 0.45f, cy + r * 1.1f, cx + r * 0.8f, cy + r * 0.8f)
    curveTo(cx + r * 0.25f, cy + r * 0.55f, cx - r * 0.05f, cy - r * 0.25f, cx + r * 0.75f, cy - r * 0.85f)
    close()
}

private val cache = mutableMapOf<String, ImageVector>()

private fun iconFor(name: String): ImageVector = cache.getOrPut(name) { buildIcon(name) }

private fun buildIcon(name: String): ImageVector = when {
    name.startsWith("sun.max") || name.startsWith("sun.") -> strokeIcon(name) { sun(12f, 12f, 4.2f, 2.6f) }
    name.startsWith("moon") -> strokeIcon(name) {
        moon(11f, 12f, 6.5f)
        dot(18.5f, 6f); dot(20f, 10.5f)
    }
    name.startsWith("cloud.sun") -> strokeIcon(name) { sun(16.5f, 7.5f, 2.6f, 1.8f); cloud(10.5f, 14.5f, 0.92f) }
    name.startsWith("cloud.moon") -> strokeIcon(name) { moon(17f, 7.5f, 3.4f); cloud(10.5f, 14.5f, 0.92f) }
    name.startsWith("cloud.bolt") -> strokeIcon(name) {
        cloud(12f, 10f, 0.95f)
        moveTo(12.5f, 14.5f); lineTo(10f, 18.5f); lineTo(12.2f, 18.5f); lineTo(11f, 21.5f)
    }
    name.startsWith("cloud.heavyrain") -> strokeIcon(name) {
        cloud(12f, 9.5f, 0.95f)
        for (x in listOf(7f, 10.3f, 13.6f, 17f)) { moveTo(x, 15.5f); lineTo(x - 1.2f, 19.5f) }
        for (x in listOf(8.6f, 12f, 15.3f)) { moveTo(x, 18.5f); lineTo(x - 1f, 21.5f) }
    }
    name.startsWith("cloud.rain") || name.startsWith("cloud.drizzle") -> strokeIcon(name) {
        cloud(12f, 10f, 0.95f)
        for (x in listOf(8f, 12f, 16f)) { moveTo(x, 16f); lineTo(x - 1.2f, 20f) }
    }
    name.startsWith("cloud.sleet") -> strokeIcon(name) {
        // 雨夹雪: slanted rain drops on the left, a clear snowflake right.
        cloud(12f, 9.5f, 0.92f)
        for (x in listOf(6.5f, 10f)) { moveTo(x, 15.5f); lineTo(x - 1.2f, 19.5f) }
        snowflake(16.5f, 17.5f, 2.6f)
        snowflake(11.5f, 20.3f, 1.7f)
    }
    name.startsWith("cloud.snow") -> strokeIcon(name) {
        cloud(12f, 9.5f, 0.92f)
        snowflake(7f, 17f, 2.4f)
        snowflake(12f, 19.8f, 2.4f)
        snowflake(17f, 17f, 2.4f)
    }
    name.startsWith("tshirt") -> strokeIcon(name) {
        moveTo(8.5f, 5f); lineTo(4f, 8.5f); lineTo(7f, 11.5f); lineTo(7f, 19.5f)
        lineTo(17f, 19.5f); lineTo(17f, 11.5f); lineTo(20f, 8.5f); lineTo(15.5f, 5f)
        curveTo(14f, 7f, 10f, 7f, 8.5f, 5f)
        close()
    }
    name.startsWith("car") -> strokeIcon(name) {
        moveTo(4f, 16f); lineTo(5.5f, 10.5f)
        curveTo(5.8f, 9.3f, 6.8f, 8.5f, 8.2f, 8.5f)
        lineTo(15.8f, 8.5f)
        curveTo(17.2f, 8.5f, 18.2f, 9.3f, 18.5f, 10.5f)
        lineTo(20f, 16f)
        moveTo(4f, 16f); lineTo(20f, 16f)
        circle(7.5f, 17.8f, 1.9f)
        circle(16.5f, 17.8f, 1.9f)
        moveTo(9.4f, 17.8f); lineTo(14.6f, 17.8f)
    }
    name.startsWith("figure.run") || name.startsWith("figure") -> strokeIcon(name) {
        circle(15.5f, 4.8f, 2.1f)
        moveTo(13.5f, 8f); lineTo(10f, 12f); lineTo(12.5f, 15f); lineTo(11f, 20f)
        moveTo(12.5f, 15f); lineTo(16f, 17f); lineTo(16.5f, 20.5f)
        moveTo(12f, 9.5f); lineTo(8f, 11f)
        moveTo(12.8f, 10f); lineTo(16.5f, 11.5f)
    }
    name.startsWith("cloud.fog") -> strokeIcon(name) {
        cloud(12f, 9.5f, 0.95f)
        moveTo(6f, 17f); lineTo(18f, 17f)
        moveTo(8f, 20.5f); lineTo(16f, 20.5f)
    }
    name.startsWith("cloud") || name.startsWith("icloud") -> strokeIcon(name) { cloud() }
    name.startsWith("chevron.backward") || name.startsWith("chevron.left") ||
        name.startsWith("arrow.backward") || name.startsWith("arrow.left") ->
        strokeIcon(name) { moveTo(14.5f, 5f); lineTo(8.5f, 12f); lineTo(14.5f, 19f) }
    name.startsWith("chevron.forward") || name.startsWith("chevron.right") ||
        name.startsWith("arrow.forward") || name.startsWith("arrow.right") ->
        strokeIcon(name) { moveTo(9.5f, 5f); lineTo(15.5f, 12f); lineTo(9.5f, 19f) }
    name.startsWith("chevron.up") || name.startsWith("arrow.up") && !name.contains("down") ->
        strokeIcon(name) { moveTo(5f, 14.5f); lineTo(12f, 8.5f); lineTo(19f, 14.5f) }
    name.startsWith("chevron.down") || name.startsWith("arrow.down") ->
        strokeIcon(name) { moveTo(5f, 9.5f); lineTo(12f, 15.5f); lineTo(19f, 9.5f) }
    name.startsWith("arrow.clockwise") || name.startsWith("arrow.triangle") -> strokeIcon(name) {
        // Webpage-style double-arrow cycle: upper arc + arrowhead at upper
        // right, lower arc + arrowhead at lower left (SF
        // arrow.triangle.2.circlepath). Sampled polylines, same 1.8 stroke
        // as every other menu icon.
        fun arc(fromDeg: Double, toDeg: Double) {
            var first = true
            var deg = fromDeg
            while (deg <= toDeg) {
                val a = Math.toRadians(deg)
                val x = 12f + 7f * cos(a).toFloat()
                val y = 12f + 7f * sin(a).toFloat()
                if (first) { moveTo(x, y); first = false } else lineTo(x, y)
                deg += 9.0
            }
        }
        arc(195.0, 340.0)
        // Arrowhead, tip on arc end (18.6, 9.6) pointing clockwise.
        moveTo(15.3f, 7.2f); lineTo(18.6f, 9.6f); lineTo(19.5f, 5.7f)
        arc(15.0, 160.0)
        // Arrowhead, tip on arc end (5.4, 14.4) pointing clockwise.
        moveTo(8.7f, 16.8f); lineTo(5.4f, 14.4f); lineTo(4.5f, 18.3f)
    }
    name.startsWith("arrow.counterclockwise") -> strokeIcon(name) {
        var first = true
        var deg = 230.0
        while (deg >= -70.0) {
            val a = Math.toRadians(deg)
            val x = 12f + 7.4f * cos(a).toFloat()
            val y = 12f + 7.4f * sin(a).toFloat()
            if (first) { moveTo(x, y); first = false } else lineTo(x, y)
            deg -= 12.5
        }
        moveTo(3.4f, 3.6f); lineTo(7.1f, 6.1f); lineTo(3.1f, 8.2f)
    }
    name.startsWith("ellipsis") -> strokeIcon(name) { dot(5.5f, 12f); dot(12f, 12f); dot(18.5f, 12f) }
    name.startsWith("location") -> strokeIcon(name) {
        moveTo(12f, 21f)
        curveTo(12f, 21f, 5.5f, 15.5f, 5.5f, 10.5f)
        arcTo(6.5f, 6.5f, 0f, true, true, 18.5f, 10.5f)
        curveTo(18.5f, 15.5f, 12f, 21f, 12f, 21f)
        close()
        circle(12f, 10.5f, 2.4f)
    }
    name.startsWith("list") || name.startsWith("line.3.horizontal") -> strokeIcon(name) {
        for (y in listOf(7f, 12f, 17f)) { dot(5f, y); moveTo(9f, y); lineTo(19f, y) }
    }
    name.startsWith("gear") -> strokeIcon(name) {
        // Proper gear outline: 8 teeth polygon + hub circle.
        val teeth = 8
        var first = true
        for (i in 0 until teeth * 4) {
            val a = i * PI / (teeth * 2.0) + PI / 16.0
            val r = if (i % 4 == 1 || i % 4 == 2) 8.6f else 6.4f
            val x = 12f + r * cos(a).toFloat()
            val y = 12f + r * sin(a).toFloat()
            if (first) { moveTo(x, y); first = false } else lineTo(x, y)
        }
        close()
        circle(12f, 12f, 3.1f)
    }
    name.startsWith("leaf") || name.startsWith("aqi") -> strokeIcon(name) {
        moveTo(5f, 19f)
        curveTo(5f, 10f, 10f, 5f, 20f, 4f)
        curveTo(19f, 14f, 14f, 19f, 5f, 19f)
        close()
        moveTo(5f, 19f)
        curveTo(9f, 14f, 13f, 10f, 17.5f, 6.5f)
    }
    name.startsWith("clock") -> strokeIcon(name) {
        circle(12f, 12f, 8.5f)
        moveTo(12f, 7.5f); lineTo(12f, 12f); lineTo(15.5f, 14f)
    }
    name.startsWith("calendar") -> strokeIcon(name) {
        moveTo(5f, 6.5f); lineTo(19f, 6.5f); lineTo(19f, 19.5f); lineTo(5f, 19.5f); close()
        moveTo(5f, 10.5f); lineTo(19f, 10.5f)
        moveTo(8.5f, 4f); lineTo(8.5f, 8f)
        moveTo(15.5f, 4f); lineTo(15.5f, 8f)
    }
    name.startsWith("thermometer") -> strokeIcon(name) {
        moveTo(10f, 4.5f)
        arcTo(2f, 2f, 0f, true, true, 14f, 4.5f)
        lineTo(14f, 14.5f)
        arcTo(4.2f, 4.2f, 0f, true, true, 10f, 14.5f)
        close()
        dot(12f, 17.8f)
        moveTo(12f, 17.8f); lineTo(12f, 9f)
    }
    name.startsWith("humidity") || name.startsWith("drop") -> strokeIcon(name) {
        moveTo(12f, 3.5f)
        curveTo(12f, 3.5f, 6f, 10.5f, 6f, 14.5f)
        arcTo(6f, 6f, 0f, true, false, 18f, 14.5f)
        curveTo(18f, 10.5f, 12f, 3.5f, 12f, 3.5f)
        close()
    }
    name.startsWith("wind") -> strokeIcon(name) {
        moveTo(3.5f, 9f); lineTo(14f, 9f)
        curveTo(17f, 9f, 17.5f, 5.5f, 15f, 5f)
        moveTo(3.5f, 13.5f); lineTo(17.5f, 13.5f)
        curveTo(20.5f, 13.5f, 20.5f, 17.5f, 17.8f, 17.8f)
        moveTo(3.5f, 18f); lineTo(11f, 18f)
    }
    name.startsWith("gauge") -> strokeIcon(name) {
        moveTo(4f, 16.5f)
        arcTo(8.5f, 8.5f, 0f, true, true, 20f, 16.5f)
        moveTo(12f, 16.5f); lineTo(15.5f, 10.5f)
        dot(12f, 16.5f)
        moveTo(4.5f, 20f); lineTo(19.5f, 20f)
    }
    name.startsWith("umbrella") -> strokeIcon(name) {
        moveTo(4f, 13f)
        arcTo(8f, 8f, 0f, true, true, 20f, 13f)
        curveTo(18f, 11.5f, 16f, 11.5f, 14.7f, 13f)
        curveTo(13.4f, 11.5f, 10.6f, 11.5f, 9.3f, 13f)
        curveTo(8f, 11.5f, 6f, 11.5f, 4f, 13f)
        moveTo(12f, 5f); lineTo(12f, 18.5f)
        curveTo(12f, 20.5f, 15.5f, 20.5f, 15.5f, 18.8f)
    }
    name.startsWith("eye") -> strokeIcon(name) {
        moveTo(2.8f, 12f)
        curveTo(5.5f, 6.8f, 9f, 5f, 12f, 5f)
        curveTo(15f, 5f, 18.5f, 6.8f, 21.2f, 12f)
        curveTo(18.5f, 17.2f, 15f, 19f, 12f, 19f)
        curveTo(9f, 19f, 5.5f, 17.2f, 2.8f, 12f)
        close()
        circle(12f, 12f, 3f)
    }
    name.startsWith("sunrise") || name.startsWith("sunset") -> strokeIcon(name) {
        moveTo(7f, 16.5f)
        arcTo(5f, 5f, 0f, true, true, 17f, 16.5f)
        moveTo(12f, 4.5f); lineTo(12f, 7f)
        moveTo(4.8f, 8f); lineTo(6.5f, 9.7f)
        moveTo(19.2f, 8f); lineTo(17.5f, 9.7f)
        moveTo(3f, 20f); lineTo(21f, 20f)
        if (name.startsWith("sunrise")) {
            moveTo(12f, 13.5f); lineTo(12f, 10f)
            moveTo(9.8f, 11.8f); lineTo(12f, 9.8f); lineTo(14.2f, 11.8f)
        }
    }
    name.startsWith("exclamationmark") -> strokeIcon(name) {
        moveTo(12f, 4f); lineTo(21f, 19.5f); lineTo(3f, 19.5f); close()
        moveTo(12f, 10f); lineTo(12f, 14.5f)
        dot(12f, 17.2f)
    }
    name.startsWith("info") || name.startsWith("questionmark") -> strokeIcon(name) {
        circle(12f, 12f, 8.5f)
        moveTo(12f, 11f); lineTo(12f, 16.5f)
        dot(12f, 7.8f)
    }
    name.startsWith("play") -> strokeIcon(name) {
        moveTo(8f, 5.5f); lineTo(18.5f, 12f); lineTo(8f, 18.5f); close()
    }
    name.startsWith("pause") -> strokeIcon(name) {
        moveTo(8.5f, 5.5f); lineTo(8.5f, 18.5f)
        moveTo(15.5f, 5.5f); lineTo(15.5f, 18.5f)
    }
    name == "plus" || name.startsWith("plus.") -> strokeIcon(name) {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(5f, 12f); lineTo(19f, 12f)
    }
    name.startsWith("minus") -> strokeIcon(name) { moveTo(5f, 12f); lineTo(19f, 12f) }
    name.startsWith("xmark") -> strokeIcon(name) {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }
    name.startsWith("checkmark") -> strokeIcon(name) {
        moveTo(4.5f, 12.5f); lineTo(9.5f, 17.5f); lineTo(19.5f, 6.5f)
    }
    name.startsWith("trash") -> strokeIcon(name) {
        moveTo(4.5f, 6.5f); lineTo(19.5f, 6.5f)
        moveTo(9.5f, 6.5f); lineTo(9.5f, 4.5f); lineTo(14.5f, 4.5f); lineTo(14.5f, 6.5f)
        moveTo(6.5f, 6.5f); lineTo(7.5f, 19.5f); lineTo(16.5f, 19.5f); lineTo(17.5f, 6.5f)
        moveTo(10f, 10f); lineTo(10.4f, 16f)
        moveTo(14f, 10f); lineTo(13.6f, 16f)
    }
    name.startsWith("magnifyingglass") -> strokeIcon(name) {
        circle(10.5f, 10.5f, 6.5f)
        moveTo(15.5f, 15.5f); lineTo(20.5f, 20.5f)
    }
    name.startsWith("chart.bar") -> strokeIcon(name) {
        moveTo(4f, 4f); lineTo(4f, 20f); lineTo(20.5f, 20f)
        moveTo(8.5f, 20f); lineTo(8.5f, 13f)
        moveTo(13f, 20f); lineTo(13f, 9f)
        moveTo(17.5f, 20f); lineTo(17.5f, 15.5f)
    }
    name.startsWith("chart") -> strokeIcon(name) {
        moveTo(4f, 4f); lineTo(4f, 20f); lineTo(20.5f, 20f)
        moveTo(6.5f, 16f); lineTo(10.5f, 11f); lineTo(13.5f, 13.5f); lineTo(18.5f, 7f)
    }
    name.startsWith("antenna") || name.startsWith("dot.radiowaves") || name.startsWith("radio") ->
        strokeIcon(name) {
            dot(12f, 12f)
            moveTo(8.5f, 8.5f); arcTo(5f, 5f, 0f, false, false, 8.5f, 15.5f)
            moveTo(15.5f, 8.5f); arcTo(5f, 5f, 0f, false, true, 15.5f, 15.5f)
            moveTo(5.8f, 5.8f); arcTo(8.8f, 8.8f, 0f, false, false, 5.8f, 18.2f)
            moveTo(18.2f, 5.8f); arcTo(8.8f, 8.8f, 0f, false, true, 18.2f, 18.2f)
        }
    name.startsWith("progress") -> strokeIcon(name) {
        for (i in 0 until 8) {
            val a = i * PI / 4.0
            val dx = cos(a).toFloat(); val dy = sin(a).toFloat()
            moveTo(12f + 5.5f * dx, 12f + 5.5f * dy)
            lineTo(12f + 9.25f * dx, 12f + 9.25f * dy)
        }
    }
    name.startsWith("house") -> strokeIcon(name) {
        moveTo(4.5f, 11f); lineTo(12f, 4.5f); lineTo(19.5f, 11f)
        moveTo(6.5f, 9.5f); lineTo(6.5f, 19.5f); lineTo(17.5f, 19.5f); lineTo(17.5f, 9.5f)
    }
    name.startsWith("bell") -> strokeIcon(name) {
        moveTo(6f, 16.5f); lineTo(18f, 16.5f)
        curveTo(16.5f, 14.5f, 16f, 12.5f, 16f, 10f)
        arcTo(4f, 4f, 0f, true, false, 8f, 10f)
        curveTo(8f, 12.5f, 7.5f, 14.5f, 6f, 16.5f)
        moveTo(10f, 19.5f); arcTo(2.2f, 2.2f, 0f, false, false, 14f, 19.5f)
    }
    name.startsWith("star") -> strokeIcon(name) {
        moveTo(12f, 4f); lineTo(14.2f, 9.8f); lineTo(20f, 10.3f); lineTo(15.7f, 14.2f)
        lineTo(17f, 19.8f); lineTo(12f, 16.8f); lineTo(7f, 19.8f); lineTo(8.3f, 14.2f)
        lineTo(4f, 10.3f); lineTo(9.8f, 9.8f); close()
    }
    name.startsWith("heart") -> strokeIcon(name) {
        moveTo(12f, 19.5f)
        curveTo(5f, 14.5f, 3.8f, 10.5f, 6f, 7.8f)
        curveTo(8f, 5.5f, 11f, 6f, 12f, 8.5f)
        curveTo(13f, 6f, 16f, 5.5f, 18f, 7.8f)
        curveTo(20.2f, 10.5f, 19f, 14.5f, 12f, 19.5f)
        close()
    }
    name.startsWith("person") -> strokeIcon(name) {
        circle(12f, 8.5f, 3.8f)
        moveTo(5f, 20f)
        curveTo(6f, 15.8f, 9f, 14.5f, 12f, 14.5f)
        curveTo(15f, 14.5f, 18f, 15.8f, 19f, 20f)
    }
    name.startsWith("square.and.arrow.up") || name.startsWith("share") -> strokeIcon(name) {
        moveTo(12f, 15f); lineTo(12f, 4f)
        moveTo(8f, 7.5f); lineTo(12f, 3.8f); lineTo(16f, 7.5f)
        moveTo(6f, 11f); lineTo(5f, 11f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 11f); lineTo(18f, 11f)
    }
    name.startsWith("pencil") || name.startsWith("square.and.pencil") -> strokeIcon(name) {
        moveTo(15.5f, 4.5f); lineTo(19.5f, 8.5f); lineTo(9f, 19f); lineTo(4.8f, 19.8f); lineTo(5.6f, 15.6f); close()
    }
    name.startsWith("lock") -> strokeIcon(name) {
        moveTo(6f, 11f); lineTo(18f, 11f); lineTo(18f, 20f); lineTo(6f, 20f); close()
        moveTo(8.5f, 11f); lineTo(8.5f, 8f)
        arcTo(3.5f, 3.5f, 0f, true, true, 15.5f, 8f)
        lineTo(15.5f, 11f)
    }
    name.startsWith("camera") -> strokeIcon(name) {
        moveTo(4f, 8f); lineTo(19.5f, 8f); lineTo(19.5f, 18.5f); lineTo(4f, 18.5f); close()
        circle(12f, 13.2f, 3.4f)
        moveTo(8.5f, 8f); lineTo(10f, 5.5f); lineTo(14f, 5.5f); lineTo(15.5f, 8f)
    }
    name.startsWith("photo") -> strokeIcon(name) {
        moveTo(4.5f, 5.5f); lineTo(19.5f, 5.5f); lineTo(19.5f, 18.5f); lineTo(4.5f, 18.5f); close()
        circle(9f, 10f, 1.8f)
        moveTo(4.5f, 16.5f); lineTo(10f, 12f); lineTo(13.5f, 15f); lineTo(16f, 13f); lineTo(19.5f, 16f)
    }
    name.startsWith("wifi") -> strokeIcon(name) {
        dot(12f, 17.5f)
        moveTo(8.8f, 14.2f); arcTo(4.5f, 4.5f, 0f, false, true, 15.2f, 14.2f)
        moveTo(5.8f, 11f); arcTo(8.8f, 8.8f, 0f, false, true, 18.2f, 11f)
    }
    name.startsWith("speaker") -> strokeIcon(name) {
        moveTo(4.5f, 10f); lineTo(8.5f, 10f); lineTo(14f, 5.5f); lineTo(14f, 18.5f)
        lineTo(8.5f, 14f); lineTo(4.5f, 14f); close()
        moveTo(17f, 9.5f); arcTo(3.6f, 3.6f, 0f, false, true, 17f, 14.5f)
    }
    name.startsWith("circle") -> strokeIcon(name) { circle(12f, 12f, 8f) }
    name.startsWith("square") || name.startsWith("rectangle") -> strokeIcon(name) {
        moveTo(5.5f, 5.5f); lineTo(18.5f, 5.5f); lineTo(18.5f, 18.5f); lineTo(5.5f, 18.5f); close()
    }
    else -> strokeIcon(name) { cloud() }
}
