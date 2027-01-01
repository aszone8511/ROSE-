# ROSE OS — Source-Code-Level Problem Audit

> **Scope:** Read-only investigation of `aszone8511/ROSE-` at commit `b050447` (`v8.0.0-nova1`, `versionCode = 9`).
> **Codebase Snapshot:** 39 Kotlin main source files, 17 JVM unit test files (`1,766` lines, `62` passing tests), 0 Compose UI / instrumented tests.
> **Zero source code modifications** were made during this audit. All findings are grounded in direct source inspection and cite exact file paths and line numbers.

---

## Executive Summary & Truthfulness Matrix

| # | Problem Area | Current Reality | Severity | Primary Root Cause |
|---|---|---|---|---|
| 1 | Per-Agent Model Independence | **Not implemented** — one global `AiRouter` & `preferredProviderId` shared across every agent | **High** | `RoseApplication.kt:293-297`, `AiRouter.kt:17-29`, `RoseOrchestrator.kt:650` |
| 2 | Multi-Step Autonomous Execution | **Partial / Brittle** — 267-line keyword router + 4-round single-tool sequential loop; no DAG planner or `file_move` | **Critical** | `RoseOrchestrator.kt:127-394`, `AgenticToolLoop.kt:60,126-342` |
| 3 | Silent Wake-Word Detection | **Broken UX** — destroys/restarts `SpeechRecognizer` every `280ms–1200ms`, triggering OS mic chimes (~1 Hz beep) | **Critical** | `VoiceAndSpeakerEngine.kt:442-513` |
| 4 | Cross-App & Background Integration | **Partial** — passive auto-hiding toast pill only; no interactive floating orb, screenshot vision, media/volume/brightness, or `TileService` | **High** | `VoiceAndSpeakerEngine.kt:572-636`, `RoseAccessibilityService.kt:49-170`, `AndroidToolExecutor.kt` |
| 5 | Office & Neural Galaxy Maturity | **Toy / Demo-oriented** — dot-grid bays, `Demo Flow` resets real agent state, unlabeled spinning spheres, no projects/tasks/docs/models | **High** | `VirtualOfficeScreen.kt:122-328`, `GalaxyStructureScreen.kt:82,191-297` |
| 6 | Background Agent Collaboration | **Simulated / Disconnected** — 100 sub-agents are static metadata; `AgentEventBus` is a passive UI log with no messaging or dispatcher | **High** | `RoseEcosystemRegistry.kt:232-377`, `AgentEventBus.kt:8-51`, `RoseOrchestrator.kt:466-482` |
| 7 | Single User-Facing Personality (ROSE) | **Violated** — `FRIDAY`, `JARVIS`, and `ULTRON` speak directly, notifications use agent names, raw `ULTRON Approved:` text goes to TTS, and `speak_replies` is bypassed in background | **Critical** | `VoiceAndSpeakerEngine.kt:546-553,690`, `RoseOrchestrator.kt:543,553`, `RoseApplication.kt:215` |

### End-to-End Execution Flow Audit

| Flow | Trace | Status | Where It Breaks |
|---|---|---|---|
| **Voice wake (cross-app)** | `RoseVoiceService.startWakeRecognizerLoop()` → `SpeechRecognizer` → `SelectiveResponseGate.shouldRespond()` → `RoseApplication.dispatchWakeCommand()` → `RoseOrchestrator.handleMessage()` → `voiceEngine.speak()` | **Broken / Noisy** | Endless `280ms–1200ms` restart chimes; false wakes mid-sentence; `JARVIS`/`FRIDAY`/`ULTRON` greet directly; background path ignores `speak_replies`, has no `onProgress`, no `drainSteering`, no `strongAuthConfirmed`. |
| **Complex natural-language task** | `MainActivity.handlePrompt()` → `RoseOrchestrator.classifyIntent()` → `AgenticToolLoop.run()` (max 4 rounds) → `AndroidToolExecutor.execute()` → `UltronVerifier.verify()` | **Partial / Brittle** | Keyword fast-paths hijack normal sentences (`open`, `install`, `audit`, dates); single-tool sequential loop; no `dependsOn` DAG; no sub-agent delegation; `UltronVerifier` trusts `claimedSuccess` instead of re-checking state; missing `file_move`/`web_search`/`media_control`/`McpJsonRpcClient.callTool()`. |
| **HTML build → live preview** | `Talk` prompt → `AgenticToolLoop` (`file_write`) or `WorkspaceFileExtractor.extractFromMarkdown()` → `WorkspaceFileStore.writeFile()` → `HtmlPreviewOverlay` | **Working (with gap)** | Works for single HTML/CSS/JS bundles, but silent overwrite guard is missing and auto-extracted files skip `UltronVerifier` (`RoseOrchestrator.kt:685-717`). |
| **Guest Lock isolation** | `LockScreenActivity` → `RoseApplication.enterGuestLockSession()` → `MainActivity` `isGuestLocked` filter → `PermissionPolicy.isAllowed()` | **Leaky** | `chat_messages` SQLite table has no session/owner column (`RoseDatabaseHelper.kt:152-163`), so guest chats persist into owner history on restart/unlock (`MainActivity.kt:353,423,494`). |
| **Extension discovery → use** | `MarketplaceScreen` → `GitHubRepoClient` / `McpJsonRpcClient.listTools()` → `SecurityAuditor` → `CapabilityMarketplaceStore` → SQLite | **Partial** | `McpJsonRpcClient.callTool()` (`ExtensionsEngine.kt:456-474`) is never wired into `AndroidToolExecutor`; `SecurityAuditor` only regex-scans first 2,000 chars of README; `HIGH` risk items can be activated without biometric confirmation. |
| **Termux self-edit** | `StudioMemoryTab` → `MainActivity` `BiometricPrompt` → `TermuxBridge.dispatchCommand()` → `TermuxResultReceiver` → `MainActivity` chat | **Working (requires device Termux)** | Runs `bash -lc` safely behind `BiometricPrompt` and `exported="false"` receiver, but `TermuxResultReceiver` only keeps the latest result in memory (`TermuxBridge.kt:30`) with no correlation ID. |

