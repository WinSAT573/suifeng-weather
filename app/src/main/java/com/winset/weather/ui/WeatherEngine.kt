package com.winset.weather.ui

import android.app.ActivityManager
import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.winset.weather.data.WeatherBundle
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Real-time weather visual engine.
 *
 * Pipeline: real weather data -> [sceneParams] (condition-code mapping
 * table) -> [SceneParams] -> particle renderer. The renderer never
 * reads API models and never recreates the scene on refresh: every
 * parameter (rain, snow, cloud cover, fog, sun, wind...) eases toward
 * its new target, so 晴转雨 gathers clouds and dims the sun before the
 * first drops, and 雨转晴 thins out instead of cutting.
 *
 * Rain itself lives in RainEngine.kt (phase 1) and is driven by the
 * same params; this file adds sun / clouds / snow / fog / haze / dust
 * storm / lightning / rainbow / night stars. All systems share one
 * physics vocabulary: gravity, a gusting wind field, drag (exponential
 * approach to terminal velocity), turbulence, depth and lifetime.
 *
 * Clouds and fog are pre-rendered soft volumetric sprites (layered
 * radial-falloff masses with shaded undersides, blurred once at
 * startup) tinted at draw time -- never scallop ellipses, never
 * per-frame gradient allocation. Particles are fixed object pools;
 * the frame loop allocates nothing. Quality adapts to measured frame
 * time and device class; rendering pauses in background and honours
 * the system reduce-animations setting. The whole layer sits outside
 * the glass backdrop sampling, so cards never re-sample because of
 * weather particles (Liquid Glass frame rate is preserved).
 */

/** Preview override: 0 auto, then one forced scene per value. */
object WeatherPreview {
    var mode by mutableIntStateOf(0)
    val labels = listOf(
        "自动（真实天气）", "晴", "少云", "多云", "阴",
        "雨", "暴雨", "雷暴", "雪", "雾",
    )
}

enum class WeatherScene {
    CLEAR, FEW_CLOUDS, CLOUDY, OVERCAST, RAIN, THUNDER, SNOW, FOG, HAZE, DUST,
}

data class SceneParams(
    val scene: WeatherScene,
    val rain: Float = 0f,        // 0 dry .. 1 storm
    val snow: Float = 0f,        // 0 .. 1 blizzard
    val cloud: Float = 0.4f,     // cover 0..1
    val cloudDark: Float = 0.3f, // 0 white puffs .. 1 storm-dark
    val fog: Float = 0f,         // density 0..1
    val fogWarm: Float = 0f,     // 0 cool fog .. 1 haze/dust tint
    val dustStorm: Float = 0f,
    val sun: Float = 0f,         // direct sunlight strength 0..1
    val lightning: Float = 0f,   // strike rate scale 0..1
    val rainbow: Float = 0f,
    val windX: Float = 0f,       // signed m/s, + blows toward +x
    val windAbs: Float = 0f,     // m/s
    val daylight: Float = 1f,    // 0 night .. 1 day
    val sunProgress: Float = 0.5f, // 0 sunrise .. 1 sunset
    val sunAltitude: Float = 0.6f, // sin curve, negative at night
)

/**
 * Condition mapping table. Text first (CMA / sojson / WMO-translated
 * labels all land here), WMO numeric code as a cross-check for global
 * cities, then a data-driven fallback (precip / visibility / cloud
 * cover) so no API response is ever sceneless.
 */
