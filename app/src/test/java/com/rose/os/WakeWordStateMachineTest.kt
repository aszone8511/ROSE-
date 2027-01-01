package com.rose.os

import com.rose.os.platform.voice.VoiceDspUtils
import com.rose.os.platform.voice.WakeEvent
import com.rose.os.platform.voice.WakeState
import com.rose.os.platform.voice.WakeWordStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class WakeWordStateMachineTest {

    @Test
    fun defaultChimeIsOff_andNeverChimesOnErrors() {
        val sm = WakeWordStateMachine()
        assertEquals(WakeState.IDLE, sm.currentState)
        assertFalse(sm.onEvent(WakeEvent.START_STANDBY).playChime)
        assertFalse(sm.onEvent(WakeEvent.WAKE_TRIGGERED).playChime)
        assertFalse(sm.onEvent(WakeEvent.ERROR_OCCURRED).playChime)

        sm.chimeEnabled = true
        assertTrue(sm.onEvent(WakeEvent.WAKE_TRIGGERED).playChime)
        assertFalse(sm.onEvent(WakeEvent.ERROR_OCCURRED).playChime)
    }

    @Test
    fun errorBackoff_scalesAndCapsAt30Seconds() {
        val sm = WakeWordStateMachine()
        assertEquals(2_000L, sm.onEvent(WakeEvent.ERROR_OCCURRED).backoffMs)
        assertEquals(5_000L, sm.onEvent(WakeEvent.ERROR_OCCURRED).backoffMs)
        assertEquals(15_000L, sm.onEvent(WakeEvent.ERROR_OCCURRED).backoffMs)
        assertEquals(30_000L, sm.onEvent(WakeEvent.ERROR_OCCURRED).backoffMs)
        assertEquals(30_000L, sm.onEvent(WakeEvent.ERROR_OCCURRED).backoffMs)
    }

    @Test
    fun lifecycleTransitions_coverPauseResumeAndSpeaking() {
        val sm = WakeWordStateMachine()
        assertEquals(WakeState.LISTENING, sm.onEvent(WakeEvent.START_STANDBY).state)
        assertEquals(WakeState.TEMPORARILY_PAUSED, sm.onEvent(WakeEvent.PAUSE).state)
        assertEquals(WakeState.LISTENING, sm.onEvent(WakeEvent.RESUME).state)
        assertEquals(WakeState.WAKE_DETECTED, sm.onEvent(WakeEvent.WAKE_TRIGGERED).state)
        assertEquals(WakeState.PROCESSING, sm.onEvent(WakeEvent.CAPTURE_COMPLETED).state)
        assertEquals(WakeState.SPEAKING, sm.onEvent(WakeEvent.START_SPEAKING).state)
        assertEquals(WakeState.LISTENING, sm.onEvent(WakeEvent.STOP_SPEAKING).state)
        assertEquals(WakeState.IDLE, sm.onEvent(WakeEvent.STOP).state)
    }

    @Test
    fun voiceDspUtils_extractsNormalized16FeatureVector() {
        val samples = ShortArray(1600) { i -> (sin(i * 0.12) * 14000).toInt().toShort() }
        val rms = VoiceDspUtils.frameRms(samples, samples.size)
        val zcr = VoiceDspUtils.zeroCrossingRate(samples, samples.size)
        val features = VoiceDspUtils.extractVoiceFeatures(samples, samples.size)
        assertTrue(rms > 0.1f)
        assertTrue(zcr > 0.01f)
        assertEquals(16, features.size)
    }
}