---

## Improvement 1 — Independent AI Models for Specialist Agents (`HIGH`)

- **What currently happens:** Every core agent (`ROSE`, `FRIDAY`, `JARVIS`, `ULTRON`) and every department call hits the exact same cloud provider and model chosen globally in Studio (`preferred_provider_id`). There is no per-agent system prompt override, temperature, token limit, timeout, retry policy, context limit, or fallback chain.
- **Why it happens:**
  1. `RoseApplication.kt:293-297` builds a single `AiRouter(configs = _cachedProviders.value, transport = transport, preferredProviderId = ...)`.
  2. `AiProviderConfig` (`AiRouter.kt:17-29`) stores one `model` and `fallbackModels` per *provider*, not per *agent*.
  3. `RoseOrchestrator.kt:650` and `AgenticToolLoop.kt:171` call `aiRouter.complete(transcript, systemPrompt)` with no `agentId` or `ModelCapability` requirements.
  4. `callOpenAiCompatible` hardcodes `"temperature": 0.5` (`AiRouter.kt:654`); `callGemini` omits `generationConfig` (no temperature or `maxOutputTokens`) (`AiRouter.kt:724-730`) and does not merge consecutive same-role messages (strict Gemini endpoints reject consecutive `user` turns with HTTP 400).
  5. `StudioAiTab.kt:258` and `CoreAgentWorkspaceScreen.kt:289` only expose a global default switcher (`app.setPreferredProvider(...)`).
  6. `AiRouter.kt:310-327` silently falls back to the next model/provider without returning or persisting which fallback happened or why (`AiCompletionResult` has no `fallbackUsed` or `fallbackReason` field).
  7. Multiple preset model IDs in `FreeProviderPresets.defaults()` (`AiRouter.kt:197-275`) such as `gemini-helium`, `gemini-3.8-flash`, `openai/gpt-oss-120b`, and `nvidia/nemotron-3.5-bolt-e4b` are unverified against current user keys unless `Fetch` succeeds — users cannot rely on hardcoded lists alone.
- **Responsible files:** `RoseApplication.kt:235-298`, `AiRouter.kt:12-395,639-776`, `RoseOrchestrator.kt:97-107,584-682`, `AgenticToolLoop.kt:55-62,171`, `StudioAiTab.kt:53-275`, `CoreAgentWorkspaceScreen.kt:261-295`.
- **What needs to change:** Introduce a `ModelRegistry` with `AgentModelConfig` per specialist agent referencing opaque `VaultKeyRef` IDs (zero secret duplication), capability tags, per-agent parameters, ordered fallback chains, and recorded `ModelRoutingEvent` fallback telemetry. Add `Studio → Agent Models` UI. Normalize Gemini alternating roles and enforce HTTPS + redirect safety. See [MODEL_ROUTING_DESIGN.md](MODEL_ROUTING_DESIGN.md).
- **How it will be tested:** Unit tests with fake `HttpTransport` verifying (a) two agents route to distinct providers/models/temperatures, (b) fallback triggers on 429/503/404 and records a `ModelRoutingEvent`, (c) 401/403 skips model loop and does not leak keys, (d) Gemini consecutive `user` messages are merged, and (e) agents never receive raw API keys. Physical device test: configure two free keys (e.g., Groq + OpenRouter) and confirm real routing logs.
- **Limitations:** Free cloud API tiers have strict RPM/RPD quotas and frequently rotate or deprecate free model IDs. Having two keys from the same provider does **not** guarantee different models or separate org quotas; the UI must distinguish provider accounts from models clearly.

