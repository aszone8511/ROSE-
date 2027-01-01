# ROSE OS — Multi-Agent Collaboration & Single-Personality Architecture

> **Design Goal:** Evolve ROSE from a single-LLM keyword router + passive UI dot registry into an **event-driven, dependency-aware multi-agent ecosystem** where **specialist agents collaborate internally** and **ROSE is the sole user-facing voice and personality**.
> **Budget & Platform Constraint:** 100% free/open-source tooling, \$0 API budget, Android `minSdk 26` / `targetSdk 35`, zero fabricated autonomous chatter.

---

## 1. Layered System Architecture

```mermaid
flowchart TD
    User["User (Voice / Overlay / Talk UI)"] <--> RoseFacade["ROSE Facade\n(Single Personality + RoseResponseComposer)"]
    RoseFacade --> SpeakerGW["RoseSpeakerGateway\n(Sole TTS Entrypoint + speak_replies Policy)"]
    RoseFacade --> CoreOrch["Core Orchestrator\n(Session, Auth, Steering, Cancellation)"]
    CoreOrch --> SecGate["Central PermissionPolicy & Biometric Gate\n(Fail-Closed · Safe / Sensitive / Destructive / Unsupported)"]
    CoreOrch --> Planner["Dynamic DAG Planner\n(TaskPlan + TaskNodes + dependsOn)"]
    Planner --> Executor["PlanExecutor\n(State Machine · Parallel Ready Nodes · Replan)"]
    Executor <--> Bus["AgentMessageBus + CollaborationGovernor\n(Structured Protocol · Dedup · Hop/Budget Caps)"]
    Bus <--> Specialists["Specialist Agent Runtime (8 Active Roles\nMapped to Existing 10 Departments / 100 Profiles)"]
    Specialists --> ModelReg["ModelRegistry\n(Per-Agent Config · VaultKeyRef · Fallback Audit)"]
    Executor --> ToolReg["ToolRegistry\n(Typed Inputs/Outputs · Timeouts · Permission Tier)"]
    ToolReg --> Android["Android Bridges\n(Accessibility · Files · Media · Termux · MCP · Web)"]
    Executor --> Verifiers["Independent EvidenceVerifiers\n(Disk stat · Package check · Settings read · URL check)"]
    Verifiers --> Bus
    CoreOrch --> MemStore["Structured MemoryStore\n(Conversation · Preferences · Facts · Projects · Tasks · Approved)"]
    Bus -.->|"Real Events Only"| WorldUI["Office & Neural Galaxy UI\n(No Demo Injection)"]
```

### Core Architectural Decision: Real Specialist Runners Over 100 Fake Loops

Currently `RoseEcosystemRegistry` defines **100 `SubAgentProfile` metadata entries** (`RoseEcosystemRegistry.kt:232-377`), and `RoseOrchestrator` simply grabs `.take(3)` to light up dots (`RoseOrchestrator.kt:466-482`). Running 100 independent LLM contexts on a smartphone with free-tier quotas is neither affordable nor useful.

Instead, we preserve the existing 10-department taxonomy (zero destructive deletion!) and back it with **8 genuinely executable Specialist Agent Runners**, each with its own `AgentModelConfig`, scoped tools, system instructions, and `AgentMessage` handler:

| Specialist Runner ID | Department(s) Served | Real Responsibilities | Default Capability Needs |
|---|---|---|---|
| `planner` | Product & R&D / Strategy (ex-JARVIS role) | Intent analysis, multi-step DAG decomposition, replanning on failure/steering | `REASONING`, `LONG_CONTEXT` |
| `researcher` | Research & Intelligence | Web/GitHub discovery, source comparison, fact extraction, citation tracking | `REASONING`, `TOOL_CALLING` |
| `coder` | Engineering & IT Systems | HTML/CSS/JS/Kotlin/script generation, debugging, Termux diff/self-edit drafts | `CODING`, `TOOL_CALLING` |
| `automation` | Automation & Workflow (ex-FRIDAY OS role) | App launch, Accessibility read/tap/scroll/swipe, media/volume/brightness, clipboard | `FAST_LATENCY`, `TOOL_CALLING` |
| `vision` | Design & Multimedia | Camera frames & on-demand screen capture analysis, UI layout comprehension | `VISION` |
| `memory_docs` | Memory, Admin & Knowledge + Content/Commercial | Structured memory CRUD, document creation/organization, project folders, briefs | `FAST_LATENCY`, `LONG_CONTEXT` |
| `security` | Finance & Legal (risk/privacy) | Permission evaluation, extension/MCP risk review, command safety, secret scrubbing | `REASONING` |
| `verifier` | Quality Gate (ex-ULTRON role) | Independent post-execution evidence verification, contradiction checks, approval/rework | `REASONING`, `FAST_LATENCY` |

