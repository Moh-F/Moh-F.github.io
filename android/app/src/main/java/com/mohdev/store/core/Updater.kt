// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
// SHARED UPDATE SYSTEM: the source is Moh-F/App-Template, other apps hold a copy (scripts/sync-updater.py). Do not edit a copy.
package com.mohdev.store.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import com.mohdev.store.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

data class UpdateInfo(
    val version: String, val build: Int, val minBuild: Int, val mandatory: Boolean,
    val notes: Map<String, String>, val url: String, val sha256: String,
    /** bytes, 0 = not in the manifest */
    val size: Long = 0,
    /** a trial build, only ever offered to the owner's test devices */
    val trial: Boolean = false,
) {
    fun forced(currentBuild: Int) = mandatory || currentBuild < minBuild
    fun note(lang: String) = notes[lang] ?: notes["en"] ?: ""
}

/** What the running version brought: kept when the update starts, shown after it. */
data class UpdateNews(val version: String, val from: String, val notes: Map<String, String>, val trial: Boolean = false) {
    fun note(lang: String) = notes[lang] ?: notes["en"] ?: ""
}

/**
 * Updates via GitHub Releases. The APK is signed with the SAME key as the installed one,
 * so Android installs it over the old version and keeps all data.
 */
object Updater {
    /** UPDATE_URL is empty in every real build; only the emulator test of the updater sets it, in a debug build. */
    private val manifestUrl get() = if (BuildConfig.DEBUG && BuildConfig.UPDATE_URL.isNotEmpty()) BuildConfig.UPDATE_URL else
        "https://github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest/download/latest.json"

    /** Set by an app with one APK per CPU: names in the manifest's "assets", the first one found is taken. */
    @Volatile var platforms: List<String> = listOf("android")

    /**
     * Set by an app whose releases go out step by step: may this device take [version] already? Runs in the background.
     * Only asked when the app looks by itself, never for required updates, trials or "check now".
     */
    @Volatile var mayTake: (version: String) -> Boolean = { true }

    /** Pure and unit-tested. Returns null if there is nothing newer for any of the [platforms]. */
    fun parse(json: String, currentBuild: Int, vararg platforms: String = arrayOf("android")): UpdateInfo? = runCatching {
        val j = JSONObject(json)
        val build = j.getInt("build")
        if (build <= currentBuild) return null
        val assets = j.getJSONObject("assets")
        val asset = platforms.firstNotNullOfOrNull { assets.optJSONObject(it) } ?: return null
        val notes = j.optJSONObject("notes")?.let { n -> n.keys().asSequence().associateWith { n.getString(it) } } ?: emptyMap()
        UpdateInfo(
            j.getString("version"), build, j.optInt("minBuild", 0), j.optBoolean("mandatory", false),
            notes, asset.getString("url"), asset.getString("sha256").lowercase(), asset.optLong("size", 0),
            j.optBoolean("trial", false),
        )
    }.getOrNull()

    /** [auto]: the app looks by itself ([mayTake] is asked), not the user. */
    suspend fun check(ctx: Context, ignoreSnooze: Boolean = false, auto: Boolean = false): UpdateInfo? = withContext(Dispatchers.IO) {
        val trial = async { trialUrl(ctx)?.let { u -> runCatching { fetch(u) }.getOrNull()?.takeIf { it.trial } } }
        val stable = runCatching { fetch(manifestUrl) }.onFailure { AppLog.w("update", "check failed: ${it.message}") }.getOrNull()
        val info = newest(stable, trial.await()) ?: return@withContext null
        when {
            info.forced(BuildConfig.VERSION_CODE) -> info
            !ignoreSnooze && isSnoozed(ctx, info.build) -> null
            auto && !info.trial && !mayTake(info.version) -> { AppLog.i("update", "v${info.version} goes out step by step: not this device yet"); null }
            else -> info
        }
    }

    /** The higher build wins, so a test device also gets a release that is newer than its trial. */
    fun newest(stable: UpdateInfo?, trial: UpdateInfo?): UpdateInfo? =
        if (stable == null || (trial != null && trial.build > stable.build)) trial else stable

