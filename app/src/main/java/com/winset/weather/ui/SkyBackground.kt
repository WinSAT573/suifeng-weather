package com.winset.weather.ui

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winset.weather.data.SkyKind
import com.winset.weather.data.WeatherBundle
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * Dynamic sky system (no external images): condition x day/night palettes
 * built from layered linear + radial gradients, 2-3 huge blurred glow
 * spots drifting on 20-40s cycles, a fine procedural noise layer against
 * colour banding, and -- on cloudy nights -- an extremely faint blurred
 * cloud-flow texture (alpha <= 0.12, never scallop ellipses).
 *
 * The layer is fixed behind content and never redraws with scrolling:
 * drift is a graphicsLayer translation of pre-blurred spots, so the frame
 * cost stays flat and scrolling holds 60fps. Respects the system
 * reduce-animations setting (animator duration scale = 0 -> static sky).
 */

private data class SkyPalette(
    val top: Color, val mid: Color, val bottom: Color,
    val glowA: Color, val glowB: Color, val glowWarm: Color,
)

/**
 * Daytime palette per condition (glow colours carry their own alpha).
 * Each condition owns a distinct hue family — clear sky blue warming
 * toward the horizon, rain teal-grey, snow ice-blue to near-white,
 * overcast neutral grey, fog warm grey — so the screen never sits in
 * one blue-grey register all day.
 */
private fun dayPalette(kind: SkyKind): SkyPalette = when (kind) {
    SkyKind.CLEAR -> SkyPalette(
        Color(0xFF2F7FD0), Color(0xFF6FB1E4), Color(0xFFB9D9EF),
        Color(0xFFCFEAFF).copy(alpha = 0.34f), Color(0xFF8FC4F0).copy(alpha = 0.24f),
        Color(0xFFFFD98F).copy(alpha = 0.26f),
    )
    SkyKind.CLOUDY -> SkyPalette(
        Color(0xFF3E74AC), Color(0xFF739CC0), Color(0xFFAEC8DA),
        Color(0xFFBDD8EE).copy(alpha = 0.28f), Color(0xFF8FB2CC).copy(alpha = 0.22f),
        Color(0xFFF2DCAE).copy(alpha = 0.16f),
    )
    SkyKind.OVERCAST -> SkyPalette(
        Color(0xFF55636E), Color(0xFF7E8C96), Color(0xFFAEB9C0),
        Color(0xFFC2CDD4).copy(alpha = 0.22f), Color(0xFF93A3AD).copy(alpha = 0.20f),
        Color(0xFFE4DCC8).copy(alpha = 0.09f),
    )
    SkyKind.RAIN -> SkyPalette(
        Color(0xFF2E4A5E), Color(0xFF4E7186), Color(0xFF7E9CA8),
        Color(0xFF9FC2CC).copy(alpha = 0.22f), Color(0xFF67879A).copy(alpha = 0.20f),
        Color(0xFFD8C4A2).copy(alpha = 0.07f),
    )
    SkyKind.THUNDER -> SkyPalette(
        Color(0xFF26344E), Color(0xFF3E5270), Color(0xFF647A96),
        Color(0xFF8AA4C4).copy(alpha = 0.22f), Color(0xFF556E8E).copy(alpha = 0.20f),
        Color(0xFFC8B28E).copy(alpha = 0.06f),
    )
    SkyKind.SNOW -> SkyPalette(
        Color(0xFF6E8FB0), Color(0xFFA9C4DC), Color(0xFFE3EEF7),
        Color(0xFFF2F8FC).copy(alpha = 0.30f), Color(0xFFBDD4E8).copy(alpha = 0.24f),
        Color(0xFFF6E3C2).copy(alpha = 0.14f),
    )
    SkyKind.FOG -> SkyPalette(
        Color(0xFF5E6A72), Color(0xFF87939A), Color(0xFFB4BCBC),
        Color(0xFFCBD2CE).copy(alpha = 0.24f), Color(0xFF9AA6A4).copy(alpha = 0.20f),
        Color(0xFFEADFC2).copy(alpha = 0.12f),
    )
    SkyKind.NIGHT -> dayPalette(SkyKind.CLEAR)
}

