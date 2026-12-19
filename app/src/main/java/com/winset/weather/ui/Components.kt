package com.winset.weather.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import com.winset.weather.data.DayForecast
import com.winset.weather.data.HourForecast
import com.winset.weather.data.SkyKind
import com.winset.weather.data.WeatherWarning
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.neoruaa.glasmio.icons.SfIcon

/** Disabled while home cards/tiles are being drag-reordered: backdrop
 * sampling under drag/placement transforms can leave chromatic stripe
 * residue on some GPUs, so edit mode uses a plain translucent fill.
 * Also disabled by the README screenshot renderer: Robolectric's Skia
 * samples the backdrop incorrectly (split-tone buttons, rectangular
 * patches on cards), so screenshots use the same uniform glass. */
val LocalGlassBackdropEnabled = compositionLocalOf { true }

/** Specular rim for the uniform (no-backdrop) glass: bright top edge
 * fading down, matching the rim drawn over real Liquid Glass cards. */
fun glassRimBrush(): Brush = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.26f),
        Color.White.copy(alpha = 0.10f),
        Color.White.copy(alpha = 0.06f),
        Color.Black.copy(alpha = 0.08f),
    )
)

/**
 * Round icon button in uniform translucent glass, used only when
 * backdrop sampling is disabled (edit mode / screenshot rendering);
 * the normal path keeps Glasmio's real Liquid Glass button.
 */
@Composable
fun PlainGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .border(1.dp, glassRimBrush(), androidx.compose.foundation.shape.CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) { content() }
}

val TextPrimary = Color.White
// Contrast: secondary text at white 84%, tertiary at white 72% over darkened
// cards — body text targets 4.5:1, secondary text at least 3:1.
val TextSecondary = Color.White.copy(alpha = 0.84f)
val TextTertiary = Color.White.copy(alpha = 0.72f)

/**
 * Single design-token set for every control: same glass material (Glasmio
 * Regular), same corner radii, same control height, same icon size/weight,
 * same press feedback (Glasmio built-in). Warning level colors are only a
 * small dot accent, never a filled surface.
 */
object DesignTokens {
    // Three hierarchy tiers: hero (no card) > primary cards (precip/hourly/
    // daily) > secondary tiles. Corner, padding and opacity step down by tier.
    val CardCorner = 22.dp
    val TileCorner = 18.dp
    val ChipCorner = 999.dp
    val ControlHeight = 44.dp
    val IconSize = 20.dp
    val SmallIconSize = 16.dp
    // Spacing rhythm: one 4dp-based scale for the whole UI.
    val SpaceXs = 4.dp
    val SpaceSm = 8.dp
    val SpaceMd = 12.dp
    val SpaceLg = 16.dp
    val SpaceXl = 20.dp
    val CardPadding = SpaceLg
    val TilePadding = SpaceLg
    val Gap = 14.dp
    // Desaturated accents, tuned to sit inside the blue-grey palette
    // instead of shouting over it (semantic warning hues stay readable).
    val AccentAmber = Color(0xFFE3A857)
    val AccentBlue = Color(0xFF7FB2D9)
    val AccentGreen = Color(0xFF8FBF9A)
    val AccentRed = Color(0xFFE86A5E)
    val AccentYellow = Color(0xFFE8C766)
    val AccentOrange = Color(0xFFF09A4A)
}

/**
 * One type scale for the whole UI. Hierarchy comes from size + weight +
 * colour steps, never from one-off sizes. Numeric text uses tabular
 * figures so temperatures keep a stable width while values change.
 */
object WeatherType {
    val Tabular = TextStyle(fontFeatureSettings = "tnum")
    val HeroTemp = TextStyle(
        fontSize = 96.sp, lineHeight = 104.sp,
        fontWeight = FontWeight.Light, letterSpacing = (-1).sp,
        fontFeatureSettings = "tnum",
    )
    val PageTitle = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.Medium)
    val CardTitle = TextStyle(
        fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp,
    )
    val Body = TextStyle(fontSize = 15.sp, lineHeight = 21.sp)
    val BodySmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val Caption = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val Micro = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
}

/**
 * Real Liquid Glass card: Glasmio GlassSurface sampling the shared sky
 * backdrop, tuned for frame rate. Large cards are the expensive ones
 * (full-width blur + lens refraction + a 24dp shadow stack each), so
 * they use the light RegularSmall profile (4dp shadow), a smaller frost
 * radius and no lens refraction; the liquid look is kept by the sampled
 * backdrop itself plus a cheap specular rim drawn over the edge. Small
 * tiles/buttons keep the full material. A faint local scrim keeps white
 * text readable on bright skies without making the card opaque.
 */
