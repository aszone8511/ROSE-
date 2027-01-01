package com.rose.os.platform.termux

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TermuxResult(
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val receivedAtMs: Long = System.currentTimeMillis(),
    val requestId: String = ""
)

class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val bundle = intent?.getBundleExtra("result") ?: return
        val stdout = bundle.getString("stdout").orEmpty()
        val stderr = bundle.getString("stderr").orEmpty()
        val exitCode = bundle.getInt("exitCode", -1)
        val reqId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
        val result = TermuxResult(stdout = stdout, stderr = stderr, exitCode = exitCode, requestId = reqId)
        _lastResult.value = result
        if (reqId.isNotBlank()) {
            synchronized(correlatedResults) {
                correlatedResults[reqId] = result
                while (correlatedResults.size > 32) {
                    correlatedResults.remove(correlatedResults.keys.first())
                }
            }
        }
    }

    companion object {
        const val ACTION_TERMUX_RESULT = "com.rose.os.TERMUX_RESULT"
        const val EXTRA_REQUEST_ID = "com.rose.os.TERMUX_REQUEST_ID"
        private val _lastResult = MutableStateFlow<TermuxResult?>(null)
        val lastResult: StateFlow<TermuxResult?> = _lastResult.asStateFlow()
        private val correlatedResults = linkedMapOf<String, TermuxResult>()

        fun resultFor(requestId: String): TermuxResult? =
            synchronized(correlatedResults) { correlatedResults[requestId] }
    }
}

class TermuxBridge(private val context: Context) {

    fun isTermuxInstalled(): Boolean = isPackageInstalled("com.termux")
    fun isTermuxApiInstalled(): Boolean = isPackageInstalled("com.termux.api")

    private fun isPackageInstalled(pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
        true
    } catch (_: Exception) {
        false
    }

    fun dispatchCommand(command: String): Result<String> {
        if (!isTermuxInstalled()) {
            return Result.failure(IllegalStateException("Termux is not installed. Install Termux from F-Droid or GitHub Releases."))
        }
        return try {
            val requestId = "tx-${System.currentTimeMillis()}"
            val resultIntent = Intent(context, TermuxResultReceiver::class.java).apply {
                action = TermuxResultReceiver.ACTION_TERMUX_RESULT
                putExtra(TermuxResultReceiver.EXTRA_REQUEST_ID, requestId)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                (requestId.hashCode() and 0x7FFFFFFF),
                resultIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val intent = Intent("com.termux.RUN_COMMAND").apply {
                setClassName("com.termux", "com.termux.app.RunCommandService")
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", command))
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pendingIntent)
            }
            context.startService(intent)
            Result.success("Command dispatched to Termux (id: $requestId). Awaiting TermuxResultReceiver callback.")
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "Termux rejected command (${e.message}). Enable 'allow-external-apps = true' in ~/.termux/termux.properties and grant ROSE RUN_COMMAND permission."
                )
            )
        }
    }

    fun selfEditScript(branchName: String = "rose-self-edit"): String = """
        # Safe ROSE self-edit workflow (never edits main directly)
        cd ~/ROSE- || git clone https://github.com/aszone8511/ROSE-.git ~/ROSE-
        cd ~/ROSE-
        git fetch origin
        git checkout -B $branchName
        # Edit files with AntiGem / Antigravity / Claude, then verify:
        gradle testDebugUnitTest
    """.trimIndent()

    fun statusAndDiffCommand(): String =
        "cd ~/ROSE- && echo '=== BRANCH ===' && git status -sb && echo '=== DIFF ===' && git diff --stat && git diff --no-color | head -n 120"

    fun revertSelfEditCommand(): String =
        "cd ~/ROSE- && git checkout -- . && git clean -fd && git checkout main && git status -sb"
}
