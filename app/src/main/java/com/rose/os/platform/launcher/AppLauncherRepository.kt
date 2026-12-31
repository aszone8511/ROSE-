package com.rose.os.platform.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.rose.os.core.orchestrator.ExecutionOutcome
import com.rose.os.core.orchestrator.VerificationEvidence
import java.util.concurrent.ConcurrentHashMap

data class InstalledApp(
    val label: String,
    val packageName: String
)

class AppLauncherRepository(private val context: Context) {
    private val pm: PackageManager = context.packageManager
    private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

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

    fun loadAppIcon(packageName: String, sizePx: Int = 96): ImageBitmap? {
        iconCache[packageName]?.let { return it }
        return runCatching {
            val drawable = pm.getApplicationIcon(packageName)
            val bmp = drawableToBitmap(drawable, sizePx)
            val img = bmp.asImageBitmap()
            iconCache[packageName] = img
            img
        }.getOrNull()
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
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
            val label = appLabelForPackage(packageName)
            ExecutionOutcome(
                toolName = "open_app",
                claimedSuccess = true,
                evidence = listOf(VerificationEvidence("launch_intent_dispatched", packageName)),
                outputSummary = "Launched $label."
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
