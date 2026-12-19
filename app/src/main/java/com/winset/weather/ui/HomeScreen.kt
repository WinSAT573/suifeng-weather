package com.winset.weather.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.winset.weather.data.SkyKind
import com.winset.weather.data.Station
import com.winset.weather.data.WeatherBundle
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.createProgressiveBackdropBlurRenderEffect
import io.github.neoruaa.glasmio.glass.glassBackdropSource
import io.github.neoruaa.glasmio.glass.progressiveBlurBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioPullToRefreshBox
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem
import io.github.neoruaa.glasmio.ui.GlasmioMenuSeparator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class DetailKind(val title: String) {
    FEELS("体感温度"), HUMIDITY("相对湿度"), WIND("风"), PRESSURE("气压"),
    PRECIP("降水量"), VISIBILITY("能见度"), SUN("日出 / 日落"), CLOUD("云量"), AQI("空气质量"),
}

class HomeCallbacks(
    val onOpenCities: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onOpenDetail: (DetailKind) -> Unit,
    val onRefresh: () -> Unit,
    // Only a user-initiated pull goes through here, so only it may drive
    // the pull-to-refresh indicator/bounce. Menu/error refresh stays silent.
    val onPullRefresh: () -> Unit = onRefresh,
    val onLoadWarning: (String) -> Unit,
    val onTileLayoutChange: (List<TileSpec>) -> Unit = {},
    val onCardLayoutChange: (List<CardSpec>) -> Unit = {},
)

/** One home metric tile: kind + span (1 = half width, 2 = full width). */
data class TileSpec(val kind: DetailKind, val span: Int = 1)

val DEFAULT_TILES: List<TileSpec> = listOf(
    TileSpec(DetailKind.FEELS), TileSpec(DetailKind.HUMIDITY),
    TileSpec(DetailKind.WIND), TileSpec(DetailKind.PRESSURE),
    TileSpec(DetailKind.PRECIP), TileSpec(DetailKind.VISIBILITY),
    TileSpec(DetailKind.CLOUD), TileSpec(DetailKind.AQI),
    TileSpec(DetailKind.SUN, 2),
)

fun encodeTiles(tiles: List<TileSpec>): String =
    tiles.joinToString(",") { "${it.kind.name}:${it.span}" }

fun decodeTiles(raw: String?): List<TileSpec> {
    if (raw.isNullOrBlank()) return DEFAULT_TILES
    val parsed = raw.split(",").mapNotNull { part ->
        val name = part.substringBefore(":")
        val span = part.substringAfter(":", "1").toIntOrNull()?.coerceIn(1, 2) ?: 1
        runCatching { TileSpec(DetailKind.valueOf(name), span) }.getOrNull()
    }.distinctBy { it.kind }
    return parsed.ifEmpty { DEFAULT_TILES }
}

/** Home sections that can be long-press reordered / deleted / re-added. */
enum class HomeCard(val title: String) {
    WARNINGS("预警"), PRECIP("降水"), LAUNDRY("晾衣窗口"),
    LIFE("生活指数"), HOURLY("逐小时预报"), DAILY_TILES("多日预报与瓷砖"),
}

data class CardSpec(val card: HomeCard, val visible: Boolean = true)

val DEFAULT_CARDS: List<CardSpec> = HomeCard.entries.map { CardSpec(it) }

fun encodeCards(cards: List<CardSpec>): String =
    cards.joinToString(",") { "${it.card.name}:${if (it.visible) 1 else 0}" }

fun decodeCards(raw: String?): List<CardSpec> {
    if (raw.isNullOrBlank()) return DEFAULT_CARDS
    val parsed = raw.split(",").mapNotNull { part ->
        val name = part.substringBefore(":")
        val visible = part.substringAfter(":", "1") != "0"
        runCatching { CardSpec(HomeCard.valueOf(name), visible) }.getOrNull()
    }.distinctBy { it.card }
    // Cards added in later versions appear at the end, visible.
    val missing = HomeCard.entries.filter { c -> parsed.none { it.card == c } }
        .map { CardSpec(it) }
    return (parsed + missing).ifEmpty { DEFAULT_CARDS }
}

