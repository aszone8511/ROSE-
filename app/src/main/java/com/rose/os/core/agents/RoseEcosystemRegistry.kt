package com.rose.os.core.agents

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class RoseEcosystemRegistry(
    val eventBus: AgentEventBus = AgentEventBus()
) {
    val rootAgent = CoreAgentProfile(
        id = CoreAgentId.ROSE,
        name = "ROSE",
        roleTitle = "Central AI Operating Intelligence",
        description = "Understands your intent, recognizes who is speaking, coordinates FRIDAY, JARVIS, and ULTRON, and manages the entire mobile ecosystem.",
        accentHex = 0xFFFF4D8D,
        secondaryHex = 0xFFFFB3C6,
        personality = "Calm, perceptive, warm, sharply intelligent, never pretends an unverified action succeeded."
    )

    val coreAgents: List<CoreAgentProfile> = listOf(
        CoreAgentProfile(
            id = CoreAgentId.FRIDAY,
            name = "FRIDAY",
            roleTitle = "Fast Action & OS Handler",
            description = "Handles instant commands: launching apps, reading and tapping the screen, Termux scripts, clipboard, notifications, and quick Android actions.",
            accentHex = 0xFF00E5FF,
            secondaryHex = 0xFF7CFFFF,
            personality = "Crisp, ultra-responsive, tactical, zero fluff."
        ),
        CoreAgentProfile(
            id = CoreAgentId.JARVIS,
            name = "JARVIS",
            roleTitle = "Master Planner & Strategist",
            description = "Decomposes complex goals into multi-step plans, picks the right departments and sub-agents, researches solutions, and designs capability upgrades.",
            accentHex = 0xFFFFB300,
            secondaryHex = 0xFFFFE082,
            personality = "Composed, methodical, strategic, deeply analytical."
        ),
        CoreAgentProfile(
            id = CoreAgentId.ULTRON,
            name = "ULTRON",
            roleTitle = "Quality Checker & Final Decision Maker",
            description = "Independently audits outputs, checks real execution evidence, scans external tools for security or hidden costs, and blocks incomplete work.",
            accentHex = 0xFFFF2E4C,
            secondaryHex = 0xFFB0BEC5,
            personality = "Skeptical, exacting, evidence-driven, uncompromising on safety and truth."
        )
    )

    val departments: List<DepartmentSpec> = listOf(
        DepartmentSpec(
            id = "engineering",
            name = "Engineering & IT Systems Team",
            shortName = "Engineering",
            primaryCore = CoreAgentId.JARVIS,
            accentHex = 0xFF38BDF8,
            description = "App development, self-editing codebase, debugging, APIs, Termux scripting, Android integrations, and architecture.",
            expectedHeadcount = 16,
            keywords = setOf("code", "kotlin", "android", "termux", "script", "debug", "bug", "api", "build", "apk", "repo", "self-edit", "git", "engineering", "fix")
        ),
        DepartmentSpec(
            id = "automation",
            name = "Automation & Workflow Team",
            shortName = "Automation",
            primaryCore = CoreAgentId.FRIDAY,
            accentHex = 0xFF00E5FF,
            description = "Background automation, UI reading, screen tapping, app control, scheduled workflows, and cross-app bridges.",
            expectedHeadcount = 12,
            keywords = setOf("tap", "click", "scroll", "screen", "automate", "workflow", "whatsapp", "open", "schedule", "macro", "accessibility", "background")
        ),
        DepartmentSpec(
            id = "research",
            name = "Research & Intelligence Team",
            shortName = "Research",
            primaryCore = CoreAgentId.JARVIS,
            accentHex = 0xFF818CF8,
            description = "Live web research, GitHub & MCP discovery, fact-checking, source verification, and data analysis.",
            expectedHeadcount = 12,
            keywords = setOf("research", "find", "search", "github", "mcp", "compare", "fact", "source", "framework", "news", "web", "discover", "analyze")
        ),
        DepartmentSpec(
            id = "content",
            name = "Content & Social Media Team",
            shortName = "Content",
            primaryCore = CoreAgentId.JARVIS,
            accentHex = 0xFFF472B6,
            description = "Posts, scripts, captions, comments, replies, social management, and content strategy.",
            expectedHeadcount = 10,
            keywords = setOf("post", "caption", "script", "instagram", "youtube", "reel", "tweet", "social", "write", "reply", "comment", "content")
        ),
        DepartmentSpec(
            id = "design",
            name = "Design & Multimedia Team",
            shortName = "Design",
            primaryCore = CoreAgentId.JARVIS,
            accentHex = 0xFFC084FC,
            description = "Visual assets, UI/UX layout, image/photo/video editing workflows, animation, and multimedia concepts.",
            expectedHeadcount = 10,
            keywords = setOf("design", "ui", "ux", "image", "photo", "video", "edit", "logo", "animation", "theme", "color", "poster", "thumbnail")
        ),
        DepartmentSpec(
            id = "marketing",
            name = "Marketing, SEO & Ads Team",
            shortName = "Marketing",
            primaryCore = CoreAgentId.JARVIS,
            accentHex = 0xFF34D399,
            description = "Growth strategies, SEO, audience building, campaign concepts, performance tracking, and analytics.",
            expectedHeadcount = 10,
            keywords = setOf("seo", "marketing", "ads", "campaign", "growth", "audience", "funnel", "analytics", "ranking", "keyword", "traffic")
        ),
        DepartmentSpec(
            id = "commercial",
            name = "Commercial & Business Team",
            shortName = "Business",
            primaryCore = CoreAgentId.JARVIS,
            accentHex = 0xFFFBBF24,
            description = "Lead research, outreach drafts, proposals, pricing strategy, client research, and business operations.",
            expectedHeadcount = 10,
            keywords = setOf("client", "lead", "proposal", "pricing", "business", "outreach", "sales", "pitch", "deal", "startup", "revenue")
        ),
        DepartmentSpec(
            id = "rnd",
            name = "Product & R&D Team",
            shortName = "Product & R&D",
            primaryCore = CoreAgentId.JARVIS,
            accentHex = 0xFFA78BFA,
            description = "Designing new ROSE capabilities, experimenting with free local models, evaluating architectures, and prototyping upgrades.",
            expectedHeadcount = 8,
            keywords = setOf("upgrade", "feature", "experiment", "prototype", "idea", "roadmap", "improve", "model", "r&d", "innovation", "benchmark")
        ),
        DepartmentSpec(
            id = "finance_legal",
            name = "Finance & Legal Team",
            shortName = "Finance & Legal",
            primaryCore = CoreAgentId.ULTRON,
            accentHex = 0xFFFB7185,
            description = "Expense tracking, budgeting, invoice drafting, license checking, compliance, privacy, and security reviews.",
            expectedHeadcount = 6,
            keywords = setOf("expense", "budget", "invoice", "money", "cost", "free", "license", "legal", "privacy", "security", "audit", "compliance")
        ),
        DepartmentSpec(
            id = "memory_admin",
            name = "Memory, Admin & Knowledge Team",
            shortName = "Memory & Admin",
            primaryCore = CoreAgentId.ROSE,
            accentHex = 0xFF2DD4BF,
            description = "Long-term memory, personal habits, app layout knowledge, files, calendar, notifications, and proactive recommendations.",
            expectedHeadcount = 6,
            keywords = setOf("remember", "memory", "routine", "habit", "calendar", "reminder", "note", "file", "notification", "organize", "preference", "morning")
        )
    )

    val subAgents: List<SubAgentProfile> = buildSubAgents()

    private val lock = Any()
    private val statusMap = mutableMapOf<String, AgentNodeStatus>()
    private val _statusesFlow = MutableStateFlow<Map<String, AgentNodeStatus>>(emptyMap())
    val statusesFlow: StateFlow<Map<String, AgentNodeStatus>> = _statusesFlow.asStateFlow()

    init {
        val allIds = listOf(rootAgent.id.nodeId) +
            coreAgents.map { it.id.nodeId } +
            subAgents.map { it.id }
        allIds.forEach { id -> statusMap[id] = AgentNodeStatus(agentId = id) }
        _statusesFlow.value = statusMap.toMap()
    }

    fun subAgentsForDepartment(departmentId: String): List<SubAgentProfile> =
        subAgents.filter { it.departmentId == departmentId }

    fun departmentById(departmentId: String): DepartmentSpec? =
        departments.firstOrNull { it.id == departmentId }

    fun coreAgent(id: CoreAgentId): CoreAgentProfile =
        if (id == CoreAgentId.ROSE) rootAgent else coreAgents.first { it.id == id }

    fun agentState(agentId: String): AgentNodeStatus {
        synchronized(lock) {
            return statusMap[agentId] ?: AgentNodeStatus(agentId = agentId)
        }
    }

    fun updateAgentState(
        agentId: String,
        state: AgentRuntimeState,
        taskLabel: String,
        progress: Float = if (state == AgentRuntimeState.DONE) 1f else 0f,
        fromNodeId: String = CoreAgentId.ROSE.nodeId
    ) {
        synchronized(lock) {
            statusMap[agentId] = AgentNodeStatus(
                agentId = agentId,
                state = state,
                currentTask = taskLabel,
                progress = progress.coerceIn(0f, 1f),
                lastUpdatedMs = System.currentTimeMillis()
            )
            _statusesFlow.value = statusMap.toMap()
        }
        eventBus.emit(fromNodeId = fromNodeId, toNodeId = agentId, label = taskLabel, state = state)
    }

    fun resetAllToIdle() {
        synchronized(lock) {
            statusMap.keys.toList().forEach { id ->
                statusMap[id] = AgentNodeStatus(agentId = id, state = AgentRuntimeState.IDLE)
            }
            _statusesFlow.value = statusMap.toMap()
        }
    }

    fun activeCount(): Int = synchronized(lock) {
        statusMap.values.count { it.state == AgentRuntimeState.THINKING || it.state == AgentRuntimeState.EXECUTING }
    }

    fun suggestDepartmentForPrompt(prompt: String): DepartmentSpec {
        val tokens = prompt.lowercase()
            .replace(Regex("[^a-z0-9&\\s-]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        val normalized = prompt.lowercase()

        return departments.maxByOrNull { dept ->
            dept.keywords.count { kw ->
                if (kw.contains("-") || kw.contains("&")) normalized.contains(kw) else tokens.contains(kw) || normalized.contains(kw)
            }
        }?.takeIf { dept ->
            dept.keywords.any { kw -> normalized.contains(kw) }
        } ?: departments.first { it.id == "research" }
    }

    private fun buildSubAgents(): List<SubAgentProfile> {
        val specs = mapOf(
            "engineering" to listOf(
                "Architect Alpha" to "System Architecture Lead",
                "Kotlin Core" to "Android Kotlin Developer",
                "Compose Craft" to "Jetpack Compose Engineer",
                "Self-Edit Sentinel" to "Codebase Patch & Branch Agent",
                "Debug Tracer" to "Crash & Stacktrace Debugger",
                "Termux Shell" to "Termux Script Engineer",
                "API Integrator" to "REST & OpenAPI Connector",
                "MCP Builder" to "MCP Server Developer",
                "Gradle Runner" to "Build & CI Pipeline Agent",
                "SQLite Steward" to "Local Database Engineer",
                "Crypto Guard" to "Keystore & Auth Engineer",
                "Network Watch" to "HTTP & Offline Sync Engineer",
                "Test Forge" to "Unit & Verification Test Engineer",
                "Rollback Keeper" to "Git Recovery & Backup Agent",
                "Perf Profiler" to "Memory & Battery Optimizer",
                "Bridge Smith" to "Android Intent & IPC Specialist"
            ),
            "automation" to listOf(
                "Screen Reader" to "Accessibility Tree Inspector",
                "Tap Pilot" to "Gesture & Click Executor",
                "Scroll Scout" to "List & Feed Navigator",
                "Text Typist" to "Safe Input & Form Filler",
                "App Mapper" to "App Layout Learner",
                "Flow Builder" to "Multi-Step Macro Composer",
                "Cron Keeper" to "Scheduled Task Coordinator",
                "Intent Express" to "Background Intent Launcher",
                "Notify Handler" to "Notification Action Automator",
                "Clip Relay" to "Clipboard & Share Automator",
                "Retry Strategist" to "Fallback Automation Agent",
                "Speed Tuner" to "Automation Latency Optimizer"
            ),
            "research" to listOf(
                "Repo Hunter" to "GitHub Repository Scout",
                "MCP Scout" to "MCP Directory Discoverer",
                "Skill Seeker" to "Agent Skills Finder",
                "Doc Reader" to "README & Architecture Analyst",
                "Fact Checker" to "Cross-Source Verifier",
                "Trend Radar" to "Open-Source Release Tracker",
                "License Clerk" to "FOSS License Analyst",
                "Model Scout" to "Free LLM & Ollama Tracker",
                "Deep Synthesizer" to "Multi-Source Summarizer",
                "Price Watcher" to "Free-Tier Quota Checker",
                "API Explorer" to "Public API Discoverer",
                "Signal Filter" to "Relevance & Quality Ranker"
            ),
            "content" to listOf(
                "Hook Writer" to "Opening Hook Strategist",
                "Script Smith" to "Short-Form Video Scripter",
                "Caption Crafter" to "Social Caption Writer",
                "Thread Weaver" to "Long-Form Post Structurer",
                "Reply Voice" to "Comment & DM Responder",
                "Calendar Planner" to "Posting Schedule Planner",
                "Tone Matcher" to "Brand Voice Adapter",
                "Idea Bank" to "Topic & Angle Generator",
                "Polish Desk" to "Copy Editor & Proofreader",
                "Repurpose Hub" to "Cross-Platform Adapter"
            ),
            "design" to listOf(
                "HUD Visionary" to "Sci-Fi UI Director",
                "Motion Pulse" to "Animation & Transition Artist",
                "Orbital Grid" to "Layout & Spacing Architect",
                "Palette Keeper" to "Color & Contrast Designer",
                "Prompt Artist" to "Image Generation Prompter",
                "Photo Lab" to "Photo Editing Workflow Lead",
                "Cut Studio" to "Video Editing Planner",
                "Vector Forge" to "Icon & SVG Designer",
                "Type Master" to "Typography Specialist",
                "Asset Vault" to "Media Asset Organizer"
            ),
            "marketing" to listOf(
                "SEO Mapper" to "Keyword & Intent Strategist",
                "Growth Loop" to "Organic Growth Planner",
                "Audience Lens" to "Persona & Reach Analyst",
                "Ad Architect" to "Campaign Concept Designer",
                "Copy Tester" to "A/B Variant Strategist",
                "Link Scout" to "Distribution & Outreach Lead",
                "Metric Pulse" to "KPI & Analytics Tracker",
                "Funnel Guide" to "Conversion Flow Optimizer",
                "Launch Desk" to "Product Launch Coordinator",
                "Audit Lens" to "Visibility Audit Specialist"
            ),
            "commercial" to listOf(
                "Lead Miner" to "Prospect Discovery Agent",
                "Client Dossier" to "Company Research Specialist",
                "Cold Drafter" to "Outreach Message Writer",
                "Proposal Forge" to "Proposal Document Builder",
                "Pricing Strategist" to "Offer & Margin Planner",
                "Pipeline Keeper" to "CRM Follow-Up Tracker",
                "Competitor Watch" to "Market Position Analyst",
                "Ops Planner" to "Business Workflow Coordinator",
                "Pitch Coach" to "Presentation Deck Planner",
                "Partner Scout" to "Collaboration Finder"
            ),
            "rnd" to listOf(
                "Capability Gap" to "Missing Feature Detector",
                "Edge Lab" to "On-Device AI Experimenter",
                "Voice Lab" to "Wake-Word & Speaker ID R&D",
                "Vision Lab" to "Camera Context Experimenter",
                "Eval Harness" to "Agent Benchmark Runner",
                "Skill Inventor" to "Autonomous Skill Creator",
                "Prompt Evolver" to "Workflow Self-Optimizer",
                "Spec Writer" to "Feature Prototype Designer"
            ),
            "finance_legal" to listOf(
                "Expense Tracker" to "Daily Spend Categorizer",
                "Budget Guard" to "Zero-Cost Enforcement Agent",
                "Invoice Maker" to "Invoice & Receipt Drafter",
                "Privacy Counsel" to "Permission & Privacy Auditor",
                "License Shield" to "OS License Compliance Checker",
                "Risk Assessor" to "Security & Cost Evaluator"
            ),
            "memory_admin" to listOf(
                "Long-Term Vault" to "Persistent Memory Curator",
                "Habit Observer" to "Routine & Pattern Learner",
                "App Knowledge" to "UI Map & Path Archivist",
                "File Steward" to "Device File Organizer",
                "Calendar Aid" to "Schedule & Reminder Keeper",
                "Proactive Pulse" to "Contextual Suggestion Engine"
            )
        )

        val result = mutableListOf<SubAgentProfile>()
        for (dept in departments) {
            val entries = specs.getValue(dept.id)
            require(entries.size == dept.expectedHeadcount) {
                "Department ${dept.id} expected ${dept.expectedHeadcount} agents but got ${entries.size}"
            }
            entries.forEachIndexed { idx, (name, role) ->
                result.add(
                    SubAgentProfile(
                        id = "${dept.id}-${idx + 1}",
                        name = name,
                        role = role,
                        departmentId = dept.id,
                        coreParent = dept.primaryCore,
                        assignedTools = defaultToolsFor(dept.id),
                        assignedSkills = defaultSkillsFor(dept.id)
                    )
                )
            }
        }
        return result
    }

    private fun defaultToolsFor(departmentId: String): List<String> = when (departmentId) {
        "engineering" -> listOf("github_inspect", "termux_run", "self_edit_draft", "mcp_call")
        "automation" -> listOf("open_app", "read_screen", "tap_element", "scroll_screen", "type_text", "clipboard")
        "research" -> listOf("github_search", "repo_readme", "web_fetch", "mcp_list")
        "memory_admin" -> listOf("memory_read", "memory_write", "calendar_read", "notifications_read")
        "finance_legal" -> listOf("security_audit", "expense_log", "license_check")
        else -> listOf("ai_reason", "memory_read", "skill_load")
    }

    private fun defaultSkillsFor(departmentId: String): List<String> = when (departmentId) {
        "engineering" -> listOf("skill-creator", "termux-bridge")
        "automation" -> listOf("android-ui-navigator")
        "research" -> listOf("github-repo-evaluator")
        else -> emptyList()
    }
}
