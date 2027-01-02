package com.rose.os.core.storage

import com.rose.os.core.ai.LessonEntry
import com.rose.os.core.evolution.PromptVariant
import com.rose.os.core.evolution.VariantStatus
import com.rose.os.core.extensions.ExtensionEntry
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.RiskLevel
import com.rose.os.core.extensions.SecurityAuditReport
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile
import com.rose.os.core.skills.CompiledSkill
import com.rose.os.core.skills.SkillSlot
import com.rose.os.core.skills.SkillStep
import com.rose.os.core.world.UiEdge
import com.rose.os.core.world.UiNode
import org.json.JSONArray
import org.json.JSONObject

data class BackupMemory(
    val category: String,
    val content: String,
    val createdAtMs: Long
)

data class BackupLearnedApp(
    val packageName: String,
    val appLabel: String,
    val knownElements: List<String>,
    val visitCount: Int,
    val lastUpdatedMs: Long
)

data class RoseBackupBundle(
    val schemaVersion: Int = RoseBackupCodec.SCHEMA_VERSION,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val memories: List<BackupMemory> = emptyList(),
    val learnedApps: List<BackupLearnedApp> = emptyList(),
    val lessons: List<LessonEntry> = emptyList(),
    val users: List<UserProfile> = emptyList(),
    val extensions: List<ExtensionEntry> = emptyList(),
    val compiledSkills: List<CompiledSkill> = emptyList(),
    val uiNodes: List<UiNode> = emptyList(),
    val uiEdges: List<UiEdge> = emptyList(),
    val promptVariants: List<PromptVariant> = emptyList()
)

/**
 * Pure JVM JSON codec for portable ROSE state export/import (v2, backward-compatible with v1).
 * Explicitly excludes API keys, Android Keystore secrets, raw episodes, eval runs, and Guest rows.
 */
object RoseBackupCodec {
    const val SCHEMA_VERSION = 2

    fun sanitizeGuestId(rawName: String): String {
        val slug = rawName.trim().lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(28)
        return "guest-${slug.ifBlank { "user" }}"
    }

    fun encode(bundle: RoseBackupBundle): String {
        val root = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("includesSecrets", false)
            .put("exportedAtMs", bundle.exportedAtMs)

        val memArr = JSONArray()
        bundle.memories.forEach { m ->
            memArr.put(
                JSONObject()
                    .put("category", m.category)
                    .put("content", m.content)
                    .put("createdAtMs", m.createdAtMs)
            )
        }
        root.put("memories", memArr)

        val appArr = JSONArray()
        bundle.learnedApps.forEach { a ->
            val elems = JSONArray()
            a.knownElements.forEach { elems.put(it) }
            appArr.put(
                JSONObject()
                    .put("packageName", a.packageName)
                    .put("appLabel", a.appLabel)
                    .put("knownElements", elems)
                    .put("visitCount", a.visitCount)
                    .put("lastUpdatedMs", a.lastUpdatedMs)
            )
        }
        root.put("learnedApps", appArr)

        val lessonArr = JSONArray()
        bundle.lessons.forEach { l ->
            lessonArr.put(
                JSONObject()
                    .put("id", l.id)
                    .put("context", l.context)
                    .put("problem", l.problem)
                    .put("improvement", l.improvement)
                    .put("createdAtMs", l.createdAtMs)
            )
        }
        root.put("lessons", lessonArr)

        val userArr = JSONArray()
        bundle.users.forEach { u ->
            val caps = JSONArray()
            u.grantedCapabilities.forEach { caps.put(it.name) }
            val sig = JSONArray()
            u.voiceSignature.forEach { sig.put(it.toDouble()) }
            userArr.put(
                JSONObject()
                    .put("id", u.id)
                    .put("displayName", u.displayName)
                    .put("role", u.role.name)
                    .put("capabilities", caps)
                    .put("voiceSignature", sig)
                    .put("communicationStyle", u.communicationStyle)
            )
        }
        root.put("users", userArr)

        val extArr = JSONArray()
        bundle.extensions.forEach { e ->
            val depts = JSONArray()
            e.departmentIds.forEach { depts.put(it) }
            val findings = JSONArray()
            e.securityReport?.findings?.forEach { findings.put(it) }
            extArr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("name", e.name)
                    .put("kind", e.kind.name)
                    .put("sourceUrl", e.sourceUrl)
                    .put("departments", depts)
                    .put("version", e.version)
                    .put("status", e.status.name)
                    .put("license", e.license)
                    .put("isFreeOpenSource", e.isFreeOpenSource)
                    .put("description", e.description)
                    .put("riskLevel", e.securityReport?.riskLevel?.name ?: RiskLevel.MEDIUM.name)
                    .put("hasPaidHint", e.securityReport?.hasPaidDependencyHint == true)
                    .put("findings", findings)
                    .put("lastMessage", e.lastMessage)
                    .put("stars", e.stars)
            )
        }
        root.put("extensions", extArr)