Existing sub-agent profiles inside each department remain inspectable roster metadata mapped to the runner that executes their work, **clearly labeled in UI** as *assigned capability role* vs *active LLM runner* — never faking 100 live LLM threads.

---

## 2. Structured Internal Communication Protocol (`AgentMessage`)

Replaces the passive 5-field `AgentFlowEvent` in `AgentEventBus.kt:8-51` with a typed, routed, auditable protocol:

```kotlin
enum class MessageType {
    TASK_REQUEST,      // Orchestrator/Agent asks specialist to perform a TaskNode
    HANDOFF,           // Transfers ownership + artifact reference to next agent
    FINDINGS,          // Research/data result shared with planner/writer/verifier
    REVIEW_REQUEST,    // Asks security or verifier to inspect artifact/action
    CHALLENGE,         // Specialist flags missing evidence, contradiction, or risk
    ERROR_REPORT,      // Reports failure + error code + suggested fallback
    DEPENDENCY_READY,  // Signals downstream TaskNodes that upstream output is verified
    COMPLETION,        // Final verified node result back to Orchestrator
    ESCALATION         // Cannot recover autonomously; needs owner decision/auth
}

enum class MessagePriority { LOW, NORMAL, HIGH, CRITICAL }
enum class DeliveryStatus { QUEUED, DELIVERED, PROCESSING, ANSWERED, FAILED, DROPPED_BUDGET, DEDUPLICATED, CANCELLED }

data class AgentMessage(
    val messageId: String,
    val taskId: String,
    val parentMessageId: String? = null,
    val sender: String,                // e.g. "researcher"
    val recipient: String,             // e.g. "planner", "security", "orchestrator", or "*"
    val messageType: MessageType,
    val contextRef: String? = null,    // pointer to TaskArtifact / workspace path / memory ID (never raw API keys!)
    val summary: String,               // concise structured payload (<= 1,500 chars)
    val metadata: Map<String, String> = emptyMap(),
    val priority: MessagePriority = MessagePriority.NORMAL,
    val timestampMs: Long = System.currentTimeMillis(),
    val expectedResponse: Boolean = false,
    val status: DeliveryStatus = DeliveryStatus.QUEUED,
    val hopCount: Int = 0,
    val ttlMs: Long = 60_000L
)
```

### CollaborationGovernor (Anti-Loop & Free-Tier Budget Safety)

Every message routed through `AgentMessageBus` passes these deterministic guards **before** waking any LLM agent:

1. **Idle Silence:** Zero agent-to-agent LLM calls happen when no active `TaskPlan` or explicit scheduled `WorkManager` job is running.
2. **Hop Limit:** `hopCount > 5` → rejected as `DROPPED_BUDGET` and escalated to Orchestrator.
3. **Per-Task Message & Model-Call Cap:** Default max `20` messages and `8` LLM calls per user task (configurable in Studio).
4. **Deduplication:** `SHA-256(taskId + sender + recipient + messageType + normalizedSummary)` suppresses duplicate loops within a 60-second window.
5. **Cancellation Propagation:** Canceling `taskId` immediately cancels active coroutines, clears queued messages for that task, and emits a terminal `CANCELLED` state event.
6. **Secret Redaction:** Regex scrubber strips key-like tokens (`sk-or-`, `AIza`, `gsk_`, `nvapi-`, Bearer strings) from `summary` and `metadata` before storage, UI broadcast, or sending to another agent.
7. **Conflict Resolution:** If `verifier` or `security` sends `CHALLENGE`, the contested node cannot transition to `DONE`. Planner gets at most `1` revision cycle before returning `ESCALATION` to ROSE for owner input.

---

## 3. Dynamic DAG Planning & Execution Engine

Handles multi-step natural-language requests without hardcoding sentences.

### Example Walkthrough
User says: *"Find some good AI development tools, compare their capabilities, save the best options in a document and organize that document in my project folder."*

