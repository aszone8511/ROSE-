package com.rose.os.platform.background

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.rose.os.RoseApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Zero-dependency, Doze-aware periodic background jobs using Android's native JobScheduler:
 * - [JOB_ID] (9001): Strictly local SQLite pruning & Guest cleanup every 6h (ZERO network/LLM).
 * - [DREAM_JOB_ID] (9002): Budgeted idle Dream Cycle requiring charging + battery-not-low + network.
 */
class RoseMaintenanceJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runningJobs = ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: JobParameters?): Boolean {
        val jobId = params?.jobId ?: return false
        val app = applicationContext as? RoseApplication ?: return false

        val job = serviceScope.launch {
            var reschedule = false
            try {
                if (jobId == DREAM_JOB_ID) {
                    val (pct, charging) = readBatteryState(this@RoseMaintenanceJobService)
                    val summary = app.dreamCycleEngine.runOnce(
                        isGuestLocked = app.isGuestLocked.value,
                        batteryPercent = pct,
                        isCharging = charging,
                        bypassPowerGate = false,
                        defaultModels = app.defaultModelByAccountMap()
                    )
                    if (!summary.ran && summary.skipReason?.contains("Guest") == true) {
                        reschedule = true
                    }
                } else {
                    runCatching {
                        app.db.pruneOldLogs(maxSecurityRows = 200)
                        app.db.pruneV5Tables()
                        if (!app.isGuestLocked.value) {
                            app.db.deleteGuestChatMessages()
                            app.db.deleteGuestEpisodes()
                        }
                    }
                }
            } finally {
                runningJobs.remove(jobId)
                jobFinished(params, reschedule)
            }
        }
        runningJobs[jobId] = job
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        val jobId = params?.jobId ?: return false
        runningJobs.remove(jobId)?.cancel()
        // Ask JobScheduler to retry the Dream Cycle on backoff if interrupted (e.g., unplugged)
        return jobId == DREAM_JOB_ID
    }

    override fun onDestroy() {
        runningJobs.values.forEach { it.cancel() }
        runningJobs.clear()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun readBatteryState(context: Context): Pair<Int, Boolean> = runCatching {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 50
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        pct to charging
    }.getOrDefault(50 to false)

    companion object {
        const val JOB_ID = 9001
        const val DREAM_JOB_ID = 9002
        private const val SIX_HOURS_MS = 6L * 60L * 60L * 1000L
        private const val TWELVE_HOURS_MS = 12L * 60L * 60L * 1000L

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val existing = scheduler.allPendingJobs.map { it.id }.toSet()

            if (JOB_ID !in existing) {
                val maint = JobInfo.Builder(
                    JOB_ID,
                    ComponentName(context, RoseMaintenanceJobService::class.java)
                ).setPeriodic(SIX_HOURS_MS)
                    .setRequiresBatteryNotLow(true)
                    .build()
                runCatching { scheduler.schedule(maint) }
            }

            if (DREAM_JOB_ID !in existing) {
                val dream = JobInfo.Builder(
                    DREAM_JOB_ID,
                    ComponentName(context, RoseMaintenanceJobService::class.java)
                ).setPeriodic(TWELVE_HOURS_MS)
                    .setRequiresCharging(true)
                    .setRequiresBatteryNotLow(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build()
                runCatching { scheduler.schedule(dream) }
            }
        }
    }
}
