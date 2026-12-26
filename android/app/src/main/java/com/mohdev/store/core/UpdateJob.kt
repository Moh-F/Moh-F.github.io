// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Looks for updates twice a day, with automatic updates every four hours: an app that was in use gets its turn soon. An app is never replaced while somebody watches or listens to it: Android 14+ checks
 * that itself for every app (Installer.notInUse); before that, automatic updates only run while the device is idle.
 */
class UpdateJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        job = scope.launch {
            runCatching { Store.background() }.onFailure { AppLog.w("job", "update check: ${it.message}") }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { job?.cancel(); return true }

    companion object {
        private const val ID = 71

        fun schedule(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            val mode = Settings.str("appsUpdateMode")
            if (mode == "off") { js.cancel(ID); return }
            val idle = mode == "auto" && Build.VERSION.SDK_INT in 31..33
            val every = (if (mode == "auto") 4 else 12) * 3_600_000L
            // scheduling again restarts the time, so an unchanged job is left alone
            if (js.allPendingJobs.any { it.id == ID && it.isRequireDeviceIdle == idle && it.intervalMillis == every }) return
            js.schedule(
                JobInfo.Builder(ID, ComponentName(ctx, UpdateJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setRequiresDeviceIdle(idle)
                    .setPeriodic(every)
                    .setPersisted(true)
                    .build()
            )
        }
    }
}
