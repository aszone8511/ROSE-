package com.rose.os.platform.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Optional open-source offline keyword-spotting hook (e.g. downloadable Sherpa-ONNX KWS or Vosk small).
 * Base APK ships with Mode A (silent VAD/tap/orb/tile standby) so APK stays tiny & zero-cost.
 */
interface OfflineKeywordSpotter {
    val isModelInstalled: Boolean
    val modelName: String
    /** Feeds 16kHz mono PCM-16 samples. Returns detected wake phrase (e.g. "rose") or null. */
    fun processFrame(pcm: ShortArray, count: Int): String?
    fun reset()
}

/**
 * Default Mode A spotter: zero network, zero chimes, zero background ASR loop.
 * Users trigger single-shot capture cleanly via Floating Orb, Quick Settings Tile, or Notification Ask button
 * until an optional offline KWS model pack is installed.
 */
object NoOpKeywordSpotter : OfflineKeywordSpotter {
    override val isModelInstalled: Boolean = false
    override val modelName: String = "Manual / Tap-Orb Silent Mode"
    override fun processFrame(pcm: ShortArray, count: Int): String? = null
    override fun reset() {}
}

/**
 * Pure JVM DSP utilities: adaptive VAD energy calculation + 16-bin spectral/energy voice signature
 * (upgrade from previous 8 raw amplitude bins; still personalization-only, never replaces BiometricPrompt).
 */
object VoiceDspUtils {
    fun frameRms(buffer: ShortArray, count: Int): Float {
        if (count <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val s = buffer[i] / 32768.0
            sumSq += s * s
        }
        return sqrt(sumSq / count).toFloat()
    }

    fun zeroCrossingRate(buffer: ShortArray, count: Int): Float {
        if (count <= 1) return 0f
        var crossings = 0
        for (i in 1 until count) {
            if ((buffer[i] >= 0 && buffer[i - 1] < 0) || (buffer[i] < 0 && buffer[i - 1] >= 0)) {
                crossings++
            }
        }
        return crossings.toFloat() / (count - 1).toFloat()
    }

    /**
     * Extracts a normalized 16-feature acoustic profile from PCM-16 mono audio:
     * 8 log-energy temporal/sub-band summaries + 4 zero-crossing slices + 4 high/low energy ratios.
     */
    fun extractVoiceFeatures(samples: ShortArray, totalSamples: Int): List<Float> {
        if (totalSamples <= 16) return emptyList()
        val vec = DoubleArray(16)
        val n = minOf(totalSamples, samples.size)
        // 8 energy bands across smoothed frame windows
        for (i in 0 until n) {
            val s = samples[i] / 32768.0
            val bin = (i * 8 / n).coerceIn(0, 7)
            vec[bin] += s * s
        }
        for (b in 0..7) {
            val count = (n / 8).coerceAtLeast(1)
            vec[b] = ln(1.0 + sqrt(vec[b] / count) * 100.0)
        }
        // 4 ZCR slices capturing consonant/pitch texture
        val sliceLen = (n / 4).coerceAtLeast(2)
        for (sIdx in 0..3) {
            val start = sIdx * sliceLen
            val end = minOf(n, start + sliceLen)
            var crossings = 0
            for (i in (start + 1) until end) {
                if ((samples[i] >= 0 && samples[i - 1] < 0) || (samples[i] < 0 && samples[i - 1] >= 0)) crossings++
            }
            vec[8 + sIdx] = crossings.toDouble() / (end - start).coerceAtLeast(1)
        }
        // 4 first-difference spectral tilt proxies (approximating high vs low frequency energy)
        for (sIdx in 0..3) {
            val start = sIdx * sliceLen
            val end = minOf(n, start + sliceLen)
            var low = 0.0
            var high = 0.0
            for (i in (start + 1) until end) {
                val a = samples[i] / 32768.0
                val prev = samples[i - 1] / 32768.0
                low += abs(a + prev)
                high += abs(a - prev)
            }
            vec[12 + sIdx] = if (low + high > 1e-6) high / (low + high) else 0.0
        }
        val norm = sqrt(vec.sumOf { it * it })
        if (norm < 1e-4) return emptyList()
        return vec.map { (it / norm).toFloat() }
    }
}

/**
 * Silent low-overhead AudioRecord listener for Stage 1 wake detection.
 * Unlike android.speech.SpeechRecognizer, AudioRecord NEVER plays OS mic-open/close chimes.
 */
class SilentWakeMonitor(
    private val spotter: OfflineKeywordSpotter = NoOpKeywordSpotter,
    private val onWakeDetected: (String) -> Unit,
    private val onRmsUpdate: (Float) -> Unit,
    private val onError: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    fun isRunning(): Boolean = running.get()

    @SuppressLint("MissingPermission")
    fun start() {
        if (!spotter.isModelInstalled) {
            // In Mode A (no offline KWS model pack), do NOT hold AudioRecord open — zero battery & zero chime!
            running.set(false)
            return
        }
        if (running.getAndSet(true)) return

        workerThread = Thread({
            val sampleRate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                running.set(false)
                onError("AudioRecord unsupported on this device")
                return@Thread
            }
            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    running.set(false)
                    onError("Microphone busy — silent standby paused")
                    return@Thread
                }
                val frame = ShortArray(1600) // 100ms chunk @ 16kHz
                var noiseFloor = 0.015f
                recorder.startRecording()
                while (running.get()) {
                    val read = recorder.read(frame, 0, frame.size)
                    if (read <= 0) {
                        if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE) {
                            onError("Audio capture interrupted")
                            break
                        }
                        continue
                    }
                    val rms = VoiceDspUtils.frameRms(frame, read)
                    onRmsUpdate((rms * 4.5f).coerceIn(0f, 1f))
                    // Adaptive noise floor tracking: only invoke KWS when speech energy exceeds threshold
                    if (rms < noiseFloor * 2.2f) {
                        noiseFloor = (noiseFloor * 0.96f + rms * 0.04f).coerceIn(0.008f, 0.12f)
                        continue
                    }
                    val hit = spotter.processFrame(frame, read)
                    if (hit != null) {
                        spotter.reset()
                        running.set(false)
                        onWakeDetected(hit)
                        break
                    }
                }
            } catch (e: Exception) {
                if (running.get()) onError(e.message ?: "Silent listener stopped")
            } finally {
                running.set(false)
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
            }
        }, "rose-silent-kws").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        workerThread?.interrupt()
        workerThread = null
    }
}
