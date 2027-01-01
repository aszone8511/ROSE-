# ROSE OS — Prioritized Implementation Roadmap

> **Status:** Awaiting architectural review before Phase 1 code edits.
> **Strategy:** Small, independently testable, backwards-compatible modules. **Zero full rewrite**; preserve all working `v8.0.0-nova1` features (`62/62` tests, Obsidian Nebula theme, `HtmlPreviewOverlay`, `TermuxBridge`, `BiometricPrompt`, `WorkspaceFileStore`, `MarketplaceStore`, `SecureKeyVault`).
> **Constraint:** \$0 budget, 100% free/open-source tooling, zero Ollama presets, zero safety/security bypasses.

---

## Acceptance Criteria Traceability Matrix

| # | Acceptance Criterion | Delivered In |
|---|---|---|
| 1 | Different agents use independently configured models | Phase 3 |
| 2 | Model fallback works correctly & is recorded | Phase 3 |
| 3 | Dynamic multi-step task planning & execution | Phase 4 |
| 4 | Structured agent-to-agent messages | Phase 4 |
| 5 | Autonomous collaboration without manual user coordination | Phase 4 & Phase 7 |
| 6 | Wake-word detection produces zero repetitive unwanted sounds | Phase 2 |
| 7 | Supported interactions while another app is in foreground | Phase 5 |
| 8 | Office has a professional, coherent workspace design | Phase 6 |
| 9 | Galaxy visualizes real agent & task activity | Phase 6 |
| 10 | Only ROSE communicates with the user through voice | Phase 1 |
| 11 | Internal agent chatter does not leak into user narration | Phase 1 |
| 12 | Background processing respects Android limits & resource budgets | Phase 2, Phase 5 & Phase 7 |
| 13 | Existing functionality is not unintentionally broken | Every phase (regression suite) |

---

## Phased Execution Plan

### Phase 1 — Security Hardening, Single-Personality Policy & Router Fixes
- **Dependencies:** Architectural review approval.
- **Complexity:** **M** (~1–2 focused iterations)
- **Risk:** Low (surgical edits, preserves existing UI/APIs).
- **Files Touched:**
  - `core/security/UserSecurity.kt` — fail-closed `capabilityForTool()`, stricter start-anchored `SelectiveResponseGate`, `SecretScrubber` helper.
  - `core/communication/CommunicationPolicy.kt` *(new)* — `RoseResponseComposer` stripping internal agent prefixes/jargon (`ULTRON Approved:`, etc.) and summarizing verbose replies for concise TTS.
  - `platform/voice/VoiceAndSpeakerEngine.kt` — stop per-agent greetings (`JARVIS`/`FRIDAY`/`ULTRON` at `lines 546-553`), title notifications `"ROSE"`, add `RoseSpeakerGateway` sole TTS entrypoint, add `AudioFocusRequest`.
  - `RoseApplication.kt` — fix line `215` to respect `speak_replies` in background wake path; fix dynamic owner lookup (drop hardcoded `"owner-raza"` checks where safe).
  - `platform/storage/RoseDatabaseHelper.kt` — **DB v4 migration** adding `is_guest` & `session_owner_id` to `chat_messages` + SQLite indexes (`memories(created_at)`, `security_events(timestamp)`, `chat_messages(is_guest,id)`) + secret check before `addMemory()`.
  - `MainActivity.kt` — enforce Guest chat isolation on write/read/seed; purge guest rows on exit; route replies through `RoseResponseComposer`.
  - `core/orchestrator/RoseOrchestrator.kt` & `SafeMathEvaluator.kt` — fix precedence bug (`line 194`), narrow `open_app` (`line 254`) / `install` (`line 384`) / `audit` (`line 131`) / date-math hijacks (`line 354`), require `SYSTEM_FILES` or `SECURITY_SETTINGS` where appropriate, add file-overwrite backup guard.
  - `core/ai/AiRouter.kt` & `core/extensions/ExtensionsEngine.kt` — enforce `https://` in code, `instanceFollowRedirects = false` on authenticated calls, `2 MB` response cap, Gemini alternating-role normalizer, validate `owner/repo` regex in `fetchReadme()`, dynamic `BuildConfig.VERSION_NAME` User-Agent, block SSRF private IPs in `McpJsonRpcClient`.
  - `ui/screens/MarketplaceScreen.kt` & `ui/screens/studio/StudioAiTab.kt` — gate `HIGH`-risk activation behind `BiometricPrompt`; surface `SecureKeyVault.lastVaultWarning` banner in Studio.
