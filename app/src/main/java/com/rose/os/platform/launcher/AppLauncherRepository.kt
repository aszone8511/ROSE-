package com.rose.os.platform.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.rose.os.core.orchestrator.ExecutionOutcome
import com.rose.os.core.orchestrator.VerificationEvidence

data class InstalledApp(
    val label: String,
    val packageName: String
)

class AppLauncherRepository(private val context: Context) {
    private val pm: PackageManager = context.packageManager

    fun loadInstalledApps(): List<InstalledApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, 0)
        return resolved
            .map { info ->
                InstalledApp(
                    label = info.loadLabel(pm).toString(),
                    packageName = info.activityInfo.packageName
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun launchPackage(packageName: String): ExecutionOutcome {
        val launchIntent = pm.getLaunchIntentForPackage(packageName)
            ?: return ExecutionOutcome(
                toolName = "open_app",
                claimedSuccess = false,
                evidence = emptyList(),
                outputSummary = "No launchable activity found for $packageName",
                error = "APP_NOT_FOUND"
            )
        return try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            val label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            }.getOrDefault(packageName)
            ExecutionOutcome(
                toolName = "open_app",
                claimedSuccess = true,
                evidence = listOf(VerificationEvidence("launch_intent_dispatched", packageName)),
                outputSummary = "Launched $label ($packageName)."
            )
        } catch (e: Exception) {
            ExecutionOutcome(
                toolName = "open_app",
                claimedSuccess = false,
                evidence = emptyList(),
                outputSummary = "Failed to launch $packageName: ${e.message}",
                error = "LAUNCH_FAILED"
            )
        }
    }

    fun launchByQuery(query: String): ExecutionOutcome {
        val clean = query.trim().lowercase()
        val apps = loadInstalledApps()
        val exact = apps.firstOrNull { it.label.lowercase() == clean }
        val partial = apps.firstOrNull { it.label.lowercase().contains(clean) || it.packageName.lowercase().contains(clean) }
        val target = exact ?: partial
            ?: return ExecutionOutcome(
                toolName = "open_app",
                claimedSuccess = false,
                evidence = emptyList(),
                outputSummary = "Could not find an installed app matching '$query'.",
                error = "APP_NOT_FOUND"
            )
        return launchPackage(target.packageName)
    }

    fun appLabelForPackage(packageName: String): String = runCatching {
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)
}