---

## Improvement 2 — Real Intelligence & Multi-Step Autonomous Execution (`CRITICAL`)

- **What currently happens:** ROSE behaves primarily like a fragile regex command matcher for simple actions and a capped 4-round, single-tool-per-turn JSON loop for `JARVIS`. Requests like *"Find good AI dev tools, compare them, save the best options in a document, and organize it in my project folder"* either trigger a wrong fast-path or stall halfway without verifying the document location.
- **Why it happens:**
  1. **Keyword hijacking & precedence bugs in `RoseOrchestrator.classifyIntent()` (`RoseOrchestrator.kt:127-394`):**
     - `RoseOrchestrator.kt:194`: `lower.startsWith("tap ") || lower.startsWith("click ") || lower.startsWith("press ") && !lower.contains("back") && !lower.contains("home")` — `&&` binds tighter than `||`, so `"tap back"` still hits `tap_element`.
     - `RoseOrchestrator.kt:254`: `Regex("\\bopen\\s+[a-z0-9]")` routes normal questions like *"how do I open a business?"* or *"open source AI frameworks"* straight to `open_app`.
     - `RoseOrchestrator.kt:384`: `lower.contains("install")` escalates *"how do I install Python?"* to `INSTALL_EXTERNAL_TOOL` biometric prompt.
     - `RoseOrchestrator.kt:131-139`: `lower.contains("ultron") || lower.contains("audit")` bypasses AI reasoning and runs `audit_integrations` with `RoseCapability.CHAT` (guest-accessible!).
     - `RoseOrchestrator.kt:354` + `SafeMathEvaluator.kt:9-21`: date strings like `"2026-12-31"` parse as `2026 - 12 - 31 = 1983` and hijack the turn to `calculate`.
  2. **No DAG planner or multi-agent decomposition:** `AgenticToolLoop.kt:60,126-342` executes at most 1 tool per LLM call for `maxRounds = 4`. There are no `TaskNode` objects, no `dependsOn` edges, no parallel independent steps, no context-artifact references between steps, and no final synthesis pass when `maxRounds` expires (`lines 327-332`).
  3. **Fragile JSON parsing:** `AgenticToolLoop.extractJsonObject()` (`AgenticToolLoop.kt:381-386`) grabs from the first `{"action":` to `text.lastIndexOf('}')`, so any prose containing `}` after the JSON breaks parsing and falls back to `PlainFallback`.
  4. **Missing critical tools in `AndroidToolExecutor.kt`:** No `file_mkdir`, `file_move`, `file_delete`, `downloads_search`, `web_search` / `web_fetch` (only `github_search`), `media_control`, `volume_set`, `brightness_set`, or `share_file`. And `McpJsonRpcClient.callTool()` (`ExtensionsEngine.kt:456-474`) is **completely unwired** — MCP servers can only be listed, never called!
  5. **Shallow verification:** `UltronVerifier.verify()` (`RoseOrchestrator.kt:70-95`) only checks `claimedSuccess && error.isNullOrBlank() && evidence.isNotEmpty()`. It never independently re-stats a file on disk, verifies its destination folder, checks `rootInActiveWindow.packageName` after `open_app`, or checks citation URLs. Also auto-extracted `file_write` (`RoseOrchestrator.kt:685-717`) bypasses `UltronVerifier` and silently overwrites existing files.
- **Responsible files:** `RoseOrchestrator.kt:70-95,127-394,491-717`, `AgenticToolLoop.kt:55-389`, `SafeMathEvaluator.kt:7-22`, `AndroidToolExecutor.kt:44-458`, `WorkspaceFileStore.kt:26-138`, `ExtensionsEngine.kt:430-475`.
- **What needs to change:** Replace brittle substring routing with a strict-intent fast-path table (explicit commands only) + LLM-driven `TaskPlanner` producing a validated `TaskPlan` DAG (`dependsOn`, retries, fallback tool, verifier spec). Fix balanced-brace JSON parsing (or native tool-calling schemas where supported). Add missing file/org/web/media/MCP tools and independent `EvidenceVerifier` implementations. See [MULTI_AGENT_ARCHITECTURE.md](MULTI_AGENT_ARCHITECTURE.md).
- **How it will be tested:** Unit tests with mocked planner/executors for multi-step dependency ordering (e.g., research → compare → write → move → verify), failure recovery/replan, mid-task steering adaptation, balanced-brace extraction with trailing braces, routing regression tests (`"tap back"`, `"2026-12-31"`, `"open source frameworks"`, `"how do I install Python?"`), and real workspace file-move verification tests.
- **Limitations:** Free small models can struggle with strict JSON/DAG schemas; the planner needs schema validation, repair-retry (max 1), and honest fallback to simpler single-step reasoning when the selected model lacks `TOOL_CALLING` reliability.

