// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
// SHARED UPDATE SYSTEM: the source is Moh-F/App-Template, other apps hold a copy (scripts/sync-updater.py). Do not edit a copy.
package com.mohdev.store.core

enum class NoteKind { NEW, BETTER, FIXED, OTHER }
data class Note(val kind: NoteKind, val text: String)

/**
 * Release notes as short points. Format of release_notes/{ar,en,de}.md (it also reads well as plain text, for old versions):
 *
 *     ## 1.4.0
 *     - New: one short sentence
 *     - Better: ...
 *     - Fixed: ...
 *
 * Labels: New / Better / Fixed, جديد / أفضل / أُصلح, Neu / Besser / Behoben. Older notes without labels still show, as plain points.
 */
object UpdateNotes {
    private val labels = listOf(
        NoteKind.NEW to listOf("جديد", "new", "neu"),
        NoteKind.BETTER to listOf("أفضل", "better", "besser"),
        NoteKind.FIXED to listOf("أُصلح", "أصلح", "fixed", "behoben"),
    )
    private val header = Regex("^#{1,6}\\s+(.*)$")
    private val number = Regex("\\d+(?:\\.\\d+)+")
    private val bullet = Regex("^\\s*[-*•]\\s+(.*)$")

    /** Compares "1.10.0" with "1.9.3" by numbers. */
    fun compare(a: String, b: String): Int {
        val x = number.find(a)?.value.orEmpty().split('.').map { it.toIntOrNull() ?: 0 }
        val y = number.find(b)?.value.orEmpty().split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrNull(i) ?: 0).compareTo(y.getOrNull(i) ?: 0)
            if (d != 0) return d
        }
        return 0
    }

    /**
     * All points of the versions newer than [installed]: somebody who skipped versions sees everything that is new for them.
     * A new build of the same version (trial builds) shows the points of that version.
     */
    fun parse(md: String, installed: String): List<Note> = points(md) { compare(it, installed) > 0 }.ifEmpty {
        val versions = md.lines().mapNotNull { l -> header.find(l.trim())?.let { number.find(it.groupValues[1])?.value } }
        val top = versions.maxWithOrNull(::compare) ?: return emptyList()
        points(md) { compare(it, top) == 0 }
    }

    private fun points(md: String, wanted: (String) -> Boolean): List<Note> {
        val out = ArrayList<String>()
        var use = true
        var inBullet = false
        for (raw in md.lines()) {
            val line = raw.trim()
            val h = header.find(line)
            if (h != null) {
                number.find(h.groupValues[1])?.let { use = wanted(it.value) }
                inBullet = false
                continue
            }
            if (line.isEmpty()) { inBullet = false; continue }
            if (!use) continue
            val b = bullet.find(line)
            when {
                b != null -> { out.add(b.groupValues[1]); inBullet = true }
                inBullet -> out[out.size - 1] = out.last() + " " + line   // wrapped line of the same point
                else -> out.add(line)
            }
        }
        return out.map(::note).filter { it.text.isNotEmpty() }.sortedBy { it.kind.ordinal }
    }

    private fun note(s: String): Note {
        val t = s.replace("**", "").replace("`", "").trim()
        val at = t.indexOf(':')
        if (at in 1..12) {
            val word = t.substring(0, at).trim().lowercase()
            labels.firstOrNull { word in it.second }?.let { return Note(it.first, t.substring(at + 1).trim()) }
        }
        return Note(NoteKind.OTHER, t)
    }
}
