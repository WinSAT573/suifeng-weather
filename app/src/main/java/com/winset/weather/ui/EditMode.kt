package com.winset.weather.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Edit-mode drag state, rebuilt for performance (0.4.9).
 *
 * Rules that keep long-press editing from freezing the page:
 *  - Drag offsets are snapshot floats read ONLY inside graphicsLayer
 *    (draw phase), so a move event never recomposes anything.
 *  - Item sizes live in a plain HashMap, not snapshot state: layout
 *    callbacks writing them cannot invalidate composition.
 *  - No material/backdrop switch on entering edit mode (the old code
 *    flipped a CompositionLocal that recomposed every glass surface on
 *    the page at the exact moment of the long press).
 *  - No animateContentSize / AnimatedVisibility size animations in the
 *    grid; deletion is a layer-only fade+scale, then removal.
 */
@Stable
class ReorderDragState<K> {
    var draggingKey by mutableStateOf<K?>(null)
        private set
    var offsetX by mutableFloatStateOf(0f)
        private set
    var offsetY by mutableFloatStateOf(0f)
        private set

    /** Measured item sizes; plain map on purpose (see class doc). */
    val sizes = HashMap<K, IntSize>()

    private var settleJob: Job? = null

    fun begin(key: K) {
        settleJob?.cancel()
        draggingKey = key
        offsetX = 0f
        offsetY = 0f
    }

    fun dragBy(delta: Offset) {
        offsetX += delta.x
        offsetY += delta.y
    }

    /** Adjust the offset after a swap so the item stays under the finger. */
    fun compensate(dx: Float, dy: Float) {
        offsetX += dx
        offsetY += dy
    }

    /**
     * End (or cancel) the drag: spring the residual offset back to zero
     * in the layer, then clear. Always leaves a clean state, including
     * when the gesture is cancelled mid-flight.
     */
    fun end(scope: CoroutineScope) {
        val key = draggingKey ?: return
        draggingKey = null
        val fromX = offsetX
        val fromY = offsetY
        if (fromX == 0f && fromY == 0f) return
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(0f, 1f, animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f)) { t, _ ->
                // Only settle if no new drag of the same item started.
                if (draggingKey == null) {
                    offsetX = fromX * (1f - t)
                    offsetY = fromY * (1f - t)
                }
            }
            if (draggingKey == null) {
                offsetX = 0f
                offsetY = 0f
            }
        }
        @Suppress("UNUSED_EXPRESSION") key
    }

    fun reset() {
        settleJob?.cancel()
        draggingKey = null
        offsetX = 0f
        offsetY = 0f
    }
}

@Composable
fun <K> rememberReorderDragState(): ReorderDragState<K> = remember { ReorderDragState() }

/**
 * Long-press-then-drag with tap passthrough, built on the foundation
 * gesture primitives (awaitLongPressOrCancellation + drag) instead of a
 * hand-rolled timeout loop. Callbacks are always the latest via
 * rememberUpdatedState, so the pointerInput never restarts and never
 * captures stale edit state. Movement before the long press cancels
 * into scrolling; a quick release is a tap; cancel/end always reset.
 */
@Composable
fun Modifier.reorderDragGesture(
    key: Any,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
): Modifier {
    val tap by rememberUpdatedState(onTap)
    val longPressCb by rememberUpdatedState(onLongPress)
    val dragCb by rememberUpdatedState(onDrag)
    val dragEndCb by rememberUpdatedState(onDragEnd)
    return pointerInput(key) {
    awaitPointerEventScope {
        while (true) {
            val down = awaitFirstDown(requireUnconsumed = false)
            val longPress = awaitLongPressOrCancellation(down.id)
            if (longPress != null) {
                longPress.consume()
                longPressCb()
                try {
                    drag(longPress.id) { change ->
                        change.consume()
                        dragCb(change.position - change.previousPosition)
                    }
                } finally {
                    dragEndCb()
                }
            } else {
                // Null means up (tap), cancelled, or moved past slop
                // (scroll). The current event tells which: if the
                // pointer is already up it was a tap; if it is still
                // down and moving, the list owns it — wait for the up
                // silently so the next gesture starts clean.
                val change = currentEvent.changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) {
                    tap()
                } else {
                    waitForUpOrCancellation()
                }
            }
        }
    }
    }
}

/**
 * Layer-only delete animation: fade + slight shrink driven by an
 * Animatable read in graphicsLayer, then [onFinished] removes the item.
 * No layout animation, so neighbours never re-measure per frame.
 */
@Composable
fun Modifier.deleteFade(deleting: Boolean, onFinished: () -> Unit): Modifier {
    val progress = remember { Animatable(1f) }
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(deleting) {
        if (deleting) {
            progress.animateTo(0f, tween(190))
            finished()
        } else if (progress.value != 1f) {
            progress.snapTo(1f)
        }
    }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p
        val s = 0.92f + 0.08f * p
        scaleX = s
        scaleY = s
    }
}
