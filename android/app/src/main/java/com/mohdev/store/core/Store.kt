// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import com.mohdev.store.BuildConfig
import com.mohdev.store.MainActivity
import com.mohdev.store.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

enum class Phase { WAITING, DOWNLOADING, INSTALLING, FAILED }

enum class Problem { NETWORK, CHECKSUM, SPACE, PERMISSION, SIGNATURE, BLOCKED, WRONG_FILE, OTHER }

data class Task(val phase: Phase, val done: Long = 0, val total: Long = 0, val problem: Problem? = null) {
    val progress: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/**
 * The state of the store: the catalog, what is installed on this device, and running downloads.
 * All fields are Compose state and change on the main thread only.
 */
@SuppressLint("StaticFieldLeak") // application context
object Store {
    private lateinit var ctx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = HashMap<String, Job>()
    private val downloads = Mutex()
    private val installs = Mutex()
    private val refreshing = Mutex()

    var catalog by mutableStateOf(Catalog.EMPTY)
        private set
    /** Installed apps by package name: every app of the catalog plus everything the user installed. */
    var installed by mutableStateOf<Map<String, InstalledApp>>(emptyMap())
        private set
    val tasks = mutableStateMapOf<String, Task>()
    var loading by mutableStateOf(false)
        private set
    var offline by mutableStateOf(false)
        private set
    /** App that waits for the switch "install unknown apps". */
    var waitingForPermission by mutableStateOf<String?>(null)

    private var lastLive = 0L