        val skillArr = JSONArray()
        bundle.compiledSkills.forEach { s ->
            val slots = JSONArray().apply {
                s.slots.forEach { put(JSONObject().put("name", it.name).put("hint", it.hint).put("example", it.exampleValue)) }
            }
            val steps = JSONArray().apply {
                s.steps.forEach {
                    put(
                        JSONObject()
                            .put("stepIndex", it.stepIndex)
                            .put("actionKind", it.actionKind)
                            .put("targetSelector", it.targetSelector)
                            .put("argTemplate", it.argTemplate)
                            .put("expectedFromNode", it.expectedFromNode)
                            .put("expectedToNode", it.expectedToNode)
                            .put("settleTimeoutMs", it.settleTimeoutMs)
                            .put("isSensitive", it.isSensitive)
                    )
                }
            }
            skillArr.put(
                JSONObject()
                    .put("skillId", s.skillId)
                    .put("name", s.name)
                    .put("intentPattern", s.intentPattern)
                    .put("packageName", s.packageName)
                    .put("slots", slots)
                    .put("steps", steps)
                    .put("successCount", s.successCount)
                    .put("failCount", s.failCount)
                    .put("enabled", s.enabled)
                    .put("version", s.version)
                    .put("createdAtMs", s.createdAtMs)
            )
        }
        root.put("compiledSkills", skillArr)

        val nodeArr = JSONArray()
        bundle.uiNodes.forEach { n ->
            nodeArr.put(
                JSONObject()
                    .put("nodeHash", n.nodeHash)
                    .put("packageName", n.packageName)
                    .put("activityHint", n.activityHint)
                    .put("structuralSig", n.structuralSig)
                    .put("anchorLabels", JSONArray(n.anchorLabels))
                    .put("visitCount", n.visitCount)
                    .put("lastSeenMs", n.lastSeenMs)
            )
        }
        root.put("uiNodes", nodeArr)

        val edgeArr = JSONArray()
        bundle.uiEdges.filter { !it.isSensitive }.forEach { ed ->
            edgeArr.put(
                JSONObject()
                    .put("edgeId", ed.edgeId)
                    .put("packageName", ed.packageName)
                    .put("fromNode", ed.fromNode)
                    .put("toNode", ed.toNode)
                    .put("actionKind", ed.actionKind)
                    .put("targetSelector", ed.targetSelector)
                    .put("successAlpha", ed.successAlpha)
                    .put("failBeta", ed.failBeta)
                    .put("avgLatencyMs", ed.avgLatencyMs)
                    .put("lastUsedMs", ed.lastUsedMs)
            )
        }
        root.put("uiEdges", edgeArr)

        val variantArr = JSONArray()
        bundle.promptVariants.forEach { v ->
            variantArr.put(
                JSONObject()
                    .put("variantId", v.variantId)
                    .put("parentId", v.parentId ?: JSONObject.NULL)
                    .put("agentId", v.agentId)
                    .put("instructions", v.instructions)
                    .put("temperature", v.temperature?.toDouble() ?: JSONObject.NULL)
                    .put("maxTokens", v.maxTokens ?: JSONObject.NULL)
                    .put("baseConfigSnapshotJson", v.baseConfigSnapshotJson)
                    .put("paretoActive", v.paretoActive)
                    .put("status", v.status.name)
                    .put("createdAtMs", v.createdAtMs)
            )
        }
        root.put("promptVariants", variantArr)

