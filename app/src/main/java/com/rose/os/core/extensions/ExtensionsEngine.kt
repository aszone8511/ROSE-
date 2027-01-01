package com.rose.os.core.extensions

import com.rose.os.core.ai.HttpTransport
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

enum class ExtensionKind(val label: String) {
    GITHUB_REPO("GitHub Repo"),
    SKILL("AI Skill"),
    MCP_SERVER("MCP Server"),
    PLUGIN("Plugin"),
    API("External API"),
    CUSTOM_TOOL("Custom Tool"),
    AI_MODEL("AI Model")
}

enum class ExtensionStatus(val label: String) {
    DISCOVERED("Discovered"),
    ANALYZED("Analyzed"),
    PREPARED("Prepared"),
    INSTALLED("Installed"),
    TESTED("Tested"),
    ACTIVE("Active"),
    DISABLED("Disabled"),
    FAILED("Failed"),
    ROLLED_BACK("Rolled Back")
}

enum class RiskLevel(val label: String) {
    LOW("Low Risk"),
    MEDIUM("Review Needed"),
    HIGH("High Risk")
}

data class SecurityAuditReport(
    val sourceName: String,
    val riskLevel: RiskLevel,
    val hasPaidDependencyHint: Boolean,
    val findings: List<String>,
    val auditedAtMs: Long = System.currentTimeMillis()
)

data class ExtensionEntry(
    val id: String,
    val name: String,
    val kind: ExtensionKind,
    val sourceUrl: String,
    val departmentIds: Set<String>,
    val version: String,
    val status: ExtensionStatus,
    val license: String,
    val isFreeOpenSource: Boolean,
    val description: String = "",
    val securityReport: SecurityAuditReport? = null,
    val lastMessage: String = "",
    val stars: Int = 0
)

data class MarketplaceSnapshot(
    val id: String,
    val label: String,
    val timestampMs: Long,
    val entries: Map<String, ExtensionEntry>
)