@Composable
fun GlassCard(
    sky: SkyKind,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    secondary: Boolean = false,
    contentPadding: androidx.compose.ui.unit.Dp? = null,
    content: @Composable () -> Unit,
) {
    val shape = ContinuousRoundedRectangle(
        if (secondary) DesignTokens.TileCorner else DesignTokens.CardCorner
    )
    if (!LocalGlassBackdropEnabled.current) {
        Box(
            modifier.clip(shape)
                .background(Color.White.copy(alpha = 0.07f))
                .background(Color.Black.copy(alpha = 0.05f + cardTintAlpha(sky) * 0.28f))
                .border(1.dp, glassRimBrush(), shape)
                .then(if (onClick != null) Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null, onClick = onClick,
                ) else Modifier)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(
                    contentPadding
                        ?: if (secondary) DesignTokens.TilePadding else DesignTokens.CardPadding
                )
            ) { content() }
        }
        return
    }
    GlassSurface(
        modifier = modifier,
        shape = shape,
        material = NavigationGlassMaterial.RegularSmall,
        frostRadius = 3.dp,
        refractionHeight = 0.dp,
        refractionAmount = 0.dp,
        onClick = onClick,
        contentAlignment = Alignment.TopStart,
    ) {
        Box(
            Modifier.matchParentSize().padding(1.dp).clip(shape)
                .background(Color.Black.copy(alpha = 0.05f + cardTintAlpha(sky) * 0.28f))
        )
        // Specular rim: bright top edge fading to a faint dark bottom
        // edge — the liquid-glass thickness cue, at stroke cost only.
        Box(
            Modifier.matchParentSize().border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.26f),
                        Color.White.copy(alpha = 0.08f),
                        Color.White.copy(alpha = 0.04f),
                        Color.Black.copy(alpha = 0.10f),
                    )
                ),
                shape = shape,
            )
        )
        Column(
            Modifier.fillMaxWidth()
                .padding(
                    contentPadding
                        ?: if (secondary) DesignTokens.TilePadding else DesignTokens.CardPadding
                )
        ) { content() }
    }
}

@Composable
fun CardTitle(icon: String, title: String, trailing: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SfIcon(icon, contentDescription = null, tint = TextTertiary, size = 15.dp)
        Spacer(Modifier.width(DesignTokens.SpaceSm))
        Text(title, color = TextTertiary, style = WeatherType.CardTitle)
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            Text(trailing, color = TextTertiary, style = WeatherType.Caption)
        }
    }
}

fun conditionIcon(condition: String, night: Boolean = false): String = when {
    condition.contains("雷") -> "cloud.bolt.rain.fill"
    condition.contains("雨夹雪") || condition.contains("雪夹雨") -> "cloud.sleet.fill"
    condition.contains("雪") || condition.contains("冰雹") -> "cloud.snow.fill"
    condition.contains("暴雨") || condition.contains("大雨") -> "cloud.heavyrain.fill"
    condition.contains("雨") -> "cloud.rain.fill"
    condition.contains("雾") || condition.contains("霾") -> "cloud.fog.fill"
    condition.contains("阴") -> "cloud.fill"
    condition.contains("多云") -> if (night) "cloud.moon.fill" else "cloud.sun.fill"
    condition.contains("晴") -> if (night) "moon.stars.fill" else "sun.max.fill"
    else -> "cloud.fill"
}

/**
 * Cross-day hour label: tomorrow's 08时 reads 明08时, later days 12/19 08时,
 * so the strip never shows two identical 08时.
 */
/** Drop repeated forecast times (CMA duplicates / stale cache). */
fun dedupeHours(hours: List<HourForecast>): List<HourForecast> {
    val seen = mutableSetOf<Long>()
    return hours.filter { h -> h.epochMs?.let { seen.add(it) } ?: true }
}

fun hourDisplayLabel(h: HourForecast): String {
    val epoch = h.epochMs ?: return h.timeLabel
    val tz = java.util.TimeZone.getTimeZone("Asia/Shanghai")
    val today = java.util.Calendar.getInstance(tz)
    val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = epoch }
    fun dayStart(c: java.util.Calendar) = (c.clone() as java.util.Calendar).apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val diffDays = ((dayStart(cal) - dayStart(today)) / 86_400_000L).toInt()
    return when {
        diffDays <= 0 -> h.timeLabel
        diffDays == 1 -> "明" + h.timeLabel
        else -> "${cal.get(java.util.Calendar.MONTH) + 1}/${cal.get(java.util.Calendar.DAY_OF_MONTH)} " + h.timeLabel
    }
}

@Composable
fun HourlyStrip(hoursIn: List<HourForecast>, fahrenheit: Boolean, modifier: Modifier = Modifier) {
    val hours = dedupeHours(hoursIn)
    if (hours.isEmpty()) {
        Text("逐小时预报暂不可用", color = TextSecondary, fontSize = 15.sp)
        return
    }
    LazyRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        itemsIndexed(hours, key = { index, h -> "$index-${h.epochMs ?: h.timeLabel}" }) { index, h ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (index == 0) "现在" else hourDisplayLabel(h),
                    color = TextSecondary, fontSize = 14.sp,
                )
                Spacer(Modifier.height(8.dp))
                SfIcon(conditionIcon(h.condition), contentDescription = h.condition, tint = TextPrimary, size = 24.dp)
                Spacer(Modifier.height(8.dp))
                Text(fmtTemp(h.temp, fahrenheit), color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium, style = WeatherType.Tabular)
                val precip = h.precipMm
                Text(
                    if (precip != null && precip >= 0.1) String.format("%.1f\u202Fmm", precip) else " ",
                    color = Color(0xFFC4E6FF), fontSize = 12.sp, style = WeatherType.Tabular,
                )
            }
        }
    }
}

