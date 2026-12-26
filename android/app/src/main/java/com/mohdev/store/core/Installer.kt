// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.media.AudioManager
import android.icu.util.ULocale
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

/**
 * Android's PackageInstaller. What Android allows a store that is not part of the system:
 *  - the first installation of an app always needs one confirmation. From Android 14 on it can be asked BEFORE the
 *    download ([approve]); the download and the installation then need nobody. Before that it comes at the end.
 *  - an update needs none from Android 12 on when this store installed the app and the app targets a recent Android
 *    (Rules.silentTarget).
 * Only one question is shown at a time, and only while the store is on the screen: Android 10+ silently drops windows
 * opened from the background. A question that has to wait is announced by a notification.
 */
@SuppressLint("StaticFieldLeak") // application context
object Installer {
    private lateinit var ctx: Context
    fun init(context: Context) { ctx = context.applicationContext }

    private class Question(val session: Int, val intent: Intent)

    private val answers = HashMap<Int, CompletableDeferred<Int>>()
    private val questions = ArrayDeque<Question>()
    private var shown: Int? = null

    /** True while Android's window waits for the user. */
    val asking: Boolean get() = shown != null

    /** The store is on the screen (set by MainActivity). */
    var visible = false
        set(v) { field = v; if (v) showNext() }

    const val APPROVED = PackageInstaller.STATUS_SUCCESS
    /** Not in the SDK constants before Android 14. */
    const val STATUS_TIMEOUT = 8

    private fun pi() = ctx.packageManager.packageInstaller

    private suspend fun create(pkg: String, size: Long): Int = withContext(Dispatchers.IO) {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            if (size > 0) setSize(size)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        pi().createSession(params)
    }

    fun abandon(session: Int) { runCatching { pi().abandonSession(session) } }

    /**
     * Android 14+: asks now, before anything is downloaded. Returns the approved session, or null when this device
     * cannot ask early (then Android asks at the end as usual). [onNo] is called when the user declines.
     * [label] must be the name inside the APK in [locale], otherwise Android refuses the file later.
     */
    @RequiresApi(34)
    suspend fun approve(pkg: String, label: String, locale: ULocale, icon: Bitmap?, size: Long, onNo: () -> Nothing): Int? {
        val id = try { create(pkg, size) } catch (e: Exception) { AppLog.w("install", "no session: ${e.message}"); return null }
        var kept = false
        try {
            val details = PackageInstaller.PreapprovalDetails.Builder().setPackageName(pkg).setLabel(label).setLocale(locale)
                .apply { if (icon != null) setIcon(icon) }.build()
            val status = try {
                answer(id) { pi().openSession(id).use { it.requestUserPreapproval(details, sender(id, "approve", false)) } }
            } catch (e: Exception) { AppLog.w("install", "cannot ask early: ${e.message}"); return null }
            if (status == PackageInstaller.STATUS_FAILURE_ABORTED) onNo()
            kept = status == APPROVED
            return if (kept) id else null
        } finally { if (!kept) abandon(id) }
    }

