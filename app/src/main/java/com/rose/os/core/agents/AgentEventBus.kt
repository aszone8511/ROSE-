package com.rose.os.core.agents

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

class AgentEventBus(private val maxHistory: Int = 120) {
    private val seq = AtomicLong(1L)
    private val lock = Any()
    private val history = ArrayDeque<AgentFlowEvent>()
    private val _eventsFlow = MutableStateFlow<List<AgentFlowEvent>>(emptyList())
    val eventsFlow: StateFlow<List<AgentFlowEvent>> = _eventsFlow.asStateFlow()

    fun emit(
        fromNodeId: String,
        toNodeId: String,
        label: String,
        state: AgentRuntimeState
    ): AgentFlowEvent {
        val event = AgentFlowEvent(
            id = seq.getAndIncrement(),
            fromNodeId = fromNodeId,
            toNodeId = toNodeId,
            label = label,
            state = state
        )
        synchronized(lock) {
            history.addLast(event)
            while (history.size > maxHistory) {
                history.removeFirst()
            }
            _eventsFlow.value = history.toList()
        }
        return event
    }

    fun recentEvents(limit: Int = maxHistory): List<AgentFlowEvent> {
        synchronized(lock) {
            return if (history.size <= limit) history.toList() else history.takeLast(limit)
        }
    }

    fun clear() {
        synchronized(lock) {
            history.clear()
            _eventsFlow.value = emptyList()
        }
    }
}
