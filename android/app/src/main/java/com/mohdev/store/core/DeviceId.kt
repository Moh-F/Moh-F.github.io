// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaDrm
import android.os.Build
import android.provider.Settings.Secure
import java.security.MessageDigest
import java.util.UUID

/**
 * Who this device is for the shared dashboard, the same way as in Mawaqit Home. The dashboard gives every device one
 * permanent code (MS-XXXX-XXXX), shown in the settings. So that the code is the same after the store was removed and
 * installed again, two fingerprints go along: SHA-256 of the Widevine device id (stays after a reinstall, mostly also
 * after a factory reset) and of ANDROID_ID. Salted per app: they cannot be turned back into the ids nor compared with
 * another app. This has nothing to do with licences; the store is free.
 */
object DeviceId {
    /** Never change it, not even with a new app name: every device would be a new one for the dashboard. */
    private const val SALT = "moh-store-lic-v1:"
    private val WIDEVINE = UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed")
    private val CODE = Regex("[A-Z]{1,4}-[0-9A-Z]{4}-[0-9A-Z]{4}")

    private var prints: Prints? = null

    /** The first and the second fingerprint, null where the device has none. */
    data class Prints(val first: String?, val second: String?)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("stats", Context.MODE_PRIVATE)

    /** The random id of this installation. */
    @Synchronized fun id(ctx: Context): String = prefs(ctx).getString("id", null) ?: newId(ctx)

    /** The dashboard says this id belongs to another device (copied to a new phone): make an own one. */
    @Synchronized fun renew(ctx: Context) {
        prefs(ctx).edit().remove("code").apply()
        newId(ctx)
    }

    private fun newId(ctx: Context) =
        UUID.randomUUID().toString().replace("-", "").also { prefs(ctx).edit().putString("id", it).apply() }

    /** The permanent code, or "" before the first contact with the dashboard. */
    fun code(ctx: Context): String = prefs(ctx).getString("code", null) ?: ""

    fun saveCode(ctx: Context, code: String) {
        if (validCode(code)) prefs(ctx).edit().putString("code", code).apply()
    }

    fun validCode(code: String) = CODE.matches(code)

    /** Read once; asks the DRM service, so not on the main thread. */
    @Synchronized fun fingerprints(ctx: Context): Prints =
        prints ?: choose(widevine(), androidId(ctx)).also { prints = it }

    /** Pure rule: the hardware id first, the id of the installation of Android second. */
    fun choose(widevine: String?, androidId: String?): Prints {
        val android = androidId?.let { hash("aid:$it") }
        return if (widevine == null) Prints(android, null) else Prints(hash("wv:$widevine"), android)
    }

    fun hash(s: String): String = hex(MessageDigest.getInstance("SHA-256").digest((SALT + s).toByteArray()))

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(java.util.Locale.US, it) }

    /** null without Widevine or when its service is down */
    private fun widevine(): String? = runCatching {
        val drm = MediaDrm(WIDEVINE)
        try {
            drm.getPropertyByteArray(MediaDrm.PROPERTY_DEVICE_UNIQUE_ID).takeIf { it.isNotEmpty() }?.let(::hex)
        } finally {
            if (Build.VERSION.SDK_INT >= 28) drm.close() else @Suppress("DEPRECATION") drm.release()
        }
    }.getOrNull()

    @SuppressLint("HardwareIds")
    private fun androidId(ctx: Context): String? =
        runCatching { Secure.getString(ctx.contentResolver, Secure.ANDROID_ID) }.getOrNull()
            ?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }   // an id many old ROMs share
}