@Composable
fun DailyList(
    days: List<DayForecast>,
    fahrenheit: Boolean,
    precipByDate: Map<String, Double> = emptyMap(),
    axis: Pair<Double, Double>? = null,
) {
    if (days.isEmpty()) {
        Text("预报数据暂不可用", color = TextSecondary, fontSize = 15.sp)
        return
    }
    // One shared axis for the whole forecast so rows are comparable.
    val allTemps = days.flatMap { listOfNotNull(it.low, it.high) }
    val min = axis?.first ?: (allTemps.minOrNull() ?: 0.0)
    val max = axis?.second ?: (allTemps.maxOrNull() ?: 1.0)
    Column {
        days.forEachIndexed { index, day ->
            var expanded by remember(day.dateLabel) { mutableStateOf(false) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { expanded = !expanded }
                    .animateContentSize(animationSpec = WeatherMotion.SettleSize)
                    .padding(vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.width(52.dp)) {
                        Text(day.weekday, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(day.dateLabel, color = TextSecondary, fontSize = 12.sp)
                    }
                    SfIcon(conditionIcon(day.dayCondition), contentDescription = day.dayCondition, tint = TextPrimary, size = DesignTokens.IconSize)
                    Spacer(Modifier.width(8.dp))
                    Text(day.dayCondition, color = TextPrimary, fontSize = 15.sp, modifier = Modifier.width(56.dp))
                    val precip = precipByDate[day.dateLabel] ?: day.precipMm
                    Text(
                        if (precip != null && precip >= 0.1) String.format("%.1f\u202Fmm", precip) else "—",
                        color = Color(0xFFC4E6FF), fontSize = 12.sp, style = WeatherType.Tabular,
                        modifier = Modifier.width(52.dp),
                    )
                    Text(fmtTemp(day.low, fahrenheit), color = TextSecondary, fontSize = 16.sp, style = WeatherType.Tabular)
                    Spacer(Modifier.width(8.dp))
                    TempBar(day.low, day.high, min, max, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(fmtTemp(day.high, fahrenheit), color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium, style = WeatherType.Tabular)
                    Spacer(Modifier.width(4.dp))
                    SfIcon(
                        if (expanded) "chevron.down" else "chevron.right",
                        contentDescription = null, tint = TextTertiary, size = 14.dp,
                    )
                }
                AnimatedVisibility(
                expanded,
                enter = androidx.compose.animation.expandVertically(WeatherMotion.SettleSize) +
                    androidx.compose.animation.fadeIn(WeatherMotion.Fade),
                exit = androidx.compose.animation.shrinkVertically(WeatherMotion.SettleSize) +
                    androidx.compose.animation.fadeOut(WeatherMotion.FadeOut),
            ) {
                    Column(Modifier.padding(start = 52.dp, top = 8.dp)) {
                        Text(
                            "白天 ${day.dayCondition} ${day.dayWind ?: ""} · 夜间 ${day.nightCondition} ${day.nightWind ?: ""}",
                            color = TextSecondary, fontSize = 14.sp,
                        )
                    }
                }
            }
            if (index != days.lastIndex) {
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.14f)))
            }
        }
    }
}

@Composable
private fun TempBar(low: Double?, high: Double?, min: Double, max: Double, modifier: Modifier = Modifier) {
    val range = (max - min).takeIf { it > 0 } ?: 1.0
    val startFrac = if (low != null) ((low - min) / range).toFloat().coerceIn(0f, 1f) else 0f
    val endFrac = if (high != null) ((high - min) / range).toFloat().coerceIn(0f, 1f) else 1f
    Box(
        modifier
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Color.White.copy(alpha = 0.18f))
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 0.dp)
        ) {
            // Positioned fill via fractional spacers.
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(startFrac.coerceAtLeast(0.0001f)))
                Box(
                    Modifier
                        .weight((endFrac - startFrac).coerceAtLeast(0.02f))
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            // Absolute temperature scale: the same colour
                            // means the same temperature every day, so a
                            // cold week reads blue and a hot week orange.
                            Brush.horizontalGradient(
                                listOf(tempColor(low ?: min), tempColor(high ?: max))
                            )
                        )
                )
                Spacer(Modifier.weight((1f - endFrac).coerceAtLeast(0.0001f)))
            }
        }
    }
}

/** Absolute temperature colour scale (°C), shared by daily bars. */
fun tempColor(tempC: Double): Color {
    val stops = listOf(
        -15.0 to Color(0xFF7E6FD8),
        -5.0 to Color(0xFF5E9BD8),
        0.0 to Color(0xFF62B8C9),
        8.0 to Color(0xFF6FBF8F),
        16.0 to Color(0xFFB8C95E),
        24.0 to Color(0xFFF0B84A),
        32.0 to Color(0xFFF07A3E),
        40.0 to Color(0xFFE84E3E),
    )
    if (tempC <= stops.first().first) return stops.first().second
    if (tempC >= stops.last().first) return stops.last().second
    for (i in 0 until stops.lastIndex) {
        val (t0, c0) = stops[i]
        val (t1, c1) = stops[i + 1]
        if (tempC in t0..t1) {
            return androidx.compose.ui.graphics.lerp(
                c0, c1, ((tempC - t0) / (t1 - t0)).toFloat(),
            )
        }
    }
    return stops.last().second
}

fun warningColor(level: String): Color = when {
    level.contains("红") -> Color(0xFFF04E45)
    level.contains("橙") -> Color(0xFFF58A2E)
    level.contains("黄") -> Color(0xFFF2C531)
    level.contains("蓝") -> Color(0xFF4E9BE0)
    else -> Color(0xFFB0BEC5)
}

