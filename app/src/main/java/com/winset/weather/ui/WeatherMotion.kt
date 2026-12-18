package com.winset.weather.ui

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntSize

/**
 * Spring parameters borrowed from mochi-compose's motion tokens
 * (MochiMotionTokens: response/damping pairs). We intentionally do not depend
 * on the mochi library itself: its theme + backdrop system would conflict with
 * Glasmio's, and Glasmio wins. stiffness = (2π / response)².
 */
object WeatherMotion {
    private fun token(response: Float, damping: Float): SpringSpec<Float> = spring(
        dampingRatio = damping,
        stiffness = (2 * Math.PI / response).let { (it * it).toFloat() },
        visibilityThreshold = 0.0005f,
    )

    /** Whole-page movement (push/pop). */
    val Page = token(0.42f, 1f)

    /** Panel / menu expansion. */
    val Present = token(0.42f, 0.86f)

    /** Control movement, selection indicators. */
    val Control = token(0.34f, 0.86f)

    /** Height changes, settling, card expansion. */
    val Settle = token(0.28f, 1f)

    /** Settle for size/height expansion (IntSize). */
    val SettleSize: SpringSpec<IntSize> = spring(
        dampingRatio = 1f,
        stiffness = (2 * Math.PI / 0.28).let { (it * it).toFloat() },
        visibilityThreshold = IntSize(1, 1),
    )

    /** Drag lift / swipe settle: same spring family, snappier response. */
    fun <T> Drag(): SpringSpec<T> = spring(
        dampingRatio = 0.86f,
        stiffness = (2 * Math.PI / 0.30).let { (it * it).toFloat() },
    )

    /** List placement while neighbours make room during a drag. */
    fun <T> Placement(): SpringSpec<T> = spring(
        dampingRatio = 0.92f,
        stiffness = (2 * Math.PI / 0.32).let { (it * it).toFloat() },
    )

    val Fade: TweenSpec<Float> = tween(150, easing = FastOutSlowInEasing)
    val FadeOut: TweenSpec<Float> = tween(120, easing = FastOutLinearInEasing)
}
