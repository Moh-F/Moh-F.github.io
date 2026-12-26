// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipFile

/** A Samsung TV in the home network. [developer] and [host] are null when the TV does not tell. [me] = address of this device as the TV sees it. */
data class SamsungTv(val ip: String, val name: String, val model: String, val developer: Boolean?, val host: String?, val me: String)

enum class TvStep { DEVELOPER_OFF, OTHER_HOST, READY }

/** What stands in a .wgt package: which app it is and which TVs it is signed for. */
data class Wgt(val appId: String, val version: String, val signed: Boolean, val tvs: List<String>, val until: Long)

object SamsungRules {
    /** Some TVs show the four numbers of the address backwards. */
    fun sameHost(host: String, me: String) = host == me || host.split('.').reversed().joinToString(".") == me

    fun step(tv: SamsungTv): TvStep = when {
        tv.developer == false -> TvStep.DEVELOPER_OFF
        tv.host != null && !sameHost(tv.host, tv.me) -> TvStep.OTHER_HOST
        else -> TvStep.READY
    }

    fun isAddress(s: String) = s.split('.').let { p -> p.size == 4 && p.all { it.length in 1..3 && it.all(Char::isDigit) && it.toInt() <= 255 } }

    /** The answer of http://<tv>:8001/api/v2/; null for anything that is not a Samsung TV. */
    fun parse(json: String, ip: String, me: String): SamsungTv? {
        val d = runCatching { JSONObject(json).getJSONObject("device") }.getOrNull() ?: return null
        if (!d.optString("type").contains("Samsung", true)) return null
        return SamsungTv(
            ip, d.optString("name").removePrefix("[TV]").trim().ifEmpty { "Samsung TV" }, d.optString("modelName"),
            d.optString("developerMode").takeIf { it.isNotEmpty() }?.let { it == "1" },
            d.optString("developerIP").takeIf { isAddress(it) && it != "0.0.0.0" }, me,
        )
    }