fun sceneParams(bundle: WeatherBundle?): SceneParams {
    previewParams(bundle)?.let { return it }
    if (bundle == null) return SceneParams(WeatherScene.CLOUDY)
    val now = bundle.now
    val text = now.condition
    val code = now.conditionCode?.toIntOrNull()
    val cloudCover = ((now.cloudCover ?: -1.0) / 100.0).toFloat()
    val visibility = now.visibilityKm?.toFloat()
    val precip = now.precip?.toFloat()
        ?: bundle.hourly.firstOrNull()?.precipMm?.toFloat()
    val speed = now.windSpeed?.toFloat() ?: 0f
    val deg = now.windDirDeg?.toFloat()
    val windX = if (deg != null) -sin(deg * PI.toFloat() / 180f) * speed
    else speed * 0.35f
    val (daylight, sunProgress, altitude) = sunState(bundle)

    fun base(scene: WeatherScene) = SceneParams(
        scene = scene, windX = windX, windAbs = speed,
        daylight = daylight, sunProgress = sunProgress, sunAltitude = altitude,
    )
    fun rainIntensity(label: Float): Float {
        val fromPrecip = if (precip != null && precip > 0f) {
            (precip / 9f).coerceIn(0.15f, 1f)
        } else 0f
        return max(label, fromPrecip)
    }
    fun rainbowFor(rain: Float, cloud: Float): Float {
        // Sun low but up, rain present but sky not fully closed.
        val sunOk = daylight > 0.3f && altitude in 0.04f..0.62f
        return if (sunOk && rain in 0.05f..0.65f && cloud < 0.88f) 0.65f else 0f
    }

    return when {
        // ---- thunder / hail ----
        text.contains("雷") || code in listOf(95, 96, 99) -> base(WeatherScene.THUNDER).copy(
            rain = rainIntensity(if (text.contains("冰雹")) 0.9f else 0.8f),
            cloud = 1f, cloudDark = 0.85f, lightning = 1f,
            windAbs = max(speed, 6f),
        )
        // ---- sand / dust ----
        text.contains("沙尘") || text.contains("扬沙") || text.contains("浮尘") ->
            base(WeatherScene.DUST).copy(
                cloud = 0.55f, cloudDark = 0.45f, fog = 0.55f, fogWarm = 1f,
                dustStorm = if (text.contains("暴")) 1f else 0.65f,
                windAbs = max(speed, 8f), sun = 0.15f,
            )
        // ---- haze ----
        text.contains("霾") -> base(WeatherScene.HAZE).copy(
            cloud = 0.5f, cloudDark = 0.35f, fog = 0.52f, fogWarm = 0.75f, sun = 0.2f,
        )
        // ---- fog ----
        text.contains("雾") || code == 45 || code == 48 -> base(WeatherScene.FOG).copy(
            cloud = 0.72f, cloudDark = 0.3f, sun = 0.08f,
            fog = when {
                visibility == null -> 0.62f
                visibility < 0.2f -> 0.95f
                visibility < 0.5f -> 0.8f
                visibility < 1f -> 0.62f
                visibility < 4f -> 0.42f
                else -> 0.28f
            },
        )
        // ---- sleet / freezing rain: rain + a little snow ----
        text.contains("雨夹雪") || text.contains("冻雨") || text.contains("冰粒") ||
            code in listOf(56, 57, 66, 67) -> base(WeatherScene.RAIN).copy(
            rain = rainIntensity(0.42f), snow = 0.35f,
            cloud = 0.92f, cloudDark = 0.5f,
        )
        // ---- snow ----
        text.contains("雪") || code in listOf(71, 73, 75, 77, 85, 86) ->
            base(WeatherScene.SNOW).copy(
                snow = when {
                    text.contains("暴雪") -> 1f
                    text.contains("大雪") -> 0.82f
                    text.contains("中雪") -> 0.58f
                    text.contains("阵雪") -> 0.5f
                    text.contains("小雪") || text.contains("雪粒") -> 0.34f
                    else -> 0.48f
                },
                cloud = 0.88f, cloudDark = 0.38f, sun = 0.1f,
                windAbs = max(speed, if (text.contains("暴雪")) 7f else speed),
            )
        // ---- hail without thunder label ----
        text.contains("冰雹") -> base(WeatherScene.THUNDER).copy(
            rain = rainIntensity(0.85f), cloud = 1f, cloudDark = 0.8f, lightning = 0.6f,
        )
        // ---- rain ----
        text.contains("雨") || code in listOf(51, 53, 55, 61, 63, 65, 80, 81, 82) -> {
            val label = when {
                text.contains("暴雨") -> 1f
                text.contains("大雨") -> 0.82f
                text.contains("中雨") || text.contains("中阵雨") -> 0.58f
                text.contains("阵雨") -> 0.5f
                text.contains("小雨") || text.contains("毛毛雨") -> 0.34f
                else -> 0.48f
            }
            val rain = rainIntensity(label)
            base(WeatherScene.RAIN).copy(
                rain = rain, cloud = 0.92f,
                cloudDark = 0.35f + rain * 0.35f,
                rainbow = rainbowFor(rain, 0.92f),
            )
        }
        // ---- overcast ----
        text.contains("阴") || code == 3 -> base(WeatherScene.OVERCAST).copy(
            cloud = max(cloudCover, 0.9f), cloudDark = 0.55f, sun = 0.1f,
        )
        // ---- few clouds (before 多云: 晴间多云 contains both) ----
        text.contains("晴间多云") || text.contains("少云") || code == 1 ->
            base(WeatherScene.FEW_CLOUDS).copy(
                cloud = if (cloudCover >= 0f) cloudCover.coerceIn(0.12f, 0.45f) else 0.28f,
                cloudDark = 0.12f, sun = 0.88f,
            )
        // ---- cloudy ----
        text.contains("多云") || code == 2 -> base(WeatherScene.CLOUDY).copy(
            cloud = if (cloudCover >= 0f) cloudCover.coerceIn(0.4f, 0.85f) else 0.62f,
            cloudDark = 0.3f, sun = 0.45f,
        )
        // ---- clear ----
        text.contains("晴") || code == 0 -> base(WeatherScene.CLEAR).copy(
            cloud = if (cloudCover >= 0f) cloudCover.coerceIn(0f, 0.2f) else 0.06f,
            cloudDark = 0.05f, sun = 1f,
        )
        // ---- fallback: derive from measurements, never sceneless ----
        precip != null && precip > 0.1f -> base(WeatherScene.RAIN).copy(
            rain = rainIntensity(0.4f), cloud = 0.9f, cloudDark = 0.45f,
        )
        visibility != null && visibility < 1.5f -> base(WeatherScene.FOG).copy(
            cloud = 0.7f, cloudDark = 0.3f, fog = 0.6f, sun = 0.1f,
        )
        cloudCover > 0.85f -> base(WeatherScene.OVERCAST).copy(
            cloud = cloudCover, cloudDark = 0.55f, sun = 0.1f,
        )
        cloudCover > 0.5f -> base(WeatherScene.CLOUDY).copy(
            cloud = cloudCover, cloudDark = 0.3f, sun = 0.45f,
        )
        cloudCover > 0.22f -> base(WeatherScene.FEW_CLOUDS).copy(
            cloud = cloudCover, cloudDark = 0.12f, sun = 0.85f,
        )
        cloudCover >= 0f -> base(WeatherScene.CLEAR).copy(
            cloud = cloudCover, cloudDark = 0.05f, sun = 1f,
        )
        else -> base(WeatherScene.CLOUDY).copy(cloud = 0.6f, cloudDark = 0.3f, sun = 0.45f)
    }
}

