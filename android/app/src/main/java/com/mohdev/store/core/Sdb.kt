// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Client for the developer connection of a Samsung TV ("sdb", port 26101). It is the ADB protocol of old Android
 * versions without a login: the TV only looks at the address, which must be the "Host PC IP" of its Developer mode.
 * Blocking, one command at a time.
 */
class Sdb private constructor(private val sock: Socket) : AutoCloseable {
    /** The TV closed the connection at once: Developer mode is off or belongs to another address. */
    class Refused : IOException("the TV refused the developer connection")

    /** The TV answered a file transfer with an error. */
    class Rejected(msg: String) : IOException(msg)

    private class Msg(val cmd: Int, val a0: Int, val a1: Int, val data: ByteArray)

    private val ins = DataInputStream(sock.getInputStream().buffered(64 * 1024))
    private val out = sock.getOutputStream()
    private var chunk = MAX_DATA
    private var lastId = 0

    private fun send(cmd: Int, a0: Int, a1: Int, data: ByteArray = ByteArray(0)) {
        val b = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.size).putInt(data.sumOf { it.toInt() and 0xff }).putInt(cmd.inv()).put(data)
        out.write(b.array())
        out.flush()
    }

    private fun receive(): Msg {
        val head = ByteArray(24)
        ins.readFully(head)
        val h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = h.int
        val a0 = h.int
        val a1 = h.int
        val size = h.int
        if (h.getInt(20) != cmd.inv() || size !in 0..(1 shl 20)) throw IOException("not an sdb answer")
        return Msg(cmd, a0, a1, ByteArray(size).also { ins.readFully(it) })
    }

    private fun login() {
        try {
            send(CNXN, VERSION, MAX_DATA, "host::\u0000".toByteArray())
            while (true) {
                val m = receive()
                if (m.cmd != CNXN) continue
                chunk = m.a1.coerceIn(1024, MAX_DATA)
                return
            }
        } catch (e: EOFException) { throw Refused() } catch (e: SocketException) { throw Refused() }
    }

    /** One stream to a service of the TV. Messages of an earlier stream may still arrive and are skipped. */
    private inner class Stream(service: String) {
        private val id = ++lastId
        private var remote = 0
        private val waiting = ByteArrayOutputStream()
        var closed = false
            private set

        init {
            send(OPEN, id, 0, "$service\u0000".toByteArray())
            while (remote == 0 && !closed) step()
        }

        /** Handles one message; true for the answer to something written. */
        private fun step(): Boolean {
            val m = receive()
            if (m.a1 != id) return false
            when (m.cmd) {
                OKAY -> { remote = m.a0; return true }
                WRTE -> { waiting.write(m.data); send(OKAY, id, m.a0) }
                CLSE -> { closed = true; if (m.a0 != 0) send(CLSE, id, m.a0) }
            }
            return false
        }

        fun write(data: ByteArray) {
            if (closed) throw IOException("the TV closed the transfer")
            send(WRTE, id, remote, data)
            while (!step()) if (closed) throw IOException("the TV closed the transfer")
        }

        /** What arrived since the last call; waits for more, null at the end. */
        fun read(): ByteArray? {
            while (waiting.size() == 0) { if (closed) return null; step() }
            return waiting.toByteArray().also { waiting.reset() }
        }

        fun arrived(): Boolean = waiting.size() > 0

        fun close() { if (!closed) { send(CLSE, id, remote); closed = true } }
    }

    /** Runs one command. [progress] gets the whole output so far, each time more arrives. */
    fun shell(command: String, timeoutMs: Int = 20_000, progress: (String) -> Unit = {}): String {
        sock.soTimeout = timeoutMs
        val s = Stream("shell:$command")
        val all = ByteArrayOutputStream()
        while (true) {
            all.write(s.read() ?: break)
            progress(all.toString("UTF-8"))
        }
        return all.toString("UTF-8").trim()
    }

    /** The folder for files of the developer tools; TVs that do not know the question use the usual one. */
    fun toolFolder(): String = try {
        sock.soTimeout = 4_000
        val s = Stream("capability:")
        val all = ByteArrayOutputStream()
        while (true) all.write(s.read() ?: break)
        Regex("""sdk_toolpath:(/[\w./-]+)""").find(all.toString("ISO-8859-1"))?.groupValues?.get(1)?.trimEnd('/') ?: TOOLS
    } catch (e: SocketTimeoutException) { TOOLS }

    /** Copies [file] to [remote] on the TV. */
    fun push(file: File, remote: String, progress: (Long, Long) -> Unit = { _, _ -> }) {
        sock.soTimeout = 30_000
        val s = Stream("sync:")
        if (s.closed) throw IOException("the TV does not accept files")
        fun part(id: String, n: Int, data: ByteArray = ByteArray(0), size: Int = data.size) =
            ByteBuffer.allocate(8 + size).order(ByteOrder.LITTLE_ENDIAN).put(id.toByteArray()).putInt(n).put(data, 0, size).array()
        val target = "$remote,33188".toByteArray()   // a plain file, rw-r--r--
        s.write(part("SEND", target.size, target))
        val total = file.length()
        var sent = 0L
        file.inputStream().use { i ->
            val buf = ByteArray(chunk - 8)
            while (!s.arrived()) {   // an early answer is an error
                val n = i.read(buf)
                if (n < 0) break
                s.write(part("DATA", n, buf, n))
                sent += n
                progress(sent, total)
            }
        }
        if (!s.arrived()) s.write(part("DONE", (file.lastModified() / 1000).toInt()))
        val answer = ByteArrayOutputStream()
        while (answer.size() < 8) answer.write(s.read() ?: break)
        val a = answer.toByteArray()
        if (a.size < 4 || String(a, 0, 4) != "OKAY") throw Rejected(if (a.size > 8) String(a, 8, a.size - 8) else "file transfer failed")
        runCatching { s.write(part("QUIT", 0)) }
        s.close()
    }

    override fun close() { runCatching { sock.close() } }

    companion object {
        const val PORT = 26101
        const val TOOLS = "/home/owner/share/tmp/sdk_tools"
        private const val VERSION = 0x01000000
        private const val MAX_DATA = 4096   // every version of the TV software takes this
        private fun word(s: String) = ByteBuffer.wrap(s.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).int
        private val CNXN = word("CNXN")
        private val OPEN = word("OPEN")
        private val OKAY = word("OKAY")
        private val WRTE = word("WRTE")
        private val CLSE = word("CLSE")

        fun connect(ip: String, port: Int = PORT): Sdb {
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(ip, port), 5_000)
                s.soTimeout = 10_000
                return Sdb(s).apply { login() }
            } catch (e: Exception) {
                runCatching { s.close() }
                throw e
            }
        }
    }
}
