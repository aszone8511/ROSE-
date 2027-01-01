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
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rose.os.MainActivity
import com.rose.os.R
import com.rose.os.RoseApplication
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.communication.RoseResponseComposer
import com.rose.os.core.security.SelectiveResponseGate
import com.rose.os.platform.overlay.OverlayAssistantController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * Single user-facing TTS & voice capture engine for ROSE.
 * Enforces:
 * - Only ROSE speaks (internal agent chatter & audit labels stripped via [RoseResponseComposer]).
 * - Respects [speakRepliesEnabled] consistently in foreground and background.
 * - Acquires/abandons Android AudioFocus cleanly around TTS utterances.
 * - Upgrades speaker profile capture to 16-feature acoustic descriptors via [VoiceDspUtils].
 */
class VoiceEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var focusRequest: AudioFocusRequest? = null

    @Volatile
    var speakRepliesEnabled: Boolean = true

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

    @Volatile
    var onTtsStart: (() -> Unit)? = null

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
                        tts?.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                _isSpeaking.value = true
                                onTtsStart?.invoke()
                            }

                            override fun onDone(utteranceId: String?) {
                                _isSpeaking.value = false
                                abandonAudioFocus()
                                extendAmbientWindow(15_000L)
                                onTtsDone?.invoke()
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                _isSpeaking.value = false
                                abandonAudioFocus()
                                onTtsDone?.invoke()
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                _isSpeaking.value = false
                                abandonAudioFocus()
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

    /**
     * Sole user-facing TTS entry point across the entire ROSE OS ecosystem.
     */
    fun speak(text: String, forceSpeak: Boolean = false) {
        if (text.isBlank()) return
        if (!forceSpeak && !speakRepliesEnabled) return
        val clean = RoseResponseComposer.composeSpeechText(text)
        if (clean.isBlank()) return
        if (!ttsReady) {
            pendingSpeakText = clean
            initTts()
            return
        }
        runCatching {
            requestAudioFocus()
            _isSpeaking.value = true
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "rose-utterance-${System.currentTimeMillis()}")
        }.onFailure {
            _isSpeaking.value = false
            abandonAudioFocus()
        }
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
        abandonAudioFocus()
        _isSpeaking.value = false
        onTtsDone?.invoke()
    }

    private fun requestAudioFocus() {
        val mgr = audioManager ?: return
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAcceptsDelayedFocusGain(false)
            .build()
            .also { focusRequest = it }
        runCatching { mgr.requestAudioFocus(req) }
    }

    private fun abandonAudioFocus() {
        val mgr = audioManager ?: return
        focusRequest?.let { runCatching { mgr.abandonAudioFocusRequest(it) } }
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

    /**
     * One-shot explicit SpeechRecognizer capture — never loops automatically.
     */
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
                stopSpeaking()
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
            runCatching { Thread.sleep(160L) }
        }
        var recorder: AudioRecord? = null
        return try {
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                return Result.failure(IllegalStateException("Microphone busy or unavailable."))
            }
            val totalSamples = (sampleRate * durationMs) / 1000
            val allSamples = ShortArray(totalSamples)
            val buffer = ShortArray(minBuf)
            var collected = 0
            recorder.startRecording()
            while (collected < totalSamples) {
                val toRead = minOf(buffer.size, totalSamples - collected)
                val read = recorder.read(buffer, 0, toRead)
                if (read <= 0) break
                System.arraycopy(buffer, 0, allSamples, collected, read)
                collected += read
            }
            val features = VoiceDspUtils.extractVoiceFeatures(allSamples, collected)
            if (features.isEmpty()) {
                return Result.failure(IllegalStateException("Audio too quiet — speak closer to the mic and try again."))
            }
            Result.success(features)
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
            abandonAudioFocus()
            runCatching { tts?.shutdown() }
            tts = null
            ttsReady = false
        }
    }
}

/**
 * Silent, Android-compliant cross-app ROSE assistant foreground service.
 *
 * Key architecture fix (eliminating the ~1 Hz microphone beep):
 * - NEVER loops `SpeechRecognizer.startListening()` in standby!
 * - Standby runs in Mode A (silent idle + floating orb / Quick Settings tile / Notification Ask)
 *   or pluggable Mode B (`OfflineKeywordSpotter` over silent `AudioRecord` with zero OS chimes).
 * - Optional chime toggle defaults strictly to OFF.
 * - Single-personality enforcement: all notifications, overlay labels, and speech belong solely to ROSE.
 */
