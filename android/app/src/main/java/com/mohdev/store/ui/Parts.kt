// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.mohdev.store.core.AppStatus
import com.mohdev.store.core.Device
import com.mohdev.store.core.Phase
import com.mohdev.store.core.Settings
import com.mohdev.store.core.Store
import com.mohdev.store.core.StoreApp
import com.mohdev.store.core.Tri
import com.mohdev.store.core.Updater
import com.mohdev.store.core.Words
import com.mohdev.store.core.adaptive
import kotlinx.coroutines.launch

/** The colours of the online store, so both look like one product. */
data class Palette(val bg: Color, val panel: Color, val line: Color, val text: Color, val dim: Color, val accent: Color, val go: Color, val onGo: Color, val bad: Color) {
    val dark get() = bg.luminance() < 0.5f
}

val LocalPalette = staticCompositionLocalOf { darkPalette(Color(0xFF22D3EE)) }

fun darkPalette(accent: Color) = Palette(Color(0xFF0B1220), Color(0xFF111A2E), Color(0xFF1F2B45), Color(0xFFE8EEF8), Color(0xFF9FB0C8), accent, Color(0xFF34D399), Color(0xFF06281C), Color(0xFFFCA5A5))
fun lightPalette(accent: Color) = Palette(Color(0xFFF6F8FB), Color.White, Color(0xFFDDE3EC), Color(0xFF0F172A), Color(0xFF475569), readable(accent), Color(0xFF047857), Color.White, Color(0xFFB91C1C))

/** Bright accents are too pale for text on white: darken them until they are readable. */
private fun readable(c: Color): Color {
    var k = 1f
    while (k > 0.2f && Color(c.red * k, c.green * k, c.blue * k).luminance() > 0.18f) k -= 0.05f
    return Color(c.red * k, c.green * k, c.blue * k)
}

@Composable
fun currentPalette(): Palette {
    val system = isSystemInDarkTheme()
    val tv = adaptive().isTv
    // a TV in a dark room: "like the device" is dark there, most TVs report light without having a light theme
    val dark = when (Settings.str("theme")) { "dark" -> true; "light" -> false; else -> system || tv }
    val accent = Settings.color("accentColor")
    return remember(dark, accent) { if (dark) darkPalette(accent) else lightPalette(accent) }
}

@Composable fun Tri.now(): String = get(Settings.lang())

// ------------------------------------------------ icons

