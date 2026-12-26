// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mohdev.store.BuildConfig
import com.mohdev.store.R
import com.mohdev.store.core.AppLog
import com.mohdev.store.core.Device
import com.mohdev.store.core.LanServer
import com.mohdev.store.core.Settings
import com.mohdev.store.core.SilentUpdate
import com.mohdev.store.core.Stats
import com.mohdev.store.core.Store
import com.mohdev.store.core.Tri
import com.mohdev.store.core.UpdateJob
import com.mohdev.store.core.Updater
import com.mohdev.store.core.Words
import com.mohdev.store.core.adaptive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

@Composable
fun AppRoot() {
    var ready by rememberSaveable { mutableStateOf(false) }
    Themed { if (!ready) Splash { ready = true } else AppContent() }
}

/** Colours and reading direction from the app's own settings, so texts and layout never disagree. */
@Composable
fun Themed(content: @Composable () -> Unit) {
    val p = currentPalette()
    val scheme = if (p.dark) darkColorScheme(primary = p.accent, surface = p.panel, background = p.bg) else lightColorScheme(primary = p.accent, surface = p.panel, background = p.bg)
    val dir = if (Settings.lang() == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalPalette provides p, LocalLayoutDirection provides dir) {
            Box(Modifier.fillMaxSize().background(p.bg)) { content() }
        }
    }
}

private class Step(val name: Tri, val run: suspend () -> Unit)

/** Splash: app icon + progress bar + numeric percent. Progress is REAL (completed init steps). */
@Composable
private fun Splash(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var progress by remember { mutableFloatStateOf(0f) }
    var label by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val steps = listOf(
            Step(Words.loadingStep) { UpdateJob.schedule(ctx); Store.loadCached() },
            // the saved list is enough to start; AppContent goes on refreshing
            Step(Words.catalogStep) { withTimeoutOrNull(if (Store.catalog.apps.isEmpty()) 12_000L else 1_500L) { Store.refresh() } },
        )
        steps.forEachIndexed { i, s ->
            label = s.name.get(Settings.lang())
            runCatching { s.run() }.onFailure { AppLog.e("init", "step failed: ${s.name.en}", it) }
            progress = (i + 1f) / steps.size
        }
        delay(150)
        onDone()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(300.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(120.dp).clip(RoundedCornerShape(28.dp)).background(colorResource(R.color.ic_background))) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(32.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), color = p.accent, trackColor = p.line)
            Spacer(Modifier.height(12.dp))
            Text("${(progress * 100).toInt()}%", color = p.text, fontSize = 20.sp)
            Text(label, color = p.dim, fontSize = 14.sp, maxLines = 1)
        }
    }
}

@Composable
private fun AppContent() {
    val ctx = LocalContext.current
    val lan = Settings.bool("lanServer")
    LaunchedEffect(lan) { if (lan) LanServer.start(ctx) else if (LanServer.running) LanServer.stop() }
    val mode = Settings.str("appsUpdateMode")
    LaunchedEffect(mode) { UpdateJob.schedule(ctx) }
    // the list and the versions stay fresh while the store is open
    LaunchedEffect(Unit) { while (true) { Store.refresh(); delay(6 * 3_600_000L) } }
    // the store itself: silently, or a small notice (required updates open the window)
    LaunchedEffect(Unit) { while (true) { SilentUpdate.checkAtStart(ctx)?.let { UpdateState.offer(it) }; delay(6 * 3_600_000L) } }
    // shared dashboard of all apps: anonymous statistics, error reports, message / block from the developer
    LaunchedEffect(Unit) {
        delay(20_000)
        while (true) {
            Stats.ping(ctx, Settings.lang())
            if (Stats.minBuild > BuildConfig.VERSION_CODE && UpdateState.offer == null) {
                withTimeoutOrNull(15_000) { Updater.check(ctx, ignoreSnooze = true) }?.let { UpdateState.offer(it.copy(minBuild = maxOf(it.minBuild, Stats.minBuild))) }
            }
            delay(12 * 3_600_000L)
        }
    }
    BackHandler(Nav.canGoBack()) { Nav.back() }

    Shell()
    SelfUpdate()
    Dialogs()
}

/** Notice and window for updates of the store itself; the notice stays above the bottom bar. */
@Composable
fun SelfUpdate() {
    val bar = if (adaptive().widthDp >= 600) 0.dp else 64.dp
    Box(Modifier.fillMaxSize().padding(bottom = bar)) { UpdateLayer(LocalContext.current.getString(R.string.app_name), notice = !Stats.blocked) }
}

