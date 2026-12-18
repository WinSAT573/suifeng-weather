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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.winset.weather.data.WeatherBundle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Real-time rain particle engine (phase 1: rain only).
 *
 * Data layer -> [RainParams] -> renderer. The engine never reads the API
 * models directly beyond the params mapping below, and never recreates
 * the scene on a weather refresh: intensity / wind targets change and
 * the simulation eases toward them.
 *
 * Physics per drop: gravity accelerates toward a depth-dependent
 * terminal velocity (air drag), horizontal velocity eases toward the
 * wind field (mean wind + slow gusts + per-drop turbulence). Depth
 * drives speed, streak length, stroke width and alpha, so far rain is
 * fine and faint, near rain is fast and bright. Near drops landing at
 * the bottom spawn pooled splash ripples + micro droplets.
 *
 * Performance: fixed object pools (zero allocation in the frame loop),
 * particle budget from device class, adaptive quality from measured
 * frame time, frame-clock driven, paused in background, and the layer
 * sits OUTSIDE the glass backdrop sampling so cards never re-sample
 * because of rain.
 */

/** Debug/preview override: 0 = auto (real data), 1 = rain, 2 = storm. */
object RainPreview {
    var mode by mutableIntStateOf(0)
}

data class RainParams(
    /** 0 = dry .. 1 = storm. */
    val intensity: Float,
    /** Signed horizontal wind, m/s. Positive blows toward +x (eastward). */
    val windMs: Float,
    /** 0..1 cloud cover, dims the rain slightly. */
    val cloud: Float,
)

fun rainParams(bundle: WeatherBundle?): RainParams {
    when (RainPreview.mode) {
        1 -> return RainParams(0.55f, bundle?.now?.windSpeed?.toFloat()?.times(0.4f) ?: 1.2f, 0.85f)
        2 -> return RainParams(1f, 6.5f, 1f)
    }
    if (bundle == null) return RainParams(0f, 0f, 0.5f)
    val now = bundle.now
    val text = now.condition
    val textBase = when {
        text.contains("暴雨") || text.contains("大暴雨") -> 1f
        text.contains("大雨") -> 0.82f
        text.contains("雷") -> 0.72f
        text.contains("中雨") -> 0.58f
        text.contains("雨夹雪") -> 0.42f
        text.contains("小雨") || text.contains("毛毛雨") -> 0.34f
        text.contains("阵雨") -> 0.5f
        text.contains("雨") -> 0.48f
        else -> 0f
    }
    // Measured precipitation (mm, roughly per hour) can raise intensity
    // above the label, e.g. labelled 小雨 but 6mm falling.
    val precip = now.precip?.toFloat()
        ?: bundle.hourly.firstOrNull()?.precipMm?.toFloat()
    val precipIntensity = if (precip != null && precip > 0f) {
        (precip / 9f).coerceIn(0.15f, 1f)
    } else 0f
    val intensity = max(textBase, if (textBase > 0f) precipIntensity else 0f)
    // Wind FROM direction -> horizontal component of where it blows TO.
    val speed = now.windSpeed?.toFloat() ?: 0f
    val deg = now.windDirDeg?.toFloat()
    val windX = if (deg != null) -sin(deg * PI.toFloat() / 180f) * speed else speed * 0.35f
    val cloud = ((now.cloudCover ?: 70.0) / 100.0).toFloat().coerceIn(0f, 1f)
    return RainParams(intensity, windX, cloud)
}

private class Drop {
    var x = 0f; var y = 0f          // fractions of width / height
    var vx = 0f; var vy = 0f        // fractions per second
    var z = 0f                      // depth 0 far .. 1 near
    var phase = 0f
    var alive = false
}

private class Splash {
    var x = 0f; var age = 0f; var life = 0.45f; var size = 1f
    var alive = false
}

private class RainSim(maxDrops: Int) {
    val drops = Array(maxDrops) { Drop() }
    val splashes = Array(96) { Splash() }
    var intensity = 0f              // eased current intensity
    var wind = 0f                   // eased wind m/s
    var time = 0f
    var quality = 1f                // adaptive 0.4..1
    private val rnd = Random(20261218)