@Composable
fun WarningCard(
    warning: WeatherWarning,
    sky: SkyKind,
    expanded: Boolean,
    detailText: String?,
    onToggle: () -> Unit,
) {
    val level = warningColor(warning.level)
    val shape = ContinuousRoundedRectangle(DesignTokens.TileCorner)
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val actions = warningActions(warning, hour)
    // Compact by default: title one line + actions merged into one small
    // summary line. Semantic color stays, but as a thin left bar and a
    // faint tint instead of a big saturated block. Tap expands the action
    // items and the official text.
    Box(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.12f))
            .background(level.copy(alpha = 0.12f))
            .border(1.dp, level.copy(alpha = 0.32f), shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onToggle)
    ) {
        Box(
            Modifier.align(Alignment.CenterStart)
                .width(3.5.dp).fillMaxHeight()
                .background(level.copy(alpha = 0.85f))
        )
        Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 13.dp, top = 11.dp, bottom = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SfIcon(
                    "exclamationmark.triangle.fill", contentDescription = null,
                    tint = level, size = 15.dp,
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    "${warning.type}${warning.level}预警",
                    color = TextPrimary,
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                warning.issuedAt?.let {
                    Text(it.substringAfter(" "), color = TextSecondary, fontSize = 11.5.sp)
                    Spacer(Modifier.width(5.dp))
                }
                SfIcon(
                    if (expanded) "chevron.down" else "chevron.right",
                    contentDescription = null, tint = TextSecondary, size = 13.dp,
                )
            }
            if (!expanded) {
                Spacer(Modifier.height(3.dp))
                Text(
                    actions.joinToString(" · "),
                    color = TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            AnimatedVisibility(
                expanded,
                enter = androidx.compose.animation.expandVertically(WeatherMotion.SettleSize) +
                    androidx.compose.animation.fadeIn(WeatherMotion.Fade),
                exit = androidx.compose.animation.shrinkVertically(WeatherMotion.SettleSize) +
                    androidx.compose.animation.fadeOut(WeatherMotion.FadeOut),
            ) {
                Column {
                    Spacer(Modifier.height(7.dp))
                    actions.forEach { action ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SfIcon("checkmark.circle.fill", contentDescription = null, tint = level, size = 14.dp)
                            Spacer(Modifier.width(7.dp))
                            Text(action, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                        Spacer(Modifier.height(3.dp))
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        detailText ?: warning.content.ifBlank { "正在加载预警全文…" },
                        color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp,
                    )
                    warning.issuedAt?.let {
                        Spacer(Modifier.height(5.dp))
                        Text("发布于 $it", color = TextSecondary, fontSize = 11.5.sp)
                    }
                }
            }
        }
    }
}

/** Several warnings folded into one compact group card: "N 条预警" header
 *  with a one-line type summary; tap to list them, tap one for its actions
 *  and official text. */
@Composable
fun WarningsGroupCard(
    warnings: List<WeatherWarning>,
    sky: SkyKind,
    expandedId: String?,
    warningDetails: Map<String, String>,
    onToggleWarning: (WeatherWarning) -> Unit,
) {
    var groupExpanded by remember(warnings.map { it.id }) { mutableStateOf(false) }
    val topLevel = warnings.maxByOrNull {
        when {
            it.level.contains("红") -> 4
            it.level.contains("橙") -> 3
            it.level.contains("黄") -> 2
            it.level.contains("蓝") -> 1
            else -> 0
        }
    }
    val level = warningColor(topLevel?.level ?: "")
    val shape = ContinuousRoundedRectangle(DesignTokens.TileCorner)
    Box(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.12f))
            .background(level.copy(alpha = 0.12f))
            .border(1.dp, level.copy(alpha = 0.32f), shape)
    ) {
        Box(
            Modifier.align(Alignment.CenterStart)
                .width(3.5.dp).fillMaxHeight()
                .background(level.copy(alpha = 0.85f))
        )
        Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 13.dp, top = 11.dp, bottom = 11.dp)) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        groupExpanded = !groupExpanded
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SfIcon(
                    "exclamationmark.triangle.fill", contentDescription = null,
                    tint = level, size = 15.dp,
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    "${warnings.size} 条预警",
                    color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    warnings.joinToString(" · ") { "${it.type}${it.level}" },
                    color = TextSecondary, fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                SfIcon(
                    if (groupExpanded) "chevron.down" else "chevron.right",
                    contentDescription = null, tint = TextSecondary, size = 13.dp,
                )
            }
            AnimatedVisibility(
                groupExpanded,
                enter = androidx.compose.animation.expandVertically(WeatherMotion.SettleSize) +
                    androidx.compose.animation.fadeIn(WeatherMotion.Fade),
                exit = androidx.compose.animation.shrinkVertically(WeatherMotion.SettleSize) +
                    androidx.compose.animation.fadeOut(WeatherMotion.FadeOut),
            ) {
                Column(
                    Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    warnings.forEach { warning ->
                        WarningCard(
                            warning = warning,
                            sky = sky,
                            expanded = expandedId == warning.id,
                            detailText = warningDetails[warning.id],
                            onToggle = { onToggleWarning(warning) },
                        )
                    }
                }
            }
        }
    }
}