```mermaid
sequenceDiagram
    participant U as User
    participant R as ROSE Facade
    participant O as Orchestrator
    participant P as Planner
    participant Res as Researcher
    participant Sec as Security
    participant Doc as Memory/Docs
    participant V as Verifier

    U->>R: Multi-step request
    R->>O: Create TaskRun (taskId)
    O->>P: TASK_REQUEST (decompose goal)
    P-->>O: TaskPlan DAG (n1 -> n2 -> n3 -> n4 -> n5)
    O->>Res: n1: Discover AI dev tools (github_search / web_fetch)
    Res-->>O: FINDINGS (artifact: tools_raw.json, sources)
    par Parallel review
        O->>Sec: n2a: Audit licenses / paid hints
        O->>P: n2b: Compare capabilities & shortlist
    end
    Sec-->>O: REVIEW_REQUEST response (free/OSS flags)
    P-->>O: FINDINGS (artifact: comparison.md draft)
    O->>Doc: n3: file_write("ai_dev_tools.md")
    O->>Doc: n4: file_mkdir("projects/rose") + file_move(...)
    O->>V: n5: Verify file exists, non-empty, right folder, valid URLs
    V-->>O: COMPLETION (verified=true, disk stat evidence)
    O->>R: Internal summary + verified artifact paths
    R->>U: "Done. I compared 6 free tools, saved the summary to projects/rose/ai_dev_tools.md, and verified it's there."
```

### Schema: `TaskPlan` & `TaskNode`

```kotlin
data class TaskNode(
    val nodeId: String,
    val title: String,
    val assignedAgent: String,           // specialist runner ID
    val toolName: String? = null,        // optional direct tool
    val toolArgs: Map<String, String> = emptyMap(),
    val dependsOn: List<String> = emptyList(),
    val inputArtifactKeys: List<String> = emptyList(),
    val outputArtifactKey: String? = null,
    val verifierKind: VerifierKind = VerifierKind.NONE,
    val maxRetries: Int = 1,
    val fallbackStrategy: FallbackStrategy = FallbackStrategy.ASK_PLANNER,
    val status: NodeStatus = NodeStatus.PENDING
)

data class TaskPlan(
    val taskId: String,
    val goal: String,
    val nodes: List<TaskNode>,
    val revision: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis()
)
```

### Execution Rules
1. **Strict Fast-Path vs Planner:** Only unambiguous exact/short device commands (e.g., exact `"back"`, `"home"`, `"battery"`, pure arithmetic `^[0-9+\-*/().\s×÷]+$`, or explicit `"open <installed-exact-app>"`) bypass the planner. Everything else goes through the LLM `planner` (with structured JSON + balanced-brace/schema validation).
2. **DAG Validation:** Reject plans with cycles, unknown `dependsOn` IDs, unknown agent IDs, or unauthorized tools **before** executing a single step.
3. **Permission Tier Classification (`ToolRegistry`):**
   - `SAFE`: `time_date`, `calculate`, `device_status`, `file_list`, `file_read`, `web_fetch` (HTTPS public), `github_search`, `proactive_brief`
   - `SENSITIVE` (guest-blocked / owner-confirmed as policy dictates): `open_app`, `read_screen`, `tap_element`, `scroll_screen`, `type_text`, `clipboard_read/write`, `notifications_read`, `file_write`, `file_mkdir`, `file_move`, `camera_vision`, `screen_screenshot`, `mcp_call`
   - `DESTRUCTIVE` (explicit owner `BiometricPrompt` required): `file_delete`, `termux_run`, `self_edit`, `install_external_tool`, `activate_high_risk_extension`, `security_settings`
   - `UNSUPPORTED` (honestly declined with practical alternative): unknown tool names (fail-closed!), `FLAG_SECURE` screen reads, privileged OS actions without root.
