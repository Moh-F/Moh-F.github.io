// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import org.json.JSONArray
import org.json.JSONObject

/** One downloadable file of a release. [abi] is null for a file that runs on every processor. */
data class ApkFile(val abi: String?, val url: String, val size: Long, val sha256: String?)

data class Release(val version: String, val date: String, val downloads: Int, val page: String, val files: List<ApkFile>)

data class HistoryEntry(val version: String, val date: String, val notes: Tri)

data class Feature(val icon: String, val title: Tri, val text: Tri)

/** How the newest release is found on GitHub; the same rules as `pick` in scripts/build.mjs of the online store. */
data class PickRule(val repo: String, val tag: String, val asset: String, val versionFromName: Boolean)

data class StoreApp(
    val n: Int,
    val slug: String,
    val platform: String,
    val pkg: String?,
    val minSdk: Int,
    val minAndroid: String,
    val devices: List<String>,
    val icon: String,
    val banner: String?,
    val category: Tri,
    val name: Tri,
    val short: Tri,
    val desc: Tri,
    val features: List<Feature>,
    val screens: List<String>,
    val history: List<HistoryEntry>,
    val downloaderCode: String?,
    val privacy: String?,
    val guide: String?,
    /** Page that explains how to use the app. */
    val howTo: String?,
    val rule: PickRule?,
    val release: Release?,
) {
    val isAndroid get() = platform == "android"

    /** Search in every language, so "صلاة" finds the app on an English device too. */
    fun matches(query: String): Boolean {
        val q = Text.fold(query)
        if (q.isEmpty()) return true
        return n.toString() == q || listOf(name, short, category).any { t -> listOf(t.ar, t.en, t.de).any { q in Text.fold(it) } }
    }
}

data class Catalog(val generated: String, val apps: List<StoreApp>, val self: StoreApp?) {
    companion object {
        val EMPTY = Catalog("", emptyList(), null)

        /** Throws when [json] is not a catalog; one broken app is left out instead of hiding all the others. */
        fun parse(json: String): Catalog {
            val o = JSONObject(json)
            require(o.getInt("v") == 1) { "unknown catalog version" }
            val list = o.getJSONArray("apps")
            val apps = (0 until list.length()).mapNotNull { i -> runCatching { app(list.getJSONObject(i)) }.getOrNull() }
            return Catalog(o.optString("generated"), apps, o.optJSONObject("store")?.let { s -> runCatching { app(s) }.getOrNull() })
        }

        private fun app(o: JSONObject): StoreApp {
            val slug = o.getString("slug")
            require(Regex("[a-z0-9-]+").matches(slug)) { "bad slug" }
            return StoreApp(
                n = o.getInt("n"),
                slug = slug,
                platform = o.getString("platform"),
                pkg = o.str("package"),
                minSdk = o.optInt("minSdk", 0),
                minAndroid = o.str("minAndroid") ?: "",
                devices = o.strings("devices"),
                icon = o.getString("icon"),
                banner = o.str("banner"),
                category = tri(o.getJSONObject("category")),
                name = tri(o.getJSONObject("name")),
                short = tri(o.getJSONObject("short")),
                desc = tri(o.getJSONObject("desc")),
                features = o.objects("features").map { f ->
                    fun part(l: String, i: Int) = f.getJSONArray(l).getString(i)
                    Feature(f.getString("i"), Tri(part("ar", 0), part("en", 0), part("de", 0)), Tri(part("ar", 1), part("en", 1), part("de", 1)))
                },
                screens = o.strings("screens"),
                history = o.objects("history").map { h -> HistoryEntry(h.str("version") ?: "", (h.str("date") ?: "").take(10), tri(h.getJSONObject("notes"))) },
                downloaderCode = o.str("dl"),
                privacy = o.str("privacy"),
                guide = o.str("guide"),
                howTo = o.str("howTo"),
                rule = o.optJSONObject("rule")?.let { r -> PickRule(r.getString("repo"), r.getString("tag"), r.getString("asset"), r.optBoolean("versionFromName")) },
                release = o.optJSONObject("release")?.let { release(it) },
            )
        }

        private fun release(o: JSONObject) = Release(
            o.getString("version"), (o.str("date") ?: "").take(10), o.optInt("downloads"), o.str("page") ?: "",
            o.objects("files").map { f -> ApkFile(f.str("abi"), f.getString("url"), f.optLong("size"), f.str("sha256")) }
                .filter { it.url.startsWith("https://") },
        )

        private fun tri(o: JSONObject): Tri {
            val en = o.str("en") ?: o.str("ar") ?: ""
            return Tri(o.str("ar") ?: en, en, o.str("de") ?: en)
        }

        private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
        private fun JSONObject.strings(k: String): List<String> = optJSONArray(k).let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) } }
        private fun JSONObject.objects(k: String): List<JSONObject> = optJSONArray(k).let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) } }
    }
}

