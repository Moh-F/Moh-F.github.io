// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
// SHARED UPDATE SYSTEM: the source is Moh-F/App-Template, other apps hold a copy (scripts/sync-updater.py). Do not edit a copy.
package com.mohdev.store.core

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import com.mohdev.store.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Silent update (setting updateMode = "silent", the default): downloaded in the background, installed without a question
 * while nobody uses the app, and the next start says what is new.
 *
 * Android allows this from version 12 on when an app updates ITSELF and "Install unknown apps" is allowed for it. Everywhere
 * else (Fire OS, Android 11 and older, permission missing, three failures) the user gets the small notice instead.
 */
object SilentUpdate {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private const val RC = 7311
    private const val EVERY = 6 * 3_600_000L

    /** Set by the app: true while a restart would disturb (something plays, records, is being watched from outside). */
    @Volatile var busy: () -> Boolean = { false }
    @Volatile private var started = 0
    @Volatile private var staged: Pair<UpdateInfo, File>? = null
    @Volatile private var lastCheck = 0L

    fun enabled() = Settings.bool("checkUpdates") && Settings.str("updateMode") == "silent"

    fun possible(ctx: Context) = Build.VERSION.SDK_INT >= 31 && ctx.packageManager.canRequestPackageInstalls()

    /** From Application.onCreate. */
    fun init(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(a: Activity) { started++ }
        override fun onActivityStopped(a: Activity) {
            started = maxOf(0, started - 1)
            if (started == 0 && staged != null) scope.launch {
                delay(3000)   // a quick switch back must not meet a restarting app
                lock.withLock { installIfIdle(app) }
            }
        }
        override fun onActivityCreated(a: Activity, b: Bundle?) {}
        override fun onActivityResumed(a: Activity) {}
        override fun onActivityPaused(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    })

    /** Looks for an update when the app starts. Returns the one to tell the user about, null when there is none or it goes silently. */
    suspend fun checkAtStart(ctx: Context): UpdateInfo? {
        if (!Settings.bool("checkUpdates")) return null
        lastCheck = SystemClock.elapsedRealtime()
        val info = Updater.check(ctx, auto = true) ?: return null
        if (info.forced(BuildConfig.VERSION_CODE) || !takes(ctx, info)) return info
        scope.launch { prepare(ctx.applicationContext, info) }
        return null
    }

    /** For apps that run all the time without a window: call it often, it looks every 6 hours and installs when idle. */
    fun tick(ctx: Context) {
        if (!enabled() || !possible(ctx)) return
        val now = SystemClock.elapsedRealtime()
        if (staged == null && lastCheck != 0L && now - lastCheck < EVERY) return
        if (lock.isLocked) return
        scope.launch {
            if (staged != null) { lock.withLock { installIfIdle(ctx.applicationContext) }; return@launch }
            lastCheck = now
            val info = Updater.check(ctx, auto = true) ?: return@launch
            if (takes(ctx, info)) prepare(ctx.applicationContext, info)
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("updater", Context.MODE_PRIVATE)
    private fun gaveUp(ctx: Context, build: Int) = prefs(ctx).getInt("silent_fail_build", -1) == build && prefs(ctx).getInt("silent_fails", 0) >= 3
    private fun takes(ctx: Context, info: UpdateInfo) = enabled() && possible(ctx) && !gaveUp(ctx, info.build)

    private suspend fun prepare(ctx: Context, info: UpdateInfo) = lock.withLock {
        val file = runCatching { Updater.download(ctx, info) { } }
            .onFailure { AppLog.w("update", "background download failed: ${it.message}") }.getOrNull() ?: return@withLock
        staged = info to file
        AppLog.i("update", "v${info.version} downloaded in the background")
        installIfIdle(ctx)
    }

    private fun installIfIdle(ctx: Context) {
        val (info, file) = staged ?: return
        // the setting, the permission or the downloaded file may be gone since the download
        if (!takes(ctx, info) || !file.exists()) { staged = null; return }
        if (started > 0 || busy()) return
        runCatching { install(ctx, info, file) }
            .onFailure { AppLog.w("update", "silent install failed: ${it.message}"); failed(ctx, info.build) }
        staged = null
    }

    private fun install(ctx: Context, info: UpdateInfo, apk: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        try {
            pi.openSession(id).use { s ->
                s.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                    s.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val result = Intent(ctx, SilentUpdateReceiver::class.java).putExtra("build", info.build)
                Updater.remember(ctx, info)
                AppLog.i("update", "installing v${info.version} silently")
                s.commit(PendingIntent.getBroadcast(ctx, RC, result, flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { pi.abandonSession(id) }
            throw e
        }
    }

    internal fun failed(ctx: Context, build: Int, giveUp: Boolean = false) {
        val p = prefs(ctx)
        val n = if (p.getInt("silent_fail_build", -1) == build) p.getInt("silent_fails", 0) + 1 else 1
        p.edit().putInt("silent_fail_build", build).putInt("silent_fails", if (giveUp) 3 else n).apply()
    }
}

/** Result of the silent install. After a success Android has already ended the old process. */
class SilentUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val build = intent.getIntExtra("build", -1)
        when (val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> AppLog.i("update", "silent update done")
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android wants a confirmation after all: never pop it up from the background, the notice takes over
                AppLog.w("update", "silent update needs a confirmation: notice at the next start")
                runCatching { ctx.packageManager.packageInstaller.abandonSession(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)) }
                SilentUpdate.failed(ctx, build, giveUp = true)
            }
            else -> {
                AppLog.w("update", "silent update failed ($st): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                SilentUpdate.failed(ctx, build)
            }
        }
    }
}
