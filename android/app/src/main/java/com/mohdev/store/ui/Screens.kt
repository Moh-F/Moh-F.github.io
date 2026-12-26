// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.mohdev.store.BuildConfig
import com.mohdev.store.core.AppStatus
import com.mohdev.store.core.Device
import com.mohdev.store.core.HistoryEntry
import com.mohdev.store.core.InstalledApp
import com.mohdev.store.core.Phase
import com.mohdev.store.core.SamsungWords
import com.mohdev.store.core.Settings
import com.mohdev.store.core.Store
import com.mohdev.store.core.StoreApp
import com.mohdev.store.core.Words
import com.mohdev.store.core.adaptive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** On a TV something must always be selected; touch screens start without a selection. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun rememberStartFocus(key: Any?): FocusRequester {
    val f = remember(key) { FocusRequester() }
    val tv = adaptive().isTv
    val input = LocalInputModeManager.current
    LaunchedEffect(f) {
        if (!tv) return@LaunchedEffect
        delay(80)
        // after a mouse or an air remote Android is in touch mode, where buttons cannot be selected
        input.requestInputMode(InputMode.Keyboard)
        runCatching { f.requestFocus() }
    }
    return f
}

@Composable
internal fun Page(content: LazyListScope.() -> Unit) {
    val a = adaptive()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 1100.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = a.padH, end = a.padH, top = if (a.isTv) a.padV else 12.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** Rows of one or two apps next to each other, depending on the width of the window. */
private fun LazyListScope.appRows(list: List<StoreApp>, columns: Int, start: FocusRequester?, startSlug: String?, button: Boolean = true) {
    items(list.chunked(columns), key = { row -> "row-" + row.joinToString { it.slug } }) { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for (app in row) Box(Modifier.weight(1f)) {
                AppRow(app, { Nav.open(app.slug) }, if (start != null && app.slug == startSlug) Modifier.focusRequester(start) else Modifier, button)
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun columns(): Int { val a = adaptive(); return if (a.widthDp >= 840) 2 else 1 }

// ------------------------------------------------ apps

@Composable
fun AppsScreen() {
    val a = adaptive()
    val catalog = Store.catalog
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf("all") }
    val shown = catalog.apps.filter { kind == "all" || kind in it.devices }
    val updates = Store.updates()
    val mine = shown.filter { it.isAndroid }
    val samsung = shown.filter { !it.isAndroid }
    val banners = mine
    val startSlug = Nav.last?.takeIf { s -> shown.any { it.slug == s } } ?: banners.firstOrNull()?.slug ?: shown.firstOrNull()?.slug
    val onBanner = banners.any { it.slug == startSlug }
    val start = rememberStartFocus(catalog.apps.isEmpty())
    val cols = columns()

    Page {
        if (!a.isTv) item(key = "search") {
            Tap({ Nav.go(Tab.SEARCH) }, Modifier.fillMaxWidth().height(52.dp), RoundedCornerShape(99.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.search, null, tint = LocalPalette.current.dim)
                    Spacer(Modifier.width(12.dp))
                    Dim(Words.searchHint.now(), base = 15f, lines = 1)
                }
            }
        }
        if (Store.offline && catalog.apps.isNotEmpty()) item(key = "offline") { Dim(Words.offline.now()) }
        if (catalog.apps.isEmpty()) item(key = "empty") {
            Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Dim(if (Store.loading) Words.catalogStep.now() else Words.nothing.now(), base = 16f)
                if (!Store.loading) Pill(Words.retry.now(), { scope.launch { Store.refresh(force = true) } }, Modifier.focusRequester(start))
            }
        } else {
            item(key = "chips") {
                val kinds = listOf("all" to Words.all, "phone" to Words.phone, "tv" to Words.tv, "firetv" to Words.fireTv, "samsung" to Words.samsung)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(kinds.filter { (k, _) -> k == "all" || catalog.apps.any { k in it.devices } }) { (k, t) -> Chip(t.now(), kind == k) { kind = k } }
                }
            }
            if (banners.isNotEmpty()) item(key = "banners") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(banners, key = { it.slug }) { app -> Banner(app, if (app.slug == startSlug) Modifier.focusRequester(start) else Modifier) }
                }
            }
            if (updates.isNotEmpty()) {
                item(key = "updates") { UpdatesHead(updates) }
                appRows(updates, cols, null, null)
            }
            for ((cat, list) in mine.groupBy { it.category }) {
                // an app is listed once: with an update it already stands above
                val rest = list.filter { it !in updates }
                if (rest.isEmpty()) continue
                item(key = "cat-${cat.en}") { Title(cat.now()) }
                appRows(rest, cols, if (onBanner) null else start, startSlug)
            }
            if (samsung.isNotEmpty()) {
                item(key = "samsung") { Title(Words.samsung.now()) }
                appRows(samsung, cols, if (onBanner) null else start, startSlug)
            }
        }
    }
}