    fun wgt(file: File): Wgt = ZipFile(file).use { z ->
        fun text(name: String) = z.getEntry(name)?.let { e -> z.getInputStream(e).bufferedReader().use { it.readText() } }
        val config = text("config.xml") ?: throw IOException("no config.xml")
        val id = Regex("""<tizen:application\b[^>]*\sid="([^"]+)"""").find(config)?.groupValues?.get(1)
        // the id becomes part of a command on the TV
        if (id == null || !Regex("""[A-Za-z0-9]{10}\.[A-Za-z0-9_-]+""").matches(id)) throw IOException("no usable app id")
        val version = Regex("""<widget\b[^>]*\sversion="([^"]+)"""").find(config)?.groupValues?.get(1) ?: ""
        val der = text("signature1.xml")?.let { Regex("""<X509Certificate>([^<]+)<""").find(it) }?.let { Base64.decode(it.groupValues[1], Base64.DEFAULT) }
        val until = der?.let { runCatching { (CertificateFactory.getInstance("X.509").generateCertificate(it.inputStream()) as X509Certificate).notAfter.time }.getOrNull() }
        Wgt(id, version, der != null && z.getEntry("author-signature.xml") != null, der?.let(::devices) ?: emptyList(), until ?: Long.MAX_VALUE)
    }

    /** The TVs named in a certificate: entries "URN:tizen:deviceid=<id>", each with its length in the byte before. */
    fun devices(der: ByteArray): List<String> {
        val s = String(der, Charsets.ISO_8859_1)
        val key = "URN:tizen:deviceid="
        return Regex(Regex.escape(key)).findAll(s).mapNotNull { m ->
            val end = m.range.first + (s.getOrNull(m.range.first - 1)?.code ?: 0)
            if (end in (m.range.last + 2)..s.length) s.substring(m.range.last + 1, end) else null
        }.toList()
    }

    /** What the TV's installer printed: null = installed. */
    fun installProblem(output: String): TvProblem? = when {
        !Regex("fail|error", RegexOption.IGNORE_CASE).containsMatchIn(output) -> null
        Regex("author", RegexOption.IGNORE_CASE).containsMatchIn(output) -> TvProblem.OTHER_AUTHOR
        Regex("""\[118\b|\b118\d{3}\b|certificate|signature""", RegexOption.IGNORE_CASE).containsMatchIn(output) -> TvProblem.PERMIT
        Regex("space|storage", RegexOption.IGNORE_CASE).containsMatchIn(output) -> TvProblem.SPACE
        else -> TvProblem.OTHER
    }

    /** The newest percentage in the output of the TV's installer. */
    fun percent(output: String): Int? = Regex("""\[\s*(\d{1,3})\s*%?\s*]""").findAll(output).lastOrNull()?.groupValues?.get(1)?.toInt()?.takeIf { it <= 100 }
}

/** Finds Samsung TVs in the home network. Nothing leaves it. */
object SamsungFinder {
    /** Address of this device in the home network: Wi-Fi or cable, not a VPN. */
    fun myAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .sortedBy { n -> listOf("wlan", "eth").indexOfFirst { n.name.startsWith(it) }.let { if (it < 0) 9 else it } }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    /** Asks one address. A plain socket, because Android refuses http:// addresses and the TV offers nothing else. */
    fun ask(ip: String, timeoutMs: Int = 2_000, port: Int = 8001): SamsungTv? = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, port), timeoutMs)
            s.soTimeout = 4_000
            s.getOutputStream().apply { write("GET /api/v2/ HTTP/1.0\r\nHost: $ip:$port\r\nConnection: close\r\n\r\n".toByteArray()); flush() }
            val body = s.getInputStream().readLimited(64 * 1024)
            // the braces are enough: the answer may come in chunks whatever was asked for
            SamsungRules.parse(body.substring(body.indexOf('{'), body.lastIndexOf('}') + 1), ip, s.localAddress.hostAddress ?: "")
        }
    }.getOrNull()

    private fun java.io.InputStream.readLimited(max: Int): String {
        val b = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (b.size() < max) { val n = read(buf); if (n < 0) break; b.write(buf, 0, n) }
        return b.toString("UTF-8")
    }

    suspend fun scan(): List<SamsungTv> = coroutineScope {
        val me = myAddress() ?: return@coroutineScope emptyList()
        val net = me.substringBeforeLast('.')
        val slots = Semaphore(48)
        (1..254).map { "$net.$it" }.filter { it != me }
            .map { ip -> async(Dispatchers.IO) { slots.withPermit { ask(ip, 700) } } }.awaitAll().filterNotNull()
    }
}

enum class TvPhase { DOWNLOADING, CONNECTING, SENDING, INSTALLING, DONE, FAILED }

enum class TvProblem { DOWNLOAD, WRONG_FILE, UNSIGNED, EXPIRED, NOT_FOUND, REFUSED, OTHER_TV, PERMIT, OTHER_AUTHOR, SPACE, LOST, OTHER }

data class TvTask(val slug: String, val phase: TvPhase, val progress: Float = 0f, val problem: TvProblem? = null, val detail: String = "") {
    val running get() = phase != TvPhase.DONE && phase != TvPhase.FAILED
}

