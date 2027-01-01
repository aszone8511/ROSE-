package com.rose.os.platform.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rose.os.MainActivity
import com.rose.os.R
import com.rose.os.RoseApplication
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.security.SelectiveResponseGate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

class VoiceEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _lastTranscript = MutableStateFlow("")
    val lastTranscript: StateFlow<String> = _lastTranscript.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    private val _ambientWindowUntilMs = MutableStateFlow(0L)
    val ambientWindowUntilMs: StateFlow<Long> = _ambientWindowUntilMs.asStateFlow()

    @Volatile
    private var pendingSpeakText: String? = null

    @Volatile
    var onTtsDone: (() -> Unit)? = null

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun isAmbientWindowActive(): Boolean = System.currentTimeMillis() < _ambientWindowUntilMs.value

    fun extendAmbientWindow(durationMs: Long = 15_000L) {
        _ambientWindowUntilMs.value = System.currentTimeMillis() + durationMs
    }

    fun clearAmbientWindow() {
        _ambientWindowUntilMs.value = 0L
    }

    fun initTts() {
        if (tts != null) return
        mainHandler.post {
            runCatching {
                tts = TextToSpeech(context) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        tts?.language = Locale.getDefault()
                        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                _isSpeaking.value = true
                            }
                            override fun onDone(utteranceId: String?) {
                                _isSpeaking.value = false
                                extendAmbientWindow(15_000L)
                                onTtsDone?.invoke()
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                _isSpeaking.value = false
                                onTtsDone?.invoke()
                            }
                            override fun onError(utteranceId: String?, errorCode: Int) {
                                _isSpeaking.value = false
                                onTtsDone?.invoke()
                            }
                        })
                        ttsReady = true
                        val queued = pendingSpeakText
                        pendingSpeakText = null
                        if (!queued.isNullOrBlank()) speak(queued)
                    }
                }
            }
        }
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        val clean = text
            .replace(Regex("```[\\s\\S]*?```"), "Code saved to workspace.")
            .replace(Regex("[*#`>]"), "")
            .trim()
            .take(360)
        if (clean.isBlank()) return
        if (!ttsReady) {
            pendingSpeakText = clean
            initTts()
            return
        }
        runCatching {
            _isSpeaking.value = true
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "rose-utterance-${System.currentTimeMillis()}")
        }.onFailure {
            _isSpeaking.value = false
        }
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    fun updateRms(level: Float) {
        _rmsLevel.value = level.coerceIn(0f, 1f)
    }

    fun updateListeningState(listening: Boolean) {
        _isListening.value = listening
        if (!listening) _rmsLevel.value = 0f
    }

    fun updateTranscript(text: String) {
        _lastTranscript.value = text
    }

    fun updateError(err: String?) {
        _voiceError.value = err
    }

    fun startSingleListen(onResult: (String) -> Unit) {
        if (!hasMicPermission()) {
            _voiceError.value = "Grant Microphone permission in Studio → Phone first."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _voiceError.value = "Speech recognition isn't available on this phone."
            return
        }
        mainHandler.post {
            runCatching {
                _voiceError.value = null
                RoseVoiceService.pauseForManualListen()
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            _isListening.value = true
                        }
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {
                            _rmsLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                        }
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            _isListening.value = false
                            _rmsLevel.value = 0f
                        }
                        override fun onError(error: Int) {
                            _isListening.value = false
                            _rmsLevel.value = 0f
                            _voiceError.value = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that — try speaking closer."
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                                SpeechRecognizer.ERROR_NETWORK -> "Voice recognition needs internet on this phone."
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic was busy — tap once more to speak."
                                else -> "Voice listen stopped (code $error)."
                            }
                            RoseVoiceService.resumeAfterManualListen()
                        }
                        override fun onResults(results: Bundle?) {
                            _isListening.value = false
                            _rmsLevel.value = 0f
                            val text = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            if (text.isNotBlank()) {
                                _lastTranscript.value = text
                                extendAmbientWindow(15_000L)
                                onResult(text)
                            }
                            RoseVoiceService.resumeAfterManualListen()
                        }
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                speechRecognizer?.startListening(intent)
            }.onFailure { e ->
                _isListening.value = false
                _rmsLevel.value = 0f
                _voiceError.value = "Could not start mic: ${e.message ?: "error"}"
                RoseVoiceService.resumeAfterManualListen()
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            _isListening.value = false
            _rmsLevel.value = 0f
            RoseVoiceService.resumeAfterManualListen()
        }
    }

    fun clearError() {
        _voiceError.value = null
    }

    @SuppressLint("MissingPermission")
    fun captureVoiceSignature(durationMs: Int = 2200): Result<List<Float>> {
        if (!hasMicPermission()) {
            return Result.failure(SecurityException("Grant Microphone permission first."))
        }
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return Result.failure(IllegalStateException("AudioRecord buffer unsupported on this device"))
        val pausedWake = RoseVoiceService.serviceRunning.value
        if (pausedWake) {
            RoseVoiceService.pauseForManualListen()
            runCatching { Thread.sleep(180L) }
        }
        var recorder: AudioRecord? = null
        return try {
            recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                return Result.failure(IllegalStateException("Microphone busy or unavailable."))
            }
            val totalSamples = (sampleRate * durationMs) / 1000
            val buffer = ShortArray(minBuf)
            val bins = DoubleArray(8)
            var collected = 0
            recorder.startRecording()
            while (collected < totalSamples) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) break
                for (i in 0 until read) {
                    val sample = buffer[i] / 32768.0
                    val binIdx = ((collected + i) * 8 / totalSamples.coerceAtLeast(1)).coerceIn(0, 7)
                    bins[binIdx] += abs(sample)
                }
                collected += read
            }
            val norm = sqrt(bins.sumOf { it * it })
            if (norm < 1e-4) {
                return Result.failure(IllegalStateException("Audio too quiet — speak closer to the mic and try again."))
            }
            Result.success(bins.map { (it / norm).toFloat() })
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            if (pausedWake) RoseVoiceService.resumeAfterManualListen()
        }
    }

    fun release() {
        mainHandler.post {
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
            runCatching { tts?.shutdown() }
            tts = null
            ttsReady = false
        }
    }
}