- **Verification:** New JVM unit tests (`CommunicationPolicyTest`, `SecurityHardeningTest`, `RouterHardeningTest`, `RoutingRegressionTest`) + existing `62` tests + `lintDebug` + `assembleDebug`.
- **Criteria Covered:** #10, #11, #13 (plus critical privacy/security fixes).

---

### Phase 2 — Silent Wake-Word State Machine, Privacy-Safe Accessibility & `ViewModel`
- **Dependencies:** Phase 1.
- **Complexity:** **L**
- **Risk:** Medium (touches Android foreground service & Accessibility lifecycle).
- **Files Touched:**
  - `platform/voice/WakeWordStateMachine.kt` *(new, pure JVM testable)* — explicit 7-state machine (`IDLE`, `LISTENING`, `WAKE_DETECTED`, `PROCESSING`, `SPEAKING`, `TEMPORARILY_PAUSED`, `ERROR`) + capped backoff.
  - `platform/voice/SilentWakeEngine.kt` *(new)* — silent `AudioRecord` (`VOICE_RECOGNITION`) + adaptive RMS/VAD gate + pluggable `KeywordSpotter` interface (Mode A default: zero-beep silent tap/orb/tile; Mode B optional opt-in downloadable offline KWS pack such as Sherpa-ONNX/Vosk small).
  - `platform/voice/VoiceAndSpeakerEngine.kt` — **remove** the `280ms–1200ms` `SpeechRecognizer` restart loop immediately; wire `WakeWordStateMachine`; add `wake_chime_enabled` preference (**default `false`**); mark standby notification channel `setSilent(true)`.
  - `platform/accessibility/RoseAccessibilityService.kt` — stop continuous 400ms background tree scans when idle; add `node.isPassword` stripping + configurable sensitive-app blocklist; make passive app learning **opt-in (default `OFF`)**.
  - `ui/RoseMainViewModel.kt` *(new)* — move `activeTask`, `activeJob`, `steeringInbox`, and chat state out of `@Composable RoseOsShell` into `ViewModel` (uses existing unused `lifecycle-viewmodel-compose:2.8.7` dependency!) so tasks survive screen rotation.
  - `ui/screens/studio/StudioVoiceTab.kt` & `StudioPhoneTab.kt` — add silent wake controls, optional chime toggle, privacy blocklist editor, and improved MFCC-style voice signature note.
- **Verification:** JVM tests for all 7 state-machine transitions, silence/backoff invariants, `SelectiveResponseGate` boundary cases, and Accessibility privacy filter. **Requires physical Android device check** to confirm zero audible chimes and real battery impact.
- **Criteria Covered:** #6, #12, #13.

---

### Phase 3 — Per-Agent Model Registry & Studio Routing UI
- **Dependencies:** Phase 1 (reuses hardened transport & `VaultKeyRef`).
- **Complexity:** **L**
- **Risk:** Medium (DB v5 table for provider accounts, agent bindings, routing logs).
- **Files Touched:**
  - `core/ai/ModelRegistry.kt` *(new)* — `VaultKeyRef`, `ProviderAccount`, `ModelDescriptor`, `ModelCapability`, `AgentModelConfig`, `ContextPolicy`, `TimeoutPolicy`, `ModelRoutingEvent`.
  - `core/ai/AiRouter.kt` — accept `AgentRequest(agentId, requiredCaps, ...)` resolved via `ModelRegistry`; add per-agent `temperature`, `maxOutputTokens` (`generationConfig` on Gemini), retry/timeout policies, auto-strip unsupported `temperature`, live **Probe** endpoint (`PONG`, JSON mode, optional vision test).
  - `platform/storage/RoseDatabaseHelper.kt` — tables `provider_accounts`, `agent_model_configs`, `model_routing_logs` (bounded 500 rows; zero raw secrets — only `VaultKeyRef` aliases!).
  - `RoseApplication.kt` — migrate existing keys seamlessly into `ProviderAccount` rows without forcing Raza to re-enter keys!
  - `ui/screens/studio/StudioAiTab.kt` & `StudioAgentModelsSection.kt` *(new)* — multi-account key manager + 8-row **Per-Agent Routing Matrix** (provider, model, fallback, temp, tokens, context, live `Test`).
- **Verification:** JVM tests verifying distinct agent→model routing, fallback order, 401 account-skip, recorded `ModelRoutingEvent` (no silent downgrade), zero secret leakage in JSON/logs/configs, and seamless legacy key migration.
- **Criteria Covered:** #1, #2, #13.