private fun icon(path: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
    .addPath(addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()

object Icons {
    val apps = icon("M4 4h6v6H4z M14 4h6v6h-6z M4 14h6v6H4z M14 14h6v6h-6z")
    val search = icon("M11 4a7 7 0 1 0 0 14a7 7 0 0 0 0-14z M16.2 16.2L21 21")
    val device = icon("M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z M8 21h8 M12 7v6 M9 10.5l3 3l3-3")
    val settings = icon("M4 7h9 M17 7h3 M4 17h3 M11 17h9 M15 4.5v5 M9 14.5v5")
    val share = icon("M12 15V3 M8 7l4-4l4 4 M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-7")
    val refresh = icon("M20 11a8 8 0 1 0-2.3 6 M20 5v6h-6")
    /** Points to the start of the line; mirrored for right-to-left. */
    val back = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f, autoMirror = true)
        .addPath(addPathNodes("M19 12H5 M11 6l-6 6l6 6"), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
}

// ------------------------------------------------ building blocks

/** Anything that can be tapped or chosen with the remote. The item the remote is on has a thick ring. */
@Composable
fun Tap(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(18.dp),
    color: Color = LocalPalette.current.panel,
    border: Color = LocalPalette.current.line,
    label: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ring = if (LocalPalette.current.dark) focusColor() else LocalPalette.current.accent
    Box(
        modifier
            .clip(shape)
            .background(color)
            .border(if (focused) FocusRingWidth else 1.dp, if (focused) ring else border, shape)
            .clickable(source, androidx.compose.material3.ripple(color = LocalPalette.current.text), role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

enum class Look { MAIN, PLAIN, DANGER }

@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, look: Look = Look.MAIN, small: Boolean = false) {
    val p = LocalPalette.current
    val a = adaptive()
    Tap(
        onClick, modifier.heightIn(min = if (small) 40.dp else a.minTouchTarget), RoundedCornerShape(99.dp),
        color = if (look == Look.MAIN) p.go else p.panel, border = if (look == Look.MAIN) p.go else p.line,
    ) {
        Text(
            text, color = when (look) { Look.MAIN -> p.onGo; Look.PLAIN -> p.text; Look.DANGER -> p.bad },
            fontSize = a.text(if (small) 13f else 15f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = if (small) 16.dp else 26.dp, vertical = 8.dp),
        )
    }
}

@Composable
fun IconTap(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Tap(onClick, modifier.size(adaptive().minTouchTarget), RoundedCornerShape(99.dp)) { Icon(icon, label, tint = LocalPalette.current.text) }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Tap(onClick, Modifier.heightIn(min = 40.dp), RoundedCornerShape(99.dp), color = if (selected) p.accent else p.panel, border = if (selected) p.accent else p.line) {
        Text(text, color = if (selected) p.bg else p.dim, fontSize = adaptive().text(14f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, color = LocalPalette.current.text, fontSize = adaptive().text(18f), fontWeight = FontWeight.Bold, modifier = modifier.padding(top = 20.dp, bottom = 10.dp))

@Composable
fun Dim(text: String, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, base: Float = 13f) =
    Text(text, color = LocalPalette.current.dim, fontSize = adaptive().text(base), maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
fun AppIcon(app: StoreApp, size: Dp, modifier: Modifier = Modifier) =
    AsyncImage(app.icon, null, modifier.size(size).clip(RoundedCornerShape(percent = 22)).background(LocalPalette.current.line), contentScale = ContentScale.Crop)

/** Thin progress line that also works from right to left. */
@Composable
fun Line(progress: Float, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.line)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(p.go))
    }
}

/** Numbers with a unit, colour codes and paths keep their order inside Arabic text. */
fun keepLtr(s: String) = "\u2066$s\u2069"

fun mb(bytes: Long): String = if (bytes < 10 * 1_048_576L) String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576f) else "${bytes / 1_048_576} MB"

/** The state of an app in one short line; empty when there is nothing to say. */
@Composable
fun stateLine(app: StoreApp): String {
    val t = Store.tasks[app.slug]
    return when (t?.phase) {
        Phase.WAITING -> Words.waiting.now()
        Phase.CONFIRM -> Words.confirm.now()
        Phase.DOWNLOADING -> "${Words.downloading.now()} ${(t.progress * 100).toInt()}%"
        Phase.INSTALLING -> Words.installing.now()
        Phase.FAILED -> Words.problem(t.problem).now()
        null -> when (Store.status(app)) {
            AppStatus.INSTALLED -> "✓ ${Words.installed.now()}"
            AppStatus.UPDATE -> "${Store.local(app)?.version} ← ${app.release?.version}".let { if (Settings.lang() == "ar") it else "${Store.local(app)?.version} → ${app.release?.version}" }
            else -> ""
        }
    }
}

/** The one button that fits: install, update, open, cancel or try again. */
@Composable
fun MainButton(app: StoreApp, modifier: Modifier = Modifier, small: Boolean = false, onDetails: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val task = Store.tasks[app.slug]
    val scope = rememberCoroutineScope()
    when {
        Store.isSelf(app) && Store.status(app) == AppStatus.UPDATE -> Pill(Words.update.now(), { scope.launch { checkSelf(ctx) } }, modifier, small = small)
        task != null && task.phase == Phase.FAILED -> Pill(Words.retry.now(), { Store.install(app) }, modifier, small = small)
        task != null && task.phase == Phase.INSTALLING -> Dim(Words.installing.now(), modifier)
        task != null -> Pill(Words.cancel.now(), { Store.cancel(app) }, modifier, Look.PLAIN, small)
        else -> when (Store.status(app)) {
            AppStatus.NOT_INSTALLED -> Pill(Words.install.now(), { Store.install(app) }, modifier, small = small)
            AppStatus.UPDATE -> Pill(Words.update.now(), { Store.install(app) }, modifier, small = small)
            AppStatus.INSTALLED -> {
                val local = Store.local(app)
                if (local != null && local.launchable && local.pkg != ctx.packageName) Pill(Words.open.now(), { Device.open(ctx, local.pkg) }, modifier, Look.PLAIN, small)
                else if (onDetails != null) Pill(Words.details.now(), onDetails, modifier, Look.PLAIN, small)
            }
            AppStatus.TOO_OLD -> Dim(Words.tooOld.now().replace("{v}", app.minAndroid), modifier)
            AppStatus.NO_RELEASE -> Dim(Words.noRelease.now(), modifier)
            AppStatus.OTHER_DEVICE -> if (onDetails != null) Pill(Words.details.now(), onDetails, modifier, Look.PLAIN, small)
        }
    }
}

/** "Check now" for the store itself: opens the update window, false when there is nothing newer. */
suspend fun checkSelf(ctx: Context): Boolean {
    val u = Updater.check(ctx, ignoreSnooze = true) ?: return false
    UpdateState.offer(u, show = true)
    return true
}

/** One app in a list, like in Google Play: icon, name, one line, state, button. */
@Composable
fun AppRow(app: StoreApp, onOpen: () -> Unit, modifier: Modifier = Modifier, button: Boolean = true) {
    val p = LocalPalette.current
    val a = adaptive()
    val task = Store.tasks[app.slug]
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tap(onOpen, modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app, if (a.isTv) 64.dp else 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.name.now(), color = p.text, fontSize = a.text(16f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Dim(app.short.now(), lines = 2)
                    val s = stateLine(app)
                    if (s.isNotEmpty()) Text(s, color = if (task?.phase == Phase.FAILED) p.bad else p.go, fontSize = a.text(12f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    else Dim("${app.category.now()}${app.release?.let { " · ${it.version}" } ?: ""}", lines = 1, base = 12f)
                    if (task != null && task.phase == Phase.DOWNLOADING) Line(task.progress, Modifier.padding(top = 6.dp))
                }
            }
        }
        if (button) MainButton(app, small = true, onDetails = onOpen)
    }
}

@Composable
fun Qr(text: String, size: Dp) {
    val m = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2)) }
    Canvas(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(Color.White).aspectRatio(1f)) {
        val s = this.size.width / m.width
        for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) drawRect(Color.Black, Offset(x * s, y * s), Size(s + 0.5f, s + 0.5f))
    }
}
