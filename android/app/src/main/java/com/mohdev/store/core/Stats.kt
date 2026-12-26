// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mohdev.store.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Usage statistics without personal data + remote control from the shared dashboard of all apps (Cloudflare, see the
 * repository Moh-F/Apps-Dashboard). Sends at start and every 12 h: random id and fingerprint ([DeviceId]), version,
 * device type/model, Android version, language, number of errors. Off with the setting "stats". The answer can carry
 * the permanent code of this device, a message from the developer, a minimum version (forced update), feature switches
 * or a block of this device.
 * Errors (message, stack trace, the last log lines before it, all redacted by [Redact]) are sent to /v1/report about a
 * minute after they happen, or with the next ping after a crash, so the developer can see and fix them.
 */
object Stats {
    // address and app name come from gradle.properties (DASH_URL) and app/build.gradle.kts (DASH_APP)
    private val URL_BASE = BuildConfig.DASH_URL.trimEnd('/')
    private val APP = BuildConfig.DASH_APP

    var message by mutableStateOf<String?>(null)
    var warn by mutableStateOf(false)
    var minBuild by mutableStateOf(0)
    var blocked by mutableStateOf(false)
    /** the permanent code of this device, "" until the dashboard gave one */
    var code by mutableStateOf("")
        private set
    /** feature switches from the dashboard (unknown = on) */
    var flags by mutableStateOf<Map<String, Boolean>>(emptyMap())
    fun flag(name: String) = flags[name] ?: true
    /**
     * A new feature that is rolled out step by step from the dashboard (test devices, 10 %, 25 %, 50 %, everyone).
     * Off until the dashboard turns it on for this device; the last answer also counts for starts without internet.
     * Once everyone has it, remove this check from the code first and only then the switch from the dashboard.
     */
    fun newFeature(ctx: Context, name: String) = flags[name] ?: (name in (prefs(ctx).getStringSet("featuresOn", null) ?: emptySet()))
    private var messageId = ""
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var reportJob: Job? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("stats", Context.MODE_PRIVATE)

    fun id(ctx: Context): String = DeviceId.id(ctx)

    /** At the start of the app, so that the states above are made on the main thread. */
    fun init(ctx: Context) { code = DeviceId.code(ctx) }

    private fun device(ctx: Context): JSONObject {
        val ui = ctx.resources.configuration
        val tv = (ui.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
        return JSONObject()
            .put("app", APP).put("id", id(ctx))
            .put("ver", BuildConfig.VERSION_NAME).put("build", BuildConfig.VERSION_CODE)
            .put("kind", if (tv) "tv" else if (ui.smallestScreenWidthDp >= 600) "tablet" else "phone")
            .put("model", "${Build.MANUFACTURER} ${Build.MODEL}".take(60)).put("android", Build.VERSION.RELEASE)
    }

    /** POST [body] to [path]; returns the answer, or null if the server did not answer 200 */
    private fun post(path: String, body: JSONObject): String? {
        val c = URL(URL_BASE + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000; c.readTimeout = 8000; c.doOutput = true; c.requestMethod = "POST"
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode != 200) return null
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    /** sends the error reports waiting on the device (kept until the dashboard accepted them) */
    fun sendReports(ctx: Context) {
        if (!Settings.bool("stats") || URL_BASE.isBlank()) return
        val pending = AppLog.pendingReports()
        if (pending.isEmpty()) return
        val arr = JSONArray()
        pending.forEach { runCatching { arr.put(JSONObject(it)) } }
        runCatching { if (post("/v1/report", device(ctx).put("reports", arr)) != null) AppLog.dropReports(pending) }
            .onFailure { Log.i("App/stats", "report failed: ${it.message}") }
    }

    /** errors are collected for a minute (one request for a burst of errors), then sent */
    @Synchronized fun reportSoon(ctx: Context) {
        if (reportJob?.isActive == true) return
        val app = ctx.applicationContext
        reportJob = scope.launch { delay(60_000); sendReports(app) }
    }

    private fun pingBody(ctx: Context, lang: String): JSONObject {
        val fp = DeviceId.fingerprints(ctx)
        return device(ctx).put("fp", fp.first).put("fp2", fp.second)   // put(name, null) leaves the field out
            .put("lang", lang).put("errors", AppLog.errorCount)
    }

    suspend fun ping(ctx: Context, lang: String) = withContext(Dispatchers.IO) {
        if (!Settings.bool("stats") || URL_BASE.isBlank()) return@withContext
        runCatching {
            var answer = post("/v1/ping", pingBody(ctx, lang)) ?: return@runCatching
            if (JSONObject(answer).optBoolean("newId")) {   // the id of another device, copied with its data
                AppLog.i("stats", "the id belongs to another device: own id")
                DeviceId.renew(ctx)
                answer = post("/v1/ping", pingBody(ctx, lang)) ?: return@runCatching
            }
            AppLog.errorCount = 0
            run {
                val o = JSONObject(answer)
                DeviceId.saveCode(ctx, o.optString("code"))
                code = DeviceId.code(ctx)
                minBuild = o.optInt("minBuild")
                blocked = o.optBoolean("blocked")
                flags = o.optJSONObject("flags")?.let { f -> f.keys().asSequence().associateWith { f.optBoolean(it, true) } } ?: emptyMap()
                prefs(ctx).edit().putStringSet("featuresOn", flags.filterValues { it }.keys.toSet()).apply()
                o.optJSONObject("message")?.let { m ->
                    val id = m.optString("id")
                    if (id.isNotBlank() && id != prefs(ctx).getString("seen", "")) {
                        fun t(k: String) = m.optString(k).takeIf { it.isNotBlank() && it != "null" }
                        val text = t(lang) ?: t("en") ?: t("ar") ?: t("de")
                        if (text != null) { messageId = id; warn = m.optString("level") == "warn"; message = text }
                    }
                }
            }
        }.onFailure { AppLog.i("stats", "ping failed: ${it.message}") }
        sendReports(ctx)
    }

    fun seen(ctx: Context) { prefs(ctx).edit().putString("seen", messageId).apply(); message = null }
}