---

### Phase 4 — Event-Driven Multi-Agent Bus, Dynamic DAG Planner & Missing Tools
- **Dependencies:** Phase 1 & Phase 3.
- **Complexity:** **XL**
- **Risk:** High (core intelligence upgrade — ship behind clean interfaces with feature flag fallback).
- **Files Touched:**
  - `core/agents/AgentMessageBus.kt` *(new)* — structured `AgentMessage`, `MessageType`, `DeliveryStatus`, async subscribers, SHA-256 deduplication, `CollaborationGovernor` (hop cap, message/call budget, TTL, idle silence, cancellation, secret redaction).
  - `core/agents/SpecialistRunners.kt` *(new)* — 8 real executable specialist runners mapped onto existing 10 departments (preserving 100 roster profiles as capability metadata).
  - `core/orchestrator/TaskPlanner.kt` & `PlanExecutor.kt` *(new)* — LLM-driven `TaskPlan` DAG generator, cycle/schema validator, parallel ready-node execution, artifact store, dynamic replanning on mid-task steering or failure, balanced-brace JSON extractor replacing `lastIndexOf('}')`.
  - `core/orchestrator/EvidenceVerifier.kt` *(new)* — independent `FILE_EXISTS_AND_NONEMPTY`, `FILE_LOCATION`, `APP_FOREGROUND`, `SETTING_VALUE`, and `SOURCES_PRESENT` verifiers.
  - `platform/AndroidToolExecutor.kt`, `platform/workspace/WorkspaceFileStore.kt`, `platform/system/SystemControlBridge.kt` — add `file_mkdir`, `file_move`, `file_delete` (biometric-gated), `downloads_search`, `media_control`, `volume_set`, `brightness_set`, `browser_open`, `share_content`, public HTTPS `web_fetch`, and wire `McpJsonRpcClient.callTool()` with `requestId`-correlated `TermuxResultReceiver`.
  - `core/memory/StructuredMemoryStore.kt` *(new)* — typed categories (`CONVERSATION`, `PREFERENCE`, `FACT`, `PROJECT`, `TASK_RECORD`, `APPROVED_EXPLICIT`) + SQLite search/ranking.
- **Verification:** End-to-end JVM scenario tests (with fake `HttpTransport` + temp workspace dir) proving *"Find AI tools → compare → write doc → mkdir → move doc → verify destination"* runs dynamically, handles failures/steering, blocks infinite agent loops, and fails closed on unauthorized tools.
- **Criteria Covered:** #3, #4, #5, #13.

---

### Phase 5 — True Cross-App Overlay Orb, Quick Settings Tile & Screen Vision
- **Dependencies:** Phase 2 & Phase 4.
- **Complexity:** **L**
- **Risk:** Medium (Android overlay flags, keyboard focus, API 30+ screenshot permissions).
- **Files Touched:**
  - `platform/overlay/OverlayAssistantController.kt` *(new)* — draggable floating obsidian orb reflecting real state + expandable frosted mini-sheet (`Speak`, `Read Screen`, `Summarize`, `Visual Analyze`, inline composer, live task progress, `Stop`) operating over Chrome/WhatsApp/YouTube without launching `MainActivity`.
  - `platform/system/RoseTileService.kt` *(new)* — Quick Settings tile registered in `AndroidManifest.xml`.
  - `platform/accessibility/RoseAccessibilityService.kt` — on-demand `takeScreenshot()` (API 30+, JPEG compressed ≤768px, no disk write, `FLAG_SECURE` honest error) + `dispatchGesture()` swipes.
  - `platform/voice/VoiceAndSpeakerEngine.kt` — replace passive `showOverlayPill` with `OverlayAssistantController`; add `Ask` & `Read Screen` notification actions; wire live progress + cancel + `speak_replies` to background dispatch.
- **Verification:** Unit tests for overlay state transitions & `FLAG_SECURE` fallback messaging; AndroidManifest check; **physical device verification** over Chrome, WhatsApp, YouTube, and a blocked secure screen.
- **Criteria Covered:** #7, #12, #13.

---