/** Forced preview scenes (daylight pinned so each is judgeable anytime). */
private fun previewParams(bundle: WeatherBundle?): SceneParams? {
    val mode = WeatherPreview.mode
    if (mode == 0) return null
    val wind = bundle?.now?.windSpeed?.toFloat()?.times(0.4f) ?: 1.6f
    fun p(scene: WeatherScene) = SceneParams(
        scene = scene, windX = wind, windAbs = max(wind, 1.6f),
        daylight = 0.9f, sunProgress = 0.36f, sunAltitude = 0.72f,
    )
    return when (mode) {
        1 -> p(WeatherScene.CLEAR).copy(cloud = 0.06f, cloudDark = 0.05f, sun = 1f)
        2 -> p(WeatherScene.FEW_CLOUDS).copy(cloud = 0.3f, cloudDark = 0.12f, sun = 0.88f)
        3 -> p(WeatherScene.CLOUDY).copy(cloud = 0.65f, cloudDark = 0.32f, sun = 0.45f)
        4 -> p(WeatherScene.OVERCAST).copy(cloud = 0.94f, cloudDark = 0.58f, sun = 0.1f)
        5 -> p(WeatherScene.RAIN).copy(
            rain = 0.55f, cloud = 0.92f, cloudDark = 0.55f, rainbow = 0.55f,
            sunAltitude = 0.38f, sunProgress = 0.68f,
        )
        6 -> p(WeatherScene.RAIN).copy(
            rain = 1f, cloud = 1f, cloudDark = 0.75f,
            windX = 6.5f, windAbs = 9f,
        )
        7 -> p(WeatherScene.THUNDER).copy(
            rain = 0.88f, cloud = 1f, cloudDark = 0.88f, lightning = 1f,
            windX = 5f, windAbs = 8f, daylight = 0.55f,
        )
        8 -> p(WeatherScene.SNOW).copy(
            snow = 0.75f, cloud = 0.88f, cloudDark = 0.4f, sun = 0.12f,
            windX = 2.4f, windAbs = 3.4f,
        )
        9 -> p(WeatherScene.FOG).copy(
            cloud = 0.72f, cloudDark = 0.3f, fog = 0.82f, sun = 0.08f,
        )
        else -> null
    }
}

/** daylight 0..1, sun progress, altitude sin -- same model as the sky. */
private fun sunState(bundle: WeatherBundle): Triple<Float, Float, Float> {
    val station = bundle.station
    val tz = TimeZone.getTimeZone(station.tz)
    val cal = Calendar.getInstance(tz)
    val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60f + cal.get(Calendar.MINUTE)
    val sun = if (station.lat != null && station.lon != null) {
        sunTimes(station.lat, station.lon, station.tz)
    } else null
    fun parse(hhmm: String?): Float? {
        val parts = hhmm?.split(":") ?: return null
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return h * 60f + m
    }
    val rise = parse(sun?.first) ?: 390f
    val set = parse(sun?.second) ?: 1110f
    val progress = (minutes - rise) / (set - rise).coerceAtLeast(60f)
    val altitude = if (progress in 0f..1f) sin(PI * progress).toFloat()
    else -0.5f
    val t = ((altitude + 0.14f) / 0.52f).coerceIn(0f, 1f)
    val daylight = t * t * (3f - 2f * t)
    return Triple(daylight, progress.coerceIn(0f, 1f), altitude)
}

// ---------------------------------------------------------------------
// Pre-rendered soft sprites (clouds / fog). Layered radial-falloff
// masses with shaded undersides, blurred once via down/up sampling.
// ---------------------------------------------------------------------

private fun blurred(bmp: android.graphics.Bitmap, factor: Int): android.graphics.Bitmap {
    val small = android.graphics.Bitmap.createScaledBitmap(
        bmp, max(8, bmp.width / factor), max(8, bmp.height / factor), true,
    )
    val out = android.graphics.Bitmap.createScaledBitmap(
        small, bmp.width, bmp.height, true,
    )
    if (small !== out) small.recycle()
    bmp.recycle()
    return out
}

private fun blob(
    canvas: android.graphics.Canvas, cx: Float, cy: Float,
    rx: Float, ry: Float, color: Int, alpha: Int,
) {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.shader = android.graphics.RadialGradient(
        cx, cy, max(rx, ry),
        intArrayOf(
            android.graphics.Color.argb(alpha, android.graphics.Color.red(color),
                android.graphics.Color.green(color), android.graphics.Color.blue(color)),
            android.graphics.Color.argb(0, android.graphics.Color.red(color),
                android.graphics.Color.green(color), android.graphics.Color.blue(color)),
        ),
        floatArrayOf(0f, 1f), android.graphics.Shader.TileMode.CLAMP,
    )
    canvas.save()
    canvas.translate(cx, cy)
    canvas.scale(1f, ry / rx)
    canvas.drawCircle(0f, 0f, rx, paint)
    canvas.restore()
}