/** Installs apps on a Samsung TV from this device. State for the screen; changes on the main thread only. */
object SamsungInstaller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var search: Job? = null

    var tvs by mutableStateOf<List<SamsungTv>>(emptyList())
        private set
    var chosen by mutableStateOf<SamsungTv?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    /** The address the user typed did not answer. */
    var noAnswer by mutableStateOf(false)
        private set
    /** The chosen TV did not answer when it was asked again: switched off or restarting. */
    var silent by mutableStateOf(false)
        private set
    var task by mutableStateOf<TvTask?>(null)
        private set
    private var appId: String? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("samsung", Context.MODE_PRIVATE)
    private fun permit(ctx: Context) = File(ctx.filesDir, "samsung/device-profile.xml")

    internal fun preview(list: List<SamsungTv>, tv: SamsungTv?, t: TvTask?) { search?.cancel(); searching = false; noAnswer = false; silent = false; tvs = list; chosen = tv; task = t }

    fun choose(ctx: Context, tv: SamsungTv) {
        chosen = tv
        silent = false
        prefs(ctx).edit().putString("ip", tv.ip).apply()
    }

    /** Looks at the TV used last, then in the whole network. */
    fun find(ctx: Context) {
        if (searching) return
        searching = true
        noAnswer = false
        search = scope.launch {
            try {
                val saved = prefs(ctx).getString("ip", null)
                val known = saved?.let { withContext(Dispatchers.IO) { SamsungFinder.ask(it) } }
                if (known != null) { tvs = listOf(known); chosen = known }
                else {
                    tvs = SamsungFinder.scan()
                    // the saved TV may have a new address
                    chosen = tvs.singleOrNull()
                    chosen?.let { choose(ctx, it) }
                }
            } finally { searching = false }
        }
    }

    /** All TVs, also when one is already known. */
    fun findAll() {
        if (searching) return
        searching = true
        noAnswer = false
        silent = false
        search = scope.launch { try { tvs = SamsungFinder.scan(); chosen = tvs.firstOrNull { it.ip == chosen?.ip } ?: tvs.singleOrNull() } finally { searching = false } }
    }

    fun typed(ctx: Context, ip: String) {
        if (searching) return
        searching = true
        noAnswer = false
        search = scope.launch {
            try {
                val tv = withContext(Dispatchers.IO) { SamsungFinder.ask(ip) }
                if (tv == null) noAnswer = true
                else { tvs = tvs.filter { it.ip != ip } + tv; choose(ctx, tv) }
            } finally { searching = false }
        }
    }

    /** Asks the chosen TV again, after its settings were changed. */
    fun recheck(ctx: Context) {
        val old = chosen ?: return
        if (searching || task?.running == true) return
        searching = true
        search = scope.launch {
            try {
                val tv = withContext(Dispatchers.IO) { SamsungFinder.ask(old.ip) }
                if (tv == null) silent = true
                else { tvs = tvs.map { if (it.ip == tv.ip) tv else it }; choose(ctx, tv) }
            } finally { searching = false }
        }
    }

    /** Keeps the permission file (device-profile.xml) of the user's Samsung certificate. False when it is not one. */
    fun savePermit(ctx: Context, data: ByteArray): Boolean {
        val s = String(data, Charsets.UTF_8)
        if (data.size > 256 * 1024 || !s.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("<") || !s.contains("Signature")) return false
        permit(ctx).apply { parentFile?.mkdirs(); writeBytes(data) }
        return true
    }

    fun clear() { if (task?.running != true) task = null }

    internal class Failure(val problem: TvProblem, val detail: String = "") : Exception(detail)

    fun install(ctx: Context, app: StoreApp) {
        val tv = chosen ?: return
        if (task?.running == true) return
        appId = null
        job = scope.launch {
            fun show(phase: TvPhase, progress: Float = 0f) { scope.launch { if (task?.running != false) task = TvTask(app.slug, phase, progress) } }
            task = TvTask(app.slug, TvPhase.DOWNLOADING)
            task = try {
                val id = withContext(Dispatchers.IO) { run(ctx, app, tv, ::show) }
                appId = id
                TvTask(app.slug, TvPhase.DONE)
            } catch (e: Failure) {
                AppLog.w("samsung", "${app.slug}: ${e.problem} ${e.detail.take(500)}")
                TvTask(app.slug, TvPhase.FAILED, problem = e.problem, detail = e.detail)
            }
        }
    }

    private fun run(ctx: Context, app: StoreApp, tv: SamsungTv, show: (TvPhase, Float) -> Unit): String {
        val source = app.release?.files?.firstOrNull() ?: throw Failure(TvProblem.DOWNLOAD)
        val file = File(ctx.cacheDir, "samsung/${app.slug}.wgt")
        val wgt = try {
            Net.file(source.url, file, source.size, source.sha256) { done, all -> show(TvPhase.DOWNLOADING, if (all > 0) done.toFloat() / all else 0f); true }
            SamsungRules.wgt(file)
        } catch (e: java.util.zip.ZipException) { file.delete(); throw Failure(TvProblem.WRONG_FILE, "${e.message}") } catch (e: IOException) { throw Failure(TvProblem.DOWNLOAD, "${e.message}") }
        if (!wgt.signed) throw Failure(TvProblem.UNSIGNED)
        if (wgt.until < System.currentTimeMillis()) throw Failure(TvProblem.EXPIRED)
        try {
            show(TvPhase.CONNECTING, 0f)
            return transfer(tv.ip, Sdb.PORT, file, wgt, permit(ctx).takeIf { it.exists() }, show)
        } finally { file.delete() }
    }

    /** Everything that happens on the TV. */
    internal fun transfer(ip: String, port: Int, file: File, wgt: Wgt, permit: File?, show: (TvPhase, Float) -> Unit): String {
        val sdb = try { Sdb.connect(ip, port) } catch (e: Sdb.Refused) { throw Failure(TvProblem.REFUSED) } catch (e: java.net.ConnectException) { throw Failure(TvProblem.REFUSED) } catch (e: IOException) { throw Failure(TvProblem.NOT_FOUND, "${e.message}") }
        try {
            sdb.use {
                val id = sdb.shell("0 getduid").lines().firstOrNull { it.isNotBlank() }?.trim() ?: ""
                // an answer that is not an id says nothing; then the TV itself decides
                if (Regex("""[\w+/=#.-]{8,64}""").matches(id) && wgt.tvs.isNotEmpty() && wgt.tvs.none { it == id }) throw Failure(TvProblem.OTHER_TV)
                val tools = sdb.toolFolder()
                show(TvPhase.SENDING, 0f)
                if (permit != null) sdb.push(permit, "$tools/device-profile.xml")
                val remote = "$tools/tmp/${wgt.appId}.wgt"
                sdb.push(file, remote) { done, all -> show(TvPhase.SENDING, if (all > 0) done.toFloat() / all else 0f) }
                show(TvPhase.INSTALLING, 0f)
                val out = sdb.shell("0 vd_appinstall ${wgt.appId} $remote", 180_000) { text -> SamsungRules.percent(text)?.let { show(TvPhase.INSTALLING, it / 100f) } }
                AppLog.i("samsung", "installer: ${out.takeLast(600)}")
                runCatching { sdb.shell("0 rmfile") }
                SamsungRules.installProblem(out)?.let { throw Failure(it, out.takeLast(400)) }
                // silence is not success: the app must be in the TV's list
                if (!out.contains("completed", true) && !sdb.shell("0 applist").contains(wgt.appId)) throw Failure(TvProblem.OTHER, out.takeLast(400))
                return wgt.appId
            }
        } catch (e: Sdb.Rejected) { throw Failure(TvProblem.OTHER, "${e.message}") } catch (e: IOException) { throw Failure(TvProblem.LOST, "${e.message}") }
    }

    /** Starts the app that was just installed. */
    fun open() {
        val tv = chosen ?: return
        val id = appId ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                Sdb.connect(tv.ip).use { s ->
                    // TVs of 2017 only know the first command
                    val first = s.shell("0 was_execute $id")
                    if (!first.contains("launched", true)) s.shell("0 execute $id")
                }
            }.onFailure { AppLog.w("samsung", "open: ${it.message}") }
        }
    }
}
