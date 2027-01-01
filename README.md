# ROSE OS — AEGIS Edition (`v7.0.0-aegis1`)

**Project ROSE** is a free, open-source, phone-first Android AI assistant, **circular home screen launcher**, and **biometric lock screen overlay** — built with **Kotlin + Jetpack Compose + Material 3** (`minSdk 26`, `targetSdk 35`) and **zero paid dependencies**.

---

## What's New in `v7.0.0-aegis1` (AEGIS Edition)

### Deep Permission Enforcement, Multi-User Controls & Real-Device Fixes
- **Closed Guest Privilege Bypasses (`PermissionPolicy.capabilityForTool`)**: Fast-path private tools (`notifications_read`, `clipboard_read`/`write`, `remember_fact`, `recall_memory`, `file_list`, `preview_html`, `learned_apps`) now require `SYSTEM_FILES`; `AgenticToolLoop` enforces `toolGuard` before every LLM-requested tool call (and blocks strong-auth tools like `termux_run`); prompt context injection (`memories`, `learnedApps`, `activeSkills`, chat `history`) and auto-extracted `file_write` are gated on `SYSTEM_FILES`.
- **Isolated Guest Mode Talk Feed**: Owner chat history is hidden (never deleted) during Guest Lock while guests see only their own session turns; `Clear Chat` is disabled in Guest Mode.
- **Per-Guest Capability Toggle Chips**: Configure each authorized guest's permissions (`Apps`, `Research`, `Camera`, `Screen`, `Files/Mem`) right in `Studio → Voice`, persisted to SQLite.
- **Android SAF File Backup & Restore**: `Studio → Memory → PORTABLE BACKUP` now supports native **`Save File…`** (`CreateDocument`) and **`Load File…`** (`OpenDocument`) for `rose-backup.json` alongside `Downloads`, `Copy JSON`, and `Restore Clip` — always excluding API keys.
- **Voice, Preview, Accessibility & Workspace Fixes**: Queues the first TTS utterance until `TextToSpeech` is ready; pauses/resumes `RoseVoiceService` during `AudioRecord` voice enrollment/matching to eliminate mic collisions; keeps Guest Mode wake greetings owner-name-free; fixes `HtmlPreviewOverlay` Desktop Mode to a real horizontally scrollable `1024dp` viewport; enforces canonical workspace path checks in `readFile`/`deleteFile`; adds `scroll_back`, checks `isEnabled` in `clickByText`, and handles spaced JSON keys (`{"action": "tool"}`) in `AgenticToolLoop`.
- **Marketplace & Lint Polish**: Discovered MCP servers now run through `SecurityAuditor` (starting as `ANALYZED`), skill slugs are sanitized, entries include a persistent **`Remove`** button, and `SecureKeyVault` uses non-blocking `.apply()` (clearing both `ApplySharedPref` lint warnings).

---

## Core Capabilities (Preserved from `v6.0` SENTINEL, `v5.0` FORGE & `v4.0` APEX)
- **Enforced Guest Lock, HTTPS-Only Network Policy, Private `TermuxResultReceiver`, Termux Diff/Revert & CameraX Rotation Fix**.
- **Real Biometric Approval Gate, Live Termux Streaming, Grounded Memory & DB v3 Persistence** (chat attachment cards + Marketplace rollback snapshots).
- **Hands-Free Cross-App Wake-Word Voice** (`Hey Rose`, `Hey Jarvis`, `Hey Friday`, `Hey Ultron`) with 15s follow-up window, core-colored floating overlay pill, and persistent notification Pause/Stop controls.
- **Live Progress Stream + Interrupt & Mid-Task Steering** with `STOP` and unlocked input/mic while tasks run.
- **Real File Creation + Auto-Extraction + Sandboxed Live HTML Preview** (Mobile/Desktop + Code/Preview + Reload + Copy + `Downloads/ROSE/` export + JS error console banner).
- **96-Particle Swirling HUD**, **3 Core Agents + 10 Departments / 100 Sub-Agents**, **2D Blueprint Office**, **3D Neural Galaxy**, **CameraX Vision AI**, and **Proactive Whisper Pill**.
- **Cloud AI Connection (Zero Ollama)**: 1-tap **Smart Connect** for **OpenRouter** (`openrouter/free`), **Google Gemini** (`gemini-helium`), **Groq** (`openai/gpt-oss-120b`), **NVIDIA NIM**, and **Custom OpenAI-compatible** APIs (direct, non-preachy assistant tone; model choice remains open to any provider-supported API model).

---

## Direct APK Download (No Laptop, No Unzip!)

Download **`ROSE-OS-latest.apk`** directly from [GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest) and read **[docs/BEGINNER_GUIDE.md](docs/BEGINNER_GUIDE.md)** for the 2-minute setup.
