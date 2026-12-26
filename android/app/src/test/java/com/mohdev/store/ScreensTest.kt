package com.mohdev.store

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import coil.Coil
import coil.ImageLoader
import coil.map.Mapper
import com.mohdev.store.core.Catalog
import com.mohdev.store.core.InstalledApp
import com.mohdev.store.core.Phase
import com.mohdev.store.core.ProvideAdaptive
import com.mohdev.store.core.DeviceId
import com.mohdev.store.core.SamsungInstaller
import com.mohdev.store.core.SamsungTv
import com.mohdev.store.core.Settings
import com.mohdev.store.core.Stats
import com.mohdev.store.core.Store
import com.mohdev.store.core.Task
import com.mohdev.store.core.TvPhase
import com.mohdev.store.core.TvProblem
import com.mohdev.store.core.TvTask
import com.mohdev.store.core.UpdateInfo
import com.mohdev.store.ui.Nav
import com.mohdev.store.ui.SelfUpdate
import com.mohdev.store.ui.Shell
import com.mohdev.store.ui.Tab
import com.mohdev.store.ui.Themed
import com.mohdev.store.ui.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * Draws the real screens on the JVM with the real catalog (built by `OFFLINE=1 node scripts/build.mjs`) and saves
 * them under build/screens: phone, tablet and TV, Arabic / English / German, dark and light.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val site = File("../../_site")

    @Before fun data() {
        assumeTrue("build the site first", File(site, "catalog.json").exists())
        val pictures = Mapper<String, File> { url, _ -> File(site, url.removePrefix("https://moh-f.github.io/")).takeIf { it.exists() } }
        Coil.setImageLoader(ImageLoader.Builder(rule.activity.application).components { add(pictures) }.allowHardware(false).build())
        val c = Catalog.parse(File(site, "catalog.json").readText())
        fun local(slug: String, version: String?) = c.apps.first { it.slug == slug }
            .let { InstalledApp(it.pkg!!, it.name.en, version ?: it.release!!.version, 1, 30_000_000, 0, system = false, launchable = true) }
        val mine = listOf(local("fa-iptv", "1.0.0"), local("mawaqit-home", "2.0.1"), local("device-agent", null))
        val others = listOf("YouTube" to "20.1", "VLC" to "3.6.5", "Kodi" to "21.2")
            .map { (n, v) -> InstalledApp("x.$n", n, v, 1, 61_000_000, 0, system = false, launchable = true) }
        Store.preview(c, (mine + others).associateBy { it.pkg })
        Store.tasks.clear()
        Nav.go(Tab.APPS)
        Settings.set("theme", "system")
    }

    /** The code of the dashboard stands in the settings and a tap copies it, so that it can be sent to the developer. */
    @Test @Config(qualifiers = "en-w411dp-h891dp-notnight-xhdpi") fun deviceCode() {
        DeviceId.saveCode(rule.activity, "null")
        assertEquals("", DeviceId.code(rule.activity))
        show("en")
        rule.runOnUiThread { Nav.go(Tab.SETTINGS) }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("appears after the first connection", substring = true))
        DeviceId.saveCode(rule.activity, "MF-3B9C-2D7E")
        rule.runOnUiThread { Stats.init(rule.activity) }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Device code: MF-3B9C-2D7E"))
        shoot("phone-en-device-code")
        rule.onNodeWithText("Device code: MF-3B9C-2D7E").performClick()
        val clip = rule.activity.getSystemService(android.content.ClipboardManager::class.java)
        assertEquals("MF-3B9C-2D7E", clip.primaryClip?.getItemAt(0)?.text.toString())
        val id = DeviceId.id(rule.activity)
        assertEquals("the id stays", id, DeviceId.id(rule.activity))
        DeviceId.renew(rule.activity)
        assertTrue("a copied id and its code are replaced", DeviceId.id(rule.activity) != id && DeviceId.code(rule.activity).isEmpty())
    }

    private fun shoot(name: String) {
        // pictures are decoded in the background
        repeat(12) { rule.waitForIdle(); Thread.sleep(60); ShadowLooper.idleMainLooper() }
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            val colours = HashSet<Int>()
            for (x in 0 until b.width step 7) for (y in 0 until b.height step 7) colours.add(b.getPixel(x, y))
            assertTrue("$name is not an empty picture", colours.size > 20)
            File("build/screens").mkdirs()
            File("build/screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun show(lang: String) {
        Settings.set("language", lang, fromSystem = true)
        rule.setContent { ProvideAdaptive { Themed { Shell() } } }
    }

    private fun tour(prefix: String, lang: String) {
        show(lang)
        shoot("$prefix-apps")
        rule.runOnUiThread { Nav.open("fa-iptv") }
        shoot("$prefix-detail")
        rule.runOnUiThread { Nav.back(); Nav.go(Tab.DEVICE); Store.tasks["fa-iptv"] = Task(Phase.DOWNLOADING, 12_000_000, 28_000_000) }
        shoot("$prefix-device")
        rule.runOnUiThread { Nav.go(Tab.SETTINGS) }
        shoot("$prefix-settings")
    }

    @Test @Config(qualifiers = "ar-ldrtl-w411dp-h891dp-night-xhdpi") fun phoneArabicDark() = tour("phone-ar", "ar")
    @Test @Config(qualifiers = "de-w360dp-h640dp-notnight-xhdpi") fun smallPhoneGermanLight() = tour("phone-de-light", "de")
    @Test @Config(qualifiers = "en-w800dp-h1280dp-night-mdpi") fun tabletEnglish() = tour("tablet-en", "en")
    @Test @Config(qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-notnight-xhdpi") fun tvArabic() = tour("tv-ar", "ar")

    /** The remote alone reaches everything: start selection, page, back to the same app, and the menu at the side. */
    @OptIn(ExperimentalTestApi::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-television-notnight-xhdpi") fun tvRemote() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false) // as on a TV
        show("en")
        fun press(k: Key) { rule.onRoot().performKeyInput { pressKey(k) }; rule.mainClock.advanceTimeBy(300); rule.waitForIdle() }
        rule.mainClock.advanceTimeBy(300)
        shoot("tv-en-start")
        press(Key.DirectionRight)
        shoot("tv-en-right")
        press(Key.DirectionCenter)
        assertEquals("OK opens the second app", "mawaqit-home", Nav.page)
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        rule.onNode(hasClickAction() and hasText("Update")).assertIsFocused()
        shoot("tv-en-detail")
        repeat(4) { press(Key.DirectionDown) }
        shoot("tv-en-detail-down")
        rule.runOnUiThread { Nav.back() }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        press(Key.DirectionCenter)
        assertEquals("back selects the app that was open", "mawaqit-home", Nav.page)
        rule.runOnUiThread { Nav.go(Tab.APPS) }
        rule.mainClock.advanceTimeBy(300)
        repeat(3) { press(Key.DirectionLeft) }
        shoot("tv-en-menu")
        press(Key.DirectionDown); press(Key.DirectionDown)
        shoot("tv-en-menu-down")
    }

    @Test @Config(qualifiers = "en-w411dp-h891dp-night-xhdpi") fun searchAndSamsungPage() {
        show("en")
        rule.runOnUiThread { Nav.go(Tab.SEARCH) }
        shoot("phone-en-search")
        rule.runOnUiThread { Nav.open("fa-iptv-samsung") }
        shoot("phone-en-samsung")
        rule.onNodeWithText("My device").performClick()
        rule.waitForIdle()
        assertTrue(Nav.tab == Tab.DEVICE && Nav.page == null)
    }

    /** The way to a Samsung TV: nothing found, preparing the TV, ready, installing, done and refused. */
    private fun samsung(prefix: String, lang: String) {
        val tv = SamsungTv("192.168.178.40", "Samsung 6 Series (50)", "UE50MU6170", true, "192.168.178.20", "192.168.178.31")
        val ready = tv.copy(host = tv.me)
        val slug = "mawaqit-home-samsung"
        show(lang)
        rule.runOnUiThread { Nav.open(slug); Nav.openTv(slug) }
        fun state(name: String, list: List<SamsungTv>, chosen: SamsungTv?, t: TvTask?) {
            rule.waitForIdle()
            rule.runOnUiThread { SamsungInstaller.preview(list, chosen, t) }
            shoot("$prefix-samsung-$name")
        }
        state("none", emptyList(), null, null)
        state("prepare", listOf(tv), tv, null)
        state("ready", listOf(ready), ready, null)
        state("installing", listOf(ready), ready, TvTask(slug, TvPhase.SENDING, 0.62f))
        state("done", listOf(ready), ready, TvTask(slug, TvPhase.DONE))
        state("permit", listOf(ready), ready, TvTask(slug, TvPhase.FAILED, problem = TvProblem.PERMIT))
        rule.runOnUiThread { Nav.back() }
        assertEquals("back leads to the app", slug, Nav.page)
    }

    @Test @Config(qualifiers = "ar-ldrtl-w411dp-h891dp-night-xhdpi") fun samsungPhone() = samsung("phone-ar", "ar")
    @Test @Config(qualifiers = "de-w360dp-h640dp-notnight-xhdpi") fun samsungSmallPhone() = samsung("phone-de", "de")
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-television-notnight-xhdpi") fun samsungTv() = samsung("tv-en", "en")

    /** The store's own update: small notice first, the window only when it is asked for. */
    private fun selfUpdate(prefix: String, lang: String) {
        Settings.set("language", lang, fromSystem = true)
        val notes = listOf("ar", "en", "de").associateWith { File("../release_notes/$it.md").readText() }
        rule.setContent { ProvideAdaptive { Themed { Shell(); SelfUpdate() } } }
        rule.runOnUiThread { UpdateState.offer(UpdateInfo("0.1.0", 9999, 1, false, notes, "https://x/a.apk", "00", 5_000_000)) }
        shoot("$prefix-update-notice")
        assertTrue("only a notice", !UpdateState.open)
        rule.runOnUiThread { UpdateState.clear() }
    }

    @Test @Config(qualifiers = "ar-ldrtl-w411dp-h891dp-night-xhdpi") fun selfUpdatePhone() = selfUpdate("phone-ar", "ar")
    @Test @Config(qualifiers = "de-w960dp-h540dp-land-television-notnight-xhdpi") fun selfUpdateTv() = selfUpdate("tv-de", "de")

    /** The saved choice for the other apps survives the new name of the setting; the store itself starts with "silent". */
    @Test fun settingsKeepTheChoice() {
        val ctx = rule.activity.applicationContext
        val p = ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        p.edit().clear().putString("updateMode", "auto").commit()
        Settings.init(ctx)
        assertEquals("auto", Settings.str("appsUpdateMode"))
        assertEquals("silent", Settings.str("updateMode"))
        Settings.set("updateMode", "prompt")
        Settings.init(ctx)
        assertEquals("prompt", Settings.str("updateMode"))
        assertEquals("auto", Settings.str("appsUpdateMode"))
    }
}
