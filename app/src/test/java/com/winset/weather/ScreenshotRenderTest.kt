package com.winset.weather

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.github.takahirom.roborazzi.captureRoboImage
import com.winset.weather.data.CmaApi
import com.winset.weather.data.SojsonApi
import com.winset.weather.data.Station
import com.winset.weather.data.WeatherBundle
import com.winset.weather.ui.CitiesPage
import com.winset.weather.ui.HomeCallbacks
import com.winset.weather.ui.HomeScreen
import com.winset.weather.ui.LocalGlassBackdropEnabled
import com.winset.weather.ui.WeatherIconResolver
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.GlasmioIconProvider
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the README screenshots on the JVM with Roborazzi: the real Compose
 * UI fed with real weather data captured from the CMA + sojson endpoints on
 * 2026-12-18 evening (JSON fixtures in src/test/resources/screenshots/),
 * for 上海 / 北京 / 广州 / 深圳.
 *
 * Run:
 *   SCREENSHOT_OUT=/tmp/shots FONT_DIR=/tmp/fonts \
 *     ./gradlew :app:testDebugUnitTest --tests "*ScreenshotRenderTest*"
 *
 * FONT_DIR must contain NotoSansCJKsc-{Thin,Light,Regular,Medium,Bold}.otf
 * (from github.com/notofonts/noto-cjk) because Robolectric's bundled fonts
 * have no CJK glyphs; without it the tests are skipped. The font files are
 * rendering-only tooling and are not committed.
 *
 * The Beijing clear-sky shot shifts the station timezone so the clear
 * scene renders in daylight; the data itself is the real 2026-12-18
 * evening observation/forecast. Other shots render at the captured
 * evening time. Glasmio's liquid-glass AGSL cannot compile under
 * Robolectric's Skia, so RuntimeShader/RenderEffect are shadowed to
 * no-ops, and backdrop sampling is disabled outright (it renders as
 * split-tone buttons and rectangular card patches): cards/buttons use
 * uniform translucent glass with a specular rim instead.
 */
/**
 * Glasmio's liquid-glass AGSL does not compile under Robolectric's Skia
 * ("cannot swizzle value of type 'shader'"), which crashes the menu shader
 * prewarm. Degrade RuntimeShader to a no-op for screenshot rendering; the
 * glass cards still draw their backdrop blur, only the liquid refraction
 * shader is absent.
 */
@org.robolectric.annotation.Implements(android.graphics.RuntimeShader::class)
class ShadowRuntimeShaderNoOp {
    @org.robolectric.annotation.Implementation
    fun __constructor__(shader: String) {}
    @org.robolectric.annotation.Implementation
    fun setFloatUniform(name: String, value: Float) {}
    @org.robolectric.annotation.Implementation
    fun setFloatUniform(name: String, v1: Float, v2: Float) {}
    @org.robolectric.annotation.Implementation
    fun setFloatUniform(name: String, v1: Float, v2: Float, v3: Float) {}
    @org.robolectric.annotation.Implementation
    fun setFloatUniform(name: String, v1: Float, v2: Float, v3: Float, v4: Float) {}
    @org.robolectric.annotation.Implementation
    fun setFloatUniform(name: String, values: FloatArray) {}
    @org.robolectric.annotation.Implementation
    fun setIntUniform(name: String, value: Int) {}
    @org.robolectric.annotation.Implementation
    fun setIntUniform(name: String, v1: Int, v2: Int) {}
    @org.robolectric.annotation.Implementation
    fun setIntUniform(name: String, v1: Int, v2: Int, v3: Int) {}
    @org.robolectric.annotation.Implementation
    fun setIntUniform(name: String, v1: Int, v2: Int, v3: Int, v4: Int) {}
    @org.robolectric.annotation.Implementation
    fun setIntUniform(name: String, values: IntArray) {}
    @org.robolectric.annotation.Implementation
    fun setColorUniform(name: String, color: Int) {}
    @org.robolectric.annotation.Implementation
    fun setColorUniform(name: String, color: Long) {}
    @org.robolectric.annotation.Implementation
    fun setColorUniform(name: String, color: android.graphics.Color) {}
    @org.robolectric.annotation.Implementation
    fun setInputShader(name: String, shader: android.graphics.Shader) {}
    @org.robolectric.annotation.Implementation
    fun setInputBuffer(name: String, shader: android.graphics.BitmapShader) {}
    @org.robolectric.annotation.Implementation
    fun setInputColorFilter(name: String, filter: android.graphics.ColorFilter) {}
    @org.robolectric.annotation.Implementation
    fun setWorkingColorSpace(colorSpace: android.graphics.ColorSpace?) {}
}

