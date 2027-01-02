package com.rose.os.platform

import android.accessibilityservice.AccessibilityService
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.ai.UrlConnectionTransport
import com.rose.os.core.communication.SecretScrubber
import com.rose.os.core.extensions.AgentSkillParser
import com.rose.os.core.extensions.CapabilityMarketplaceStore
import com.rose.os.core.extensions.ExtensionEntry
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.ExternalUrlGuard
import com.rose.os.core.extensions.GitHubRepoClient
import com.rose.os.core.extensions.McpJsonRpcClient
import com.rose.os.core.extensions.RiskLevel
import com.rose.os.core.extensions.SecurityAuditor
import com.rose.os.core.orchestrator.ExecutionOutcome
import com.rose.os.core.orchestrator.SafeMathEvaluator
import com.rose.os.core.orchestrator.ToolExecutor
import com.rose.os.core.orchestrator.VerificationEvidence
import com.rose.os.core.proactive.ProactiveBriefEngine
import com.rose.os.core.proactive.ProactiveContext
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.launcher.AppLauncherRepository
import com.rose.os.platform.storage.RoseDatabaseHelper
import com.rose.os.platform.system.RoseNotificationListenerService
import com.rose.os.platform.system.SystemControlBridge
import com.rose.os.platform.termux.TermuxBridge
import com.rose.os.platform.workspace.WorkspaceFileStore
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors

