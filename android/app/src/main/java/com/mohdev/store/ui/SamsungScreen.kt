// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.mohdev.store.core.AppLog
import com.mohdev.store.core.Device
import com.mohdev.store.core.SamsungFinder
import com.mohdev.store.core.SamsungInstaller
import com.mohdev.store.core.SamsungRules
import com.mohdev.store.core.SamsungTv
import com.mohdev.store.core.SamsungWords
import com.mohdev.store.core.StoreApp
import com.mohdev.store.core.TvPhase
import com.mohdev.store.core.TvProblem
import com.mohdev.store.core.TvStep
import com.mohdev.store.core.Words
import com.mohdev.store.core.adaptive

/** Installs one app on a Samsung TV: find the TV, prepare it once, install. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SamsungScreen(app: StoreApp) {
    val ctx = LocalContext.current
    val a = adaptive()
    val p = LocalPalette.current
    val s = SamsungInstaller
    val tv = s.chosen
    val task = s.task?.takeIf { it.slug == app.slug }
    val step = tv?.let { SamsungRules.step(it) }
    val start = rememberStartFocus("${app.slug} ${s.searching} ${tv?.ip} $step ${task?.phase}")
    LaunchedEffect(app.slug) { s.clear(); if (s.chosen == null) s.find(ctx) else s.recheck(ctx) }
    val view = LocalView.current
    val busy = s.task?.running == true
    DisposableEffect(busy) { view.keepScreenOn = busy; onDispose { view.keepScreenOn = false } }

    Page {
        item(key = "top") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!a.isTv) IconTap(Icons.back, Words.back.now(), { Nav.back() })
                AppIcon(app, 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(app.name.now(), color = p.text, fontSize = a.text(18f), fontWeight = FontWeight.Bold)
                    Dim(SamsungWords.title.now())
                }
            }
        }

        item(key = "tv") { Title(SamsungWords.yourTv.now()) }
        if (s.searching) item(key = "searching") { Dim(SamsungWords.searching.now(), base = 15f) }
        else {
            if (s.tvs.isEmpty()) item(key = "none") { Dim(SamsungWords.none.now(), base = 15f) }
            else if (tv == null) item(key = "choose") { Dim(SamsungWords.choose.now(), base = 15f) }
            for (t in s.tvs) item(key = "tv-${t.ip}") {
                TvRow(t, t.ip == tv?.ip, if (task?.running == true && t.ip == tv?.ip || tv == null && t == s.tvs.first()) Modifier.focusRequester(start) else Modifier) { if (!busy) { s.clear(); s.choose(ctx, t) } }
            }
            if (s.silent) item(key = "silent") { Text(SamsungWords.problem(TvProblem.NOT_FOUND).now(), color = p.bad, fontSize = a.text(14f)) }
            if (s.tvs.isEmpty() || tv == null || s.noAnswer) item(key = "address") { AddressRow() }
            if (!busy) item(key = "again") { Pill(SamsungWords.searchAgain.now(), { s.clear(); s.findAll() }, if (s.tvs.isEmpty()) Modifier.focusRequester(start) else Modifier, Look.PLAIN, small = true) }
        }

        if (!s.searching && tv != null && step != null && step != TvStep.READY) {
            item(key = "prepare") { Title(SamsungWords.prepare.now()) }
            if (step == TvStep.OTHER_HOST) item(key = "host") { Dim(SamsungWords.wrongHost.now().replace("{ip}", keepLtr(tv.host ?: "")), base = 14f) }
            item(key = "steps") { Steps(tv.me.ifEmpty { SamsungFinder.myAddress() ?: "" }) }
            item(key = "check") { Pill(SamsungWords.check.now(), { s.recheck(ctx) }, Modifier.focusRequester(start)) }
        }

        if (!s.searching && tv != null && step == TvStep.READY) {
            item(key = "install") {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        task == null -> {
                            Text("✓ ${SamsungWords.ready.now()}", color = p.go, fontSize = a.text(15f), fontWeight = FontWeight.SemiBold)
                            if (!busy) Pill(SamsungWords.button.now(), { s.install(ctx, app) }, Modifier.focusRequester(start))
                        }
                        task.running -> {
                            val percent = (task.progress * 100).toInt()
                            Text(SamsungWords.phase(task.phase).now() + if (percent > 0) " ${keepLtr("$percent%")}" else "", color = p.text, fontSize = a.text(15f))
                            Line(task.progress)
                        }
                        task.phase == TvPhase.DONE -> {
                            Text("✓ ${SamsungWords.done.now()}", color = p.go, fontSize = a.text(16f), fontWeight = FontWeight.Bold)
                            Pill(SamsungWords.open.now(), { s.open() }, Modifier.focusRequester(start))
                        }
                        else -> {
                            val problem = task.problem ?: TvProblem.OTHER
                            Text(SamsungWords.problem(problem).now(), color = p.bad, fontSize = a.text(15f), lineHeight = a.text(24f))
                            if (problem == TvProblem.OTHER && task.detail.isNotBlank()) Dim("${SamsungWords.answer.now()}: ${keepLtr(task.detail)}")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (problem == TvProblem.PERMIT) PermitButton()
                                if (problem != TvProblem.UNSIGNED && problem != TvProblem.OTHER_TV && problem != TvProblem.EXPIRED)
                                    Pill(Words.retry.now(), { s.install(ctx, app) }, Modifier.focusRequester(start))
                                else if (app.guide != null) Pill(Words.guide.now(), { Device.browse(ctx, app.guide) }, Modifier.focusRequester(start), Look.PLAIN)
                            }
                        }
                    }
                }
            }
            // the address of the TV was right, but it still belongs to somebody else
            if (task?.problem == TvProblem.REFUSED) item(key = "steps-again") { Steps(tv.me) }
        }
    }
}

@Composable
private fun TvRow(tv: SamsungTv, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Tap(onClick, modifier.fillMaxWidth(), border = if (chosen) p.go else p.line) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tv.name, color = p.text, fontSize = adaptive().text(16f), fontWeight = FontWeight.SemiBold)
                Dim(keepLtr(listOf(tv.model, tv.ip).filter { it.isNotEmpty() }.joinToString(" · ")))
            }
            if (chosen) Text("✓", color = p.go, fontSize = adaptive().text(18f), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AddressRow() {
    val ctx = LocalContext.current
    var ip by rememberSaveable { mutableStateOf("") }
    val ok = SamsungRules.isAddress(ip)
    fun go() { if (ok) SamsungInstaller.typed(ctx, ip) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                ip, { v -> ip = v.replace(',', '.').filter { it in '0'..'9' || it == '.' }.take(15) }, Modifier.weight(1f, fill = false).widthIn(max = 320.dp),
                label = { Text(SamsungWords.address.now()) }, singleLine = true, textStyle = TextStyle(textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { go() }),
            )
            Pill(SamsungWords.connect.now(), { go() }, look = if (ok) Look.MAIN else Look.PLAIN, small = true)
        }
        if (SamsungInstaller.noAnswer) Text(SamsungWords.noAnswer.now(), color = LocalPalette.current.bad, fontSize = adaptive().text(14f))
    }
}

@Composable
private fun Steps(address: String) {
    val a = adaptive()
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().background(p.panel, RoundedCornerShape(16.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SamsungWords.steps.forEachIndexed { i, t ->
            Row {
                Text("${i + 1}", color = p.accent, fontSize = a.text(16f), fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(t.now(), color = p.text, fontSize = a.text(15f), lineHeight = a.text(23f))
                    if (i == 2) Text(address, color = p.go, fontSize = a.text(26f), fontWeight = FontWeight.Bold, style = TextStyle(textDirection = TextDirection.Ltr))
                }
            }
        }
        Dim(SamsungWords.keepAddress.now())
    }
}

/** Some TVs want device-profile.xml of the certificate before they accept an app signed with it. */
@Composable
private fun PermitButton() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var saved by remember { mutableStateOf<Boolean?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) saved = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { SamsungInstaller.savePermit(ctx, it.readBytes()) } }.getOrDefault(false)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Android TVs often have no file picker
        Pill(SamsungWords.permit.now(), { runCatching { pick.launch(arrayOf("*/*")) }.onFailure { AppLog.w("samsung", "file picker: ${it.message}") } }, look = Look.PLAIN)
        saved?.let { ok -> Text((if (ok) SamsungWords.permitSaved else SamsungWords.permitWrong).now(), color = if (ok) p.go else p.bad, fontSize = adaptive().text(14f)) }
    }
}
