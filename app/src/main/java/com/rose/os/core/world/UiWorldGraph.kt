package com.rose.os.core.world

import com.rose.os.core.communication.SecretScrubber
import com.rose.os.core.security.SensitiveActionGuard
import java.util.PriorityQueue
import kotlin.math.ln

data class UiNode(
    val nodeHash: String,
    val packageName: String,
    val activityHint: String = "",
    val structuralSig: String,
    val anchorLabels: List<String>,
    val visitCount: Int = 1,
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class UiEdge(
    val edgeId: String,
    val packageName: String,
    val fromNode: String,
    val toNode: String,
    val actionKind: String,
    val targetSelector: String,
    val successAlpha: Double = 1.0,
    val failBeta: Double = 1.0,
    val isSensitive: Boolean = false,
    val avgLatencyMs: Double = 0.0,
    val lastUsedMs: Long = System.currentTimeMillis()
) {
    val reliability: Double
        get() = successAlpha / (successAlpha + failBeta).coerceAtLeast(1.0)
}

data class UiTraceStep(
    val fromScreen: UiScreenState,
    val actionKind: String,
    val targetSelector: String,
    val valueArg: String = "",
    val toScreen: UiScreenState,
    val succeeded: Boolean,
    val latencyMs: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis()
)

interface UiWorldGraphRepository {
    fun upsertNode(node: UiNode)
    fun getNode(nodeHash: String): UiNode?
    fun listNodes(packageName: String? = null, limit: Int = 200): List<UiNode>
    fun upsertEdge(edge: UiEdge)
    fun getEdge(edgeId: String): UiEdge?
    fun listEdges(packageName: String, fromNode: String? = null, limit: Int = 400): List<UiEdge>
    fun listAllEdges(limit: Int = 400): List<UiEdge>
    fun deletePackageGraph(packageName: String): Int
}

class InMemoryUiWorldGraphRepository : UiWorldGraphRepository {
    private val nodes = linkedMapOf<String, UiNode>()
    private val edges = linkedMapOf<String, UiEdge>()

    @Synchronized
    override fun upsertNode(node: UiNode) {
        nodes[node.nodeHash] = node
    }

    @Synchronized
    override fun getNode(nodeHash: String): UiNode? = nodes[nodeHash]

    @Synchronized
    override fun listNodes(packageName: String?, limit: Int): List<UiNode> =
        nodes.values
            .filter { packageName == null || it.packageName == packageName }
            .sortedByDescending { it.lastSeenMs }
            .take(limit)

    @Synchronized
    override fun upsertEdge(edge: UiEdge) {
        edges[edge.edgeId] = edge
    }

    @Synchronized
    override fun getEdge(edgeId: String): UiEdge? = edges[edgeId]

    @Synchronized
    override fun listEdges(packageName: String, fromNode: String?, limit: Int): List<UiEdge> =
        edges.values
            .filter { it.packageName == packageName && (fromNode == null || it.fromNode == fromNode) }
            .sortedByDescending { it.reliability }
            .take(limit)

    @Synchronized
    override fun listAllEdges(limit: Int): List<UiEdge> =
        edges.values.sortedByDescending { it.lastUsedMs }.take(limit)

    @Synchronized
    override fun deletePackageGraph(packageName: String): Int {
        val nodeKeys = nodes.values.filter { it.packageName == packageName }.map { it.nodeHash }
        val edgeKeys = edges.values.filter { it.packageName == packageName }.map { it.edgeId }
        nodeKeys.forEach { nodes.remove(it) }
        edgeKeys.forEach { edges.remove(it) }
        return nodeKeys.size + edgeKeys.size
    }
}

/**
 * Executable Agentic Memory (EAM) state-transition graph storing `(state, action) -> next_state`
 * with Beta-posterior edge reliability, Dijkstra shortest-reliable-path planning, and
 * read-compatible dual-write projection to v9's flat `app_maps` table.
 */
class UiWorldGraph(
    private val repo: UiWorldGraphRepository,
    private val appMapProjector: ((packageName: String, labels: List<String>) -> Unit)? = null,
    private val customBlockedPackagesProvider: () -> Set<String> = { emptySet() }
) {
    fun deterministicEdgeId(
        fromNode: String,
        actionKind: String,
        targetSelector: String,
        toNode: String
    ): String {
        val normalized = "${fromNode.trim()}|${actionKind.trim().uppercase()}|${targetSelector.trim().lowercase()}|${toNode.trim()}"
        return StructuralFingerprinter.sha256Hex(normalized).take(24)
    }

    fun recordTransition(step: UiTraceStep, stripLeafText: Boolean = false): UiEdge? {
        val pkg = step.fromScreen.packageName.trim()
        if (pkg.isBlank() || SensitiveActionGuard.isSensitivePackage(pkg, customBlockedPackagesProvider())) {
            return null
        }
        val toPkg = step.toScreen.packageName.trim()
        if (toPkg.isNotBlank() && SensitiveActionGuard.isSensitivePackage(toPkg, customBlockedPackagesProvider())) {
            return null
        }
        val safeSelector = SecretScrubber.redact(step.targetSelector.trim()).take(80)
        val fromFp = StructuralFingerprinter.fingerprint(step.fromScreen, stripLeafText = stripLeafText)
        val toFp = StructuralFingerprinter.fingerprint(step.toScreen, stripLeafText = stripLeafText)

        val prevFrom = repo.getNode(fromFp.nodeHash)
        repo.upsertNode(
            UiNode(
                nodeHash = fromFp.nodeHash,
                packageName = pkg,
                activityHint = step.fromScreen.activityHint,
                structuralSig = fromFp.structuralSig,
                anchorLabels = ((prevFrom?.anchorLabels.orEmpty()) + fromFp.anchorLabels).distinct().take(12),
                visitCount = (prevFrom?.visitCount ?: 0) + 1,
                lastSeenMs = step.timestampMs
            )
        )
        val targetPkg = toPkg.ifBlank { pkg }
        val prevTo = repo.getNode(toFp.nodeHash)
        repo.upsertNode(
            UiNode(
                nodeHash = toFp.nodeHash,
                packageName = targetPkg,
                activityHint = step.toScreen.activityHint,
                structuralSig = toFp.structuralSig,
                anchorLabels = ((prevTo?.anchorLabels.orEmpty()) + toFp.anchorLabels).distinct().take(12),
                visitCount = (prevTo?.visitCount ?: 0) + 1,
                lastSeenMs = step.timestampMs
            )
        )

        val edgeId = deterministicEdgeId(fromFp.nodeHash, step.actionKind, safeSelector, toFp.nodeHash)
        val existing = repo.getEdge(edgeId)
        val sensitive = SensitiveActionGuard.isSensitiveLabel(safeSelector) ||
            SensitiveActionGuard.looksLikeSensitiveText(step.valueArg)
        val alpha = (existing?.successAlpha ?: 1.0) + if (step.succeeded) 1.0 else 0.0
        val beta = (existing?.failBeta ?: 1.0) + if (step.succeeded) 0.0 else 1.0
        val prevObs = ((existing?.successAlpha ?: 1.0) + (existing?.failBeta ?: 1.0) - 2.0).coerceAtLeast(0.0)
        val nextAvgLat = ((existing?.avgLatencyMs ?: 0.0) * prevObs + step.latencyMs.coerceAtLeast(0L)) / (prevObs + 1.0)

        val updated = UiEdge(
            edgeId = edgeId,
            packageName = pkg,
            fromNode = fromFp.nodeHash,
            toNode = toFp.nodeHash,
            actionKind = step.actionKind.trim().uppercase(),
            targetSelector = safeSelector,
            successAlpha = alpha,
            failBeta = beta,
            isSensitive = sensitive || (existing?.isSensitive == true),
            avgLatencyMs = nextAvgLat,
            lastUsedMs = step.timestampMs
        )
        repo.upsertEdge(updated)

        if (!stripLeafText && fromFp.anchorLabels.isNotEmpty()) {
            appMapProjector?.invoke(pkg, (fromFp.anchorLabels + toFp.anchorLabels).distinct().take(20))
        }
        return updated
    }

    /**
     * Finds the shortest reliable non-sensitive path between two screen states using Dijkstra.
     * Edge cost = -ln(reliability) + (avgLatencyMs / 5000.0).
     */
    fun findShortestReliablePath(
        packageName: String,
        fromNode: String,
        targetNode: String,
        minReliability: Double = 0.65,
        maxHops: Int = 6
    ): List<UiEdge> {
        if (fromNode == targetNode) return emptyList()
        val outgoing = repo.listEdges(packageName, fromNode = null, limit = 1000)
            .filter { !it.isSensitive && it.reliability >= minReliability }
            .groupBy { it.fromNode }

        data class Frontier(val node: String, val cost: Double, val path: List<UiEdge>)
        val pq = PriorityQueue<Frontier>(compareBy { it.cost })
        val bestCost = mutableMapOf<String, Double>()
        pq.add(Frontier(fromNode, 0.0, emptyList()))
        bestCost[fromNode] = 0.0

        while (pq.isNotEmpty()) {
            val cur = pq.poll() ?: break
            if (cur.node == targetNode) return cur.path
            if (cur.path.size >= maxHops) continue
            if (cur.cost > (bestCost[cur.node] ?: Double.POSITIVE_INFINITY)) continue

            for (edge in outgoing[cur.node].orEmpty()) {
                val p = edge.reliability.coerceIn(0.01, 0.999)
                val stepCost = (-ln(p)) + (edge.avgLatencyMs.coerceAtLeast(0.0) / 5000.0) + 0.05
                val nextCost = cur.cost + stepCost
                if (nextCost < (bestCost[edge.toNode] ?: Double.POSITIVE_INFINITY)) {
                    bestCost[edge.toNode] = nextCost
                    pq.add(Frontier(edge.toNode, nextCost, cur.path + edge))
                }
            }
        }
        return emptyList()
    }

    fun listNodes(packageName: String? = null, limit: Int = 100): List<UiNode> =
        repo.listNodes(packageName, limit)

    fun listEdges(packageName: String, limit: Int = 200): List<UiEdge> =
        repo.listEdges(packageName, null, limit)

    fun listAllEdges(limit: Int = 200): List<UiEdge> = repo.listAllEdges(limit)

    fun deletePackageGraph(packageName: String): Int = repo.deletePackageGraph(packageName)
}