    fun step(dtRaw: Float, target: RainParams) {
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        time += dt
        // Smooth scene transitions: ~1.4s time constant.
        val k = 1f - exp(-dt / 1.4f)
        intensity += (target.intensity - intensity) * k
        wind += (target.windMs - wind) * (1f - exp(-dt / 2.5f))
        if (intensity < 0.004f && target.intensity == 0f) {
            intensity = 0f
            drops.forEach { it.alive = false }
            splashes.forEach { it.alive = false }
            return
        }
        // Gusting wind field: slow sum of sines, never repeats visibly.
        val gust = 1f + 0.35f * sin(time * 0.37f) + 0.22f * sin(time * 0.91f + 1.7f)
        val windNow = wind * gust
        val budget = (drops.size * quality).toInt()
        val activeTarget = (budget * (0.12f + 0.88f * intensity)).toInt()
        var aliveCount = 0
        for (d in drops) if (d.alive) aliveCount++
        // Spawn gradually so density ramps instead of popping.
        var spawnBudget = max(2, (dt * 260f * intensity).toInt())
        for (d in drops) {
            if (!d.alive) {
                if (aliveCount < activeTarget && spawnBudget > 0) {
                    spawn(d, anywhere = intensity < 0.05f)
                    aliveCount++; spawnBudget--
                } else continue
            }
            // Terminal velocity by depth; storm falls faster.
            val terminal = (0.52f + 1.05f * d.z) * (0.82f + 0.38f * intensity)
            // Gravity + drag: exponential approach to terminal.
            d.vy += (terminal - d.vy) * (1f - exp(-dt * 2.4f))
            // Wind field + turbulence; near drops catch more wind.
            val windTarget = (windNow * 0.011f * (0.35f + 0.65f * d.z))
                .coerceIn(-0.30f, 0.30f) +
                sin(time * 1.9f + d.phase) * 0.006f * (0.4f + d.z)
            d.vx += (windTarget - d.vx) * (1f - exp(-dt * 1.8f))
            d.x += d.vx * dt
            d.y += d.vy * dt
            if (d.x < -0.05f) d.x += 1.1f else if (d.x > 1.05f) d.x -= 1.1f
            if (d.y >= 1f) {
                if (d.z > 0.5f && intensity > 0.18f) spawnSplash(d.x, d.z)
                if (aliveCount <= activeTarget) spawn(d, anywhere = false)
                else { d.alive = false; aliveCount-- }
            }
        }
        for (s in splashes) {
            if (!s.alive) continue
            s.age += dt
            if (s.age >= s.life) s.alive = false
        }
    }

    private fun spawn(d: Drop, anywhere: Boolean) {
        d.z = rnd.nextFloat().let { it * it * 0.7f + it * 0.3f } // bias far
        d.x = rnd.nextFloat() * 1.1f - 0.05f
        d.y = if (anywhere) rnd.nextFloat() else -rnd.nextFloat() * 0.08f
        d.vy = (0.52f + 1.05f * d.z) * (0.55f + rnd.nextFloat() * 0.3f)
        d.vx = 0f
        d.phase = rnd.nextFloat() * 6.283f
        d.alive = true
    }

    private fun spawnSplash(x: Float, z: Float) {
        val s = splashes.firstOrNull { !it.alive } ?: return
        s.x = x; s.age = 0f
        s.life = 0.34f + rnd.nextFloat() * 0.22f
        s.size = 0.6f + z * 0.9f
        s.alive = true
    }
}

