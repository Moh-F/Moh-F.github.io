package com.mohdev.store.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.mohdev.store.core.Settings

/** Width of the ring around the item the remote is on. */
val FocusRingWidth = 3.dp

/** The color of the ring (setting "focusColor", white by default). */
fun focusColor(): Color = Settings.color("focusColor")

/**
 * Makes the item the remote (D-pad) is on impossible to miss: a thick ring in [focusColor], a light fill and a
 * small zoom. Put it on the outside of a Button / TextButton / OutlinedButton (it reacts when anything inside has focus).
 * The space for the ring is always reserved, so nothing moves when focus changes.
 */
fun Modifier.focusRing(shape: Shape = RoundedCornerShape(14.dp)): Modifier = composed {
    var on by remember { mutableStateOf(false) }
    val ring = focusColor()
    val scale by animateFloatAsState(if (on) 1.06f else 1f, label = "focusScale")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .onFocusChanged { on = it.hasFocus }
        .border(FocusRingWidth, if (on) ring else Color.Transparent, shape)
        .padding(FocusRingWidth + 1.dp)
        .background(if (on) ring.copy(alpha = 0.22f) else Color.Transparent, shape)
}

/** Tap target for touch screens that the remote skips (no invisible focus stops). */
fun Modifier.tapOnly(enabled: Boolean = true, onTap: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(onTap) { detectTapGestures { onTap() } }
