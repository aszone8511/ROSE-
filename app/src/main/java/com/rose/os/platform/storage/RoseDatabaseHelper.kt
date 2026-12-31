package com.rose.os.platform.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.rose.os.core.ai.LessonEntry
import com.rose.os.core.extensions.ExtensionEntry
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.RiskLevel
import com.rose.os.core.extensions.SecurityAuditReport
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile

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
    val timestampMs: Long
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createV2Tables(db)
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
                timestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    fun addMemory(category: String, content: String): Long {
        val cv = ContentValues().apply {
            put("category", category)
            put("content", content)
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

    fun saveChatMessage(
        fromUser: Boolean,
        agentName: String,
        title: String,
        body: String,
        badge: String?,
        planSteps: List<String>
    ): Long {
        val cv = ContentValues().apply {
            put("from_user", if (fromUser) 1 else 0)
            put("agent_name", agentName)
            put("title", title)
            put("body", body)
            put("badge", badge)
            put("plan_steps", planSteps.joinToString("\n"))
            put("timestamp", System.currentTimeMillis())
        }
        return writableDatabase.insert("chat_messages", null, cv)
    }

    fun listChatMessages(limit: Int = 60): List<SavedChatMessage> {
        val out = mutableListOf<SavedChatMessage>()
        readableDatabase.rawQuery(
            "SELECT id, from_user, agent_name, title, body, badge, plan_steps, timestamp FROM chat_messages ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    SavedChatMessage(
                        id = c.getLong(0),
                        fromUser = c.getInt(1) == 1,
                        agentName = c.getString(2),
                        title = c.getString(3),
                        body = c.getString(4),
                        badge = c.getString(5),
                        planSteps = c.getString(6).split("\n").filter { it.isNotBlank() },
                        timestampMs = c.getLong(7)
                    )
                )
            }
        }
        return out.reversed()
    }

    fun clearChatMessages() {
        writableDatabase.delete("chat_messages", null, null)
    }

    companion object {
        private const val DB_NAME = "rose_os.db"
        private const val DB_VERSION = 2
    }
}