@Composable
fun HomeScreen(
    bundle: WeatherBundle?,
    fahrenheit: Boolean,
    // True ONLY while a user-initiated pull refresh is running. Silent
    // auto-refresh (enter / city switch / timer) must never set this,
    // or the indicator animates in and the page bounces on every switch.
    refreshing: Boolean,
    loadError: String?,
    warningDetails: Map<String, String>,
    callbacks: HomeCallbacks,
    tileLayout: List<TileSpec> = DEFAULT_TILES,
    cardLayout: List<CardSpec> = DEFAULT_CARDS,
    listState: LazyListState = rememberLazyListState(),
    placeholderStation: Station? = null,
) {
    val sky = bundle?.skyKind ?: SkyKind.CLOUDY
    // Freeze sky drift while scrolling so the shared backdrop (and every
    // glass card sampling it) stops re-rendering mid-gesture.
    LaunchedEffect(listState) {
        try {
            snapshotFlow { listState.isScrollInProgress }
                .collect { SkyMotion.scrolling = it }
        } finally {
            SkyMotion.scrolling = false
        }
    }
    GlasmioBackdropHost(
        modifier = Modifier.fillMaxSize(),
        sampledContent = { SkyBackground(bundle) },
        overlayContent = {
            // Content fills the whole screen and scrolls UNDER the floating
            // top bar; there is no clip boundary, band or line anywhere.
            // The scrolling content is recorded as its own backdrop so the
            // status-bar band can progressively frost whatever passes under
            // it (system-weather scroll-edge effect), while cards/buttons
            // keep sampling the sky backdrop from the host.
            val pageBackdrop = rememberLayerBackdrop()
            val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            // Status-bar frost band for the CARDS. It must never overlay
            // the hero: a blurred copy drawn over the sharp original
            // double-images white glyphs into a fluorescent halo. The
            // hero frosts itself in a single layer (see the hero item),
            // so this band only ramps in once the hero's bottom edge has
            // risen through the band zone and cards take its place.
            // Blur RADIUS grows smoothly (smoothstep, quantized 0.5dp);
            // the band stays fully opaque, never alpha cross-faded.
            val bandHeightPx = with(LocalDensity.current) { (statusTop + 88.dp).toPx() }
            val blurProgress by remember(listState, bandHeightPx) {
                derivedStateOf {
                    val scrolled = listState.firstVisibleItemIndex > 0 ||
                        listState.firstVisibleItemScrollOffset > 0
                    if (!scrolled) 0f else {
                        val hero = listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.index == 0 }
                        val raw = if (hero == null) 1f else
                            (1f - (hero.offset + hero.size) / bandHeightPx)
                                .coerceIn(0f, 1f)
                        raw * raw * (3f - 2f * raw)
                    }
                }
            }
            // Recording the whole scrolling page into a backdrop layer is
            // only needed once content actually slides under the status
            // bar; at rest it is pure per-frame overhead.
            val recordPage by remember(listState) {
                derivedStateOf {
                    listState.firstVisibleItemIndex > 0 ||
                        listState.firstVisibleItemScrollOffset > 0
                }
            }
            Box(Modifier.fillMaxSize()) {
              // Real-time weather visual engine behind the glass cards
              // (outside backdrop sampling, so particles never force
              // card re-sampling).
              WeatherLayer(bundle)
              Box(
                Modifier.fillMaxSize().then(
                    if (recordPage) Modifier.glassBackdropSource(pageBackdrop)
                    else Modifier
                )
              ) {
                when {
                    bundle == null && loadError != null -> Column(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 120.dp)
                    ) { ErrorCard(sky, loadError, callbacks.onRefresh) }
                    bundle == null -> SkeletonHome(sky, placeholderStation?.name, placeholderStation?.regionText)
                    else -> GlasmioPullToRefreshBox(
                        isRefreshing = refreshing,
                        onRefresh = callbacks.onPullRefresh,
                        modifier = Modifier.fillMaxSize(),
                        // Spinner sits below the top buttons, above the city
                        // name — never under the punch-hole camera.
                        indicatorPadding = PaddingValues(top = statusTop + 64.dp),
                    ) {
                        HomeContent(bundle, fahrenheit, loadError, warningDetails, callbacks, tileLayout, cardLayout, listState)
                    }
                }
              }
                // Progressive frost under the status bar + top buttons:
                // strongest at the very top, fading out below; status icons
                // and buttons draw above it, unobstructed.
                if (blurProgress > 0.01f) {
                    Box(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth()
                            .height(statusTop + 88.dp)
                            .progressiveBlurBackdrop(
                                pageBackdrop,
                                active = true,
                                alpha = { 1f },
                                maxRadius = (kotlin.math.round(blurProgress * 22f) / 2f).dp,
                            )
                    ) {
                        // Dark scrim over the frost suppresses any residual
                        // bright halo from blurred white text underneath.
                        Box(
                            Modifier.matchParentSize().background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.30f * blurProgress),
                                        Color.Black.copy(alpha = 0.14f * blurProgress),
                                        Color.Transparent,
                                    )
                                )
                            )
                        )
                    }
                }
                // Sparse glass droplets above cards, below the top bar.
                RainGlassLayer(bundle)
                TopBar(bundle, callbacks, Modifier.align(Alignment.TopCenter))
            }
        },
    )
}

@Composable
private fun TopBar(bundle: WeatherBundle?, callbacks: HomeCallbacks, modifier: Modifier = Modifier) {
    var menuExpanded by remember { mutableStateOf(false) }
    // Official Glasmio wiring (docs/components.md "Menus" + sample
    // MenusDemo): the anchor slot holds the real GlasmioIconButton and
    // GlasmioMenu owns the popup lifecycle, so the button keeps its
    // Liquid Glass press deformation and the native source-preview
    // morph (morphFromAnchor defaults true) expands it into the menu
    // and absorbs it back on dismissal. Do NOT hand-roll the morph or
    // substitute a custom container for the button: that destroys the
    // library's material dynamics.
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            if (LocalGlassBackdropEnabled.current) {
                GlasmioIconButton(
                    onClick = callbacks.onOpenCities,
                    modifier = Modifier.size(44.dp).align(Alignment.TopStart),
                ) {
                    SfIcon("location.fill", contentDescription = "城市管理", tint = TextPrimary, size = 20.dp)
                }
            } else {
                PlainGlassIconButton(
                    onClick = callbacks.onOpenCities,
                    modifier = Modifier.size(44.dp).align(Alignment.TopStart),
                ) {
                    SfIcon("location.fill", contentDescription = "城市管理", tint = TextPrimary, size = 20.dp)
                }
            }
            Box(Modifier.align(Alignment.TopEnd)) {
                GlasmioMenu(
                    expanded = menuExpanded,
                    onExpandedChange = { menuExpanded = it },
                    itemCount = 3,
                    separatorCount = 2,
                    expandFromAnchor = Alignment.End,
                    anchor = { open ->
                        if (LocalGlassBackdropEnabled.current) {
                            GlasmioIconButton(
                                onClick = open,
                                modifier = Modifier.size(44.dp),
                            ) {
                                SfIcon("ellipsis", contentDescription = "更多", tint = TextPrimary, size = 20.dp)
                            }
                        } else {
                            PlainGlassIconButton(
                                onClick = open,
                                modifier = Modifier.size(44.dp),
                            ) {
                                SfIcon("ellipsis", contentDescription = "更多", tint = TextPrimary, size = 20.dp)
                            }
                        }
                    },
                ) { backdrop, close ->
                    GlasmioMenuItem(
                        "城市管理",
                        { close(); callbacks.onOpenCities() },
                        systemName = "list.bullet",
                        backdrop = backdrop,
                    )
                    GlasmioMenuSeparator()
                    GlasmioMenuItem(
                        "设置",
                        { close(); callbacks.onOpenSettings() },
                        systemName = "gearshape",
                        backdrop = backdrop,
                    )
                    GlasmioMenuSeparator()
                    GlasmioMenuItem(
                        "刷新天气",
                        { close(); callbacks.onRefresh() },
                        systemName = "arrow.triangle.2.circlepath",
                        backdrop = backdrop,
                    )
                }
            }
        }
    }
}
/**
 * System-weather structure at every size: centered hero, full-width hourly
 * strip, then multi-day list + metric tiles. Tablet uses width for columns
 * and a content max-width; type sizes and row heights stay phone-density,
 * card heights are content-driven (never stretched to fill).
 */