---

## Improvement 3 — Silent & Reliable Wake-Word System (`CRITICAL`)

- **What currently happens:** When always-listening mode is turned on, the phone emits an annoying mic beep/chime roughly every second, draining battery and making continuous listening unusable.
- **Why it happens (CONFIRMED ROOT CAUSE):**
  1. `RoseVoiceService.startWakeRecognizerLoop()` (`VoiceAndSpeakerEngine.kt:442-513`) misuses Android's `android.speech.SpeechRecognizer` as a continuous wake-word detector:
     - Every cycle calls `recognizer?.destroy()` and `SpeechRecognizer.createSpeechRecognizer(this)` followed by `startListening(intent)` (`lines 456-507`).
     - On `ERROR_NO_MATCH` / `ERROR_SPEECH_TIMEOUT` it restarts after **`280ms`** (`line 475`).
     - On `onResults` it restarts after **`300ms`** (`line 495`).
     - On `ERROR_RECOGNIZER_BUSY` it restarts after **`900ms`** (`line 476`).
     - On any other error it restarts after **`1200ms`** (`line 481`).
  2. Android's `SpeechRecognizer` backend (Google app / Speech Services by Google) **plays an OS-level earcon chime automatically whenever `startListening()` begins/ends**. There is no reliable `RecognizerIntent` extra to suppress that sound across Android 10–15 OEM ROMs. Looping `startListening()` every `0.3–1.2s` converts a one-shot chime into an endless ~1 Hz beep while hammering CPU, network, and battery.
  3. **No explicit wake-word state machine:** State is scattered across booleans (`_serviceRunning`, `_paused`, `manualListenHold`, `restartPending`, `awaitingFollowUp`, `_isListening`, `_isSpeaking`).
  4. **No user sound-feedback preference:** There is no toggle to keep earcons silent (default) vs opt-in confirmation tone.
  5. **False-positive wake matching:** `SelectiveResponseGate` (`UserSecurity.kt:140-146`) matches `\b(rose|jarvis|friday|ultron)\b` *anywhere* in an utterance (e.g., *"bought a rose"*, *"meeting on Friday"*) and only strips the name at the start of the string.
  6. **Weak voiceprint:** `VoiceEngine.captureVoiceSignature()` (`VoiceAndSpeakerEngine.kt:290-307`) creates only **8 time-domain amplitude bins** (not MFCC/formant/neural speaker embeddings), so speaker matching (`UserSecurity.kt:88-117`) is easily fooled by volume/timing.
  7. **No `AudioFocusRequest` management:** `VoiceEngine.speak()` (`VoiceAndSpeakerEngine.kt:131-150`) speaks directly over music/calls without requesting transient ducking focus.
- **Responsible files:** `VoiceAndSpeakerEngine.kt:52-775`, `UserSecurity.kt:83-169`, `StudioVoiceTab.kt`.
- **What needs to change:** Stop looping `SpeechRecognizer` immediately. Replace with a **2-stage silent pipeline**: (1) silent local `AudioRecord` PCM capture + adaptive VAD energy gate (plus optional open-source offline KWS model pack such as Sherpa-ONNX KWS / Vosk small — \$0, opt-in download) with zero chimes; (2) invoke `SpeechRecognizer` **only once** after wake detection or manual orb/button tap. Add explicit 7-state `WakeWordStateMachine`, optional sound feedback toggle (default `OFF`), `AudioFocusRequest`, and stricter boundary-anchored `SelectiveResponseGate`. See [BACKGROUND_EXECUTION_DESIGN.md](BACKGROUND_EXECUTION_DESIGN.md).
- **How it will be tested:** JVM unit tests for all 7 state-machine transitions, backoff caps, VAD noise-floor adaptation, and boundary-anchored wake phrase tests. Emulator/physical-device verification: run standby for 5 minutes with zero audible beeps, measure CPU/battery delta via Android Studio Profiler or `dumpsys batterystats`, verify single beep-free handoff to command capture on wake/tap.
- **Limitations:** Android does not allow third-party apps to use the hardware DSP always-on hotword chip (`AlwaysOnHotwordDetector` is privileged/system-only). An unprivileged app running `AudioRecord` in a microphone foreground service still consumes noticeable battery over many hours and is subject to Android 14/15 `FOREGROUND_SERVICE_TYPE_MICROPHONE` start restrictions and OEM killers. Without an opt-in offline KWS model downloaded, Stage 1 cannot distinguish specific words offline (it falls back cleanly to tap/orb/Quick Settings tile/notification action).

