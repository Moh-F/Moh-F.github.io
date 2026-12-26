// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Tab { APPS, SEARCH, DEVICE, SETTINGS }

/** Where the user is. An open app page lies on top of the tab. */
object Nav {
    var tab by mutableStateOf(Tab.APPS)
        private set
    private val pages = mutableStateListOf<String>()
    val page: String? get() = pages.lastOrNull()
    var showLog by mutableStateOf(false)
    /** The app whose page was open last: the remote continues there after "back". */
    var last: String? = null
        private set

    fun go(t: Tab) { pages.clear(); if (t != tab) last = null; tab = t }
    fun open(slug: String) { if (page != slug) pages.add(slug); last = slug }

    /** The page that installs the app [slug] on a Samsung TV. */
    fun openTv(slug: String) { if (page != TV + slug) pages.add(TV + slug) }
    const val TV = "tv/"

    /** False when there is nothing to go back to: Android then leaves the app. */
    fun canGoBack() = pages.isNotEmpty() || tab != Tab.APPS
    fun back() { if (pages.isNotEmpty()) pages.removeAt(pages.size - 1) else go(Tab.APPS) }
}