@Composable
private fun HomeContent(
    bundle: WeatherBundle,
    fahrenheit: Boolean,
    loadError: String?,
    warningDetails: Map<String, String>,
    callbacks: HomeCallbacks,
    tileLayout: List<TileSpec>,
    cardLayout: List<CardSpec>,
    listState: LazyListState,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        var dailyExpanded by remember(bundle.station.id) { mutableStateOf(false) }
        val contentMax = if (wide) 1180.dp else 640.dp
        // Scroll/gesture area spans the FULL screen width (tablet side
        // blanks can swipe between cities and scroll); the visible content
        // stays max-width centered via horizontal content padding.
        val basePad = if (wide) 24.dp else 16.dp
        val sidePad = maxOf(basePad, (maxWidth - contentMax) / 2 + basePad)

        // ---- home card editing: long-press drag to reorder, badge to
        // delete (shrink + fade, neighbours spring into place), chips to
        // re-add. Order/visibility persist via onCardLayoutChange.
        var editingCards by remember { mutableStateOf(false) }
        // Tile editing lives inside the DAILY_TILES card, whose wrapper
        // also has a long-press drag gesture. Without arbitration one
        // long press entered BOTH edit modes: the card-edit overlay
        // (matchParentSize clickable) then covered the tile edit bar,
        // so its 完成/恢复默认/badges were dead and only the top card
        // bar worked. Tile state is lifted here so the card gesture and
        // overlay stand down while tiles are being edited, and the list
        // stops scrolling while a tile is dragged (it fought the drag).
        var tileEditing by remember { mutableStateOf(false) }
        var tileDragging by remember { mutableStateOf(false) }
        LaunchedEffect(editingCards, tileEditing) {
            SkyMotion.editing = editingCards || tileEditing
        }
        DisposableEffect(Unit) { onDispose { SkyMotion.editing = false } }
        val localCards = remember { mutableStateListOf<CardSpec>() }
        val cardDrag = rememberReorderDragState<HomeCard>()
        val deletingCards = remember { mutableStateListOf<HomeCard>() }
        val scope = rememberCoroutineScope()
        val haptics = LocalHapticFeedback.current
        val density = LocalDensity.current
        val gapPx = with(density) { DesignTokens.Gap.toPx() }
        DisposableEffect(Unit) { onDispose { cardDrag.reset() } }
        LaunchedEffect(cardLayout) {
            if (cardDrag.draggingKey == null) {
                localCards.clear(); localCards.addAll(cardLayout)
            }
        }
        // System back exits edit mode instead of leaving the page.
        androidx.activity.compose.BackHandler(enabled = editingCards) {
            cardDrag.reset()
            editingCards = false
        }
        fun cardAvailable(card: HomeCard): Boolean = when (card) {
            HomeCard.WARNINGS -> bundle.warnings.isNotEmpty()
            HomeCard.LAUNDRY -> laundryWindow(bundle) != null
            HomeCard.HOURLY -> bundle.hourly.isNotEmpty()
            else -> true
        }
        fun commitCards() = callbacks.onCardLayoutChange(localCards.toList())
        fun handleCardDrag(card: HomeCard, deltaY: Float) {
            cardDrag.dragBy(Offset(0f, deltaY))
            while (true) {
                val visible = localCards.filter { it.visible && cardAvailable(it.card) }
                val idx = visible.indexOfFirst { it.card == card }
                if (idx < 0) return
                val h = (cardDrag.sizes[card]?.height ?: return).toFloat()
                val offsetY = cardDrag.offsetY
                if (offsetY > 0 && idx < visible.lastIndex) {
                    val neighbor = visible[idx + 1].card
                    val nh = (cardDrag.sizes[neighbor]?.height ?: h.toInt()).toFloat()
                    if (offsetY <= (h + nh) / 2f + gapPx) return
                    val from = localCards.indexOfFirst { it.card == card }
                    val to = localCards.indexOfFirst { it.card == neighbor }
                    localCards.add(to, localCards.removeAt(from))
                    cardDrag.compensate(0f, -(nh + gapPx))
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                } else if (offsetY < 0 && idx > 0) {
                    val neighbor = visible[idx - 1].card
                    val nh = (cardDrag.sizes[neighbor]?.height ?: h.toInt()).toFloat()
                    if (-offsetY <= (h + nh) / 2f + gapPx) return
                    val from = localCards.indexOfFirst { it.card == card }
                    val to = localCards.indexOfFirst { it.card == neighbor }
                    localCards.add(to, localCards.removeAt(from))
                    cardDrag.compensate(0f, nh + gapPx)
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                } else return
            }
        }
        fun deleteCard(card: HomeCard) {
            if (card !in deletingCards) deletingCards.add(card)
        }
        fun finishDeleteCard(card: HomeCard) {
            val i = localCards.indexOfFirst { it.card == card }
            if (i >= 0) localCards[i] = localCards[i].copy(visible = false)
            deletingCards.remove(card)
            commitCards()
        }

        // Edit mode keeps the real glass material: flipping the backdrop
        // off on long-press recomposed every surface on the page and
        // froze the gesture. Drag is translation-only in the layer.
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = cardDrag.draggingKey == null && !tileDragging,
                contentPadding = PaddingValues(start = sidePad, end = sidePad, top = 88.dp, bottom = 36.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Gap),
            ) {
                item(key = "hero") {
                    // Hero stays VISIBLE and frosts in place: a single-layer
                    // progressive Gaussian blur applied to the hero's own
                    // layer (never a blurred copy over the sharp original,
                    // which double-images into a fluorescent halo, and
                    // never an alpha fade-out). Radius grows smoothly with
                    // scroll (smoothstep); spatially the top of the hero —
                    // city name and big temperature entering the status-bar
                    // zone — blurs most, decaying toward the advice line,
                    // so it merges into the status-bar frost.
                    val heroBlurProgress = remember(listState) {
                        derivedStateOf {
                            if (listState.firstVisibleItemIndex > 0) 1f
                            else {
                                val raw = (listState.firstVisibleItemScrollOffset / 450f)
                                    .coerceIn(0f, 1f)
                                raw * raw * (3f - 2f * raw)
                            }
                        }
                    }
                    var heroSize by remember { mutableStateOf(IntSize.Zero) }
                    val heroMaxRadiusPx = with(LocalDensity.current) { 14.dp.toPx() }
                    // Cache the RenderEffect per (size, quantized radius)
                    // so scrolling does not rebuild shaders every frame.
                    // Plain holder, not snapshot state: it is only touched
                    // inside the graphicsLayer (draw) phase.
                    val effectCache = remember {
                        object {
                            var key: Long = Long.MIN_VALUE
                            var effect: androidx.compose.ui.graphics.RenderEffect? = null
                        }
                    }
                    Box(
                        Modifier
                            .onSizeChanged { heroSize = it }
                            .graphicsLayer {
                                val radiusPx = heroBlurProgress.value * heroMaxRadiusPx
                                renderEffect = if (radiusPx < 0.5f || heroSize == IntSize.Zero) {
                                    null
                                } else {
                                    val quantized = kotlin.math.round(radiusPx / 2f) * 2f
                                    val cacheKey = (heroSize.width.toLong() shl 42) or
                                        (heroSize.height.toLong() shl 21) or
                                        quantized.toLong()
                                    if (effectCache.key == cacheKey) {
                                        effectCache.effect
                                    } else {
                                        createProgressiveBackdropBlurRenderEffect(
                                            size = heroSize.toSize(),
                                            maxRadius = quantized,
                                            startYFraction = 0f,
                                            endYFraction = 0.85f,
                                            startIntensity = 1f,
                                            endIntensity = 0f,
                                        ).also {
                                            effectCache.key = cacheKey
                                            effectCache.effect = it
                                        }
                                    }
                                }
                            }
                    ) {
                        Hero(bundle, fahrenheit)
                    }
                }
                if (loadError != null) item { ErrorCard(bundle.skyKind, loadError, callbacks.onRefresh) }
                // Only warn when there is truly no forecast to show; a
                // successful fallback (daily filled) stays silent, including
                // old caches that still carry the stale flag.
                if (bundle.forecastStale && bundle.daily.isEmpty()) item { StaleCard(bundle) }
                if (editingCards) {
                    item(key = "card-edit-bar") {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("编辑首页：长按拖动排序", color = TextSecondary, fontSize = 13.sp)
                            Spacer(Modifier.weight(1f))
                            Text(
                                "恢复默认", color = TextSecondary, fontSize = 13.sp,
                                modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    localCards.clear(); localCards.addAll(DEFAULT_CARDS); commitCards()
                                }.padding(horizontal = 10.dp, vertical = 10.dp),
                            )
                            Text(
                                "完成", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { editingCards = false }.padding(horizontal = 10.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                val visibleCards = localCards.filter { it.visible && cardAvailable(it.card) }
                visibleCards.forEach { spec ->
                    item(key = "card-${spec.card.name}") {
                        val isDragging = cardDrag.draggingKey == spec.card
                        Box(
                            Modifier
                                .animateItem(
                                    fadeInSpec = null,
                                    placementSpec = if (isDragging) null
                                        else WeatherMotion.Placement(),
                                    fadeOutSpec = null,
                                )
                                .zIndex(if (isDragging) 1f else 0f)
                                .onSizeChanged { cardDrag.sizes[spec.card] = it }
                                .deleteFade(spec.card in deletingCards) {
                                    finishDeleteCard(spec.card)
                                }
                                .graphicsLayer {
                                    // Translation only, read in draw phase:
                                    // move events never recompose.
                                    translationY =
                                        if (isDragging) cardDrag.offsetY else 0f
                                    shadowElevation = 0f
                                    ambientShadowColor = Color.Transparent
                                    spotShadowColor = Color.Transparent
                                }
                                .reorderDragGesture(
                                    key = spec.card,
                                    onTap = {},
                                    onLongPress = {
                                        if (!tileEditing && !tileDragging) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            editingCards = true
                                            cardDrag.begin(spec.card)
                                        }
                                    },
                                    onDrag = { if (!tileEditing) handleCardDrag(spec.card, it.y) },
                                    onDragEnd = {
                                        if (!tileEditing) {
                                            cardDrag.end(scope)
                                            commitCards()
                                        }
                                    },
                                )
                        ) {
                                when (spec.card) {
                                    HomeCard.WARNINGS ->
                                        WarningsBlock(bundle, warningDetails, callbacks)
                                    HomeCard.PRECIP -> PrecipCountdownBar(bundle)
                                    HomeCard.LAUNDRY -> LaundryCard(bundle)
                                    HomeCard.LIFE -> LifeIndicesCard(bundle)
                                    HomeCard.HOURLY -> HourlyCard(bundle, fahrenheit)
                                    HomeCard.DAILY_TILES -> when {
                                        // Expanded on tablet: multi-day splits
                                        // into two balanced columns, tiles flow
                                        // below — no blank right half.
                                        wide && dailyExpanded -> Column(
                                            verticalArrangement = Arrangement.spacedBy(DesignTokens.Gap)
                                        ) {
                                            DailyCard(bundle, fahrenheit, expanded = true, twoColumn = true) {
                                                dailyExpanded = false
                                            }
                                            TilesGrid(bundle, fahrenheit, callbacks, tileLayout, { tileEditing = it }, { tileDragging = it })
                                        }
                                        wide -> Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Gap),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Box(Modifier.weight(0.46f)) {
                                                DailyCard(bundle, fahrenheit, expanded = false, twoColumn = false) {
                                                    dailyExpanded = true
                                                }
                                            }
                                            Column(
                                                Modifier.weight(0.54f),
                                                verticalArrangement = Arrangement.spacedBy(DesignTokens.Gap),
                                            ) {
                                                TilesGrid(bundle, fahrenheit, callbacks, tileLayout, { tileEditing = it }, { tileDragging = it })
                                            }
                                        }
                                        else -> Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Gap)) {
                                            DailyCard(bundle, fahrenheit, expanded = dailyExpanded, twoColumn = false) {
                                                dailyExpanded = !dailyExpanded
                                            }
                                            TilesGrid(bundle, fahrenheit, callbacks, tileLayout, { tileEditing = it }, { tileDragging = it })
                                        }
                                    }
                                }
                                if (editingCards && !tileEditing) {
                                    // Block card-internal taps while editing;
                                    // the drag gesture lives on the wrapper.
                                    Box(
                                        Modifier.matchParentSize()
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                            ) {}
                                    )
                                    DeleteBadge(
                                        Modifier.align(Alignment.TopEnd).padding(8.dp)
                                    ) { deleteCard(spec.card) }
                                }
                        }
                    }
                }
                if (editingCards) {
                    val hidden = localCards.filter { !it.visible }
                    if (hidden.isNotEmpty()) {
                        item(key = "card-add") {
                            Column(
                                Modifier.animateItem(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("添加卡片", color = TextSecondary, fontSize = 13.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    hidden.forEach { spec ->
                                        Text(
                                            "+ ${spec.card.title}", color = TextPrimary, fontSize = 13.sp,
                                            modifier = Modifier
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                ) {
                                                    val i = localCards.indexOfFirst { it.card == spec.card }
                                                    if (i >= 0) localCards[i] = spec.copy(visible = true)
                                                    commitCards()
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "footer") { Footer(bundle) }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun Hero(bundle: WeatherBundle, fahrenheit: Boolean) {
    val now = bundle.now
    val displayTemp = now.temp
    val condition = now.condition
    val today = bundle.daily.firstOrNull()
    Column(
        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            SfIcon("location.fill", contentDescription = null, tint = TextPrimary, size = 16.dp)
            Spacer(Modifier.width(5.dp))
            Text(
                listOf(bundle.station.name, bundle.station.regionText)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        Text(
            fmtTemp(displayTemp, fahrenheit),
            color = TextPrimary, style = WeatherType.HeroTemp,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            SfIcon(conditionIcon(condition), contentDescription = condition, tint = TextPrimary, size = 20.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                buildString {
                    append(condition)
                    if (today != null) {
                        append(" ${fmtTemp(today.low, fahrenheit)} / ${fmtTemp(today.high, fahrenheit)}")
                    }
                    append(" · 体感 ${fmtTemp(now.feelsLike, fahrenheit)}")
                },
                color = TextPrimary, fontSize = 15.sp, style = WeatherType.Tabular,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            goingOutAdvice(bundle),
            color = TextSecondary, fontSize = 15.sp, lineHeight = 21.sp,
        )
    }
}

@Composable
private fun WarningsBlock(
    bundle: WeatherBundle,
    warningDetails: Map<String, String>,
    callbacks: HomeCallbacks,
) {
    // Same type + level warnings dedupe into one (e.g. duplicated
    // 道路结冰黄色 from different issuers).
    val warnings = bundle.warnings.distinctBy { it.type + "|" + it.level }
    if (warnings.isEmpty()) return
    var expandedId by remember(bundle.station.id) { mutableStateOf<String?>(null) }
    val toggle: (com.winset.weather.data.WeatherWarning) -> Unit = { warning ->
        expandedId = if (expandedId == warning.id) null else warning.id
        if (expandedId != null && warningDetails[warning.id] == null) {
            callbacks.onLoadWarning(warning.id)
        }
    }
    if (warnings.size == 1) {
        val warning = warnings.first()
        WarningCard(
            warning = warning,
            sky = bundle.skyKind,
            expanded = expandedId == warning.id,
            detailText = warningDetails[warning.id],
            onToggle = { toggle(warning) },
        )
    } else {
        WarningsGroupCard(
            warnings = warnings,
            sky = bundle.skyKind,
            expandedId = expandedId,
            warningDetails = warningDetails,
            onToggleWarning = toggle,
        )
    }
}

@Composable
private fun HourlyCard(bundle: WeatherBundle, fahrenheit: Boolean) {
    GlassCard(bundle.skyKind, Modifier.fillMaxWidth()) {
        CardTitle("clock.fill", "逐小时预报", trailing = "每 3 小时")
        Spacer(Modifier.height(12.dp))
        HourlyStrip(bundle.hourly.take(16), fahrenheit, Modifier.fillMaxWidth())
    }
}

@Composable
private fun DailyCard(
    bundle: WeatherBundle,
    fahrenheit: Boolean,
    expanded: Boolean,
    twoColumn: Boolean,
    onToggleExpand: () -> Unit,
) {
    GlassCard(bundle.skyKind, Modifier.fillMaxWidth()) {
        CardTitle("calendar", if (expanded) "未来 ${bundle.daily.size} 天" else "未来 7 天")
        Spacer(Modifier.height(6.dp))
        if (twoColumn && expanded) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.Top,
            ) {
                val half = (bundle.daily.size + 1) / 2
                Box(Modifier.weight(1f)) {
                    DailyList(bundle.daily.take(half), fahrenheit, precipByDate(bundle), axisOf(bundle))
                }
                Box(Modifier.weight(1f)) {
                    DailyList(bundle.daily.drop(half), fahrenheit, precipByDate(bundle), axisOf(bundle))
                }
            }
        } else {
            DailyList(bundle.daily.take(7), fahrenheit, precipByDate(bundle), axisOf(bundle))
        }
        // Smooth expand to 14 days when the source provides them (CMA gives 7).
        androidx.compose.animation.AnimatedVisibility(
            visible = expanded && !twoColumn,
            enter = androidx.compose.animation.expandVertically(
                animationSpec = WeatherMotion.SettleSize
            ) + androidx.compose.animation.fadeIn(WeatherMotion.Fade),
            exit = androidx.compose.animation.shrinkVertically(
                animationSpec = WeatherMotion.SettleSize
            ) + androidx.compose.animation.fadeOut(WeatherMotion.FadeOut),
        ) {
            DailyList(bundle.daily.drop(7), fahrenheit, precipByDate(bundle), axisOf(bundle))
        }
        if (expanded && bundle.daily.any { it.extended }) {
            Spacer(Modifier.height(8.dp))
            Text(
                "越远的预报不确定性越大",
                color = TextSecondary, fontSize = 12.sp,
            )
        }
        if (bundle.daily.size > 7) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onToggleExpand() }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (expanded) "收起" else "展开未来 ${bundle.daily.size} 天",
                    color = TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(6.dp))
                SfIcon(
                    if (expanded) "chevron.up" else "chevron.down",
                    contentDescription = null, tint = TextSecondary, size = DesignTokens.SmallIconSize,
                )
            }
        }
    }
}

/** One shared temperature axis for every daily row (whole forecast range). */
private fun axisOf(bundle: WeatherBundle): Pair<Double, Double> {
    val temps = bundle.daily.flatMap { listOfNotNull(it.low, it.high) }
    val lo = temps.minOrNull() ?: 0.0
    val hi = temps.maxOrNull() ?: 1.0
    return lo to if (hi > lo) hi else lo + 1.0
}

/** Daily precipitation totals summed from CMA hourly points (real data, mm). */
private fun precipByDate(bundle: WeatherBundle): Map<String, Double> =
    bundle.hourly
        .filter { it.dateLabel.isNotBlank() }
        .groupBy { it.dateLabel.substringAfter("/").replace("/", "/") }
        .mapValues { (_, hours) -> hours.sumOf { it.precipMm ?: 0.0 } }

@Composable
private fun TilesGrid(
    bundle: WeatherBundle,
    fahrenheit: Boolean,
    callbacks: HomeCallbacks,
    tileLayout: List<TileSpec>,
    onEditingChange: (Boolean) -> Unit = {},
    onDraggingChange: (Boolean) -> Unit = {},
) {
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(editing) { onEditingChange(editing) }
    DisposableEffect(Unit) { onDispose { onEditingChange(false); onDraggingChange(false) } }
    val items = remember(bundle, fahrenheit) { detailItems(bundle, fahrenheit) }
        .associateBy { it.kind }
    // Local order for drag-reorder; synced from props when not dragging.
    val localTiles = remember { mutableStateListOf<TileSpec>() }
    val tileDrag = rememberReorderDragState<DetailKind>()
    val deletingTiles = remember { mutableStateListOf<DetailKind>() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val gapPx = with(density) { DesignTokens.Gap.toPx() }
    DisposableEffect(Unit) { onDispose { tileDrag.reset() } }
    LaunchedEffect(tileLayout) {
        if (tileDrag.draggingKey == null) {
            localTiles.clear(); localTiles.addAll(tileLayout)
        }
    }
    androidx.activity.compose.BackHandler(enabled = editing) {
        tileDrag.reset()
        editing = false
    }
    fun commitTiles() = callbacks.onTileLayoutChange(localTiles.toList())
    fun handleTileDrag(kind: DetailKind, dx: Float, dy: Float) {
        tileDrag.dragBy(Offset(dx, dy))
        while (true) {
            val idx = localTiles.indexOfFirst { it.kind == kind }
            if (idx < 0) return
            val size = tileDrag.sizes[kind] ?: return
            val w = size.width.toFloat()
            val h = size.height.toFloat()
            val ox = tileDrag.offsetX
            val oy = tileDrag.offsetY
            when {
                ox > w / 2f + gapPx && idx < localTiles.lastIndex -> {
                    val neighbor = localTiles[idx + 1]
                    val nw = (tileDrag.sizes[neighbor.kind]?.width ?: size.width).toFloat()
                    localTiles.add(idx + 1, localTiles.removeAt(idx))
                    tileDrag.compensate(-(nw + gapPx), 0f)
                }
                ox < -(w / 2f + gapPx) && idx > 0 -> {
                    val neighbor = localTiles[idx - 1]
                    val nw = (tileDrag.sizes[neighbor.kind]?.width ?: size.width).toFloat()
                    localTiles.add(idx - 1, localTiles.removeAt(idx))
                    tileDrag.compensate(nw + gapPx, 0f)
                }
                oy > h / 2f + gapPx && idx < localTiles.lastIndex -> {
                    val target = minOf(idx + 2, localTiles.lastIndex)
                    if (target == idx) return
                    localTiles.add(target, localTiles.removeAt(idx))
                    tileDrag.compensate(0f, -(h + gapPx))
                }
                oy < -(h / 2f + gapPx) && idx > 0 -> {
                    val target = maxOf(idx - 2, 0)
                    if (target == idx) return
                    localTiles.add(target, localTiles.removeAt(idx))
                    tileDrag.compensate(0f, h + gapPx)
                }
                else -> return
            }
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    fun deleteTile(kind: DetailKind) {
        if (kind !in deletingTiles) deletingTiles.add(kind)
    }
    fun finishDeleteTile(kind: DetailKind) {
        localTiles.removeAll { it.kind == kind }
        deletingTiles.remove(kind)
        commitTiles()
    }

    // No backdrop flip, no animateContentSize: both were per-frame
    // layout/material storms that froze long-press editing.
    Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Gap)) {
        if (editing) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("编辑瓷砖：长按拖动排序", color = TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                Text(
                    "恢复默认", color = TextSecondary, fontSize = 13.sp,
                    modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        localTiles.clear(); localTiles.addAll(DEFAULT_TILES); commitTiles()
                    }
                        .padding(6.dp),
                )
                Text(
                    "完成", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { editing = false }.padding(horizontal = 10.dp, vertical = 10.dp),
                )
            }
        }
        // Pack tiles into rows by span (2 = full width).
        val rows = mutableListOf<List<TileSpec>>()
        var row = mutableListOf<TileSpec>(); var used = 0
        for (tile in localTiles) {
            if (used + tile.span > 2) { rows += row; row = mutableListOf(); used = 0 }
            row += tile; used += tile.span
            if (used == 2) { rows += row; row = mutableListOf(); used = 0 }
        }
        if (row.isNotEmpty()) rows += row
        rows.forEachIndexed { rowIndex, r ->
            Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Gap)) {
                r.forEach { tile ->
                    val item = items[tile.kind] ?: return@forEach
                    // Odd tile out: last lone half tile stretches full width, no orphan.
                    val span = if (rowIndex == rows.lastIndex && r.size == 1 && tile.span == 1) 2 else tile.span
                    key(tile.kind) {
                        Box(Modifier.weight(span.toFloat())) {
                            val isDragging = tileDrag.draggingKey == tile.kind
                            Box(
                                Modifier
                                    .zIndex(if (isDragging) 1f else 0f)
                                    .onSizeChanged { tileDrag.sizes[tile.kind] = it }
                                    .deleteFade(tile.kind in deletingTiles) {
                                        finishDeleteTile(tile.kind)
                                    }
                                    .graphicsLayer {
                                        translationX =
                                            if (isDragging) tileDrag.offsetX else 0f
                                        translationY =
                                            if (isDragging) tileDrag.offsetY else 0f
                                        shadowElevation = 0f
                                        ambientShadowColor = Color.Transparent
                                        spotShadowColor = Color.Transparent
                                    }
                                    .reorderDragGesture(
                                        key = tile.kind,
                                        onTap = {
                                            if (!editing) callbacks.onOpenDetail(tile.kind)
                                        },
                                        onLongPress = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            editing = true
                                            onEditingChange(true)
                                            onDraggingChange(true)
                                            tileDrag.begin(tile.kind)
                                        },
                                        onDrag = { handleTileDrag(tile.kind, it.x, it.y) },
                                        onDragEnd = {
                                            onDraggingChange(false)
                                            tileDrag.end(scope)
                                            commitTiles()
                                        },
                                    )
                            ) {
                                MetricTile(
                                    sky = bundle.skyKind,
                                    icon = item.icon,
                                    title = item.kind.title,
                                    value = item.value,
                                    subtitle = item.subtitle,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {},
                                    onLongClick = null,
                                )
                            }
                            if (editing && tile.kind !in deletingTiles) {
                                Row(
                                    Modifier.align(Alignment.TopEnd).padding(6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    EditBadge(if (tile.span == 2) "小" else "大") {
                                        val i = localTiles.indexOfFirst { it.kind == tile.kind }
                                        if (i >= 0) {
                                            localTiles[i] = tile.copy(
                                                span = if (tile.span == 2) 1 else 2
                                            )
                                            commitTiles()
                                        }
                                    }
                                    DeleteBadge { deleteTile(tile.kind) }
                                }
                            }
                        }
                    }
                }
                val usedSpan = if (rowIndex == rows.lastIndex && r.size == 1) 2 else r.sumOf { it.span }
                if (usedSpan < 2) Spacer(Modifier.weight((2 - usedSpan).toFloat()))
            }
        }
        if (editing) {
            val hidden = DetailKind.entries.filter { k -> localTiles.none { it.kind == k } }
            if (hidden.isNotEmpty()) {
                Text("添加瓷砖", color = TextSecondary, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    hidden.forEach { kind ->
                        Text(
                            "+ ${kind.title}", color = TextPrimary, fontSize = 13.sp,
                            modifier = Modifier
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    localTiles.add(TileSpec(kind))
                                    commitTiles()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Red circular delete badge (iOS edit-mode style), no press highlight. */
@Composable
private fun DeleteBadge(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(26.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color(0xFFFF3B30))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text("✕", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EditBadge(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun StaleCard(bundle: WeatherBundle) {
    GlassCard(bundle.skyKind, Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SfIcon("info.circle", contentDescription = null, tint = DesignTokens.AccentYellow, size = DesignTokens.IconSize)
            Spacer(Modifier.width(10.dp))
            Text(
                bundle.staleNote ?: "预报暂不可用，仅显示实时观测",
                color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp,
            )
        }
    }
}

@Composable
private fun Footer(bundle: WeatherBundle) {
    // observedAt may carry a date ("2026/12/18 18:35"); keep a relative day
    // when it is not today so stale data does not read as updated today.
    // Sources that only give HH:mm stay as-is.
    val observed = bundle.now.observedAt?.takeIf { it.isNotBlank() } ?: return
    val time = run {
        val tz = java.util.TimeZone.getTimeZone(bundle.station.tz)
        val parsed = listOf("yyyy/MM/dd HH:mm", "yyyy-MM-dd HH:mm").firstNotNullOfOrNull { pattern ->
            runCatching {
                java.text.SimpleDateFormat(pattern, java.util.Locale.CHINA)
                    .apply { timeZone = tz }.parse(observed)?.time
            }.getOrNull()
        }
        if (parsed == null) {
            observed.substringAfterLast(' ')
        } else {
            fun dayStart(ms: Long) = java.util.Calendar.getInstance(tz).apply {
                timeInMillis = ms
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            val diffDays = kotlin.math.round(
                (dayStart(parsed) - dayStart(System.currentTimeMillis())) / 86_400_000.0,
            ).toInt()
            val hhmm = observed.substringAfterLast(' ')
            val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = parsed }
            when (diffDays) {
                0 -> hhmm
                -1 -> "昨天 $hhmm"
                else -> "${cal.get(java.util.Calendar.MONTH) + 1}月" +
                    "${cal.get(java.util.Calendar.DAY_OF_MONTH)}日 $hhmm"
            }
        }
    }
    Text(
        "更新于 $time",
        color = TextSecondary, fontSize = 12.sp, maxLines = 1,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

data class DetailItem(
    val kind: DetailKind,
    val icon: String,
    val subtitle: String,
    val value: String,
)

fun detailItems(bundle: WeatherBundle, fahrenheit: Boolean): List<DetailItem> {
    val n = bundle.now
    val dew = dewPoint(n.temp, n.humidity)
    val sun = if (bundle.station.lat != null && bundle.station.lon != null) {
        sunTimes(bundle.station.lat, bundle.station.lon, bundle.station.tz)
    } else null
    return listOf(
        DetailItem(
            DetailKind.FEELS, "thermometer.medium",
            when {
                n.feelsLike != null && n.temp != null && n.feelsLike < n.temp - 0.5 ->
                    "比实际低 ${fmtTempDecimal(n.temp - n.feelsLike, false)}°"
                n.feelsLike != null && n.temp != null && n.feelsLike > n.temp + 0.5 ->
                    "比实际高 ${fmtTempDecimal(n.feelsLike - n.temp, false)}°"
                else -> "与实际接近"
            },
            fmtTemp(n.feelsLike, fahrenheit),
        ),
        DetailItem(
            DetailKind.HUMIDITY, "humidity.fill",
            "露点 ${fmtTemp(dew, fahrenheit)}",
            n.humidity?.let { "${it.toInt()}%" } ?: "--",
        ),
        DetailItem(
            DetailKind.WIND, "wind",
            "${n.windDir ?: ""} ${windScaleText(n.windSpeed)}".trim(),
            n.windSpeed?.let { String.format("%.1f\u202Fm/s", it) } ?: "--",
        ),
        DetailItem(
            DetailKind.PRESSURE, "gauge.with.dots.needle.50percent",
            when {
                (n.pressure ?: 0.0) >= 1020 -> "高压，天气稳定"
                (n.pressure ?: 9999.0) <= 1000 -> "低压，可能有降水"
                else -> "气压正常"
            },
            n.pressure?.let { "${it.toInt()}\u202FhPa" } ?: "--",
        ),
        DetailItem(
            DetailKind.PRECIP, "umbrella.fill",
            if ((n.precip ?: 0.0) >= 0.1) "当前有降水" else "当前无降水",
            n.precip?.let { String.format("%.1f\u202Fmm", it) } ?: "--",
        ),
        DetailItem(
            DetailKind.VISIBILITY, "eye.fill",
            visibilityText(n.visibilityKm),
            n.visibilityKm?.let { String.format("%.1f\u202Fkm", it) } ?: "--",
        ),
        DetailItem(
            DetailKind.SUN, "sunrise.fill",
            if (sun != null) "日出 / 日落" else "暂无站点坐标",
            if (sun != null) "${sun.first} / ${sun.second}" else "--",
        ),
        DetailItem(
            DetailKind.AQI, "leaf.fill",
            bundle.air?.let { "PM2.5 ${it.pm25?.toInt() ?: "--"}\u202Fµg/m³" } ?: "暂无数据",
            bundle.air?.usAqi?.let { "${it.toInt()} ${aqiLevelText(it)}" } ?: "--",
        ),
        DetailItem(
            DetailKind.CLOUD, "cloud.fill",
            cloudText(n.cloudCover),
            n.cloudCover?.let { "${it.toInt()}%" } ?: "--",
        ),
    )
}

fun windScaleText(speed: Double?): String = when {
    speed == null -> ""
    speed < 0.3 -> "无风"
    speed < 1.6 -> "软风"
    speed < 3.4 -> "轻风"
    speed < 5.5 -> "微风"
    speed < 8.0 -> "和风"
    speed < 10.8 -> "清风"
    speed < 13.9 -> "强风"
    else -> "大风"
}

fun visibilityText(km: Double?): String = when {
    km == null -> "暂无数据"
    km >= 20 -> "极佳"
    km >= 10 -> "良好"
    km >= 4 -> "一般"
    km >= 1 -> "较差"
    else -> "很差，注意出行"
}

fun cloudText(pct: Double?): String = when {
    pct == null -> "暂无数据"
    pct < 10 -> "晴空"
    pct < 40 -> "少云"
    pct < 70 -> "多云"
    pct < 90 -> "阴沉"
    else -> "满天云"
}


fun aqiLevelText(aqi: Double): String = when {
    aqi <= 50 -> "优"
    aqi <= 100 -> "良"
    aqi <= 150 -> "轻度污染"
    aqi <= 200 -> "中度污染"
    aqi <= 300 -> "重度污染"
    else -> "严重污染"
}