data class LifecycleHistoryEvent(
    val entryId: String,
    val fromStatus: ExtensionStatus?,
    val toStatus: ExtensionStatus,
    val reason: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ParsedAgentSkill(
    val name: String,
    val description: String,
    val body: String
)

object AgentSkillParser {
    fun parse(markdown: String): ParsedAgentSkill? {
        val trimmed = markdown.trim()
        if (!trimmed.startsWith("---")) return null
        val closingIdx = trimmed.indexOf("\n---", startIndex = 3)
        if (closingIdx == -1) return null

        val frontmatter = trimmed.substring(3, closingIdx).trim()
        val body = trimmed.substring(closingIdx + 4).trim()
        var name = ""
        var description = ""
        frontmatter.lines().forEach { line ->
            when {
                line.startsWith("name:") -> name = line.removePrefix("name:").trim().trim('"', '\'')
                line.startsWith("description:") -> description = line.removePrefix("description:").trim().trim('"', '\'')
            }
        }
        if (name.isBlank() || description.isBlank()) return null
        return ParsedAgentSkill(name = name, description = description, body = body)
    }

    fun generate(name: String, description: String, steps: List<String>): String = buildString {
        appendLine("---")
        appendLine("name: $name")
        appendLine("description: $description")
        appendLine("---")
        appendLine("# ${name.replace('-', ' ').replaceFirstChar { it.uppercase() }}")
        appendLine()
        steps.forEachIndexed { idx, step ->
            appendLine("${idx + 1}. $step")
        }
    }
}

object SecurityAuditor {
    private val highRiskPatterns = listOf(
        Regex("curl\\s+.*\\|\\s*(sh|bash)", RegexOption.IGNORE_CASE) to "Remote shell pipe execution (curl | sh/bash)",
        Regex("rm\\s+-rf\\s+/", RegexOption.IGNORE_CASE) to "Destructive root filesystem delete command",
        Regex("su\\s+-c", RegexOption.IGNORE_CASE) to "Attempts elevated root command execution",
        Regex("eval\\s*\\(", RegexOption.IGNORE_CASE) to "Dynamic eval() code execution"
    )

    private val paidPatterns = listOf(
        "openai_api_key",
        "anthropic_api_key",
        "billing",
        "paid plan",
        "stripe",
        "subscription required"
    )

    fun audit(sourceName: String, license: String, contentSample: String): SecurityAuditReport {
        val findings = mutableListOf<String>()
        var high = false
        for ((regex, desc) in highRiskPatterns) {
            if (regex.containsMatchIn(contentSample)) {
                findings.add(desc)
                high = true
            }
        }
        val lower = contentSample.lowercase()
        val hasPaid = paidPatterns.any { lower.contains(it) }
        if (hasPaid) {
            findings.add("Mentions potential paid API keys or billing dependencies—verify free tier before use.")
        }
        if (license.isBlank()) {
            findings.add("License not verified—inspect LICENSE file before reusing code.")
        } else if (license.contains("AGPL", ignoreCase = true) || license.contains("GPL", ignoreCase = true)) {
            findings.add("Strong copyleft license ($license)—study architecture rather than copying into closed builds.")
        }
        val risk = when {
            high -> RiskLevel.HIGH
            hasPaid || license.isBlank() -> RiskLevel.MEDIUM
            else -> RiskLevel.LOW
        }
        return SecurityAuditReport(
            sourceName = sourceName,
            riskLevel = risk,
            hasPaidDependencyHint = hasPaid,
            findings = findings
        )
    }
}

class CapabilityMarketplaceStore(seedDefaults: Boolean = true) {
    private val lock = Any()
    private val entries = linkedMapOf<String, ExtensionEntry>()
    private val snapshots = mutableListOf<MarketplaceSnapshot>()
    private val history = mutableListOf<LifecycleHistoryEvent>()

    private val _entriesFlow = kotlinx.coroutines.flow.MutableStateFlow<List<ExtensionEntry>>(emptyList())
    val entriesFlow: kotlinx.coroutines.flow.StateFlow<List<ExtensionEntry>> = _entriesFlow

    private val _snapshotsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<MarketplaceSnapshot>>(emptyList())
    val snapshotsFlow: kotlinx.coroutines.flow.StateFlow<List<MarketplaceSnapshot>> = _snapshotsFlow

    private val allowedTransitions = mapOf(
        ExtensionStatus.DISCOVERED to setOf(ExtensionStatus.ANALYZED, ExtensionStatus.FAILED),
        ExtensionStatus.ANALYZED to setOf(ExtensionStatus.PREPARED, ExtensionStatus.FAILED),
        ExtensionStatus.PREPARED to setOf(ExtensionStatus.INSTALLED, ExtensionStatus.FAILED),
        ExtensionStatus.INSTALLED to setOf(ExtensionStatus.TESTED, ExtensionStatus.FAILED, ExtensionStatus.DISABLED),
        ExtensionStatus.TESTED to setOf(ExtensionStatus.ACTIVE, ExtensionStatus.FAILED, ExtensionStatus.DISABLED),
        ExtensionStatus.ACTIVE to setOf(ExtensionStatus.DISABLED, ExtensionStatus.FAILED, ExtensionStatus.ROLLED_BACK),
        ExtensionStatus.DISABLED to setOf(ExtensionStatus.ACTIVE, ExtensionStatus.TESTED),
        ExtensionStatus.FAILED to setOf(ExtensionStatus.ANALYZED, ExtensionStatus.ROLLED_BACK, ExtensionStatus.DISABLED),
        ExtensionStatus.ROLLED_BACK to setOf(ExtensionStatus.ANALYZED, ExtensionStatus.PREPARED, ExtensionStatus.TESTED)
    )

    init {
        if (seedDefaults) {
            seedVerifiedResearchCandidates().forEach { upsert(it) }
        }
    }

    private fun publishLocked() {
        _entriesFlow.value = entries.values.toList()
        _snapshotsFlow.value = snapshots.toList().reversed()
    }

    fun upsert(entry: ExtensionEntry) {
        synchronized(lock) {
            entries[entry.id] = entry
            history.add(LifecycleHistoryEvent(entry.id, null, entry.status, "Registered"))
            publishLocked()
        }
    }

    fun get(id: String): ExtensionEntry? = synchronized(lock) { entries[id] }

    fun remove(id: String): Boolean = synchronized(lock) {
        val removed = entries.remove(id) ?: return false
        history.add(LifecycleHistoryEvent(id, removed.status, ExtensionStatus.DISABLED, "Removed from library"))
        publishLocked()
        true
    }

    fun listAll(): List<ExtensionEntry> = synchronized(lock) { entries.values.toList() }

    fun replaceAll(saved: List<ExtensionEntry>) {
        if (saved.isEmpty()) return
        synchronized(lock) {
            entries.clear()
            saved.forEach { entries[it.id] = it }
            publishLocked()
        }
    }

    fun replaceSnapshots(saved: List<MarketplaceSnapshot>) {
        synchronized(lock) {
            snapshots.clear()
            snapshots.addAll(saved.sortedBy { it.timestampMs }.takeLast(12))
            publishLocked()
        }
    }

    fun history(): List<LifecycleHistoryEvent> = synchronized(lock) { history.toList().reversed() }

    fun transition(id: String, target: ExtensionStatus, reason: String): Boolean {
        synchronized(lock) {
            val current = entries[id] ?: return false
            val allowed = allowedTransitions[current.status].orEmpty()
            if (target !in allowed) return false
            entries[id] = current.copy(status = target, lastMessage = reason)
            history.add(LifecycleHistoryEvent(id, current.status, target, reason))
            publishLocked()
            return true
        }
    }

    fun saveSnapshot(label: String): MarketplaceSnapshot {
        synchronized(lock) {
            val snap = MarketplaceSnapshot(
                id = "snap-${snapshots.size + 1}-${System.currentTimeMillis()}",
                label = label,
                timestampMs = System.currentTimeMillis(),
                entries = entries.mapValues { it.value.copy() }
            )
            snapshots.add(snap)
            while (snapshots.size > 12) snapshots.removeAt(0)
            publishLocked()
            return snap
        }
    }

    fun snapshots(): List<MarketplaceSnapshot> = synchronized(lock) { snapshots.toList().reversed() }

    fun rollback(snapshotId: String): Boolean {
        synchronized(lock) {
            val snap = snapshots.firstOrNull { it.id == snapshotId } ?: return false
            entries.clear()
            snap.entries.forEach { (k, v) -> entries[k] = v.copy() }
            history.add(LifecycleHistoryEvent("system", null, ExtensionStatus.ROLLED_BACK, "Rolled back to ${snap.label}"))
            publishLocked()
            return true
        }
    }

    private fun seedVerifiedResearchCandidates(): List<ExtensionEntry> = listOf(
        ExtensionEntry(
            id = "repo-palmclaw",
            name = "ModalityDance/PalmClaw",
            kind = ExtensionKind.GITHUB_REPO,
            sourceUrl = "https://github.com/ModalityDance/PalmClaw",
            departmentIds = setOf("engineering", "rnd"),
            version = "v0.3.1",
            status = ExtensionStatus.ANALYZED,
            license = "AGPL-3.0",
            isFreeOpenSource = true,
            stars = 1199,
            description = "Real PalmClaw repo (note: aahl/palmclaw does not exist). Native Android agent loop reference; AGPL-3.0 copyleft.",
            securityReport = SecurityAuditor.audit("ModalityDance/PalmClaw", "AGPL-3.0", "On-device Kotlin agent framework with MCP and device tools"),
            lastMessage = "Verified on GitHub; studied architecture cleanly"
        ),
        ExtensionEntry(
            id = "repo-agentskills",
            name = "agentskills/agentskills",
            kind = ExtensionKind.SKILL,
            sourceUrl = "https://github.com/agentskills/agentskills",
            departmentIds = setOf("engineering", "research", "rnd"),
            version = "spec-v1",
            status = ExtensionStatus.ACTIVE,
            license = "Apache-2.0",
            isFreeOpenSource = true,
            stars = 28592,
            description = "Open SKILL.md standard used directly by ROSE's skill parser and generator.",
            securityReport = SecurityAuditor.audit("agentskills/agentskills", "Apache-2.0", "Markdown specification for progressive disclosure"),
            lastMessage = "Parser built and verified by unit tests"
        ),
        ExtensionEntry(
            id = "repo-mcp-servers",
            name = "modelcontextprotocol/servers",
            kind = ExtensionKind.MCP_SERVER,
            sourceUrl = "https://github.com/modelcontextprotocol/servers",
            departmentIds = setOf("engineering", "research"),
            version = "main",
            status = ExtensionStatus.DISCOVERED,
            license = "Mixed/Verify",
            isFreeOpenSource = true,
            stars = 93336,
            description = "Official MCP reference servers for filesystem, fetch, memory, and external tools.",
            securityReport = SecurityAuditor.audit("modelcontextprotocol/servers", "", "Reference MCP server implementations"),
            lastMessage = "Verify individual server license before enabling"
        ),
        ExtensionEntry(
            id = "repo-awesome-mcp",
            name = "punkpeye/awesome-mcp-servers",
            kind = ExtensionKind.MCP_SERVER,
            sourceUrl = "https://github.com/punkpeye/awesome-mcp-servers",
            departmentIds = setOf("research"),
            version = "main",
            status = ExtensionStatus.DISCOVERED,
            license = "MIT",
            isFreeOpenSource = true,
            stars = 99787,
            description = "Community-curated MCP server catalog for autonomous tool discovery.",
            securityReport = SecurityAuditor.audit("punkpeye/awesome-mcp-servers", "MIT", "Curated markdown directory of MCP servers"),
            lastMessage = "Ready for catalog discovery"
        ),
        ExtensionEntry(
            id = "repo-termux-api",
            name = "termux/termux-api",
            kind = ExtensionKind.PLUGIN,
            sourceUrl = "https://github.com/termux/termux-api",
            departmentIds = setOf("engineering", "automation"),
            version = "main",
            status = ExtensionStatus.PREPARED,
            license = "Verify LICENSE",
            isFreeOpenSource = true,
            stars = 4971,
            description = "Termux add-on exposing Android APIs to scripts; bridged via ROSE TermuxBridge when installed.",
            securityReport = SecurityAuditor.audit("termux/termux-api", "", "Android Termux:API companion commands"),
            lastMessage = "Bridge ready; install Termux + Termux:API on phone to activate"
        )
    )
}

data class GitHubRepoSummary(
    val fullName: String,
    val htmlUrl: String,
    val description: String,
    val stars: Int,
    val archived: Boolean,
    val license: String
)

class GitHubRepoClient(private val transport: HttpTransport) {
    suspend fun searchRepositories(query: String, limit: Int = 8): List<GitHubRepoSummary> =
        searchRepositoriesDetailed(query, limit).getOrDefault(emptyList())

    suspend fun searchRepositoriesDetailed(query: String, limit: Int = 8): Result<List<GitHubRepoSummary>> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://api.github.com/search/repositories?q=$encoded&per_page=$limit&sort=stars"
        val res = transport.get(
            url,
            mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to USER_AGENT
            )
        )
        if (res.code !in 200..299) {
            val detail = when (res.code) {
                403, 429 -> "GitHub API rate limit hit (HTTP ${res.code}) — wait a minute and retry."
                0 -> "Network error reaching GitHub API."
                else -> "GitHub API error (HTTP ${res.code})."
            }
            return Result.failure(IllegalStateException(detail))
        }
        return try {
            val items = JSONObject(res.body).optJSONArray("items") ?: JSONArray()
            val list = buildList {
                for (i in 0 until items.length()) {
                    val obj = items.getJSONObject(i)
                    val licenseObj = obj.optJSONObject("license")
                    add(
                        GitHubRepoSummary(
                            fullName = obj.optString("full_name"),
                            htmlUrl = obj.optString("html_url"),
                            description = obj.optString("description"),
                            stars = obj.optInt("stargazers_count"),
                            archived = obj.optBoolean("archived", false),
                            license = licenseObj?.optString("spdx_id").orEmpty()
                        )
                    )
                }
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Could not parse GitHub response: ${e.message}"))
        }
    }

    suspend fun fetchReadme(fullName: String): String {
        val clean = fullName.trim()
        if (!REPO_NAME_REGEX.matches(clean)) return ""
        val url = "https://api.github.com/repos/$clean/readme"
        val res = transport.get(
            url,
            mapOf(
                "Accept" to "application/vnd.github.raw+json",
                "User-Agent" to USER_AGENT
            )
        )
        return if (res.code in 200..299) res.body else ""
    }

    companion object {
        private val REPO_NAME_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
        const val USER_AGENT = "ROSE-OS-Android/9.0"
    }
}