### Phase 6 — Professional Office, Neural Galaxy & Unified Talk Redesign
- **Dependencies:** Phase 3 & Phase 4 (needs real `TaskPlan`, `AgentMessage`, and `ModelRoutingEvent` data!).
- **Complexity:** **L**
- **Risk:** Low–Medium (pure UI over real state flows).
- **Files Touched:**
  - `ui/screens/office/` *(new package replacing toy `VirtualOfficeScreen.kt`)* — `OfficeScreen.kt`, `OfficeOpsPulseTab.kt`, `OfficeProjectsDocsTab.kt`, `OfficeTasksTab.kt`, `OfficeRosterTab.kt` (removes `"Demo Flow"` from primary chrome; adds real folder/file management, DAG board, KPIs, model bindings, search/filter).
  - `ui/screens/GalaxyStructureScreen.kt` — Architectural Topology default view (static high-clarity, optional 3D orbit off by default), real directional `AgentMessage` edges with age decay, tap-to-inspect sheet, filter bar, cached `TextLayoutResult`s.
  - `ui/screens/CoreAgentWorkspaceScreen.kt` — single `ROSE` conversational interface + collapsible **"Behind the scenes"** internal collaboration & model-routing trace drawer.
- **Verification:** Unit tests for graph edge age-decay/filter logic + zero-fake-edge empty state; Compose preview/build checks across `360dp`, `600dp`, and `840dp` widths; reduced-motion audit.
- **Criteria Covered:** #8, #9, #10, #11, #13.

---

### Phase 7 — Android-Compliant Background Scheduling, Hardening & Release Docs
- **Dependencies:** Phases 1–6.
- **Complexity:** **M**
- **Risk:** Low.
- **Files Touched:**
  - `app/build.gradle.kts` — add `androidx.work:work-runtime-ktx` (Apache-2.0, free); evaluate `isMinifyEnabled = true` + ProGuard keep rules; review `GradleDependency` updates.
  - `platform/background/RoseMaintenanceWorker.kt` *(new)* — Doze-aware periodic `WorkManager` job (min 15 min, local-first: prune logs/temp backups, refresh local proactive brief, check battery/storage).
  - `app/src/androidTest/` & `app/src/test/` — expanded integration tests covering full pipeline, security regression, and release smoke checklist.
  - Documentation sync: `ARCHITECTURE.md`, `SECURITY.md`, `TESTING.md`, `CHANGELOG.md`, `README.md`, `docs/BEGINNER_GUIDE.md`.
- **Verification:** Full `gradle testDebugUnitTest assembleDebug lintDebug` + GitHub Actions CI + release APK checksum verification. Clearly separate automated JVM/CI results from physical-device manual checklist.
- **Criteria Covered:** #5, #12, #13.

---

## Resource & Budget Summary
- **API Cost:** \$0 (all presets free-tier cloud APIs; `CollaborationGovernor` actively prevents accidental 429 quota drain).
- **Library Cost:** \$0 (AndroidX `WorkManager`, `ViewModel`, `Compose`, `CameraX`, `Biometric` — all Apache-2.0).
- **APK Size Impact:** Minimal in Phase 1–7 (`WorkManager` adds ~100–200 KB). Optional offline wake-word pack (Phase 2 Mode B) is **downloaded on demand** (~15–40 MB) only if the user opts in.

---

## Architectural Review Checkpoints (Decisions Requested Before Coding)

Please confirm your preferences on these items before we start **Phase 1**:

1. **Guest chat isolation (DB v4):** OK to add `is_guest` / `session_owner_id` columns and auto-delete ephemeral guest chat rows when switching back to Owner?
2. **Fail-closed security:** OK to block unknown/future tools and require `BiometricPrompt` before activating any `HIGH`-risk Marketplace extension?
3. **Wake-word default mode (Phase 2):**
   - **Recommended:** **Mode A** (`AudioRecord`/silent architecture, **zero beeps**, orb/Quick Settings tile/notification tap to speak — best battery) with **Mode B** (opt-in downloadable open-source offline KWS model like Sherpa-ONNX/Vosk small) offered as an optional upgrade in Studio.
4. **Unified ROSE identity:** Confirm removing the 4-bot selector (`ROSE / FRIDAY / JARVIS / ULTRON`) as the primary chat persona in `Talk` so **only ROSE** speaks/greets, while keeping internal specialist routing visible inside a collapsible **"Behind the scenes"** trace drawer.
5. **Office `"Demo Flow"`:** Confirm removing `"Demo Flow"` from primary Office chrome so Office/Galaxy strictly show real system state (zero simulated activity).
6. **Passive Accessibility learning:** Confirm switching background app-structure scraping to **opt-in (default `OFF`)** with `isPassword` + sensitive-app blocklist enabled always.
