// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
// SHARED UPDATE SYSTEM: the source is Moh-F/App-Template, other apps hold a copy (scripts/sync-updater.py). Do not edit a copy.
package com.mohdev.store

import com.mohdev.store.core.Note
import com.mohdev.store.core.NoteKind
import com.mohdev.store.core.UpdateInfo
import com.mohdev.store.core.UpdateNotes
import com.mohdev.store.core.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateNotesTest {
    private val md = """
        ## 1.10.0
        - Fixed: the list
          opens again
        - New: **dark** theme

        ## My App 1.9.0
        - Better: faster start

        ## 1.8.0
        - New: old news
    """.trimIndent()

    @Test fun everythingSinceTheInstalledVersionSortedByKind() {
        assertEquals(
            listOf(Note(NoteKind.NEW, "dark theme"), Note(NoteKind.BETTER, "faster start"), Note(NoteKind.FIXED, "the list opens again")),
            UpdateNotes.parse(md, "1.8.0"),
        )
    }

    @Test fun versionsCompareByNumber() {
        assertEquals(2, UpdateNotes.parse(md, "1.9.0").size)
        assertTrue(UpdateNotes.compare("1.10.0", "1.9.9") > 0)
        assertEquals(0, UpdateNotes.compare("v1.2", "1.2.0"))
    }

    @Test fun newBuildOfTheSameVersionShowsItsPoints() {
        assertEquals(listOf("dark theme", "the list opens again"), UpdateNotes.parse(md, "1.10.0").map { it.text })
    }

    @Test fun trialOnlyWhenNewerThanTheRelease() {
        fun u(build: Int, trial: Boolean) = UpdateInfo("1.0", build, 1, false, emptyMap(), "", "", trial = trial)
        assertEquals(7, Updater.newest(u(6, false), u(7, true))?.build)
        assertEquals(false, Updater.newest(u(8, false), u(7, true))?.trial)
        assertEquals(false, Updater.newest(u(7, false), u(7, true))?.trial)
        assertEquals(null, Updater.newest(null, null))
    }

    @Test fun firstMatchingPlatformIsTaken() {
        fun a(name: String) = """"$name":{"url":"https://x/$name.apk","sha256":"A"}"""
        val json = """{"version":"2.0","build":2,"assets":{${a("android")},${a("android-arm64-v8a")}}}"""
        assertEquals("https://x/android-arm64-v8a.apk", Updater.parse(json, 1, "android-arm64-v8a", "android")?.url)
        assertEquals("https://x/android.apk", Updater.parse(json, 1, "android-armeabi-v7a", "android")?.url)
        assertEquals("https://x/android.apk", Updater.parse(json, 1)?.url)
        assertEquals(null, Updater.parse(json, 1, "windows"))
    }

    @Test fun arabicAndGermanLabels() {
        val ar = UpdateNotes.parse("- جديد: أ\n- أفضل: ب\n- أُصلح: ج", "1.0")
        assertEquals(listOf(NoteKind.NEW, NoteKind.BETTER, NoteKind.FIXED), ar.map { it.kind })
        assertEquals(listOf("أ", "ب", "ج"), ar.map { it.text })
        assertEquals(Note(NoteKind.FIXED, "x"), UpdateNotes.parse("* Behoben: x", "1.0").single())
    }

    @Test fun oldNotesWithoutLabelsStillShow() {
        val old = "الإصدار 0.19.6: خيار تجريبي جديد"
        assertEquals(listOf(Note(NoteKind.OTHER, old)), UpdateNotes.parse(old, "0.19.5"))
        assertEquals(Note(NoteKind.OTHER, "Remote: OK opens"), UpdateNotes.parse("- Remote: OK opens", "1.0").single())
        assertTrue(UpdateNotes.parse("", "1.0").isEmpty())
    }
}
