package com.rose.os

import com.rose.os.core.agents.AgentMessage
import com.rose.os.core.agents.AgentMessageBus
import com.rose.os.core.agents.CollaborationBudget
import com.rose.os.core.agents.DeliveryStatus
import com.rose.os.core.agents.MessageType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentMessageBusTest {

    @Test
    fun enforcesDedup_hopLimit_taskCap_cancellation_andRedaction() = runTest {
        val bus = AgentMessageBus(
            budget = CollaborationBudget(maxHops = 2, maxMessagesPerTask = 3, maxLlmCallsPerTask = 2, dedupWindowMs = 60_000L)
        )
        val received = mutableListOf<AgentMessage>()
        bus.subscribe("researcher") { received.add(it) }

        val m1 = bus.publish(
            AgentMessage("", "t1", sender = "planner", recipient = "researcher", messageType = MessageType.TASK_REQUEST, summary = "Fetch data sk-or-1234567890")
        )
        assertEquals(DeliveryStatus.DELIVERED, m1.status)
        assertFalse(m1.summary.contains("sk-or-1234567890"))
        assertEquals(1, received.size)

        val dup = bus.publish(
            AgentMessage("", "t1", sender = "planner", recipient = "researcher", messageType = MessageType.TASK_REQUEST, summary = "Fetch data sk-or-1234567890")
        )
        assertEquals(DeliveryStatus.DEDUPLICATED, dup.status)

        val tooDeep = bus.publish(
            AgentMessage("", "t1", sender = "a", recipient = "b", messageType = MessageType.HANDOFF, summary = "deep", hopCount = 3)
        )
        assertEquals(DeliveryStatus.DROPPED_BUDGET, tooDeep.status)

        val m3 = bus.publish(
            AgentMessage("", "t1", sender = "researcher", recipient = "planner", messageType = MessageType.HANDOFF, summary = "3rd attempt reaches cap")
        )
        assertEquals(DeliveryStatus.DELIVERED, m3.status)

        val capped = bus.publish(
            AgentMessage("", "t1", sender = "a", recipient = "b", messageType = MessageType.HANDOFF, summary = "4th msg")
        )
        assertEquals(DeliveryStatus.DROPPED_BUDGET, capped.status)

        assertTrue(bus.tryConsumeLlmBudget("t2"))
        assertTrue(bus.tryConsumeLlmBudget("t2"))
        assertFalse(bus.tryConsumeLlmBudget("t2"))

        bus.cancelTask("t2")
        val afterCancel = bus.publish(
            AgentMessage("", "t2", sender = "planner", recipient = "researcher", messageType = MessageType.TASK_REQUEST, summary = "late")
        )
        assertEquals(DeliveryStatus.CANCELLED, afterCancel.status)
    }
}