        return root.toString(2)
    }

    fun decode(rawJson: String): Result<RoseBackupBundle> = runCatching {
        val root = JSONObject(rawJson.trim())
        val version = root.optInt("schemaVersion", -1)
        if (version !in 1..SCHEMA_VERSION) {
            throw IllegalArgumentException("Unsupported backup schemaVersion: $version (expected 1 or $SCHEMA_VERSION).")
        }
        val memories = buildList {
            val arr = root.optJSONArray("memories") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val content = o.optString("content").trim()
                if (content.isNotBlank()) {
                    add(BackupMemory(o.optString("category", "user"), content, o.optLong("createdAtMs", 0L)))
                }
            }
        }
        val learnedApps = buildList {
            val arr = root.optJSONArray("learnedApps") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pkg = o.optString("packageName").trim()
                if (pkg.isBlank()) continue
                val elemsArr = o.optJSONArray("knownElements") ?: JSONArray()
                val elems = (0 until elemsArr.length()).mapNotNull { elemsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                add(
                    BackupLearnedApp(
                        packageName = pkg,
                        appLabel = o.optString("appLabel", pkg),
                        knownElements = elems,
                        visitCount = o.optInt("visitCount", 1).coerceAtLeast(1),
                        lastUpdatedMs = o.optLong("lastUpdatedMs", 0L)
                    )
                )
            }
        }
        val lessons = buildList {
            val arr = root.optJSONArray("lessons") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isBlank()) continue
                add(
                    LessonEntry(
                        id = id,
                        context = o.optString("context"),
                        problem = o.optString("problem"),
                        improvement = o.optString("improvement"),
                        createdAtMs = o.optLong("createdAtMs", 0L)
                    )
                )
            }
        }
        val users = buildList {
            val arr = root.optJSONArray("users") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val name = o.optString("displayName").trim()
                if (id.isBlank() || name.isBlank()) continue
                val role = runCatching { AccessLevel.valueOf(o.optString("role")) }.getOrDefault(AccessLevel.LIMITED_GUEST)
                val capsArr = o.optJSONArray("capabilities") ?: JSONArray()
                val caps = (0 until capsArr.length()).mapNotNull {
                    runCatching { RoseCapability.valueOf(capsArr.optString(it)) }.getOrNull()
                }.toSet()
                val sigArr = o.optJSONArray("voiceSignature") ?: JSONArray()
                val sig = (0 until sigArr.length()).map { sigArr.optDouble(it, 0.0).toFloat() }
                add(UserProfile(id, name, role, caps, sig, o.optString("communicationStyle", "Clear, helpful, natural")))
            }
        }
        val extensions = buildList {
            val arr = root.optJSONArray("extensions") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val name = o.optString("name").trim()
                if (id.isBlank() || name.isBlank()) continue
                val deptsArr = o.optJSONArray("departments") ?: JSONArray()
                val depts = (0 until deptsArr.length()).mapNotNull { deptsArr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
                val findArr = o.optJSONArray("findings") ?: JSONArray()
                val findings = (0 until findArr.length()).mapNotNull { findArr.optString(it).takeIf { s -> s.isNotBlank() } }
                val risk = runCatching { RiskLevel.valueOf(o.optString("riskLevel", "MEDIUM")) }.getOrDefault(RiskLevel.MEDIUM)
                add(
                    ExtensionEntry(
                        id = id,
                        name = name,
                        kind = runCatching { ExtensionKind.valueOf(o.optString("kind")) }.getOrDefault(ExtensionKind.GITHUB_REPO),
                        sourceUrl = o.optString("sourceUrl"),
                        departmentIds = depts,
                        version = o.optString("version", "latest"),
                        status = runCatching { ExtensionStatus.valueOf(o.optString("status")) }.getOrDefault(ExtensionStatus.DISCOVERED),
                        license = o.optString("license"),
                        isFreeOpenSource = o.optBoolean("isFreeOpenSource", true),
                        description = o.optString("description"),
                        securityReport = SecurityAuditReport(
                            sourceName = name,
                            riskLevel = risk,
                            hasPaidDependencyHint = o.optBoolean("hasPaidHint", false),
                            findings = findings
                        ),
                        lastMessage = o.optString("lastMessage"),
                        stars = o.optInt("stars", 0)
                    )
                )
            }
        }
        val compiledSkills = buildList {
            val arr = root.optJSONArray("compiledSkills") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("skillId").trim()
                if (id.isBlank()) continue
                val slotsArr = o.optJSONArray("slots") ?: JSONArray()
                val slots = (0 until slotsArr.length()).mapNotNull { idx ->
                    slotsArr.optJSONObject(idx)?.let { SkillSlot(it.optString("name"), it.optString("hint"), it.optString("example")) }
                }
                val stepsArr = o.optJSONArray("steps") ?: JSONArray()
                val steps = (0 until stepsArr.length()).mapNotNull { idx ->
                    stepsArr.optJSONObject(idx)?.let {
                        SkillStep(
                            stepIndex = it.optInt("stepIndex", idx),
                            actionKind = it.optString("actionKind"),
                            targetSelector = it.optString("targetSelector"),
                            argTemplate = it.optString("argTemplate"),
                            expectedFromNode = it.optString("expectedFromNode"),
                            expectedToNode = it.optString("expectedToNode"),
                            settleTimeoutMs = it.optLong("settleTimeoutMs", 900L),
                            isSensitive = it.optBoolean("isSensitive", false)
                        )
                    }
                }
                add(
                    CompiledSkill(
                        skillId = id,
                        name = o.optString("name", id),
                        intentPattern = o.optString("intentPattern"),
                        packageName = o.optString("packageName"),
                        slots = slots,
                        steps = steps,
                        successCount = o.optInt("successCount", 0),
                        failCount = o.optInt("failCount", 0),
                        enabled = o.optBoolean("enabled", true),
                        version = o.optInt("version", 1),
                        createdAtMs = o.optLong("createdAtMs", 0L)
                    )
                )
            }
        }
        val uiNodes = buildList {
            val arr = root.optJSONArray("uiNodes") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val hash = o.optString("nodeHash").trim()
                if (hash.isBlank()) continue
                val anchorsArr = o.optJSONArray("anchorLabels") ?: JSONArray()
                val anchors = (0 until anchorsArr.length()).mapNotNull { anchorsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                add(
                    UiNode(
                        nodeHash = hash,
                        packageName = o.optString("packageName"),
                        activityHint = o.optString("activityHint"),
                        structuralSig = o.optString("structuralSig"),
                        anchorLabels = anchors,
                        visitCount = o.optInt("visitCount", 1),
                        lastSeenMs = o.optLong("lastSeenMs", 0L)
                    )
                )
            }
        }
        val uiEdges = buildList {
            val arr = root.optJSONArray("uiEdges") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val eid = o.optString("edgeId").trim()
                if (eid.isBlank()) continue
                add(
                    UiEdge(
                        edgeId = eid,
                        packageName = o.optString("packageName"),
                        fromNode = o.optString("fromNode"),
                        toNode = o.optString("toNode"),
                        actionKind = o.optString("actionKind"),
                        targetSelector = o.optString("targetSelector"),
                        successAlpha = o.optDouble("successAlpha", 1.0),
                        failBeta = o.optDouble("failBeta", 1.0),
                        isSensitive = false,
                        avgLatencyMs = o.optDouble("avgLatencyMs", 0.0),
                        lastUsedMs = o.optLong("lastUsedMs", 0L)
                    )
                )
            }
        }
        val promptVariants = buildList {
            val arr = root.optJSONArray("promptVariants") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val vid = o.optString("variantId").trim()
                if (vid.isBlank()) continue
                add(
                    PromptVariant(
                        variantId = vid,
                        parentId = if (o.isNull("parentId")) null else o.optString("parentId").takeIf { it.isNotBlank() },
                        agentId = o.optString("agentId"),
                        instructions = o.optString("instructions"),
                        temperature = if (o.isNull("temperature")) null else o.optDouble("temperature").toFloat(),
                        maxTokens = if (o.isNull("maxTokens")) null else o.optInt("maxTokens"),
                        baseConfigSnapshotJson = o.optString("baseConfigSnapshotJson", "{}"),
                        paretoActive = o.optBoolean("paretoActive", false),
                        status = runCatching { VariantStatus.valueOf(o.optString("status")) }.getOrDefault(VariantStatus.CANDIDATE),
                        createdAtMs = o.optLong("createdAtMs", 0L)
                    )
                )
            }
        }
        RoseBackupBundle(
            schemaVersion = version,
            exportedAtMs = root.optLong("exportedAtMs", System.currentTimeMillis()),
            memories = memories,
            learnedApps = learnedApps,
            lessons = lessons,
            users = users,
            extensions = extensions,
            compiledSkills = compiledSkills,
            uiNodes = uiNodes,
            uiEdges = uiEdges,
            promptVariants = promptVariants
        )
    }
}