/** Unified detail row: same-size glass icon tile + white line icon. */
@Composable
fun DetailRow(
    icon: String,
    title: String,
    subtitle: String,
    value: String,
    showSeparator: Boolean,
    onClick: () -> Unit,
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(ContinuousRoundedRectangle(11.dp))
                    .background(Color.White.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                SfIcon(icon, contentDescription = null, tint = TextPrimary, size = 20.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontSize = 16.sp)
                Text(subtitle, color = TextSecondary, fontSize = 13.sp)
            }
            Text(value, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium, style = WeatherType.Tabular)
            Spacer(Modifier.width(6.dp))
            SfIcon("chevron.right", contentDescription = null, tint = TextTertiary, size = 14.dp)
        }
        if (showSeparator) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 52.dp)
                    .height(0.5.dp)
                    .background(Color.White.copy(alpha = 0.14f))
            )
        }
    }
}

/**
 * Loading placeholder shaped like the real home page (hero outline, precip
 * card with bars, hourly columns, daily rows) with a soft breathing shimmer —
 * never big rough rectangles. The city name is real text from the search
 * result, so the page reads as "this city, loading" immediately.
 */
@Composable
fun SkeletonHome(sky: SkyKind, stationName: String? = null, regionText: String? = null) {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "skeleton")
    val shimmer by transition.animateFloat(
        initialValue = 0.45f, targetValue = 0.85f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1300, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "shimmer",
    )
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Gap),
    ) {
        Spacer(Modifier.height(74.dp))
        // Hero: real city name, temperature silhouette, condition/advice lines.
        if (!stationName.isNullOrBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SfIcon("location.fill", contentDescription = null,
                    tint = TextPrimary.copy(alpha = 0.85f), size = 15.dp)
                Spacer(Modifier.width(5.dp))
                Text(
                    stationName + if (!regionText.isNullOrBlank()) " · $regionText" else "",
                    color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        } else {
            SkeletonBlock(Modifier.width(150.dp).height(24.dp), shimmer, 12.dp)
        }
        Row(verticalAlignment = Alignment.Top) {
            SkeletonBlock(Modifier.width(96.dp).height(104.dp), shimmer, 26.dp)
            Spacer(Modifier.width(8.dp))
            SkeletonBlock(Modifier.size(30.dp), shimmer, 15.dp)
        }
        SkeletonBlock(Modifier.width(230.dp).height(20.dp), shimmer, 10.dp)
        SkeletonBlock(Modifier.width(190.dp).height(17.dp), shimmer, 9.dp)
        Spacer(Modifier.height(6.dp))
        // Precip card: header, conclusion line, five bars like the real card.
        GlassCard(sky, Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SkeletonBlock(Modifier.width(76.dp).height(17.dp), shimmer, 9.dp)
                SkeletonBlock(Modifier.width(130.dp).height(14.dp), shimmer, 7.dp)
            }
            Spacer(Modifier.height(14.dp))
            SkeletonBlock(Modifier.width(250.dp).height(30.dp), shimmer, 12.dp)
            Spacer(Modifier.height(10.dp))
            SkeletonBlock(Modifier.width(170.dp).height(16.dp), shimmer, 8.dp)
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth().height(64.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom,
            ) {
                listOf(10, 38, 56, 30, 30).forEach { h ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        SkeletonBlock(Modifier.width(30.dp).height(h.dp), shimmer, 15.dp)
                        Spacer(Modifier.height(8.dp))
                        SkeletonBlock(Modifier.width(34.dp).height(12.dp), shimmer, 6.dp)
                    }
                }
            }
        }
        // Hourly card: header + five time/icon/temp columns.
        GlassCard(sky, Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SkeletonBlock(Modifier.width(110.dp).height(17.dp), shimmer, 9.dp)
                SkeletonBlock(Modifier.width(64.dp).height(14.dp), shimmer, 7.dp)
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                repeat(5) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        SkeletonBlock(Modifier.width(40.dp).height(14.dp), shimmer, 7.dp)
                        Spacer(Modifier.height(12.dp))
                        SkeletonBlock(Modifier.size(30.dp), shimmer, 15.dp)
                        Spacer(Modifier.height(12.dp))
                        SkeletonBlock(Modifier.width(30.dp).height(17.dp), shimmer, 8.dp)
                    }
                }
            }
        }
        // Daily card: header + three day rows (label, icon, range bar, temps).
        GlassCard(sky, Modifier.fillMaxWidth()) {
            SkeletonBlock(Modifier.width(110.dp).height(17.dp), shimmer, 9.dp)
            Spacer(Modifier.height(8.dp))
            repeat(3) { i ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        SkeletonBlock(Modifier.width(52.dp).height(17.dp), shimmer, 8.dp)
                        Spacer(Modifier.height(6.dp))
                        SkeletonBlock(Modifier.width(38.dp).height(12.dp), shimmer, 6.dp)
                    }
                    Spacer(Modifier.weight(1f))
                    SkeletonBlock(Modifier.size(26.dp), shimmer, 13.dp)
                    Spacer(Modifier.width(18.dp))
                    SkeletonBlock(Modifier.width(28.dp).height(16.dp), shimmer, 8.dp)
                    Spacer(Modifier.width(10.dp))
                    SkeletonBlock(Modifier.width(64.dp).height(6.dp), shimmer, 3.dp)
                    Spacer(Modifier.width(10.dp))
                    SkeletonBlock(Modifier.width(28.dp).height(16.dp), shimmer, 8.dp)
                }
                if (i < 2) {
                    Box(Modifier.fillMaxWidth().height(0.5.dp)
                        .background(Color.White.copy(alpha = 0.12f)))
                }
            }
        }
    }
}

