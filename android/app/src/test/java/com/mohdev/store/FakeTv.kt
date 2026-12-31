package com.mohdev.store

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** The developer connection of a Samsung TV, written from the protocol and not from the client: commands, files, late messages. */
class FakeTv(private val maxData: Int = 4096, private val refuse: Boolean = false, private val answer: (String) -> List<String>) : AutoCloseable {
    private val server = ServerSocket(0)
    val port get() = server.localPort
    val files = HashMap<String, ByteArray>()
    val commands = CopyOnWriteArrayList<String>()
    /** Mistakes of the client. */
    val faults = CopyOnWriteArrayList<String>()
    /** Answer to a file instead of taking it. */
    var noFiles: String? = null
    /** The TV drops the connection after this many bytes of a file. */
    var dropAfter = Int.MAX_VALUE

    init { thread(isDaemon = true) { while (true) { val s = runCatching { server.accept() }.getOrNull() ?: break; thread(isDaemon = true) { runCatching { serve(s) }; s.close() } } } }
    override fun close() = server.close()

    private class Msg(val cmd: String, val a0: Int, val a1: Int, val data: ByteArray)

    private fun serve(s: Socket) {
        if (refuse) return
        val ins = DataInputStream(s.getInputStream())
        fun le(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        fun read(): Msg {
            val h = ByteArray(24); ins.readFully(h)
            val b = le(h)
            val d = ByteArray(b.getInt(12)); ins.readFully(d)
            if (b.getInt(16) != d.sumOf { it.toInt() and 0xff }) faults += "checksum"
            if (b.getInt(20) != b.getInt(0).inv()) faults += "magic"
            if (d.size > maxData) faults += "message of ${d.size} bytes"
            return Msg(String(h, 0, 4), b.getInt(4), b.getInt(8), d)
        }
        fun send(cmd: String, a0: Int, a1: Int, d: ByteArray = ByteArray(0)) {
            val b = ByteBuffer.allocate(24 + d.size).order(ByteOrder.LITTLE_ENDIAN)
            b.put(cmd.toByteArray()).putInt(a0).putInt(a1).putInt(d.size).putInt(d.sumOf { it.toInt() and 0xff }).putInt(b.getInt(0).inv()).put(d)
            s.getOutputStream().write(b.array())
        }
        if (read().cmd != "CNXN") faults += "no CNXN"
        send("CNXN", 0x01000000, maxData, "device::\u0000".toByteArray())
        var mine = 40
        while (true) {
            val o = read()
            if (o.cmd != "OPEN") { if (o.cmd !in listOf("CLSE", "OKAY")) faults += "${o.cmd} without a stream"; continue }
            val service = String(o.data).trimEnd('\u0000')
            val id = ++mine
            fun out(d: ByteArray) { send("WRTE", id, o.a0, d); while (true) { val m = read(); if (m.cmd == "OKAY" && m.a0 == o.a0 && m.a1 == id) break; faults += "expected OKAY, got ${m.cmd}" } }
            when {
                service.startsWith("shell:") -> {
                    commands += service.removePrefix("shell:")
                    send("OKAY", id, o.a0)
                    for (part in answer(service.removePrefix("shell:"))) out(part.toByteArray())
                    send("CLSE", id, o.a0)
                    send("CLSE", id, o.a0)   // a late repeat must not end the next command
                }
                service == "sync:" -> {
                    send("OKAY", id, o.a0)
                    val buf = ByteArrayOutputStream()
                    fun take(n: Int): ByteArray? {
                        while (buf.size() < n) {
                            val m = read()
                            if (m.cmd == "CLSE") return null
                            if (m.cmd == "WRTE") { buf.write(m.data); send("OKAY", id, o.a0) }
                        }
                        val all = buf.toByteArray(); buf.reset(); buf.write(all, n, all.size - n)
                        return all.copyOf(n)
                    }
                    var name = ""
                    val file = ByteArrayOutputStream()
                    while (true) {
                        val h = take(8) ?: break
                        val n = le(h).getInt(4)
                        when (String(h, 0, 4)) {
                            "STAT" -> { take(n); out("STAT".toByteArray() + ByteArray(12)) }
                            "SEND" -> {
                                val path = String(take(n)!!)
                                name = path.substringBeforeLast(','); file.reset()
                                if (path.substringAfterLast(',').toInt() and 0x8000 == 0) faults += "not a plain file: $path"
                            }
                            "DATA" -> { file.write(take(n)!!); if (file.size() > dropAfter) return }
                            "DONE" -> {
                                val no = noFiles
                                if (no != null) out("FAIL".toByteArray() + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(no.length).array() + no.toByteArray())
                                else { files[name] = file.toByteArray(); out("OKAY".toByteArray() + ByteArray(4)) }
                            }
                            "QUIT" -> { send("CLSE", id, o.a0); break }
                            else -> { faults += "unknown sync message"; break }
                        }
                    }
                }
                else -> send("CLSE", 0, o.a0)   // a service this TV does not know
            }
        }
    }
}
