// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
// SHARED UPDATE SYSTEM: the source is Moh-F/App-Template, other apps hold a copy (scripts/sync-updater.py). Do not edit a copy.
package com.mohdev.store.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import com.mohdev.store.BuildConfig
import com.mohdev.store.core.AppLog
import com.mohdev.store.core.HeightClass
import com.mohdev.store.core.Note
import com.mohdev.store.core.NoteKind
import com.mohdev.store.core.Settings
import com.mohdev.store.core.Tri
import com.mohdev.store.core.UpdateInfo
import com.mohdev.store.core.UpdateNews
import com.mohdev.store.core.UpdateNotes
import com.mohdev.store.core.Updater
import com.mohdev.store.core.WidthClass
import com.mohdev.store.core.adaptive
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/** What the update window and the small notice show. The download lives here, so it goes on while the window is closed. */
object UpdateState {
    enum class Step { OFFER, LOADING, READY, FAILED }

    var offer by mutableStateOf<UpdateInfo?>(null); private set
    var news by mutableStateOf<UpdateNews?>(null); private set
    var open by mutableStateOf(false); private set
    var step by mutableStateOf(Step.OFFER); private set
    var progress by mutableFloatStateOf(0f); private set
    private var file: File? = null
    private val scope = MainScope()

    /** A found update: only a small notice, except when it is required or the user asked ([show]). */
    fun offer(info: UpdateInfo, show: Boolean = false) {
        if (offer?.build != info.build) { step = Step.OFFER; file = null }
        offer = info; news = null
        open = show || info.forced(BuildConfig.VERSION_CODE)
    }

    fun offerNews(n: UpdateNews, show: Boolean = false) { if (offer == null || show) { news = n; open = show } }
    fun openWindow() { open = true }
    fun closeWindow() { open = false }
    fun clear() { open = false; offer = null; news = null }

    fun start(ctx: Context) {
        val info = offer ?: return
        file?.takeIf { it.exists() }?.let { Updater.install(ctx, info, it); return }
        if (step == Step.LOADING) return
        step = Step.LOADING; progress = 0f
        scope.launch {
            try {
                val f = Updater.download(ctx.applicationContext, info) { progress = it }
                file = f; step = Step.READY
                if (open) Updater.install(ctx, info, f)   // closed meanwhile: the notice says it is ready
            } catch (e: Exception) {
                AppLog.e("update", "download failed", e)
                step = Step.FAILED
            }
        }
    }
}

private object T {
    val update = Tri("تحديث", "Update", "Aktualisieren")
    val later = Tri("لاحقاً", "Later", "Später")
    val skip = Tri("تخطي هذا الإصدار", "Skip this version", "Diese Version überspringen")
    val hide = Tri("إخفاء", "Hide", "Ausblenden")
    val install = Tri("ثبّت الآن", "Install now", "Jetzt installieren")
    val retry = Tri("إعادة المحاولة", "Try again", "Erneut versuchen")
    val ok = Tri("تمام", "OK", "OK")
    val show = Tri("عرض", "Show", "Anzeigen")
    val whatsNew = Tri("شو الجديد", "What's new", "Was ist neu")
    val titleNew = Tri("تحديث جديد", "Update available", "Update verfügbar")
    val titleMust = Tri("تحديث مهم", "Important update", "Wichtiges Update")
    val titleLoading = Tri("جارٍ التنزيل", "Downloading", "Wird geladen")
    val titleReady = Tri("جاهز للتثبيت", "Ready to install", "Bereit zur Installation")
    val titleDone = Tri("تم التحديث", "Updated", "Aktualisiert")
    val trial = Tri("نسخة تجريبية", "Trial version", "Testversion")
    val have = Tri("عندك الآن", "You have", "Installiert:")
    val size = Tri("الحجم", "Size", "Größe")
    val must = Tri("لازم لاستمرار عمل التطبيق. إعداداتك تبقى كما هي.", "Needed for the app to keep working. Your settings stay.", "Nötig, damit die App weiter funktioniert. Einstellungen bleiben.")
    val goOn = Tri("يمكنك متابعة استخدام التطبيق", "You can keep using the app", "Du kannst die App weiter nutzen")
    val kept = Tri("كل إعداداتك كما هي", "All your settings are kept", "Alle Einstellungen bleiben")
    val readyHint = Tri("يُغلق التطبيق لحظة ثم تفتحه من جديد. إعداداتك تبقى كما هي.", "The app closes for a moment, then you open it again. Your settings stay.", "Die App schließt kurz, danach öffnest du sie wieder. Einstellungen bleiben.")
    val failed = Tri("تعذّر التنزيل. تحقق من الإنترنت ثم أعد المحاولة.", "The download failed. Check the internet connection and try again.", "Download fehlgeschlagen. Bitte Internetverbindung prüfen und erneut versuchen.")
    val more = Tri("وتغييرات أخرى", "and more changes", "und weitere Änderungen")
    val tapShow = Tri("اضغط لترى الجديد", "See what is new", "Neuerungen ansehen")
    fun kind(k: NoteKind) = when (k) {
        NoteKind.NEW -> Tri("جديد", "New", "Neu")
        NoteKind.BETTER -> Tri("أفضل", "Better", "Besser")
        NoteKind.FIXED -> Tri("أُصلح", "Fixed", "Behoben")
        NoteKind.OTHER -> Tri("", "", "")
    }
}

