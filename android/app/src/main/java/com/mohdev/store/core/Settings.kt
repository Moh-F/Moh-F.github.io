// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.core.os.LocaleListCompat
import org.json.JSONObject
import java.util.Locale

/** Schema: ONE definition drives the TV settings panel AND the phone/browser control page. */
sealed class Field(val key: String, val group: Tri, val label: Tri)
class FInt(key: String, group: Tri, label: Tri, val def: Int, val min: Int, val max: Int, val step: Int = 1, val unit: String = "") : Field(key, group, label)
class FBool(key: String, group: Tri, label: Tri, val def: Boolean) : Field(key, group, label)
class FColor(key: String, group: Tri, label: Tri, val def: String) : Field(key, group, label)
class FChoice(key: String, group: Tri, label: Tri, val def: String, val options: List<Pair<String, Tri>>) : Field(key, group, label)
class FText(key: String, group: Tri, label: Tri, val def: String) : Field(key, group, label)

object Schema {
    private val gLook = Tri("المظهر", "Appearance", "Darstellung")
    private val gUpdates = Tri("التحديثات", "Updates", "Updates")
    private val gSelf = Tri("تحديث المتجر نفسه", "Updates of the store itself", "Updates des Stores selbst")
    private val gSystem = Tri("النظام", "System", "System")

    val fields: List<Field> = listOf(
        FChoice("theme", gLook, Tri("الثيم", "Theme", "Design"), "system",
            listOf("system" to Tri("مثل الجهاز", "Like the device", "Wie das Gerät"), "dark" to Tri("داكن", "Dark", "Dunkel"), "light" to Tri("فاتح", "Light", "Hell"))),
        FColor("accentColor", gLook, Tri("لون التمييز", "Accent color", "Akzentfarbe"), "#22D3EE"),
        FColor("focusColor", gLook, Tri("لون إطار الاختيار (الريموت)", "Selection ring (remote)", "Auswahlrahmen (Fernbedienung)"), "#FFD60A"),
        FChoice("language", gLook, Tri("اللغة", "Language", "Sprache"), "system",
            listOf("system" to Tri("لغة النظام", "System", "System"), "ar" to Tri("العربية", "العربية", "العربية"), "en" to Tri("English", "English", "English"), "de" to Tri("Deutsch", "Deutsch", "Deutsch"))),

        FChoice("appsUpdateMode", gUpdates, Tri("تحديث التطبيقات", "App updates", "App-Updates"), "notify",
            listOf("notify" to Tri("نبّهني", "Tell me", "Benachrichtigen"), "auto" to Tri("تلقائي", "Automatic", "Automatisch"), "off" to Tri("لا تفحص بالخلفية", "No background check", "Nicht im Hintergrund prüfen"))),
        FBool("wifiOnly", gUpdates, Tri("التحديث التلقائي عبر Wi-Fi فقط", "Automatic updates on Wi-Fi only", "Automatische Updates nur über WLAN"), true),
        // the store itself: keys of the shared update system (core/Updater.kt, core/SilentUpdate.kt)
        FBool("checkUpdates", gSelf, Tri("البحث عن إصدار جديد للمتجر", "Look for new versions of the store", "Nach neuen Store-Versionen suchen"), true),
        FChoice("updateMode", gSelf, Tri("طريقة تحديث المتجر", "How the store updates", "So aktualisiert sich der Store"), "silent",
            listOf("silent" to Tri("صامت، ثم شو الجديد", "Silent, then what's new", "Still, danach Neuerungen"), "prompt" to Tri("اسألني", "Ask me", "Nachfragen"))),

        FBool("showRibbon", gSystem, Tri("شريط رقم الإصدار", "Version ribbon", "Versionsband"), true),
        FBool("stats", gSystem, Tri("إحصاءات وتقارير الأخطاء مع كود الجهاز (بدون اسم أو حساب)", "Statistics and error reports with the device code (no name or account)", "Statistik und Fehlerberichte mit Gerätecode (ohne Namen oder Konto)"), true),
        FBool("lanServer", gSystem, Tri("التحكم من الهاتف وسجل الأخطاء (الشبكة المحلية)", "Phone control & log viewer (LAN)", "Handy-Steuerung & Log (LAN)"), false),
    )

    private val byKey = fields.associateBy { it.key }
    fun get(key: String): Field? = byKey[key]

    fun default(f: Field): String = when (f) {
        is FInt -> f.def.toString()
        is FBool -> f.def.toString()
        is FColor -> f.def
        is FChoice -> f.def
        is FText -> f.def
    }

    /** Returns a valid value or null if the input must be rejected. */
    fun sanitize(f: Field, raw: String): String? = when (f) {
        is FInt -> raw.toIntOrNull()?.coerceIn(f.min, f.max)?.toString()
        is FBool -> if (raw == "true" || raw == "false") raw else null
        is FColor -> if (Regex("^#[0-9a-fA-F]{6}$").matches(raw)) raw.uppercase() else null
        is FChoice -> if (f.options.any { it.first == raw }) raw else null
        is FText -> raw.take(300)
    }