/** Bottom bar on phones, side rail on tablets and TVs. */
@Composable
fun Shell() {
    val a = adaptive()
    val rail = a.widthDp >= 600
    Box(Modifier.fillMaxSize()) {
        if (rail) Row(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(
                Modifier.fillMaxHeight().width(if (a.isTv) 132.dp else 96.dp).background(LocalPalette.current.panel).padding(vertical = if (a.isTv) 27.dp else 12.dp, horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            ) { for (t in Tab.entries) NavItem(t, Modifier.fillMaxWidth()) }
            Box(Modifier.weight(1f).fillMaxHeight()) { Body() }
        } else Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) { Body(); Ribbon(Modifier.align(Alignment.BottomEnd)) }
            Row(Modifier.fillMaxWidth().background(LocalPalette.current.panel).padding(horizontal = 6.dp, vertical = 6.dp)) {
                for (t in Tab.entries) NavItem(t, Modifier.weight(1f))
            }
        }
        if (rail) Ribbon(Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun Ribbon(modifier: Modifier) {
    if (Settings.bool("showRibbon") && Nav.tab == Tab.SETTINGS && Nav.page == null)
        VersionRibbon("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", modifier)
}

@Composable
private fun Body() {
    val onTv = Nav.page?.startsWith(Nav.TV) == true
    val app = Nav.page?.let { Store.find(it.removePrefix(Nav.TV)) }
    if (app != null && onTv) { SamsungScreen(app); return }
    if (app != null) { DetailScreen(app); return }
    when (Nav.tab) {
        Tab.APPS -> AppsScreen()
        Tab.SEARCH -> SearchScreen()
        Tab.DEVICE -> DeviceScreen()
        Tab.SETTINGS -> SettingsPanel(Modifier.fillMaxSize())
    }
}

@Composable
private fun NavItem(t: Tab, modifier: Modifier) {
    val p = LocalPalette.current
    val on = Nav.tab == t
    val (icon, word) = when (t) {
        Tab.APPS -> Icons.apps to Words.apps
        Tab.SEARCH -> Icons.search to Words.search
        Tab.DEVICE -> Icons.device to Words.device
        Tab.SETTINGS -> Icons.settings to Words.settings
    }
    val count = if (t == Tab.DEVICE) Store.updates().size else 0
    Tap({ Nav.go(t) }, modifier, RoundedCornerShape(16.dp), color = if (on) p.accent.copy(alpha = 0.16f) else Color.Transparent, border = Color.Transparent) {
        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                Icon(icon, null, tint = if (on) p.accent else p.dim)
                if (count > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-6).dp).size(18.dp).background(p.go, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    Text("$count", color = p.onGo, fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(word.now(), color = if (on) p.accent else p.dim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun Dialogs() {
    val ctx = LocalContext.current
    if (Nav.showLog) LogDialog()
    if (Store.waitingForPermission != null) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
        AlertDialog(
            onDismissRequest = { Store.waitingForPermission = null },
            title = { Text(Words.permTitle.now()) },
            text = { Text(Words.permText.now()) },
            confirmButton = { TextButton({ Device.askInstallPermission(ctx) }, Modifier.focusRing().focusRequester(first)) { Text(Words.allow.now()) } },
            dismissButton = { TextButton({ Store.waitingForPermission = null }, Modifier.focusRing()) { Text(Words.cancel.now()) } },
        )
    }
    Stats.message?.let { m ->
        val name = ctx.getString(R.string.app_name)
        AlertDialog(
            onDismissRequest = { Stats.seen(ctx) },
            title = { Text(if (Stats.warn) "⚠  $name" else name) },
            text = { Text(m) },
            confirmButton = { TextButton(onClick = { Stats.seen(ctx) }, modifier = Modifier.focusRing()) { Text("OK") } },
        )
    }
    if (Stats.blocked) Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Text("⛔  " + Tri("تم حظر هذا الجهاز من قبل المطوّر", "This device was blocked by the developer", "Dieses Gerät wurde vom Entwickler gesperrt").now(), color = Color.White)
    }
}

@Composable
private fun LogDialog() {
    val lines = remember {
        AppLog.recent().takeLast(80).map {
            runCatching {
                val o = JSONObject(it)
                "${o.getString("t").substring(11, 19)} [${o.getString("l")}] ${o.getString("tag")}: ${o.getString("m")}"
            }.getOrDefault(it)
        }
    }
    AlertDialog(
        onDismissRequest = { Nav.showLog = false },
        title = { Text(Words.viewLog.now()) },
        text = {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                LazyColumn(Modifier.height(320.dp)) {
                    items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.padding(vertical = 2.dp)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { Nav.showLog = false }, modifier = Modifier.focusRing()) { Text(Words.close.now()) } },
    )
}
