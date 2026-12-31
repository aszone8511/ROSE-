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
    val receivedAtMs: Long = System.currentTimeMillis()
)

class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val bundle = intent?.getBundleExtra("result") ?: return
        val stdout = bundle.getString("stdout").orEmpty()
        val stderr = bundle.getString("stderr").orEmpty()
        val exitCode = bundle.getInt("exitCode", -1)
        _lastResult.value = TermuxResult(stdout = stdout, stderr = stderr, exitCode = exitCode)
    }

    companion object {
        const val ACTION_TERMUX_RESULT = "com.rose.os.TERMUX_RESULT"
        private val _lastResult = MutableStateFlow<TermuxResult?>(null)
        val lastResult: StateFlow<TermuxResult?> = _lastResult.asStateFlow()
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
            val resultIntent = Intent(context, TermuxResultReceiver::class.java).apply {
                action = TermuxResultReceiver.ACTION_TERMUX_RESULT
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                1001,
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
            Result.success("Command dispatched to Termux. Awaiting TermuxResultReceiver callback.")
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
        git checkout -b $branchName
        # Now edit files with AntiGem / Antigravity / Claude, then verify:
        gradle testDebugUnitTest
    """.trimIndent()

    fun ollamaSetupScript(): String = """
        # Optional 100% free offline AI brain on Termux
        pkg update -y && pkg install -y git cmake clang
        # Install ollama or llama.cpp from Termux packages / GitHub
        # Then in ROSE Settings -> AI Providers, keep Local Ollama at:
        # http://127.0.0.1:11434/v1
    """.trimIndent()
}
