package com.mohdev.store

import com.mohdev.store.core.SamsungInstaller
import com.mohdev.store.core.SamsungFinder
import com.mohdev.store.core.SamsungRules
import com.mohdev.store.core.TvPhase
import com.mohdev.store.core.TvProblem
import com.mohdev.store.core.TvStep
import com.mohdev.store.core.Wgt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.ServerSocket
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SamsungTest {
    private val tools = "/home/owner/share/tmp/sdk_tools"
    /** A throwaway certificate for the TVs TESTTV0000001 and TESTTV0000002. */
    private val cert = "MIIDaDCCAlCgAwIBAgIUNZSZGsfmxjvRSMpC4NT0WQLwZEYwDQYJKoZIhvcNAQELBQAwDzENMAsGA1UEAwwEdGVzdDAgFw0yNjEyMjYyMDUyNTNaGA8yMTI2MTIwMjIwNTI1M1owDzENMAsGA1UEAwwEdGVzdDCCASIwDQYJKoZIhvcNAQEBBQADggEPADCCAQoCggEBALKKXyQ6JGXiTZ8HjTAHxvLnqY8O6+uG2vq4uWFGTEQ776cNVsqa0uu8W8rQ/E/nmPUBRzSPHQMhJGQc7N+sIe5hhFPIRKpsiKpyeYEM2YSy6Zn16AuTwCXoxZFyUJG3Ubfw4gM01/cWChpFqYhgFadNVMidUIMRijY/6zjjcAD4uISc0tEKhQ2TzHK3dG0dJDoBInFEQ8NaKBtCmQT2Hh4kDnAdK4QqBhPPSd9T/crXpuDxxlhsUodnIRIalczvPiRhQoWOrJCyiqCpAoylmyA+u/Zcx4jTS01RSn9jwASyq4PskmFRy8yNROXcYBuJ6uqa8qrfyWm2zUDETtHiw4cCAwEAAaOBuTCBtjAdBgNVHQ4EFgQUBtyYH8T0cvJa5XVh4YJjcf6W5JAwHwYDVR0jBBgwFoAUBtyYH8T0cvJa5XVh4YJjcf6W5JAwDwYDVR0TAQH/BAUwAwEB/zBjBgNVHREEXDBahhRVUk46dGl6ZW46cGFja2FnZWlkPYYgVVJOOnRpemVuOmRldmljZWlkPVRFU1RUVjAwMDAwMDGGIFVSTjp0aXplbjpkZXZpY2VpZD1URVNUVFYwMDAwMDAyMA0GCSqGSIb3DQEBCwUAA4IBAQAyEaoyLETPlkSYOul90l6y7MpSNGn6xeKYq4aIkDRn2dWueizo69BL9UwLbD/rrhz+lx/w2h1J/R8ZZgwBQWBDkMDdJ9Q9aBNz3dvEx/Tuqe/J8bqJMe/MhV9D/507WO5uNwOdejgU6DgTtuOhYPgLurpsGvqmyomV5w1ivkEoBv7WhPh2fkbLyDDbicfq3jH33M0hBi/hgufOd3zjpWY5ji68gEJOL/cku4eVu+oyvcAFSyrkFE3BTxJL+8hxcrQ2GM41Av7/RCW43yu/wdM6RMcPHlbOA3ZvNsxuMnXqTAxQ1Sl72ktGVma0yRTGUbi1qk8xxjXPQS6F8QFbidos"

    private fun pack(vararg files: Pair<String, String>): File = File.createTempFile("app", ".wgt").apply {
        deleteOnExit()
        ZipOutputStream(outputStream()).use { z -> for ((n, t) in files) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }

    private fun config(id: String) = "<?xml version=\"1.0\"?><widget id=\"https://x\" version=\"1.2.3\"\n viewmodes=\"maximized\"><tizen:application id=\"$id\" package=\"${id.take(10)}\" required_version=\"3.0\"/></widget>"
    private val signature = "<Signature><X509Data>\n<X509Certificate>$cert</X509Certificate></X509Data></Signature>"

    @Test fun packageTellsItsAppAndTvs() {
        val w = SamsungRules.wgt(pack("config.xml" to config("MwqtHomeTv.MawaqitHome"), "author-signature.xml" to "<x/>", "signature1.xml" to signature))
        assertEquals("MwqtHomeTv.MawaqitHome", w.appId)
        assertEquals("1.2.3", w.version)
        assertTrue(w.signed)
        assertEquals(listOf("TESTTV0000001", "TESTTV0000002"), w.tvs)
        assertTrue(w.until > System.currentTimeMillis())
        assertFalse(SamsungRules.wgt(pack("config.xml" to config("MwqtHomeTv.MawaqitHome"))).signed)
        // the id goes into a command on the TV
        assertTrue(runCatching { SamsungRules.wgt(pack("config.xml" to config("MwqtHomeTv.A;reboot"))) }.isFailure)
    }

    @Test fun tvTellsWhatIsMissing() {
        fun tv(mode: String, host: String) = SamsungRules.parse("""{"device":{"type":"Samsung SmartTV","name":"[TV] Wohnzimmer","modelName":"UE50MU6170","developerMode":"$mode","developerIP":"$host"}}""", "192.168.1.9", "192.168.1.23")!!
        assertEquals("Wohnzimmer", tv("0", "").name)
        assertEquals(TvStep.DEVELOPER_OFF, SamsungRules.step(tv("0", "0.0.0.0")))
        assertEquals(TvStep.OTHER_HOST, SamsungRules.step(tv("1", "192.168.1.50")))
        assertEquals(TvStep.READY, SamsungRules.step(tv("1", "192.168.1.23")))
        assertEquals("shown backwards", TvStep.READY, SamsungRules.step(tv("1", "23.1.168.192")))
        assertEquals("not told", TvStep.READY, SamsungRules.step(SamsungRules.parse("""{"device":{"type":"Samsung SmartTV"}}""", "192.168.1.9", "192.168.1.23")!!))
        assertNull(SamsungRules.parse("""{"device":{"type":"Speaker"}}""", "1.1.1.1", ""))
        assertNull(SamsungRules.parse("<html>", "1.1.1.1", ""))
        assertTrue(SamsungRules.isAddress("192.168.1.9"))
        for (bad in listOf("192.168.1", "192.168.1.300", "192.168.1.", "a.b.c.d", "")) assertFalse(bad, SamsungRules.isAddress(bad))
    }

    @Test fun tvAnswersOverPlainHttp() {
        ServerSocket(0).use { web ->
            thread(isDaemon = true) {
                web.accept().use { s ->
                    s.getInputStream().read(ByteArray(1000))
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n44\r\n{\"device\":{\"type\":\"Samsung SmartTV\",\"name\":\"TV\",\"developerMode\":\"1\"}}\r\n0\r\n\r\n".toByteArray())
                }
            }
            val tv = SamsungFinder.ask("127.0.0.1", port = web.localPort)!!
            assertEquals("127.0.0.1", tv.me)
            assertEquals(true, tv.developer)
        }
    }

    @Test fun installerOutput() {
        assertNull(SamsungRules.installProblem("app_id[A.B] install start\napp_id[A.B] installing[62]\napp_id[A.B] install completed"))
        assertEquals(TvProblem.PERMIT, SamsungRules.installProblem("app_id[A.B] install failed[118], reason: ..."))
        assertEquals(TvProblem.PERMIT, SamsungRules.installProblem("install failed[118012], reason: Check certificate error"))
        assertEquals(TvProblem.OTHER_AUTHOR, SamsungRules.installProblem("install failed[118, -11], reason: Author certificate not match :"))
        assertEquals(TvProblem.OTHER, SamsungRules.installProblem("install failed[7]"))
        assertEquals(62, SamsungRules.percent("installing[10]\ninstalling[62]"))
        assertNull(SamsungRules.percent("install failed[118]"))
    }

    // ------------------------------------------------ the whole way to a TV

    private val body = ByteArray(300_123) { (it * 31).toByte() }
    private val file = File.createTempFile("body", ".wgt").apply { writeBytes(body); deleteOnExit() }
    private val wgt = Wgt("MwqtHomeTv.MawaqitHome", "1.0", true, listOf("TESTTV0000001"), Long.MAX_VALUE)

    private fun answers(id: String = "TESTTV0000001", install: List<String> = listOf("install start\n", "installing[40]\n", "installing[90]\ninstall completed\n")): (String) -> List<String> = { c ->
        when {
            c == "0 getduid" -> listOf("$id\n")
            c.startsWith("0 vd_appinstall") -> install
            c == "0 applist" -> listOf("'YouTube'  '111299001912'\n")
            else -> emptyList()
        }
    }

    private fun problem(tv: FakeTv, permit: File? = null): TvProblem? = try {
        SamsungInstaller.transfer("127.0.0.1", tv.port, file, wgt, permit) { _, _ -> }
        null
    } catch (e: SamsungInstaller.Failure) { e.problem }

    @Test fun installsOnTheTv() {
        for (max in listOf(4096, 1024, 262_144)) FakeTv(max, answer = answers()).use { tv ->
            val steps = ArrayList<Pair<TvPhase, Float>>()
            val permit = File.createTempFile("device-profile", ".xml").apply { writeText("<profile/>"); deleteOnExit() }
            assertEquals(wgt.appId, SamsungInstaller.transfer("127.0.0.1", tv.port, file, wgt, permit) { p, f -> steps += p to f })
            assertArrayEquals(body, tv.files["$tools/tmp/${wgt.appId}.wgt"])
            assertEquals("<profile/>", String(tv.files["$tools/device-profile.xml"]!!))
            assertTrue("0 vd_appinstall ${wgt.appId} $tools/tmp/${wgt.appId}.wgt" in tv.commands)
            assertEquals(emptyList<String>(), tv.faults)
            assertTrue(TvPhase.SENDING to 1f in steps && TvPhase.INSTALLING to 0.9f in steps)
        }
    }

    @Test fun everyRefusalHasItsReason() {
        FakeTv(answer = answers(id = "ANOTHERTV0001")).use { tv ->
            assertEquals(TvProblem.OTHER_TV, problem(tv))
            assertTrue("nothing is sent to the wrong TV", tv.files.isEmpty())
        }
        FakeTv(refuse = true, answer = answers()).use { assertEquals(TvProblem.REFUSED, problem(it)) }
        val closed = ServerSocket(0).use { it.localPort }
        try { SamsungInstaller.transfer("127.0.0.1", closed, file, wgt, null) { _, _ -> }; fail() } catch (e: SamsungInstaller.Failure) { assertEquals(TvProblem.REFUSED, e.problem) }
        FakeTv(answer = answers(install = listOf("install failed[118]\n"))).use { assertEquals(TvProblem.PERMIT, problem(it)) }
        FakeTv(answer = answers(install = emptyList())).use { assertEquals("silence is not success", TvProblem.OTHER, problem(it)) }
        FakeTv(answer = answers()).use { it.noFiles = "Permission denied"; assertEquals(TvProblem.OTHER, problem(it)) }
        FakeTv(answer = answers()).use { it.dropAfter = 50_000; assertEquals(TvProblem.LOST, problem(it)) }
        FakeTv(answer = answers(id = "closed")).use { assertNull("an unknown answer does not stop the installation", problem(it)) }
    }
}
