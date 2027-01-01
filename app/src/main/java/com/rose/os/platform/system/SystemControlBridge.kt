package com.rose.os.platform.system

import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CapturedNotification(
    val packageName: String,
    val title: String,
    val text: String,
    val postedAtMs: Long
)

class RoseNotificationListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
    }

    override fun onListenerDisconnected() {
        _isConnected.value = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return
        val extras = sbn.notification.extras ?: return
        val title = extras.getString(Notification.EXTRA_TITLE).orEmpty().trim()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty().trim()
        if (title.isBlank() && text.isBlank()) return
        val entry = CapturedNotification(
            packageName = sbn.packageName,
            title = title,
            text = text,
            postedAtMs = sbn.postTime
        )
        val filtered = _notifications.value.filterNot {
            it.packageName == entry.packageName && it.title == entry.title && it.text == entry.text
        }
        _notifications.value = (listOf(entry) + filtered).take(30)
    }

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _notifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
        val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()

        fun clear() {
            _notifications.value = emptyList()
        }
    }
}

class SystemControlBridge(private val context: Context) {
    fun readClipboard(): String = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
    }.getOrDefault("")

    fun writeClipboard(label: String, text: String) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
        }
    }

    fun batteryPercent(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return -1
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    fun freeStorageGb(): Double {
        return try {
            val stat = StatFs(Environment.getDataDirectory().path)
            (stat.availableBlocksLong * stat.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)
        } catch (_: Exception) {
            -1.0
        }
    }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun openOverlaySettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    @android.annotation.SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                android.net.Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.onFailure {
            launchSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
    }

    fun mediaControl(action: String): Result<String> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            ?: return Result.failure(IllegalStateException("AudioManager unavailable."))
        val keyCode = when (action.lowercase().trim()) {
            "play", "resume" -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
            "toggle", "play_pause", "playpause" -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next", "skip" -> android.view.KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "back" -> android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> android.view.KeyEvent.KEYCODE_MEDIA_STOP
            else -> return Result.failure(IllegalArgumentException("Unsupported media action '$action'. Use play, pause, toggle, next, previous, or stop."))
        }
        return runCatching {
            am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, keyCode))
            "Sent media command: ${action.lowercase()}."
        }
    }

    fun setVolume(streamName: String, percent: Int): Result<Int> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            ?: return Result.failure(IllegalStateException("AudioManager unavailable."))
        val stream = when (streamName.lowercase().trim()) {
            "ring", "ringer" -> android.media.AudioManager.STREAM_RING
            "alarm" -> android.media.AudioManager.STREAM_ALARM
            "notification", "notif" -> android.media.AudioManager.STREAM_NOTIFICATION
            else -> android.media.AudioManager.STREAM_MUSIC
        }
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        val clampedPct = percent.coerceIn(0, 100)
        val targetIndex = kotlin.math.round((clampedPct / 100.0) * max).toInt().coerceIn(0, max)
        return runCatching {
            am.setStreamVolume(stream, targetIndex, 0)
            val actual = am.getStreamVolume(stream)
            kotlin.math.round((actual.toDouble() / max) * 100.0).toInt()
        }
    }

    fun getVolumePercent(streamName: String): Int {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return -1
        val stream = when (streamName.lowercase().trim()) {
            "ring", "ringer" -> android.media.AudioManager.STREAM_RING
            "alarm" -> android.media.AudioManager.STREAM_ALARM
            "notification", "notif" -> android.media.AudioManager.STREAM_NOTIFICATION
            else -> android.media.AudioManager.STREAM_MUSIC
        }
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        return kotlin.math.round((am.getStreamVolume(stream).toDouble() / max) * 100.0).toInt()
    }

    fun setBrightness(percent: Int): Result<Int> {
        if (!Settings.System.canWrite(context)) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        android.net.Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return Result.failure(
                SecurityException("Grant 'Modify system settings' permission for ROSE, then retry brightness.")
            )
        }
        val clamped = percent.coerceIn(5, 100)
        val value = kotlin.math.round((clamped / 100.0) * 255.0).toInt().coerceIn(10, 255)
        return runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
            val actual = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
            kotlin.math.round((actual / 255.0) * 100.0).toInt()
        }
    }

    fun getBrightnessPercent(): Int = runCatching {
        val actual = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        if (actual < 0) -1 else kotlin.math.round((actual / 255.0) * 100.0).toInt()
    }.getOrDefault(-1)

    fun openBrowser(url: String): Result<String> {
        val uri = android.net.Uri.parse(url.trim())
        if (uri.scheme != "https" && uri.scheme != "http") {
            return Result.failure(IllegalArgumentException("Only http/https URLs can be opened in the browser."))
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            url.trim()
        }
    }

    fun shareText(text: String, title: String = "Share from ROSE"): Result<String> {
        if (text.isBlank()) return Result.failure(IllegalArgumentException("Nothing to share."))
        return runCatching {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            val chooser = Intent.createChooser(sendIntent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            "Opened Android share sheet."
        }
    }

    fun searchDownloads(query: String, limit: Int = 10): Result<List<String>> {
        return runCatching {
            val results = mutableListOf<String>()
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val projection = arrayOf(
                    android.provider.MediaStore.Downloads.DISPLAY_NAME,
                    android.provider.MediaStore.Downloads.SIZE,
                    android.provider.MediaStore.Downloads.DATE_MODIFIED
                )
                val selection = if (query.isNotBlank()) "${android.provider.MediaStore.Downloads.DISPLAY_NAME} LIKE ?" else null
                val args = if (query.isNotBlank()) arrayOf("%${query.trim()}%") else null
                context.contentResolver.query(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    args,
                    "${android.provider.MediaStore.Downloads.DATE_MODIFIED} DESC"
                )?.use { c ->
                    while (c.moveToNext() && results.size < limit) {
                        val name = c.getString(0).orEmpty()
                        val sizeKb = (c.getLong(1) / 1024L).coerceAtLeast(1L)
                        results.add("$name (${sizeKb} KB)")
                    }
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                dir.listFiles()
                    ?.filter { it.isFile && (query.isBlank() || it.name.contains(query, ignoreCase = true)) }
                    ?.sortedByDescending { it.lastModified() }
                    ?.take(limit)
                    ?.forEach { results.add("${it.name} (${(it.length() / 1024L).coerceAtLeast(1L)} KB)") }
            }
            results
        }
    }

    fun openAccessibilitySettings() = launchSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    fun openDefaultHomeSettings() = launchSettings(Settings.ACTION_HOME_SETTINGS)
    fun openNotificationListenerSettings() = launchSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    fun openSystemSettings() = launchSettings(Settings.ACTION_SETTINGS)

    private fun launchSettings(action: String) {
        runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