4. **Dynamic Replanning:** If a user steers mid-task (`drainSteering()`) or a node fails past `maxRetries`, `PlanExecutor` feeds completed `TaskArtifact`s + the new update back to `planner` to amend remaining `PENDING` nodes — never throwing away already-verified work.
5. **Independent Evidence Verification (`EvidenceVerifier`):**
   - `FILE_EXISTS_AND_NONEMPTY`: Re-stats canonical path inside `WorkspaceFileStore` (`exists && isFile && length > 0`).
   - `FILE_LOCATION`: Confirms destination path exists and source path no longer exists after `file_move`.
   - `APP_FOREGROUND`: Checks `RoseAccessibilityService.rootInActiveWindow?.packageName` matches expected package after short delay (or explicitly marks *"launch intent sent — Accessibility off, cannot confirm foreground"*).
   - `SETTING_VALUE`: Re-reads `AudioManager` / `Settings.System` value to prove change landed.
   - `SOURCES_PRESENT`: Confirms URLs came from actual `github_search`/`web_fetch` tool outputs in this `taskId` (prevents hallucinated links).
6. **File Overwrite Guard:** Before `file_write` overwrites an existing file, write a timestamped backup under `.history/` (or ask confirmation when content shrinks drastically) so user files aren't destroyed silently.

---

## 4. Single User-Facing Personality & `CommunicationPolicy`

```
Agent ──► Agent             (Internal AgentMessage only — ZERO TTS, ZERO notifications)
Agent ──► Orchestrator      (Internal TaskNode updates — ZERO TTS)
Orchestrator ──► ROSE       (Internal VerifiedOutcome + optional Error/Escalation)
ROSE ──► User               (ONLY caller of VoiceEngine.speak() & chat response composer)
```

### `RoseResponseComposer` Rules
1. **Sole TTS Gateway:** Move `VoiceEngine.speak()` behind an `internal` `RoseSpeakerGateway` callable **only** by `RoseResponseComposer` (plus the explicit manual Diagnostics test button in Studio). Remove all direct `voiceEngine.speak(...)` calls from `RoseVoiceService`, `RoseApplication`, and `MainActivity`.
2. **Respect Mute Setting Everywhere:** Both foreground (`MainActivity`) and background (`RoseApplication.dispatchWakeCommand`) consult `speak_replies` preference before speaking.
3. **Zero Internal Jargon Leaks:** Strip/transform internal prefixes (`ULTRON Approved:`, `ULTRON Blocked/Rework:`, `FRIDAY`, `JARVIS`, `taskId`, node IDs) before composing the user reply:
   - *Before:* `"Saved index.html (4120 bytes).\n\nULTRON Approved: 2 verified evidence item(s)."`
   - *After:* `"Done — I saved index.html and verified it's ready to preview."`
   - *Failure before:* `"Action not verified: ... ULTRON Blocked/Rework: Missing real verification evidence"`
   - *Failure after:* `"I couldn't confirm that worked because Accessibility is turned off. Turn it on in Studio → Phone if you want me to read the screen."`
4. **Concise by Default:** For TTS output, summarize long Markdown/tables to 1–2 natural sentences (*"Done. I found 5 tools, saved the comparison to your project folder, and verified the file."*) while rendering full structured detail visually in `Talk` / Overlay.
5. **No Repetitive Acknowledgements:** Don't emit `"ULTRON online."` or `"JARVIS is listening."` greetings. Wake acknowledgement (if user enables optional chime or voice reply) is a single calm ROSE cue (silent visual orb glow by default).
6. **Single Sender Identity in UI & Notifications:** Notifications always come from `"ROSE"`, never `"JARVIS replied"` or `"ULTRON replied"`. `Talk` displays ROSE as the assistant persona, with an optional collapsed **"Behind the scenes (N steps · M models)"** chip to inspect the real `AgentMessage` trace when curious.

---

## 5. Structured Memory Architecture

Upgrade `RoseDatabaseHelper` (DB v4) from flat `memories(category, content)` to typed, searchable memory categories with **secret-rejection filtering** (`SecretScrubber` blocks saving API keys/passwords/OTPs as memories):

- `CONVERSATION` — short-term per-session context (strictly segregated by `is_guest` / `session_owner_id`).
- `PREFERENCE` — user communication style, formatting, defaults.
- `FACT` — stable user-approved facts.
- `PROJECT` — ongoing projects, workspace folder paths, goals.
- `TASK_RECORD` — summarized verified outcomes of past multi-step tasks.
- `APPROVED_EXPLICIT` — pinned memories explicitly confirmed by the owner.

Use SQLite FTS5 (if supported on `minSdk 26` system SQLite; else indexed token `LIKE` fallback with BM25-style ranking in Kotlin — zero paid vector DB needed!) to retrieve relevant memories per task instead of blindly dumping the newest 5 rows.