class AndroidToolExecutor(
    private val appLauncher: AppLauncherRepository,
    private val termuxBridge: TermuxBridge,
    private val marketplace: CapabilityMarketplaceStore,
    private val db: RoseDatabaseHelper,
    private val systemBridge: SystemControlBridge,
    private val workspaceStore: WorkspaceFileStore,
    private val githubClient: GitHubRepoClient,
    private val onPersistMarketplace: () -> Unit,
    private val onOpenPreview: (String) -> Unit,
    private val configuredAiCount: () -> Int,
    private val ownerName: () -> String = { "Raza" },
    private val mcpClient: McpJsonRpcClient? = null,
    private val transport: HttpTransport = UrlConnectionTransport(),
    private val visionAnalyzer: (suspend (prompt: String, base64Jpeg: String) -> Result<String>)? = null,
    private val screenshotExecutor: Executor = Executors.newSingleThreadExecutor()
) : ToolExecutor {

    override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
        return when (toolName) {
            "open_app" -> {
                val query = arguments["app_query"].orEmpty()
                if (query.isBlank()) {
                    ExecutionOutcome(toolName, false, emptyList(), "No app name specified.", "INVALID_ARGUMENT")
                } else {
                    appLauncher.launchByQuery(query)
                }
            }

            "file_write" -> {
                val path = arguments["path"].orEmpty().ifBlank { "index.html" }
                val content = arguments["content"].orEmpty()
                if (content.isBlank()) {
                    return ExecutionOutcome(toolName, false, emptyList(), "File content cannot be empty.", "INVALID_ARGUMENT")
                }
                val res = workspaceStore.writeFile(path, content)
                res.fold(
                    onSuccess = { info ->
                        ExecutionOutcome(
                            toolName = toolName,
                            claimedSuccess = true,
                            evidence = listOf(
                                VerificationEvidence("file_path", info.relativePath),
                                VerificationEvidence("file_bytes", info.sizeBytes.toString())
                            ),
                            outputSummary = "Saved ${info.relativePath} (${info.sizeBytes} bytes) to ROSE workspace."
                        )
                    },
                    onFailure = { e ->
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Failed to write file.", "FILE_WRITE_FAILED")
                    }
                )
            }

            "file_read" -> {
                val path = arguments["path"].orEmpty()
                val res = workspaceStore.readFile(path)
                res.fold(
                    onSuccess = { text ->
                        ExecutionOutcome(
                            toolName = toolName,
                            claimedSuccess = true,
                            evidence = listOf(VerificationEvidence("file_length", text.length.toString())),
                            outputSummary = "Contents of $path:\n${text.take(1500)}"
                        )
                    },
                    onFailure = { e ->
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Could not read file.", "FILE_NOT_FOUND")
                    }
                )
            }

            "file_list" -> {
                val files = workspaceStore.listFiles()
                val summary = if (files.isEmpty()) {
                    "No files saved yet. Ask JARVIS: \"Build a futuristic landing page\" and ROSE will save & preview it!"
                } else {
                    "Saved workspace files (${files.size}):\n" +
                        files.take(20).joinToString("\n") { "• ${it.relativePath} (${it.sizeBytes} B)" }
                }
                ExecutionOutcome(
                    toolName = toolName,
                    claimedSuccess = true,
                    evidence = listOf(VerificationEvidence("workspace_file_count", files.size.toString())),
                    outputSummary = summary
                )
            }

            "preview_html" -> {
                val requested = arguments["path"].orEmpty().trim()
                val target = if (requested.isNotBlank()) requested else workspaceStore.latestHtmlPath().orEmpty()
                if (target.isBlank()) {
                    return ExecutionOutcome(
                        toolName,
                        false,
                        emptyList(),
                        "No HTML page found in your workspace yet. Ask JARVIS to create a landing page first!",
                        "FILE_NOT_FOUND"
                    )
                }
                val exists = workspaceStore.readFile(target).isSuccess
                if (!exists) {
                    return ExecutionOutcome(toolName, false, emptyList(), "HTML file '$target' was not found.", "FILE_NOT_FOUND")
                }
                onOpenPreview(target)
                ExecutionOutcome(
                    toolName = toolName,
                    claimedSuccess = true,
                    evidence = listOf(VerificationEvidence("preview_path", target)),
                    outputSummary = "Opened live preview for $target."
                )
            }

            "read_screen" -> {
                val service = RoseAccessibilityService.instance
                    ?: return missingAccessibility(toolName)
                val snap = service.captureSnapshot()
                    ?: return ExecutionOutcome(toolName, false, emptyList(), "No active window content returned.", "NO_WINDOW")
                ExecutionOutcome(
                    toolName = toolName,
                    claimedSuccess = true,
                    evidence = listOf(
                        VerificationEvidence("accessibility_package", snap.packageName),
                        VerificationEvidence("node_count", snap.elements.size.toString())
                    ),
                    outputSummary = snap.summarize()
                )
            }

            "tap_element" -> {
                val target = arguments["target"].orEmpty()
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val before = service.captureSnapshot(maxNodes = 90)
                val startMs = System.currentTimeMillis()
                val ok = service.clickByText(target)
                val after = if (ok) service.captureSnapshot(maxNodes = 90) else before
                service.recordRoseTransition("CLICK", target, "", before, after, ok, System.currentTimeMillis() - startMs)
                if (ok) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("clicked_text", target)), "Tapped '$target'.")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "Couldn't find or safely tap '$target'.", "ELEMENT_NOT_FOUND")
                }
            }

            "scroll_screen" -> {
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val before = service.captureSnapshot(maxNodes = 90)
                val startMs = System.currentTimeMillis()
                val ok = service.scrollForward()
                val after = if (ok) service.captureSnapshot(maxNodes = 90) else before
                service.recordRoseTransition("SCROLL_FORWARD", "", "", before, after, ok, System.currentTimeMillis() - startMs)
                if (ok) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("scrolled", "forward")), "Scrolled screen forward.")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "No scrollable container found on screen.", "NOT_SCROLLABLE")
                }
            }

            "scroll_back" -> {
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val before = service.captureSnapshot(maxNodes = 90)
                val startMs = System.currentTimeMillis()
                val ok = service.scrollBackward()
                val after = if (ok) service.captureSnapshot(maxNodes = 90) else before
                service.recordRoseTransition("SCROLL_BACK", "", "", before, after, ok, System.currentTimeMillis() - startMs)
                if (ok) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("scrolled", "backward")), "Scrolled screen back.")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "No scrollable container found on screen.", "NOT_SCROLLABLE")
                }
            }

            "type_text" -> {
                val text = arguments["text"].orEmpty()
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val before = service.captureSnapshot(maxNodes = 90)
                val startMs = System.currentTimeMillis()
                val ok = service.typeIntoFocused(text)
                val after = if (ok) service.captureSnapshot(maxNodes = 90) else before
                service.recordRoseTransition("TYPE_TEXT", "focused_input", text, before, after, ok, System.currentTimeMillis() - startMs)
                if (ok) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("typed_length", text.length.toString())), "Typed into the focused input.")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "No editable field is currently focused.", "NO_FOCUS")
                }
            }

            "press_back" -> {
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val before = service.captureSnapshot(maxNodes = 90)
                val startMs = System.currentTimeMillis()
                val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                val after = if (ok) service.captureSnapshot(maxNodes = 90) else before
                service.recordRoseTransition("PRESS_BACK", "", "", before, after, ok, System.currentTimeMillis() - startMs)
                ExecutionOutcome(
                    toolName,
                    ok,
                    if (ok) listOf(VerificationEvidence("global_action", "BACK")) else emptyList(),
                    if (ok) "Pressed Back." else "Android declined global Back action."
                )
            }

            "press_home" -> {
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                ExecutionOutcome(
                    toolName,
                    ok,
                    if (ok) listOf(VerificationEvidence("global_action", "HOME")) else emptyList(),
                    if (ok) "Returned to Home screen." else "Android declined global Home action."
                )
            }

            "notifications_read" -> {
                if (!RoseNotificationListenerService.isConnected.value) {
                    return ExecutionOutcome(
                        toolName,
                        false,
                        emptyList(),
                        "Notification access is off. Enable it in Studio → Phone → Notifications.",
                        "MISSING_PERMISSION"
                    )
                }
                val notes = RoseNotificationListenerService.notifications.value.take(6)
                val summary = if (notes.isEmpty()) {
                    "No recent notifications captured since ROSE started."
                } else {
                    notes.joinToString("\n") { "• ${it.title}: ${it.text}" }
                }
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("notification_count", notes.size.toString())), summary)
            }

            "clipboard_read" -> {
                val text = systemBridge.readClipboard()
                val summary = if (text.isBlank()) "Clipboard is empty." else "Clipboard: \"${text.take(280)}\""
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("clipboard_length", text.length.toString())), summary)
            }

            "clipboard_write" -> {
                val text = arguments["text"].orEmpty()
                if (text.isBlank()) {
                    ExecutionOutcome(toolName, false, emptyList(), "Nothing to copy.", "INVALID_ARGUMENT")
                } else {
                    systemBridge.writeClipboard("ROSE OS", text)
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("clipboard_written", text.length.toString())), "Copied ${text.length} character(s) to clipboard.")
                }
            }

            "github_search" -> {
                val query = arguments["query"].orEmpty().ifBlank { "android ai agent" }
                val searchRes = githubClient.searchRepositoriesDetailed(query)
                val repos = searchRes.getOrElse { err ->
                    return ExecutionOutcome(
                        toolName,
                        false,
                        emptyList(),
                        err.message ?: "GitHub search failed.",
                        "GITHUB_API_ERROR"
                    )
                }
                if (repos.isEmpty()) {
                    return ExecutionOutcome(toolName, false, emptyList(), "No GitHub repos matched '$query'.", "EMPTY_RESULTS")
                }
                val top = repos.take(4)
                top.forEach { repo ->
                    val report = SecurityAuditor.audit(
                        sourceName = repo.fullName,
                        license = repo.license,
                        contentSample = repo.description
                    )
                    marketplace.upsert(
                        ExtensionEntry(
                            id = "gh-${repo.fullName.replace('/', '-').lowercase()}",
                            name = repo.fullName,
                            kind = ExtensionKind.GITHUB_REPO,
                            sourceUrl = repo.htmlUrl,
                            departmentIds = setOf("engineering", "research"),
                            version = "latest",
                            status = ExtensionStatus.DISCOVERED,
                            license = repo.license.ifBlank { "Verify LICENSE" },
                            isFreeOpenSource = true,
                            description = repo.description,
                            securityReport = report,
                            lastMessage = "Discovered via live GitHub search",
                            stars = repo.stars
                        )
                    )
                }
                onPersistMarketplace()
                val summary = "Found & audited ${top.size} GitHub repo(s) (saved as DISCOVERED in Marketplace):\n" +
                    top.joinToString("\n") { "• ${it.fullName} (${it.stars}★ · ${it.license.ifBlank { "Verify" }})" }
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("github_results", top.size.toString())), summary)
            }

            "create_skill" -> {
                val rawName = arguments["name"].orEmpty().ifBlank { "custom-skill" }
                val desc = arguments["description"].orEmpty().ifBlank { "Reusable skill created by ROSE." }
                val body = arguments["body"].orEmpty().ifBlank { "Follow step-by-step verification." }
                val slug = rawName.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').ifBlank { "custom-skill" }
                val md = AgentSkillParser.generate(
                    name = slug,
                    description = desc,
                    steps = body.lines().map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { listOf(body) }
                )
                val spec = AgentSkillParser.parse(md)
                    ?: return ExecutionOutcome(toolName, false, emptyList(), "Generated SKILL.md failed validation.", "INVALID_SKILL")
                val report = SecurityAuditor.audit(spec.name, "Apache-2.0", md)
                marketplace.upsert(
                    ExtensionEntry(
                        id = "skill-$slug",
                        name = spec.name,
                        kind = ExtensionKind.SKILL,
                        sourceUrl = "local://rose_workspace/skills/$slug/SKILL.md",
                        departmentIds = setOf("engineering"),
                        version = "1.0.0",
                        status = ExtensionStatus.PREPARED,
                        license = "User-authored",
                        isFreeOpenSource = true,
                        description = spec.description,
                        securityReport = report,
                        lastMessage = "Created by ROSE"
                    )
                )
                workspaceStore.writeFile("skills/$slug/SKILL.md", md)
                onPersistMarketplace()
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("skill_id", "skill-$slug")), "Created & saved skill '${spec.name}' (PREPARED in Marketplace).")
            }

            "proactive_brief" -> {
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val ctx = ProactiveContext(
                    hourOfDay = hour,
                    ownerName = ownerName(),
                    batteryPercent = systemBridge.batteryPercent(),
                    freeStorageGb = systemBridge.freeStorageGb(),
                    readyAiProviders = configuredAiCount(),
                    unreadNotificationCount = RoseNotificationListenerService.notifications.value.size,
                    learnedAppsCount = db.listLearnedApps().size,
                    topMemoryHint = db.listMemories(1).firstOrNull()?.content
                )
                val list = ProactiveBriefEngine.buildSuggestions(ctx)
                val text = list.joinToString("\n") { "• ${it.title}: ${it.detail}" }
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("brief_items", list.size.toString())), text)
            }

            "device_status" -> {
                val bat = systemBridge.batteryPercent()
                val free = "%.1f".format(systemBridge.freeStorageGb().coerceAtLeast(0.0))
                val acc = if (RoseAccessibilityService.isConnected.value) "ON" else "OFF"
                val notif = if (RoseNotificationListenerService.isConnected.value) "ON" else "OFF"
                val termux = if (termuxBridge.isTermuxInstalled()) "INSTALLED" else "MISSING"
                val aiCount = configuredAiCount()
                val summary = """
                    ROSE OS Status:
                    • Battery: ${if (bat >= 0) "$bat%" else "Unknown"}
                    • Free storage: $free GB
                    • Cloud AI ready: $aiCount (free tiers)
                    • Accessibility: $acc | Notifications: $notif
                    • Termux: $termux | Saved files: ${workspaceStore.listFiles().size}
                    • Memories: ${db.listMemories(100).size} | Learned apps: ${db.listLearnedApps().size}
                """.trimIndent()
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("telemetry_read", "bat=$bat,ai=$aiCount")), summary)
            }

            "time_date" -> {
                val now = SimpleDateFormat("EEEE, MMMM d, yyyy • h:mm a", Locale.getDefault()).format(Date())
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("system_clock", now)), "It's $now.")
            }

            "remember_fact" -> {
                val fact = arguments["fact"].orEmpty().trim()
                if (fact.isBlank()) {
                    ExecutionOutcome(toolName, false, emptyList(), "Tell me what you'd like me to remember.", "INVALID_ARGUMENT")
                } else {
                    val id = db.addMemory("user", fact)
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("sqlite_memory_id", id.toString())), "Saved to long-term memory: \"$fact\"")
                }
            }

            "recall_memory" -> {
                val items = db.listMemories(10)
                val summary = if (items.isEmpty()) {
                    "Nothing saved yet. Say \"Remember my exam is Friday\" to save your first memory."
                } else {
                    "Here's what I remember:\n" + items.joinToString("\n") { "• ${it.content}" }
                }
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("memory_count", items.size.toString())), summary)
            }

            "learned_apps" -> {
                val apps = db.listLearnedApps().take(10)
                val summary = if (apps.isEmpty()) {
                    "No app layouts learned yet. Enable Accessibility and open your favorite apps so ROSE maps their buttons."
                } else {
                    apps.joinToString("\n") { "• ${it.appLabel} (${it.visitCount} visits): ${it.knownElements.take(5).joinToString(", ")}" }
                }
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("learned_apps_count", apps.size.toString())), summary)
            }

            "calculate" -> {
                val expr = arguments["expression"].orEmpty()
                val value = SafeMathEvaluator.evaluate(expr)
                if (value != null) {
                    val clean = if (value % 1.0 == 0.0) value.toLong().toString() else "%.4f".format(value).trimEnd('0').trimEnd('.')
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("math_result", clean)), "Result: $clean")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "Couldn't evaluate '$expr'.", "INVALID_MATH")
                }
            }

            "help" -> {
                val summary = """
                    Built-in commands (\$0, instant):
                    • Say "Hey Jarvis", "Friday", "Ultron", or "Rose" anytime (hands-free!)
                    • Build a landing page → auto-saves HTML/CSS/JS + opens live Preview
                    • Show preview / List files
                    • Open <app> · Read screen · Tap <button> · Scroll · Go back
                    • Find github <topic> · Audit integrations · Proactive brief
                    • Remember <note> · Battery/status · Copy <text> · Calculate 25*48
                """.trimIndent()
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("builtin_catalog", "16_commands")), summary)
            }

            "termux_run" -> {
                val command = arguments["command"].orEmpty()
                if (command.isBlank()) {
                    return ExecutionOutcome(toolName, false, emptyList(), "No Termux command provided.", "INVALID_ARGUMENT")
                }
                val result = termuxBridge.dispatchCommand(command)
                if (result.isSuccess) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("termux_intent_dispatched", command.take(64))), result.getOrThrow())
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), result.exceptionOrNull()?.message ?: "Termux dispatch failed.", "TERMUX_UNAVAILABLE")
                }
            }

            "file_mkdir" -> {
                val path = arguments["path"].orEmpty().trim()
                if (path.isBlank()) {
                    ExecutionOutcome(toolName, false, emptyList(), "Folder path cannot be empty.", "INVALID_ARGUMENT")
                } else {
                    workspaceStore.mkdir(path).fold(
                        onSuccess = { safe ->
                            ExecutionOutcome(toolName, true, listOf(VerificationEvidence("folder_created", safe)), "Created folder '$safe'.")
                        },
                        onFailure = { e ->
                            ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Failed to create folder.", "MKDIR_FAILED")
                        }
                    )
                }
            }

            "file_move" -> {
                val src = arguments["source"].orEmpty().trim()
                val dst = arguments["dest"].orEmpty().trim()
                if (src.isBlank() || dst.isBlank()) {
                    ExecutionOutcome(toolName, false, emptyList(), "Provide both source and destination paths.", "INVALID_ARGUMENT")
                } else {
                    workspaceStore.moveFile(src, dst).fold(
                        onSuccess = { info ->
                            val evidence = buildList {
                                add(VerificationEvidence("file_moved_to", info.relativePath))
                                if (!workspaceStore.exists(src)) add(VerificationEvidence("file_source_removed", src))
                            }
                            ExecutionOutcome(toolName, true, evidence, "Moved '$src' to '${info.relativePath}'.")
                        },
                        onFailure = { e ->
                            ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Move failed.", "MOVE_FAILED")
                        }
                    )
                }
            }

            "file_delete" -> {
                val path = arguments["path"].orEmpty().trim()
                if (path.isBlank()) {
                    ExecutionOutcome(toolName, false, emptyList(), "Specify a workspace file path to delete.", "INVALID_ARGUMENT")
                } else if (workspaceStore.deleteFile(path)) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("file_deleted", path)), "Deleted '$path'.")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "File '$path' was not found or blocked.", "FILE_NOT_FOUND")
                }
            }

            "downloads_search" -> {
                val q = arguments["query"].orEmpty().trim()
                systemBridge.searchDownloads(q).fold(
                    onSuccess = { hits ->
                        val summary = if (hits.isEmpty()) {
                            "No matching files found in Downloads${if (q.isNotBlank()) " for '$q'" else ""}."
                        } else {
                            "Downloads (${hits.size}):\n" + hits.joinToString("\n") { "• $it" }
                        }
                        ExecutionOutcome(toolName, true, listOf(VerificationEvidence("downloads_count", hits.size.toString())), summary)
                    },
                    onFailure = { e ->
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Could not search Downloads.", "STORAGE_ERROR")
                    }
                )
            }

            "web_fetch" -> {
                val url = arguments["url"].orEmpty().trim()
                val safeUrl = ExternalUrlGuard.validateHttpsUrl(url).getOrElse { e ->
                    return ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Blocked URL.", "UNSAFE_URL")
                }
                val res = transport.get(safeUrl, mapOf("User-Agent" to "ROSE-OS-Android/9.0"))
                if (res.code in 200..299 && res.body.isNotBlank()) {
                    val stripped = res.body
                        .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
                        .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                        .replace(Regex("<[^>]+>"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                        .take(1800)
                    ExecutionOutcome(
                        toolName,
                        true,
                        listOf(VerificationEvidence("http_status", "${res.code} $safeUrl")),
                        "Fetched from $safeUrl:\n${SecretScrubber.redact(stripped)}"
                    )
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "Fetch failed (HTTP ${res.code}).", "HTTP_ERROR")
                }
            }

            "media_control" -> {
                val action = arguments["action"].orEmpty().ifBlank { "toggle" }
                systemBridge.mediaControl(action).fold(
                    onSuccess = { msg ->
                        ExecutionOutcome(toolName, true, listOf(VerificationEvidence("media_key_sent", action)), msg)
                    },
                    onFailure = { e ->
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Media control failed.", "MEDIA_FAILED")
                    }
                )
            }

            "volume_set" -> {
                val stream = arguments["stream"].orEmpty().ifBlank { "media" }
                val level = arguments["level"]?.toIntOrNull()
                    ?: return ExecutionOutcome(toolName, false, emptyList(), "Specify a volume level from 0 to 100.", "INVALID_ARGUMENT")
                systemBridge.setVolume(stream, level).fold(
                    onSuccess = { actual ->
                        ExecutionOutcome(toolName, true, listOf(VerificationEvidence("volume_readback", "$stream=$actual%")), "$stream volume set to $actual%.")
                    },
                    onFailure = { e ->
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Volume change failed.", "VOLUME_FAILED")
                    }
                )
            }

            "brightness_set" -> {
                val level = arguments["level"]?.toIntOrNull()
                    ?: return ExecutionOutcome(toolName, false, emptyList(), "Specify a brightness level from 5 to 100.", "INVALID_ARGUMENT")
                systemBridge.setBrightness(level).fold(
                    onSuccess = { actual ->
                        ExecutionOutcome(toolName, true, listOf(VerificationEvidence("brightness_readback", "$actual%")), "Screen brightness set to $actual%.")
                    },
                    onFailure = { e ->
                        val code = if (e is SecurityException) "MISSING_PERMISSION" else "BRIGHTNESS_FAILED"
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Brightness change failed.", code)
                    }
                )
            }

            "browser_open" -> {
                val url = arguments["url"].orEmpty().trim()
                val safeUrl = ExternalUrlGuard.validateHttpsUrl(url).getOrElse { e ->
                    return ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Only HTTPS URLs are allowed.", "UNSAFE_URL")
                }
                systemBridge.openBrowser(safeUrl).fold(
                    onSuccess = { opened ->
                        ExecutionOutcome(toolName, true, listOf(VerificationEvidence("browser_opened", opened)), "Opened $opened in browser.")
                    },
                    onFailure = { e ->
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Could not open browser.", "BROWSER_FAILED")
                    }
                )
            }

            "share_content" -> {
                val text = arguments["text"].orEmpty()
                systemBridge.shareText(text).fold(
                    onSuccess = { msg ->
                        ExecutionOutcome(toolName, true, listOf(VerificationEvidence("share_sheet", "${text.length} chars")), msg)
                    },
                    onFailure = { e ->
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Could not share.", "SHARE_FAILED")
                    }
                )
            }

            "swipe_screen" -> {
                val dir = arguments["direction"].orEmpty().ifBlank { "up" }
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val before = service.captureSnapshot(maxNodes = 90)
                val startMs = System.currentTimeMillis()
                val ok = service.performSwipe(dir)
                val after = if (ok) service.captureSnapshot(maxNodes = 90) else before
                service.recordRoseTransition("SWIPE", dir, dir, before, after, ok, System.currentTimeMillis() - startMs)
                ExecutionOutcome(
                    toolName,
                    ok,
                    if (ok) listOf(VerificationEvidence("swiped", dir)) else emptyList(),
                    if (ok) "Swiped $dir." else "Could not perform swipe gesture."
                )
            }

            "screen_screenshot" -> {
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val prompt = arguments["prompt"].orEmpty().ifBlank { "Summarize what is clearly visible on this Android screen." }
                val b64 = service.captureScreenshotBase64(screenshotExecutor).getOrElse { e ->
                    val code = if (e.message?.contains("FLAG_SECURE", true) == true) "FLAG_SECURE" else "SCREENSHOT_FAILED"
                    return ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Screenshot capture failed.", code)
                }
                val analyzer = visionAnalyzer
                    ?: return ExecutionOutcome(toolName, false, emptyList(), "Vision model analyzer is not configured.", "NO_PROVIDER_CONFIGURED")
                analyzer(prompt, b64).fold(
                    onSuccess = { desc ->
                        ExecutionOutcome(toolName, true, listOf(VerificationEvidence("screenshot_analyzed", service.foregroundPackage())), desc)
                    },
                    onFailure = { e ->
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "Vision analysis failed.", "VISION_FAILED")
                    }
                )
            }

            "mcp_call" -> {
                val client = mcpClient
                    ?: return ExecutionOutcome(toolName, false, emptyList(), "MCP client is unavailable.", "MCP_UNAVAILABLE")
                val serverUrl = arguments["server_url"].orEmpty().trim()
                val remoteTool = arguments["tool_name"].orEmpty().trim()
                val rawArgs = arguments["arguments_json"].orEmpty().ifBlank { "{}" }
                if (serverUrl.isBlank() || remoteTool.isBlank()) {
                    return ExecutionOutcome(toolName, false, emptyList(), "Provide server_url and tool_name for mcp_call.", "INVALID_ARGUMENT")
                }
                val parsedArgs = runCatching { JSONObject(rawArgs) }.getOrElse {
                    return ExecutionOutcome(toolName, false, emptyList(), "Invalid JSON in arguments_json.", "INVALID_ARGUMENT")
                }
                client.callTool(serverUrl, remoteTool, parsedArgs).fold(
                    onSuccess = { body ->
                        ExecutionOutcome(
                            toolName,
                            true,
                            listOf(VerificationEvidence("mcp_tool", "$remoteTool@$serverUrl")),
                            SecretScrubber.redact(body).take(1600)
                        )
                    },
                    onFailure = { e ->
                        ExecutionOutcome(toolName, false, emptyList(), e.message ?: "MCP call failed.", "MCP_ERROR")
                    }
                )
            }

            "audit_integrations" -> {
                val all = marketplace.listAll()
                val highRisk = all.filter { it.securityReport?.riskLevel == RiskLevel.HIGH }
                val failed = all.filter { it.status == ExtensionStatus.FAILED }
                val summary = buildString {
                    appendLine("Audited ${all.size} tracked extension(s):")
                    appendLine("• Active: ${all.count { it.status == ExtensionStatus.ACTIVE }}")
                    appendLine("• Analyzed/Prepared: ${all.count { it.status == ExtensionStatus.ANALYZED || it.status == ExtensionStatus.PREPARED }}")
                    appendLine("• Discovered (not installed): ${all.count { it.status == ExtensionStatus.DISCOVERED }}")
                    appendLine("• Failed: ${failed.size} | High-risk: ${highRisk.size}")
                }.trim()
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("registry_audited_count", all.size.toString())), summary)
            }

            else -> ExecutionOutcome(toolName, false, emptyList(), "Tool '$toolName' is not installed yet.", "TOOL_NOT_FOUND")
        }
    }

    private fun missingAccessibility(toolName: String) = ExecutionOutcome(
        toolName = toolName,
        claimedSuccess = false,
        evidence = emptyList(),
        outputSummary = "Accessibility service is off. Turn on 'ROSE Screen & Action Engine' in Studio → Phone → Accessibility.",
        error = "MISSING_PERMISSION"
    )
}
