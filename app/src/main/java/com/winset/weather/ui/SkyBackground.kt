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

/** Daytime palette per condition (glow colours carry their own alpha). */
private fun dayPalette(kind: SkyKind): SkyPalette = when (kind) {
    SkyKind.CLEAR -> SkyPalette(
        Color(0xFF2F6BAE), Color(0xFF5E9BD2), Color(0xFF9CC2E2),
        Color(0xFFBFE0FF).copy(alpha = 0.30f), Color(0xFF7FB6E8).copy(alpha = 0.22f),
        Color(0xFFFFE3B0).copy(alpha = 0.16f),
    )
    SkyKind.CLOUDY -> SkyPalette(
        Color(0xFF3E6488), Color(0xFF6787A2), Color(0xFF9AB2C2),
        Color(0xFFA9C4DC).copy(alpha = 0.24f), Color(0xFF7E9DB8).copy(alpha = 0.20f),
        Color(0xFFE8D9BE).copy(alpha = 0.10f),
    )
    SkyKind.OVERCAST -> SkyPalette(
        Color(0xFF42586C), Color(0xFF61788C), Color(0xFF93A9B8),
        Color(0xFF9FB4C6).copy(alpha = 0.20f), Color(0xFF74899E).copy(alpha = 0.18f),
        Color(0xFFD8D2C2).copy(alpha = 0.07f),
    )
    SkyKind.RAIN -> SkyPalette(
        Color(0xFF2B4258), Color(0xFF47637C), Color(0xFF7590A4),
        Color(0xFF8FAEC6).copy(alpha = 0.20f), Color(0xFF5E7E9A).copy(alpha = 0.18f),
        Color(0xFFCBB99E).copy(alpha = 0.06f),
    )
    SkyKind.THUNDER -> SkyPalette(
        Color(0xFF22364E), Color(0xFF3A506A), Color(0xFF627C94),
        Color(0xFF7E9AB8).copy(alpha = 0.20f), Color(0xFF4E6A88).copy(alpha = 0.18f),
        Color(0xFFB9A888).copy(alpha = 0.05f),
    )
    SkyKind.SNOW -> SkyPalette(
        Color(0xFF4E6E8E), Color(0xFF7598B4), Color(0xFFAAC4D6),
        Color(0xFFD6E6F2).copy(alpha = 0.26f), Color(0xFF9AB8D0).copy(alpha = 0.20f),
        Color(0xFFF2E4CC).copy(alpha = 0.10f),
    )
    SkyKind.FOG -> SkyPalette(
        Color(0xFF4A6276), Color(0xFF6E8496), Color(0xFF9EB2BE),
        Color(0xFFB4C4D0).copy(alpha = 0.22f), Color(0xFF8498A8).copy(alpha = 0.18f),
        Color(0xFFE2D8C4).copy(alpha = 0.07f),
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

/** Extra dark tint alpha cards apply over bright skies (readability). */
fun cardTintAlpha(kind: SkyKind): Float = when (kind) {
    SkyKind.CLEAR, SkyKind.CLOUDY, SkyKind.SNOW -> 0.30f
    SkyKind.OVERCAST, SkyKind.FOG -> 0.22f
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
    val top = lerp(night.top, day.top, daylight)
    val mid = lerp(night.mid, day.mid, daylight)
    val warmStrength = twilight * when (kind) {
        SkyKind.CLEAR -> 0.80f
        SkyKind.CLOUDY -> 0.58f
        SkyKind.SNOW -> 0.40f
        SkyKind.OVERCAST, SkyKind.FOG -> 0.26f
        else -> 0.15f
    }
    val horizonWarm = if (sunProgress < 0.5f) Color(0xFFF0A468) else Color(0xFFEC875C)
    val bottom = lerp(lerp(night.bottom, day.bottom, daylight), horizonWarm, warmStrength * 0.55f)
    val midWarm = lerp(mid, horizonWarm, warmStrength * 0.16f)
    val glowA = lerp(night.glowA, day.glowA, daylight)
    val glowB = lerp(night.glowB, day.glowB, daylight)
    val glowWarm = lerp(night.glowWarm, day.glowWarm, daylight)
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
    SkyKind.CLEAR -> Color(0xFF1D4E7E)
    SkyKind.CLOUDY -> Color(0xFF2A4E6E)
    SkyKind.OVERCAST -> Color(0xFF33495E)
    SkyKind.RAIN -> Color(0xFF243C52)
    SkyKind.THUNDER -> Color(0xFF1E3049)
    SkyKind.SNOW -> Color(0xFF3A5A7A)
    SkyKind.FOG -> Color(0xFF3C5266)
    SkyKind.NIGHT -> Color(0xFF0A1424)
}

/** Top-of-sky color, for the scroll fade mask under the top bar. */
fun skyTopColor(kind: SkyKind): Color = dayPalette(kind).top
