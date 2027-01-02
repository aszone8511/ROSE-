package com.rose.os.platform.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class OtaInstallState(
    val status: String = "IDLE",
    val message: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Receives Android PackageInstaller session commit callbacks.
 * Never bypasses Android's user confirmation dialog (STATUS_PENDING_USER_ACTION).
 */
class OtaInstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                }
                _installState.value = OtaInstallState("AWAITING_CONFIRM", "Confirm update in Android's installer prompt.")
            }
            PackageInstaller.STATUS_SUCCESS -> {
                _installState.value = OtaInstallState("SUCCESS", "ROSE OS updated successfully.")
            }
            else -> {
                _installState.value = OtaInstallState("FAILED", msg.ifBlank { "Install cancelled or failed (status $status)." })
            }
        }
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "com.rose.os.OTA_INSTALL_STATUS"
        private val _installState = MutableStateFlow(OtaInstallState())
        val installState: StateFlow<OtaInstallState> = _installState.asStateFlow()
    }
}

class OtaInstaller(private val context: Context) {
    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openUnknownSourcesSettings(): Intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun installVerifiedApk(apkFile: File): Result<String> {
        if (!canInstallPackages()) {
            return Result.failure(IllegalStateException("Allow 'Install unknown apps' for ROSE first."))
        }
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return Result.failure(IllegalArgumentException("Verified APK file not found."))
        }
        return runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            session.use { s ->
                s.openWrite("rose_update.apk", 0, apkFile.length()).use { out ->
                    apkFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 16 * 1024)
                    }
                    s.fsync(out)
                }
                val callbackIntent = Intent(context, OtaInstallStatusReceiver::class.java).apply {
                    action = OtaInstallStatusReceiver.ACTION_INSTALL_STATUS
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pi = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
                s.commit(pi.intentSender)
            }
            "Launched Android PackageInstaller confirmation for ${apkFile.name}."
        }
    }
}
