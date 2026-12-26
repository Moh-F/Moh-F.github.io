// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import com.mohdev.store.core.AppLog
import com.mohdev.store.core.Settings
import com.mohdev.store.core.SilentUpdate
import com.mohdev.store.core.Stats
import com.mohdev.store.core.Store

class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        Settings.init(this)
        Settings.syncFromSystem()
        Stats.init(this)
        AppLog.onError = { Stats.reportSoon(this) }
        Store.init(this)
        SilentUpdate.busy = { Store.busy() }
        SilentUpdate.init(this)
    }

    /** New apps get a drawn SVG icon until they have a real one. */
    override fun newImageLoader() = ImageLoader.Builder(this).components { add(SvgDecoder.Factory()) }.crossfade(true).build()
}