    /**
     * Trial builds: the dashboard answers with a manifest only for the owner's test devices, 204 for everybody else.
     * Any other answer or none counts as "no trial". Not asked when the user turned the statistics off (it sends the same id).
     */
    private fun trialUrl(ctx: Context): String? = when {
        BuildConfig.DEBUG && BuildConfig.UPDATE_URL.isNotEmpty() -> BuildConfig.UPDATE_URL.replace("latest.json", "trial.json")
        BuildConfig.DASH_URL.isEmpty() || !Settings.bool("stats") -> null
        else -> "${BuildConfig.DASH_URL}/v1/trial?app=${BuildConfig.DASH_APP}&id=${Stats.id(ctx)}&build=${BuildConfig.VERSION_CODE}"
    }

    private fun fetch(url: String): UpdateInfo? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 5000
        c.setRequestProperty("User-Agent", "${BuildConfig.GITHUB_REPO}/${BuildConfig.VERSION_NAME}")
        if (c.responseCode != 200) return null
        return parse(c.inputStream.bufferedReader().use { it.readText() }, BuildConfig.VERSION_CODE, *platforms.toTypedArray())
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("updater", Context.MODE_PRIVATE)
    fun snooze(ctx: Context, i: UpdateInfo) = prefs(ctx).edit()
        .putInt("snooze_build", i.build).putLong("snooze_until", System.currentTimeMillis() + 24 * 3600_000L).apply()
    fun skip(ctx: Context, i: UpdateInfo) = prefs(ctx).edit().putInt("skip_build", i.build).apply()
    private fun isSnoozed(ctx: Context, build: Int): Boolean {
        val p = prefs(ctx)
        if (p.getInt("skip_build", -1) == build) return true
        return p.getInt("snooze_build", -1) == build && System.currentTimeMillis() < p.getLong("snooze_until", 0)
    }

    /** Downloads and verifies SHA-256; a complete earlier download is used again. [onProgress] receives 0f..1f. */
    suspend fun download(ctx: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File = downloading.withLock { withContext(Dispatchers.IO) {
        require(info.url.startsWith("https://") || (BuildConfig.DEBUG && BuildConfig.UPDATE_URL.isNotEmpty())) { "update url must be https" }
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "update-${info.build}.apk")
        if (out.length() > 0 && sha256(out) == info.sha256) { onProgress(1f); return@withContext out }
        dir.listFiles()?.forEach { it.delete() }
        val c = URL(info.url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 20_000
        val total = c.contentLengthLong
        val md = MessageDigest.getInstance("SHA-256")
        c.inputStream.use { ins ->
            out.outputStream().use { os ->
                val buf = ByteArray(32 * 1024)
                var got = 0L
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    os.write(buf, 0, n); md.update(buf, 0, n); got += n
                    if (total > 0) onProgress(got.toFloat() / total)
                }
            }
        }
        if (hex(md) != info.sha256) {
            out.delete()
            throw IllegalStateException("checksum mismatch")
        }
        out
    } }

    /** The background download and the one from the window never write the same file at once. */
    private val downloading = Mutex()

    private fun hex(md: MessageDigest) = md.digest().joinToString("") { "%02x".format(Locale.US, it) }

    private fun sha256(f: File): String = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        hex(md)
    }.getOrDefault("")

    /** Called right before an install: the new version shows these notes once it runs. */
    fun remember(ctx: Context, i: UpdateInfo) {
        val n = JSONObject().apply { i.notes.forEach { (k, v) -> put(k, v) } }
        // commit, not apply: the process may end with the install
        prefs(ctx).edit().putInt("news_build", i.build).putString("news_version", i.version)
            .putString("news_from", BuildConfig.VERSION_NAME).putString("news_notes", n.toString()).putBoolean("news_seen", false).putBoolean("news_trial", i.trial).commit()
    }

    /** What the running version brought, null when it was not installed by the app itself. [unseen]: only if not shown yet. */
    fun news(ctx: Context, unseen: Boolean = false): UpdateNews? = runCatching {
        val p = prefs(ctx)
        if (p.getInt("news_build", -1) != BuildConfig.VERSION_CODE) return null
        if (unseen && p.getBoolean("news_seen", false)) return null
        val n = JSONObject(p.getString("news_notes", "{}")!!)
        UpdateNews(p.getString("news_version", "")!!, p.getString("news_from", "")!!, n.keys().asSequence().associateWith { n.getString(it) }, p.getBoolean("news_trial", false))
    }.getOrNull()

    fun newsSeen(ctx: Context) = prefs(ctx).edit().putBoolean("news_seen", true).apply()

    /** Opens the system installer. Same signature + higher versionCode = update in place, data kept. */
    fun install(ctx: Context, info: UpdateInfo, apk: File) {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        remember(ctx, info)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
