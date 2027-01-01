package com.rose.os.core.storage

import com.rose.os.core.ai.LessonEntry
import com.rose.os.core.extensions.ExtensionEntry
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.RiskLevel
import com.rose.os.core.extensions.SecurityAuditReport
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile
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
    val extensions: List<ExtensionEntry> = emptyList()
)

/**
 * Pure JVM JSON codec for portable ROSE state export/import.
 * Explicitly excludes API keys and Android Keystore secrets so backups are safe to inspect or copy.
 */
object RoseBackupCodec {
    const val SCHEMA_VERSION = 1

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

        return root.toString(2)
    }

    fun decode(rawJson: String): Result<RoseBackupBundle> = runCatching {
        val root = JSONObject(rawJson.trim())
        val version = root.optInt("schemaVersion", -1)
        if (version != SCHEMA_VERSION) {
            throw IllegalArgumentException("Unsupported backup schemaVersion: $version (expected $SCHEMA_VERSION).")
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
        RoseBackupBundle(
            schemaVersion = version,
            exportedAtMs = root.optLong("exportedAtMs", System.currentTimeMillis()),
            memories = memories,
            learnedApps = learnedApps,
            lessons = lessons,
            users = users,
            extensions = extensions
        )
    }
}