---

## Improvement 4 — True Cross-App & Background Phone Integration (`HIGH`)

- **What currently happens:** Screen reading and tapping exist in `RoseAccessibilityService`, yet users effectively have to stay inside ROSE because there is no persistent interactive overlay, no Quick Settings tile, no screenshot-to-vision flow over other apps, and no media/volume/brightness/share actions.
- **Why it happens:**
  1. `RoseVoiceService.showOverlayPill()` (`VoiceAndSpeakerEngine.kt:572-636`) is a **passive, non-interactive toast banner** that auto-hides after `3.5s–18s` and **immediately launches `MainActivity` and deletes itself when tapped** (`lines 589-594`).
  2. `RoseAccessibilityService.kt` (`lines 88-94`) caps traversal at `80` nodes, does not use `takeScreenshot()` (Android 11+/API 30) for visual understanding, and does not expose `dispatchGesture()` swipe/drag helpers despite declaring `android:canPerformGestures="true"` in `rose_accessibility_service.xml:6`.
  3. **Severe privacy/CPU bug in `RoseAccessibilityService.kt:49-76,145-163`:** `onAccessibilityEvent()` calls `captureSnapshot()` on **every** window content change (400 ms cooldown) and passively writes visible labels into SQLite `app_maps` (`RoseApplication.kt:142-149`) with **no `isPassword` filtering, no `FLAG_SECURE` awareness, and no sensitive-app blocklist** (banking, UPI, password managers, OTP SMS).
  4. **No `TileService` or assistant shortcut**; notification only has `Pause`/`Stop` (`VoiceAndSpeakerEngine.kt:656-674`), missing `Ask ROSE` and `Read Screen`.
  5. **No real OS control tools:** `AndroidToolExecutor.kt` lacks `media_control` (play/pause/next for YouTube/Spotify via `AudioManager`), `volume_set`, `brightness_set`, `share_content` (`ACTION_SEND`), `browser_open` (`ACTION_VIEW`), and `downloads_search` (`MediaStore`).
  6. **Background wake execution gap (`RoseApplication.kt:184-218`):** Cannot stream progress to an overlay, cannot cancel an in-flight background job, and drops `strongAuthConfirmed`.
- **Responsible files:** `VoiceAndSpeakerEngine.kt:572-675`, `RoseAccessibilityService.kt:38-188`, `rose_accessibility_service.xml`, `RoseApplication.kt:142-218`, `AndroidToolExecutor.kt`, `SystemControlBridge.kt`, `AndroidManifest.xml`.
- **What needs to change:** Build a draggable floating `OverlayAssistantController` (minimal orb + compact expandable command/progress sheet + Voice/Read Screen/Summarize/Stop without opening `MainActivity`). Add Quick Settings `RoseTileService` + notification actions. Add explicit-request-only `takeScreenshot()` (API 30+) + `isPassword`/sensitive-app privacy guard + opt-in learning toggle in Accessibility. Add official Android API tools for media, volume, brightness, browser, share, and Downloads. See [BACKGROUND_EXECUTION_DESIGN.md](BACKGROUND_EXECUTION_DESIGN.md).
- **How it will be tested:** Unit tests for privacy blocklist & `isPassword` node stripping, tool arg validation, and overlay state transitions. Emulator/device checks: open Chrome/YouTube/Settings, tap floating orb → summarize visible screen → control media playback → verify zero unintended reads of blocked apps.
- **Limitations:** Android restricts background `MediaProjection` (requires per-session user consent dialog), `FLAG_SECURE` windows return blank screenshots (banking/DRM apps — must report honestly), `WRITE_SETTINGS` requires manual special permission for brightness, and `AccessibilityService` cannot safely bypass OEM restrictions or act when killed by aggressive task killers.

---

## Improvement 5 — Professional Redesign of Office & Neural Galaxy (`HIGH`)

