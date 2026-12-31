package com.rose.os.platform.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.rose.os.core.ai.LessonEntry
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations preserved cleanly here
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

    companion object {
        private const val DB_NAME = "rose_os.db"
        private const val DB_VERSION = 1
    }
}