/**
 * Robolectric's native runtime has no JNI binding for
 * RenderEffect.createRuntimeShaderEffect (Glasmio liquid glass); degrade
 * it to a no-op offset effect so the rest of the UI still draws.
 */
@org.robolectric.annotation.Implements(android.graphics.RenderEffect::class)
class ShadowRenderEffectNoShader {
    companion object {
        @org.robolectric.annotation.Implementation
        @JvmStatic
        fun createRuntimeShaderEffect(
            shader: android.graphics.RuntimeShader,
            uniformName: String,
        ): android.graphics.RenderEffect =
            android.graphics.RenderEffect.createOffsetEffect(0f, 0f)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi",
    shadows = [ShadowRuntimeShaderNoOp::class, ShadowRenderEffectNoShader::class],
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotRenderTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val outDir: File =
        File(System.getenv("SCREENSHOT_OUT") ?: "build/screenshots").apply { mkdirs() }
    private val fontDir: File? = System.getenv("FONT_DIR")?.let { File(it) }

    private fun fontFamily(): FontFamily {
        val dir = fontDir
        assumeTrue("FONT_DIR not set / missing CJK fonts", dir != null &&
            File(dir, "NotoSansCJKsc-Regular.otf").exists())
        fun f(name: String, weight: FontWeight) = Font(File(dir, name), weight)
        return FontFamily(
            f("NotoSansCJKsc-Thin.otf", FontWeight.Thin),
            f("NotoSansCJKsc-Light.otf", FontWeight.Light),
            f("NotoSansCJKsc-Regular.otf", FontWeight.Normal),
            f("NotoSansCJKsc-Medium.otf", FontWeight.Medium),
            // No Demibold in the notofonts repo; Medium stands in for SemiBold.
            f("NotoSansCJKsc-Medium.otf", FontWeight.SemiBold),
            f("NotoSansCJKsc-Bold.otf", FontWeight.Bold),
        )
    }

    private fun fixture(name: String): JSONObject {
        val stream = javaClass.classLoader!!.getResourceAsStream("screenshots/$name")
            ?: error("missing fixture $name")
        return JSONObject(stream.bufferedReader(Charsets.UTF_8).readText())
    }

    /** Same mixed-mode assembly as the app: CMA main + sojson AQI/days 8-15. */
    private fun bundle(city: String, station: Station): WeatherBundle {
        val cma = CmaApi.parseBundle(
            station, fixture("$city-view.json"), fixture("$city-hourly.json"),
        )
        val supplement = SojsonApi.parse(fixture("$city-sojson.json"))
        var bundle = cma
        if (supplement.air != null) bundle = bundle.copy(air = supplement.air)
        if (!bundle.forecastStale && bundle.daily.size == 7 &&
            supplement.extendedDaily.isNotEmpty()
        ) {
            bundle = bundle.copy(daily = bundle.daily + supplement.extendedDaily)
        }
        return bundle
    }

    private val shanghai get() = bundle("shanghai", Station("58367", "上海", "上海", "上海"))
    private val beijing get() = bundle("beijing", Station("54511", "北京", "北京", "北京"))
    private val guangzhou get() = bundle("guangzhou", Station("59287", "广州", "广东", "广州"))
    private val shenzhen get() = bundle("shenzhen", Station("59493", "深圳", "广东", "深圳"))
    private val chengdu get() = bundle("chengdu", Station("S1003", "成都", "四川", "成都"))
    private val wuhan get() = bundle("wuhan", Station("57494", "武汉", "湖北", "武汉"))
    private val xian get() = bundle("xian", Station("V8870", "西安", "陕西", "西安"))
    private val hangzhou get() = bundle("hangzhou", Station("58457", "杭州", "浙江", "杭州"))

    @Composable
    private fun Shot(content: @Composable () -> Unit) {
        GlasmioTheme(isDark = true) {
            GlasmioIconProvider(resolver = WeatherIconResolver) {
                CompositionLocalProvider(
                    LocalTextStyle provides TextStyle(fontFamily = fontFamily()),
                    // Robolectric's Skia mis-samples the glass backdrop
                    // (split-tone round buttons, rectangular patches on
                    // cards). Screenshots use the uniform translucent
                    // glass path; the real app keeps Liquid Glass.
                    LocalGlassBackdropEnabled provides false,
                ) { content() }
            }
        }
    }

    /** Real-phone status/navigation insets, marked visible. */
    private fun applyInsets() {
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(
            composeRule.activity.window, false,
        )
        val decor = composeRule.activity.window.decorView
        val insets = androidx.core.view.WindowInsetsCompat.Builder()
            .setInsets(
                androidx.core.view.WindowInsetsCompat.Type.statusBars(),
                androidx.core.graphics.Insets.of(0, 99, 0, 0),
            )
            .setInsets(
                androidx.core.view.WindowInsetsCompat.Type.navigationBars(),
                androidx.core.graphics.Insets.of(0, 0, 0, 72),
            )
            .setVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars(), true)
            .setVisible(androidx.core.view.WindowInsetsCompat.Type.navigationBars(), true)
            .build()
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(decor, insets)
        fun dispatchAll(view: android.view.View) {
            androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view, insets)
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) dispatchAll(view.getChildAt(i))
            }
        }
        dispatchAll(decor)
    }

    private fun home(bundle: WeatherBundle) {
        applyInsets()
        // Infinite particle/sky animations: never let the test clock
        // auto-advance (setContent would wait for idle forever).
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Shot {
                HomeScreen(
                    bundle = bundle,
                    fahrenheit = false,
                    refreshing = false,
                    loadError = null,
                    warningDetails = emptyMap(),
                    callbacks = HomeCallbacks(
                        onOpenCities = {}, onOpenSettings = {}, onOpenDetail = {},
                        onRefresh = {}, onLoadWarning = {},
                    ),
                )
            }
        }
    }

    /** Let particles/animations settle, then capture the root. */
    private fun capture(name: String, settleMs: Long = 3_000) {
        applyInsets()
        var elapsed = 0L
        while (elapsed < settleMs) {
            composeRule.mainClock.advanceTimeBy(16)
            elapsed += 16
        }
        val file = File(outDir, name)
        composeRule.onRoot().captureRoboImage(file)
        println("captured ${file.absolutePath} (${file.length()} bytes)")
    }

    @Test
    fun beijingClearDayHome() {
        // Data captured on a winter evening; render the clear scene in
        // daylight by shifting the station timezone (19:xx CST -> late
        // morning GMT). Robolectric cannot move System.currentTimeMillis
        // under the paused looper, and the sky/advice logic keys off
        // station.tz, so this is the honest equivalent of a clock shift:
        // every number on screen is the real captured Beijing data.
        val bundle = beijing.let {
            it.copy(station = it.station.copy(lat = null, lon = null, tz = "Asia/Shanghai"))
        }
        home(bundle)
        capture("home-beijing-clear.png", settleMs = 4_000)
    }

    /** Render captured evening data in daylight (see Beijing note). */
    private fun daylight(bundle: WeatherBundle): WeatherBundle =
        bundle.copy(station = bundle.station.copy(lat = null, lon = null, tz = "Asia/Shanghai"))

    @Test
    fun shanghaiRainHome() {
        // Captured 2026-12-19 morning CST; Tokyo tz renders it in daylight
        // (London would be night). Numbers are the real captured data.
        home(shanghai.copy(
            station = shanghai.station.copy(lat = null, lon = null, tz = "Asia/Shanghai"),
        ))
        capture("home-shanghai-rain.png", settleMs = 4_000)
    }

    @Test
    fun guangzhouRainWarningHome() {
        home(daylight(guangzhou))
        capture("home-guangzhou-rain.png", settleMs = 4_000)
    }

    @Test
    fun citiesPage() {
        val bundles = listOf(shanghai, beijing, guangzhou, shenzhen, chengdu, hangzhou, wuhan, xian)
        val cities = bundles.map { it.station }
        val byId = bundles.associateBy { it.station.id }
        composeRule.mainClock.autoAdvance = false
        applyInsets()
        composeRule.setContent {
            Shot {
                CitiesPage(
                    sky = bundles[0].skyKind,
                    bundle = bundles[0],
                    cities = cities,
                    currentId = cities[0].id,
                    locatedId = cities[0].id,
                    bundleFor = { byId[it] },
                    fahrenheit = false,
                    onBack = {}, onSelect = {}, onPreview = {},
                    onDelete = {}, onReorder = {},
                )
            }
        }
        capture("city-management.png", settleMs = 1_500)
    }
}
