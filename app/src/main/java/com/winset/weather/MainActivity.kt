package com.winset.weather

import android.Manifest
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.GlanceAppWidgetManager
import com.winset.weather.data.CmaApi
import com.winset.weather.data.DataSourceMode
import com.winset.weather.data.Station
import com.winset.weather.data.Store
import com.winset.weather.data.WeatherBundle
import com.winset.weather.ui.CitiesPage
import com.winset.weather.ui.DetailKind
import com.winset.weather.ui.HomeCallbacks
import com.winset.weather.ui.HomeScreen
import com.winset.weather.ui.decodeCards
import com.winset.weather.ui.decodeTiles
import com.winset.weather.ui.encodeCards
import com.winset.weather.ui.encodeTiles
import com.winset.weather.ui.MetricDetailPage
import com.winset.weather.ui.SettingsPage
import com.winset.weather.widget.WeatherWidget
import com.winset.weather.work.CareWorker
import com.winset.weather.work.WarningWorker
import com.winset.weather.ui.WeatherIconResolver
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.GlasmioIconProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

sealed interface Route {
    data object Home : Route
    data object Cities : Route
    data object Settings : Route
    data class Detail(val kind: DetailKind) : Route
    data class Preview(val station: Station) : Route
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Deep blue-grey window backdrop (matches theme windowBackground and
        // splash) so the widget-open transition never exposes white.
        window.setBackgroundDrawableResource(R.drawable.window_background)
        window.decorView.setBackgroundResource(R.drawable.window_background)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.value.toInt()),
            navigationBarStyle = SystemBarStyle.dark(Color.Transparent.value.toInt()),
        )
        val store = Store(this)
        if (store.warningNotify) WarningWorker.schedule(this)
        if (store.careNotify) CareWorker.schedule(this)
        setContent {
            // Sky palettes are always dark enough for white text; dark theme throughout.
            GlasmioTheme(isDark = true) {
                // Custom thin-line icon set: SfIcon renders our vectors and
                // never loads the bundled SFCompose catalog (excluded from APK).
                GlasmioIconProvider(resolver = WeatherIconResolver) {
                    WeatherApp(store)
                }
            }
        }
    }
}

