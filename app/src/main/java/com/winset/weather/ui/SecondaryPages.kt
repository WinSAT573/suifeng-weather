package com.winset.weather.ui

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.winset.weather.data.CmaApi
import com.winset.weather.data.DataSourceMode
import com.winset.weather.data.SkyKind
import com.winset.weather.data.Station
import com.winset.weather.data.WeatherBundle
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioSearchBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/** Horizontal content padding that keeps page content max-width centered
 *  while the scrollable itself spans the full screen width, so tablet
 *  side blanks scroll/swipe like the content area. */
val LocalPageSidePadding = androidx.compose.runtime.compositionLocalOf { 16.dp }


/** List state that freezes sky drift while scrolling (see SkyMotion). */
@Composable
private fun rememberSkyScrollState(): LazyListState {
    val state = rememberLazyListState()
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }
            .collect { SkyMotion.scrolling = it }
    }
    DisposableEffect(state) { onDispose { SkyMotion.scrolling = false } }
    return state
}

/** Full-page push scaffold: same quiet sky, glass back button, centered max width. */
@Composable
fun PageScaffold(
    sky: SkyKind,
    title: String,
    onBack: () -> Unit,
    bundle: WeatherBundle? = null,
    content: @Composable () -> Unit,
) {
    GlasmioBackdropHost(
        modifier = Modifier.fillMaxSize(),
        sampledContent = { if (bundle != null) SkyBackground(bundle) else SkyBackground(sky) },
        overlayContent = {
            // Content starts below the floating header: reserve the status
            // bar inset + header height so title/search never overlap.
            val headerClearance = WindowInsets.statusBars.asPaddingValues()
                .calculateTopPadding() + 58.dp
            Box(Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.BoxWithConstraints(
                    Modifier.fillMaxSize().padding(top = headerClearance),
                ) {
                    val sidePad = maxOf(16.dp, (maxWidth - 760.dp) / 2 + 16.dp)
                    CompositionLocalProvider(LocalPageSidePadding provides sidePad) {
                        Box(Modifier.fillMaxSize()) { content() }
                    }
                }
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (LocalGlassBackdropEnabled.current) {
                        GlasmioIconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                            SfIcon("chevron.backward", contentDescription = "返回", tint = TextPrimary, size = 18.dp)
                        }
                    } else {
                        PlainGlassIconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                            SfIcon("chevron.backward", contentDescription = "返回", tint = TextPrimary, size = 18.dp)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(title, color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
    )
}

// ---------- metric detail page ----------

@Composable
fun MetricDetailPage(
    bundle: WeatherBundle,
    kind: DetailKind,
    fahrenheit: Boolean,
    onBack: () -> Unit,
) {
    val item = detailItems(bundle, fahrenheit).first { it.kind == kind }
    PageScaffold(bundle.skyKind, kind.title, onBack, bundle) {
        LazyColumn(
            state = rememberSkyScrollState(),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = LocalPageSidePadding.current, end = LocalPageSidePadding.current, top = 10.dp, bottom = 28.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header card (web-detail layout): big value + level + description
            // + segmented level scale, all in one glass card.
            item {
                Spacer(Modifier.height(4.dp))
                GlassCard(bundle.skyKind, Modifier.fillMaxWidth()) {
                    if (kind == DetailKind.SUN && item.value.contains(" / ")) {
                        val parts = item.value.split(" / ")
                        Text(parts[0], color = TextPrimary, fontSize = 64.sp,
                            fontWeight = FontWeight.Thin, maxLines = 1, softWrap = false, style = WeatherType.Tabular)
                        Text(
                            "日出 ${parts[0]} · 日落 ${parts[1]}",
                            color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        )
                    } else {
                        // Long values (153 中度污染) shrink by visual width
                        // (CJK counts wider) instead of truncating.
                        val visualLen = item.value.sumOf { if (it.code > 0x2E7F) 17 else 10 } / 10.0
                        val bigSize = when {
                            visualLen <= 6 -> 64.sp
                            visualLen <= 8 -> 52.sp
                            visualLen <= 10 -> 44.sp
                            else -> 36.sp
                        }
                        Text(item.value, color = TextPrimary, fontSize = bigSize,
                            fontWeight = FontWeight.Thin, maxLines = 2,
                            lineHeight = bigSize * 1.15f, style = WeatherType.Tabular)
                        Text(item.subtitle, color = TextPrimary, fontSize = 16.sp,
                            fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(metricNote(kind, bundle), color = TextSecondary,
                        fontSize = 15.sp, lineHeight = 22.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${bundle.station.name} · 更新于 ${bundle.now.observedAt ?: ""}",
                        color = TextSecondary, fontSize = 13.sp,
                    )
                    if (kind != DetailKind.SUN) {
                        Spacer(Modifier.height(16.dp))
                        LevelScale(bundle, kind)
                    }
                }
            }
            // Visualization card: smooth chart / gauge / compass / sun arc.
            item {
                GlassCard(bundle.skyKind, Modifier.fillMaxWidth()) {
                    MetricViz(bundle, kind, fahrenheit)
                }
            }
            // Bottom info rows card.
            item {
                GlassCard(bundle.skyKind, Modifier.fillMaxWidth()) {
                    InfoRows(bundle, kind, fahrenheit)
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

private fun metricNote(kind: DetailKind, bundle: WeatherBundle): String {
    val n = bundle.now
    return when (kind) {
        DetailKind.FEELS -> "体感温度综合气温、湿度与风速。当前气温 ${fmtTemp(n.temp, false)}，体感 ${fmtTemp(n.feelsLike, false)}。"
        DetailKind.HUMIDITY -> "相对湿度 ${n.humidity?.toInt() ?: "--"}%，露点 ${fmtTemp(dewPoint(n.temp, n.humidity), false)}。露点越接近气温，体感越闷湿。"
        DetailKind.WIND -> "当前${n.windDir ?: ""} ${n.windSpeed?.let { String.format("%.1f", it) } ?: "--"} m/s（${windScaleText(n.windSpeed)}）。箭头指向风去的方向。"
        DetailKind.PRESSURE -> "海平面气压 ${n.pressure?.toInt() ?: "--"}\u202FhPa。高压通常带来稳定天气，低压常伴随降水。"
        DetailKind.PRECIP -> "当前降水量 ${n.precip?.let { String.format("%.1f", it) } ?: "--"}\u202Fmm。"
        DetailKind.VISIBILITY -> "能见度 ${n.visibilityKm?.let { String.format("%.1f", it) } ?: "--"}\u202Fkm（${visibilityText(n.visibilityKm)}）。"
        DetailKind.SUN -> "太阳升起与落下的时间。"
        DetailKind.AQI -> bundle.air?.let {
            "AQI ${it.usAqi?.toInt() ?: "--"}（${it.usAqi?.let { a -> aqiLevelText(a) } ?: ""}），" +
                "PM2.5 ${it.pm25?.toInt() ?: "--"}\u202Fµg/m³，PM10 ${it.pm10?.toInt() ?: "--"}\u202Fµg/m³。"
        } ?: "空气质量数据暂不可用。"
        DetailKind.CLOUD -> "总云量 ${n.cloudCover?.toInt() ?: "--"}%（${cloudText(n.cloudCover)}）。"
    }
}

// ---------- city management ----------

@Composable
fun CitiesPage(
    sky: SkyKind,
    bundle: WeatherBundle? = null,
    cities: List<Station>,
    currentId: String?,
    locatedId: String? = null,
    bundleFor: (String) -> WeatherBundle?,
    fahrenheit: Boolean,
    onBack: () -> Unit,
    onSelect: (Station) -> Unit,
    onPreview: (Station) -> Unit,
    onPrefetch: (Station) -> Unit = {},
    onDelete: (Station) -> Unit,
    onReorder: (List<Station>) -> Unit,
    onNoteChange: (Station, String) -> Unit = { _, _ -> },
) {
    var query by remember { mutableStateOf(TextFieldValue("")) }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Station>>(emptyList()) }
    var networkPending by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    // Instant local results on every keystroke (zero network wait), then
    // network results merge in asynchronously; stale queries are cancelled
    // by LaunchedEffect restarting. Saved cities are in the local pool, so
    // they always show up (marked 已添加) instead of "没有找到".
    LaunchedEffect(query.text, cities) {
        val q = query.text.trim()
        if (q.isEmpty()) {
            results = emptyList(); networkPending = false; searchError = null
            return@LaunchedEffect
        }
        results = com.winset.weather.data.CitySearch.localSearch(q, cities)
        networkPending = true
        delay(120)
        runCatching { com.winset.weather.data.CitySearch.searchNetwork(q, cities) }
            .onSuccess { results = it; searchError = null }
            .onFailure { if (results.isEmpty()) searchError = "搜索失败，请检查网络" }
        networkPending = false
    }

    // Warm caches for the likeliest taps so previews open instantly.
    LaunchedEffect(results) {
        results.filter { r -> cities.none { it.id == r.id } }
            .take(3).forEach { onPrefetch(it) }
    }

    // Local order for drag-reorder; synced from props when not dragging.
    val localCities = remember { mutableStateListOf<Station>() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var openSwipeId by remember { mutableStateOf<String?>(null) }
    var noteEditStation by remember { mutableStateOf<Station?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val itemHeights = remember { mutableStateMapOf<String, Int>() }
    val density = LocalDensity.current
    val spacingPx = with(density) { 14.dp.toPx() }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(cities) {
        if (draggingId == null && localCities.map { it.id } != cities.map { it.id }) {
            localCities.clear(); localCities.addAll(cities)
        } else if (localCities.isEmpty()) {
            localCities.addAll(cities)
        }
    }

    // 1:1 finger tracking: dragOffsetY is exactly the finger's travel from
    // the card's current slot. When the dragged card's centre crosses a
    // neighbour's centre they swap slots and the offset is rebased by the
    // neighbour's height, so the card's on-screen position does not move
    // at all during the swap (no magnetic snap). Neighbours spring into
    // their new slots via animateItem; the dragged card itself has NO
    // placement animation, so it never fights the finger. The new order is
    // committed once, on release.
    fun handleDrag(station: Station, deltaY: Float) {
        dragOffsetY += deltaY
        val minIdx = if (locatedId != null) 1 else 0
        while (true) {
            val idx = localCities.indexOfFirst { it.id == station.id }
            if (idx < 0) return
            val h = (itemHeights[station.id] ?: return).toFloat()
            if (dragOffsetY > 0 && idx < localCities.lastIndex) {
                val neighborH = (itemHeights[localCities[idx + 1].id] ?: h.toInt()).toFloat()
                // Centre-crossing threshold in offset terms.
                if (dragOffsetY <= (h + neighborH) / 2f + spacingPx) return
                localCities.add(idx + 1, localCities.removeAt(idx))
                dragOffsetY -= neighborH + spacingPx
            } else if (dragOffsetY < 0 && idx > minIdx) {
                val neighborH = (itemHeights[localCities[idx - 1].id] ?: h.toInt()).toFloat()
                if (-dragOffsetY <= (h + neighborH) / 2f + spacingPx) return
                localCities.add(idx - 1, localCities.removeAt(idx))
                dragOffsetY += neighborH + spacingPx
            } else return
        }
    }

    fun finishDrag() {
        draggingId = null
        dragOffsetY = 0f
        onReorder(localCities.toList())
    }

    PageScaffold(sky, "城市管理", onBack, bundle) {
        LazyColumn(
            state = rememberSkyScrollState(),
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = draggingId == null,
            contentPadding = PaddingValues(start = LocalPageSidePadding.current, end = LocalPageSidePadding.current, top = 10.dp, bottom = 28.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                GlasmioSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    active = searching,
                    onActiveChange = { searching = it },
                    onClose = { query = TextFieldValue(""); searching = false },
                    placeholder = "搜索国内区县或全球城市",
                    closeContentDescription = "取消搜索",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.text.isNotBlank()) {
                if (searchError != null) {
                    item { Text(searchError!!, color = TextSecondary, fontSize = 14.sp) }
                }
                itemsIndexed(results, key = { _, s -> "r-${s.source}-${s.id}" }) { _, station ->
                    val saved = cities.firstOrNull {
                        it.id == station.id || (it.name == station.name && it.source == station.source)
                    }
                    GlassCard(
                        sky, Modifier.fillMaxWidth(),
                        onClick = { if (saved != null) onSelect(saved) else onPreview(station) },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(station.name, color = TextPrimary, fontSize = 17.sp)
                                Text(
                                    station.regionText,
                                    color = TextSecondary, fontSize = 12.sp,
                                )
                            }
                            if (saved != null) {
                                Text("已添加", color = TextTertiary, fontSize = 13.sp)
                            } else {
                                SfIcon("plus", contentDescription = "添加", tint = TextPrimary, size = 18.dp)
                            }
                        }
                    }
                }
                if (networkPending) {
                    item { Text("正在搜索更多城市…", color = TextTertiary, fontSize = 13.sp) }
                } else if (results.isEmpty() && searchError == null) {
                    item { Text("没有找到匹配的站点", color = TextSecondary, fontSize = 14.sp) }
                }
            } else {
                if (localCities.size > 1) {
                    item {
                        Text("长按拖动排序 · 左滑备注/删除", color = TextTertiary, fontSize = 12.sp,
                            modifier = Modifier.padding(start = 4.dp))
                    }
                }
                itemsIndexed(localCities, key = { _, s -> "c-${s.id}" }) { _, station ->
                    val cached = bundleFor(station.id)
                    val isLocated = station.id == locatedId
                    val isDragging = draggingId == station.id
                    val lift by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (isDragging) 1f else 0f,
                        animationSpec = WeatherMotion.Drag(),
                        label = "lift",
                    )
                    // Swipe-left-to-delete: card follows the finger 1:1 and
                    // springs open (red trash button revealed) or closed on
                    // release. Located city can never swipe. Only one card
                    // stays open at a time.
                    val swipeScope = androidx.compose.runtime.rememberCoroutineScope()
                    val swipeAnim = remember(station.id) {
                        androidx.compose.animation.core.Animatable(0f)
                    }
                    val swipeMaxPx = with(density) { if (!isLocated && localCities.size > 1) 152.dp.toPx() else 88.dp.toPx() }
                    val canSwipe = true // note for every city; delete only for non-located
                    LaunchedEffect(openSwipeId) {
                        if (openSwipeId != station.id && swipeAnim.value != 0f) {
                            swipeAnim.animateTo(
                                0f,
                                WeatherMotion.Drag(),
                            )
                        }
                    }
                    Box(
                        Modifier
                            .then(
                                if (isDragging) Modifier else Modifier.animateItem(
                                    fadeInSpec = null,
                                    placementSpec = WeatherMotion.Placement(),
                                    fadeOutSpec = null,
                                )
                            )
                            .zIndex(if (isDragging) 1f else 0f)
                            .onGloballyPositioned { itemHeights[station.id] = it.size.height }
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                val scale = 1f + lift * 0.03f
                                scaleX = scale; scaleY = scale
                                // No shadowElevation: its light spot-shadow
                                // rendered as a white block on long-press.
                                // Lift reads from scale alone; clip to the
                                // card shape so nothing square peeks out.
                                shadowElevation = 0f
                                ambientShadowColor = Color.Transparent
                                spotShadowColor = Color.Transparent
                                shape = RoundedCornerShape(26.dp)
                                clip = true
                            }
                    ) {
                        // Swipe reveals 备注 (pencil, for care reminders) and,
                        // for non-located cities, the red trash button.
                        if (canSwipe) {
                            val reveal = (-swipeAnim.value / swipeMaxPx).coerceIn(0f, 1f)
                            Row(
                                Modifier.align(Alignment.CenterEnd).padding(end = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier.size(56.dp)
                                        .graphicsLayer {
                                            scaleX = 0.6f + reveal * 0.4f
                                            scaleY = 0.6f + reveal * 0.4f
                                            alpha = reveal
                                        }
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(Color(0xFF2E7CD6))
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) {
                                            openSwipeId = null
                                            noteEditStation = station
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon("pencil", contentDescription = "添加备注",
                                        tint = Color.White, size = 24.dp)
                                }
                                if (!isLocated && localCities.size > 1) {
                                    Box(
                                        Modifier.size(56.dp)
                                            .graphicsLayer {
                                                scaleX = 0.6f + reveal * 0.4f
                                                scaleY = 0.6f + reveal * 0.4f
                                                alpha = reveal
                                            }
                                            .clip(androidx.compose.foundation.shape.CircleShape)
                                            .background(Color(0xFFFF3B30))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                            ) {
                                                openSwipeId = null
                                                onDelete(station)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        SfIcon("trash", contentDescription = "删除城市",
                                            tint = Color.White, size = 24.dp)
                                    }
                                }
                            }
                        }
                        Box(
                            Modifier
                                .graphicsLayer { translationX = swipeAnim.value }
                                .cityDragGesture(
                                    dragEnabled = !isLocated,
                                    swipeEnabled = canSwipe,
                                    onTap = {
                                        if (swipeAnim.value < -4f) {
                                            openSwipeId = null
                                            swipeScope.launch {
                                                swipeAnim.animateTo(
                                                    0f,
                                                    WeatherMotion.Drag(),
                                                )
                                            }
                                        } else {
                                            onSelect(station)
                                        }
                                    },
                                    onDragStart = {
                                        // Vibration confirms the long-press;
                                        // pinned located city vibrates but
                                        // never lifts or drags.
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (!isLocated) {
                                            draggingId = station.id; dragOffsetY = 0f
                                            openSwipeId = null
                                        }
                                    },
                                    onDrag = { handleDrag(station, it) },
                                    onDragEnd = { finishDrag() },
                                    onSwipe = { dx ->
                                        swipeScope.launch {
                                            swipeAnim.snapTo(
                                                (swipeAnim.value + dx)
                                                    .coerceIn(-swipeMaxPx, 0f)
                                            )
                                        }
                                    },
                                    onSwipeEnd = {
                                        val open = swipeAnim.value < -swipeMaxPx * 0.45f
                                        openSwipeId = if (open) station.id else null
                                        swipeScope.launch {
                                            swipeAnim.animateTo(
                                                if (open) -swipeMaxPx else 0f,
                                                WeatherMotion.Drag(),
                                            )
                                        }
                                    },
                                )
                        ) {
                            GlassCard(sky, Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(station.name, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                                            if (isLocated) {
                                                Spacer(Modifier.width(8.dp))
                                                SfIcon("location.fill", contentDescription = "定位城市", tint = Color(0xFF9FD0FF), size = 14.dp)
                                                Spacer(Modifier.width(4.dp))
                                                Text("定位", color = Color(0xFF9FD0FF), fontSize = 12.sp)
                                            } else if (station.id == currentId) {
                                                Spacer(Modifier.width(8.dp))
                                                Text("当前", color = TextTertiary, fontSize = 12.sp)
                                            }
                                            if (station.note.isNotBlank()) {
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    station.note,
                                                    color = DesignTokens.AccentYellow, fontSize = 12.sp,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(DesignTokens.AccentYellow.copy(alpha = 0.18f))
                                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            cached?.now?.condition?.ifBlank { station.regionText } ?: station.regionText,
                                            color = TextSecondary, fontSize = 13.sp,
                                        )
                                    }
                                    Text(
                                        fmtTemp(cached?.now?.temp, fahrenheit),
                                        color = TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Light, style = WeatherType.Tabular,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    noteEditStation?.let { station ->
        var draft by remember(station.id) { mutableStateOf(TextFieldValue(station.note)) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { noteEditStation = null },
            containerColor = Color(0xFF1B2740),
            title = { Text("备注 · ${station.name}", color = TextPrimary, fontSize = 17.sp) },
            text = {
                Column {
                    Text(
                        "比如“妈家”“公司”。开启关怀提醒后，早上会汇总备注城市的天气。",
                        color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = draft,
                        onValueChange = { if (it.text.length <= 8) draft = it },
                        singleLine = true,
                        placeholder = { Text("备注名", color = TextTertiary) },
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = DesignTokens.AccentBlue,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                            cursorColor = Color.White,
                        ),
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    onNoteChange(station, draft.text.trim())
                    noteEditStation = null
                }) { Text("保存", color = Color(0xFF9FD0FF)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { noteEditStation = null }) {
                    Text("取消", color = TextSecondary)
                }
            },
        )
    }
}

/**
 * Tap = select; long-press then drag = reorder (card lifts via caller).
 * Movement before the long-press timeout cancels, so list scrolling and
 * taps keep working. Pinned (located) cards only tap.
 */
private fun Modifier.cityDragGesture(
    dragEnabled: Boolean,
    swipeEnabled: Boolean = false,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onSwipe: (Float) -> Unit = {},
    onSwipeEnd: () -> Unit = {},
): Modifier = pointerInput(dragEnabled, swipeEnabled) {
    awaitPointerEventScope {
        while (true) {
            val down = awaitFirstDown(requireUnconsumed = false)
            var totalDx = 0f
            var totalDy = 0f
            val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                        ?: return@withTimeoutOrNull "cancel"
                    if (!change.pressed) return@withTimeoutOrNull "up"
                    val delta = change.position - change.previousPosition
                    totalDx += delta.x
                    totalDy += delta.y
                    // Horizontal-dominant movement = swipe-to-delete; it
                    // wins over the long-press timer and list scrolling.
                    if (swipeEnabled &&
                        kotlin.math.abs(totalDx) > viewConfiguration.touchSlop &&
                        kotlin.math.abs(totalDx) > kotlin.math.abs(totalDy) * 1.2f
                    ) return@withTimeoutOrNull "swipe"
                    if (kotlin.math.abs(totalDy) > viewConfiguration.touchSlop &&
                        kotlin.math.abs(totalDy) >= kotlin.math.abs(totalDx)
                    ) return@withTimeoutOrNull "move"
                }
                @Suppress("UNREACHABLE_CODE") "cancel"
            }
            when (outcome) {
                "up" -> onTap()
                "swipe" -> {
                    onSwipe(totalDx)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        onSwipe((change.position - change.previousPosition).x)
                    }
                    onSwipeEnd()
                }
                null -> {
                    if (dragEnabled) {
                        onDragStart()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            onDrag((change.position - change.previousPosition).y)
                        }
                        onDragEnd()
                    } else {
                        onDragStart() // haptic feedback even though pinned
                        // Pinned: swallow until release, no tap after long press.
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                        }
                    }
                }
                else -> Unit // scroll / cancel: let the list handle it
            }
        }
    }
}

@Composable
private fun IconAction(icon: String, desc: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(
            icon, contentDescription = desc,
            tint = if (enabled) TextSecondary else TextTertiary.copy(alpha = 0.4f),
            size = 16.dp,
        )
    }
}

// ---------- settings ----------
// Compact rows that hug their content. Glasmio's preference rows enforce a
// 68dp minimum height + 12dp vertical padding, which made every card look
// two sizes too big for its text; these rows are ~44dp with hairline
// separators, tight group spacing, and the whole page fits one screen.

@Composable
private fun SettingsGroupTitle(title: String) {
    Text(
        title, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 4.dp, bottom = 5.dp),
    )
}

@Composable
private fun SettingsSeparator() {
    Box(
        Modifier.fillMaxWidth().padding(start = 2.dp)
            .height(0.7.dp).background(Color.White.copy(alpha = 0.10f))
    )
}

@Composable
private fun SettingsOptionRow(title: String, value: String, showSeparator: Boolean, onClick: () -> Unit) {
    if (showSeparator) SettingsSeparator()
    Row(
        Modifier.fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = TextPrimary, fontSize = 15.sp, lineHeight = 19.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = TextSecondary, fontSize = 14.sp, lineHeight = 18.sp)
        Spacer(Modifier.width(4.dp))
        SfIcon("chevron.right", contentDescription = null, tint = TextTertiary, size = 13.dp)
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    showSeparator: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    if (showSeparator) SettingsSeparator()
    Row(
        Modifier.fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                onCheckedChange(!checked)
            }
            .padding(horizontal = 2.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 15.sp, lineHeight = 19.sp)
            Text(description, color = TextSecondary, fontSize = 12.sp, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(10.dp))
        io.github.neoruaa.glasmio.ui.GlasmioSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
fun SettingsPage(
    sky: SkyKind,
    bundle: WeatherBundle? = null,
    fahrenheit: Boolean,
    autoLocate: Boolean,
    warningNotify: Boolean,
    careNotify: Boolean = false,
    dataSourceMode: DataSourceMode,
    onBack: () -> Unit,
    onDataSourceModeChange: (DataSourceMode) -> Unit,
    onFahrenheitChange: (Boolean) -> Unit,
    onAutoLocateChange: (Boolean) -> Unit,
    onWarningNotifyChange: (Boolean) -> Unit,
    onCareNotifyChange: (Boolean) -> Unit = {},
    onRainPreviewChange: (Int) -> Unit = {},
) {
    PageScaffold(sky, "设置", onBack, bundle) {
        LazyColumn(
            state = rememberSkyScrollState(),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = LocalPageSidePadding.current, end = LocalPageSidePadding.current,
                top = 2.dp,
                bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column {
                    SettingsGroupTitle("通用")
                    GlassCard(sky, Modifier.fillMaxWidth(), contentPadding = 8.dp) {
                        SettingsOptionRow(
                            title = "温度单位",
                            value = if (fahrenheit) "华氏度 °F" else "摄氏度 °C",
                            showSeparator = false,
                        ) { onFahrenheitChange(!fahrenheit) }
                        SettingsOptionRow(
                            title = "天气预览",
                            value = WeatherPreview.labels
                                .getOrElse(WeatherPreview.mode) { WeatherPreview.labels[0] },
                            showSeparator = true,
                        ) {
                            WeatherPreview.mode =
                                (WeatherPreview.mode + 1) % WeatherPreview.labels.size
                            onRainPreviewChange(WeatherPreview.mode)
                        }
                        SettingsOptionRow(
                            title = "数据源",
                            value = when (dataSourceMode) {
                                DataSourceMode.MIXED -> "国内混合（推荐）"
                                DataSourceMode.CMA_ONLY -> "仅中央气象台"
                                DataSourceMode.SOJSON_ONLY -> "仅中国天气网"
                            },
                            showSeparator = true,
                        ) {
                            val modes = DataSourceMode.entries
                            onDataSourceModeChange(modes[(modes.indexOf(dataSourceMode) + 1) % modes.size])
                        }
                    }
                }
            }
            item {
                Column {
                    SettingsGroupTitle("定位与通知")
                    GlassCard(sky, Modifier.fillMaxWidth(), contentPadding = 8.dp) {
                        SettingsSwitchRow("自动定位", "手动选城优先", autoLocate, false, onAutoLocateChange)
                        SettingsSwitchRow("预警通知", "新预警时通知", warningNotify, true, onWarningNotifyChange)
                        SettingsSwitchRow("关怀提醒", "早上汇总备注城市", careNotify, true, onCareNotifyChange)
                    }
                }
            }
            item {
                Column {
                    SettingsGroupTitle("关于")
                    GlassCard(sky, Modifier.fillMaxWidth(), contentPadding = 10.dp) {
                        Text(
                            "国内混合为中央气象台与中国天气网自动兜底，全球城市为 Open-Meteo。",
                            color = TextSecondary, fontSize = 12.5.sp, lineHeight = 16.sp,
                        )
                        Text(
                            "位置只在本机用于匹配城市，无需登录，不上传个人数据。",
                            color = TextSecondary, fontSize = 12.5.sp, lineHeight = 16.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        Text(
                            "Glasmio · mochi 弹簧 · 版本 0.6.1",
                            color = TextSecondary, fontSize = 12.5.sp, lineHeight = 16.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        }
    }
}
