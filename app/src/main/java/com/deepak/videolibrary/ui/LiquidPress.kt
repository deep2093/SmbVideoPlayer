package com.deepak.videolibrary.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * "Glass that gives under your finger" (Cinema Glass, owner 2026-12-15): a button sinks a little where it is pressed,
 * leans and stretches toward the finger as it moves, and springs back with a small bounce when let go. It only
 * watches the touch, never takes it, and everything that moves is read while drawing. [enabled] false: nothing.
 */
@Composable
internal fun Modifier.liquidPress(enabled: Boolean = true): Modifier {
    val sink = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    // Where the finger is, from the middle of the button: -1 to 1 each way.
    var lean by remember { mutableStateOf(Offset.Zero) }
    if (!enabled || (LocalLibraryTheme.current.studio != null && !LocalStudioMotion.current)) return this
    return this
        .pointerInput(Unit) {
            fun leanAt(at: Offset) = Offset(
                ((at.x / size.width.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1.4f, 1.4f),
                ((at.y / size.height.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1.4f, 1.4f),
            )
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                lean = leanAt(down.position)
                scope.launch { sink.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 700f)) }
                try {
                    while (true) {
                        // Looked at last, after everything else has had its say: once the page starts to scroll or
                        // the banner starts to turn with this finger, the button lets go.
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (change.isConsumed && change.positionChangeIgnoreConsumed() != Offset.Zero) break
                        lean = leanAt(change.position)
                    }
                } finally {
                    scope.launch { sink.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 380f)) }
                }
            }
        }
        .graphicsLayer {
            val held = sink.value
            if (held == 0f) return@graphicsLayer
            // Sinks by a twentieth, and gets a little longer along the way the finger pulls.
            scaleX = 1f - 0.05f * held + 0.035f * held * abs(lean.x)
            scaleY = 1f - 0.05f * held + 0.035f * held * abs(lean.y)
            translationX = lean.x * 3.dp.toPx() * held
            translationY = lean.y * 3.dp.toPx() * held
        }
}