object ExternalUrlGuard {
    private val blockedHosts = setOf("metadata.google.internal", "169.254.169.254", "0.0.0.0")
    private val privateIpv4Regex = Regex("^(10\\.|127\\.|169\\.254\\.|172\\.(1[6-9]|2\\d|3[01])\\.|192\\.168\\.|0\\.)")

    fun validateHttpsUrl(rawUrl: String, allowLocalhostHttp: Boolean = false): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return Result.failure(IllegalArgumentException("URL is empty."))
        return runCatching {
            val uri = java.net.URI(trimmed)
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase()?.trim('[', ']').orEmpty()
            if (host.isBlank()) throw IllegalArgumentException("URL is missing a valid host.")
            val isLocal = host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "::1"
            if (scheme != "https" && !(allowLocalhostHttp && scheme == "http" && isLocal)) {
                throw SecurityException("Only HTTPS endpoints are allowed for external connections.")
            }
            if (isLocal && !allowLocalhostHttp) {
                throw SecurityException("Blocked loopback network host: $host")
            }
            if (!isLocal && (host in blockedHosts || privateIpv4Regex.containsMatchIn(host) || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80:"))) {
                throw SecurityException("Blocked private or metadata network host: $host")
            }
            trimmed
        }
    }
}

data class McpToolInfo(
    val name: String,
    val description: String
)