@Composable
private fun rememberRunning(): Boolean {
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

/** Background rain layer: behind the glass cards, above the sky. */
@Composable
fun RainLayer(bundle: WeatherBundle?, modifier: Modifier = Modifier) {
    val params = rainParams(bundle)
    if (params.intensity <= 0f && RainPreview.mode == 0) {
        // Still compose nothing when dry: zero cost on clear days.
        // (Intensity easing-out is handled by keeping the layer while
        // preview forces rain; a real dry transition fades via alpha
        // below before this branch can trigger on refresh.)
        if (bundle?.conditionKind?.name != "RAIN" &&
            bundle?.conditionKind?.name != "THUNDER"
        ) return
    }
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
        ) == 0f
    }
    if (reduceMotion) return
    val maxDrops = remember {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val cores = Runtime.getRuntime().availableProcessors()
        when {
            am.isLowRamDevice -> 150
            cores >= 8 -> 400
            cores >= 6 -> 310
            else -> 210
        }
    }
    val sim = remember(maxDrops) { RainSim(maxDrops) }
    val running = rememberRunning()
    var frame by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current.density
    // Latest params without restarting the loop.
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
                    // Adaptive quality: sustained slow frames shed
                    // particles; headroom slowly restores them.
                    if (emaMs > 21f) {
                        if (++slowFrames > 45) {
                            sim.quality = max(0.4f, sim.quality - 0.18f)
                            slowFrames = 0; emaMs = 16f
                        }
                    } else {
                        slowFrames = 0
                        if (emaMs < 12.5f) {
                            sim.quality = min(1f, sim.quality + 0.002f)
                        }
                    }
                    sim.step(dtMs / 1000f, paramsState.value)
                }
                last = now
                frame++
            }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        @Suppress("UNUSED_EXPRESSION") frame // redraw each frame tick
        val w = size.width; val h = size.height
        val inten = sim.intensity
        if (inten <= 0.004f) return@Canvas
        val cloudDim = 1f - paramsState.value.cloud * 0.18f
        // Storm rain curtains: broad soft diagonal veils drifting with wind.
        if (inten > 0.62f) {
            val veilAlpha = (inten - 0.62f) * 0.16f
            for (i in 0 until 3) {
                val cx = ((sim.time * 0.014f * (1f + i * 0.4f) + i * 0.37f) % 1.4f - 0.2f) * w
                drawLine(
                    color = Color(0xFFB9D2E8).copy(alpha = veilAlpha),
                    start = Offset(cx - h * 0.08f, -h * 0.05f),
                    end = Offset(cx + h * 0.10f, h * 1.05f),
                    strokeWidth = w * (0.10f + i * 0.035f),
                    cap = StrokeCap.Round,
                )
            }
        }
        val base = Color(0xFFCFE4F5)
        for (d in sim.drops) {
            if (!d.alive) continue
            val x = d.x * w; val y = d.y * h
            // Streak = motion over the last ~20-38ms (depth-scaled).
            val streakT = 0.020f + 0.018f * d.z
            val tailX = x - d.vx * w * streakT
            val tailY = y - d.vy * h * streakT
            val alpha = (0.07f + 0.40f * d.z) * cloudDim *
                (0.55f + 0.45f * inten)
            drawLine(
                color = base.copy(alpha = alpha),
                start = Offset(tailX, tailY),
                end = Offset(x, y),
                strokeWidth = (0.55f + 1.5f * d.z) * density * 0.62f,
                cap = StrokeCap.Round,
            )
            if (d.z > 0.78f) { // near drop head catches light
                drawCircle(
                    color = Color.White.copy(alpha = alpha * 0.75f),
                    radius = (0.8f + d.z) * density * 0.55f,
                    center = Offset(x, y),
                )
            }
        }
        // Splashes at the bottom edge: expanding ripple + micro spray.
        for (s in sim.splashes) {
            if (!s.alive) continue
            val p = s.age / s.life
            val rx = (3f + 15f * p) * s.size * density * 0.62f
            val alpha = (1f - p) * 0.34f * inten
            drawOval(
                color = base.copy(alpha = alpha),
                topLeft = Offset(s.x * w - rx, h - rx * 0.30f - 2f),
                size = Size(rx * 2f, rx * 0.60f),
                style = Stroke(width = 1f * density * 0.55f),
            )
            if (p < 0.55f) {
                val up = sin(p / 0.55f * PI.toFloat()) * 7f * s.size * density * 0.62f
                drawCircle(
                    color = base.copy(alpha = alpha * 1.3f),
                    radius = 1.1f * density * 0.55f,
                    center = Offset(s.x * w - rx * 0.35f, h - 2f - up),
                )
                drawCircle(
                    color = base.copy(alpha = alpha * 1.3f),
                    radius = 0.9f * density * 0.55f,
                    center = Offset(s.x * w + rx * 0.4f, h - 2f - up * 0.75f),
                )
            }
        }
    }
}