private val Panel = Color(0xFF16202A)
private val Raised = Color(0xFF26313D)
private val Ink = Color(0xFFE9EEF4)
private val Muted = Color(0xFFAEBBC9)
private const val MAX_POINTS = 6

/** Version numbers and sizes keep their order inside Arabic text. */
private fun ltr(s: String) = "\u2066$s\u2069"

/** Put it once at the end of the app's root. [notice] = false hides the small notice (for example while the app is locked). */
@Composable
fun UpdateLayer(appName: String, notice: Boolean = true) {
    val lang = Settings.lang()
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Updater.news(ctx, unseen = true)?.let { UpdateState.offerNews(it) } }
    CompositionLocalProvider(LocalLayoutDirection provides if (lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
        if (UpdateState.open) UpdateWindow(appName, lang) else if (notice) UpdateNotice(lang)
    }
}

@Composable
private fun AppIcon(size: Dp) {
    val ctx = LocalContext.current
    val icon = remember { runCatching { ctx.packageManager.getApplicationIcon(ctx.packageName).toBitmap(192, 192).asImageBitmap() }.getOrNull() }
    icon?.let { Image(it, null, Modifier.size(size).clip(RoundedCornerShape(size / 4))) }
}

/** Small bar at the bottom. It never takes the focus of the remote and goes away by itself. */
@Composable
private fun UpdateNotice(lang: String) {
    val ctx = LocalContext.current
    val info = UpdateState.offer
    val news = UpdateState.news
    if (info == null && news == null) return
    val a = adaptive()
    val step = UpdateState.step
    if (info == null || step != UpdateState.Step.LOADING) LaunchedEffect(info?.build, news?.version, step) {
        delay(20_000)
        if (info != null) Updater.snooze(ctx, info) else Updater.newsSeen(ctx)
        UpdateState.clear()
    }
    val title: String
    val sub: String
    when {
        info == null -> { title = "${T.titleDone.get(lang)}: ${ltr(news!!.version)}"; sub = T.kept.get(lang) }
        step == UpdateState.Step.LOADING -> { title = "${T.titleLoading.get(lang)}: ${ltr("${(UpdateState.progress * 100).toInt()}%")}"; sub = T.goOn.get(lang) }
        step == UpdateState.Step.READY -> { title = "${T.titleReady.get(lang)}: ${ltr(info.version)}"; sub = T.kept.get(lang) }
        else -> { title = "${T.titleNew.get(lang)}: ${ltr(info.version)}"; sub = T.tapShow.get(lang) }
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().shadow(12.dp, RoundedCornerShape(20.dp)).background(Raised, RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp).testTag("update-notice"),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(40.dp)
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = a.text(15f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(sub, color = Muted, fontSize = a.text(13f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = { UpdateState.openWindow() }, modifier = Modifier.focusRing()) {
                Text((if (info == null) T.whatsNew else T.show).get(lang), color = Settings.color("accentColor"), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun UpdateWindow(appName: String, lang: String) {
    val ctx = LocalContext.current
    val info = UpdateState.offer
    val news = UpdateState.news
    if (info == null && news == null) return
    val step = UpdateState.step
    val forced = info != null && info.forced(BuildConfig.VERSION_CODE)
    val later = {
        if (info == null) { Updater.newsSeen(ctx); UpdateState.clear() }
        else if (step == UpdateState.Step.LOADING) UpdateState.closeWindow()
        else { Updater.snooze(ctx, info); UpdateState.clear() }
    }
    val a = adaptive()
    val sheet = a.width == WidthClass.Compact && !a.isTv
    // a phone held sideways: tighter, all buttons in one row, so that the points keep their room
    val low = a.height == HeightClass.Compact && !a.isTv
    // the remote starts on the main button (the window needs a moment before it can take focus)
    val first = remember { FocusRequester() }
    LaunchedEffect(step) { delay(150); runCatching { first.requestFocus() } }

    Dialog(
        onDismissRequest = { if (!forced) later() },
        properties = DialogProperties(dismissOnBackPress = !forced, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().padding(if (sheet || low) 12.dp else 24.dp), contentAlignment = if (sheet) Alignment.BottomCenter else Alignment.Center) {
            val shape = RoundedCornerShape(28.dp)
            Column(
                Modifier.widthIn(max = if (low) 680.dp else 570.dp).fillMaxWidth().background(Panel, shape).padding(horizontal = 24.dp, vertical = if (low) 14.dp else 24.dp).testTag("update-window"),
                verticalArrangement = Arrangement.spacedBy(if (low) 8.dp else 14.dp),
            ) {
                val title = when {
                    info == null -> T.titleDone
                    step == UpdateState.Step.LOADING -> T.titleLoading
                    step == UpdateState.Step.READY -> T.titleReady
                    forced -> T.titleMust
                    else -> T.titleNew
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(if (low) 44.dp else 56.dp)
                    Column {
                        Text("$appName · ${title.get(lang)}", color = Muted, fontSize = a.text(14f))
                        if (info?.trial ?: news!!.trial) Text(T.trial.get(lang), color = Color(0xFFF6C48A), fontSize = a.text(14f), fontWeight = FontWeight.SemiBold)
                        Text(ltr(info?.version ?: news!!.version), color = Color.White, fontSize = a.text(if (low) 22f else 28f), fontWeight = FontWeight.Bold)
                    }
                }
                val sub = when {
                    info == null -> T.kept.get(lang)
                    step == UpdateState.Step.READY -> T.readyHint.get(lang)
                    step == UpdateState.Step.LOADING -> T.goOn.get(lang)
                    step == UpdateState.Step.FAILED -> T.failed.get(lang)
                    forced -> T.must.get(lang)
                    else -> "${T.have.get(lang)} ${ltr(BuildConfig.VERSION_NAME)}" +
                        if (info.size > 0) " · ${T.size.get(lang)} ${ltr(String.format(Locale.US, "%.0f MB", info.size / 1e6))}" else ""
                }
                Text(sub, color = if (step == UpdateState.Step.FAILED && info != null) Color(0xFFFFB4A9) else Muted, fontSize = a.text(14f))
                if (info != null && step == UpdateState.Step.LOADING) {
                    LinearProgressIndicator(
                        progress = { UpdateState.progress }, color = Settings.color("accentColor"), trackColor = Raised,
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    )
                }
                val points = remember(info, news, lang) {
                    if (info != null) UpdateNotes.parse(info.note(lang), BuildConfig.VERSION_NAME) else UpdateNotes.parse(news!!.note(lang), news.from)
                }
                Points(points, lang)
                val canSkip = info != null && !forced && step == UpdateState.Step.OFFER
                val skip = { Updater.skip(ctx, info!!); UpdateState.clear() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (info == null) MainButton(T.ok.get(lang), first) { later() }
                    else {
                        if (step != UpdateState.Step.LOADING) {
                            val t = when (step) { UpdateState.Step.READY -> T.install; UpdateState.Step.FAILED -> T.retry; else -> T.update }
                            MainButton(t.get(lang), first) { UpdateState.start(ctx) }
                        }
                        if (!forced) Button(
                            onClick = { later() },
                            modifier = Modifier.weight(1f).focusRing().let { if (step == UpdateState.Step.LOADING) it.focusRequester(first) else it },
                            colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = Ink),
                        ) { Text((if (step == UpdateState.Step.LOADING) T.hide else T.later).get(lang), maxLines = 1) }
                        if (low && canSkip) TextButton(onClick = skip, modifier = Modifier.focusRing()) { Text(T.skip.get(lang), color = Muted, maxLines = 1) }
                    }
                }
                if (!low && canSkip) {
                    TextButton(onClick = skip, modifier = Modifier.align(Alignment.CenterHorizontally).focusRing()) {
                        Text(T.skip.get(lang), color = Muted, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.MainButton(text: String, focus: FocusRequester, onClick: () -> Unit) {
    val accent = Settings.color("accentColor")
    Button(
        onClick = onClick, modifier = Modifier.weight(1.6f).focusRing().focusRequester(focus).testTag("update-main"),
        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = if (accent.luminance() > 0.35f) Color(0xFF07131D) else Color.White),
    ) { Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** The changes as short points: kind, then one sentence. Long lists end with "and more changes", small windows scroll. */
@Composable
private fun ColumnScope.Points(points: List<Note>, lang: String) {
    if (points.isEmpty()) return
    val a = adaptive()
    Column(
        Modifier.weight(1f, fill = false).heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        points.take(MAX_POINTS).forEach { n ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val c = when (n.kind) {
                    NoteKind.NEW -> Color(0xFF8FE3B0)
                    NoteKind.BETTER -> Color(0xFF9CC9FF)
                    NoteKind.FIXED -> Color(0xFFF6C48A)
                    NoteKind.OTHER -> Muted
                }
                Mark(n.kind, c)
                if (n.kind != NoteKind.OTHER) Text(T.kind(n.kind).get(lang), color = c, fontSize = a.text(14f), fontWeight = FontWeight.SemiBold, modifier = Modifier.widthIn(min = if (a.isTv) 76.dp else 58.dp))
                Text(n.text, color = Ink, fontSize = a.text(15f), modifier = Modifier.weight(1f))
            }
        }
        if (points.size > MAX_POINTS) Text(T.more.get(lang), color = Muted, fontSize = a.text(14f))
    }
}

/** Plus, arrow up, check mark or dot, drawn (no symbol fonts: old TVs show empty boxes). */
@Composable
private fun Mark(kind: NoteKind, color: Color) = Canvas(Modifier.padding(top = 4.dp).size(14.dp)) {
    val w = size.width
    val s = 2.dp.toPx()
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, Offset(x1 * w, y1 * w), Offset(x2 * w, y2 * w), s, StrokeCap.Round)
    when (kind) {
        NoteKind.NEW -> { line(.5f, .1f, .5f, .9f); line(.1f, .5f, .9f, .5f) }
        NoteKind.BETTER -> { line(.5f, .1f, .5f, .9f); line(.15f, .45f, .5f, .1f); line(.85f, .45f, .5f, .1f) }
        NoteKind.FIXED -> { line(.08f, .55f, .38f, .85f); line(.38f, .85f, .92f, .2f) }
        NoteKind.OTHER -> drawCircle(color, w * .16f)
    }
}