@Composable
private fun WeatherApp(store: Store) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var locatedId by remember { mutableStateOf(store.locatedStationId) }
    var cities by remember {
        mutableStateOf(
            store.savedCities().let { saved ->
                // Located city is always pinned first.
                val pinned = saved.firstOrNull { it.id == store.locatedStationId }
                if (pinned != null) listOf(pinned) + saved.filter { it.id != pinned.id } else saved
            }
        )
    }
    var current by remember {
        mutableStateOf(
            cities.firstOrNull { it.id == store.currentStationId } ?: cities.first()
        )
    }
    var bundle by remember { mutableStateOf(store.readCache(current.id)) }
    // Pull indicator state: ONLY a user-initiated pull sets this. Silent
    // auto-refresh (enter / city switch / timer / resume) never does, so
    // switching cities no longer bounces the page down.
    var pullRefreshing by remember { mutableStateOf(false) }
    var refreshInFlightFor by remember { mutableStateOf<String?>(null) }
    var lastRefreshStartedAt by remember { mutableStateOf(0L) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var fahrenheit by remember { mutableStateOf(store.useFahrenheit) }
    remember { com.winset.weather.ui.WeatherPreview.mode = store.weatherPreviewMode; true }
    var autoLocate by remember { mutableStateOf(store.autoLocate) }
    var warningNotify by remember { mutableStateOf(store.warningNotify) }
    var careNotify by remember { mutableStateOf(store.careNotify) }
    var dataSourceMode by remember { mutableStateOf(store.dataSourceMode) }
    var warningDetails by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var tileLayout by remember { mutableStateOf(decodeTiles(store.tileLayout)) }
    var cardLayout by remember { mutableStateOf(decodeCards(store.cardLayout)) }
    val backStack = remember { mutableStateListOf<Route>(Route.Home) }
    // Hoisted so returning from a detail page restores the home scroll position
    // instead of forcing back to the top (AnimatedContent disposes Home).
    val homeListState = remember { LazyListState() }
    val homeListStates = remember { mutableMapOf<String, LazyListState>() }
    var previewBundle by remember { mutableStateOf<WeatherBundle?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var previewDetail by remember { mutableStateOf<DetailKind?>(null) }

    fun fetchPreview(station: Station) {
        scope.launch {
            runCatching {
                if (station.source == "om") com.winset.weather.data.OpenMeteoApi.fetchBundle(station)
                else CmaApi.fetchBundle(station, dataSourceMode)
            }.onSuccess { fresh ->
                store.writeCache(fresh)
                previewBundle = fresh
                previewError = null
            }.onFailure {
                if (previewBundle == null) previewError = "无法获取该城市天气，请检查网络后重试"
            }
        }
    }

    fun openPreview(station: Station) {
        previewBundle = store.readCache(station.id)
        previewError = null
        previewDetail = null
        backStack.add(Route.Preview(station))
        fetchPreview(station)
    }

    // Warm the cache for the top search results while the user is still
    // looking at the list, so tapping one opens the preview instantly.
    val prefetching = remember { mutableSetOf<String>() }
    fun prefetch(station: Station) {
        if (store.readCache(station.id) != null) return
        if (!prefetching.add(station.id)) return
        scope.launch {
            runCatching {
                if (station.source == "om") com.winset.weather.data.OpenMeteoApi.fetchBundle(station)
                else CmaApi.fetchBundle(station, dataSourceMode)
            }.onSuccess { store.writeCache(it) }
            prefetching.remove(station.id)
        }
    }

    /**
     * Fetch fresh data. [silent] auto-refreshes (enter / city switch / timer /
     * resume) never surface an error card over existing data; only a manual
     * menu refresh reports failure, and a cold start with no cache always does.
     */
    fun refresh(station: Station = current, silent: Boolean = false, fromPull: Boolean = false) {
        if (fromPull) pullRefreshing = true
        if (refreshInFlightFor == station.id) return // in-flight fetch clears pullRefreshing on completion
        refreshInFlightFor = station.id
        lastRefreshStartedAt = System.currentTimeMillis()
        scope.launch {
            runCatching { if (station.source == "om") com.winset.weather.data.OpenMeteoApi.fetchBundle(station) else CmaApi.fetchBundle(station, dataSourceMode) }
                .onSuccess { fresh ->
                    store.writeCache(fresh)
                    if (station.id == current.id) {
                        bundle = fresh
                        loadError = null
                    }
                    // Keep resolved station info (province/coords) in saved list.
                    cities = cities.map { if (it.id == fresh.station.id) fresh.station.copy(note = it.note) else it }
                    store.saveCities(cities)
                    runCatching {
                        GlanceAppWidgetManager(context)
                            .getGlanceIds(WeatherWidget::class.java)
                            .forEach { WeatherWidget().update(context, it) }
                    }
                }
                .onFailure {
                    if (station.id == current.id) {
                        loadError = when {
                            bundle == null -> "无法获取天气，请检查网络后重试"
                            silent -> loadError // keep showing cached data quietly
                            else -> "刷新失败，显示的是上次数据"
                        }
                    }
                }
            if (refreshInFlightFor == station.id) refreshInFlightFor = null
            pullRefreshing = false
        }
    }

    fun selectCity(station: Station, manual: Boolean) {
        pullRefreshing = false // a pull on the previous city must not bounce this page
        // Switching cities always lands at the top of the new city's page.
        // (Returning from a detail page does not go through here, so its
        // scroll position is still restored.)
        scope.launch { homeListStates[station.id]?.scrollToItem(0) }
        current = station
        store.currentStationId = station.id
        if (manual) store.manualCityChosen = true
        bundle = store.readCache(station.id)
        loadError = null
        refresh(station, silent = true)
    }

    /** Auto-located city: pinned first, locked (no delete/move), persisted. */
    fun onLocated(station: Station) {
        locatedId = station.id
        store.locatedStationId = station.id
        val oldNote = cities.firstOrNull { it.id == station.id }?.note ?: station.note
        cities = listOf(station.copy(note = oldNote)) + cities.filter { it.id != station.id }
        store.saveCities(cities)
        selectCity(station, manual = false)
    }

    // Cache-first: show snapshot instantly, refresh silently behind it.
    LaunchedEffect(Unit) { refresh(silent = true) }

    // Timed silent refresh while the app stays open (weather data cadence).
    LaunchedEffect(current.id) {
        while (true) {
            kotlinx.coroutines.delay(15 * 60_000L)
            refresh(current, silent = true)
        }
    }

    // Returning to the foreground with stale data refreshes silently too
    // (throttled so the initial resume doesn't double-fetch).
    val lifecycleOwner = context as? ComponentActivity
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val nowMs = System.currentTimeMillis()
                val stale = bundle == null || nowMs - (bundle?.fetchedAtMs ?: 0L) > 10 * 60_000L
                if (stale && nowMs - lastRefreshStartedAt > 60_000L) {
                    refresh(current, silent = true)
                }
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    // Auto-location: only when enabled and the user hasn't manually chosen a city.
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            scope.launch { locateAndSwitch(context, store) { onLocated(it) } }
        }
    }
    LaunchedEffect(Unit) {
        if (store.autoLocate && !store.manualCityChosen) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                locateAndSwitch(context, store) { onLocated(it) }
            } else {
                locationLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.ACCESS_FINE_LOCATION,
                    )
                )
            }
        }
    }

    // Notification permission for warning alerts (Android 13+).
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && (store.warningNotify || store.careNotify) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    BackHandler(enabled = backStack.size > 1) {
        backStack.removeAt(backStack.lastIndex)
    }

    val callbacks = HomeCallbacks(
        onOpenCities = { backStack.add(Route.Cities) },
        onOpenSettings = { backStack.add(Route.Settings) },
        onOpenDetail = { backStack.add(Route.Detail(it)) },
        onRefresh = { refresh() },
        onPullRefresh = { refresh(fromPull = true) },
        onLoadWarning = { id ->
            scope.launch {
                CmaApi.fetchWarningDetail(id)?.let { text ->
                    warningDetails = warningDetails + (id to text)
                } ?: run {
                    warningDetails = warningDetails + (id to "预警全文加载失败，请稍后重试")
                }
            }
        },
        onTileLayoutChange = { tiles ->
            tileLayout = tiles
            store.tileLayout = encodeTiles(tiles)
        },
        onCardLayoutChange = { cards ->
            cardLayout = cards
            store.cardLayout = encodeCards(cards)
        },
    )

    // ---- Navigation, rebuilt (0.4.9) ----
    // Home stays composed underneath; secondary pages are a single
    // opaque overlay sliding in/out over it. The old AnimatedContent
    // composed BOTH pages (each with its own glass backdrop sampling)
    // for the whole transition, which ghosted text and dropped frames
    // on return. Now only the overlay moves, in the draw layer; the
    // page beneath parallaxes a quarter width. No crossfade, no scale.
    var overlayStack by remember { mutableStateOf<List<Route>>(emptyList()) }
    val navProgress = remember { androidx.compose.animation.core.Animatable(1f) }
    var navWidthPx by remember { mutableStateOf(0) }
    LaunchedEffect(backStack.toList()) {
        val target = backStack.drop(1)
        when {
            target == overlayStack -> Unit
            target.size > overlayStack.size -> {
                overlayStack = target
                navProgress.snapTo(0f)
                navProgress.animateTo(
                    1f,
                    androidx.compose.animation.core.tween(
                        320,
                        easing = androidx.compose.animation.core.FastOutSlowInEasing,
                    ),
                )
            }
            target.size < overlayStack.size -> {
                navProgress.animateTo(
                    0f,
                    androidx.compose.animation.core.tween(
                        280,
                        easing = androidx.compose.animation.core.FastOutSlowInEasing,
                    ),
                )
                overlayStack = target
                navProgress.snapTo(1f)
            }
            else -> overlayStack = target
        }
    }

    @Composable
    fun RouteContent(route: Route) {
        when (route) {
            Route.Cities -> CitiesPage(
                sky = bundle?.skyKind ?: com.winset.weather.data.SkyKind.CLOUDY,
                bundle = bundle,
                cities = cities,
                currentId = current.id,
                locatedId = locatedId,
                bundleFor = { store.readCache(it) },
                fahrenheit = fahrenheit,
                onBack = { backStack.removeAt(backStack.lastIndex) },
                onSelect = { station ->
                    selectCity(station, manual = true)
                    backStack.removeAt(backStack.lastIndex)
                },
                onPreview = { station -> openPreview(station) },
                onPrefetch = { station -> prefetch(station) },
                onDelete = { station ->
                    if (station.id == locatedId) return@CitiesPage
                    cities = cities.filter { it.id != station.id }
                    store.saveCities(cities)
                    if (current.id == station.id && cities.isNotEmpty()) {
                        selectCity(cities.first(), manual = true)
                    }
                },
                onReorder = { ordered ->
                    // Drag commits once on release; located city stays first.
                    val pinned = ordered.firstOrNull { it.id == locatedId }
                    cities = if (pinned != null) {
                        listOf(pinned) + ordered.filter { it.id != pinned.id }
                    } else ordered
                    store.saveCities(cities)
                },
                onNoteChange = { station, note ->
                    cities = cities.map { if (it.id == station.id) it.copy(note = note) else it }
                    store.saveCities(cities)
                    if (current.id == station.id) current = current.copy(note = note)
                },
            )
            Route.Settings -> SettingsPage(
                sky = bundle?.skyKind ?: com.winset.weather.data.SkyKind.CLOUDY,
                bundle = bundle,
                fahrenheit = fahrenheit,
                autoLocate = autoLocate,
                warningNotify = warningNotify,
                careNotify = careNotify,
                dataSourceMode = dataSourceMode,
                onBack = { backStack.removeAt(backStack.lastIndex) },
                onRainPreviewChange = { store.weatherPreviewMode = it },
                onDataSourceModeChange = {
                    dataSourceMode = it
                    store.dataSourceMode = it
                    refresh()
                },
                onFahrenheitChange = {
                    fahrenheit = it
                    store.useFahrenheit = it
                },
                onAutoLocateChange = {
                    autoLocate = it
                    store.autoLocate = it
                    if (it) {
                        store.manualCityChosen = false
                        scope.launch {
                            locateAndSwitch(context, store) { s -> onLocated(s) }
                        }
                    }
                },
                onWarningNotifyChange = {
                    warningNotify = it
                    store.warningNotify = it
                    if (it) {
                        WarningWorker.schedule(context)
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(
                                context, Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    } else {
                        WarningWorker.cancel(context)
                    }
                },
                onCareNotifyChange = {
                    careNotify = it
                    store.careNotify = it
                    if (it) {
                        CareWorker.schedule(context)
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(
                                context, Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    } else {
                        CareWorker.cancel(context)
                    }
                },
            )
            is Route.Preview -> {
                val station = route.station
                val alreadyAdded = cities.any { it.id == station.id }
                val previewCallbacks = HomeCallbacks(
                    onOpenCities = { backStack.removeAt(backStack.lastIndex) },
                    onOpenSettings = {},
                    onOpenDetail = { previewDetail = it },
                    onRefresh = { fetchPreview(station) },
                    onLoadWarning = callbacks.onLoadWarning,
                    onTileLayoutChange = callbacks.onTileLayoutChange,
                    onCardLayoutChange = callbacks.onCardLayoutChange,
                )
                Box(Modifier.fillMaxSize()) {
                    HomeScreen(
                        bundle = previewBundle,
                        fahrenheit = fahrenheit,
                        refreshing = false,
                        loadError = previewError,
                        warningDetails = warningDetails,
                        callbacks = previewCallbacks,
                        tileLayout = tileLayout,
                        cardLayout = cardLayout,
                        listState = remember(station.id) { LazyListState() },
                        placeholderStation = station,
                    )
                    Row(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(24.dp))
                                .background(Color.White.copy(alpha = 0.16f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { backStack.removeAt(backStack.lastIndex) }
                                .padding(vertical = 15.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("返回", color = Color.White, fontSize = 16.sp)
                        }
                        Box(
                            Modifier.weight(1.6f)
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    if (alreadyAdded) Color.White.copy(alpha = 0.28f)
                                    else Color(0xFF2E7CD6)
                                )
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    enabled = !alreadyAdded,
                                ) {
                                    if (cities.none { it.id == station.id }) {
                                        cities = cities + station
                                        store.saveCities(cities)
                                    }
                                    selectCity(station, manual = true)
                                    backStack.clear()
                                    backStack.add(Route.Home)
                                }
                                .padding(vertical = 15.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (alreadyAdded) "已添加" else "添加城市",
                                color = Color.White, fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    val detailKind = previewDetail
                    val pb = previewBundle
                    AnimatedVisibility(
                        visible = detailKind != null && pb != null,
                        // Opaque page, full-width slide, no fade: fading
                        // through the preview underneath ghosts the text.
                        enter = slideInHorizontally(
                            androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                        ) { it },
                        exit = slideOutHorizontally(
                            androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                        ) { it },
                    ) {
                        if (detailKind != null && pb != null) {
                            BackHandler { previewDetail = null }
                            MetricDetailPage(
                                bundle = pb,
                                kind = detailKind,
                                fahrenheit = fahrenheit,
                                onBack = { previewDetail = null },
                            )
                        }
                    }
                }
            }
            is Route.Detail -> {
                val b = bundle
                if (b != null) {
                    MetricDetailPage(
                        bundle = b,
                        kind = route.kind,
                        fahrenheit = fahrenheit,
                        onBack = { backStack.removeAt(backStack.lastIndex) },
                    )
                }
            }
            else -> Unit
        }
    }

    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { navWidthPx = it.width }
    ) {
        // Home (always composed; parallax under the overlay).
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                translationX = when {
                    overlayStack.isEmpty() -> 0f
                    overlayStack.size > 1 -> -navWidthPx / 4f
                    else -> -navProgress.value * navWidthPx / 4f
                }
            }
        ) {
                // Swipe left/right to switch cities (horizontal pager; the
                // vertical list inside each page keeps its own scrolling).
                val pagerState = rememberPagerState(
                    initialPage = cities.indexOfFirst { it.id == current.id }.coerceAtLeast(0),
                ) { cities.size }
                LaunchedEffect(pagerState.settledPage) {
                    cities.getOrNull(pagerState.settledPage)?.let { station ->
                        if (station.id != current.id) selectCity(station, manual = true)
                    }
                }
                LaunchedEffect(current.id, cities) {
                    val idx = cities.indexOfFirst { it.id == current.id }
                    if (idx >= 0 && pagerState.currentPage != idx && !pagerState.isScrollInProgress) {
                        pagerState.scrollToPage(idx)
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                        val station = cities.getOrNull(page)
                        if (station != null) {
                            val pageBundle = if (station.id == current.id) bundle
                                else remember(station.id, bundle?.fetchedAtMs) {
                                    store.readCache(station.id)
                                }
                            HomeScreen(
                                bundle = pageBundle,
                                fahrenheit = fahrenheit,
                                refreshing = pullRefreshing && station.id == current.id,
                                loadError = if (station.id == current.id) loadError else null,
                                warningDetails = warningDetails,
                                callbacks = callbacks,
                                tileLayout = tileLayout,
                        cardLayout = cardLayout,
                                listState = homeListStates.getOrPut(station.id) { LazyListState() },
                                placeholderStation = station,
                            )
                        }
                    }
                    if (cities.size > 1) {
                        Row(
                            Modifier.align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            cities.forEachIndexed { i, station ->
                                val active = i == pagerState.currentPage
                                Box(
                                    Modifier
                                        .size(if (active) 8.dp else 6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Color.White.copy(alpha = if (active) 0.95f else 0.38f)
                                        )
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) {
                                            scope.launch { pagerState.animateScrollToPage(i) }
                                        }
                                )
                            }
                        }
                    }
                }
        }
        // Beneath-top page (e.g. Cities under Preview), static.
        if (overlayStack.size >= 2) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    translationX = -navProgress.value * navWidthPx / 4f
                }
            ) { RouteContent(overlayStack[overlayStack.lastIndex - 1]) }
        }
        // Top page slides in from / out to the right, fully opaque.
        overlayStack.lastOrNull()?.let { top ->
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    translationX = (1f - navProgress.value) * navWidthPx
                    shadowElevation = 0f
                }
            ) { RouteContent(top) }
        }
    }
}
/**
 * Locate -> reverse-geocode city name -> CMA station search -> nearest match.
 * Any failure is silent: the app stays on the previous/default city.
 */
