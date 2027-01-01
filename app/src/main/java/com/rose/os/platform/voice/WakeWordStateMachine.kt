package com.rose.os.platform.voice

enum class WakeState(val label: String) {
    IDLE("Idle"),
    LISTENING("Listening silently"),
    WAKE_DETECTED("Wake detected"),
    PROCESSING("Thinking"),
    SPEAKING("Speaking"),
    TEMPORARILY_PAUSED("Paused"),
    ERROR("Paused (error)")
}

enum class WakeEvent {
    START_STANDBY,
    STOP,
    PAUSE,
    RESUME,
    WAKE_TRIGGERED,
    CAPTURE_COMPLETED,
    CAPTURE_EMPTY_OR_CANCELLED,
    START_SPEAKING,
    STOP_SPEAKING,
    ERROR_OCCURRED
}

data class WakeTransition(
    val state: WakeState,
    val backoffMs: Long = 0L,
    val playChime: Boolean = false,
    val statusMessage: String = state.label
)

/**
 * Pure JVM deterministic state machine governing ROSE's silent wake-word lifecycle.
 * Prevents SpeechRecognizer restart loops, enforces optional sound feedback (OFF by default),
 * and computes capped exponential backoff on microphone errors.
 */
class WakeWordStateMachine(
    @Volatile var chimeEnabled: Boolean = false
) {
    @Volatile
    var currentState: WakeState = WakeState.IDLE
        private set

    @Volatile
    var consecutiveErrors: Int = 0
        private set

    fun onEvent(event: WakeEvent, detail: String = ""): WakeTransition {
        val next: WakeTransition = when (event) {
            WakeEvent.START_STANDBY -> {
                consecutiveErrors = 0
                WakeTransition(
                    state = WakeState.LISTENING,
                    statusMessage = detail.ifBlank { "Silent standby — tap orb, tile, or Ask" }
                )
            }
            WakeEvent.STOP -> {
                consecutiveErrors = 0
                WakeTransition(
                    state = WakeState.IDLE,
                    statusMessage = detail.ifBlank { "Hands-free off" }
                )
            }
            WakeEvent.PAUSE -> {
                WakeTransition(
                    state = WakeState.TEMPORARILY_PAUSED,
                    statusMessage = detail.ifBlank { "Paused — tap Resume" }
                )
            }
            WakeEvent.RESUME -> {
                consecutiveErrors = 0
                if (currentState == WakeState.IDLE) {
                    WakeTransition(WakeState.IDLE, statusMessage = "Hands-free off")
                } else {
                    WakeTransition(
                        state = WakeState.LISTENING,
                        statusMessage = detail.ifBlank { "Silent standby active" }
                    )
                }
            }
            WakeEvent.WAKE_TRIGGERED -> {
                consecutiveErrors = 0
                WakeTransition(
                    state = WakeState.WAKE_DETECTED,
                    playChime = chimeEnabled,
                    statusMessage = detail.ifBlank { "Listening for your request..." }
                )
            }
            WakeEvent.CAPTURE_COMPLETED -> {
                consecutiveErrors = 0
                WakeTransition(
                    state = WakeState.PROCESSING,
                    statusMessage = detail.ifBlank { "Working on your request..." }
                )
            }
            WakeEvent.CAPTURE_EMPTY_OR_CANCELLED -> {
                if (currentState == WakeState.IDLE || currentState == WakeState.TEMPORARILY_PAUSED) {
                    WakeTransition(currentState, statusMessage = currentState.label)
                } else {
                    WakeTransition(
                        state = WakeState.LISTENING,
                        statusMessage = detail.ifBlank { "Silent standby active" }
                    )
                }
            }
            WakeEvent.START_SPEAKING -> {
                WakeTransition(
                    state = WakeState.SPEAKING,
                    statusMessage = detail.ifBlank { "ROSE is speaking" }
                )
            }
            WakeEvent.STOP_SPEAKING -> {
                if (currentState == WakeState.IDLE || currentState == WakeState.TEMPORARILY_PAUSED) {
                    WakeTransition(currentState, statusMessage = currentState.label)
                } else {
                    WakeTransition(
                        state = WakeState.LISTENING,
                        statusMessage = detail.ifBlank { "Silent standby active" }
                    )
                }
            }
            WakeEvent.ERROR_OCCURRED -> {
                consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(8)
                val backoff = computeBackoffMs(consecutiveErrors)
                WakeTransition(
                    state = WakeState.ERROR,
                    backoffMs = backoff,
                    playChime = false, // NEVER beep on errors or retries!
                    statusMessage = detail.ifBlank { "Mic paused — retrying in ${backoff / 1000}s" }
                )
            }
        }
        currentState = next.state
        return next
    }

    companion object {
        fun computeBackoffMs(errorCount: Int): Long = when {
            errorCount <= 1 -> 2_000L
            errorCount == 2 -> 5_000L
            errorCount == 3 -> 15_000L
            else -> 30_000L
        }
    }
}
