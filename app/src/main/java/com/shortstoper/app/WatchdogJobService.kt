package com.shortstoper.app

import android.app.job.JobParameters
import android.app.job.JobService

/**
 * Periodic background check scheduled by [PermissionWatchdog]. JobScheduler is
 * run by the system, so this fires even when the app has been closed, which is
 * when an alarm-only watchdog gets suppressed on EMUI/HarmonyOS.
 */
class WatchdogJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        PermissionWatchdog.runCheck(this, force = false)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}