/** Night palette per condition. Cloudy night follows the reference spec. */
private fun nightPalette(kind: SkyKind): SkyPalette = when (kind) {
    SkyKind.CLOUDY -> SkyPalette(
        Color(0xFF0B1224), Color(0xFF131D33), Color(0xFF1B2740),
        Color(88, 120, 170).copy(alpha = 0.22f),   // mid fog-blue glow
        Color(64, 92, 140).copy(alpha = 0.18f),
        Color(180, 130, 90).copy(alpha = 0.10f),   // faint warm bottom
    )
    SkyKind.RAIN, SkyKind.THUNDER -> SkyPalette(
        Color(0xFF050B14), Color(0xFF0C1726), Color(0xFF16253A),
        Color(70, 100, 142).copy(alpha = 0.20f), Color(48, 72, 108).copy(alpha = 0.16f),
        Color(150, 108, 74).copy(alpha = 0.06f),
    )
    SkyKind.SNOW -> SkyPalette(
        Color(0xFF111E33), Color(0xFF21334C), Color(0xFF354D68),
        Color(140, 170, 205).copy(alpha = 0.22f), Color(96, 128, 168).copy(alpha = 0.18f),
        Color(185, 140, 98).copy(alpha = 0.08f),
    )
    SkyKind.OVERCAST, SkyKind.FOG -> SkyPalette(
        Color(0xFF0A1322), Color(0xFF16243A), Color(0xFF273A52),
        Color(80, 108, 150).copy(alpha = 0.20f), Color(56, 82, 120).copy(alpha = 0.16f),
        Color(168, 122, 84).copy(alpha = 0.07f),
    )
    else -> SkyPalette( // clear night
        Color(0xFF070F20), Color(0xFF101E38), Color(0xFF1E3252),
        Color(86, 122, 178).copy(alpha = 0.24f), Color(58, 88, 138).copy(alpha = 0.18f),
        Color(178, 128, 88).copy(alpha = 0.09f),
    )
}

/** Extra dark tint alpha cards apply over bright skies (readability).
 *  Snow/clear skies are now much brighter, so their cards darken more
 *  to keep white text at contrast. */