/** One volumetric cloud: bright crown, shaded belly, ragged soft edge. */
private fun cloudSprite(seed: Int): ImageBitmap {
    val w = 512; val h = 256
    var bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val rnd = Random(seed)
    // Belly shading first (grey masses low in the cloud).
    repeat(26) {
        val fx = 0.16f + rnd.nextFloat() * 0.68f
        val fy = 0.52f + rnd.nextFloat() * 0.26f
        val r = 46f + rnd.nextFloat() * 86f
        blob(canvas, fx * w, fy * h, r, r * 0.55f, 0xFF9AA7B4.toInt(), 46)
    }
    // Main body.
    repeat(42) {
        val t = rnd.nextFloat()
        val fx = 0.10f + t * 0.80f
        // Crown profile: taller in the middle, tapering at the edges.
        val crown = sin(t * PI.toFloat())
        val fy = 0.58f - crown * (0.10f + rnd.nextFloat() * 0.22f) +
            (rnd.nextFloat() - 0.5f) * 0.10f
        val r = (38f + rnd.nextFloat() * 78f) * (0.55f + crown * 0.65f)
        blob(canvas, fx * w, fy * h, r, r * 0.62f, 0xFFFFFFFF.toInt(), 52)
    }
    // Lit crown highlights.
    repeat(16) {
        val t = 0.2f + rnd.nextFloat() * 0.6f
        val fx = 0.10f + t * 0.80f
        val fy = 0.40f - sin(t * PI.toFloat()) * 0.16f + (rnd.nextFloat() - 0.5f) * 0.06f
        val r = 30f + rnd.nextFloat() * 52f
        blob(canvas, fx * w, fy * h, r, r * 0.55f, 0xFFFFFFFF.toInt(), 60)
    }
    bmp = blurred(bmp, 5)
    return bmp.asImageBitmap()
}

/** Wide soft fog band: layered horizontal masses, no hard edge. */
private fun fogSprite(seed: Int): ImageBitmap {
    val w = 512; val h = 192
    var bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val rnd = Random(seed)
    repeat(46) {
        val fx = rnd.nextFloat()
        val fy = 0.30f + rnd.nextFloat() * 0.45f
        val rx = 90f + rnd.nextFloat() * 170f
        blob(canvas, fx * w, fy * h, rx, rx * 0.20f, 0xFFFFFFFF.toInt(), 40)
    }
    bmp = blurred(bmp, 6)
    return bmp.asImageBitmap()
}

// ---------------------------------------------------------------------
// Simulation pools
// ---------------------------------------------------------------------

private class CloudP {
    var x = 0f; var y = 0f; var scale = 1f; var depth = 0.5f
    var speedMul = 1f; var alpha = 0f; var sprite = 0; var phase = 0f
}

private class Flake {
    var x = 0f; var y = 0f; var vx = 0f; var vy = 0f; var z = 0f
    var rot = 0f; var rotV = 0f; var phase = 0f; var alive = false
}

private class DustP {
    var x = 0f; var y = 0f; var z = 0f; var phase = 0f; var alive = false
}

private class SceneSim(cloudCount: Int, flakeCount: Int) {
    val clouds = Array(cloudCount) { CloudP() }
    val flakes = Array(flakeCount) { Flake() }
    val dust = Array(80) { DustP() }
    // Eased parameters (the visible scene state).
    var rain = 0f; var snow = 0f; var cloud = 0.4f; var cloudDark = 0.3f
    var fog = 0f; var fogWarm = 0f; var dustStorm = 0f; var sun = 0f
    var lightning = 0f; var rainbow = 0f; var windX = 0f; var windAbs = 0f
    var daylight = 1f; var sunProgress = 0.5f; var sunAltitude = 0.6f
    var time = 0f
    var quality = 1f
    // Lightning state machine.
    var flash = 0f
    var nextStrike = 2.5f
    var strikeAge = 99f
    val boltX = FloatArray(14)
    val boltY = FloatArray(14)
    var boltBranch = 0f
    private val rnd = Random(20261218)
    private var seeded = false

    private fun seed() {
        clouds.forEachIndexed { i, c ->
            c.x = rnd.nextFloat() * 1.5f - 0.25f
            c.depth = (i % 4) / 3f // four height layers
            c.y = -0.06f + c.depth * 0.30f + rnd.nextFloat() * 0.08f
            c.scale = 0.55f + c.depth * 0.9f + rnd.nextFloat() * 0.35f
            c.speedMul = 0.5f + c.depth * 0.9f
            c.sprite = i % 3
            c.phase = rnd.nextFloat() * 6.283f
        }
        clouds.sortBy { it.depth } // far first, fixed draw order
        seeded = true
    }

