package com.rose.os.platform.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.rose.os.core.ai.LessonEntry
import com.rose.os.core.extensions.ExtensionEntry
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.MarketplaceSnapshot
import com.rose.os.core.extensions.RiskLevel
import com.rose.os.core.extensions.SecurityAuditReport
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile
import com.rose.os.core.storage.BackupLearnedApp
import com.rose.os.core.storage.BackupMemory
import com.rose.os.core.storage.RoseBackupBundle
import org.json.JSONArray
import org.json.JSONObject

data class MemoryRecord(
    val id: Long,
    val category: String,
    val content: String,
    val createdAtMs: Long
)

data class LearnedAppStructure(
    val packageName: String,
    val appLabel: String,
    val knownElements: List<String>,
    val visitCount: Int,
    val lastUpdatedMs: Long
)

data class SecurityEventRecord(
    val id: Long,
    val eventType: String,
    val detail: String,
    val timestampMs: Long
)

data class SavedChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val agentName: String,
    val title: String,
    val body: String,
    val badge: String?,
    val planSteps: List<String>,
    val timestampMs: Long,
    val savedFiles: List<String> = emptyList(),
    val previewHtmlPath: String? = null
)

class RoseDatabaseHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                category TEXT NOT NULL,
                content TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE app_maps (
                package_name TEXT PRIMARY KEY,
                app_label TEXT NOT NULL,
                known_elements TEXT NOT NULL,
                visit_count INTEGER NOT NULL,
                last_updated INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE lessons (
                id TEXT PRIMARY KEY,
                context TEXT NOT NULL,
                problem TEXT NOT NULL,
                improvement TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE users (
                id TEXT PRIMARY KEY,
                display_name TEXT NOT NULL,
                role TEXT NOT NULL,
                capabilities TEXT NOT NULL,
                voice_sig TEXT NOT NULL,
                style TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE security_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                event_type TEXT NOT NULL,
                detail TEXT NOT NULL,
                timestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )
        createV2Tables(db)
        createV3TablesAndColumns(db)
        createV4ColumnsAndIndexes(db)
        createV5Tables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createV2Tables(db)
        }
        if (oldVersion < 3) {
            createV3TablesAndColumns(db)
        }
        if (oldVersion < 4) {
            createV4ColumnsAndIndexes(db)
        }
        if (oldVersion < 5) {
            createV5Tables(db)
        }
    }

    private fun createV2Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS extensions (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                kind TEXT NOT NULL,
                source_url TEXT NOT NULL,
                departments TEXT NOT NULL,
                version TEXT NOT NULL,
                status TEXT NOT NULL,
                license TEXT NOT NULL,
                is_free INTEGER NOT NULL,
                description TEXT NOT NULL,
                risk_level TEXT NOT NULL,
                has_paid_hint INTEGER NOT NULL,
                findings TEXT NOT NULL,
                last_message TEXT NOT NULL,
                stars INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS chat_messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                from_user INTEGER NOT NULL,
                agent_name TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                badge TEXT,
                plan_steps TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                saved_files TEXT NOT NULL DEFAULT '',
                preview_path TEXT,
                is_guest INTEGER NOT NULL DEFAULT 0,
                session_owner_id TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
    }

    private fun createV3TablesAndColumns(db: SQLiteDatabase) {
        val cols = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info(chat_messages)", null).use { c ->
            while (c.moveToNext()) cols.add(c.getString(1))
        }
        if ("saved_files" !in cols) {
            db.execSQL("ALTER TABLE chat_messages ADD COLUMN saved_files TEXT NOT NULL DEFAULT ''")
        }
        if ("preview_path" !in cols) {
            db.execSQL("ALTER TABLE chat_messages ADD COLUMN preview_path TEXT")
        }
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS marketplace_snapshots (
                id TEXT PRIMARY KEY,
                label TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                payload_json TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun createV4ColumnsAndIndexes(db: SQLiteDatabase) {
        val cols = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info(chat_messages)", null).use { c ->
            while (c.moveToNext()) cols.add(c.getString(1))
        }
        if ("is_guest" !in cols) {
            db.execSQL("ALTER TABLE chat_messages ADD COLUMN is_guest INTEGER NOT NULL DEFAULT 0")
        }
        if ("session_owner_id" !in cols) {
            db.execSQL("ALTER TABLE chat_messages ADD COLUMN session_owner_id TEXT NOT NULL DEFAULT ''")
        }
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_memories_created ON memories(created_at DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_security_events_ts ON security_events(timestamp DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_chat_guest_id ON chat_messages(is_guest, id DESC)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS provider_accounts (
                account_id TEXT PRIMARY KEY,
                display_name TEXT NOT NULL,
                type TEXT NOT NULL,
                base_url TEXT NOT NULL,
                api_key_ref TEXT NOT NULL,
                enabled INTEGER NOT NULL,
                is_free INTEGER NOT NULL,
                discovered_models TEXT NOT NULL,
                last_health TEXT NOT NULL,
                last_checked INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS agent_model_configs (
                agent_id TEXT PRIMARY KEY,
                primary_account_id TEXT,
                primary_model_id TEXT,
                fallbacks_json TEXT NOT NULL,
                system_instructions TEXT NOT NULL,
                temperature REAL,
                max_output_tokens INTEGER,
                max_history INTEGER NOT NULL,
                max_context_chars INTEGER NOT NULL,
                include_memories INTEGER NOT NULL,
                include_learned_apps INTEGER NOT NULL,
                include_skills INTEGER NOT NULL,
                connect_timeout_ms INTEGER NOT NULL,
                read_timeout_ms INTEGER NOT NULL,
                max_retries INTEGER NOT NULL,
                retry_backoff_ms INTEGER NOT NULL,
                allow_global_fallback INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS model_routing_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                task_id TEXT,
                agent_id TEXT NOT NULL,
                primary_target TEXT,
                used_target TEXT NOT NULL,
                is_fallback INTEGER NOT NULL,
                fallback_reason TEXT,
                http_code INTEGER NOT NULL,
                latency_ms INTEGER NOT NULL,
                timestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_routing_logs_ts ON model_routing_logs(timestamp DESC)")
    }

    fun addMemory(category: String, content: String): Long {
        val clean = content.trim()
        if (clean.isBlank() || com.rose.os.core.communication.SecretScrubber.looksLikeCredentialMemory(clean)) {
            return -1L
        }
        val cv = ContentValues().apply {
            put("category", category)
            put("content", clean)
            put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insert("memories", null, cv)
    }

    fun listMemories(limit: Int = 50): List<MemoryRecord> {
        val out = mutableListOf<MemoryRecord>()
        readableDatabase.rawQuery(
            "SELECT id, category, content, created_at FROM memories ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(MemoryRecord(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
            }
        }
        return out
    }

    fun searchMemories(query: String, category: String? = null, limit: Int = 10): List<MemoryRecord> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return listMemories(limit)
        val tokens = trimmed.lowercase().split(Regex("\\s+")).filter { it.length >= 2 }.take(6)
        val all = listMemories(200).filter { category == null || it.category.equals(category, true) }
        return all.map { rec ->
            val lower = rec.content.lowercase()
            val hits = tokens.count { lower.contains(it) }
            rec to hits
        }
            .filter { it.second > 0 || it.first.content.contains(trimmed, true) }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    fun upsertLearnedApp(packageName: String, appLabel: String, elements: List<String>) {
        val existing = getLearnedApp(packageName)
        val merged = ((existing?.knownElements.orEmpty()) + elements)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(60)
        val cv = ContentValues().apply {
            put("package_name", packageName)
            put("app_label", appLabel)
            put("known_elements", merged.joinToString("\n"))
            put("visit_count", (existing?.visitCount ?: 0) + 1)
            put("last_updated", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("app_maps", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getLearnedApp(packageName: String): LearnedAppStructure? {
        readableDatabase.rawQuery(
            "SELECT package_name, app_label, known_elements, visit_count, last_updated FROM app_maps WHERE package_name = ?",
            arrayOf(packageName)
        ).use { c ->
            if (!c.moveToFirst()) return null
            val elems = c.getString(2).split("\n").filter { it.isNotBlank() }
            return LearnedAppStructure(c.getString(0), c.getString(1), elems, c.getInt(3), c.getLong(4))
        }
    }

    fun listLearnedApps(): List<LearnedAppStructure> {
        val out = mutableListOf<LearnedAppStructure>()
        readableDatabase.rawQuery(
            "SELECT package_name, app_label, known_elements, visit_count, last_updated FROM app_maps ORDER BY last_updated DESC LIMIT 40",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    LearnedAppStructure(
                        c.getString(0),
                        c.getString(1),
                        c.getString(2).split("\n").filter { it.isNotBlank() },
                        c.getInt(3),
                        c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun saveLesson(lesson: LessonEntry) {
        val cv = ContentValues().apply {
            put("id", lesson.id)
            put("context", lesson.context)
            put("problem", lesson.problem)
            put("improvement", lesson.improvement)
            put("created_at", lesson.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("lessons", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listLessons(limit: Int = 30): List<LessonEntry> {
        val out = mutableListOf<LessonEntry>()
        readableDatabase.rawQuery(
            "SELECT id, context, problem, improvement, created_at FROM lessons ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(LessonEntry(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4)))
            }
        }
        return out
    }

    fun upsertUser(user: UserProfile) {
        val cv = ContentValues().apply {
            put("id", user.id)
            put("display_name", user.displayName)
            put("role", user.role.name)
            put("capabilities", user.grantedCapabilities.joinToString(",") { it.name })
            put("voice_sig", user.voiceSignature.joinToString(","))
            put("style", user.communicationStyle)
        }
        writableDatabase.insertWithOnConflict("users", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listUsers(): List<UserProfile> {
        val out = mutableListOf<UserProfile>()
        readableDatabase.rawQuery(
            "SELECT id, display_name, role, capabilities, voice_sig, style FROM users",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val role = runCatching { AccessLevel.valueOf(c.getString(2)) }.getOrDefault(AccessLevel.LIMITED_GUEST)
                val caps = c.getString(3)
                    .split(",")
                    .filter { it.isNotBlank() }
                    .mapNotNull { runCatching { RoseCapability.valueOf(it) }.getOrNull() }
                    .toSet()
                val sig = c.getString(4)
                    .split(",")
                    .filter { it.isNotBlank() }
                    .mapNotNull { it.toFloatOrNull() }
                out.add(UserProfile(c.getString(0), c.getString(1), role, caps, sig, c.getString(5)))
            }
        }
        return out
    }

    fun logSecurityEvent(type: String, detail: String) {
        val cv = ContentValues().apply {
            put("event_type", type)
            put("detail", detail)
            put("timestamp", System.currentTimeMillis())
        }
        writableDatabase.insert("security_events", null, cv)
    }

    fun listSecurityEvents(limit: Int = 30): List<SecurityEventRecord> {
        val out = mutableListOf<SecurityEventRecord>()
        readableDatabase.rawQuery(
            "SELECT id, event_type, detail, timestamp FROM security_events ORDER BY timestamp DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(SecurityEventRecord(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
            }
        }
        return out
    }

    fun saveExtensions(entries: List<ExtensionEntry>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            entries.forEach { e ->
                val cv = ContentValues().apply {
                    put("id", e.id)
                    put("name", e.name)
                    put("kind", e.kind.name)
                    put("source_url", e.sourceUrl)
                    put("departments", e.departmentIds.joinToString(","))
                    put("version", e.version)
                    put("status", e.status.name)
                    put("license", e.license)
                    put("is_free", if (e.isFreeOpenSource) 1 else 0)
                    put("description", e.description)
                    put("risk_level", e.securityReport?.riskLevel?.name ?: "MEDIUM")
                    put("has_paid_hint", if (e.securityReport?.hasPaidDependencyHint == true) 1 else 0)
                    put("findings", e.securityReport?.findings?.joinToString("\n").orEmpty())
                    put("last_message", e.lastMessage)
                    put("stars", e.stars)
                }
                db.insertWithOnConflict("extensions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun listExtensions(): List<ExtensionEntry> {
        val out = mutableListOf<ExtensionEntry>()
        readableDatabase.rawQuery(
            "SELECT id, name, kind, source_url, departments, version, status, license, is_free, description, risk_level, has_paid_hint, findings, last_message, stars FROM extensions",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val risk = runCatching { RiskLevel.valueOf(c.getString(10)) }.getOrDefault(RiskLevel.MEDIUM)
                val findings = c.getString(12).split("\n").filter { it.isNotBlank() }
                val report = SecurityAuditReport(
                    sourceName = c.getString(1),
                    riskLevel = risk,
                    hasPaidDependencyHint = c.getInt(11) == 1,
                    findings = findings
                )
                out.add(
                    ExtensionEntry(
                        id = c.getString(0),
                        name = c.getString(1),
                        kind = runCatching { ExtensionKind.valueOf(c.getString(2)) }.getOrDefault(ExtensionKind.GITHUB_REPO),
                        sourceUrl = c.getString(3),
                        departmentIds = c.getString(4).split(",").filter { it.isNotBlank() }.toSet(),
                        version = c.getString(5),
                        status = runCatching { ExtensionStatus.valueOf(c.getString(6)) }.getOrDefault(ExtensionStatus.DISCOVERED),
                        license = c.getString(7),
                        isFreeOpenSource = c.getInt(8) == 1,
                        description = c.getString(9),
                        securityReport = report,
                        lastMessage = c.getString(13),
                        stars = c.getInt(14)
                    )
                )
            }
        }
        return out
    }

    fun deleteExtension(id: String): Boolean =
        writableDatabase.delete("extensions", "id = ?", arrayOf(id)) > 0

    fun saveMarketplaceSnapshots(snapshots: List<MarketplaceSnapshot>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("marketplace_snapshots", null, null)
            snapshots.sortedByDescending { it.timestampMs }.take(12).forEach { snap ->
                val arr = JSONArray()
                snap.entries.values.forEach { e ->
                    val obj = JSONObject()
                        .put("id", e.id)
                        .put("name", e.name)
                        .put("kind", e.kind.name)
                        .put("sourceUrl", e.sourceUrl)
                        .put("departments", e.departmentIds.joinToString(","))
                        .put("version", e.version)
                        .put("status", e.status.name)
                        .put("license", e.license)
                        .put("isFree", e.isFreeOpenSource)
                        .put("description", e.description)
                        .put("riskLevel", e.securityReport?.riskLevel?.name ?: "MEDIUM")
                        .put("hasPaidHint", e.securityReport?.hasPaidDependencyHint == true)
                        .put("findings", e.securityReport?.findings?.joinToString("\n").orEmpty())
                        .put("lastMessage", e.lastMessage)
                        .put("stars", e.stars)
                    arr.put(obj)
                }
                val cv = ContentValues().apply {
                    put("id", snap.id)
                    put("label", snap.label)
                    put("timestamp", snap.timestampMs)
                    put("payload_json", arr.toString())
                }
                db.insertWithOnConflict("marketplace_snapshots", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun listMarketplaceSnapshots(): List<MarketplaceSnapshot> {
        val out = mutableListOf<MarketplaceSnapshot>()
        readableDatabase.rawQuery(
            "SELECT id, label, timestamp, payload_json FROM marketplace_snapshots ORDER BY timestamp DESC LIMIT 12",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val label = c.getString(1)
                val ts = c.getLong(2)
                val json = c.getString(3)
                val map = linkedMapOf<String, ExtensionEntry>()
                runCatching {
                    val arr = JSONArray(json)
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val entryId = obj.optString("id")
                        val name = obj.optString("name")
                        if (entryId.isBlank() || name.isBlank()) continue
                        val risk = runCatching { RiskLevel.valueOf(obj.optString("riskLevel", "MEDIUM")) }.getOrDefault(RiskLevel.MEDIUM)
                        val findings = obj.optString("findings").split("\n").filter { it.isNotBlank() }
                        map[entryId] = ExtensionEntry(
                            id = entryId,
                            name = name,
                            kind = runCatching { ExtensionKind.valueOf(obj.optString("kind")) }.getOrDefault(ExtensionKind.GITHUB_REPO),
                            sourceUrl = obj.optString("sourceUrl"),
                            departmentIds = obj.optString("departments").split(",").filter { it.isNotBlank() }.toSet(),
                            version = obj.optString("version", "latest"),
                            status = runCatching { ExtensionStatus.valueOf(obj.optString("status")) }.getOrDefault(ExtensionStatus.DISCOVERED),
                            license = obj.optString("license"),
                            isFreeOpenSource = obj.optBoolean("isFree", true),
                            description = obj.optString("description"),
                            securityReport = SecurityAuditReport(
                                sourceName = name,
                                riskLevel = risk,
                                hasPaidDependencyHint = obj.optBoolean("hasPaidHint", false),
                                findings = findings
                            ),
                            lastMessage = obj.optString("lastMessage"),
                            stars = obj.optInt("stars", 0)
                        )
                    }
                }
                out.add(MarketplaceSnapshot(id = id, label = label, timestampMs = ts, entries = map))
            }
        }
        return out
    }

    fun saveChatMessage(
        fromUser: Boolean,
        agentName: String,
        title: String,
        body: String,
        badge: String?,
        planSteps: List<String>,
        savedFiles: List<String> = emptyList(),
        previewHtmlPath: String? = null,
        isGuest: Boolean = false,
        sessionOwnerId: String = ""
    ): Long {
        val cv = ContentValues().apply {
            put("from_user", if (fromUser) 1 else 0)
            put("agent_name", agentName)
            put("title", title)
            put("body", body)
            put("badge", badge)
            put("plan_steps", planSteps.joinToString("\n"))
            put("timestamp", System.currentTimeMillis())
            put("saved_files", savedFiles.joinToString("\n"))
            put("preview_path", previewHtmlPath)
            put("is_guest", if (isGuest) 1 else 0)
            put("session_owner_id", sessionOwnerId)
        }
        return writableDatabase.insert("chat_messages", null, cv)
    }

    fun listChatMessages(limit: Int = 60, includeGuest: Boolean = false): List<SavedChatMessage> {
        val out = mutableListOf<SavedChatMessage>()
        val sql = if (includeGuest) {
            "SELECT id, from_user, agent_name, title, body, badge, plan_steps, timestamp, saved_files, preview_path FROM chat_messages ORDER BY id DESC LIMIT ?"
        } else {
            "SELECT id, from_user, agent_name, title, body, badge, plan_steps, timestamp, saved_files, preview_path FROM chat_messages WHERE is_guest = 0 ORDER BY id DESC LIMIT ?"
        }
        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                val filesRaw = if (c.isNull(8)) "" else c.getString(8)
                val preview = if (c.isNull(9)) null else c.getString(9)?.takeIf { it.isNotBlank() }
                out.add(
                    SavedChatMessage(
                        id = c.getLong(0),
                        fromUser = c.getInt(1) == 1,
                        agentName = c.getString(2),
                        title = c.getString(3),
                        body = c.getString(4),
                        badge = c.getString(5),
                        planSteps = c.getString(6).split("\n").filter { it.isNotBlank() },
                        timestampMs = c.getLong(7),
                        savedFiles = filesRaw.split("\n").filter { it.isNotBlank() },
                        previewHtmlPath = preview
                    )
                )
            }
        }
        return out.reversed()
    }

    fun deleteGuestChatMessages(): Int =
        writableDatabase.delete("chat_messages", "is_guest = 1", null)

    fun clearChatMessages() {
        writableDatabase.delete("chat_messages", null, null)
    }

    fun ownerProfile(): UserProfile? =
        listUsers().firstOrNull { it.role == AccessLevel.OWNER }

    fun deleteMemory(id: Long): Boolean =
        writableDatabase.delete("memories", "id = ?", arrayOf(id.toString())) > 0

    fun deleteLearnedApp(packageName: String): Boolean =
        writableDatabase.delete("app_maps", "package_name = ?", arrayOf(packageName)) > 0

    fun deleteUser(userId: String): Boolean {
        val target = listUsers().firstOrNull { it.id == userId } ?: return false
        if (target.role == AccessLevel.OWNER) return false
        return writableDatabase.delete("users", "id = ?", arrayOf(userId)) > 0
    }

    fun exportBackupBundle(extensions: List<ExtensionEntry>): RoseBackupBundle {
        val memories = listMemories(limit = 500).map { BackupMemory(it.category, it.content, it.createdAtMs) }
        val apps = listLearnedApps().map { BackupLearnedApp(it.packageName, it.appLabel, it.knownElements, it.visitCount, it.lastUpdatedMs) }
        val lessons = listLessons(limit = 200)
        val users = listUsers()
        val skills = runCatching { listCompiledSkills(limit = 150) }.getOrDefault(emptyList())
        val nodes = runCatching { listUiNodes(limit = 500) }.getOrDefault(emptyList())
        val edges = runCatching { listAllUiEdges(limit = 1000).filter { !it.isSensitive } }.getOrDefault(emptyList())
        val variants = runCatching { listPromptVariants(limit = 100) }.getOrDefault(emptyList())
        return RoseBackupBundle(
            exportedAtMs = System.currentTimeMillis(),
            memories = memories,
            learnedApps = apps,
            lessons = lessons,
            users = users,
            extensions = extensions,
            compiledSkills = skills,
            uiNodes = nodes,
            uiEdges = edges,
            promptVariants = variants
        )
    }

    fun importBackupBundle(bundle: RoseBackupBundle): String {
        val existingMemContents = listMemories(limit = 500).map { it.content.trim().lowercase() }.toMutableSet()
        val existingOwnerId = ownerProfile()?.id
        var addedMemories = 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            bundle.memories.forEach { m ->
                val norm = m.content.trim().lowercase()
                if (norm.isNotBlank() &&
                    !com.rose.os.core.communication.SecretScrubber.looksLikeCredentialMemory(m.content) &&
                    existingMemContents.add(norm)
                ) {
                    val cv = ContentValues().apply {
                        put("category", m.category)
                        put("content", m.content.trim())
                        put("created_at", if (m.createdAtMs > 0L) m.createdAtMs else System.currentTimeMillis())
                    }
                    db.insert("memories", null, cv)
                    addedMemories++
                }
            }
            bundle.learnedApps.forEach { a ->
                val cv = ContentValues().apply {
                    put("package_name", a.packageName)
                    put("app_label", a.appLabel)
                    put("known_elements", a.knownElements.distinct().take(60).joinToString("\n"))
                    put("visit_count", a.visitCount.coerceAtLeast(1))
                    put("last_updated", if (a.lastUpdatedMs > 0L) a.lastUpdatedMs else System.currentTimeMillis())
                }
                db.insertWithOnConflict("app_maps", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            bundle.lessons.forEach { l ->
                val cv = ContentValues().apply {
                    put("id", l.id)
                    put("context", l.context)
                    put("problem", l.problem)
                    put("improvement", l.improvement)
                    put("created_at", if (l.createdAtMs > 0L) l.createdAtMs else System.currentTimeMillis())
                }
                db.insertWithOnConflict("lessons", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            bundle.users.forEach { u ->
                val safeRole = if (u.id != existingOwnerId && u.role == AccessLevel.OWNER) {
                    AccessLevel.TRUSTED_GUEST
                } else {
                    u.role
                }
                val cv = ContentValues().apply {
                    put("id", u.id)
                    put("display_name", u.displayName)
                    put("role", safeRole.name)
                    put("capabilities", u.grantedCapabilities.joinToString(",") { it.name })
                    put("voice_sig", u.voiceSignature.joinToString(","))
                    put("style", u.communicationStyle)
                }
                db.insertWithOnConflict("users", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (bundle.extensions.isNotEmpty()) {
            saveExtensions(bundle.extensions)
        }
        bundle.compiledSkills.forEach { runCatching { upsertCompiledSkill(it) } }
        bundle.uiNodes.forEach { runCatching { upsertUiNode(it) } }
        bundle.uiEdges.filter { !it.isSensitive }.forEach { runCatching { upsertUiEdge(it) } }
        bundle.promptVariants.forEach { runCatching { upsertPromptVariant(it) } }
        return "Merged $addedMemories memories, ${bundle.learnedApps.size} app maps, ${bundle.compiledSkills.size} skills, ${bundle.uiNodes.size} UI nodes, ${bundle.promptVariants.size} variants, ${bundle.extensions.size} extensions."
    }

    fun upsertProviderAccount(acct: com.rose.os.core.ai.ProviderAccount) {
        val cv = ContentValues().apply {
            put("account_id", acct.accountId)
            put("display_name", acct.displayName)
            put("type", acct.type.name)
            put("base_url", acct.baseUrl)
            put("api_key_ref", acct.apiKeyRef.alias)
            put("enabled", if (acct.enabled) 1 else 0)
            put("is_free", if (acct.isFreeTier) 1 else 0)
            put("discovered_models", acct.discoveredModels.joinToString("\n"))
            put("last_health", acct.lastHealthStatus)
            put("last_checked", acct.lastCheckedMs)
        }
        writableDatabase.insertWithOnConflict("provider_accounts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listProviderAccounts(): List<com.rose.os.core.ai.ProviderAccount> {
        val out = mutableListOf<com.rose.os.core.ai.ProviderAccount>()
        readableDatabase.rawQuery(
            "SELECT account_id, display_name, type, base_url, api_key_ref, enabled, is_free, discovered_models, last_health, last_checked FROM provider_accounts ORDER BY account_id",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val type = runCatching { com.rose.os.core.ai.AiProviderType.valueOf(c.getString(2)) }
                    .getOrDefault(com.rose.os.core.ai.AiProviderType.OPENAI_COMPATIBLE)
                val models = c.getString(7).split("\n").filter { it.isNotBlank() }
                out.add(
                    com.rose.os.core.ai.ProviderAccount(
                        accountId = c.getString(0),
                        displayName = c.getString(1),
                        type = type,
                        baseUrl = c.getString(3),
                        apiKeyRef = com.rose.os.core.ai.VaultKeyRef(c.getString(4)),
                        enabled = c.getInt(5) == 1,
                        isFreeTier = c.getInt(6) == 1,
                        discoveredModels = models,
                        lastHealthStatus = c.getString(8),
                        lastCheckedMs = c.getLong(9)
                    )
                )
            }
        }
        return out
    }

    fun upsertAgentModelConfig(cfg: com.rose.os.core.ai.AgentModelConfig) {
        val fbArr = JSONArray()
        cfg.fallbackTargets.forEach { t ->
            fbArr.put(JSONObject().put("accountId", t.accountId).put("modelId", t.modelId))
        }
        val cv = ContentValues().apply {
            put("agent_id", cfg.agentId)
            put("primary_account_id", cfg.primaryTarget?.accountId)
            put("primary_model_id", cfg.primaryTarget?.modelId)
            put("fallbacks_json", fbArr.toString())
            put("system_instructions", cfg.systemInstructions)
            if (cfg.temperature != null) put("temperature", cfg.temperature.toDouble()) else putNull("temperature")
            if (cfg.maxOutputTokens != null) put("max_output_tokens", cfg.maxOutputTokens) else putNull("max_output_tokens")
            put("max_history", cfg.contextPolicy.maxHistoryMessages)
            put("max_context_chars", cfg.contextPolicy.maxContextChars)
            put("include_memories", if (cfg.contextPolicy.includeMemories) 1 else 0)
            put("include_learned_apps", if (cfg.contextPolicy.includeLearnedApps) 1 else 0)
            put("include_skills", if (cfg.contextPolicy.includeActiveSkills) 1 else 0)
            put("connect_timeout_ms", cfg.timeoutPolicy.connectTimeoutMs)
            put("read_timeout_ms", cfg.timeoutPolicy.readTimeoutMs)
            put("max_retries", cfg.timeoutPolicy.maxRetries)
            put("retry_backoff_ms", cfg.timeoutPolicy.retryBackoffMs)
            put("allow_global_fallback", if (cfg.allowGlobalFallback) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("agent_model_configs", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listAgentModelConfigs(): List<com.rose.os.core.ai.AgentModelConfig> {
        val out = mutableListOf<com.rose.os.core.ai.AgentModelConfig>()
        readableDatabase.rawQuery(
            """
            SELECT agent_id, primary_account_id, primary_model_id, fallbacks_json, system_instructions,
                   temperature, max_output_tokens, max_history, max_context_chars, include_memories,
                   include_learned_apps, include_skills, connect_timeout_ms, read_timeout_ms,
                   max_retries, retry_backoff_ms, allow_global_fallback
            FROM agent_model_configs
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val agentId = c.getString(0)
                val pAcct = if (c.isNull(1)) null else c.getString(1)?.takeIf { it.isNotBlank() }
                val pModel = if (c.isNull(2)) null else c.getString(2)?.takeIf { it.isNotBlank() }
                val primary = if (pAcct != null && pModel != null) com.rose.os.core.ai.ModelTarget(pAcct, pModel) else null
                val fallbacks = mutableListOf<com.rose.os.core.ai.ModelTarget>()
                runCatching {
                    val arr = JSONArray(c.getString(3))
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val a = obj.optString("accountId")
                        val m = obj.optString("modelId")
                        if (a.isNotBlank() && m.isNotBlank()) {
                            fallbacks.add(com.rose.os.core.ai.ModelTarget(a, m))
                        }
                    }
                }
                val defaults = com.rose.os.core.ai.ModelRegistry.defaultSpecialists()
                    .firstOrNull { it.agentId == agentId }?.defaults
                out.add(
                    com.rose.os.core.ai.AgentModelConfig(
                        agentId = agentId,
                        primaryTarget = primary,
                        fallbackTargets = fallbacks,
                        systemInstructions = c.getString(4),
                        temperature = if (c.isNull(5)) null else c.getDouble(5).toFloat(),
                        maxOutputTokens = if (c.isNull(6)) null else c.getInt(6),
                        contextPolicy = com.rose.os.core.ai.ContextPolicy(
                            maxHistoryMessages = c.getInt(7),
                            maxContextChars = c.getInt(8),
                            includeMemories = c.getInt(9) == 1,
                            includeLearnedApps = c.getInt(10) == 1,
                            includeActiveSkills = c.getInt(11) == 1
                        ),
                        timeoutPolicy = com.rose.os.core.ai.TimeoutPolicy(
                            connectTimeoutMs = c.getInt(12),
                            readTimeoutMs = c.getInt(13),
                            maxRetries = c.getInt(14),
                            retryBackoffMs = c.getLong(15)
                        ),
                        requiredCapabilities = defaults?.requiredCapabilities ?: setOf(com.rose.os.core.ai.ModelCapability.TEXT),
                        allowGlobalFallback = c.getInt(16) == 1
                    )
                )
            }
        }
        return out
    }

    fun deleteAgentModelConfig(agentId: String): Boolean =
        writableDatabase.delete("agent_model_configs", "agent_id = ?", arrayOf(agentId)) > 0

    fun recordModelRoutingLog(ev: com.rose.os.core.ai.ModelRoutingEvent) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("task_id", ev.taskId)
            put("agent_id", ev.agentId)
            put("primary_target", ev.primaryTarget)
            put("used_target", ev.usedTarget)
            put("is_fallback", if (ev.isFallback) 1 else 0)
            put("fallback_reason", ev.fallbackReason)
            put("http_code", ev.httpCode)
            put("latency_ms", ev.latencyMs)
            put("timestamp", ev.timestampMs)
        }
        db.insert("model_routing_logs", null, cv)
        // Keep bounded at 500 newest rows to protect phone storage
        db.execSQL("DELETE FROM model_routing_logs WHERE id NOT IN (SELECT id FROM model_routing_logs ORDER BY id DESC LIMIT 500)")
    }

    fun listModelRoutingLogs(limit: Int = 100): List<com.rose.os.core.ai.ModelRoutingEvent> {
        val out = mutableListOf<com.rose.os.core.ai.ModelRoutingEvent>()
        readableDatabase.rawQuery(
            """
            SELECT id, task_id, agent_id, primary_target, used_target, is_fallback, fallback_reason, http_code, latency_ms, timestamp
            FROM model_routing_logs ORDER BY timestamp DESC LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.rose.os.core.ai.ModelRoutingEvent(
                        id = c.getLong(0),
                        taskId = if (c.isNull(1)) null else c.getString(1),
                        agentId = c.getString(2),
                        primaryTarget = if (c.isNull(3)) null else c.getString(3),
                        usedTarget = c.getString(4),
                        isFallback = c.getInt(5) == 1,
                        fallbackReason = if (c.isNull(6)) null else c.getString(6),
                        httpCode = c.getInt(7),
                        latencyMs = c.getLong(8),
                        timestampMs = c.getLong(9)
                    )
                )
            }
        }
        return out
    }

    fun pruneOldLogs(maxSecurityRows: Int = 200) {
        writableDatabase.execSQL(
            "DELETE FROM security_events WHERE id NOT IN (SELECT id FROM security_events ORDER BY id DESC LIMIT ?)",
            arrayOf(maxSecurityRows)
        )
    }

    private fun createV5Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ui_nodes (
                node_hash TEXT PRIMARY KEY,
                package_name TEXT NOT NULL,
                activity_hint TEXT NOT NULL DEFAULT '',
                structural_sig TEXT NOT NULL,
                anchor_labels_json TEXT NOT NULL DEFAULT '[]',
                visit_count INTEGER NOT NULL DEFAULT 1,
                last_seen_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ui_nodes_pkg ON ui_nodes(package_name)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ui_edges (
                edge_id TEXT PRIMARY KEY,
                package_name TEXT NOT NULL,
                from_node TEXT NOT NULL,
                to_node TEXT NOT NULL,
                action_kind TEXT NOT NULL,
                target_selector TEXT NOT NULL,
                success_alpha REAL NOT NULL DEFAULT 1.0,
                fail_beta REAL NOT NULL DEFAULT 1.0,
                is_sensitive INTEGER NOT NULL DEFAULT 0,
                avg_latency_ms REAL NOT NULL DEFAULT 0.0,
                last_used_ms INTEGER NOT NULL,
                UNIQUE(from_node, action_kind, target_selector, to_node)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ui_edges_pkg_from ON ui_edges(package_name, from_node)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS compiled_skills (
                skill_id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                intent_pattern TEXT NOT NULL,
                slots_json TEXT NOT NULL DEFAULT '[]',
                steps_json TEXT NOT NULL DEFAULT '[]',
                preconditions_json TEXT NOT NULL DEFAULT '[]',
                postconditions_json TEXT NOT NULL DEFAULT '[]',
                origin_episode_ids TEXT NOT NULL DEFAULT '[]',
                success_count INTEGER NOT NULL DEFAULT 0,
                fail_count INTEGER NOT NULL DEFAULT 0,
                enabled INTEGER NOT NULL DEFAULT 1,
                version INTEGER NOT NULL DEFAULT 1,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS episodes (
                episode_id TEXT PRIMARY KEY,
                task_id TEXT NOT NULL,
                goal_text TEXT NOT NULL,
                task_class TEXT NOT NULL,
                route_mode TEXT NOT NULL,
                skill_id TEXT,
                prompt_variant_id TEXT,
                agent_model_map_json TEXT NOT NULL DEFAULT '{}',
                outcome_status TEXT NOT NULL,
                error_class TEXT NOT NULL DEFAULT 'NONE',
                error_detail TEXT NOT NULL DEFAULT '',
                verifier_checks_json TEXT NOT NULL DEFAULT '[]',
                repaired_from_sys1 INTEGER NOT NULL DEFAULT 0,
                predicted_conf REAL NOT NULL DEFAULT 0.5,
                verified_score REAL NOT NULL DEFAULT 0.0,
                tokens_est INTEGER NOT NULL DEFAULT 0,
                latency_ms INTEGER NOT NULL DEFAULT 0,
                is_guest INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_episodes_class_time ON episodes(task_class, created_at_ms)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS tool_reliability (
                key TEXT PRIMARY KEY,
                sample_count INTEGER NOT NULL DEFAULT 0,
                alpha REAL NOT NULL DEFAULT 1.0,
                beta REAL NOT NULL DEFAULT 1.0,
                avg_latency_ms REAL NOT NULL DEFAULT 0.0,
                avg_tokens_est REAL NOT NULL DEFAULT 0.0,
                last_updated_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS eval_cases (
                case_id TEXT PRIMARY KEY,
                category TEXT NOT NULL,
                prompt TEXT NOT NULL,
                fixture_json TEXT NOT NULL DEFAULT '{}',
                expected_checks_json TEXT NOT NULL DEFAULT '[]',
                eval_tier TEXT NOT NULL DEFAULT 'DETERMINISTIC',
                is_frozen INTEGER NOT NULL DEFAULT 1,
                source_episode_id TEXT,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS eval_runs (
                run_id TEXT PRIMARY KEY,
                variant_id TEXT NOT NULL,
                agent_id TEXT NOT NULL,
                eval_tier TEXT NOT NULL DEFAULT 'DETERMINISTIC',
                pass_rate REAL NOT NULL DEFAULT 0.0,
                avg_tokens REAL NOT NULL DEFAULT 0.0,
                avg_latency_ms REAL NOT NULL DEFAULT 0.0,
                prompt_chars INTEGER NOT NULL DEFAULT 0,
                judge_mode TEXT NOT NULL DEFAULT 'DETERMINISTIC',
                judge_model_id TEXT NOT NULL DEFAULT '',
                details_json TEXT NOT NULL DEFAULT '{}',
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS prompt_variants (
                variant_id TEXT PRIMARY KEY,
                parent_id TEXT,
                agent_id TEXT NOT NULL,
                instructions TEXT NOT NULL,
                temperature REAL,
                max_tokens INTEGER,
                fallback_targets_json TEXT NOT NULL DEFAULT '[]',
                context_policy_json TEXT NOT NULL DEFAULT '{}',
                timeout_policy_json TEXT NOT NULL DEFAULT '{}',
                base_config_snapshot_json TEXT NOT NULL DEFAULT '{}',
                pareto_active INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'CANDIDATE',
                eval_run_id TEXT,
                promoted_at_ms INTEGER,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS dream_insights (
                insight_id TEXT PRIMARY KEY,
                kind TEXT NOT NULL,
                hypothesis TEXT NOT NULL,
                evidence_count INTEGER NOT NULL DEFAULT 1,
                status TEXT NOT NULL DEFAULT 'OPEN',
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS evolution_proposals (
                proposal_id TEXT PRIMARY KEY,
                tier INTEGER NOT NULL,
                title TEXT NOT NULL,
                rationale TEXT NOT NULL,
                target_ref TEXT NOT NULL DEFAULT '',
                branch_name TEXT,
                pr_number INTEGER,
                pr_url TEXT,
                head_sha TEXT,
                ci_status TEXT NOT NULL DEFAULT 'NONE',
                diff_summary TEXT NOT NULL DEFAULT '',
                score_delta_json TEXT NOT NULL DEFAULT '{}',
                status TEXT NOT NULL DEFAULT 'PENDING',
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    fun recordEpisode(raw: com.rose.os.core.memory.EpisodeRecord) {
        val ep = raw.sanitized()
        val cv = ContentValues().apply {
            put("episode_id", ep.episodeId)
            put("task_id", ep.taskId)
            put("goal_text", ep.goalText)
            put("task_class", ep.taskClass.name)
            put("route_mode", ep.routeMode.name)
            put("skill_id", ep.skillId)
            put("prompt_variant_id", ep.promptVariantId)
            put("agent_model_map_json", ep.agentModelMapJson)
            put("outcome_status", ep.outcomeStatus)
            put("error_class", ep.errorClass.name)
            put("error_detail", ep.errorDetail)
            put("verifier_checks_json", ep.verifierChecksJson)
            put("repaired_from_sys1", if (ep.repairedFromSys1) 1 else 0)
            put("predicted_conf", ep.predictedConf.toDouble())
            put("verified_score", ep.verifiedScore.toDouble())
            put("tokens_est", ep.tokensEst)
            put("latency_ms", ep.latencyMs)
            put("is_guest", if (ep.isGuest) 1 else 0)
            put("created_at_ms", ep.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("episodes", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listEpisodes(limit: Int = 200, includeGuest: Boolean = false): List<com.rose.os.core.memory.EpisodeRecord> {
        val out = mutableListOf<com.rose.os.core.memory.EpisodeRecord>()
        val sql = if (includeGuest) {
            "SELECT episode_id,task_id,goal_text,task_class,route_mode,skill_id,prompt_variant_id,agent_model_map_json,outcome_status,error_class,error_detail,verifier_checks_json,repaired_from_sys1,predicted_conf,verified_score,tokens_est,latency_ms,is_guest,created_at_ms FROM episodes ORDER BY created_at_ms DESC LIMIT ?"
        } else {
            "SELECT episode_id,task_id,goal_text,task_class,route_mode,skill_id,prompt_variant_id,agent_model_map_json,outcome_status,error_class,error_detail,verifier_checks_json,repaired_from_sys1,predicted_conf,verified_score,tokens_est,latency_ms,is_guest,created_at_ms FROM episodes WHERE is_guest = 0 ORDER BY created_at_ms DESC LIMIT ?"
        }
        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.rose.os.core.memory.EpisodeRecord(
                        episodeId = c.getString(0),
                        taskId = c.getString(1),
                        goalText = c.getString(2),
                        taskClass = runCatching { com.rose.os.core.memory.TaskClass.valueOf(c.getString(3)) }.getOrDefault(com.rose.os.core.memory.TaskClass.GENERAL_CHAT),
                        routeMode = runCatching { com.rose.os.core.memory.RouteMode.valueOf(c.getString(4)) }.getOrDefault(com.rose.os.core.memory.RouteMode.SYS2_SIMPLE),
                        skillId = if (c.isNull(5)) null else c.getString(5),
                        promptVariantId = if (c.isNull(6)) null else c.getString(6),
                        agentModelMapJson = c.getString(7),
                        outcomeStatus = c.getString(8),
                        errorClass = runCatching { com.rose.os.core.memory.ErrorClass.valueOf(c.getString(9)) }.getOrDefault(com.rose.os.core.memory.ErrorClass.NONE),
                        errorDetail = c.getString(10),
                        verifierChecksJson = c.getString(11),
                        repairedFromSys1 = c.getInt(12) == 1,
                        predictedConf = c.getDouble(13).toFloat(),
                        verifiedScore = c.getDouble(14).toFloat(),
                        tokensEst = c.getInt(15),
                        latencyMs = c.getLong(16),
                        isGuest = c.getInt(17) == 1,
                        createdAtMs = c.getLong(18)
                    )
                )
            }
        }
        return out
    }

    fun deleteGuestEpisodes(): Int = writableDatabase.delete("episodes", "is_guest = 1", null)

    fun getToolReliability(key: String): com.rose.os.core.memory.ToolReliabilityStats? {
        readableDatabase.rawQuery(
            "SELECT key,sample_count,alpha,beta,avg_latency_ms,avg_tokens_est,last_updated_ms FROM tool_reliability WHERE key = ?",
            arrayOf(key)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return com.rose.os.core.memory.ToolReliabilityStats(
                key = c.getString(0),
                sampleCount = c.getInt(1),
                alpha = c.getDouble(2),
                beta = c.getDouble(3),
                avgLatencyMs = c.getDouble(4),
                avgTokensEst = c.getDouble(5),
                lastUpdatedMs = c.getLong(6)
            )
        }
    }

    fun updateToolReliability(key: String, success: Boolean, latencyMs: Long, tokensEst: Int) {
        val prev = getToolReliability(key) ?: com.rose.os.core.memory.ToolReliabilityStats(
            key = key, sampleCount = 0, alpha = 1.0, beta = 1.0, avgLatencyMs = 0.0, avgTokensEst = 0.0
        )
        val nextN = prev.sampleCount + 1
        val nextLat = ((prev.avgLatencyMs * prev.sampleCount) + latencyMs.coerceAtLeast(0L)) / nextN
        val nextTok = ((prev.avgTokensEst * prev.sampleCount) + tokensEst.coerceAtLeast(0)) / nextN
        val cv = ContentValues().apply {
            put("key", key)
            put("sample_count", nextN)
            put("alpha", prev.alpha + if (success) 1.0 else 0.0)
            put("beta", prev.beta + if (success) 0.0 else 1.0)
            put("avg_latency_ms", nextLat)
            put("avg_tokens_est", nextTok)
            put("last_updated_ms", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("tool_reliability", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listToolReliability(limit: Int = 200): List<com.rose.os.core.memory.ToolReliabilityStats> {
        val out = mutableListOf<com.rose.os.core.memory.ToolReliabilityStats>()
        readableDatabase.rawQuery(
            "SELECT key,sample_count,alpha,beta,avg_latency_ms,avg_tokens_est,last_updated_ms FROM tool_reliability ORDER BY sample_count DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.rose.os.core.memory.ToolReliabilityStats(
                        key = c.getString(0),
                        sampleCount = c.getInt(1),
                        alpha = c.getDouble(2),
                        beta = c.getDouble(3),
                        avgLatencyMs = c.getDouble(4),
                        avgTokensEst = c.getDouble(5),
                        lastUpdatedMs = c.getLong(6)
                    )
                )
            }
        }
        return out
    }

    fun pruneV5Tables() {
        val db = writableDatabase
        db.execSQL("DELETE FROM ui_nodes WHERE node_hash NOT IN (SELECT node_hash FROM ui_nodes ORDER BY last_seen_ms DESC LIMIT 500)")
        db.execSQL("DELETE FROM ui_edges WHERE edge_id NOT IN (SELECT edge_id FROM ui_edges ORDER BY last_used_ms DESC LIMIT 1500)")
        db.execSQL("DELETE FROM compiled_skills WHERE skill_id NOT IN (SELECT skill_id FROM compiled_skills ORDER BY created_at_ms DESC LIMIT 150)")
        db.execSQL("DELETE FROM episodes WHERE episode_id NOT IN (SELECT episode_id FROM episodes ORDER BY created_at_ms DESC LIMIT 1000)")
        db.execSQL("DELETE FROM tool_reliability WHERE key NOT IN (SELECT key FROM tool_reliability ORDER BY last_updated_ms DESC LIMIT 500)")
        db.execSQL("DELETE FROM eval_cases WHERE case_id NOT IN (SELECT case_id FROM eval_cases ORDER BY is_frozen DESC, created_at_ms DESC LIMIT 200)")
        db.execSQL("DELETE FROM eval_runs WHERE run_id NOT IN (SELECT run_id FROM eval_runs ORDER BY created_at_ms DESC LIMIT 300)")
        db.execSQL("DELETE FROM prompt_variants WHERE variant_id NOT IN (SELECT variant_id FROM prompt_variants ORDER BY pareto_active DESC, created_at_ms DESC LIMIT 200)")
        db.execSQL("DELETE FROM dream_insights WHERE insight_id NOT IN (SELECT insight_id FROM dream_insights ORDER BY created_at_ms DESC LIMIT 200)")
        db.execSQL("DELETE FROM evolution_proposals WHERE proposal_id NOT IN (SELECT proposal_id FROM evolution_proposals ORDER BY created_at_ms DESC LIMIT 200)")
    }

    fun upsertUiNode(node: com.rose.os.core.world.UiNode) {
        val arr = JSONArray()
        node.anchorLabels.forEach { arr.put(it) }
        val cv = ContentValues().apply {
            put("node_hash", node.nodeHash)
            put("package_name", node.packageName)
            put("activity_hint", node.activityHint)
            put("structural_sig", node.structuralSig)
            put("anchor_labels_json", arr.toString())
            put("visit_count", node.visitCount)
            put("last_seen_ms", node.lastSeenMs)
        }
        writableDatabase.insertWithOnConflict("ui_nodes", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getUiNode(nodeHash: String): com.rose.os.core.world.UiNode? {
        readableDatabase.rawQuery(
            "SELECT node_hash,package_name,activity_hint,structural_sig,anchor_labels_json,visit_count,last_seen_ms FROM ui_nodes WHERE node_hash = ?",
            arrayOf(nodeHash)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return com.rose.os.core.world.UiNode(
                nodeHash = c.getString(0),
                packageName = c.getString(1),
                activityHint = c.getString(2),
                structuralSig = c.getString(3),
                anchorLabels = jsonToStringList(c.getString(4)),
                visitCount = c.getInt(5),
                lastSeenMs = c.getLong(6)
            )
        }
    }

    fun listUiNodes(packageName: String? = null, limit: Int = 200): List<com.rose.os.core.world.UiNode> {
        val out = mutableListOf<com.rose.os.core.world.UiNode>()
        val (sql, args) = if (packageName.isNullOrBlank()) {
            "SELECT node_hash,package_name,activity_hint,structural_sig,anchor_labels_json,visit_count,last_seen_ms FROM ui_nodes ORDER BY last_seen_ms DESC LIMIT ?" to arrayOf(limit.toString())
        } else {
            "SELECT node_hash,package_name,activity_hint,structural_sig,anchor_labels_json,visit_count,last_seen_ms FROM ui_nodes WHERE package_name = ? ORDER BY last_seen_ms DESC LIMIT ?" to arrayOf(packageName, limit.toString())
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.rose.os.core.world.UiNode(
                        nodeHash = c.getString(0),
                        packageName = c.getString(1),
                        activityHint = c.getString(2),
                        structuralSig = c.getString(3),
                        anchorLabels = jsonToStringList(c.getString(4)),
                        visitCount = c.getInt(5),
                        lastSeenMs = c.getLong(6)
                    )
                )
            }
        }
        return out
    }

    fun upsertUiEdge(edge: com.rose.os.core.world.UiEdge) {
        val cv = ContentValues().apply {
            put("edge_id", edge.edgeId)
            put("package_name", edge.packageName)
            put("from_node", edge.fromNode)
            put("to_node", edge.toNode)
            put("action_kind", edge.actionKind)
            put("target_selector", edge.targetSelector)
            put("success_alpha", edge.successAlpha)
            put("fail_beta", edge.failBeta)
            put("is_sensitive", if (edge.isSensitive) 1 else 0)
            put("avg_latency_ms", edge.avgLatencyMs)
            put("last_used_ms", edge.lastUsedMs)
        }
        writableDatabase.insertWithOnConflict("ui_edges", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getUiEdge(edgeId: String): com.rose.os.core.world.UiEdge? {
        readableDatabase.rawQuery(
            "SELECT edge_id,package_name,from_node,to_node,action_kind,target_selector,success_alpha,fail_beta,is_sensitive,avg_latency_ms,last_used_ms FROM ui_edges WHERE edge_id = ?",
            arrayOf(edgeId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return com.rose.os.core.world.UiEdge(
                edgeId = c.getString(0),
                packageName = c.getString(1),
                fromNode = c.getString(2),
                toNode = c.getString(3),
                actionKind = c.getString(4),
                targetSelector = c.getString(5),
                successAlpha = c.getDouble(6),
                failBeta = c.getDouble(7),
                isSensitive = c.getInt(8) == 1,
                avgLatencyMs = c.getDouble(9),
                lastUsedMs = c.getLong(10)
            )
        }
    }

    fun listUiEdges(packageName: String, fromNode: String? = null, limit: Int = 400): List<com.rose.os.core.world.UiEdge> {
        val out = mutableListOf<com.rose.os.core.world.UiEdge>()
        val (sql, args) = if (fromNode.isNullOrBlank()) {
            "SELECT edge_id,package_name,from_node,to_node,action_kind,target_selector,success_alpha,fail_beta,is_sensitive,avg_latency_ms,last_used_ms FROM ui_edges WHERE package_name = ? ORDER BY last_used_ms DESC LIMIT ?" to arrayOf(packageName, limit.toString())
        } else {
            "SELECT edge_id,package_name,from_node,to_node,action_kind,target_selector,success_alpha,fail_beta,is_sensitive,avg_latency_ms,last_used_ms FROM ui_edges WHERE package_name = ? AND from_node = ? ORDER BY last_used_ms DESC LIMIT ?" to arrayOf(packageName, fromNode, limit.toString())
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.rose.os.core.world.UiEdge(
                        edgeId = c.getString(0),
                        packageName = c.getString(1),
                        fromNode = c.getString(2),
                        toNode = c.getString(3),
                        actionKind = c.getString(4),
                        targetSelector = c.getString(5),
                        successAlpha = c.getDouble(6),
                        failBeta = c.getDouble(7),
                        isSensitive = c.getInt(8) == 1,
                        avgLatencyMs = c.getDouble(9),
                        lastUsedMs = c.getLong(10)
                    )
                )
            }
        }
        return out
    }

    fun listAllUiEdges(limit: Int = 400): List<com.rose.os.core.world.UiEdge> {
        val out = mutableListOf<com.rose.os.core.world.UiEdge>()
        readableDatabase.rawQuery(
            "SELECT edge_id,package_name,from_node,to_node,action_kind,target_selector,success_alpha,fail_beta,is_sensitive,avg_latency_ms,last_used_ms FROM ui_edges ORDER BY last_used_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.rose.os.core.world.UiEdge(
                        edgeId = c.getString(0),
                        packageName = c.getString(1),
                        fromNode = c.getString(2),
                        toNode = c.getString(3),
                        actionKind = c.getString(4),
                        targetSelector = c.getString(5),
                        successAlpha = c.getDouble(6),
                        failBeta = c.getDouble(7),
                        isSensitive = c.getInt(8) == 1,
                        avgLatencyMs = c.getDouble(9),
                        lastUsedMs = c.getLong(10)
                    )
                )
            }
        }
        return out
    }

    fun deletePackageGraph(packageName: String): Int {
        val n = writableDatabase.delete("ui_nodes", "package_name = ?", arrayOf(packageName))
        val e = writableDatabase.delete("ui_edges", "package_name = ?", arrayOf(packageName))
        return n + e
    }

    fun upsertCompiledSkill(skill: com.rose.os.core.skills.CompiledSkill) {
        val slotsArr = JSONArray().apply {
            skill.slots.forEach {
                put(JSONObject().put("name", it.name).put("hint", it.hint).put("example", it.exampleValue))
            }
        }
        val stepsArr = JSONArray().apply {
            skill.steps.forEach {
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
        val preArr = JSONArray().apply {
            if (skill.packageName.isNotBlank() && skill.preconditions.none { it.startsWith("pkg:") }) {
                put("pkg:${skill.packageName}")
            }
            skill.preconditions.forEach { put(it) }
        }
        val cv = ContentValues().apply {
            put("skill_id", skill.skillId)
            put("name", skill.name)
            put("intent_pattern", skill.intentPattern)
            put("slots_json", slotsArr.toString())
            put("steps_json", stepsArr.toString())
            put("preconditions_json", preArr.toString())
            put("postconditions_json", JSONArray(skill.postconditions).toString())
            put("origin_episode_ids", JSONArray(skill.originEpisodeIds).toString())
            put("success_count", skill.successCount)
            put("fail_count", skill.failCount)
            put("enabled", if (skill.enabled) 1 else 0)
            put("version", skill.version)
            put("created_at_ms", skill.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("compiled_skills", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getCompiledSkill(skillId: String): com.rose.os.core.skills.CompiledSkill? {
        readableDatabase.rawQuery(
            "SELECT skill_id,name,intent_pattern,slots_json,steps_json,preconditions_json,postconditions_json,origin_episode_ids,success_count,fail_count,enabled,version,created_at_ms FROM compiled_skills WHERE skill_id = ?",
            arrayOf(skillId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return parseCompiledSkillRow(c)
        }
    }

    fun listCompiledSkills(enabledOnly: Boolean = false, limit: Int = 150): List<com.rose.os.core.skills.CompiledSkill> {
        val out = mutableListOf<com.rose.os.core.skills.CompiledSkill>()
        val sql = if (enabledOnly) {
            "SELECT skill_id,name,intent_pattern,slots_json,steps_json,preconditions_json,postconditions_json,origin_episode_ids,success_count,fail_count,enabled,version,created_at_ms FROM compiled_skills WHERE enabled = 1 ORDER BY created_at_ms DESC LIMIT ?"
        } else {
            "SELECT skill_id,name,intent_pattern,slots_json,steps_json,preconditions_json,postconditions_json,origin_episode_ids,success_count,fail_count,enabled,version,created_at_ms FROM compiled_skills ORDER BY created_at_ms DESC LIMIT ?"
        }
        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) out.add(parseCompiledSkillRow(c))
        }
        return out
    }

    fun deleteCompiledSkill(skillId: String): Boolean =
        writableDatabase.delete("compiled_skills", "skill_id = ?", arrayOf(skillId)) > 0

    fun updateCompiledSkillOutcome(skillId: String, succeeded: Boolean) {
        val cur = getCompiledSkill(skillId) ?: return
        upsertCompiledSkill(
            cur.copy(
                successCount = cur.successCount + if (succeeded) 1 else 0,
                failCount = cur.failCount + if (succeeded) 0 else 1
            )
        )
    }

    private fun parseCompiledSkillRow(c: android.database.Cursor): com.rose.os.core.skills.CompiledSkill {
        val pre = jsonToStringList(c.getString(5))
        val pkg = pre.firstOrNull { it.startsWith("pkg:") }?.removePrefix("pkg:").orEmpty()
        val slots = mutableListOf<com.rose.os.core.skills.SkillSlot>()
        runCatching {
            val arr = JSONArray(c.getString(3))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                slots.add(com.rose.os.core.skills.SkillSlot(o.optString("name"), o.optString("hint"), o.optString("example")))
            }
        }
        val steps = mutableListOf<com.rose.os.core.skills.SkillStep>()
        runCatching {
            val arr = JSONArray(c.getString(4))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                steps.add(
                    com.rose.os.core.skills.SkillStep(
                        stepIndex = o.optInt("stepIndex", i),
                        actionKind = o.optString("actionKind"),
                        targetSelector = o.optString("targetSelector"),
                        argTemplate = o.optString("argTemplate"),
                        expectedFromNode = o.optString("expectedFromNode"),
                        expectedToNode = o.optString("expectedToNode"),
                        settleTimeoutMs = o.optLong("settleTimeoutMs", 900L),
                        isSensitive = o.optBoolean("isSensitive", false)
                    )
                )
            }
        }
        return com.rose.os.core.skills.CompiledSkill(
            skillId = c.getString(0),
            name = c.getString(1),
            intentPattern = c.getString(2),
            packageName = pkg,
            slots = slots,
            steps = steps,
            preconditions = pre,
            postconditions = jsonToStringList(c.getString(6)),
            originEpisodeIds = jsonToStringList(c.getString(7)),
            successCount = c.getInt(8),
            failCount = c.getInt(9),
            enabled = c.getInt(10) == 1,
            version = c.getInt(11),
            createdAtMs = c.getLong(12)
        )
    }

    private fun jsonToStringList(json: String): List<String> = runCatching {
        val arr = JSONArray(json)
        buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotBlank()) add(s)
            }
        }
    }.getOrDefault(emptyList())

    fun upsertEvalCase(ec: com.rose.os.core.evolution.EvalCase) {
        val cv = ContentValues().apply {
            put("case_id", ec.caseId)
            put("category", ec.category)
            put("prompt", ec.prompt)
            put("fixture_json", ec.fixtureJson)
            put("expected_checks_json", ec.expectedChecksJson)
            put("eval_tier", ec.evalTier.name)
            put("is_frozen", if (ec.isFrozen) 1 else 0)
            put("source_episode_id", ec.sourceEpisodeId)
            put("created_at_ms", ec.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("eval_cases", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listEvalCases(limit: Int = 200): List<com.rose.os.core.evolution.EvalCase> {
        val out = mutableListOf<com.rose.os.core.evolution.EvalCase>()
        readableDatabase.rawQuery(
            "SELECT case_id,category,prompt,fixture_json,expected_checks_json,eval_tier,is_frozen,source_episode_id,created_at_ms FROM eval_cases ORDER BY is_frozen DESC, created_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.rose.os.core.evolution.EvalCase(
                        caseId = c.getString(0),
                        category = c.getString(1),
                        prompt = c.getString(2),
                        fixtureJson = c.getString(3),
                        expectedChecksJson = c.getString(4),
                        evalTier = runCatching { com.rose.os.core.evolution.EvalTier.valueOf(c.getString(5)) }.getOrDefault(com.rose.os.core.evolution.EvalTier.DETERMINISTIC),
                        isFrozen = c.getInt(6) == 1,
                        sourceEpisodeId = if (c.isNull(7)) null else c.getString(7),
                        createdAtMs = c.getLong(8)
                    )
                )
            }
        }
        return out
    }

    fun upsertEvalRun(r: com.rose.os.core.evolution.EvalRun) {
        val cv = ContentValues().apply {
            put("run_id", r.runId)
            put("variant_id", r.variantId)
            put("agent_id", r.agentId)
            put("eval_tier", r.evalTier.name)
            put("pass_rate", r.passRate)
            put("avg_tokens", r.avgTokens)
            put("avg_latency_ms", r.avgLatencyMs)
            put("prompt_chars", r.promptChars)
            put("judge_mode", r.judgeMode.name)
            put("judge_model_id", r.judgeModelId)
            put("details_json", r.detailsJson)
            put("created_at_ms", r.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("eval_runs", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listEvalRuns(agentId: String? = null, limit: Int = 100): List<com.rose.os.core.evolution.EvalRun> {
        val out = mutableListOf<com.rose.os.core.evolution.EvalRun>()
        val (sql, args) = if (agentId.isNullOrBlank()) {
            "SELECT run_id,variant_id,agent_id,eval_tier,pass_rate,avg_tokens,avg_latency_ms,prompt_chars,judge_mode,judge_model_id,details_json,created_at_ms FROM eval_runs ORDER BY created_at_ms DESC LIMIT ?" to arrayOf(limit.toString())
        } else {
            "SELECT run_id,variant_id,agent_id,eval_tier,pass_rate,avg_tokens,avg_latency_ms,prompt_chars,judge_mode,judge_model_id,details_json,created_at_ms FROM eval_runs WHERE agent_id = ? ORDER BY created_at_ms DESC LIMIT ?" to arrayOf(agentId, limit.toString())
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.rose.os.core.evolution.EvalRun(
                        runId = c.getString(0),
                        variantId = c.getString(1),
                        agentId = c.getString(2),
                        evalTier = runCatching { com.rose.os.core.evolution.EvalTier.valueOf(c.getString(3)) }.getOrDefault(com.rose.os.core.evolution.EvalTier.DETERMINISTIC),
                        passRate = c.getDouble(4),
                        avgTokens = c.getDouble(5),
                        avgLatencyMs = c.getDouble(6),
                        promptChars = c.getInt(7),
                        judgeMode = runCatching { com.rose.os.core.evolution.JudgeMode.valueOf(c.getString(8)) }.getOrDefault(com.rose.os.core.evolution.JudgeMode.DETERMINISTIC),
                        judgeModelId = c.getString(9),
                        detailsJson = c.getString(10),
                        createdAtMs = c.getLong(11)
                    )
                )
            }
        }
        return out
    }

    fun upsertPromptVariant(v: com.rose.os.core.evolution.PromptVariant) {
        val cv = ContentValues().apply {
            put("variant_id", v.variantId)
            put("parent_id", v.parentId)
            put("agent_id", v.agentId)
            put("instructions", v.instructions)
            if (v.temperature != null) put("temperature", v.temperature.toDouble()) else putNull("temperature")
            if (v.maxTokens != null) put("max_tokens", v.maxTokens) else putNull("max_tokens")
            put("fallback_targets_json", v.fallbackTargetsJson)
            put("context_policy_json", v.contextPolicyJson)
            put("timeout_policy_json", v.timeoutPolicyJson)
            put("base_config_snapshot_json", v.baseConfigSnapshotJson)
            put("pareto_active", if (v.paretoActive) 1 else 0)
            put("status", v.status.name)
            put("eval_run_id", v.evalRunId)
            if (v.promotedAtMs != null) put("promoted_at_ms", v.promotedAtMs) else putNull("promoted_at_ms")
            put("created_at_ms", v.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("prompt_variants", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getPromptVariant(variantId: String): com.rose.os.core.evolution.PromptVariant? {
        readableDatabase.rawQuery(
            "SELECT variant_id,parent_id,agent_id,instructions,temperature,max_tokens,fallback_targets_json,context_policy_json,timeout_policy_json,base_config_snapshot_json,pareto_active,status,eval_run_id,promoted_at_ms,created_at_ms FROM prompt_variants WHERE variant_id = ?",
            arrayOf(variantId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return parseVariantRow(c)
        }
    }

    fun listPromptVariants(agentId: String? = null, limit: Int = 100): List<com.rose.os.core.evolution.PromptVariant> {
        val out = mutableListOf<com.rose.os.core.evolution.PromptVariant>()
        val (sql, args) = if (agentId.isNullOrBlank()) {
            "SELECT variant_id,parent_id,agent_id,instructions,temperature,max_tokens,fallback_targets_json,context_policy_json,timeout_policy_json,base_config_snapshot_json,pareto_active,status,eval_run_id,promoted_at_ms,created_at_ms FROM prompt_variants ORDER BY created_at_ms DESC LIMIT ?" to arrayOf(limit.toString())
        } else {
            "SELECT variant_id,parent_id,agent_id,instructions,temperature,max_tokens,fallback_targets_json,context_policy_json,timeout_policy_json,base_config_snapshot_json,pareto_active,status,eval_run_id,promoted_at_ms,created_at_ms FROM prompt_variants WHERE agent_id = ? ORDER BY created_at_ms DESC LIMIT ?" to arrayOf(agentId, limit.toString())
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) out.add(parseVariantRow(c))
        }
        return out
    }

    private fun parseVariantRow(c: android.database.Cursor) = com.rose.os.core.evolution.PromptVariant(
        variantId = c.getString(0),
        parentId = if (c.isNull(1)) null else c.getString(1),
        agentId = c.getString(2),
        instructions = c.getString(3),
        temperature = if (c.isNull(4)) null else c.getDouble(4).toFloat(),
        maxTokens = if (c.isNull(5)) null else c.getInt(5),
        fallbackTargetsJson = c.getString(6),
        contextPolicyJson = c.getString(7),
        timeoutPolicyJson = c.getString(8),
        baseConfigSnapshotJson = c.getString(9),
        paretoActive = c.getInt(10) == 1,
        status = runCatching { com.rose.os.core.evolution.VariantStatus.valueOf(c.getString(11)) }.getOrDefault(com.rose.os.core.evolution.VariantStatus.CANDIDATE),
        evalRunId = if (c.isNull(12)) null else c.getString(12),
        promotedAtMs = if (c.isNull(13)) null else c.getLong(13),
        createdAtMs = c.getLong(14)
    )

    fun upsertDreamInsight(raw: com.rose.os.core.evolution.DreamInsight) {
        val i = raw.sanitized()
        val cv = ContentValues().apply {
            put("insight_id", i.insightId)
            put("kind", i.kind.name)
            put("hypothesis", i.hypothesis)
            put("evidence_count", i.evidenceCount)
            put("status", i.status)
            put("created_at_ms", i.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("dream_insights", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listDreamInsights(limit: Int = 100): List<com.rose.os.core.evolution.DreamInsight> {
        val out = mutableListOf<com.rose.os.core.evolution.DreamInsight>()
        readableDatabase.rawQuery(
            "SELECT insight_id,kind,hypothesis,evidence_count,status,created_at_ms FROM dream_insights ORDER BY created_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.rose.os.core.evolution.DreamInsight(
                        insightId = c.getString(0),
                        kind = runCatching { com.rose.os.core.evolution.InsightKind.valueOf(c.getString(1)) }.getOrDefault(com.rose.os.core.evolution.InsightKind.FAILURE_CLUSTER),
                        hypothesis = c.getString(2),
                        evidenceCount = c.getInt(3),
                        status = c.getString(4),
                        createdAtMs = c.getLong(5)
                    )
                )
            }
        }
        return out
    }

    fun upsertEvolutionProposal(raw: com.rose.os.core.evolution.EvolutionProposal) {
        val p = raw.sanitized()
        val cv = ContentValues().apply {
            put("proposal_id", p.proposalId)
            put("tier", p.tier)
            put("title", p.title)
            put("rationale", p.rationale)
            put("target_ref", p.targetRef)
            put("branch_name", p.branchName)
            if (p.prNumber != null) put("pr_number", p.prNumber) else putNull("pr_number")
            put("pr_url", p.prUrl)
            put("head_sha", p.headSha)
            put("ci_status", p.ciStatus)
            put("diff_summary", p.diffSummary)
            put("score_delta_json", p.scoreDeltaJson)
            put("status", p.status.name)
            put("created_at_ms", p.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("evolution_proposals", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getEvolutionProposal(proposalId: String): com.rose.os.core.evolution.EvolutionProposal? {
        readableDatabase.rawQuery(
            "SELECT proposal_id,tier,title,rationale,target_ref,branch_name,pr_number,pr_url,head_sha,ci_status,diff_summary,score_delta_json,status,created_at_ms FROM evolution_proposals WHERE proposal_id = ?",
            arrayOf(proposalId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return parseProposalRow(c)
        }
    }

    fun listEvolutionProposals(limit: Int = 100): List<com.rose.os.core.evolution.EvolutionProposal> {
        val out = mutableListOf<com.rose.os.core.evolution.EvolutionProposal>()
        readableDatabase.rawQuery(
            "SELECT proposal_id,tier,title,rationale,target_ref,branch_name,pr_number,pr_url,head_sha,ci_status,diff_summary,score_delta_json,status,created_at_ms FROM evolution_proposals ORDER BY created_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(parseProposalRow(c))
        }
        return out
    }

    private fun parseProposalRow(c: android.database.Cursor) = com.rose.os.core.evolution.EvolutionProposal(
        proposalId = c.getString(0),
        tier = c.getInt(1),
        title = c.getString(2),
        rationale = c.getString(3),
        targetRef = c.getString(4),
        branchName = if (c.isNull(5)) null else c.getString(5),
        prNumber = if (c.isNull(6)) null else c.getInt(6),
        prUrl = if (c.isNull(7)) null else c.getString(7),
        headSha = if (c.isNull(8)) null else c.getString(8),
        ciStatus = c.getString(9),
        diffSummary = c.getString(10),
        scoreDeltaJson = c.getString(11),
        status = runCatching { com.rose.os.core.evolution.ProposalStatus.valueOf(c.getString(12)) }.getOrDefault(com.rose.os.core.evolution.ProposalStatus.PENDING),
        createdAtMs = c.getLong(13)
    )

    companion object {
        private const val DB_NAME = "rose_os.db"
        private const val DB_VERSION = 5
    }
}