@Composable
private fun Banner(app: StoreApp, modifier: Modifier) {
    val a = adaptive()
    val w: Dp = if (a.widthDp < 600) (a.widthDp - 56).dp else 360.dp
    val p = LocalPalette.current
    Tap({ Nav.open(app.slug) }, modifier.width(w).height(if (a.isTv) 164.dp else 150.dp), RoundedCornerShape(22.dp), label = app.name.now()) {
        Row(
            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(p.accent.copy(alpha = 0.26f), p.go.copy(alpha = 0.10f)))).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app, if (a.widthDp < 400) 80.dp else 96.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(app.category.now(), color = p.go, fontSize = a.text(12f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(app.name.now(), color = p.text, fontSize = a.text(20f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Dim(app.short.now(), lines = 2)
            }
        }
    }
}

@Composable
private fun UpdatesHead(updates: List<StoreApp>) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Title("${Words.updatesReady.now()} (${updates.size})", Modifier.weight(1f))
        if (updates.size > 1) Pill(Words.updateAll.now(), { Store.updateAll() }, small = true)
    }
}

// ------------------------------------------------ search

@Composable
fun SearchScreen() {
    val a = adaptive()
    val p = LocalPalette.current
    var q by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { field.requestFocus() } }
    val hits = Store.catalog.apps.filter { it.matches(q) }
    Page {
        item(key = "field") {
            Row(
                Modifier.fillMaxWidth().background(p.panel, RoundedCornerShape(99.dp))
                    .border(if (focused) FocusRingWidth else 1.dp, if (focused) p.accent else p.line, RoundedCornerShape(99.dp))
                    .heightIn(min = 54.dp).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.search, null, tint = p.dim)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Dim(Words.searchHint.now(), base = 16f, lines = 1)
                    BasicTextField(
                        q, { q = it.take(60) }, Modifier.fillMaxWidth().focusRequester(field).onFocusChanged { focused = it.isFocused },
                        singleLine = true, cursorBrush = SolidColor(p.accent),
                        textStyle = TextStyle(color = p.text, fontSize = a.text(16f), textDirection = TextDirection.Content),
                    )
                }
            }
        }
        if (hits.isEmpty()) item(key = "none") { Dim(Words.noResults.now(), Modifier.padding(24.dp), base = 16f) }
        appRows(hits, if (a.widthDp >= 840) 2 else 1, null, null)
    }
}

// ------------------------------------------------ this device

@Composable
fun DeviceScreen() {
    val a = adaptive()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val updates = Store.updates()
    val mine = Store.catalog.apps.filter { Store.local(it) != null }
    val own = mine.mapNotNull { Store.local(it)?.pkg }.toSet() + ctx.packageName
    val others = Store.installed.values.filter { it.pkg !in own && !it.system }.sortedBy { it.label.lowercase() }
    val cols = columns()
    val start = rememberStartFocus(Unit)
    var asked by remember { mutableStateOf(false) }

    Page {
        item(key = "head") {
            val head: @Composable () -> Unit = {
                Column {
                    Title(if (updates.isEmpty()) Words.upToDate.now() else "${Words.updatesReady.now()} (${updates.size})")
                    if (Store.offline) Dim(Words.offline.now())
                }
            }
            val buttons: @Composable () -> Unit = {
                if (updates.size > 1) Pill(Words.updateAll.now(), { Store.updateAll() }, small = true)
                Pill(if (Store.loading && asked) "…" else Words.refresh.now(), { asked = true; scope.launch { Store.refresh(force = true) } }, Modifier.focusRequester(start), Look.PLAIN, small = true)
            }
            // on a phone the title and two buttons do not fit next to each other in every language
            if (a.widthDp >= 600) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { head() }; buttons() }
            else Column(Modifier.fillMaxWidth()) { head(); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { buttons() } }
        }
        appRows(updates, cols, null, null)
        item(key = "mine") { Title(Words.myApps.now()) }
        val rest = mine.filter { it !in updates }
        if (mine.isEmpty()) item(key = "mine-none") { Dim(Words.noneInstalled.now(), base = 15f) }
        appRows(rest, cols, null, null)
        if (others.isNotEmpty()) {
            item(key = "others") { Title("${Words.otherApps.now()} (${others.size})") }
            items(others, key = { "pkg-${it.pkg}" }) { OtherApp(it) }
        }
    }
}