class McpJsonRpcClient(private val transport: HttpTransport) {
    suspend fun listTools(endpointUrl: String, headers: Map<String, String> = emptyMap()): List<McpToolInfo> {
        val safeUrl = ExternalUrlGuard.validateHttpsUrl(endpointUrl).getOrElse { return emptyList() }
        val payload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "tools/list")
            .put("params", JSONObject())
            .toString()
        val res = transport.postJson(safeUrl, headers, payload)
        if (res.code !in 200..299) return emptyList()
        return try {
            val tools = JSONObject(res.body)
                .optJSONObject("result")
                ?.optJSONArray("tools")
                ?: JSONArray()
            buildList {
                for (i in 0 until tools.length()) {
                    val t = tools.getJSONObject(i)
                    add(McpToolInfo(t.optString("name"), t.optString("description")))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun callTool(
        endpointUrl: String,
        toolName: String,
        argumentsJson: JSONObject,
        headers: Map<String, String> = emptyMap()
    ): Result<String> {
        val safeUrl = ExternalUrlGuard.validateHttpsUrl(endpointUrl).getOrElse { return Result.failure(it) }
        val payload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 2)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", toolName).put("arguments", argumentsJson))
            .toString()
        val res = transport.postJson(safeUrl, headers, payload)
        return if (res.code in 200..299) {
            Result.success(res.body)
        } else {
            Result.failure(IllegalStateException("MCP HTTP ${res.code}: ${res.body.take(200)}"))
        }
    }
}