private suspend fun locateAndSwitch(
    context: android.content.Context,
    store: Store,
    onStation: (Station) -> Unit,
) {
    if (store.manualCityChosen || !store.autoLocate) return
    val location = withTimeoutOrNull(8_000) { currentLocation(context) } ?: return
    val cityName = withContext(Dispatchers.IO) {
        runCatching {
            @Suppress("DEPRECATION")
            Geocoder(context, Locale.CHINA)
                .getFromLocation(location.latitude, location.longitude, 1)
                ?.firstOrNull()
                ?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
                ?.removeSuffix("市")
        }.getOrNull()
    } ?: return
    val stations = runCatching { com.winset.weather.data.CitySearch.search(cityName) }.getOrNull().orEmpty()
    val match = stations.firstOrNull { it.name == cityName || it.name == cityName + "市" }
        ?: stations.firstOrNull()
        ?: return
    onStation(match)
}

private suspend fun currentLocation(context: android.content.Context): Location? {
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val providers = listOf(
        LocationManager.NETWORK_PROVIDER,
        LocationManager.GPS_PROVIDER,
        LocationManager.PASSIVE_PROVIDER,
    ).filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
    for (provider in providers) {
        val last = runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        if (last != null && System.currentTimeMillis() - last.time < 30 * 60_000L) return last
    }
    val provider = providers.firstOrNull() ?: return null
    return suspendCancellableCoroutine { cont ->
        val listener = object : android.location.LocationListener {
            override fun onLocationChanged(location: Location) {
                manager.removeUpdates(this)
                if (cont.isActive) cont.resume(location)
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {
                if (cont.isActive) cont.resume(null)
            }
        }
        runCatching {
            manager.requestLocationUpdates(provider, 0L, 0f, listener, android.os.Looper.getMainLooper())
        }.onFailure { if (cont.isActive) cont.resume(null) }
        cont.invokeOnCancellation { manager.removeUpdates(listener) }
    }
}