/**
 * Cross-app always-listening foreground service for wake phrases:
 * "ROSE", "Hey JARVIS", "FRIDAY", "ULTRON" — keeps listening while using any other Android app.
 * Shows an optional floating overlay pill (if overlay permission is granted) + high-priority live notification.
 */
class RoseVoiceService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val gate = SelectiveResponseGate("rose")
    private var recognizer: SpeechRecognizer? = null
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayBackground: GradientDrawable? = null
    private var overlayTitleView: TextView? = null
    private var overlayBodyView: TextView? = null
    private var hideOverlayRunnable: Runnable? = null

    private var restartPending = false
    private var awaitingFollowUp = false
    private var lastWokeAgent: CoreAgentId = CoreAgentId.ROSE

    private val restartRunnable = Runnable {
        restartPending = false
        if (_serviceRunning.value && !_paused.value && !manualListenHold) {
            startWakeRecognizerLoop()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = WeakReference(this)
        ensureChannels()
        when (intent?.action) {
            ACTION_STOP -> {
                shutdownService()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                _paused.value = !_paused.value
                updateNotification(if (_paused.value) "Hands-free paused — tap Resume." else "Listening for ROSE, JARVIS, FRIDAY, ULTRON")
                if (_paused.value) {
                    stopWakeRecognizer()
                } else {
                    scheduleRestart(200L)
                }
                return START_STICKY
            }
        }

        val app = application as? RoseApplication
        if (app != null && !app.voiceEngine.hasMicPermission()) {
            _serviceRunning.value = false
            _statusText.value = "Grant Microphone permission first"
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildStandbyNotification("Listening for ROSE, JARVIS, FRIDAY, ULTRON")
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            _serviceRunning.value = true
            _paused.value = false
            _statusText.value = "Listening across all apps"
        }.onFailure {
            _serviceRunning.value = false
            _statusText.value = "Mic foreground start blocked by Android"
            stopSelf()
            return START_NOT_STICKY
        }

        app?.voiceEngine?.initTts()
        app?.voiceEngine?.onTtsDone = {
            if (_serviceRunning.value && !_paused.value && !manualListenHold) {
                scheduleRestart(350L)
            }
        }
        app?.onWakeReplyListener = { core, text ->
            mainHandler.post {
                lastWokeAgent = core
                showOverlayPill(core, text.take(150), autoHideMs = 10_000L)
                pushReplyNotification(core.name, text.take(240))
            }
        }

        scheduleRestart(250L)
        return START_STICKY
    }

    internal fun scheduleRestart(delayMs: Long) {
        if (restartPending || !_serviceRunning.value || _paused.value || manualListenHold) return
        restartPending = true
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    internal fun stopWakeRecognizer() {
        mainHandler.removeCallbacks(restartRunnable)
        restartPending = false
        mainHandler.post {
            runCatching {
                recognizer?.cancel()
                recognizer?.destroy()
            }
            recognizer = null
            (application as? RoseApplication)?.voiceEngine?.updateListeningState(false)
        }
    }

    private fun startWakeRecognizerLoop() {
        val app = application as? RoseApplication ?: return
        if (!_serviceRunning.value || _paused.value || manualListenHold) return
        if (!app.voiceEngine.hasMicPermission() || !SpeechRecognizer.isRecognitionAvailable(this)) {
            _statusText.value = "Speech recognizer unavailable"
            return
        }
        if (app.voiceEngine.isSpeaking.value) {
            scheduleRestart(500L)
            return
        }

        mainHandler.post {
            runCatching {
                recognizer?.destroy()
                recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            app.voiceEngine.updateListeningState(true)
                        }
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {
                            app.voiceEngine.updateRms((rmsdB + 2f) / 12f)
                        }
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            app.voiceEngine.updateListeningState(false)
                        }
                        override fun onError(error: Int) {
                            app.voiceEngine.updateListeningState(false)
                            if (manualListenHold) return
                            val backoff = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH,
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 280L
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 900L
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                    _statusText.value = "Mic permission revoked"
                                    return
                                }
                                else -> 1200L
                            }
                            scheduleRestart(backoff)
                        }
                        override fun onResults(results: Bundle?) {
                            app.voiceEngine.updateListeningState(false)
                            val heard = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            if (heard.isNotBlank()) {
                                handleHeardPhrase(app, heard)
                            }
                            if (!app.voiceEngine.isSpeaking.value && !manualListenHold) {
                                scheduleRestart(300L)
                            }
                        }
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                }
                recognizer?.startListening(intent)
                _statusText.value = if (app.voiceEngine.isAmbientWindowActive()) "Conversation active — speak freely" else "Listening for ROSE, JARVIS, FRIDAY, ULTRON"
            }.onFailure {
                scheduleRestart(1500L)
            }
        }
    }

    private fun handleHeardPhrase(app: RoseApplication, heard: String) {
        val activeWindow = awaitingFollowUp || app.voiceEngine.isAmbientWindowActive()
        val decision = gate.shouldRespond(heard, ambientActive = activeWindow)
        if (!decision.shouldRespond) {
            return
        }

        val targetCore = when (decision.addressedAgent?.lowercase()) {
            "jarvis" -> CoreAgentId.JARVIS
            "friday" -> CoreAgentId.FRIDAY
            "ultron" -> CoreAgentId.ULTRON
            else -> lastWokeAgent
        }
        lastWokeAgent = targetCore
        app.voiceEngine.updateTranscript(heard)

        if (decision.isStopCommand) {
            app.voiceEngine.stopSpeaking()
            app.voiceEngine.clearAmbientWindow()
            awaitingFollowUp = false
            app.onBackgroundStopCommand?.invoke()
            showOverlayPill(targetCore, "Stopped current task.", autoHideMs = 3500L)
            return
        }

        val cmd = decision.commandText.trim()
        if (cmd.isBlank()) {
            // User just said "Hey Jarvis" / "Rose" — acknowledge & stay open for the actual request!
            awaitingFollowUp = true
            app.voiceEngine.extendAmbientWindow(15_000L)
            val isGuest = app.isGuestLocked.value
            val greeting = when (targetCore) {
                CoreAgentId.JARVIS -> if (isGuest) "JARVIS is listening (Guest Mode)." else "Yes Raza, JARVIS is listening."
                CoreAgentId.FRIDAY -> if (isGuest) "Listening in Guest Mode." else "Listening, boss."
                CoreAgentId.ULTRON -> "ULTRON online. State your request."
                CoreAgentId.ROSE -> if (isGuest) "I'm listening in Guest Mode." else "I'm listening, Raza."
            }
            showOverlayPill(targetCore, greeting, autoHideMs = 8_000L)
            app.voiceEngine.speak(greeting)
            return
        }

        awaitingFollowUp = false
        app.voiceEngine.extendAmbientWindow(15_000L)
        showOverlayPill(targetCore, "Working on: $cmd", autoHideMs = 18_000L)
        updateNotification("${targetCore.name}: \"$cmd\"")
        app.dispatchWakeCommand(targetCore, cmd)
    }

    private fun colorForCore(core: CoreAgentId): Int = when (core) {
        CoreAgentId.ROSE -> AndroidColor.parseColor("#FF3D81")
        CoreAgentId.FRIDAY -> AndroidColor.parseColor("#00D9FF")
        CoreAgentId.JARVIS -> AndroidColor.parseColor("#FFB820")
        CoreAgentId.ULTRON -> AndroidColor.parseColor("#FF314F")
    }

    @SuppressLint("SetTextI18n")
    private fun showOverlayPill(core: CoreAgentId, message: String, autoHideMs: Long) {
        if (!Settings.canDrawOverlays(this)) return
        val accent = colorForCore(core)
        mainHandler.post {
            runCatching {
                val wm = windowManager ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also { windowManager = it }
                if (overlayView == null) {
                    val bg = GradientDrawable().apply {
                        setColor(AndroidColor.argb(242, 10, 16, 32))
                        cornerRadius = 46f
                        setStroke(3, accent)
                    }
                    overlayBackground = bg
                    val container = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(36, 24, 36, 24)
                        background = bg
                        setOnClickListener {
                            startActivity(
                                Intent(this@RoseVoiceService, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            )
                            removeOverlayPill()
                        }
                    }
                    val title = TextView(this).apply {
                        setTextColor(accent)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        letterSpacing = 0.14f
                        paint.isFakeBoldText = true
                    }
                    val body = TextView(this).apply {
                        setTextColor(AndroidColor.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        maxLines = 3
                    }
                    container.addView(title)
                    container.addView(body)
                    overlayTitleView = title
                    overlayBodyView = body
                    overlayView = container

                    val lp = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        y = 92
                    }
                    wm.addView(container, lp)
                }
                overlayBackground?.setStroke(3, accent)
                overlayTitleView?.setTextColor(accent)
                overlayTitleView?.text = "● ${core.name} · LIVE (tap to open)"
                overlayBodyView?.text = message
                hideOverlayRunnable?.let { mainHandler.removeCallbacks(it) }
                hideOverlayRunnable = Runnable { removeOverlayPill() }.also {
                    mainHandler.postDelayed(it, autoHideMs)
                }
            }
        }
    }

    private fun removeOverlayPill() {
        hideOverlayRunnable?.let { mainHandler.removeCallbacks(it) }
        hideOverlayRunnable = null
        overlayView?.let { v ->
            runCatching { windowManager?.removeView(v) }
        }
        overlayView = null
        overlayBackground = null
        overlayTitleView = null
        overlayBodyView = null
    }

    private fun buildStandbyNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this, 1,
            Intent(this, RoseVoiceService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 2,
            Intent(this, RoseVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ROSE Always-Listening")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, if (_paused.value) "Resume" else "Pause", pauseIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        mgr.notify(NOTIFICATION_ID, buildStandbyNotification(text))
    }

    private fun pushReplyNotification(agentName: String, reply: String) {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            this, 3,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val note = NotificationCompat.Builder(this, REPLY_CHANNEL_ID)
            .setContentTitle("$agentName replied")
            .setContentText(reply)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reply))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        mgr.notify(REPLY_NOTIFICATION_ID, note)
    }

    private fun ensureChannels() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.voice_channel_name), NotificationManager.IMPORTANCE_LOW)
        )
        mgr.createNotificationChannel(
            NotificationChannel(REPLY_CHANNEL_ID, "ROSE Voice Replies", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    private fun shutdownService() {
        if (activeInstance?.get() === this) activeInstance = null
        manualListenHold = false
        _serviceRunning.value = false
        _paused.value = false
        _statusText.value = "Hands-free off"
        stopWakeRecognizer()
        removeOverlayPill()
        val app = application as? RoseApplication
        app?.onWakeReplyListener = null
        app?.voiceEngine?.onTtsDone = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (activeInstance?.get() === this) activeInstance = null
        manualListenHold = false
        _serviceRunning.value = false
        _paused.value = false
        stopWakeRecognizer()
        removeOverlayPill()
        val app = application as? RoseApplication
        app?.onWakeReplyListener = null
        app?.voiceEngine?.onTtsDone = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.rose.os.voice.STOP"
        const val ACTION_TOGGLE_PAUSE = "com.rose.os.voice.TOGGLE_PAUSE"
        private const val CHANNEL_ID = "rose_voice_standby"
        private const val REPLY_CHANNEL_ID = "rose_voice_replies"
        private const val NOTIFICATION_ID = 4201
        private const val REPLY_NOTIFICATION_ID = 4202

        @Volatile
        private var activeInstance: WeakReference<RoseVoiceService>? = null

        @Volatile
        private var manualListenHold: Boolean = false

        fun pauseForManualListen() {
            manualListenHold = true
            activeInstance?.get()?.stopWakeRecognizer()
        }

        fun resumeAfterManualListen() {
            if (!manualListenHold) return
            manualListenHold = false
            activeInstance?.get()?.scheduleRestart(400L)
        }

        private val _serviceRunning = MutableStateFlow(false)
        val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

        private val _paused = MutableStateFlow(false)
        val paused: StateFlow<Boolean> = _paused.asStateFlow()

        private val _statusText = MutableStateFlow("Hands-free off")
        val statusText: StateFlow<String> = _statusText.asStateFlow()
    }
}
