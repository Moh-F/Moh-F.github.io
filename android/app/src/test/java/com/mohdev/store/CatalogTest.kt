package com.mohdev.store

import com.mohdev.store.core.ApkFile
import com.mohdev.store.core.AppStatus
import com.mohdev.store.core.Catalog
import com.mohdev.store.core.PickRule
import com.mohdev.store.core.Release
import com.mohdev.store.core.Releases
import com.mohdev.store.core.Rules
import com.mohdev.store.core.StoreApp
import com.mohdev.store.ui.plain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    private fun t(s: String) = """{"ar":"$s","en":"$s","de":"$s"}"""
    private fun app(slug: String = "a") =
        """{"n":3,"slug":"$slug","platform":"android","package":"com.x.a","minSdk":24,"devices":["tv"],"icon":"https://x/i.png",
           "category":${t("أدوات")},"name":${t("مواقيت الأذان")},"short":${t("s")},"desc":${t("d")},
           "release":{"version":"1.2.0","date":"2026-12-01T10:00:00Z","files":[{"abi":null,"url":"https://x/u.apk","size":9,"sha256":null},
             {"abi":"armeabi-v7a","url":"https://x/v7.apk","size":3},{"abi":"x86","url":"http://x/bad.apk","size":3}]}}"""
    private fun parse(vararg apps: String) = Catalog.parse("""{"v":1,"generated":"g","store":null,"apps":[${apps.joinToString()}]}""")
    private val a: StoreApp = parse(app()).apps[0]

    @Test fun parsesAndKeepsGoodAppsWhenOneIsBroken() {
        val c = parse(app("ok"), """{"slug":"broken"}""", app("../evil"))
        assertEquals(listOf("ok"), c.apps.map { it.slug })
        assertEquals("2026-12-01", c.apps[0].release?.date)
        assertNull(c.self)
        assertTrue("http files are dropped", c.apps[0].release!!.files.none { it.url.startsWith("http://") })
    }

    @Test(expected = Exception::class) fun rejectsOtherVersions() { Catalog.parse("""{"v":2,"apps":[]}""") }

    @Test fun versionsAreComparedAsNumbers() {
        assertTrue(Rules.compare("1.10.0", "1.9.9") > 0)
        assertEquals(0, Rules.compare("1.2", "1.2.0"))
        assertEquals(0, Rules.compare("v1.2.0-debug", "1.2.0"))
        assertTrue(Rules.compare("2.1.304", "2.1.90") > 0)
    }

    @Test fun statusOfAnApp() {
        assertEquals(AppStatus.NOT_INSTALLED, Rules.status(a, null, 25))
        assertEquals(AppStatus.TOO_OLD, Rules.status(a, null, 23))
        assertEquals(AppStatus.UPDATE, Rules.status(a, "1.1.9", 25))
        assertEquals(AppStatus.INSTALLED, Rules.status(a, "1.2.0", 25))
        assertEquals("a newer local build is not downgraded", AppStatus.INSTALLED, Rules.status(a, "1.3.0", 25))
        assertEquals(AppStatus.NO_RELEASE, Rules.status(a.copy(release = null), null, 25))
        assertEquals(AppStatus.OTHER_DEVICE, Rules.status(a.copy(platform = "tizen"), null, 25))
    }

    @Test fun picksTheFileForTheProcessor() {
        val r = a.release!!
        assertEquals("https://x/v7.apk", Rules.file(r, listOf("armeabi-v7a", "armeabi"))?.url)
        assertEquals("https://x/u.apk", Rules.file(r, listOf("arm64-v8a"))?.url)
        assertNull(Rules.file(Release("1", "", 0, "", listOf(ApkFile("x86", "https://x", 1, null))), listOf("arm64-v8a")))
    }

    @Test fun searchIgnoresArabicLetterForms() {
        assertTrue(a.matches("الاذان"))
        assertTrue(a.matches("ادوات"))
        assertTrue(a.matches("3"))
        assertFalse(a.matches("iptv"))
    }

    private fun rel(tag: String, date: String, name: String, vararg assets: String, pre: Boolean = false): String {
        val files = assets.joinToString { """{"name":"$it","size":1,"browser_download_url":"https://x/$tag/$it","digest":"sha256:${"a".repeat(64)}"}""" }
        return """{"tag_name":"$tag","name":"$name","draft":false,"prerelease":$pre,"published_at":"$date","html_url":"h","assets":[$files]}"""
    }

    @Test fun newestReleaseFollowsTheRulesOfTheOnlineStore() {
        val json = "[" + listOf(
            rel("v1.9.0", "2026-01-01T00:00:00Z", "A", "A-universal.apk"),
            rel("v1.10.0", "2026-02-01T00:00:00Z", "A", "A-arm64-v8a.apk", "A-universal.apk", "latest.json"),
            rel("v1.11.0", "2026-03-01T00:00:00Z", "A", "notes.txt"),
            rel("v2.0.0", "2026-04-01T00:00:00Z", "A", "A-universal.apk", pre = true),
            rel("tizen-v9.0.0", "2026-05-01T00:00:00Z", "T", "A.wgt"),
        ).joinToString() + "]"
        val r = Releases.newest(PickRule("o/r", "^v\\d", "-universal\\.apk$", false), json)!!
        assertEquals("1.10.0", r.version)
        assertEquals(listOf(null, "arm64-v8a"), r.files.map { it.abi })
        assertEquals("9.0.0", Releases.newest(PickRule("o/r", "^tizen-v", "\\.wgt$", false), json)!!.version)
        val rolling = "[" + rel("latest", "2026-02-01T00:00:00Z", "Mawaqit Home 2.1.304", "M.apk") + "]"
        assertEquals("2.1.304", Releases.newest(PickRule("o/r", "^latest$", "^M\\.apk$", true), rolling)!!.version)
        assertNull(Releases.newest(PickRule("o/r", "^x", "y", false), json))
    }

    @Test fun liveReleaseCountsOnlyWhenNewer() {
        val old = Release("1.0", "", 50, "", emptyList())
        val new = Rules.fresher(old, Release("1.1", "", 0, "", emptyList()))
        assertEquals("1.1", new?.version)
        assertEquals("the download count is kept", 50, new?.downloads)
        assertEquals("1.0", Rules.fresher(old, Release("0.9", "", 0, "", emptyList()))?.version)
    }

    @Test fun silentUpdatesNeedARecentTarget() {
        assertEquals(listOf(29, 29, 30, 31, 33, 34, 35), (31..37).map { Rules.silentTarget(it) })
    }

    @Test fun releaseNotesWithoutMarkdown() {
        assertEquals("• a b\nText", plain("## App 1.2.0\n- **a** `b`\nText"))
    }
}
