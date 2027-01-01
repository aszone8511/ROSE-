package com.rose.os.platform.background

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import com.rose.os.RoseApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Zero-dependency, Doze-aware periodic background maintenance using Android's native JobScheduler.
 * Strictly local-first (ZERO idle cloud LLM calls, ZERO wasted API credits or battery):
 * - Prunes old security event rows to bound SQLite storage.
 * - Cleans up stale guest chat messages when owner mode is active.
 */
class RoseMaintenanceJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        val app = applicationContext as? RoseApplication ?: return false
        serviceScope.launch {
            runCatching {
                app.db.pruneOldLogs(maxSecurityRows = 200)
                if (!app.isGuestLocked.value) {
                    app.db.deleteGuestChatMessages()
                }
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = false

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID = 9001
        private const val SIX_HOURS_MS = 6L * 60L * 60L * 1000L

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (scheduler.allPendingJobs.any { it.id == JOB_ID }) return
            val builder = JobInfo.Builder(
                JOB_ID,
                ComponentName(context, RoseMaintenanceJobService::class.java)
            ).setPeriodic(SIX_HOURS_MS)
                .setRequiresBatteryNotLow(true)
            runCatching { scheduler.schedule(builder.build()) }
        }
    }
}