private class GlassDrop {
    var x = 0f; var y = 0f; var r = 0f; var vy = 0f
    var state = 0 // 0 growing, 1 sliding
    var trail = 0f
    var alive = false
}

/**
 * Foreground glass droplets: sparse beads that grow, then slide down
 * leaving a fading water trail. Very low count so text stays readable;
 * sits above cards, below the top bar, never intercepts touch (Canvas).
 */
@Composable
fun RainGlassLayer(bundle: WeatherBundle?, modifier: Modifier = Modifier) {
    val params = rainParams(bundle)
    if (params.intensity < 0.22f) return
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
        ) == 0f
    }
    if (reduceMotion) return
    val drops = remember { Array(24) { GlassDrop() } }
    val running = rememberRunning()
    var frame by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current.density
    val paramsState = remember { mutableStateOf(params) }
    paramsState.value = params

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val rnd = Random(777)
        var last = 0L
        var spawnAcc = 0f
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000f / 1000f).coerceIn(0.001f, 0.05f)
                    val inten = paramsState.value.intensity
                    spawnAcc += dt * inten * 2.2f
                    for (d in drops) {
                        if (!d.alive) {
                            if (spawnAcc >= 1f) {
                                spawnAcc -= 1f
                                d.x = rnd.nextFloat(); d.y = rnd.nextFloat() * 0.75f
                                d.r = 0.6f; d.vy = 0f; d.state = 0; d.trail = 0f
                                d.alive = true
                            }
                            continue
                        }
                        if (d.state == 0) {
                            d.r += dt * (0.5f + inten) * (0.6f + rnd.nextFloat() * 0.2f)
                            if (d.r > 2.6f + rnd.nextFloat() * 1.6f) d.state = 1
                        } else {
                            d.vy += dt * 0.10f * (0.7f + inten)
                            d.vy *= exp(-dt * 1.6f) // viscous drag, stop-start feel
                            if (rnd.nextFloat() < dt * 0.7f) d.vy *= 0.25f // catch
                            d.y += d.vy * dt
                            d.trail = min(0.16f, d.trail + d.vy * dt)
                            d.r = max(1.4f, d.r - dt * 0.35f)
                            if (d.y > 1.02f) d.alive = false
                        }
                    }
                }
                last = now
                frame++
            }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        @Suppress("UNUSED_EXPRESSION") frame
        val w = size.width; val h = size.height
        for (d in drops) {
            if (!d.alive) continue
            val x = d.x * w; val y = d.y * h
            val r = d.r * density * 0.85f
            if (d.trail > 0.004f) {
                drawLine(
                    color = Color(0xFFD8EAF8).copy(alpha = 0.10f),
                    start = Offset(x, y - d.trail * h),
                    end = Offset(x, y),
                    strokeWidth = r * 0.85f,
                    cap = StrokeCap.Round,
                )
            }
            // Bead: soft body + bright rim highlight offset up-left.
            drawCircle(
                color = Color(0xFFDCEEFc).copy(alpha = 0.13f),
                radius = r, center = Offset(x, y),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.34f),
                radius = r * 0.34f,
                center = Offset(x - r * 0.34f, y - r * 0.38f),
            )
            drawArc(
                color = Color.White.copy(alpha = 0.20f),
                startAngle = 200f, sweepAngle = 110f, useCenter = false,
                topLeft = Offset(x - r, y - r), size = Size(r * 2f, r * 2f),
                style = Stroke(width = 0.8f * density * 0.6f),
            )
        }
    }
}