object Text {
    /** Lower case, without Arabic vowel signs and with one form for each letter family (أ إ آ -> ا, ة -> ه, ى -> ي). */
    fun fold(s: String): String = buildString {
        for (c in s.trim().lowercase()) when (c) {
            in '\u064B'..'\u0652', '\u0640' -> {}
            'أ', 'إ', 'آ' -> append('ا')
            'ة' -> append('ه')
            'ى' -> append('ي')
            else -> append(c)
        }
    }
}

/** Picks the newest matching release out of GitHub's answer for `/repos/<repo>/releases`. */
object Releases {
    private val number = Regex("""\d+(?:\.\d+)+""")
    private val abis = listOf("armeabi-v7a", "arm64-v8a", "x86_64", "x86")

    fun abiOf(file: String): String? = abis.firstOrNull { file.contains(it, ignoreCase = true) }

    fun newest(rule: PickRule, json: String): Release? {
        val tag = Regex(rule.tag)
        val asset = Regex(rule.asset)
        val all = JSONArray(json)
        val hits = (0 until all.length()).map { all.getJSONObject(it) }
            .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") && tag.containsMatchIn(it.getString("tag_name")) }
            .sortedByDescending { it.optString("published_at") }
        for (r in hits) {
            val a = r.optJSONArray("assets") ?: continue
            val files = (0 until a.length()).map { a.getJSONObject(it) }
            val main = files.firstOrNull { asset.containsMatchIn(it.getString("name")) } ?: continue
            val tagName = r.getString("tag_name")
            val version = (if (rule.versionFromName || tagName.none { it.isDigit() }) number.find(r.optString("name"))?.value else null)
                ?: tagName.replace(Regex("^[A-Za-z-]*v", RegexOption.IGNORE_CASE), "")
            val ext = main.getString("name").substringAfterLast('.')
            val others = files.filter { it !== main && it.getString("name").endsWith(".$ext") && abiOf(it.getString("name")) != null }
            return Release(version, r.optString("published_at").take(10), 0, r.optString("html_url"), (listOf(main) + others).map {
                ApkFile(abiOf(it.getString("name")), it.getString("browser_download_url"), it.optLong("size"), it.optString("digest").removePrefix("sha256:").takeIf { d -> d.length == 64 })
            })
        }
        return null
    }
}

/** What the big button of an app does on this device. */
enum class AppStatus { NOT_INSTALLED, INSTALLED, UPDATE, TOO_OLD, OTHER_DEVICE, NO_RELEASE }

object Rules {
    /** Numeric comparison: 1.10.0 is newer than 1.9.9; anything after the numbers ("-debug") is ignored. */
    fun compare(a: String, b: String): Int {
        fun parts(s: String) = Regex("""\d+(?:\.\d+)*""").find(s)?.value?.split(".")?.map { it.toLongOrNull() ?: 0 } ?: emptyList()
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun status(app: StoreApp, installedVersion: String?, sdk: Int): AppStatus = when {
        !app.isAndroid -> AppStatus.OTHER_DEVICE
        installedVersion != null -> if (app.release != null && sdk >= app.minSdk && compare(app.release.version, installedVersion) > 0) AppStatus.UPDATE else AppStatus.INSTALLED
        app.release == null || app.release.files.isEmpty() -> AppStatus.NO_RELEASE
        sdk < app.minSdk -> AppStatus.TOO_OLD
        else -> AppStatus.NOT_INSTALLED
    }

    /** The oldest targetSdk Android [sdk] still updates without a question (docs of SessionParams.setRequireUserAction). */
    fun silentTarget(sdk: Int): Int = when {
        sdk <= 32 -> 29
        sdk == 33 -> 30
        sdk == 34 -> 31
        else -> sdk - 2
    }

    /** The smallest file made for this processor; the file for every processor otherwise. */
    fun file(release: Release, supportedAbis: List<String>): ApkFile? {
        for (abi in supportedAbis) release.files.firstOrNull { it.abi == abi }?.let { return it }
        return release.files.firstOrNull { it.abi == null }
    }

    /** The live answer from GitHub counts only when it is newer than the catalog. */
    fun fresher(catalog: Release?, live: Release?): Release? = when {
        live == null -> catalog
        catalog == null -> live
        compare(live.version, catalog.version) > 0 -> live.copy(downloads = catalog.downloads)
        else -> catalog
    }
}