- **What currently happens:** Both `VirtualOfficeScreen.kt` and `GalaxyStructureScreen.kt` look like decorative sci-fi mockups rather than credible, high-utility AI operations software.
- **Why it happens:**
  1. **`VirtualOfficeScreen.kt` (450 lines):** Renders flat rectangles (`lines 210-264`) with tiny `8.5.sp` text and colored dots (`lines 284-302`). It has **no real project folders, no document workspace, no task board/DAG, no search/filter, no bound model/provider column, and no operational charts**. The `"Demo Flow"` button (`lines 122-146`) pushes fake `"DEMO: Simulating workflow"` events into the **real** `eventBus` and then calls `registry.resetAllToIdle()` (`line 142`), **wiping genuine active task states**! Hit-testing (`lines 167-180`) ignores individual Core Bridge hubs and sub-agents.
  2. **`GalaxyStructureScreen.kt` (329 lines):** Spins 3D spheres continuously by default (`autoOrbit = !reducedMotion`, `line 82`). No tap-to-inspect node, no model/provider bindings, no dependency direction/arrowheads, no message-age decay (`events.takeLast(12)` at `line 255` draws stale lines identically to live ones), and no system health or error-rate view.
- **Responsible files:** `VirtualOfficeScreen.kt:1-450`, `GalaxyStructureScreen.kt:1-329`, `MainActivity.kt:758-797`.
- **What needs to change:** Transform Office into a real **AI Operations & Workspace Console** (Ops Pulse, Projects & Docs, Task Board/DAG, Specialist & Model Roster — with `Demo Flow` removed from main chrome). Transform Neural Galaxy into a **Live Telemetry Intelligence Graph** with deterministic layered topology, real `AgentMessage`-driven directional edges with age decay, tap-to-inspect drawer showing bound models/messages/health, and optional 3D drift off by default. See [UI_UX_REDESIGN_PLAN.md](UI_UX_REDESIGN_PLAN.md).
- **How it will be tested:** Compose layout verification across phone (`360dp`), foldable, and tablet (`840dp+`) widths, reduced-motion checks, zero-fake-event invariant test (Galaxy draws 0 active edges when bus is empty), and interactive selection/filter/search tests.
- **Limitations:** On low-end phones, dense Canvas text measurement (`rememberTextMeasurer` inside `onDraw`) can drop frames; label layout must be cached outside the draw loop and node counts aggregated cleanly when zoomed out.

---

## Improvement 6 — Background Agent Communication & Collaboration (`HIGH`)

- **What currently happens:** Agents cannot message each other, share context, challenge flawed findings, or coordinate dependencies. They only flip UI dots in lockstep when a single orchestrator call finishes.
- **Why it happens:**
  1. `RoseEcosystemRegistry.kt:232-377` stores 100 `SubAgentProfile` records as static strings with **zero runtime handlers, prompts, memory scopes, or model configs**. `RoseOrchestrator.kt:466-482` literally grabs `.take(3)` from a department every time regardless of task semantics.
  2. `AgentEventBus.kt:8-51` is a 51-line passive `ArrayDeque<AgentFlowEvent>` ring buffer (`fromNodeId`, `toNodeId`, `label`, `state`, `timestampMs`). It has **no `messageType`**, **no `taskId`**, **no `contextRef`**, **no `priority`**, **no `expectedResponse`**, **no delivery status**, **no subscribers**, **no deduplication**, **no hop/budget limits**, and **no persistence**.
  3. Zero scheduled background runtime exists (`androidx.work:work-runtime-ktx` is not in `app/build.gradle.kts`).
- **Responsible files:** `AgentModels.kt:1-66`, `AgentEventBus.kt:1-51`, `RoseEcosystemRegistry.kt:1-395`, `RoseOrchestrator.kt:466-482,728-743`, `app/build.gradle.kts`.
- **What needs to change:** Replace the passive ring buffer with an event-driven **`AgentMessageBus`** using the structured `AgentMessage` protocol, bounded by a `CollaborationGovernor` (max hops, per-task message cap, content-hash dedup, idle silence, timeouts, cancellation). Back the 10 departments with 8–10 **real** specialist agent runners (instead of pretending 100 separate LLMs run!). Add `WorkManager` for periodic, battery-safe background checks only. See [MULTI_AGENT_ARCHITECTURE.md](MULTI_AGENT_ARCHITECTURE.md) and [BACKGROUND_EXECUTION_DESIGN.md](BACKGROUND_EXECUTION_DESIGN.md).
- **How it will be tested:** Unit tests verifying `AgentMessage` delivery, dependency unblocking (`DEPENDENCY_READY`), challenge/revision flow, deduplication of identical messages, hard stop on `maxHops`/`maxMessages` loop attack, and immediate cancellation propagation.
- **Limitations:** Running continuous autonomous LLM conversations in the background is unviable on \$0 free tiers (hits 429 limits in minutes) and drains phone battery. True background work must stay event-driven, lightweight/local when idle, and budgeted strictly on active user tasks or opt-in scheduled checks.

---