@Composable
private fun SkeletonBlock(
    modifier: Modifier,
    alpha: Float,
    corner: androidx.compose.ui.unit.Dp = 10.dp,
) {
    Box(
        modifier
            .alpha(alpha)
            .clip(ContinuousRoundedRectangle(corner))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.10f),
                        Color.White.copy(alpha = 0.20f),
                        Color.White.copy(alpha = 0.10f),
                    )
                )
            )
    )
}

@Composable
fun ErrorCard(sky: SkyKind, message: String, onRetry: () -> Unit) {
    GlassCard(sky, Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SfIcon("exclamationmark.triangle.fill", contentDescription = null, tint = DesignTokens.AccentYellow, size = DesignTokens.IconSize)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("数据加载失败", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(message, color = TextSecondary, fontSize = 13.sp)
            }
            Text(
                "重试",
                color = Color(0xFFC4E6FF), fontSize = 16.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onRetry).padding(8.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
/** Value with narrow-space unit set at 0.75em (e.g. 1020 hPa, 5.6 mm). */
fun unitAnnotated(value: String): androidx.compose.ui.text.AnnotatedString {
    val units = listOf("µg/m³", "m/s", "hPa", "mm", "km")
    val normalized = units.fold(value) { acc, u -> acc.replace(" $u", "\u202F$u") }
    val unit = units.firstOrNull { normalized.endsWith(it) }
        ?: return androidx.compose.ui.text.AnnotatedString(normalized)
    val split = normalized.length - unit.length
    return androidx.compose.ui.text.buildAnnotatedString {
        append(normalized.substring(0, split))
        pushStyle(
            androidx.compose.ui.text.SpanStyle(
                fontSize = androidx.compose.ui.unit.TextUnit(0.75f, androidx.compose.ui.unit.TextUnitType.Em)
            )
        )
        append(unit)
        pop()
    }
}

/** Metric tile: same real Liquid Glass as GlassCard, compact material. */
@Composable
fun MetricTile(
    sky: SkyKind,
    icon: String,
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val shape = ContinuousRoundedRectangle(DesignTokens.TileCorner)
    if (!LocalGlassBackdropEnabled.current) {
        Box(
            modifier.height(136.dp).clip(shape)
                .background(Color.White.copy(alpha = 0.07f))
                .background(Color.Black.copy(alpha = 0.05f + cardTintAlpha(sky) * 0.28f))
                .border(1.dp, glassRimBrush(), shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null, onClick = onClick,
                )
        ) { MetricTileContent(icon, title, value, subtitle) }
        return
    }
    GlassSurface(
        modifier = modifier.height(136.dp),
        shape = shape,
        material = NavigationGlassMaterial.RegularSmall,
        onClick = onClick,
        onLongClick = onLongClick,
        contentAlignment = Alignment.TopStart,
    ) {
        Box(
            Modifier.matchParentSize().padding(1.dp).clip(shape)
                .background(Color.Black.copy(alpha = 0.05f + cardTintAlpha(sky) * 0.28f))
        )
        MetricTileContent(icon, title, value, subtitle)
    }
}

@Composable
private fun MetricTileContent(icon: String, title: String, value: String, subtitle: String) {
        Column(Modifier.fillMaxWidth().padding(DesignTokens.TilePadding)) {
            Row(
                Modifier.padding(start = 2.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SfIcon(icon, contentDescription = null, tint = TextTertiary, size = 15.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    title, color = TextSecondary, fontSize = 13.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false,
                )
            }
            Spacer(Modifier.height(10.dp))
            // Single line always; long values (1020 hPa) shrink instead of wrapping.
            val visualLen = value.sumOf { if (it.code > 0x2E7F) 17 else 10 } / 10.0
            val valueSize = when {
                visualLen <= 6 -> 28.sp
                visualLen <= 8 -> 24.sp
                visualLen <= 10 -> 20.sp
                visualLen <= 12 -> 17.sp
                else -> 15.sp
            }
            Text(
                unitAnnotated(value), color = TextPrimary, fontSize = valueSize,
                fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false,
                style = WeatherType.Tabular,
            )
            Spacer(Modifier.height(4.dp))
            // Fixed two-line subtitle slot so every tile in a row is equal height.
            Text(
                subtitle, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
                maxLines = 2, modifier = Modifier.height(36.dp),
            )
        }
}

/**
 * Precipitation countdown card, web layout: header row (降水 + estimate
 * note), big conclusion, remaining-time subline, then orange rounded bars
 * for the next five 3-hourly points with values and hour ticks. CMA
 * publishes 3-hourly points, not minute-level nowcasting, so timing is
 * estimated from those points and labelled as such.
 */
@Composable
fun PrecipCountdownBar(bundle: com.winset.weather.data.WeatherBundle) {
    val nowMs = System.currentTimeMillis()
    val future = dedupeHours(bundle.hourly).filter { (it.epochMs ?: 0) >= nowMs - 3 * 3600_000L }
    val rainingNow = (bundle.now.precip ?: 0.0) >= 0.1 ||
        bundle.now.condition.contains("雨") || bundle.now.condition.contains("雪")
    fun isWet(h: HourForecast) = (h.precipMm ?: 0.0) >= 0.1 ||
        h.condition.contains("雨") || h.condition.contains("雪")
    // Relative day + time: a stop/start point can be days away, and a bare
    // HH:mm reads as today ("约 11:00 前后停 / 还有约 38 小时").
    fun whenText(epochMs: Long?): String {
        if (epochMs == null) return ""
        val tz = java.util.TimeZone.getTimeZone("Asia/Shanghai")
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
        fmt.timeZone = tz
        val time = fmt.format(java.util.Date(epochMs))
        fun dayStart(ms: Long) = java.util.Calendar.getInstance(tz).apply {
            timeInMillis = ms
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val diffDays = kotlin.math.round((dayStart(epochMs) - dayStart(nowMs)) / 86_400_000.0).toInt()
        val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = epochMs }
        return when (diffDays) {
            0 -> time
            1 -> "明天 $time"
            2 -> "后天 $time"
            -1 -> "昨天 $time"
            else -> "${cal.get(java.util.Calendar.MONTH) + 1}月" +
                "${cal.get(java.util.Calendar.DAY_OF_MONTH)}日 $time"
        }
    }
    fun remainText(epochMs: Long?): String? {
        val diff = (epochMs ?: return null) - nowMs
        if (diff <= 0) return null
        val mins = (diff / 60_000).toInt()
        return if (mins >= 60) "还有约 ${mins / 60} 小时 ${mins % 60} 分"
        else "还有约 $mins 分钟"
    }
    fun intensityText(mmPer3h: Double?, phase: com.winset.weather.data.PrecipPhase): String {
        val base = when {
            mmPer3h == null || mmPer3h < 3.0 -> "小"
            mmPer3h < 10.0 -> "中"
            mmPer3h < 25.0 -> "大"
            else -> "暴"
        }
        return when (phase) {
            com.winset.weather.data.PrecipPhase.SNOW ->
                if (base == "暴") "暴雪" else base + "雪"
            com.winset.weather.data.PrecipPhase.SLEET -> "雨夹雪"
            else -> if (base == "暴") "暴雨" else base + "雨"
        }
    }
    // Daypart wording for a phase change: "下午转雪" reads better than
    // a bare clock time, and never hides which day it belongs to.
    fun daypartText(epochMs: Long): String {
        val tz = java.util.TimeZone.getTimeZone("Asia/Shanghai")
        val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = epochMs }
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val part = when (hour) {
            in 5..8 -> "明早"
            in 9..11 -> "上午"
            in 12..13 -> "中午"
            in 14..17 -> "下午"
            in 18..22 -> "今晚"
            else -> "夜间"
        }
        fun dayStart(ms: Long) = java.util.Calendar.getInstance(tz).apply {
            timeInMillis = ms
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val diffDays = kotlin.math.round(
            (dayStart(epochMs) - dayStart(nowMs)) / 86_400_000.0
        ).toInt()
        return when (diffDays) {
            0 -> part
            1 -> if (part == "明早") "明早" else "明天$part"
            2 -> "后天$part"
            else -> whenText(epochMs)
        }
    }
    val transition = com.winset.weather.data.phaseTransition(bundle, nowMs)

    val headline: String
    val subline: String?
    var trailing = "按逐 3 小时预报估算"
    if (future.isEmpty() && bundle.daily.isNotEmpty()) {
        // No hourly points (stale CMA station, sojson daily fallback):
        // conclude from the daily conditions instead of faking timing.
        trailing = "按逐日预报"
        val wetIndex = bundle.daily.indexOfFirst {
            it.dayCondition.contains("雨") || it.dayCondition.contains("雪")
        }
        val wet = bundle.daily.getOrNull(wetIndex)
        headline = when {
            wet == null -> "未来几天无明显降水"
            wetIndex == 0 && wet.dayCondition.contains("雪") ->
                "今天${wet.dayCondition}，注意防滑"
            wetIndex == 0 -> "今天${wet.dayCondition}，记得带伞"
            wetIndex == 1 -> "明天有${wet.dayCondition}"
            else -> "${wet.weekday}有${wet.dayCondition}"
        }
        subline = when {
            wet == null -> "暂时不用带伞"
            wetIndex == 0 -> "留意路面湿滑"
            wet.dayCondition.contains("雪") -> "注意路面防滑"
            else -> "出门记得带伞"
        }
    } else if (rainingNow) {
        val kind = when (com.winset.weather.data.phaseOf(
            bundle.now.condition, bundle.now.temp, bundle.now.precip,
        )) {
            com.winset.weather.data.PrecipPhase.SNOW -> "雪"
            com.winset.weather.data.PrecipPhase.SLEET -> "雨夹雪"
            else -> "雨"
        }
        val stop = future.firstOrNull { !isWet(it) }
        // Dated form drops "· 约" so 明天/后天 headlines stay on one line
        // instead of wrapping inside 前后停; today keeps the original copy.
        val stopWhen = stop?.let { whenText(it.epochMs) }
        headline = when {
            // Phase change inside this spell is the headline, not a
            // footnote: "正在下雨，下午转雪".
            transition != null -> {
                val toText = when (transition.to) {
                    com.winset.weather.data.PrecipPhase.SNOW -> "雪"
                    com.winset.weather.data.PrecipPhase.SLEET -> "雨夹雪"
                    else -> "雨"
                }
                "正在下$kind，${daypartText(transition.atEpochMs)}转$toText"
            }
            stopWhen == null -> "正在下$kind · 还会持续一段时间"
            stopWhen.contains(' ') -> "正在下$kind，$stopWhen 前后停"
            else -> "正在下$kind · 约 $stopWhen 前后停"
        }
        subline = listOfNotNull(
            // Stop time already in the headline unless the headline is
            // the phase transition — then it belongs here.
            if (transition != null) stop?.let { "${whenText(it.epochMs)} 前后停" }
            else null,
            remainText(stop?.epochMs),
            intensityText(
                future.firstOrNull()?.precipMm,
                future.firstOrNull()?.let { com.winset.weather.data.phaseOf(it.condition, it.temp, it.precipMm) }
                    ?: com.winset.weather.data.PrecipPhase.RAIN,
            ),
        ).joinToString(" · ")
    } else {
        val start = future.firstOrNull { isWet(it) }
        val hoursUntil = start?.epochMs?.let { (it - nowMs) / 3600_000.0 }
        when {
            start == null -> {
                headline = "未来几天无明显降水"
                subline = "暂时不用带伞"
            }
            hoursUntil != null && hoursUntil <= 24 -> {
                val kind = when (com.winset.weather.data.phaseOf(
                    start.condition, start.temp, start.precipMm,
                )) {
                    com.winset.weather.data.PrecipPhase.SNOW -> "下雪"
                    com.winset.weather.data.PrecipPhase.SLEET -> "下雨夹雪"
                    else -> "下雨"
                }
                headline = "约 ${whenText(start.epochMs)} 开始$kind"
                subline = listOfNotNull(
                    remainText(start.epochMs),
                    intensityText(
                        start.precipMm,
                        com.winset.weather.data.phaseOf(start.condition, start.temp, start.precipMm),
                    ),
                ).joinToString(" · ")
            }
            else -> {
                headline = "未来 24 小时无降水"
                subline = "下一场降水约 ${whenText(start.epochMs)}"
            }
        }
    }

    GlassCard(bundle.skyKind, Modifier.fillMaxWidth()) {
        CardTitle("umbrella.fill", "降水", trailing = trailing)
        Spacer(Modifier.height(12.dp))
        Text(
            headline, color = TextPrimary, fontSize = 24.sp,
            fontWeight = FontWeight.Medium, lineHeight = 30.sp,
        )
        if (!subline.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(subline, color = TextSecondary, fontSize = 15.sp)
        }
        val points = future.take(5)
        if (points.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            val maxMm = (points.maxOfOrNull { it.precipMm ?: 0.0 } ?: 0.0).coerceAtLeast(1.0)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                points.forEach { point ->
                    val mm = point.precipMm ?: 0.0
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            if (mm >= 0.1) String.format("%.1f\u202Fmm", mm) else "",
                            color = TextSecondary, fontSize = 11.sp, maxLines = 1,
                            style = WeatherType.Tabular,
                        )
                        Spacer(Modifier.height(6.dp))
                        // Bar colour = precipitation phase, not a fixed
                        // orange: rain blue, sleet pale cyan, snow
                        // near-white. Narrower bars read as data, not blobs.
                        val barColor = when (com.winset.weather.data.phaseOf(
                            point.condition, point.temp, point.precipMm,
                        )) {
                            com.winset.weather.data.PrecipPhase.SNOW ->
                                Color(0xFFE8F1F8)
                            com.winset.weather.data.PrecipPhase.SLEET ->
                                Color(0xFFA8D4E6)
                            else -> Color(0xFF6FB7E8)
                        }
                        Box(
                            Modifier.width(18.dp)
                                .height((6 + 52 * (mm / maxMm)).dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    if (mm >= 0.1) barColor.copy(alpha = 0.92f)
                                    else Color.White.copy(alpha = 0.22f)
                                )
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            hourDisplayLabel(point), color = TextSecondary,
                            fontSize = 12.sp, maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** 晾衣窗口小卡: only rendered when today has a usable dry window. */
@Composable
fun LaundryCard(bundle: com.winset.weather.data.WeatherBundle) {
    val window = laundryWindow(bundle) ?: return
    GlassCard(bundle.skyKind, Modifier.fillMaxWidth()) {
        CardTitle("sun.max.fill", "晾衣窗口")
        Spacer(Modifier.height(10.dp))
        Text(
            "${window.startHour}:00–${window.endHour}:00 最适合晾，${window.collectByHour} 点前收",
            color = TextPrimary, fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold, lineHeight = 26.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text(window.reason, color = TextSecondary, fontSize = 14.sp)
    }
}

/** 生活指数卡: clothing / UV (estimated level) / car wash / exercise window. */
@Composable
fun LifeIndicesCard(bundle: com.winset.weather.data.WeatherBundle) {
    val life = remember(bundle) { lifeIndices(bundle) }
    GlassCard(bundle.skyKind, Modifier.fillMaxWidth()) {
        CardTitle("heart.fill", "生活指数")
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Gap)) {
            LifeCell("tshirt.fill", "穿衣", life.clothing, life.clothingDetail, Modifier.weight(1f))
            LifeCell("sun.max.fill", "紫外线", life.uvLevel, life.uvDetail, Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Gap)) {
            LifeCell("car.fill", "洗车", life.carWash, life.carWashDetail, Modifier.weight(1f))
            LifeCell("figure.run", "运动", life.exercise, life.exerciseDetail, Modifier.weight(1f))
        }
    }
}

@Composable
private fun LifeCell(icon: String, label: String, value: String, detail: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SfIcon(icon, contentDescription = null, tint = TextTertiary, size = 15.dp)
            Spacer(Modifier.width(6.dp))
            Text(label, color = TextSecondary, style = WeatherType.Caption)
        }
        Spacer(Modifier.height(5.dp))
        Text(
            value, color = TextPrimary, fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(2.dp))
        Text(detail, color = TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}