    /** Color palette the TV remote cycles through (any hex is possible from the phone page). */
    val palette = listOf(
        "#22D3EE", "#38BDF8", "#818CF8", "#F472B6", "#EF4444", "#F59E0B", "#FFD60A", "#E8C766", "#34D399", "#10B981", "#FFFFFF",
    )
}

object Settings {
    private lateinit var prefs: SharedPreferences
    val values = mutableStateMapOf<String, String>()

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        // up to the first trial "updateMode" was the setting for the other apps
        prefs.getString("updateMode", null)?.takeIf { it in listOf("notify", "auto", "off") }?.let {
            prefs.edit().putString("appsUpdateMode", it).remove("updateMode").apply()
        }
        for (f in Schema.fields) {
            val stored = prefs.getString(f.key, null)
            values[f.key] = stored?.let { Schema.sanitize(f, it) } ?: Schema.default(f)
        }
    }

    fun str(key: String): String = values[key] ?: Schema.get(key)?.let { Schema.default(it) } ?: ""
    fun int(key: String): Int = str(key).toIntOrNull() ?: 0
    fun bool(key: String): Boolean = str(key) == "true"
    fun color(key: String): Color {
        val h = str(key).removePrefix("#")
        val v = h.toLongOrNull(16) ?: 0L
        return Color((0xFF000000L or v).toInt())
    }

    /** Effective UI language: ar / en / de. */
    fun lang(): String {
        val s = str("language")
        if (s == "ar" || s == "en" || s == "de") return s
        val l = Locale.getDefault().language
        return if (l == "ar" || l == "de") l else "en"
    }

    /** Validates and stores. Returns true if accepted. */
    fun set(key: String, raw: String, fromSystem: Boolean = false): Boolean {
        val f = Schema.get(key) ?: return false
        val v = Schema.sanitize(f, raw) ?: return false
        if (values[key] == v) return true
        values[key] = v
        prefs.edit().putString(key, v).apply()
        when (key) {
            "language" -> if (!fromSystem) applyLocale()
        }
        return true
    }

    /**
     * Android 13+: the system per-app language picker wins, mirror it into our setting without re-applying.
     * Older versions have no such picker, and AppCompat reads its stored language only when the activity starts:
     * here it would look like "system" and wipe the user's choice (half English, half Arabic screen on Fire TV).
     */
    fun syncFromSystem() {
        if (Build.VERSION.SDK_INT < 33) return
        val cur = AppCompatDelegate.getApplicationLocales()
        val l = if (cur.isEmpty) "system" else cur[0]?.language ?: "system"
        val v = if (l == "ar" || l == "en" || l == "de") l else "system"
        set("language", v, fromSystem = true)
    }

    /** Before Android 13, once the activity is up: our setting and the language AppCompat stored must be the same. */
    fun syncWithActivity() {
        if (Build.VERSION.SDK_INT >= 33) return
        val stored = AppCompatDelegate.getApplicationLocales().let { if (it.isEmpty) "system" else it[0]?.language ?: "system" }
        val mine = str("language")
        when {
            stored == mine -> {}
            // older versions of this code reset the setting to "system" at every start: take the user's real choice back
            mine == "system" -> set("language", stored, fromSystem = true)
            else -> applyLocale()
        }
    }

    fun applyLocale() {
        val tag = str("language")
        val list = if (tag == "system") LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
        AppCompatDelegate.setApplicationLocales(list)
    }

    fun resetAll() {
        for (f in Schema.fields) set(f.key, Schema.default(f))
    }

    fun toJson(): JSONObject = JSONObject().also { o -> Schema.fields.forEach { o.put(it.key, str(it.key)) } }

    /** Applies the keys present in [o]; unknown keys and invalid values are ignored. Returns the number applied. */
    fun applyJson(o: JSONObject): Int {
        var n = 0
        for (k in o.keys()) {
            if (set(k, o.opt(k)?.toString() ?: continue)) n++
        }
        return n
    }

    /** JSON description of the schema for the browser control page. */
    fun schemaJson(): String {
        val arr = org.json.JSONArray()
        for (f in Schema.fields) {
            val o = JSONObject()
            o.put("key", f.key)
            o.put("group", triJson(f.group))
            o.put("label", triJson(f.label))
            when (f) {
                is FInt -> { o.put("type", "int"); o.put("min", f.min); o.put("max", f.max); o.put("step", f.step); o.put("unit", f.unit) }
                is FBool -> o.put("type", "bool")
                is FColor -> o.put("type", "color")
                is FText -> o.put("type", "text")
                is FChoice -> {
                    o.put("type", "choice")
                    val opts = org.json.JSONArray()
                    f.options.forEach { (k, t) -> opts.put(JSONObject().put("value", k).put("label", triJson(t))) }
                    o.put("options", opts)
                }
            }
            arr.put(o)
        }
        return arr.toString()
    }

    private fun triJson(t: Tri) = JSONObject().put("ar", t.ar).put("en", t.en).put("de", t.de)
}
