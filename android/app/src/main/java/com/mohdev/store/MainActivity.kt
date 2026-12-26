// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.mohdev.store.core.ProvideAdaptive
import com.mohdev.store.core.Settings
import com.mohdev.store.core.Installer
import com.mohdev.store.core.Store
import com.mohdev.store.ui.AppRoot
import com.mohdev.store.ui.Nav
import com.mohdev.store.ui.Tab
import com.mohdev.store.ui.currentPalette
import androidx.compose.runtime.SideEffect
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.syncWithActivity()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            ProvideAdaptive {
                val light = !currentPalette().dark
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
                }
                AppRoot()
            }
        }
        if (savedInstanceState == null) route(intent)
        // once, so that "updates available" can be shown at all; TVs have no place for notifications
        if (Build.VERSION.SDK_INT >= 33 && !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            val p = getSharedPreferences("store", MODE_PRIVATE)
            if (!p.getBoolean("askedNotify", false)) { p.edit().putBoolean("askedNotify", true).apply(); askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        route(intent)
    }

    /** mohstore://app/<slug> from the online store, or the "updates" notification. */
    private fun route(i: Intent?) {
        val u = i?.data
        if (u?.scheme == "mohstore") u.lastPathSegment?.takeIf { Regex("[a-z0-9-]+").matches(it) }?.let { Nav.open(it) }
        else if (i?.getStringExtra("tab") == "device") Nav.go(Tab.DEVICE)
    }

    override fun onStart() { super.onStart(); Installer.visible = true }
    override fun onStop() { Installer.visible = false; super.onStop() }

    override fun onResume() {
        super.onResume()
        // back from Android's "uninstall" or "install unknown apps" page
        Store.resumePermission()
        lifecycleScope.launch { Store.rescan() }
    }
}