## Improvement 7 — ROSE Is the Only User-Facing Personality (`CRITICAL`)

- **What currently happens:** Multiple agents break the fourth wall and speak/display directly to the user, internal verification strings get read aloud by TTS, and background wake commands ignore the user's `speak_replies` mute toggle.
- **Why it happens:**
  1. `VoiceAndSpeakerEngine.kt:546-553`: `RoseVoiceService` calls `app.voiceEngine.speak(greeting)` with per-agent personas (`"Yes Raza, JARVIS is listening."`, `"Listening, boss."`, `"ULTRON online. State your request."`).
  2. `VoiceAndSpeakerEngine.kt:690`: `pushReplyNotification(core.name, ...)` titles notifications `"JARVIS replied"` / `"ULTRON replied"` instead of `"ROSE"`.
  3. `RoseOrchestrator.kt:543,553`: embeds raw internal messages (`"ULTRON Approved: N verified evidence item(s)."`, `"ULTRON Blocked/Rework: ..."`) directly into `replyText`, which `MainActivity.kt:438` and `RoseApplication.kt:215` send **straight to TTS**!
  4. `RoseOrchestrator.kt:438,457` and `MainActivity.kt:279-284,401,460` surface `ULTRON`, `FRIDAY`, and `JARVIS` as direct message senders.
  5. `CoreAgentWorkspaceScreen.kt:186-194` presents `ROSE / FRIDAY / JARVIS / ULTRON` as 4 separate chatbots to switch between.
  6. **Confirmed bug at `RoseApplication.kt:215`:** Background wake execution calls `voiceEngine.speak(res.replyText)` **unconditionally**, completely ignoring the `speak_replies` preference stored in `vault` (`MainActivity.kt:209`).
  7. **No single TTS gateway or `CommunicationPolicy`** exists — any code holding `RoseApplication.voiceEngine` can trigger speech directly (`MainActivity.kt:438`, `RoseApplication.kt:215`, `VoiceAndSpeakerEngine.kt:553`, `StudioPhoneTab.kt:134`).
- **Responsible files:** `VoiceAndSpeakerEngine.kt:131-150,546-554,682-699`, `RoseOrchestrator.kt:434-463,541-555`, `RoseApplication.kt:203-216`, `MainActivity.kt:279-284,401-439,460`, `CoreAgentWorkspaceScreen.kt:186-195,236-278`.
- **What needs to change:** Enforce a central **`CommunicationPolicy` + `RoseResponseComposer`** layer: all agents emit structured internal `AgentMessage` objects; ONLY `ROSE` calls `VoiceEngine.speak()` (respecting `speak_replies` + `silent_mode`); internal verification chatter is stripped and rewritten concisely (`"Done. Everything is verified."` instead of `"ULTRON Approved: 1 verified evidence item(s)."`). Unify `Talk` under ROSE with an optional collapsible internal trace drawer. See [MULTI_AGENT_ARCHITECTURE.md](MULTI_AGENT_ARCHITECTURE.md).
- **How it will be tested:** Unit tests verifying `RoseResponseComposer` never leaks `"ULTRON Approved"`, `"ULTRON Blocked"`, internal task IDs, or agent persona greetings; compile/lint check confirming `VoiceEngine.speak()` is called only from `RoseSpeakerGateway` (plus manual Studio diagnostic test button); verify `speak_replies = false` suppresses background wake TTS.
- **Limitations:** Users who explicitly ask *"Which agents worked on this?"* should still be able to inspect the collapsible internal trace drawer visually, without ROSE verbally narrating it unless asked.

---

## Additional Engineering, Security & Debt Findings