    fun init(context: Context) {
        if (::ctx.isInitialized) return
        ctx = context.applicationContext
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ctx.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { scope.launch { rescan() } }
        }, f)
    }

    private fun cacheFile() = File(ctx.filesDir, "catalog.json")
    private fun apkDir() = File(ctx.cacheDir, "apks").apply { mkdirs() }

    // ------------------------------------------------ what is there

    fun find(slug: String): StoreApp? = catalog.apps.firstOrNull { it.slug == slug } ?: catalog.self?.takeIf { it.slug == slug }

    fun local(app: StoreApp): InstalledApp? = pkgOf(app)?.let { installed[it] }

    fun status(app: StoreApp): AppStatus = Rules.status(app, local(app)?.version, Build.VERSION.SDK_INT)

    /** Without the store itself: that one is updated by [Updater] and [SilentUpdate], like in all of Moh's apps. */
    fun updates(): List<StoreApp> = catalog.apps.filter { status(it) == AppStatus.UPDATE }

    fun isSelf(app: StoreApp) = app.slug == catalog.self?.slug

    /** A restart of the store would interrupt a download, an installation or the way back from Android's permission page. */
    fun busy() = waitingForPermission != null || tasks.toMap().values.any { it.phase != Phase.FAILED }

    fun fileFor(app: StoreApp): ApkFile? = app.release?.let { Rules.file(it, Build.SUPPORTED_ABIS.toList()) }

    /** The catalog usually names the package; for a brand-new app it is learned from the first downloaded file. */
    private fun pkgOf(app: StoreApp): String? = app.pkg ?: learned().getString(app.slug, null)
    private fun learned() = ctx.getSharedPreferences("packages", Context.MODE_PRIVATE)

    /** For the screen pictures in the tests. */
    internal fun preview(c: Catalog, apps: Map<String, InstalledApp>) { catalog = c; installed = apps }

    suspend fun loadCached() {
        val c = withContext(Dispatchers.IO) { runCatching { Catalog.parse(cacheFile().readText()) }.getOrNull() }
        if (c != null && catalog.apps.isEmpty()) catalog = c
        rescan()
    }

    /** Reads the online catalog, then asks GitHub for releases newer than it. [force] = the user asked. */
    suspend fun refresh(force: Boolean = false): Boolean = refreshing.withLock {
        loading = true
        try {
            val fresh = withContext(Dispatchers.IO) {
                runCatching { Catalog.parse(Net.text("${BuildConfig.STORE_URL}/catalog.json", cacheFile())) }
                    .onFailure { AppLog.w("store", "catalog: ${it.message}") }.getOrNull()
            }
            offline = fresh == null
            if (fresh != null) catalog = keepNewer(fresh)
            rescan()
            if (fresh != null && (force || System.currentTimeMillis() - lastLive > LIVE_EVERY)) live()
            fresh != null
        } finally { loading = false }
    }

    private fun keepNewer(fresh: Catalog): Catalog {
        val old = catalog.apps.associate { it.slug to it.release }
        return fresh.copy(
            apps = fresh.apps.map { it.copy(release = Rules.fresher(it.release, old[it.slug])) },
            self = fresh.self?.let { it.copy(release = Rules.fresher(it.release, catalog.self?.release)) },
        )
    }

    private suspend fun live() {
        lastLive = System.currentTimeMillis()
        val all = catalog.apps + listOfNotNull(catalog.self)
        val found = withContext(Dispatchers.IO) {
            all.mapNotNull { it.rule?.repo }.distinct().map { repo ->
                async {
                    repo to runCatching {
                        Net.text("https://api.github.com/repos/$repo/releases?per_page=30", File(ctx.cacheDir, "releases/${repo.replace('/', '_')}.json"))
                    }.onFailure { AppLog.i("store", "releases of $repo: ${it.message}") }.getOrNull()
                }
            }.awaitAll().toMap()
        }
        fun up(a: StoreApp): StoreApp {
            val rule = a.rule ?: return a
            val now = found[rule.repo]?.let { json -> runCatching { Releases.newest(rule, json) }.getOrNull() }
            return a.copy(release = Rules.fresher(a.release, now))
        }
        catalog = catalog.copy(apps = catalog.apps.map(::up), self = catalog.self?.let(::up))
    }

    suspend fun rescan() {
        val known = (catalog.apps + listOfNotNull(catalog.self)).mapNotNull { pkgOf(it) }
        installed = withContext(Dispatchers.IO) {
            val user = runCatching { Device.userApps(ctx) }.getOrDefault(emptyList()).associateBy { it.pkg }
            user + known.filter { it !in user }.mapNotNull { p -> Device.info(ctx, p)?.let { p to it } }
        }
    }

    // ------------------------------------------------ install and update

    fun install(app: StoreApp) {
        if (jobs[app.slug]?.isActive == true) return
        if (!Device.canInstall(ctx)) { waitingForPermission = app.slug; return }
        jobs[app.slug] = scope.launch { perform(app, background = false) }
    }

    /** The user came back from Android's settings: go on with the app that waited. */
    fun resumePermission() {
        val slug = waitingForPermission ?: return
        if (!Device.canInstall(ctx)) return
        waitingForPermission = null
        find(slug)?.let { install(it) }
    }

    fun updateAll() = updates().forEach { install(it) }

    fun cancel(app: StoreApp) {
        jobs.remove(app.slug)?.cancel()
        tasks.remove(app.slug)
    }

    fun dismissProblem(app: StoreApp) { if (tasks[app.slug]?.phase == Phase.FAILED) tasks.remove(app.slug) }

    /** True when Android reports the app as installed. */
    private suspend fun perform(app: StoreApp, background: Boolean): Boolean {
        val slug = app.slug
        val file = fileFor(app) ?: return false
        tasks[slug] = Task(Phase.WAITING, 0, file.size)
        try {
            val apk = downloads.withLock { download(app, file) }
            val meta = withContext(Dispatchers.IO) { check(app, apk) }
            tasks[slug] = Task(Phase.INSTALLING, file.size, file.size)
            // one after the other: Android shows one question at a time
            installs.withLock { commit(meta.pkg, apk, background) }
            if (app.pkg == null) learned().edit().putString(slug, meta.pkg).apply()
            withContext(Dispatchers.IO) { apk.delete() }
            tasks.remove(slug)
            rescan()
            AppLog.i("store", "$slug ${app.release?.version} installed")
            return true
        } catch (e: Stopped) {
            tasks.remove(slug)
        } catch (e: Failure) {
            AppLog.w("store", "$slug: ${e.problem} ${e.message}")
            tasks[slug] = Task(Phase.FAILED, problem = e.problem)
        } catch (e: CancellationException) {
            tasks.remove(slug)
            throw e
        } catch (e: IOException) {
            AppLog.w("store", "$slug: ${e.message}")
            tasks[slug] = Task(Phase.FAILED, problem = if (e.message == "checksum mismatch") Problem.CHECKSUM else Problem.NETWORK)
        }
        return false
    }

    private class Failure(val problem: Problem, msg: String? = null) : Exception(msg)
    /** The user said no: not an error. */
    private class Stopped : Exception()

    private suspend fun download(app: StoreApp, file: ApkFile): File {
        val out = File(apkDir(), "${app.slug}-${app.release?.version}-${file.abi ?: "all"}.apk")
        if (out.exists()) return out
        withContext(Dispatchers.IO) {
            // files of older versions; the partial file of this one stays
            apkDir().listFiles()?.filter { it.name.startsWith("${app.slug}-") && !it.name.startsWith(out.name) }?.forEach { it.delete() }
            // the APK and the copy Android makes of it
            if (file.size > 0 && ctx.cacheDir.usableSpace < file.size * 2 + 20_000_000) throw Failure(Problem.SPACE)
            var last = 0L
            var attempt = 0
            val job = coroutineContext[Job]
            while (true) {
                try {
                    Net.file(file.url, out, file.size, file.sha256) { got, total ->
                        val now = System.currentTimeMillis()
                        if (now - last > 120) { last = now; scope.launch { if (job?.isActive == true) tasks[app.slug] = Task(Phase.DOWNLOADING, got, total) } }
                        job?.isActive != false
                    }
                    break
                } catch (e: IOException) {
                    // a short break in the network: the partial file is kept and continued
                    if (e is Net.HttpError || e.message == "checksum mismatch" || ++attempt >= 4) throw e
                    delay(1500L * attempt)
                }
            }
        }
        return out
    }

    /** The file must be the app it claims to be, signed with the same key as the installed one. */
    private fun check(app: StoreApp, apk: File): Device.ApkMeta {
        val meta = Device.readApk(ctx, apk) ?: run { apk.delete(); throw Failure(Problem.WRONG_FILE, "not an APK") }
        if (app.pkg != null && meta.pkg != app.pkg) { apk.delete(); throw Failure(Problem.WRONG_FILE, "package ${meta.pkg}") }
        val now = Device.installedMeta(ctx, meta.pkg)
        if (now != null && now.signers.isNotEmpty() && meta.signers.isNotEmpty() && now.signers.none { it in meta.signers }) throw Failure(Problem.SIGNATURE)
        return meta
    }

    // the answer of Android to a running session, by session id
    private val answers = HashMap<Int, CompletableDeferred<Int>>()

    private suspend fun commit(pkg: String, apk: File, background: Boolean) {
        val pi = ctx.packageManager.packageInstaller
        val result = CompletableDeferred<Int>()
        val id = withContext(Dispatchers.IO) {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(pkg)
                setSize(apk.length())
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            try {
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o, 64 * 1024) }; s.fsync(o) }
                }
                id
            } catch (e: SecurityException) { throw Failure(Problem.PERMISSION, e.message) } catch (e: IOException) { throw Failure(Problem.SPACE, e.message) }
        }
        answers[id] = result
        try {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val back = Intent(ctx, InstallReceiver::class.java).putExtra("background", background)
            withContext(Dispatchers.IO) { pi.openSession(id).use { it.commit(PendingIntent.getBroadcast(ctx, id, back, flags).intentSender) } }
            // a question the user never answers must not block the next app for ever
            val status = withTimeoutOrNull(10 * 60_000L) { result.await() } ?: PackageInstaller.STATUS_FAILURE_ABORTED
            when (status) {
                PackageInstaller.STATUS_SUCCESS -> {}
                PackageInstaller.STATUS_FAILURE_ABORTED -> throw Stopped()
                PackageInstaller.STATUS_FAILURE_CONFLICT -> throw Failure(Problem.SIGNATURE)
                PackageInstaller.STATUS_FAILURE_STORAGE -> throw Failure(Problem.SPACE)
                PackageInstaller.STATUS_FAILURE_BLOCKED -> throw Failure(Problem.BLOCKED)
                PackageInstaller.STATUS_FAILURE_INVALID -> { apk.delete(); throw Failure(Problem.WRONG_FILE) }
                else -> throw Failure(Problem.OTHER, "status $status")
            }
        } finally {
            answers.remove(id)
            runCatching { pi.abandonSession(id) }
        }
    }

    internal fun answer(session: Int, status: Int) { answers[session]?.complete(status) }

    // ------------------------------------------------ in the background

    /** Called by [UpdateJob]: silent updates where Android allows them, a notification for the rest. */
    suspend fun background() {
        val mode = Settings.str("appsUpdateMode")
        if (mode == "off") return
        if (catalog.apps.isEmpty()) loadCached()
        if (!refresh()) return
        val mayLoad = !Settings.bool("wifiOnly") || !metered()
        if (mode == "auto" && mayLoad) {
            for (a in updates()) {
                val pkg = pkgOf(a) ?: continue
                if (Device.silentUpdate(ctx, pkg) && jobs[a.slug]?.isActive != true) perform(a, background = true)
            }
        }
        val self = catalog.self?.takeIf { Settings.bool("checkUpdates") && status(it) == AppStatus.UPDATE }
        val silent = SilentUpdate.enabled() && SilentUpdate.possible(ctx)
        notifyUpdates(updates() + listOfNotNull(self.takeIf { !silent }))
        if (silent && mayLoad) updateSelf()
    }

    /** Last, because it ends this process. The file is loaded here: Android keeps the process alive only while the job runs. */
    private suspend fun updateSelf() {
        val info = Updater.check(ctx, auto = true) ?: return
        runCatching { Updater.download(ctx, info) { } }.onFailure { AppLog.w("update", "background download failed: ${it.message}"); return }
        SilentUpdate.tick(ctx)
        delay(30_000)
    }

    private fun metered() = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    private fun notifyUpdates(list: List<StoreApp>) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (list.isEmpty()) { nm.cancel(NOTE); return }
        // the same updates are announced once
        val key = list.joinToString { "${it.slug}=${it.release?.version}" }
        val p = ctx.getSharedPreferences("store", Context.MODE_PRIVATE)
        if (p.getString("announced", "") == key) return
        p.edit().putString("announced", key).apply()
        val lang = Settings.lang()
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("updates", Words.updates.get(lang), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java).putExtra("tab", "device").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(ctx, "updates")
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(Words.updatesReady.get(lang))
            .setContentText(list.joinToString("، ".takeIf { lang == "ar" } ?: ", ") { "${it.name.get(lang)} ${it.release?.version}" })
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { nm.notify(NOTE, n) }
    }

    private const val NOTE = 7
    private const val LIVE_EVERY = 20 * 60_000L
}

/** Android's answers about a running installation. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            AppLog.i("install", "session $id: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}")
            Store.answer(id, status)
            return
        }
        // Android wants the user to confirm; nobody is there during a background update, so that one is left for later
        @Suppress("DEPRECATION")
        val ask = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
        if (intent.getBooleanExtra("background", false) || ask == null || !Device.start(ctx, ask)) Store.answer(id, PackageInstaller.STATUS_FAILURE_ABORTED)
    }
}