fun cardTintAlpha(kind: SkyKind): Float = when (kind) {
    SkyKind.SNOW -> 0.42f
    SkyKind.CLEAR -> 0.34f
    SkyKind.CLOUDY -> 0.30f
    SkyKind.OVERCAST, SkyKind.FOG -> 0.26f
    else -> 0.16f
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun parseMinutes(hhmm: String?): Float? {
    if (hhmm == null) return null
    val parts = hhmm.split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return h * 60f + m
}

/** Procedural fine-grain noise tile (anti-banding), generated once. */
private fun noiseBitmap(): ImageBitmap {
    val size = 256
    val bmp = android.graphics.Bitmap.createBitmap(
        size, size, android.graphics.Bitmap.Config.ARGB_8888,
    )
    val rnd = Random(20261217)
    val pixels = IntArray(size * size)
    for (i in pixels.indices) {
        val v = rnd.nextInt(256)
        pixels[i] = android.graphics.Color.argb(255, v, v, v)
    }
    bmp.setPixels(pixels, 0, size, 0, 0, size, size)
    return bmp.asImageBitmap()
}

/**
 * While any page is scrolling, the sky drift freezes. The sky is the
 * sampled backdrop for every glass surface: if it moves, the backdrop
 * re-records and every card re-samples + re-shades that frame, which is
 * exactly when frames must go to scrolling instead. Drift resumes (from
 * the frozen position, no jump) once scrolling stops.
 */
object SkyMotion {
    var scrolling by mutableStateOf(false)
    /** Edit mode also freezes drift: drag frames go to the gesture,
     *  not to re-sampling every glass surface. */
    var editing by mutableStateOf(false)
}

@Composable
fun SkyBackground(kind: SkyKind, modifier: Modifier = Modifier) {
    SkyBackground(bundle = null, fallbackKind = kind, modifier = modifier)
}

@Composable
fun SkyBackground(bundle: WeatherBundle?, modifier: Modifier = Modifier) {
    SkyBackground(bundle = bundle, fallbackKind = bundle?.skyKind ?: SkyKind.CLOUDY, modifier = modifier)
}

@Composable
private fun SkyBackground(bundle: WeatherBundle?, fallbackKind: SkyKind, modifier: Modifier) {
    // Re-evaluate once a minute so dawn/dusk drift continuously, no jumps.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowMs = System.currentTimeMillis()
        }
    }
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
        ) == 0f
    }
    val kind = bundle?.conditionKind ?: fallbackKind
    val station = bundle?.station
    val tz = TimeZone.getTimeZone(station?.tz ?: "Asia/Shanghai")
    val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMs }
    val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60f + cal.get(Calendar.MINUTE) +
        cal.get(Calendar.SECOND) / 60f
    val sun = if (station?.lat != null && station.lon != null) {
        sunTimes(station.lat, station.lon, station.tz)
    } else null
    val rise = parseMinutes(sun?.first) ?: 390f
    val set = parseMinutes(sun?.second) ?: 1110f
    val dayLength = (set - rise).coerceAtLeast(60f)
    val progress = (minutes - rise) / dayLength
    val altitude: Float
    val sunProgress: Float
    if (progress in 0f..1f) {
        altitude = sin(PI * progress).toFloat()
        sunProgress = progress
    } else {
        val distMin = if (progress < 0f) rise - minutes else minutes - set
        altitude = -(distMin / 180f).coerceIn(0f, 1f) * 0.85f
        sunProgress = progress.coerceIn(0f, 1f)
    }
    val daylight = smoothstep(-0.14f, 0.38f, altitude)
    val twilight = exp(-(altitude / 0.20f) * (altitude / 0.20f))

    val day = dayPalette(kind)
    val night = nightPalette(kind)
    // Dawn/dusk: indigo zenith melting into an orange horizon. The
    // twilight term peaks at sunrise/sunset and is gone by mid-morning,
    // so the warm band is a time-of-day event, not a permanent tint.
    val warmStrength = twilight * when (kind) {
        SkyKind.CLEAR -> 0.92f
        SkyKind.CLOUDY -> 0.72f
        SkyKind.SNOW -> 0.52f
        SkyKind.OVERCAST, SkyKind.FOG -> 0.34f
        else -> 0.20f
    }
    val horizonWarm = if (sunProgress < 0.5f) Color(0xFFF2A65A) else Color(0xFFE87A4E)
    val twilightTop = Color(0xFF3B3F6B)
    val topTarget = lerp(
        lerp(night.top, day.top, daylight), twilightTop, warmStrength * 0.45f,
    )
    val midTarget = lerp(
        lerp(night.mid, day.mid, daylight), horizonWarm, warmStrength * 0.28f,
    )
    val bottomTarget = lerp(
        lerp(night.bottom, day.bottom, daylight), horizonWarm, warmStrength * 0.68f,
    )
    // Animate palette changes (city switch, condition change, dawn)
    // instead of snapping: ~900ms colour crossfade, no flash.
    val colorSpec = androidx.compose.animation.core.tween<Color>(900)
    val top by androidx.compose.animation.animateColorAsState(topTarget, colorSpec, label = "skyTop")
    val midWarm by androidx.compose.animation.animateColorAsState(midTarget, colorSpec, label = "skyMid")
    val bottom by androidx.compose.animation.animateColorAsState(bottomTarget, colorSpec, label = "skyBottom")
    val glowA by androidx.compose.animation.animateColorAsState(
        lerp(night.glowA, day.glowA, daylight), colorSpec, label = "skyGlowA",
    )
    val glowB by androidx.compose.animation.animateColorAsState(
        lerp(night.glowB, day.glowB, daylight), colorSpec, label = "skyGlowB",
    )
    val glowWarm by androidx.compose.animation.animateColorAsState(
        lerp(night.glowWarm, day.glowWarm, daylight), colorSpec, label = "skyGlowWarm",
    )
    val isNight = daylight < 0.35f

    // Slow drift for the glow spots (20-40s cycles). Read only inside
    // graphicsLayer so no recomposition happens per frame.
    val transition = rememberInfiniteTransition(label = "skyDrift")
    val driftA by transition.animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(32_000, easing = LinearEasing), RepeatMode.Reverse,
        ),
        label = "driftA",
    )
    val driftB by transition.animateFloat(
        initialValue = 1f, targetValue = -1f,
        animationSpec = infiniteRepeatable(
            tween(24_000, easing = LinearEasing), RepeatMode.Reverse,
        ),
        label = "driftB",
    )
    val driftC by transition.animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(40_000, easing = LinearEasing), RepeatMode.Reverse,
        ),
        label = "driftC",
    )
    // Frozen drift positions while scrolling (see SkyMotion). The drift
    // lambdas read the animation state only when not scrolling, so a
    // scroll gesture causes zero sky/backdrop invalidations.
    val frozenDrift = remember { FloatArray(3) }
    fun driftValue(index: Int, animated: () -> Float): () -> Float = {
        when {
            reduceMotion -> 0f
            SkyMotion.scrolling || SkyMotion.editing -> frozenDrift[index]
            else -> animated().also { frozenDrift[index] = it }
        }
    }
    val noise = remember { noiseBitmap() }
    val noiseBrush = remember(noise) {
        ShaderBrush(ImageShader(noise, TileMode.Repeated, TileMode.Repeated))
    }

    Box(
        modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to top,
                0.42f to midWarm,
                0.76f to lerp(midWarm, bottom, 0.62f),
                1f to bottom,
            )
        )
    ) {
        // Huge blurred glow spots (radial falloff + 100dp blur layer),
        // drifting via translation only.
        GlowSpot(
            color = glowA, sizeFraction = 1.25f,
            baseX = 0.72f, baseY = 0.30f,
            drift = driftValue(0) { driftA },
            driftRangeDp = 46f,
        )
        GlowSpot(
            color = glowB, sizeFraction = 1.05f,
            baseX = 0.16f, baseY = 0.55f,
            drift = driftValue(1) { driftB },
            driftRangeDp = 36f,
        )
        GlowSpot(
            color = glowWarm, sizeFraction = 1.15f,
            baseX = 0.55f, baseY = 0.98f,
            drift = driftValue(2) { driftC },
            driftRangeDp = 28f,
        )
        // Cloudy night: extremely faint blurred cloud-flow texture.
        if (isNight && (kind == SkyKind.CLOUDY || kind == SkyKind.OVERCAST)) {
            CloudFlow(drift = driftValue(2) { driftC })
        }
        // Fine noise against gradient banding.
        Canvas(Modifier.fillMaxSize()) {
            drawRect(brush = noiseBrush, alpha = 0.04f)
        }
        // Gentle lower vignette for depth.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.55f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.16f),
                )
            )
        )
    }
}

