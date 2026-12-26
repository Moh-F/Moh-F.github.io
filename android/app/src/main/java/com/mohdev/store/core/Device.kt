// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.io.File
import java.security.MessageDigest

data class InstalledApp(
    val pkg: String,
    val label: String,
    val version: String,
    val code: Long,
    val size: Long,
    val updated: Long,
    val system: Boolean,
    val launchable: Boolean,
)

/** Everything the store asks Android's package manager. */
object Device {
    @Suppress("DEPRECATION")
    fun info(ctx: Context, pkg: String): InstalledApp? = runCatching { map(ctx, ctx.packageManager.getPackageInfo(pkg, 0)) }.getOrNull()

    private fun map(ctx: Context, p: PackageInfo): InstalledApp {
        val a = p.applicationInfo
        val flags = a?.flags ?: 0
        return InstalledApp(
            pkg = p.packageName,
            label = a?.loadLabel(ctx.packageManager)?.toString() ?: p.packageName,
            version = p.versionName ?: "",
            code = code(p),
            size = a?.sourceDir?.let { File(it).length() } ?: 0,
            updated = p.lastUpdateTime,
            system = flags and ApplicationInfo.FLAG_SYSTEM != 0,
            launchable = launchIntent(ctx, p.packageName) != null,
        )
    }

    @Suppress("DEPRECATION")
    fun code(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()

    /** Apps the user installed (and system apps that were updated by hand stay out). */
    fun userApps(ctx: Context): List<InstalledApp> =
        ctx.packageManager.getInstalledPackages(0)
            .filter { (it.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM == 0 }
            .map { map(ctx, it) }
            .sortedBy { it.label.lowercase() }

    fun launchIntent(ctx: Context, pkg: String): Intent? {
        val pm = ctx.packageManager
        val tv = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return if (tv) pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        else pm.getLaunchIntentForPackage(pkg) ?: pm.getLeanbackLaunchIntentForPackage(pkg)
    }

    fun open(ctx: Context, pkg: String): Boolean = launchIntent(ctx, pkg)?.let { start(ctx, it) } ?: false

    /** Android always asks the user before an app is removed. */
    fun uninstall(ctx: Context, pkg: String): Boolean =
        start(ctx, Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))

    fun details(ctx: Context, pkg: String): Boolean =
        start(ctx, Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))

    fun canInstall(ctx: Context): Boolean = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** The switch "install unknown apps" for this store. Some TVs have no page per app, only the general one. */
    fun askInstallPermission(ctx: Context): Boolean =
        start(ctx, Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))) ||
            start(ctx, Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) ||
            start(ctx, Intent(android.provider.Settings.ACTION_SETTINGS))

    fun browse(ctx: Context, url: String): Boolean = start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    fun start(ctx: Context, i: Intent): Boolean = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        .onFailure { AppLog.w("device", "cannot open ${i.action}: ${it.message}") }.getOrDefault(false)

    /** Android 12+: an app this store installed can be updated without a question, unless it is made for a much older Android. */
    fun silentUpdate(ctx: Context, pkg: String): Boolean {
        if (Build.VERSION.SDK_INT < 31 || !canInstall(ctx)) return false
        if (pkg == ctx.packageName) return true
        val target = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).targetSdkVersion }.getOrDefault(0)
        if (target < Rules.silentTarget(Build.VERSION.SDK_INT)) return false
        return runCatching { ctx.packageManager.getInstallSourceInfo(pkg).installingPackageName == ctx.packageName }.getOrDefault(false)
    }

    class ApkMeta(val pkg: String, val code: Long, val signers: Set<String>)

    fun readApk(ctx: Context, apk: File): ApkMeta? = signed(ctx) { flags -> ctx.packageManager.getPackageArchiveInfo(apk.path, flags) }

    fun installedMeta(ctx: Context, pkg: String): ApkMeta? = signed(ctx) { flags -> runCatching { ctx.packageManager.getPackageInfo(pkg, flags) }.getOrNull() }

    @Suppress("DEPRECATION")
    private fun signed(ctx: Context, read: (Int) -> PackageInfo?): ApkMeta? {
        val p = (if (Build.VERSION.SDK_INT >= 28) read(PackageManager.GET_SIGNING_CERTIFICATES) else read(PackageManager.GET_SIGNATURES)) ?: return null
        val certs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory } else p.signatures
        val md = MessageDigest.getInstance("SHA-256")
        return ApkMeta(p.packageName, code(p), certs.orEmpty().map { c -> md.digest(c.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet())
    }
}