    /**
     * Installs [apk] and returns Android's status. [session] is an approved one, or null.
     * [background]: nobody is there, so a question counts as "no", and from Android 14 on the app must not be in use.
     */
    suspend fun install(pkg: String, apk: File, session: Int?, background: Boolean): Int {
        val id = session ?: create(pkg, apk.length())
        try {
            withContext(Dispatchers.IO) {
                pi().openSession(id).use { s ->
                    s.openWrite("base.apk", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o, 64 * 1024) }; s.fsync(o) }
                }
            }
            return answer(id) {
                val to = sender(id, "install", background)
                if (background && Build.VERSION.SDK_INT >= 34) pi().commitSessionAfterInstallConstraintsAreMet(id, to, notInUse(), 2 * 60_000L)
                else pi().openSession(id).use { it.commit(to) }
            }.also { if (it == STATUS_TIMEOUT && Build.VERSION.SDK_INT >= 34) logUse(pkg) }
        } finally { abandon(id) }
    }

    /**
     * Not in the foreground, no call; from Android 16 on also no sound, no recording and no network traffic just now.
     * Android 14 calls an app "interacting" for ever once it has used the network (seen on the emulator, even after the
     * app was ended), so there [soundPlays] stands in for it.
     */
    @RequiresApi(34)
    private fun notInUse() = PackageInstaller.InstallConstraints.Builder()
        .setAppNotForegroundRequired().setNotInCallRequired().apply { if (Build.VERSION.SDK_INT >= 36) setAppNotInteractingRequired() }.build()

    /** Something plays on this device and Android cannot say which app it is: no background update now. */
    fun soundPlays(): Boolean = Build.VERSION.SDK_INT < 36 && ctx.getSystemService(AudioManager::class.java)?.isMusicActive == true

    /** For the log: which condition kept a background update waiting. */
    @RequiresApi(34)
    private fun logUse(pkg: String) {
        fun one(set: PackageInstaller.InstallConstraints.Builder.() -> Unit) = PackageInstaller.InstallConstraints.Builder().apply(set).build()
        val all = listOf("visible" to one { setAppNotTopVisibleRequired() }, "foreground" to one { setAppNotForegroundRequired() },
            "interacting" to one { setAppNotInteractingRequired() }, "call" to one { setNotInCallRequired() })
        for ((name, c) in all) runCatching {
            pi().checkInstallConstraints(listOf(pkg), c, ctx.mainExecutor) { if (!it.areAllConstraintsSatisfied()) AppLog.i("install", "$pkg waits: $name") }
        }.onFailure { AppLog.w("install", "check $name: ${it.message}") }
    }

    private fun sender(id: Int, step: String, background: Boolean) = PendingIntent.getBroadcast(
        ctx, id, Intent(ctx, InstallReceiver::class.java).setAction(step).putExtra("background", background),
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
    ).intentSender

    private suspend fun answer(id: Int, start: suspend () -> Unit): Int {
        val result = CompletableDeferred<Int>()
        answers[id] = result
        try {
            withContext(Dispatchers.IO) { start() }
            while (true) {
                withTimeoutOrNull(10 * 60_000L) { result.await() }?.let { return it }
                // a window the user never answers must not hold up the next app; one that could not be shown yet may wait
                if (questions.none { it.session == id } || shown == id) return PackageInstaller.STATUS_FAILURE_ABORTED
            }
        } finally {
            answers.remove(id)
            closed(id)
        }
    }

    internal fun answered(session: Int, status: Int) { closed(session); answers[session]?.complete(status) }

    /** False when nobody waits for this session any more. */
    internal fun ask(session: Int, intent: Intent): Boolean {
        if (session !in answers) return false
        questions.addLast(Question(session, intent))
        showNext()
        return true
    }

    private fun closed(session: Int) {
        val had = questions.removeAll { it.session == session }
        if (shown == session) shown = null
        if (had) showNext()
    }

    private fun showNext() {
        if (shown != null) return
        val q = questions.firstOrNull() ?: run { InstallNotes.clearQuestion(ctx); return }
        // Fire OS 6 and other old TVs have no notifications to see, and Android lets the window through there
        if (!visible && Build.VERSION.SDK_INT >= 29) { InstallNotes.question(ctx); return }
        InstallNotes.clearQuestion(ctx)
        shown = q.session
        if (!Device.start(ctx, q.intent)) answered(q.session, PackageInstaller.STATUS_FAILURE_ABORTED)
    }
}

/** Android's answers about a running installation. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            AppLog.i("install", "session $id ${intent.action}: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}")
            Installer.answered(id, status)
            return
        }
        AppLog.i("install", "session $id ${intent.action}: Android asks the user")
        @Suppress("DEPRECATION")
        val ask = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
        // nobody is there during a background update, so that one is left for later
        if (intent.getBooleanExtra("background", false) || ask == null || !Installer.ask(id, ask)) Installer.answered(id, PackageInstaller.STATUS_FAILURE_ABORTED)
    }
}
