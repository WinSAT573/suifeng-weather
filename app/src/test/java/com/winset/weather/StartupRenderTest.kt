package com.winset.weather

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.winset.weather.data.HourForecast
import com.winset.weather.ui.HourlyStrip
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression test for the 0.1.5 launch crash: hourly labels repeat every
 * 24h (two "08时" in a 16-item 3-hourly strip) and cached bundles from
 * older versions may have null epochMs, so lazy-list keys must never be
 * derived from the label alone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class StartupRenderTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun hourlyStripWithRepeatingLabelsAndNullEpochDoesNotCrash() {
        val labels = listOf("02时", "05时", "08时", "11时", "14时", "17时", "20时", "23时")
        val hours = (0 until 16).map { i ->
            HourForecast(
                timeLabel = labels[i % labels.size],
                epochMs = null,
                temp = 4.0,
                condition = "小雨",
                conditionCode = null,
                precipMm = 1.0,
                precipProb = null,
                windSpeed = 1.0,
                humidity = 80.0,
            )
        }
        composeRule.setContent {
            HourlyStrip(hours, fahrenheit = false, modifier = Modifier)
        }
        composeRule.waitForIdle()
    }
}
