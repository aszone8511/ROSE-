package com.rose.os.platform.workspace

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.rose.os.core.workspace.ExtractedWorkspaceFile
import com.rose.os.core.workspace.WorkspaceFileExtractor
import java.io.File

data class WorkspaceFileInfo(
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val isHtml: Boolean
)

class WorkspaceFileStore(private val context: Context) {

    fun rootDir(): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "rose_workspace").apply { mkdirs() }
    }

    fun writeFile(rawRelativePath: String, content: String): Result<WorkspaceFileInfo> {
        val safePath = WorkspaceFileExtractor.sanitizeRelativePath(rawRelativePath)
            ?: return Result.failure(IllegalArgumentException("Unsafe or invalid path: $rawRelativePath"))
        return runCatching {
            val target = File(rootDir(), safePath)
            val rootCanonical = rootDir().canonicalPath
            if (!target.canonicalPath.startsWith(rootCanonical + File.separator) && target.canonicalPath != rootCanonical) {
                throw SecurityException("Blocked path outside ROSE workspace.")
            }
            target.parentFile?.mkdirs()
            if (target.exists() && target.isFile) {
                val existing = runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
                if (existing != null && existing != content) {
                    val backupDir = File(rootDir(), ".history").apply { mkdirs() }
                    val safeName = safePath.replace('/', '_')
                    File(backupDir, "${System.currentTimeMillis()}_$safeName").writeText(existing, Charsets.UTF_8)
                    backupDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(20)?.forEach { it.delete() }
                }
            }
            target.writeText(content, Charsets.UTF_8)
            WorkspaceFileInfo(
                relativePath = safePath,
                sizeBytes = target.length(),
                lastModifiedMs = target.lastModified(),
                isHtml = safePath.endsWith(".html", true) || safePath.endsWith(".htm", true)
            )
        }
    }

    fun exists(rawRelativePath: String): Boolean {
        val safePath = WorkspaceFileExtractor.sanitizeRelativePath(rawRelativePath) ?: return false
        return runCatching {
            val rootCanonical = rootDir().canonicalPath
            val target = File(rootDir(), safePath)
            target.canonicalPath.startsWith(rootCanonical + File.separator) && target.exists()
        }.getOrDefault(false)
    }

    fun mkdir(rawRelativePath: String): Result<String> {
        val safePath = WorkspaceFileExtractor.sanitizeRelativePath(rawRelativePath)
            ?: return Result.failure(IllegalArgumentException("Unsafe or invalid folder path: $rawRelativePath"))
        return runCatching {
            val rootCanonical = rootDir().canonicalPath
            val target = File(rootDir(), safePath)
            if (!target.canonicalPath.startsWith(rootCanonical + File.separator)) {
                throw SecurityException("Blocked folder path outside ROSE workspace.")
            }
            if (!target.exists() && !target.mkdirs()) {
                throw IllegalStateException("Could not create folder: $safePath")
            }
            safePath
        }
    }

    fun moveFile(rawSource: String, rawDest: String): Result<WorkspaceFileInfo> {
        val safeSrc = WorkspaceFileExtractor.sanitizeRelativePath(rawSource)
            ?: return Result.failure(IllegalArgumentException("Invalid source path: $rawSource"))
        val safeDst = WorkspaceFileExtractor.sanitizeRelativePath(rawDest)
            ?: return Result.failure(IllegalArgumentException("Invalid destination path: $rawDest"))
        return runCatching {
            val rootCanonical = rootDir().canonicalPath
            val src = File(rootDir(), safeSrc)
            val dst = File(rootDir(), safeDst)
            if (!src.canonicalPath.startsWith(rootCanonical + File.separator) ||
                !dst.canonicalPath.startsWith(rootCanonical + File.separator)
            ) {
                throw SecurityException("Blocked move outside ROSE workspace.")
            }
            if (!src.exists() || !src.isFile) {
                throw IllegalArgumentException("Source file not found: $safeSrc")
            }
            dst.parentFile?.mkdirs()
            if (!src.renameTo(dst)) {
                src.copyTo(dst, overwrite = true)
                src.delete()
            }
            WorkspaceFileInfo(
                relativePath = safeDst,
                sizeBytes = dst.length(),
                lastModifiedMs = dst.lastModified(),
                isHtml = safeDst.endsWith(".html", true) || safeDst.endsWith(".htm", true)
            )
        }
    }

    fun listFolders(): List<String> {
        val root = rootDir()
        return root.walkTopDown()
            .filter { it.isDirectory && it != root && !it.name.startsWith(".") }
            .map { it.relativeTo(root).path.replace('\\', '/') }
            .sorted()
            .toList()
    }

    fun readFile(rawRelativePath: String): Result<String> {
        val safePath = WorkspaceFileExtractor.sanitizeRelativePath(rawRelativePath)
            ?: return Result.failure(IllegalArgumentException("Unsafe or invalid path: $rawRelativePath"))
        return runCatching {
            val rootCanonical = rootDir().canonicalPath
            val target = File(rootDir(), safePath)
            if (!target.canonicalPath.startsWith(rootCanonical + File.separator) && target.canonicalPath != rootCanonical) {
                throw SecurityException("Blocked path outside ROSE workspace.")
            }
            if (!target.exists() || !target.isFile) {
                throw IllegalArgumentException("File not found: $safePath")
            }
            target.readText(Charsets.UTF_8)
        }
    }

    fun deleteFile(rawRelativePath: String): Boolean {
        val safePath = WorkspaceFileExtractor.sanitizeRelativePath(rawRelativePath) ?: return false
        return runCatching {
            val rootCanonical = rootDir().canonicalPath
            val target = File(rootDir(), safePath)
            if (!target.canonicalPath.startsWith(rootCanonical + File.separator)) return false
            target.exists() && target.delete()
        }.getOrDefault(false)
    }

    fun listFiles(): List<WorkspaceFileInfo> {
        val root = rootDir()
        return root.walkTopDown()
            .filter { it.isFile && !it.relativeTo(root).path.replace('\\', '/').startsWith(".history/") }
            .map { file ->
                val rel = file.relativeTo(root).path.replace('\\', '/')
                WorkspaceFileInfo(
                    relativePath = rel,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    isHtml = rel.endsWith(".html", true) || rel.endsWith(".htm", true)
                )
            }
            .sortedByDescending { it.lastModifiedMs }
            .toList()
    }

    fun latestHtmlPath(): String? = listFiles().firstOrNull { it.isHtml }?.relativePath

    fun buildBundledHtml(relativePath: String): Result<String> {
        return readFile(relativePath).map { html ->
            val dir = relativePath.substringBeforeLast('/', "")
            val siblings = listFiles()
                .filter { info ->
                    val infoDir = info.relativePath.substringBeforeLast('/', "")
                    infoDir == dir && (info.relativePath.endsWith(".css", true) || info.relativePath.endsWith(".js", true))
                }
                .mapNotNull { info ->
                    readFile(info.relativePath).getOrNull()?.let { content ->
                        ExtractedWorkspaceFile(info.relativePath, content, WorkspaceFileExtractor.mimeTypeFor(info.relativePath))
                    }
                }
            WorkspaceFileExtractor.buildPreviewHtml(html, siblings)
        }
    }

    fun exportToDownloads(rawRelativePath: String): Result<String> {
        val safePath = WorkspaceFileExtractor.sanitizeRelativePath(rawRelativePath)
            ?: return Result.failure(IllegalArgumentException("Invalid file path."))
        val content = readFile(safePath).getOrElse { return Result.failure(it) }
        val fileName = safePath.substringAfterLast('/')
        val mime = WorkspaceFileExtractor.mimeTypeFor(fileName)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ROSE")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create Downloads entry.")
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Could not open Downloads output stream.")
                "Downloads/ROSE/$fileName"
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "ROSE"
                ).apply { mkdirs() }
                val dest = File(dir, fileName)
                dest.writeText(content, Charsets.UTF_8)
                dest.absolutePath
            }
        }
    }
}