/** One huge soft glow: radial-gradient disc, blurred, slowly translating. */
@Composable
private fun GlowSpot(
    color: Color,
    sizeFraction: Float,
    baseX: Float,
    baseY: Float,
    drift: () -> Float,
    driftRangeDp: Float,
) {
    Canvas(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val d = drift()
                translationX = d * driftRangeDp * density
                translationY = d * driftRangeDp * 0.45f * density
            }
    ) {
        val radius = size.maxDimension * sizeFraction * 0.5f
        val center = Offset(size.width * baseX, size.height * baseY)
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to color,
                    0.45f to color.copy(alpha = color.alpha * 0.55f),
                    0.75f to color.copy(alpha = color.alpha * 0.18f),
                    1f to Color.Transparent,
                ),
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )
    }
}

/** Faint night cloud flow: a few enormous blurred masses, alpha <= 0.12. */
@Composable
private fun CloudFlow(drift: () -> Float) {
    Canvas(
        Modifier.fillMaxSize()
            .graphicsLayer {
                translationX = drift() * 60f * density
            }
    ) {
        val masses = listOf(
            Triple(0.25f, 0.20f, 0.10f),
            Triple(0.78f, 0.36f, 0.08f),
            Triple(0.45f, 0.62f, 0.07f),
            Triple(0.85f, 0.78f, 0.06f),
        )
        masses.forEach { (fx, fy, alpha) ->
            val center = Offset(size.width * fx, size.height * fy)
            val radius = size.maxDimension * 0.42f
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to Color(170, 190, 220).copy(alpha = alpha),
                        0.6f to Color(170, 190, 220).copy(alpha = alpha * 0.4f),
                        1f to Color.Transparent,
                    ),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
    }
}

/** Card tint in the same hue family as the sky (clean, never grey-black). */
fun cardTintColor(kind: SkyKind): Color = when (kind) {
    SkyKind.CLEAR -> Color(0xFF1D5A96)
    SkyKind.CLOUDY -> Color(0xFF2A5A80)
    SkyKind.OVERCAST -> Color(0xFF3E4C56)
    SkyKind.RAIN -> Color(0xFF26465A)
    SkyKind.THUNDER -> Color(0xFF223354)
    SkyKind.SNOW -> Color(0xFF46688A)
    SkyKind.FOG -> Color(0xFF4A565C)
    SkyKind.NIGHT -> Color(0xFF0A1424)
}

/** Top-of-sky color, for the scroll fade mask under the top bar. */
fun skyTopColor(kind: SkyKind): Color = dayPalette(kind).top
