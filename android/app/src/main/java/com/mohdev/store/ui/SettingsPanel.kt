// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mohdev.store.core.AppLog
import com.mohdev.store.core.FBool
import com.mohdev.store.core.FChoice
import com.mohdev.store.core.FColor
import com.mohdev.store.core.FInt
import com.mohdev.store.core.FText
import com.mohdev.store.core.Field
import com.mohdev.store.core.LanServer
import com.mohdev.store.core.Schema
import com.mohdev.store.core.Settings
import com.mohdev.store.core.Stats
import com.mohdev.store.core.Tri
import com.mohdev.store.core.Words
import com.mohdev.store.core.adaptive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed class Item {
    class Header(val text: String) : Item()
    class FieldItem(val f: Field, val first: Boolean) : Item()
    class Info(val text: String) : Item()
    class Action(val label: Tri, val run: () -> Unit) : Item()
}


/** The settings page, generated from [Schema]; changes apply at once. D-pad: up/down = move, left/right = change, OK = toggle. */
@Composable
fun SettingsPanel(modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    val lang = Settings.lang()
    val a = adaptive()
    val p = LocalPalette.current
    val first = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (a.isTv) { delay(80); runCatching { first.requestFocus() } } }

    val rows = buildList<Item> {
        var g: Tri? = null
        var firstDone = false
        for (f in Schema.fields) {
            if (f.group != g) { g = f.group; add(Item.Header(f.group.get(lang))) }
            val isFirst = !firstDone && f !is FText
            add(Item.FieldItem(f, isFirst)); if (isFirst) firstDone = true
            if (f.key == "lanServer" && LanServer.url.isNotEmpty()) add(Item.Info("${Words.lanOpen.get(lang)}\n${LanServer.url}"))
        }
        add(Item.Header(Words.info.get(lang)))
        add(Item.Action(Words.checkSelf) {
            status = "…"
            scope.launch { status = if (checkSelf(ctx)) "" else Words.selfUpToDate.get(lang) }
        })
        // the name of this device in the dashboard; a tap copies it, to send it to the developer
        val code = Stats.code
        if (code.isNotEmpty()) add(Item.Action(Words.deviceCode.let { Tri("${it.ar}: ${keepLtr(code)}", "${it.en}: $code", "${it.de}: $code") }) {
            clipboard.setText(AnnotatedString(code)); status = Words.copied.get(lang)
        }) else add(Item.Info("${Words.deviceCode.get(lang)}: ${(if (Settings.bool("stats")) Words.codeLater else Words.codeOff).get(lang)}"))
        add(Item.Action(Words.viewLog) { Nav.showLog = true })
        add(Item.Action(Words.clearLog) { AppLog.clear(); status = Words.done.get(lang) })
        add(Item.Action(Words.reset) { Settings.resetAll(); status = Words.done.get(lang) })
        add(Item.Info(Words.privacy.get(lang)))
    }

    Column(modifier.fillMaxHeight().padding(horizontal = a.padH, vertical = if (a.isTv) a.padV else 12.dp)) {
        Title(Words.settings.get(lang))
        if (status.isNotEmpty()) Text(status, color = p.accent, fontSize = 14.sp)
        Spacer(Modifier.size(8.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(rows) { item ->
                when (item) {
                    is Item.Header -> Text(item.text, color = p.accent, fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp))
                    is Item.Info -> Text(item.text, color = p.dim, fontSize = 13.sp)
                    is Item.Action -> ActionRow(item.label.get(lang), item.run)
                    is Item.FieldItem -> FieldRow(item.f, lang, if (item.first) Modifier.focusRequester(first) else Modifier)
                }
            }
        }
    }
}

@Composable
private fun RowShell(modifier: Modifier, onTap: () -> Unit, onKey: (Key) -> Boolean, content: @Composable RowScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val p = LocalPalette.current
    val ring = if (p.dark) focusColor() else p.accent
    Row(
        modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.hasFocus }
            .onKeyEvent { e -> if (e.type == KeyEventType.KeyDown) onKey(e.key) else false }
            .clickable(onClick = onTap)
            // the row the remote is on: thick ring + tinted fill (setting "focusColor"), never just a faint shade
            .background(if (focused) ring.copy(alpha = 0.20f) else p.panel, RoundedCornerShape(10.dp))
            .border(if (focused) FocusRingWidth else 1.dp, if (focused) ring else p.line, RoundedCornerShape(10.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) { content() }
}

@Composable
private fun ActionRow(label: String, run: () -> Unit) {
    RowShell(Modifier, run, { false }) {
        Text(label, color = LocalPalette.current.accent, fontSize = 16.sp)
    }
}

@Composable
private fun FieldRow(f: Field, lang: String, modifier: Modifier) {
    val label = f.label.get(lang)
    val p = LocalPalette.current
    if (f is FText) {
        var focused by remember { mutableStateOf(false) }
        Column(modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }) {
            Text(label, color = if (focused) p.accent else p.dim, fontSize = 13.sp)
            OutlinedTextField(
                value = Settings.str(f.key),
                onValueChange = { Settings.set(f.key, it) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        return
    }
    val value = Settings.str(f.key)
    fun adjust(dir: Int): Boolean {
        when (f) {
            is FInt -> Settings.set(f.key, (value.toInt() + dir * f.step).coerceIn(f.min, f.max).toString())
            is FBool -> Settings.set(f.key, (value != "true").toString())
            is FChoice -> {
                val i = f.options.indexOfFirst { it.first == value }.coerceAtLeast(0)
                Settings.set(f.key, f.options[(i + dir + f.options.size) % f.options.size].first)
            }
            is FColor -> {
                val all = Schema.palette
                val i = all.indexOf(value.uppercase())
                Settings.set(f.key, all[if (i < 0) 0 else (i + dir + all.size) % all.size])
            }
            is FText -> return false
        }
        return true
    }
    RowShell(modifier, { adjust(1) }, { k ->
        when {
            k == Key.DirectionRight -> adjust(1)
            k == Key.DirectionLeft -> adjust(-1)
            else -> false
        }
    }) {
        Text(label, color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        when (f) {
            is FColor -> {
                Box(Modifier.size(22.dp).background(Settings.color(f.key), RoundedCornerShape(6.dp)).border(1.dp, p.dim, RoundedCornerShape(6.dp)))
                Spacer(Modifier.size(8.dp))
                Text(keepLtr(value), color = p.dim, fontSize = 13.sp)
            }
            is FBool -> Switch(value == "true", null, colors = SwitchDefaults.colors(checkedTrackColor = p.go, checkedThumbColor = Color.White))
            is FChoice -> Text("‹ ${f.options.first { it.first == value }.second.get(lang)} ›", color = p.accent, fontSize = 15.sp)
            is FInt -> Text("‹ $value${f.unit} ›", color = p.accent, fontSize = 15.sp)
            is FText -> {}
        }
    }
}
