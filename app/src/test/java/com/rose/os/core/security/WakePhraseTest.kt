package com.rose.os.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePhraseTest {

    @Test
    fun parsesWakeWordForAllFourAgentsAndStripsPrefix() {
        val gate = SelectiveResponseGate("rose")

        val jarvis = gate.shouldRespond("Hey Jarvis, create a landing page", ambientActive = false)
        assertTrue(jarvis.shouldRespond)
        assertEquals("jarvis", jarvis.addressedAgent)
        assertEquals("create a landing page", jarvis.commandText)
        assertFalse(jarvis.isStopCommand)

        val friday = gate.shouldRespond("Friday open WhatsApp", ambientActive = false)
        assertTrue(friday.shouldRespond)
        assertEquals("friday", friday.addressedAgent)
        assertEquals("open WhatsApp", friday.commandText)

        val ultron = gate.shouldRespond("Ok Ultron audit my integrations", ambientActive = false)
        assertTrue(ultron.shouldRespond)
        assertEquals("ultron", ultron.addressedAgent)
        assertEquals("audit my integrations", ultron.commandText)

        val stop = gate.shouldRespond("Jarvis stop", ambientActive = false)
        assertTrue(stop.shouldRespond)
        assertTrue(stop.isStopCommand)

        val noise = gate.shouldRespond("bro pass me the charger", ambientActive = false)
        assertFalse(noise.shouldRespond)
    }

    @Test
    fun treatsUnaddressedSpeechDuringFollowUpWindowAsCommand() {
        val gate = SelectiveResponseGate("rose")
        val followUp = gate.shouldRespond("make it blue instead", ambientActive = true)
        assertTrue(followUp.shouldRespond)
        assertEquals("make it blue instead", followUp.commandText)
    }
}