| Severity | Finding | Location | Recommended Fix |
|---|---|---|---|
| **High** | Guest chat prompts/replies are saved into the shared `chat_messages` table with no `is_guest` / `session_id` isolation; guest prompts leak into owner history after unlock or restart. | `RoseDatabaseHelper.kt:152-163`, `MainActivity.kt:353,423,494,657-668`, `RoseApplication.kt:198,205` | Add `session_owner_id` + `is_guest` column (DB v4 migration), exclude guest messages from owner queries & `seedConversationHistory()`, purge ephemeral guest rows on lock exit. |
| **High** | `PermissionPolicy.capabilityForTool()` **fails open** to `RoseCapability.CHAT` for unknown/future tools. | `UserSecurity.kt:50-62` | Change default branch to fail closed (e.g., `RoseCapability.SECURITY_SETTINGS` or explicit `null` rejection in `toolGuard`). |
| **High** | `UrlConnectionTransport` uses `instanceFollowRedirects = true` (`AiRouter.kt:57,76`) and filters `baseUrl.startsWith("http")` (`lines 295,349`), risking auth-header forwarding on redirects and accepting non-HTTPS strings in code (relying only on OS `network_security_config.xml:3`). `McpJsonRpcClient` has no SSRF/private-IP guard (`ExtensionsEngine.kt:430-475`). | `AiRouter.kt:57,76,295,349`, `ExtensionsEngine.kt:430-475` | Enforce `https://` explicitly (opt-in localhost exception only), disable auto-redirect on authenticated calls (or strip `Authorization`/`x-goog-api-key` on host change), cap response bytes (2 MB), reject link-local/private IPs for remote MCP URLs. |
| **High** | `RoseAccessibilityService` passively captures and persists UI text from **every** app (400 ms cooldown) without `isPassword` checks or sensitive-app blocklist. | `RoseAccessibilityService.kt:49-76,145-163`, `RoseApplication.kt:142-149` | Default passive learning to opt-in, skip `node.isPassword` and sensitive packages (banking/UPI/password managers/Settings security), stop continuous background tree scans when idle. |
| **Medium** | `GitHubRepoClient.fetchReadme()` interpolates `fullName` directly into URL path without regex validation (`owner/repo`). | `ExtensionsEngine.kt:412-422` | Validate `^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$` before calling GitHub API. |
| **Medium** | `SecurityAuditor` only regex-scans first 2,000 chars of README, and `MarketplaceScreen` lets users advance `HIGH`-risk items to `ACTIVE` without biometric verification. | `ExtensionsEngine.kt:115-162`, `MarketplaceScreen.kt:158,436-446` | Expand audit to note source-uninspected limits honestly; gate `HIGH`-risk activation behind `BiometricPrompt` + explicit warning. |
| **Medium** | `SecureKeyVault` silently falls back to Base64 plaintext `raw_$key` in `SharedPreferences` on Keystore failure without surfacing `lastVaultWarning` in Studio UI. | `SecureKeyVault.kt:46-54` | Surface persistent warning banner in `StudioAiTab` / Diagnostics when `lastVaultWarning != null`; let user choose retry or clear. |
| **Medium** | No `ViewModel` / unidirectional state layer — `MainActivity.kt` (`997` lines) owns all UI, chat, task, and steering state inside `@Composable RoseOsShell` (`activeTask` lost on rotation). `lifecycle-viewmodel-compose:2.8.7` is declared in `app/build.gradle.kts:62` but unused. | `MainActivity.kt:184-997`, `app/build.gradle.kts:62` | Extract `RoseMainViewModel` + move active task tracking into an application-scoped `TaskController` surviving rotation. |
| **Medium** | Hardcoded `"owner-raza"` / `"Raza"` owner identity across 4+ files. | `RoseApplication.kt:131,195,313`, `RoseDatabaseHelper.kt:565,623`, `StudioVoiceTab.kt:84,152` | Replace with dynamic `isOwner` flag / `role == OWNER` lookup in `users` table (preserving migration compatibility). |
| **Medium** | `TermuxResultReceiver` overwrites a single global `lastResult` StateFlow with no request correlation ID or timeout tracking. | `TermuxBridge.kt:19-33` | Add `requestId` extra on `PendingIntent` + correlate results to `TaskNode` IDs. |
| **Low** | Stale User-Agent `"ROSE-OS-Android/5.0"`; `isMinifyEnabled = false`; debug-signed APK only; no SQLite indexes on `memories(created_at)` / `security_events(timestamp)` / `chat_messages(is_guest,id)`; zero `platform/` or Compose UI tests; `Gradle 8.8` / `10 GradleDependency` warnings. | `AiRouter.kt:108`, `ExtensionsEngine.kt:377,418`, `app/build.gradle.kts:26`, `RoseDatabaseHelper.kt:60-189` | Use `BuildConfig.VERSION_NAME`, add SQLite indexes in DB v4, keep test matrix honest (JVM vs Emulator vs Physical Device). |

---

## Duplicate / Unnecessary Code & Technical Debt

- `AiRouter.kt` (`397-487` vs `639-775`) duplicates HTTP header construction, OpenRouter headers, latency timing, and JSON candidate parsing between text and vision methods — consolidate into shared request/response helpers.
- `RoseOrchestrator.kt` (`127-394`) duplicates department/tool mapping logic already declared in `RoseEcosystemRegistry.kt:50-151` and `UserSecurity.kt:50-62`.
- `VirtualOfficeScreen.kt` (`122-146`) contains `"Demo Flow"` simulation logic coupled directly into production `registry` state.
- `MainActivity.kt` mixes `BiometricPrompt` plumbing, prompt routing, chat persistence, file export, and navigation chrome in one 997-line file.
