# ROSE OS — Architecture (`v9.0.0-helix1`)

## Overview
ROSE OS is a free, open-source Kotlin + Jetpack Compose + Material 3 Android personal AI environment (`minSdk 26`, `targetSdk 35`, zero paid dependencies, free cloud AI APIs only — zero Ollama presets).

```text
User (Voice / Overlay Orb / Quick Settings Tile / Talk UI)
   │
   ▼
RoseVoiceService (Silent Mode A default / pluggable OfflineKeywordSpotter Mode B)
   │
   ▼
RoseOrchestrator (Central Intent + Permission Gate + Single-Voice Output)
   ├── Fast-path direct tools (app launch, screen read/swipe/screenshot, media, volume, brightness, Downloads, files)
   ├── MultiAgentPlanExecutor (DAG planner, cycle check, topological execution, live steering, independent evidence verifier)
   └── AgenticToolLoop (single-agent balanced-JSON fallback)
   │
   ├── ModelRegistry (8 independent specialist configs -> ProviderAccount -> VaultKeyRef -> SecureKeyVault)
   │      ├── planner, researcher, coder, automation, vision, memory_docs, security, verifier
   │      └── Recorded fallback log (SQLite model_routing_logs, bounded 500 rows)
   │
   └── AgentMessageBus (structured AgentMessage, hop/msg/LLM budgets, SHA-256 dedup, SecretScrubber)
          └── Bridges to AgentEventBus + Galaxy Topology + Office Ops Pulse
```

## Key Subsystems

1. **Single-Voice Communication Policy (`core/communication/CommunicationPolicy.kt`)**
   - `RoseResponseComposer` strips internal agent tags (`ULTRON Approved:`, `JARVIS online`, etc.) from replies and formats concise TTS text without code blocks or Markdown clutter.
   - `VoiceEngine.speak()` is the sole TTS gateway, respecting `speak_replies` in foreground and background and managing `AudioFocusRequest`.

2. **Silent Wake & Cross-App Overlay (`platform/voice/`, `platform/overlay/`, `platform/system/RoseTileService.kt`)**
   - Eliminates the repeating `SpeechRecognizer` standby loop that caused ~1 Hz OS chimes.
   - `WakeWordStateMachine` enforces 7 states (`IDLE`, `LISTENING`, `WAKE_DETECTED`, `PROCESSING`, `SPEAKING`, `TEMPORARILY_PAUSED`, `ERROR`), optional wake chime default `OFF`, and capped backoff (`2s / 5s / 15s / 30s`).
   - `OverlayAssistantController` provides a draggable `48dp` glowing orb and compact expandable sheet (`Speak`, `Screen`, `Vision`, `Stop`, inline text input) over Chrome, WhatsApp, YouTube, and other apps.
   - `RoseTileService` provides a Quick Settings tile (`Ask ROSE`) for silent single-shot summoning.

3. **Per-Agent Model Routing (`core/ai/ModelRegistry.kt`)**
   - `ProviderAccount` stores only non-secret metadata and an opaque `VaultKeyRef`; raw API keys live exclusively in `SecureKeyVault` and are resolved at HTTP dispatch time.
   - Each of the 8 specialist runners (`planner`, `researcher`, `coder`, `automation`, `vision`, `memory_docs`, `security`, `verifier`) independently configures its primary model, fallback target, temperature, max output tokens, context budget, and `allowGlobalFallback`.
   - 401/403 responses skip remaining models on that broken account; 502/503/504/network errors allow 1 transient retry. Every fallback is logged to `model_routing_logs`.

4. **Multi-Step DAG Planner & Independent Verification (`core/orchestrator/MultiAgentPlanner.kt`)**
   - `BalancedJsonExtractor` parses JSON strictly respecting string literals and backslash escapes.
   - `TaskPlanValidator` rejects dependency cycles and unknown dependencies before execution.
   - `IndependentEvidenceVerifier` checks disk existence/location, foreground package name, and volume/brightness readbacks.

5. **SQLite Schema v4 (`platform/storage/RoseDatabaseHelper.kt`)**
   - `chat_messages` adds `is_guest` and `session_owner_id` so Guest Mode conversations remain isolated and are purged when the Owner unlocks.
   - Added `provider_accounts`, `agent_model_configs`, `model_routing_logs` tables and lookup indexes.
   - `RoseMaintenanceJobService` (zero-dependency native Android `JobScheduler`, 6-hour interval, battery-not-low) prunes old security logs and stale guest rows with zero idle cloud calls.

6. **UI Layers (`ui/screens/`)**
   - **Talk (`CoreAgentWorkspaceScreen.kt`)**: Unified single-personality ROSE feed with collapsible `"Behind the scenes"` trace drawer showing real `AgentMessage`s and fallback metadata.
   - **Office (`ui/screens/office/`)**: 4-section operations workspace (`Pulse`, `Docs`, `Tasks`, `Roster`) backed strictly by real system data (zero `"Demo Flow"`).
   - **Topology (`GalaxyStructureScreen.kt`)**: Static layered architectural map by default (optional `3D Orbit` toggle OFF by default), age-decayed directional `AgentMessage` edges, and tap-to-inspect drawer.
   - **Control Studio (`ui/screens/studio/`)**: Added `StudioAgentModelsSection`, silent wake controls (`StudioVoiceTab`), and Accessibility opt-in learning / blocklist / overlay orb controls (`StudioPhoneTab`).
