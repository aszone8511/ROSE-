package com.rose.os.core.agents

import com.rose.os.core.communication.SecretScrubber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class MessageType {
    TASK_REQUEST,
    HANDOFF,
    FINDINGS,
    REVIEW_REQUEST,
    CHALLENGE,
    ERROR_REPORT,
    DEPENDENCY_READY,
    COMPLETION,
    ESCALATION
}

enum class MessagePriority { LOW, NORMAL, HIGH, CRITICAL }

enum class DeliveryStatus {
    QUEUED,
    DELIVERED,
    PROCESSING,
    ANSWERED,
    FAILED,
    DROPPED_BUDGET,
    DEDUPLICATED,
    CANCELLED
}

data class AgentMessage(
    val messageId: String,
    val taskId: String,
    val parentMessageId: String? = null,
    val sender: String,
    val recipient: String,
    val messageType: MessageType,
    val contextRef: String? = null,
    val summary: String,
    val metadata: Map<String, String> = emptyMap(),
    val priority: MessagePriority = MessagePriority.NORMAL,
    val timestampMs: Long = System.currentTimeMillis(),
    val expectedResponse: Boolean = false,
    val status: DeliveryStatus = DeliveryStatus.QUEUED,
    val hopCount: Int = 0,
    val ttlMs: Long = 60_000L
)

data class CollaborationBudget(
    val maxHops: Int = 5,
    val maxMessagesPerTask: Int = 24,
    val maxLlmCallsPerTask: Int = 10,
    val dedupWindowMs: Long = 60_000L
)

/**
 * Event-driven internal collaboration bus with strict loop prevention, SHA-256 deduplication,
 * secret redaction, per-task message/LLM budgets, and real-time subscriber dispatch.
 * Zero idle chatter is generated when no task is active.
 */
class AgentMessageBus(
    private val maxHistory: Int = 200,
    private val budget: CollaborationBudget = CollaborationBudget(),
    private val legacyEventBus: AgentEventBus? = null
) {
    private val seq = AtomicLong(1L)
    private val lock = Any()
    private val history = ArrayDeque<AgentMessage>()
    private val taskMsgCounts = ConcurrentHashMap<String, Int>()
    private val taskLlmCounts = ConcurrentHashMap<String, Int>()
    private val cancelledTasks = ConcurrentHashMap.newKeySet<String>()
    private val dedupHashes = ConcurrentHashMap<String, Long>()
    private val subscribers = ConcurrentHashMap<String, MutableList<suspend (AgentMessage) -> Unit>>()

    private val _messagesFlow = MutableStateFlow<List<AgentMessage>>(emptyList())
    val messagesFlow: StateFlow<List<AgentMessage>> = _messagesFlow.asStateFlow()

    fun subscribe(recipientAgentId: String, handler: suspend (AgentMessage) -> Unit) {
        subscribers.computeIfAbsent(recipientAgentId) { mutableListOf() }.add(handler)
    }

    fun clearSubscribers() {
        subscribers.clear()
    }

    fun cancelTask(taskId: String) {
        cancelledTasks.add(taskId)
        synchronized(lock) {
            val updated = history.map { m ->
                if (m.taskId == taskId && (m.status == DeliveryStatus.QUEUED || m.status == DeliveryStatus.PROCESSING)) {
                    m.copy(status = DeliveryStatus.CANCELLED)
                } else m
            }
            history.clear()
            updated.forEach { history.addLast(it) }
            _messagesFlow.value = history.toList()
        }
    }

    fun isTaskCancelled(taskId: String): Boolean = taskId in cancelledTasks

    fun tryConsumeLlmBudget(taskId: String): Boolean {
        val next = taskLlmCounts.merge(taskId, 1) { a, b -> a + b } ?: 1
        return next <= budget.maxLlmCallsPerTask
    }

    fun llmCallsUsed(taskId: String): Int = taskLlmCounts[taskId] ?: 0

    suspend fun publish(raw: AgentMessage): AgentMessage {
        val safeSummary = SecretScrubber.redact(raw.summary).take(1500)
        val safeMeta = raw.metadata.mapValues { SecretScrubber.redact(it.value).take(300) }
        val id = raw.messageId.ifBlank { "msg-${seq.getAndIncrement()}" }
        var msg = raw.copy(messageId = id, summary = safeSummary, metadata = safeMeta)

        // Enforce cancellation, hop limit, task message cap, and deduplication
        val status: DeliveryStatus = when {
            msg.taskId in cancelledTasks -> DeliveryStatus.CANCELLED
            msg.hopCount > budget.maxHops -> DeliveryStatus.DROPPED_BUDGET
            (taskMsgCounts.merge(msg.taskId, 1) { a, b -> a + b } ?: 1) > budget.maxMessagesPerTask ->
                DeliveryStatus.DROPPED_BUDGET
            isDuplicate(msg) -> DeliveryStatus.DEDUPLICATED
            else -> DeliveryStatus.DELIVERED
        }
        msg = msg.copy(status = status)
        recordLocked(msg)

        if (status == DeliveryStatus.DELIVERED) {
            val mappedState = when (msg.messageType) {
                MessageType.ERROR_REPORT, MessageType.CHALLENGE -> AgentRuntimeState.ERROR
                MessageType.COMPLETION -> AgentRuntimeState.DONE
                MessageType.REVIEW_REQUEST, MessageType.ESCALATION -> AgentRuntimeState.WAITING
                else -> AgentRuntimeState.EXECUTING
            }
            legacyEventBus?.emit(msg.sender, msg.recipient, msg.summary.take(72), mappedState)

            val targets = buildList {
                subscribers[msg.recipient]?.let { addAll(it) }
                subscribers["*"]?.let { addAll(it) }
            }
            for (handler in targets) {
                if (msg.taskId in cancelledTasks) break
                runCatching { handler(msg) }
            }
        }
        return msg
    }

    fun recentMessages(limit: Int = 80, taskId: String? = null): List<AgentMessage> = synchronized(lock) {
        val filtered = if (taskId == null) history.toList() else history.filter { it.taskId == taskId }
        if (filtered.size <= limit) filtered else filtered.takeLast(limit)
    }

    fun activeTasksCount(): Int = synchronized(lock) {
        history.asSequence()
            .filter { System.currentTimeMillis() - it.timestampMs < 60_000L && it.status == DeliveryStatus.DELIVERED }
            .map { it.taskId }
            .distinct()
            .count()
    }

    private fun recordLocked(msg: AgentMessage) {
        synchronized(lock) {
            history.addLast(msg)
            while (history.size > maxHistory) history.removeFirst()
            _messagesFlow.value = history.toList()
        }
    }

    private fun isDuplicate(msg: AgentMessage): Boolean {
        val now = System.currentTimeMillis()
        // Opportunistic prune so map stays bounded
        if (dedupHashes.size > 256) {
            dedupHashes.entries.removeIf { now - it.value > budget.dedupWindowMs }
        }
        val key = sha256("${msg.taskId}|${msg.sender}|${msg.recipient}|${msg.messageType}|${msg.summary.trim().lowercase()}")
        val prev = dedupHashes.put(key, now)
        return prev != null && (now - prev) < budget.dedupWindowMs
    }

    private fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(24)
    }
}
