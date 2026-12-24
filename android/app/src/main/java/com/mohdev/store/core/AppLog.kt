// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.content.Context
import android.os.Build
import android.util.Log
import com.mohdev.store.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileWriter
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Central logger: captures every crash/error, rotates files, feeds the LAN viewer. Redacts personal data. */
object AppLog {
    enum class Level { DEBUG, INFO, WARN, ERROR, FATAL }

    private const val MAX_FILE_BYTES = 1_000_000L
    private const val MAX_FILES = 5
    private var dir: File? = null
    private val ring = ArrayDeque<String>()
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "applog").apply { isDaemon = true } }
    var deviceInfo: String = ""
        private set

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "logs").apply { mkdirs() }
        deviceInfo = "v${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE}) " +
            "Android ${Build.VERSION.RELEASE}/API${Build.VERSION.SDK_INT} ${Build.MANUFACTURER} ${Build.MODEL}"
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            write(Level.FATAL, "crash", "Uncaught in ${t.name}: $e", e, sync = true)
            previous?.uncaughtException(t, e)
        }
        i("log", "Session start | $deviceInfo")
    }

    fun d(tag: String, msg: String) = write(Level.DEBUG, tag, msg)
    fun i(tag: String, msg: String) = write(Level.INFO, tag, msg)
    fun w(tag: String, msg: String) = write(Level.WARN, tag, msg)
    fun e(tag: String, msg: String, t: Throwable? = null) = write(Level.ERROR, tag, msg, t)

    /** errors since the last statistics report */
    @Volatile var errorCount = 0

    /** called after an error was recorded for the dashboard (Stats sends it soon) */
    @Volatile var onError: (() -> Unit)? = null

    fun write(level: Level, tag: String, msg: String, t: Throwable? = null, sync: Boolean = false) {
        if (level >= Level.ERROR) errorCount++
        // context for the dashboard: the last log lines before this error (already redacted)
        val before = if (level >= Level.ERROR) synchronized(ring) { ring.takeLast(CONTEXT_LINES) } else emptyList()
        val o = JSONObject()
        o.put("t", java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date()))
        o.put("l", level.name.lowercase())
        o.put("tag", tag)
        o.put("m", Redact.text(msg))
        if (t != null) o.put("st", Redact.text(Log.getStackTraceString(t)))
        val line = o.toString()
        synchronized(ring) {
            ring.addLast(line)
            while (ring.size > 500) ring.removeFirst()
        }
        for (l in listeners) runCatching { l(line) }
        Log.println(if (level >= Level.ERROR) Log.ERROR else Log.INFO, "App/$tag", msg)
        val report = if (level >= Level.ERROR) JSONObject(line).put("ctx", before.joinToString("\n") { compact(it) }).toString() else null
        val job = Runnable {
            append(line)
            if (report != null) addPending(report)
        }
        if (sync) runCatching { io.submit(job).get(1500, TimeUnit.MILLISECONDS) } else io.execute(job)
        if (report != null) runCatching { onError?.invoke() }
    }

    // ------------------------------------------------ error reports waiting for the dashboard (survive a crash)
    private const val CONTEXT_LINES = 15
    private const val MAX_PENDING = 20

    private fun compact(line: String): String = runCatching {
        val o = JSONObject(line)
        "${o.optString("t").drop(11).take(12)} ${o.optString("l")} ${o.optString("tag")}: ${o.optString("m").take(300)}"
    }.getOrDefault(line.take(300))

    private fun pendingFile() = dir?.let { File(it, "pending.jsonl") }

    private fun addPending(report: String) {
        val f = pendingFile() ?: return
        val lines = (if (f.exists()) f.readLines() else emptyList()) + report
        f.writeText(lines.takeLast(MAX_PENDING).joinToString("\n", postfix = "\n"))
    }

    /** error reports not yet sent (oldest first, at most 20) */
    fun pendingReports(): List<String> = runCatching {
        io.submit(Callable<List<String>> { pendingFile()?.takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList() })
            .get(3, TimeUnit.SECONDS)
    }.getOrDefault(emptyList())

    /** removes the [sent] reports after the dashboard accepted them (new ones written meanwhile stay) */
    fun dropReports(sent: List<String>) {
        io.execute {
            val f = pendingFile() ?: return@execute
            if (!f.exists()) return@execute
            val rest = f.readLines().filter { it.isNotBlank() && it !in sent }
            if (rest.isEmpty()) f.delete() else f.writeText(rest.joinToString("\n", postfix = "\n"))
        }
    }

    private fun append(line: String) {
        val d = dir ?: return
        val f = File(d, "app.log")
        if (f.length() > MAX_FILE_BYTES) rotate(d)
        FileWriter(f, true).use { it.write(line + "\n") }
    }

    private fun rotate(d: File) {
        File(d, "app.${MAX_FILES - 1}.log").delete()
        for (i in MAX_FILES - 2 downTo 1) File(d, "app.$i.log").takeIf { it.exists() }?.renameTo(File(d, "app.${i + 1}.log"))
        File(d, "app.log").renameTo(File(d, "app.1.log"))
    }

    fun recent(): List<String> = synchronized(ring) { ring.toList() }
    fun addListener(l: (String) -> Unit) { listeners.add(l) }
    fun removeListener(l: (String) -> Unit) { listeners.remove(l) }

    fun readAll(): String {
        val d = dir ?: return ""
        val b = StringBuilder()
        for (i in MAX_FILES - 1 downTo 1) File(d, "app.$i.log").takeIf { it.exists() }?.let { b.append(it.readText()) }
        File(d, "app.log").takeIf { it.exists() }?.let { b.append(it.readText()) }
        return b.toString()
    }

    fun clear() {
        dir?.listFiles()?.filter { it.name != "pending.jsonl" }?.forEach { it.delete() }
        synchronized(ring) { ring.clear() }
    }
}
