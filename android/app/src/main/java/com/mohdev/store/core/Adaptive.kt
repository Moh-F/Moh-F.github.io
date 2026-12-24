// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
// Dependency-free adaptive tokens for Jetpack Compose: window size classes + design tokens (see .claude/skills/app-standards/references/09-responsive-adaptive.md).
package com.mohdev.store.core

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class WidthClass { Compact, Medium, Expanded, Large, ExtraLarge }
enum class HeightClass { Compact, Medium, Expanded }

/** Everything a screen needs to size itself. Read it via [adaptive]; never hardcode dp/sp in screens. */
data class Adaptive(
    val width: WidthClass,
    val height: HeightClass,
    val widthDp: Int,
    val heightDp: Int,
    val isTv: Boolean,
    val isLandscape: Boolean,
    val fontScale: Float,
) {
    private val spaceFactor: Float get() = when (width) {
        WidthClass.Compact, WidthClass.Medium -> 1f
        WidthClass.Expanded -> 1.125f
        WidthClass.Large -> 1.25f
        WidthClass.ExtraLarge -> 1.5f
    }

    /** 4dp grid: space(4) = 16dp on phones. */
    fun space(n: Int): Dp = (4f * n * (if (isTv) 1.5f else spaceFactor)).dp

    /** Text size scaled for the form factor (the user's font scale is applied by the system on top). */
    fun text(base: Float): TextUnit {
        val k = if (isTv) 1.35f else when (width) {
            WidthClass.Compact, WidthClass.Medium -> 1f
            WidthClass.Expanded -> 1.08f
            WidthClass.Large -> 1.15f
            WidthClass.ExtraLarge -> 1.25f
        }
        return (base * k).coerceIn(12f, 200f).sp
    }

    /** Screen padding: TV uses overscan-safe margins (48dp sides, 27dp top/bottom). */
    val padH: Dp get() = if (isTv) 48.dp else when (width) {
        WidthClass.Compact -> 16.dp
        WidthClass.Medium -> 24.dp
        WidthClass.Expanded -> 32.dp
        else -> 40.dp
    }
    val padV: Dp get() = if (isTv) 27.dp else padH

    /** Max width of the content column (center it; do not stretch text across huge windows). */
    val contentMaxWidth: Dp get() = if (isTv) Dp.Unspecified else when (width) {
        WidthClass.Compact -> Dp.Unspecified
        WidthClass.Medium -> 640.dp
        WidthClass.Expanded -> 840.dp
        WidthClass.Large -> 1040.dp
        WidthClass.ExtraLarge -> 1200.dp
    }

    /** Suggested grid column count for cards of about [minCardDp] width. */
    fun columns(minCardDp: Int = 160): Int =
        ((widthDp - 2 * padH.value) / (minCardDp + 16)).toInt().coerceIn(1, 8)

    val minTouchTarget: Dp get() = if (isTv) 56.dp else 48.dp
}

val LocalAdaptive = compositionLocalOf<Adaptive> { error("Wrap the app in ProvideAdaptive") }

@Composable
@ReadOnlyComposable
fun adaptive(): Adaptive = LocalAdaptive.current

@Composable
fun ProvideAdaptive(content: @Composable () -> Unit) {
    val c = LocalConfiguration.current
    val a = remember(c.screenWidthDp, c.screenHeightDp, c.uiMode, c.orientation, c.fontScale) {
        val w = c.screenWidthDp
        val h = c.screenHeightDp
        Adaptive(
            width = when {
                w < 600 -> WidthClass.Compact
                w < 840 -> WidthClass.Medium
                w < 1200 -> WidthClass.Expanded
                w < 1600 -> WidthClass.Large
                else -> WidthClass.ExtraLarge
            },
            height = when {
                h < 480 -> HeightClass.Compact
                h < 900 -> HeightClass.Medium
                else -> HeightClass.Expanded
            },
            widthDp = w,
            heightDp = h,
            isTv = (c.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION,
            isLandscape = c.orientation == Configuration.ORIENTATION_LANDSCAPE,
            fontScale = c.fontScale,
        )
    }
    CompositionLocalProvider(LocalAdaptive provides a, content = content)
}

/* Usage:
   setContent { ProvideAdaptive { AppRoot() } }
   val a = adaptive()
   Column(Modifier.widthIn(max = a.contentMaxWidth).padding(horizontal = a.padH)) {
       Text("Title", fontSize = a.text(28f))
       Spacer(Modifier.height(a.space(4)))
   }
   Layout choice: when (a.width) { Compact -> list; Medium -> grid(2); else -> row } */
