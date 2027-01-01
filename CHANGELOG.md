# Changelog

## `v9.0.0-helix1` (2027-01-01) — Helix Upgrade
### Major Architectural Improvements
- **Independent Per-Agent Model Routing (`ModelRegistry`)**: Configure separate free cloud provider accounts, models, fallback targets, temperature, max tokens, context budgets, and global fallback rules for 8 specialist runners (`planner`, `researcher`, `coder`, `automation`, `vision`, `memory_docs`, `security`, `verifier`) inside **Studio → AI Brain**. Raw keys remain strictly in `SecureKeyVault` via `VaultKeyRef`. Every fallback is recorded to SQLite `model_routing_logs`.
- **Dynamic Multi-Step Planning & Verification (`MultiAgentPlanExecutor`)**: Dependency-ordered DAG planner with balanced-brace JSON extraction, cycle/unknown-dependency rejection, live steering injection, tool permission guarding, retries, and `IndependentEvidenceVerifier` checks (disk existence, move verification, foreground app, volume/brightness readback).
- **Silent Standby Wake Engine (`WakeWordStateMachine` + `SilentWakeMonitor`)**: Removed the repeating ~1 Hz `SpeechRecognizer` restart loop. Standby uses silent Mode A (Floating Orb, Quick Settings tile, or Notification Ask button) with a pluggable Mode B `OfflineKeywordSpotter` hook, optional wake chime toggle (default `OFF`), capped error backoff (`2s / 5s / 15s / 30s`), and 16-feature acoustic DSP speaker profiling.
- **Cross-App Floating Overlay Orb & Quick Settings Tile**: Added draggable `48dp` glowing orb with compact expandable sheet (`Speak`, `Screen`, `Vision`, `Stop`, inline text input) over Chrome/WhatsApp/YouTube, plus `Ask ROSE` Quick Settings tile (`RoseTileService`).
- **Single-Personality ROSE Voice & Communication Policy**: Unified Talk under **ROSE** with a collapsible **"Behind the scenes"** trace drawer. `RoseResponseComposer` strips internal agent tags (`ULTRON Approved:`, etc.) and enforces `speak_replies` consistently in both foreground and background with proper `AudioFocusRequest` management.
- **Event-Driven Agent Collaboration (`AgentMessageBus`)**: Structured internal messages with hop caps, per-task message/LLM budgets, SHA-256 deduplication, task cancellation, and `SecretScrubber` redaction.
- **Professional Office & Real-Telemetry Topology Redesign**: Replaced the `"Demo Flow"` Blueprint Office with a 4-section **Operations Workspace** (`Pulse`, `Docs`, `Tasks`, `Roster`) featuring real folder creation/move/export. Replaced the spinning toy galaxy with a static layered **Intelligence Topology** showing real age-decayed directional `AgentMessage` edges and a tap-to-inspect drawer (optional `3D Orbit` toggle OFF by default).
- **Real Phone Automation Tools**: Added `file_mkdir`, `file_move`, `file_delete`, `downloads_search`, `web_fetch`, `media_control`, `volume_set`, `brightness_set`, `browser_open`, `share_content`, `swipe_screen`, `screen_screenshot` (API 30+ on-demand vision), and wired `mcp_call`.
- **Zero-Dependency Local Maintenance (`RoseMaintenanceJobService`)**: Native Doze-aware Android `JobScheduler` runs every 6 hours (`batteryNotLow`) to prune old security logs and stale guest rows with zero idle API calls.

### Security & Stability Fixes
- Fail-closed `PermissionPolicy.capabilityForTool` (unknown tools default to `SECURITY_SETTINGS`).
- SQLite DB v4 Guest chat isolation (`is_guest`, `session_owner_id`) with auto-purge on Owner unlock.
- `BiometricPrompt` gate required before activating `HIGH`-risk Marketplace extensions.
- Accessibility passive app-structure learning changed to opt-in (default `OFF`) + banking/UPI/password blocklist & `node.isPassword` stripping.
- Start-anchored `SelectiveResponseGate` eliminating mid-sentence false triggers (`"I bought a rose"`, `"on Friday"`).
- `SafeMathEvaluator` rejects date-like strings (`2027-01-01`, `01/01/2027`).
- `ExternalUrlGuard` enforces HTTPS and blocks private/metadata hosts; `AiRouter` disables redirects and caps responses at 2 MB.
- `TermuxBridge` adds `requestId` correlation tracking.
- `RoseMainViewModel` preserves active task/plan state across screen rotation.

---

## `v8.0.0-nova1`
- Obsidian Nebula design system, reduced-motion support, adaptive phone/tablet shell, Studio split into 4 modular tabs, on-device diagnostics checklist, and browser-chrome HTML preview.
