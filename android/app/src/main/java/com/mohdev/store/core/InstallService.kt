// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.mohdev.store.MainActivity
import com.mohdev.store.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps downloads and installations the user started alive after the store is left or the screen goes off, with one
 * progress notification for all of them. It ends by itself when nothing runs any more.
 */
class InstallService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var awake: PowerManager.WakeLock? = null
    private var started = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val ok = runCatching {
            ServiceCompat.startForeground(this, InstallNotes.PROGRESS, InstallNotes.progress(this, Store.tasks.toMap()),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        }.onFailure { AppLog.w("install", "no foreground service: ${it.message}") }.isSuccess
        if (!ok) { stopSelf(); return START_NOT_STICKY }
        if (started) return START_NOT_STICKY
        started = true
        awake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "store:install")?.apply { acquire(60 * 60_000L) }
        scope.launch {
            snapshotFlow { Store.tasks.toMap() }.collectLatest { tasks ->
                while (true) {
                    // a question nobody can see does not need the processor; everything else does
                    if (tasks.values.none { it.running || it.phase == Phase.CONFIRM && Installer.asking }) {
                        delay(1500)   // the next app may start right after this one
                        break
                    }
                    getSystemService(NotificationManager::class.java)?.let { nm -> runCatching { nm.notify(InstallNotes.PROGRESS, InstallNotes.progress(this@InstallService, tasks)) } }
                    if (tasks.values.any { it.running }) kotlinx.coroutines.awaitCancellation()
                    delay(5000)
                }
                end()
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15+: at most six hours a day; a partial download is kept and continued next time. */
    override fun onTimeout(startId: Int, fgsType: Int) = end()

    private fun end() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        awake?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) {
            val i = Intent(ctx, InstallService::class.java)
            runCatching { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
                .onFailure { AppLog.w("install", "service: ${it.message}") }
        }
    }
}

/** Notifications about installations. */
object InstallNotes {
    const val PROGRESS = 8
    private const val QUESTION = 9
    private const val RESULT = 100

    private fun channel(ctx: Context, id: String, name: Tri, importance: Int) {
        if (Build.VERSION.SDK_INT >= 26) ctx.getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(id, name.get(Settings.lang()), importance))
    }

    private fun open(ctx: Context, code: Int, slug: String? = null): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (slug != null) i.setAction(Intent.ACTION_VIEW).setData(android.net.Uri.parse("mohstore://app/$slug"))
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun name(slug: String) = Store.find(slug)?.name?.get(Settings.lang()) ?: slug

    fun progress(ctx: Context, tasks: Map<String, Task>): Notification {
        channel(ctx, "progress", Words.noteProgress, NotificationManager.IMPORTANCE_LOW)
        val lang = Settings.lang()
        val run = tasks.filterValues { it.running }
        val now = run.entries.firstOrNull { it.value.phase != Phase.WAITING } ?: run.entries.firstOrNull()
        val b = NotificationCompat.Builder(ctx, "progress").setSmallIcon(R.drawable.ic_notify).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(ctx, 2))
        if (now == null) return b.setContentTitle(Words.waiting.get(lang)).build()
        val t = now.value
        b.setContentTitle(name(now.key) + if (run.size > 1) "  (+${run.size - 1})" else "")
        return when (t.phase) {
            Phase.DOWNLOADING -> b.setContentText("${Words.downloading.get(lang)} ${(t.progress * 100).toInt()}%").setProgress(100, (t.progress * 100).toInt(), t.total <= 0)
            Phase.INSTALLING -> b.setContentText(Words.installing.get(lang)).setProgress(0, 0, true)
            else -> b.setContentText(Words.waiting.get(lang))
        }.build()
    }

    /** Android has a question, but the store is not on the screen. */
    fun question(ctx: Context) = post(ctx, QUESTION, Words.noteQuestion, Words.noteQuestionText, open(ctx, 3))
    fun clearQuestion(ctx: Context) { ctx.getSystemService(NotificationManager::class.java)?.cancel(QUESTION) }

    /** The end of something the user started and did not wait for. */
    fun result(ctx: Context, app: StoreApp, problem: Problem?) =
        post(ctx, RESULT + app.n, app.name, if (problem == null) Words.noteDone else Words.problem(problem), open(ctx, RESULT + app.n, app.slug))

    private fun post(ctx: Context, id: Int, title: Tri, text: Tri, tap: PendingIntent) {
        channel(ctx, "installs", Words.noteInstalls, NotificationManager.IMPORTANCE_DEFAULT)
        val t = text.get(Settings.lang())
        val n = NotificationCompat.Builder(ctx, "installs").setSmallIcon(R.drawable.ic_notify).setContentTitle(title.get(Settings.lang()))
            .setContentText(t).setStyle(NotificationCompat.BigTextStyle().bigText(t)).setContentIntent(tap).setAutoCancel(true).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(id, n) }
    }
}
