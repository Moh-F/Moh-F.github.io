// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Small HTTP helper: text with an ETag cache, and large files that continue after an interruption. */
object Net {
    private const val AGENT = "Mofaro-Store"

    class HttpError(val code: Int) : IOException("HTTP $code")

    private fun open(url: String): HttpURLConnection {
        require(url.startsWith("https://")) { "only https" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", AGENT)
        }
    }

    /** Body of [url]; the copy in [cache] is reused while the server says it has not changed. */
    fun text(url: String, cache: File): String {
        val tagFile = File(cache.path + ".etag")
        val c = open(url)
        try {
            if (cache.exists() && tagFile.exists()) c.setRequestProperty("If-None-Match", tagFile.readText())
            when (val code = c.responseCode) {
                304 -> return cache.readText()
                200 -> {}
                else -> throw HttpError(code)
            }
            val body = c.inputStream.bufferedReader().use { it.readText() }
            cache.parentFile?.mkdirs()
            tagFile.delete()   // never a new tag next to an old body
            cache.writeText(body)
            c.getHeaderField("ETag")?.let { tagFile.writeText(it) }
            return body
        } finally { c.disconnect() }
    }

    /**
     * Downloads [url] to [out] and continues a partial file. [progress] gets (bytes so far, total) and returns false to stop.
     * The checksum covers the whole file, so a wrong or half file is never installed.
     */
    fun file(url: String, out: File, size: Long, sha256: String?, progress: (Long, Long) -> Boolean): Boolean {
        val part = File(out.path + ".part")
        out.parentFile?.mkdirs()
        if (size > 0 && part.length() > size) part.delete()
        if (size <= 0 || part.length() < size) {
            val have = part.length()
            val c = open(url)
            try {
                if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
                val code = c.responseCode
                if (code != 200 && code != 206) { if (code == 416) part.delete(); throw HttpError(code) }
                var got = if (code == 206) have else 0L
                val total = if (size > 0) size else if (c.contentLengthLong > 0) got + c.contentLengthLong else 0L
                c.inputStream.use { ins ->
                    FileOutputStream(part, code == 206).use { os ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            os.write(buf, 0, n)
                            got += n
                            if (!progress(got, total)) return false
                        }
                    }
                }
                if (total in 1..Long.MAX_VALUE && got != total) throw IOException("connection ended early")
            } finally { c.disconnect() }
        }
        if (sha256 != null && hash(part) != sha256.lowercase()) {
            part.delete()
            throw IOException("checksum mismatch")
        }
        out.delete()
        if (!part.renameTo(out)) throw IOException("cannot save the file")
        return true
    }

    fun hash(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