    fun step(dtRaw: Float, t: SceneParams) {
        if (!seeded) seed()
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        time += dt
        // Parameter interpolation: weather morphs, never cuts.
        val k = 1f - exp(-dt / 1.7f)
        val kSlow = 1f - exp(-dt / 3.2f)
        rain += (t.rain - rain) * k
        snow += (t.snow - snow) * k
        cloud += (t.cloud - cloud) * kSlow
        cloudDark += (t.cloudDark - cloudDark) * k
        fog += (t.fog - fog) * kSlow
        fogWarm += (t.fogWarm - fogWarm) * k
        dustStorm += (t.dustStorm - dustStorm) * k
        sun += (t.sun - sun) * kSlow
        lightning += (t.lightning - lightning) * k
        rainbow += (t.rainbow - rainbow) * kSlow
        windX += (t.windX - windX) * (1f - exp(-dt / 2.5f))
        windAbs += (t.windAbs - windAbs) * (1f - exp(-dt / 2.5f))
        daylight += (t.daylight - daylight) * kSlow
        sunProgress += (t.sunProgress - sunProgress) * kSlow
        sunAltitude += (t.sunAltitude - sunAltitude) * kSlow

        val gust = 1f + 0.35f * sin(time * 0.37f) + 0.22f * sin(time * 0.91f + 1.7f)
        val windNow = windX * gust

        // Clouds: drift with the wind field, faster when nearer/lower.
        val activeClouds = (clouds.size * cloud * quality.coerceAtLeast(0.55f)).toInt()
        clouds.forEachIndexed { i, c ->
            val targetAlpha = if (i < activeClouds) 1f else 0f
            c.alpha += (targetAlpha - c.alpha) * (1f - exp(-dt / 2.2f))
            val baseDrift = 0.0016f + windAbs * 0.00045f
            c.x += (baseDrift * c.speedMul + windNow * 0.0011f * c.speedMul) * dt
            c.y += sin(time * 0.05f + c.phase) * 0.000012f
            val halfW = 0.34f * c.scale
            if (c.x - halfW > 1.05f) c.x = -halfW - 0.05f
            if (c.x + halfW < -0.05f) c.x = 1.05f + halfW
        }

        // Snow: gravity to a low terminal velocity, strong drag, sway
        // turbulence, rotation, wind drift by depth.
        val flakeBudget = (flakes.size * quality).toInt()
        val flakeTarget = (flakeBudget * (0.15f + 0.85f * snow)).toInt()
        var aliveFlakes = 0
        for (f in flakes) if (f.alive) aliveFlakes++
        var spawnBudget = max(2, (dt * 220f * snow).toInt())
        for (f in flakes) {
            if (!f.alive) {
                if (snow > 0.02f && aliveFlakes < flakeTarget && spawnBudget > 0) {
                    spawnFlake(f, anywhere = snow < 0.06f)
                    aliveFlakes++; spawnBudget--
                } else continue
            }
            val terminal = (0.045f + 0.11f * f.z) * (0.85f + 0.45f * snow)
            f.vy += (terminal - f.vy) * (1f - exp(-dt * 1.6f))
            val sway = sin(time * (0.9f + f.z) + f.phase) * 0.016f * (0.4f + f.z)
            val windTarget = (windNow * 0.008f * (0.3f + 0.7f * f.z))
                .coerceIn(-0.22f, 0.22f) + sway
            f.vx += (windTarget - f.vx) * (1f - exp(-dt * 1.4f))
            f.x += f.vx * dt
            f.y += f.vy * dt
            f.rot += f.rotV * dt
            if (f.x < -0.04f) f.x += 1.08f else if (f.x > 1.04f) f.x -= 1.08f
            if (f.y >= 1.01f) {
                if (snow > 0.02f && aliveFlakes <= flakeTarget) spawnFlake(f, false)
                else { f.alive = false; aliveFlakes-- }
            }
        }

        // Air dust (sun motes) / sand grains: same pool, two regimes.
        val dustTarget = when {
            dustStorm > 0.05f -> (dust.size * dustStorm * quality).toInt()
            sun > 0.35f && daylight > 0.4f -> (dust.size * 0.45f * sun * quality).toInt()
            else -> 0
        }
        var aliveDust = 0
        for (d in dust) if (d.alive) aliveDust++
        for (d in dust) {
            if (!d.alive) {
                if (aliveDust < dustTarget) {
                    d.x = rnd.nextFloat(); d.y = rnd.nextFloat()
                    d.z = rnd.nextFloat(); d.phase = rnd.nextFloat() * 6.283f
                    d.alive = true; aliveDust++
                } else continue
            }
            val storm = dustStorm
            d.x += (windNow * (0.002f + storm * 0.05f) * (0.4f + d.z) +
                sin(time * 0.6f + d.phase) * 0.0022f) * dt
            d.y += (sin(time * 0.45f + d.phase * 1.7f) * 0.0035f +
                storm * 0.01f * sin(time * 2.2f + d.phase)) * dt
            if (d.x < -0.03f) d.x += 1.06f else if (d.x > 1.03f) d.x -= 1.06f
            if (d.y < -0.03f) d.y += 1.06f else if (d.y > 1.03f) d.y -= 1.06f
            if (aliveDust > dustTarget && rnd.nextFloat() < dt * 0.5f) {
                d.alive = false; aliveDust--
            }
        }

        // Lightning: random strikes, double-flash envelope.
        strikeAge += dt
        if (lightning > 0.05f) {
            nextStrike -= dt * lightning
            if (nextStrike <= 0f) {
                nextStrike = 2.2f + rnd.nextFloat() * 6.5f
                strikeAge = 0f
                var bx = 0.15f + rnd.nextFloat() * 0.7f
                for (i in boltX.indices) {
                    boltX[i] = bx
                    boltY[i] = i / (boltX.size - 1f) * 0.52f
                    bx += (rnd.nextFloat() - 0.5f) * 0.055f
                }
                boltBranch = rnd.nextFloat()
            }
        }
        flash = when {
            strikeAge < 0.07f -> strikeAge / 0.07f
            strikeAge < 0.16f -> 1f - (strikeAge - 0.07f) / 0.09f * 0.75f
            strikeAge < 0.24f -> 0.25f + (strikeAge - 0.16f) / 0.08f * 0.55f
            strikeAge < 0.55f -> 0.8f * exp(-(strikeAge - 0.24f) * 9f)
            else -> 0f
        } * lightning.coerceAtMost(1f)
    }

