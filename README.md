# ROSE OS — FORGE Edition (`v5.0.0-forge1`)

**Project ROSE** is a free, open-source, phone-first Android AI assistant, **circular home screen launcher**, and **biometric lock screen overlay** — built with **Kotlin + Jetpack Compose + Material 3** (`minSdk 26`, `targetSdk 35`) and **zero paid dependencies**.

---

## What's New in `v5.0.0-forge1` (FORGE Edition)

### Production Reliability, Security & Grounded Memory
- **Real Biometric Approval Gate**: `MainActivity` now runs native `BiometricPrompt` (`BIOMETRIC_STRONG` + `DEVICE_CREDENTIAL` PIN fallback) when `ULTRON` gates sensitive actions (`termux_run`, self-editing), logs outcomes to `security_events`, and replays the exact approved command automatically.
- **Live Termux Result Streaming**: `TermuxResultReceiver` stdout/stderr/exit codes now stream straight into Talk and persist to SQLite instead of being silently dropped.
- **Grounded AI Context & Restart Continuity**: Every cloud AI prompt now receives your top saved memories, learned installed app structures, and active `SKILL.md` skills — and the orchestrator re-seeds the last 16 saved chat turns on relaunch so ROSE remembers your ongoing project.
- **SQLite DB v3 (Non-Destructive Migration)**: Chat file/preview attachment cards (`saved_files`, `preview_path`) and **Marketplace rollback snapshots** (`marketplace_snapshots`) now survive app restarts.
- **Reactive Capability Marketplace & Honest GitHub Diagnostics**: `MarketplaceScreen` collects live `StateFlow`s (`entriesFlow`, `snapshotsFlow`) so chat-triggered `github_search` / `create_skill` updates appear immediately, and HTTP 403/429 rate-limit errors surface clearly instead of claiming "no repos found".
- **Smooth Mic Handoff & Core-Colored Overlay Pill**: Manual voice taps pause and resume `RoseVoiceService` cleanly to prevent `ERROR_RECOGNIZER_BUSY` contention, and the floating cross-app HUD pill matches each core agent's signature color (`ROSE` pink, `FRIDAY` cyan, `JARVIS` gold, `ULTRON` crimson).
- **Hardened Accessibility & Off-Main DB Writes**: `RoseAccessibilityService` throttles noisy UI events (400 ms snapshot / 1.5 s per-app learn cooldown), wraps node calls against stale UI trees, and writes learned app structures on `Dispatchers.IO`.
- **In-Talk Workspace Files Picker & WebView Hardening**: Tap the new folder icon right in Talk to preview, export, or delete workspace files; `HtmlPreviewOverlay` now destroys its `WebView` via `DisposableEffect` and shows a dismissible banner on JavaScript runtime errors.
- **Backup & Lint Hygiene**: Added `backup_rules.xml` (`fullBackupContent`) for API 26–30 parity and cleaned obsolete SDK qualifiers.

---

## Core Capabilities (Preserved from `v4.0` APEX & `v3.0` Aura)
- **Hands-Free Cross-App Wake-Word Voice** (`Hey Rose`, `Hey Jarvis`, `Hey Friday`, `Hey Ultron`) with 15s follow-up window, floating overlay pill, and persistent notification Pause/Stop controls.
- **Live Progress Stream + Interrupt & Mid-Task Steering** with `STOP` and unlocked input/mic while tasks run.
- **Real File Creation + Auto-Extraction + Sandboxed Live HTML Preview** (Mobile/Desktop + Code/Preview + Reload + Copy + `Downloads/ROSE/` export).
- **96-Particle Swirling HUD**, **3 Core Agents + 10 Departments / 100 Sub-Agents**, **2D Blueprint Office**, **3D Neural Galaxy**, **CameraX Vision AI**, and **Proactive Whisper Pill**.
- **Cloud AI Connection (Zero Ollama)**: 1-tap **Smart Connect** for **OpenRouter** (`openrouter/free`), **Google Gemini** (`gemini-helium`), **Groq** (`openai/gpt-oss-120b`), **NVIDIA NIM**, and **Custom OpenAI-compatible** APIs.

---

## Direct APK Download (No Laptop, No Unzip!)

Download **`ROSE-OS-latest.apk`** directly from [GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest) and read **[docs/BEGINNER_GUIDE.md](docs/BEGINNER_GUIDE.md)** for the 2-minute setup.