/** An app from another store: it can be opened, looked at in Android's settings, and removed. */
@Composable
private fun OtherApp(app: InstalledApp) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val icon = remember(app.pkg, app.code) { runCatching { ctx.packageManager.getApplicationIcon(app.pkg) }.getOrNull() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tap({ if (!app.launchable || !Device.open(ctx, app.pkg)) Device.details(ctx, app.pkg) }, Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(icon, null, Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(app.label, color = p.text, fontSize = adaptive().text(15f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Dim(keepLtr("${app.version.take(24)} · ${mb(app.size)}"), lines = 1, base = 12f)
                }
            }
        }
        Pill(Words.uninstall.now(), { Device.uninstall(ctx, app.pkg) }, look = Look.DANGER, small = true)
    }
}

// ------------------------------------------------ one app

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(app: StoreApp) {
    val ctx = LocalContext.current
    val a = adaptive()
    val p = LocalPalette.current
    val start = rememberStartFocus(app.slug)
    val task = Store.tasks[app.slug]
    val local = Store.local(app)
    val link = "${BuildConfig.STORE_URL}/${app.n}"
    var shot by remember { mutableStateOf<String?>(null) }
    var allFeatures by rememberSaveable(app.slug) { mutableStateOf(false) }
    var allVersions by rememberSaveable(app.slug) { mutableStateOf(false) }

    Page {
        item(key = "top") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (!a.isTv) IconTap(Icons.back, Words.back.now(), { Nav.back() }) else Spacer(Modifier.size(1.dp))
                if (!a.isTv) IconTap(Icons.share, Words.share.now(), { share(ctx, app, link) })
            }
        }
        item(key = "hero") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app, if (a.widthDp < 600) 84.dp else 112.dp)
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.name.now(), color = p.text, fontSize = a.text(24f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Moh · ${app.category.now()}", color = p.go, fontSize = a.text(14f), fontWeight = FontWeight.SemiBold)
                    Dim(app.short.now(), lines = 2)
                }
                if (a.widthDp >= 840) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Qr(link, 104.dp)
                    Dim(link.removePrefix("https://"), base = 11f)
                }
            }
        }
        item(key = "buttons") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val status = Store.status(app)
                if (app.isAndroid) MainButton(app, Modifier.focusRequester(start))
                if (task == null && status == AppStatus.UPDATE && local != null && local.launchable && local.pkg != ctx.packageName)
                    Pill(Words.open.now(), { Device.open(ctx, local.pkg) }, look = Look.PLAIN)
                if (local != null && local.pkg != ctx.packageName && (task == null || task.phase == Phase.FAILED))
                    Pill(Words.uninstall.now(), { Device.uninstall(ctx, local.pkg) }, look = Look.DANGER)
                if (app.platform == "tizen" && app.release != null) Pill(SamsungWords.button.now(), { Nav.openTv(app.slug) }, Modifier.focusRequester(start))
                if (app.howTo != null && !a.isTv) Pill(Words.howTo.now(), { Device.browse(ctx, app.howTo) }, look = Look.PLAIN)
                if (!app.isAndroid && app.guide != null) Pill(Words.guide.now(), { Device.browse(ctx, app.guide) }, look = Look.PLAIN)
            }
        }
        if (task != null) item(key = "task") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stateLine(app), color = if (task.phase == Phase.FAILED) p.bad else p.text, fontSize = a.text(14f))
                if (task.phase == Phase.DOWNLOADING) {
                    Line(task.progress)
                    Dim(keepLtr("${mb(task.done)} / ${mb(task.total)}"), base = 12f)
                }
            }
        }
        if (!app.isAndroid) item(key = "samsung") { Dim(SamsungWords.how.now(), Modifier.fillMaxWidth().background(p.panel, RoundedCornerShape(14.dp)).padding(14.dp), base = 14f) }
        if (app.screens.isNotEmpty()) item(key = "shots") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(app.screens) { s ->
                    Tap({ shot = s }, Modifier.height(if (a.widthDp < 600) 170.dp else 200.dp), RoundedCornerShape(14.dp)) {
                        AsyncImage(s, null, Modifier.height(if (a.widthDp < 600) 170.dp else 200.dp).widthIn(min = 80.dp), contentScale = ContentScale.FillHeight)
                    }
                }
            }
        }
        app.history.firstOrNull()?.let { h ->
            item(key = "new") { Title(Words.whatsNew.now()) }
            item(key = "new-text") { ReadBox { Version(h) } }
        }
        item(key = "about") { Title(Words.about.now()) }
        item(key = "about-text") { ReadBox { Text(app.desc.now(), color = p.text, fontSize = a.text(15f), lineHeight = a.text(24f)) } }
        if (app.features.isNotEmpty()) {
            item(key = "features") { Title(Words.features.now()) }
            val list = if (allFeatures) app.features else app.features.take(4)
            items(list.chunked(if (a.widthDp >= 840) 2 else 1)) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (f in row) ReadBox(Modifier.weight(1f)) {
                        Row {
                            Text(f.icon, fontSize = a.text(20f))
                            Spacer(Modifier.width(12.dp))
                            Column { Text(f.title.now(), color = p.text, fontSize = a.text(14f), fontWeight = FontWeight.Bold); Dim(f.text.now()) }
                        }
                    }
                    if (row.size == 1 && a.widthDp >= 840) Spacer(Modifier.weight(1f))
                }
            }
            if (!allFeatures && app.features.size > 4) item(key = "features-more") { Pill("${Words.showAll.now()} (${app.features.size})", { allFeatures = true }, look = Look.PLAIN, small = true) }
        }
        item(key = "info") { Title(Words.info.now()) }
        item(key = "info-text") {
            ReadBox {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (local != null) Info(Words.installedVersion.now(), local.version)
                    app.release?.let { r ->
                        Info(Words.version.now(), r.version)
                        if (r.date.isNotEmpty()) Info(Words.updated.now(), r.date)
                        (Store.fileFor(app) ?: r.files.firstOrNull())?.let { Info(Words.size.now(), keepLtr(mb(it.size))) }
                        if (r.downloads > 0) Info(Words.downloads.now(), "${r.downloads}+")
                    }
                    if (app.minAndroid.isNotEmpty()) Info(Words.requires.now(), "Android ${app.minAndroid}+")
                    Info(Words.shortLink.now(), link.removePrefix("https://"))
                    app.downloaderCode?.takeIf { app.isAndroid }?.let { Info("Downloader", it) }
                }
            }
        }
        if (app.privacy != null) item(key = "privacy") { Pill(Words.privacyPolicy.now(), { Device.browse(ctx, app.privacy) }, look = Look.PLAIN, small = true) }
        if (app.history.size > 1) {
            item(key = "history") { Title(Words.history.now()) }
            if (allVersions) items(app.history.drop(1)) { h -> ReadBox { Version(h) } }
            else item(key = "history-more") { Pill("${Words.showAll.now()} (${app.history.size - 1})", { allVersions = true }, look = Look.PLAIN, small = true) }
        }
    }
    shot?.let { s ->
        Dialog({ shot = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Tap({ shot = null }, Modifier.fillMaxSize().padding(16.dp), color = androidx.compose.ui.graphics.Color.Black, label = Words.close.now()) {
                AsyncImage(s, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
    }
}

/** A block of text. On a TV the remote can stop on it, otherwise long pages could not be scrolled. */
@Composable
private fun ReadBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(16.dp)
    if (adaptive().isTv) Tap({}, modifier.fillMaxWidth(), shape) { Box(Modifier.fillMaxWidth().padding(14.dp)) { content() } }
    else Box(modifier.fillMaxWidth().background(p.panel, shape).border(1.dp, p.line, shape).padding(14.dp)) { content() }
}

@Composable
private fun Info(k: String, v: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Dim(k, base = 14f)
        Text(v, color = LocalPalette.current.text, fontSize = adaptive().text(14f), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Version(h: HistoryEntry) {
    val p = LocalPalette.current
    val a = adaptive()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (h.version.isNotEmpty()) Text(h.version, color = p.text, fontSize = a.text(14f), fontWeight = FontWeight.Bold)
            Dim(h.date, base = 12f)
        }
        Text(plain(h.notes.now()), color = p.dim, fontSize = a.text(14f), lineHeight = a.text(21f), style = TextStyle(textDirection = TextDirection.Content))
    }
}

/** Release notes are light Markdown: bullets stay, the other marks go. */
internal fun plain(md: String): String = md.lines()
    .map { it.trim() }
    .filterNot { Regex("^#{1,6} .*\\d+\\.\\d+.*").matches(it) }
    .map { it.replace(Regex("^#{1,6} "), "").replace(Regex("^[-*] "), "• ").replace("**", "").replace("`", "") }
    .joinToString("\n").trim()

private fun share(ctx: Context, app: StoreApp, link: String) {
    val lang = Settings.lang()
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${app.name.get(lang)}: $link")
    Device.start(ctx, Intent.createChooser(i, Words.share.get(lang)))
}