class RoseVoiceService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val gate = SelectiveResponseGate("rose")
    private val stateMachine = WakeWordStateMachine(chimeEnabled = false)
    private var silentMonitor: SilentWakeMonitor? = null
    private var activeRecognizer: SpeechRecognizer? = null
    private var overlay: OverlayAssistantController? = null

    private var retryRunnable: Runnable? = null
    private var awaitingFollowUp = false
    private var lastWokeCore: CoreAgentId = CoreAgentId.ROSE

    override fun onCreate() {
        super.onCreate()
        val app = application as? RoseApplication
        stateMachine.chimeEnabled = app?.vault?.getString("wake_chime_enabled", "false") == "true"

        overlay = OverlayAssistantController(
            context = this,
            onSpeakClick = { triggerSingleCapture(showOverlay = true) },
            onReadScreenClick = { dispatchCommandFromOverlay("Read screen") },
            onVisualAnalyzeClick = { dispatchCommandFromOverlay("Analyze what is on my screen visually") },
            onTextSubmit = { cmd -> dispatchCommandFromOverlay(cmd) },
            onStopClick = {
                val a = application as? RoseApplication
                a?.voiceEngine?.stopSpeaking()
                a?.onBackgroundStopCommand?.invoke()
                updateWakeState(WakeEvent.CAPTURE_EMPTY_OR_CANCELLED, "Stopped.")
                overlay?.updateState(WakeState.LISTENING, "Stopped.", showSheetBriefly = false)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = WeakReference(this)
        ensureChannels()
        val app = application as? RoseApplication
        stateMachine.chimeEnabled = app?.vault?.getString("wake_chime_enabled", "false") == "true"

        when (intent?.action) {
            ACTION_STOP -> {
                shutdownService()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                val nowPaused = !_paused.value
                _paused.value = nowPaused
                if (nowPaused) {
                    silentMonitor?.stop()
                    cancelActiveCapture()
                    updateWakeState(WakeEvent.PAUSE, "Paused — tap Resume")
                } else {
                    updateWakeState(WakeEvent.RESUME, "Silent standby active")
                    startSilentStandbyIfSupported()
                }
                return START_STICKY
            }
            ACTION_SINGLE_LISTEN -> {
                if (!ensureForegroundStarted(app)) return START_NOT_STICKY
                triggerSingleCapture(showOverlay = true)
                return START_STICKY
            }
            ACTION_READ_SCREEN -> {
                if (!ensureForegroundStarted(app)) return START_NOT_STICKY
                dispatchCommandFromOverlay("Read screen")
                return START_STICKY
            }
            ACTION_SHOW_OVERLAY -> {
                if (!ensureForegroundStarted(app)) return START_NOT_STICKY
                overlay?.showOrb()
                return START_STICKY
            }
            ACTION_HIDE_OVERLAY -> {
                overlay?.hideOrb()
                return START_STICKY
            }
        }

        if (!ensureForegroundStarted(app)) return START_NOT_STICKY
        if (app?.vault?.getString("overlay_orb_enabled", "true") != "false") {
            overlay?.showOrb()
        }
        startSilentStandbyIfSupported()
        return START_STICKY
    }

    private fun ensureForegroundStarted(app: RoseApplication?): Boolean {
        if (app != null && !app.voiceEngine.hasMicPermission()) {
            _serviceRunning.value = false
            _wakeState.value = WakeState.ERROR
            _statusText.value = "Grant Microphone permission first"
            stopSelf()
            return false
        }
        if (!_serviceRunning.value) {
            val modeMsg = standbyHint()
            val note = buildStandbyNotification(modeMsg)
            val started = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        note,
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                    )
                } else {
                    startForeground(NOTIFICATION_ID, note)
                }
            }.isSuccess
            if (!started) {
                _serviceRunning.value = false
                _wakeState.value = WakeState.ERROR
                _statusText.value = "Android blocked mic foreground start"
                stopSelf()
                return false
            }
            _serviceRunning.value = true
            _paused.value = false
            updateWakeState(WakeEvent.START_STANDBY, modeMsg)
        }

        app?.voiceEngine?.initTts()
        app?.voiceEngine?.onTtsStart = {
            updateWakeState(WakeEvent.START_SPEAKING, "ROSE is speaking")
        }
        app?.voiceEngine?.onTtsDone = {
            if (_serviceRunning.value && !_paused.value && !manualListenHold) {
                updateWakeState(WakeEvent.STOP_SPEAKING, standbyHint())
                startSilentStandbyIfSupported()
            }
        }
        app?.onWakeReplyListener = { _, text ->
            val clean = RoseResponseComposer.composeUserReply(text)
            mainHandler.post {
                overlay?.updateState(
                    if (_paused.value) WakeState.TEMPORARILY_PAUSED else WakeState.LISTENING,
                    clean.take(260),
                    showSheetBriefly = true,
                    autoCollapseMs = 10_000L
                )
                pushReplyNotification(clean.take(300))
            }
        }
        app?.onBackgroundProgressListener = { label ->
            mainHandler.post {
                overlay?.updateState(WakeState.PROCESSING, label, showSheetBriefly = false)
                updateNotification(label)
            }
        }
        return true
    }

    private fun standbyHint(): String =
        if (currentSpotter.isModelInstalled) "Silent offline wake active (${currentSpotter.modelName})"
        else "Silent standby — tap Orb, Tile, or Ask"

    private fun startSilentStandbyIfSupported() {
        cancelRetry()
        if (!_serviceRunning.value || _paused.value || manualListenHold) return
        if (!currentSpotter.isModelInstalled) {
            // Mode A default: zero AudioRecord hold, zero SpeechRecognizer loop, zero beeps!
            _statusText.value = standbyHint()
            updateNotification(standbyHint())
            return
        }
        if (silentMonitor?.isRunning() == true) return
        val app = application as? RoseApplication ?: return
        if (!app.voiceEngine.hasMicPermission()) return

        silentMonitor = SilentWakeMonitor(
            spotter = currentSpotter,
            onWakeDetected = { phrase ->
                mainHandler.post {
                    val tr = stateMachine.onEvent(WakeEvent.WAKE_TRIGGERED, "Heard \"$phrase\"")
                    applyTransition(tr)
                    if (tr.playChime) playOptionalSoftChime()
                    triggerSingleCapture(showOverlay = true)
                }
            },
            onRmsUpdate = { level ->
                app.voiceEngine.updateRms(level)
            },
            onError = { msg ->
                mainHandler.post {
                    val tr = stateMachine.onEvent(WakeEvent.ERROR_OCCURRED, msg)
                    applyTransition(tr)
                    scheduleStandbyRetry(tr.backoffMs)
                }
            }
        ).also { it.start() }
    }

    private fun scheduleStandbyRetry(backoffMs: Long) {
        cancelRetry()
        if (!_serviceRunning.value || _paused.value || manualListenHold) return
        retryRunnable = Runnable {
            retryRunnable = null
            if (_serviceRunning.value && !_paused.value && !manualListenHold) {
                startSilentStandbyIfSupported()
            }
        }.also { mainHandler.postDelayed(it, backoffMs.coerceAtLeast(2_000L)) }
    }

    private fun cancelRetry() {
        retryRunnable?.let { mainHandler.removeCallbacks(it) }
        retryRunnable = null
    }

    internal fun pauseStandbyInternal() {
        cancelRetry()
        silentMonitor?.stop()
        cancelActiveCapture()
    }

    internal fun resumeStandbyInternal() {
        if (!_serviceRunning.value || _paused.value || manualListenHold) return
        updateWakeState(WakeEvent.RESUME, standbyHint())
        startSilentStandbyIfSupported()
    }

    private fun triggerSingleCapture(showOverlay: Boolean) {
        val app = application as? RoseApplication ?: return
        if (!app.voiceEngine.hasMicPermission() || !SpeechRecognizer.isRecognitionAvailable(this)) {
            updateWakeState(WakeEvent.ERROR_OCCURRED, "Speech recognition unavailable")
            return
        }
        silentMonitor?.stop()
        cancelRetry()
        app.voiceEngine.stopSpeaking()

        mainHandler.post {
            runCatching {
                activeRecognizer?.destroy()
                val tr = stateMachine.onEvent(WakeEvent.WAKE_TRIGGERED, "Listening for your request...")
                applyTransition(tr)
                if (showOverlay) {
                    overlay?.updateState(WakeState.WAKE_DETECTED, "Listening...", showSheetBriefly = true, autoCollapseMs = 15_000L)
                }
                if (tr.playChime) playOptionalSoftChime()

                activeRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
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
                            // Single-shot capture NEVER loops back into SpeechRecognizer!
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH,
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> standbyHint()
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mic permission required"
                                else -> "Tap Ask or Orb to speak"
                            }
                            updateWakeState(WakeEvent.CAPTURE_EMPTY_OR_CANCELLED, msg)
                            overlay?.updateState(WakeState.LISTENING, msg, showSheetBriefly = false)
                            startSilentStandbyIfSupported()
                        }

                        override fun onResults(results: Bundle?) {
                            app.voiceEngine.updateListeningState(false)
                            val heard = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            if (heard.isNotBlank()) {
                                handleHeardPhrase(app, heard, fromExplicitTrigger = true)
                            } else {
                                updateWakeState(WakeEvent.CAPTURE_EMPTY_OR_CANCELLED, standbyHint())
                                startSilentStandbyIfSupported()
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
                activeRecognizer?.startListening(intent)
            }.onFailure { e ->
                app.voiceEngine.updateListeningState(false)
                val tr = stateMachine.onEvent(WakeEvent.ERROR_OCCURRED, "Mic start failed: ${e.message ?: "error"}")
                applyTransition(tr)
            }
        }
    }

    private fun cancelActiveCapture() {
        mainHandler.post {
            runCatching {
                activeRecognizer?.cancel()
                activeRecognizer?.destroy()
            }
            activeRecognizer = null
            (application as? RoseApplication)?.voiceEngine?.updateListeningState(false)
        }
    }

    private fun handleHeardPhrase(app: RoseApplication, heard: String, fromExplicitTrigger: Boolean) {
        val activeWindow = fromExplicitTrigger || awaitingFollowUp || app.voiceEngine.isAmbientWindowActive()
        val decision = gate.shouldRespond(heard, ambientActive = activeWindow)
        if (!decision.shouldRespond) {
            updateWakeState(WakeEvent.CAPTURE_EMPTY_OR_CANCELLED, standbyHint())
            startSilentStandbyIfSupported()
            return
        }

        // Route internally only; ROSE remains the sole user-facing personality!
        val targetCore = when (decision.addressedAgent?.lowercase()) {
            "jarvis" -> CoreAgentId.JARVIS
            "friday" -> CoreAgentId.FRIDAY
            "ultron" -> CoreAgentId.ULTRON
            else -> lastWokeCore
        }
        lastWokeCore = targetCore
        app.voiceEngine.updateTranscript(heard)

        if (decision.isStopCommand) {
            app.voiceEngine.stopSpeaking()
            app.voiceEngine.clearAmbientWindow()
            awaitingFollowUp = false
            app.onBackgroundStopCommand?.invoke()
            updateWakeState(WakeEvent.CAPTURE_EMPTY_OR_CANCELLED, "Stopped.")
            overlay?.updateState(WakeState.LISTENING, "Stopped.", showSheetBriefly = true, autoCollapseMs = 3_500L)
            startSilentStandbyIfSupported()
            return
        }

        val cmd = decision.commandText.trim()
        if (cmd.isBlank()) {
            awaitingFollowUp = true
            app.voiceEngine.extendAmbientWindow(15_000L)
            val greeting = RoseResponseComposer.wakeAcknowledgement(app.isGuestLocked.value)
            overlay?.updateState(WakeState.WAKE_DETECTED, greeting, showSheetBriefly = true, autoCollapseMs = 8_000L)
            app.voiceEngine.speak(greeting)
            return
        }

        awaitingFollowUp = false
        app.voiceEngine.extendAmbientWindow(15_000L)
        updateWakeState(WakeEvent.CAPTURE_COMPLETED, "Working on: $cmd")
        overlay?.updateState(WakeState.PROCESSING, "Working on: $cmd", showSheetBriefly = true, autoCollapseMs = 18_000L)
        app.dispatchWakeCommand(targetCore, cmd)
    }

    private fun dispatchCommandFromOverlay(command: String) {
        val app = application as? RoseApplication ?: return
        if (command.isBlank()) return
        app.voiceEngine.updateTranscript(command)
        updateWakeState(WakeEvent.CAPTURE_COMPLETED, "Working on: $command")
        overlay?.updateState(WakeState.PROCESSING, "Working on: $command", showSheetBriefly = true, autoCollapseMs = 18_000L)
        app.dispatchWakeCommand(CoreAgentId.ROSE, command)
    }

    private fun playOptionalSoftChime() {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 28)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 70)
            mainHandler.postDelayed({ runCatching { tg.release() } }, 140L)
        }
    }

    private fun updateWakeState(event: WakeEvent, detail: String = "") {
        applyTransition(stateMachine.onEvent(event, detail))
    }

    private fun applyTransition(tr: WakeTransition) {
        _wakeState.value = tr.state
        _statusText.value = tr.statusMessage
        if (_serviceRunning.value) {
            updateNotification(tr.statusMessage)
        }
    }

    private fun buildStandbyNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val askIntent = PendingIntent.getService(
            this, 10,
            Intent(this, RoseVoiceService::class.java).setAction(ACTION_SINGLE_LISTEN),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val readIntent = PendingIntent.getService(
            this, 11,
            Intent(this, RoseVoiceService::class.java).setAction(ACTION_READ_SCREEN),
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
            .setContentTitle("ROSE")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(0, "Ask", askIntent)
            .addAction(0, "Screen", readIntent)
            .addAction(0, if (_paused.value) "Resume" else "Pause", pauseIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        mgr.notify(NOTIFICATION_ID, buildStandbyNotification(text))
    }

    private fun pushReplyNotification(reply: String) {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            this, 3,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val note = NotificationCompat.Builder(this, REPLY_CHANNEL_ID)
            .setContentTitle("ROSE")
            .setContentText(reply)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reply))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        mgr.notify(REPLY_NOTIFICATION_ID, note)
    }

    private fun ensureChannels() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val standby = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.voice_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        val replies = NotificationChannel(
            REPLY_CHANNEL_ID,
            "ROSE Replies",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        mgr.createNotificationChannel(standby)
        mgr.createNotificationChannel(replies)
    }

    private fun shutdownService() {
        if (activeInstance?.get() === this) activeInstance = null
        manualListenHold = false
        _serviceRunning.value = false
        _paused.value = false
        updateWakeState(WakeEvent.STOP, "Hands-free off")
        cancelRetry()
        silentMonitor?.stop()
        silentMonitor = null
        cancelActiveCapture()
        overlay?.release()
        val app = application as? RoseApplication
        app?.onWakeReplyListener = null
        app?.onBackgroundProgressListener = null
        app?.voiceEngine?.onTtsDone = null
        app?.voiceEngine?.onTtsStart = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (activeInstance?.get() === this) activeInstance = null
        manualListenHold = false
        _serviceRunning.value = false
        _paused.value = false
        _wakeState.value = WakeState.IDLE
        cancelRetry()
        silentMonitor?.stop()
        silentMonitor = null
        cancelActiveCapture()
        overlay?.release()
        val app = application as? RoseApplication
        app?.onWakeReplyListener = null
        app?.onBackgroundProgressListener = null
        app?.voiceEngine?.onTtsDone = null
        app?.voiceEngine?.onTtsStart = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.rose.os.voice.STOP"
        const val ACTION_TOGGLE_PAUSE = "com.rose.os.voice.TOGGLE_PAUSE"
        const val ACTION_SINGLE_LISTEN = "com.rose.os.voice.SINGLE_LISTEN"
        const val ACTION_READ_SCREEN = "com.rose.os.voice.READ_SCREEN"
        const val ACTION_SHOW_OVERLAY = "com.rose.os.voice.SHOW_OVERLAY"
        const val ACTION_HIDE_OVERLAY = "com.rose.os.voice.HIDE_OVERLAY"
        private const val CHANNEL_ID = "rose_voice_standby"
        private const val REPLY_CHANNEL_ID = "rose_voice_replies"
        private const val NOTIFICATION_ID = 4201
        private const val REPLY_NOTIFICATION_ID = 4202

        @Volatile
        var currentSpotter: OfflineKeywordSpotter = NoOpKeywordSpotter

        @Volatile
        private var activeInstance: WeakReference<RoseVoiceService>? = null

        @Volatile
        private var manualListenHold: Boolean = false

        fun pauseForManualListen() {
            manualListenHold = true
            activeInstance?.get()?.pauseStandbyInternal()
        }

        fun resumeAfterManualListen() {
            if (!manualListenHold) return
            manualListenHold = false
            activeInstance?.get()?.resumeStandbyInternal()
        }

        fun refreshChimePreference(enabled: Boolean) {
            activeInstance?.get()?.stateMachine?.chimeEnabled = enabled
        }

        fun showOverlayOrb() {
            activeInstance?.get()?.overlay?.showOrb()
        }

        fun hideOverlayOrb() {
            activeInstance?.get()?.overlay?.hideOrb()
        }

        private val _serviceRunning = MutableStateFlow(false)
        val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

        private val _paused = MutableStateFlow(false)
        val paused: StateFlow<Boolean> = _paused.asStateFlow()

        private val _wakeState = MutableStateFlow(WakeState.IDLE)
        val wakeState: StateFlow<WakeState> = _wakeState.asStateFlow()

        private val _statusText = MutableStateFlow("Hands-free off")
        val statusText: StateFlow<String> = _statusText.asStateFlow()
    }
}