    private fun spawnFlake(f: Flake, anywhere: Boolean) {
        f.z = rnd.nextFloat().let { it * it * 0.55f + it * 0.45f }
        f.x = rnd.nextFloat() * 1.08f - 0.04f
        f.y = if (anywhere) rnd.nextFloat() else -rnd.nextFloat() * 0.06f
        f.vx = 0f
        f.vy = (0.045f + 0.11f * f.z) * 0.6f
        f.rot = rnd.nextFloat() * 6.283f
        f.rotV = (rnd.nextFloat() - 0.5f) * 2.4f
        f.phase = rnd.nextFloat() * 6.283f
        f.alive = true
    }
}

@Composable
private fun rememberSceneRunning(): Boolean {
    var running by remember { mutableStateOf(true) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, event ->
            running = event != Lifecycle.Event.ON_STOP &&
                event != Lifecycle.Event.ON_PAUSE
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return running
}

/**
 * Full weather layer behind the glass cards: sun/moon/stars, rainbow,
 * clouds, fog, snow, dust, lightning -- then the rain engine on top.
 * Outside backdrop sampling, so none of it re-shades the cards.
 */
@Composable
fun WeatherLayer(bundle: WeatherBundle?, modifier: Modifier = Modifier) {
    SceneLayer(bundle, modifier)
    RainLayer(bundle, modifier)
}

@Composable
private fun SceneLayer(bundle: WeatherBundle?, modifier: Modifier = Modifier) {
    val params = sceneParams(bundle)
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
        ) == 0f
    }
    if (reduceMotion) return
    val budgets = remember {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val cores = Runtime.getRuntime().availableProcessors()
        when {
            am.isLowRamDevice -> 10 to 130
            cores >= 8 -> 16 to 280
            cores >= 6 -> 14 to 220
            else -> 12 to 170
        }
    }
    val sim = remember(budgets) { SceneSim(budgets.first, budgets.second) }
    val cloudSprites = remember { listOf(cloudSprite(11), cloudSprite(47), cloudSprite(83)) }
    val fogSprites = remember { listOf(fogSprite(5), fogSprite(29)) }
    val stars = remember {
        val rnd = Random(4242)
        FloatArray(90 * 3) { i ->
            when (i % 3) {
                0 -> rnd.nextFloat()
                1 -> rnd.nextFloat() * 0.75f
                else -> rnd.nextFloat()
            }
        }
    }
    val running = rememberSceneRunning()
    var frame by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current.density
    val paramsState = remember { mutableStateOf(params) }
    paramsState.value = params

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = 0L
        var emaMs = 16f
        var slowFrames = 0
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dtMs = (now - last) / 1_000_000f
                    emaMs = emaMs * 0.92f + dtMs * 0.08f
                    if (emaMs > 21f) {
                        if (++slowFrames > 45) {
                            sim.quality = max(0.4f, sim.quality - 0.18f)
                            slowFrames = 0; emaMs = 16f
                        }
                    } else {
                        slowFrames = 0
                        if (emaMs < 12.5f) sim.quality = min(1f, sim.quality + 0.002f)
                    }
                    sim.step(dtMs / 1000f, paramsState.value)
                }
                last = now
                frame++
            }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        @Suppress("UNUSED_EXPRESSION") frame
        val w = size.width; val h = size.height
        val day = sim.daylight
        val sunX = (0.16f + 0.68f * sim.sunProgress) * w
        val sunY = (0.40f - 0.30f * sim.sunAltitude.coerceIn(0f, 1f)) * h
        // Colour temperature: warm at the horizon, neutral at noon.
        val warm = (1f - sim.sunAltitude.coerceIn(0f, 1f))
        val sunColor = lerp(Color(0xFFFFF6E0), Color(0xFFFFB066), warm * 0.85f)

        // Night stars + moon glow on clear-ish nights.
        val starAlpha = (1f - day) * (1f - sim.cloud * 0.85f) * (1f - sim.fog)
        if (starAlpha > 0.02f) {
            var i = 0
            while (i < stars.size) {
                val tw = 0.55f + 0.45f * sin(sim.time * 1.4f + stars[i + 2] * 20f)
                drawCircle(
                    color = Color.White.copy(alpha = starAlpha * 0.55f * tw * stars[i + 2]),
                    radius = (0.6f + stars[i + 2] * 1.1f) * density * 0.6f,
                    center = Offset(stars[i] * w, stars[i + 1] * h),
                )
                i += 3
            }
            // Moon: soft disc + halo, upper right.
            val moonC = Offset(w * 0.78f, h * 0.16f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        Color(0xFFDCE9F8).copy(alpha = starAlpha * 0.35f),
                        Color.Transparent,
                    ),
                    center = moonC, radius = w * 0.22f,
                ),
                radius = w * 0.22f, center = moonC,
            )
            drawCircle(
                color = Color(0xFFF2F6FC).copy(alpha = starAlpha * 0.9f),
                radius = 17f * density * 0.62f, center = moonC,
            )
            drawCircle(
                color = Color(0xFFC9D6E8).copy(alpha = starAlpha * 0.35f),
                radius = 13f * density * 0.62f,
                center = Offset(moonC.x - 6f * density * 0.62f, moonC.y - 3f * density * 0.62f),
            )
        }

        // Sun: layered glow, scattering halo, bright core. Dimmed by
        // cloud cover (a cloud crossing the sun dims the scene).
        val sunVis = sim.sun * day * (1f - sim.cloud * 0.55f)
        if (sunVis > 0.02f) {
            val haloR = w * (0.55f + warm * 0.25f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        sunColor.copy(alpha = 0.34f * sunVis),
                        sunColor.copy(alpha = 0.13f * sunVis),
                        Color.Transparent,
                    ),
                    center = Offset(sunX, sunY), radius = haloR,
                ),
                radius = haloR, center = Offset(sunX, sunY),
            )
            val coreR = w * 0.16f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        Color.White.copy(alpha = 0.75f * sunVis),
                        sunColor.copy(alpha = 0.38f * sunVis),
                        Color.Transparent,
                    ),
                    center = Offset(sunX, sunY), radius = coreR,
                ),
                radius = coreR, center = Offset(sunX, sunY),
            )
            // Occasional soft light shaft drift (very faint).
            val shaft = 0.5f + 0.5f * sin(sim.time * 0.11f)
            drawLine(
                color = sunColor.copy(alpha = 0.05f * sunVis * shaft),
                start = Offset(sunX - w * 0.05f, sunY),
                end = Offset(sunX - w * 0.38f, h * 0.95f),
                strokeWidth = w * 0.16f, cap = StrokeCap.Round,
            )
        }

        // Rainbow: opposite the sun, soft spectral arcs.
        if (sim.rainbow > 0.02f && day > 0.15f) {
            val cx = w * (0.5f + (0.5f - sim.sunProgress) * 0.3f)
            val cy = h * 0.98f
            val baseR = w * 0.78f
            val bands = listOf(
                Color(0xFFFF6B5E), Color(0xFFFFA94D), Color(0xFFFFE066),
                Color(0xFF8CE99A), Color(0xFF66D9E8), Color(0xFF748FFC),
                Color(0xFFB197FC),
            )
            bands.forEachIndexed { i, c ->
                val r = baseR - i * w * 0.016f
                drawArc(
                    color = c.copy(alpha = 0.16f * sim.rainbow * day),
                    startAngle = 180f, sweepAngle = 180f, useCenter = false,
                    topLeft = Offset(cx - r, cy - r), size = Size(r * 2f, r * 2f),
                    style = Stroke(width = w * 0.017f),
                )
            }
        }

        // Clouds, far layer first. Tint darkens with cloudDark and
        // night; warm rim when the sun is low.
        val cloudTint = run {
            val dayTint = lerp(Color(0xFFFFFFFF), Color(0xFF5A6B80), sim.cloudDark)
            val nightTint = lerp(Color(0xFF8FA5C4), Color(0xFF2A3850), sim.cloudDark)
            val base = lerp(nightTint, dayTint, day)
            lerp(base, Color(0xFFFFC9A3), warm * day * sim.sun * 0.35f)
        }
        for (c in sim.clouds) {
            if (c.alpha < 0.01f) continue
            val cw = w * 0.92f * c.scale
            val ch = cw * 0.5f
            val alpha = c.alpha * (0.34f + 0.5f * sim.cloud) *
                (0.55f + 0.45f * c.depth) * (0.45f + 0.55f * day)
            drawImage(
                image = cloudSprites[c.sprite],
                dstOffset = IntOffset(
                    (c.x * w - cw / 2f).toInt(), (c.y * h - ch / 2f).toInt(),
                ),
                dstSize = IntSize(cw.toInt(), ch.toInt()),
                alpha = alpha.coerceIn(0f, 0.92f),
                colorFilter = ColorFilter.tint(cloudTint, BlendMode.Modulate),
            )
        }

        // Back fog layer (behind snow/dust): slow volumetric bands.
        drawFog(sim, fogSprites, w, h, front = false)

        // Snow: far flakes soft dots, near flakes rotating six-arm stars.
        if (sim.snow > 0.01f) {
            val snowAlpha = (0.35f + 0.65f * sim.snow) * (0.35f + 0.65f * day)
            // Far snow curtain for blizzard depth.
            if (sim.snow > 0.6f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = (sim.snow - 0.6f) * 0.10f),
                            Color.Transparent,
                        ),
                    ),
                )
            }
            for (f in sim.flakes) {
                if (!f.alive) continue
                val x = f.x * w; val y = f.y * h
                val r = (0.9f + 2.6f * f.z) * density * 0.62f
                val alpha = (0.18f + 0.62f * f.z) * snowAlpha
                if (f.z > 0.62f) {
                    for (arm in 0 until 3) {
                        val a = f.rot + arm * PI.toFloat() / 3f
                        val dx = cos(a) * r * 1.7f; val dy = sin(a) * r * 1.7f
                        drawLine(
                            color = Color.White.copy(alpha = alpha),
                            start = Offset(x - dx, y - dy), end = Offset(x + dx, y + dy),
                            strokeWidth = 1f * density * 0.55f, cap = StrokeCap.Round,
                        )
                    }
                    drawCircle(
                        color = Color.White.copy(alpha = alpha),
                        radius = r * 0.45f, center = Offset(x, y),
                    )
                } else {
                    drawCircle(
                        color = Color.White.copy(alpha = alpha),
                        radius = r, center = Offset(x, y),
                    )
                }
            }
        }

        // Dust: golden motes in sunlight, or sand grains in a storm.
        val storm = sim.dustStorm
        if (storm > 0.02f || (sim.sun > 0.3f && day > 0.35f)) {
            for (d in sim.dust) {
                if (!d.alive) continue
                val x = d.x * w; val y = d.y * h
                if (storm > 0.02f) {
                    val len = (6f + 26f * storm * (0.4f + d.z)) * density * 0.62f
                    val dir = if (sim.windX >= 0f) 1f else -1f
                    drawLine(
                        color = Color(0xFFD9B98A).copy(
                            alpha = (0.10f + 0.30f * d.z) * storm * (0.3f + 0.7f * day),
                        ),
                        start = Offset(x, y), end = Offset(x + len * dir, y + len * 0.08f),
                        strokeWidth = (0.7f + d.z) * density * 0.55f, cap = StrokeCap.Round,
                    )
                } else {
                    val tw = 0.5f + 0.5f * sin(sim.time * 0.8f + d.phase * 3f)
                    drawCircle(
                        color = Color(0xFFFFE9BE).copy(
                            alpha = 0.16f * sim.sun * day * tw * (0.3f + d.z),
                        ),
                        radius = (0.7f + 1.3f * d.z) * density * 0.6f,
                        center = Offset(x, y),
                    )
                }
            }
        }

        // Front fog: nearer, faster, denser at the bottom.
        drawFog(sim, fogSprites, w, h, front = true)

        // Lightning: bolt + global illumination flash.
        if (sim.flash > 0.01f) {
            drawRect(color = Color(0xFFEAF2FF).copy(alpha = sim.flash * 0.20f))
            if (sim.strikeAge < 0.30f) {
                val boltAlpha = sim.flash.coerceIn(0f, 1f)
                for (pass in 0..1) {
                    val width = if (pass == 0) 5.5f else 1.8f
                    val alpha = if (pass == 0) boltAlpha * 0.30f else boltAlpha * 0.9f
                    for (i in 0 until sim.boltX.size - 1) {
                        drawLine(
                            color = Color(0xFFF4F9FF).copy(alpha = alpha),
                            start = Offset(sim.boltX[i] * w, sim.boltY[i] * h),
                            end = Offset(sim.boltX[i + 1] * w, sim.boltY[i + 1] * h),
                            strokeWidth = width * density * 0.62f, cap = StrokeCap.Round,
                        )
                    }
                    // One branch fork.
                    val bi = 5
                    drawLine(
                        color = Color(0xFFF4F9FF).copy(alpha = alpha * 0.7f),
                        start = Offset(sim.boltX[bi] * w, sim.boltY[bi] * h),
                        end = Offset(
                            (sim.boltX[bi] + (sim.boltBranch - 0.5f) * 0.22f) * w,
                            (sim.boltY[bi] + 0.16f) * h,
                        ),
                        strokeWidth = width * 0.6f * density * 0.62f, cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFog(
    sim: SceneSim, sprites: List<ImageBitmap>, w: Float, h: Float, front: Boolean,
) {
    if (sim.fog < 0.015f) return
    val tint = lerp(Color(0xFF5E748C), Color(0xFFD7E2EC), sim.daylight)
    drawFogLayers(sim, sprites, w, h, front, tint)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFogLayers(
    sim: SceneSim, sprites: List<ImageBitmap>, w: Float, h: Float,
    front: Boolean, tint: Color,
) {
    val warmTint = lerp(tint, Color(0xFFC9B490), sim.fogWarm * 0.8f)
    val layers = if (front) 3 else 2
    for (i in 0 until layers) {
        val depth = if (front) 0.55f + i * 0.22f else 0.2f + i * 0.2f
        val speed = (0.004f + sim.windAbs * 0.0012f) * depth *
            (if (sim.windX < 0f) -1f else 1f)
        val span = 1.6f
        var fx = ((sim.time * speed + i * 0.53f) % span + span) % span - 0.3f
        val fw = w * (1.15f + depth * 0.5f)
        val fh = h * (0.34f + depth * 0.22f)
        val fy = h * (if (front) 0.52f + i * 0.17f else 0.18f + i * 0.24f)
        val alpha = sim.fog * (if (front) 0.30f else 0.20f) *
            (0.6f + 0.4f * depth) * (0.4f + 0.6f * sim.daylight)
        // Two tiles for wrap-around coverage.
        for (tile in 0..1) {
            drawImage(
                image = sprites[i % sprites.size],
                dstOffset = IntOffset(((fx + tile * 1.15f) * w - fw / 2f).toInt(), (fy - fh / 2f).toInt()),
                dstSize = IntSize(fw.toInt(), fh.toInt()),
                alpha = alpha.coerceIn(0f, 0.85f),
                colorFilter = ColorFilter.tint(warmTint, BlendMode.Modulate),
            )
        }
        fx += 0f // (position derived from time; no state to advance)
    }
    // Ground-hugging density gradient on the front pass.
    if (front) {
        drawRect(
            brush = Brush.verticalGradient(
                0.45f to Color.Transparent,
                1f to warmTint.copy(alpha = sim.fog * 0.28f * (0.35f + 0.65f * sim.daylight)),
            ),
        )
    }
}
