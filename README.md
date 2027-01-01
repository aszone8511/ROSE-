# ROSE OS — SENTINEL Edition (`v6.0.0-sentinel1`)

**Project ROSE** is a free, open-source, phone-first Android AI assistant, **circular home screen launcher**, and **biometric lock screen overlay** — built with **Kotlin + Jetpack Compose + Material 3** (`minSdk 26`, `targetSdk 35`) and **zero paid dependencies**.

---

## What's New in `v6.0.0-sentinel1` (SENTINEL Edition)

### Security Enforcement, Portable Backups & Lifecycle Polish
- **Enforced Guest Lock End-to-End**: Selecting Guest Mode on the lock screen now locks the active app session to `LIMITED_GUEST` across Home, Talk, background wake commands, Camera Vision AI, Notification Digest, Voice profiles, Memory, Workspace Files, and Termux — displaying a tap-to-unlock Owner biometric banner until verified.
- **Hardened Transport, Broadcast & Permission Surface**: Made `TermuxResultReceiver` private (`android:exported="false"`), replaced global cleartext traffic with `network_security_config.xml` (HTTPS everywhere; HTTP allowed only for `localhost`/`127.0.0.1`/`10.0.2.2` local MCP servers), and removed 6 unused Android permissions.
- **Portable No-Secret JSON Backup & Restore**: New `RoseBackupCodec` exports memories, learned app maps, lessons, user profiles, and Marketplace state to `rose-backup.json` (workspace + `Downloads/ROSE/`) or clipboard — explicitly omitting API keys — and merges safely on restore while preventing non-owner profiles from escalating to `OWNER`.
- **Termux Self-Edit Diff & Revert Controls**: Added `Status & Diff` and `Revert Changes` actions in `Studio → Memory` routed through **ULTRON**'s `BiometricPrompt`/PIN gate with live stdout/stderr/exit-code streaming into Talk, plus safer `git checkout -B` scripts.
- **CameraX Rotation Fix & Memory Hygiene**: Vision AI now rotates captured frames using `image.imageInfo.rotationDegrees` before downscaling and recycles intermediate `Bitmap` objects in `finally`.
- **Studio Lifecycle, Async Loading & Data Cleanup**: Control Studio now refreshes Mic/Camera/Overlay/Battery/Termux status on `ON_RESUME`, loads SQLite/workspace data on `Dispatchers.IO`, derives the AI key badge reactively, sanitizes new guest IDs, and adds delete buttons for memories, learned apps, and non-owner guests.
- **Notification Listener & CI Modernization**: `RoseNotificationListenerService` ignores ROSE's own alerts, reads `EXTRA_BIG_TEXT`, deduplicates alerts, and guards clipboard reads; `AiRouter` points to `Studio → AI Brain`; GitHub Actions updated to current verified releases.

---

## Core Capabilities (Preserved from `v5.0` FORGE, `v4.0` APEX & `v3.0` Aura)
- **Real Biometric Approval Gate, Live Termux Streaming, Grounded Memory & DB v3 Persistence** (chat attachment cards + Marketplace rollback snapshots).
- **Hands-Free Cross-App Wake-Word Voice** (`Hey Rose`, `Hey Jarvis`, `Hey Friday`, `Hey Ultron`) with smooth manual mic handoff, 15s follow-up window, core-colored floating overlay pill, and persistent notification Pause/Stop controls.
- **Live Progress Stream + Interrupt & Mid-Task Steering** with `STOP` and unlocked input/mic while tasks run.
- **Real File Creation + Auto-Extraction + Sandboxed Live HTML Preview** (Mobile/Desktop + Code/Preview + Reload + Copy + `Downloads/ROSE/` export + JS error console banner).
- **96-Particle Swirling HUD**, **3 Core Agents + 10 Departments / 100 Sub-Agents**, **2D Blueprint Office**, **3D Neural Galaxy**, **CameraX Vision AI**, and **Proactive Whisper Pill**.
- **Cloud AI Connection (Zero Ollama)**: 1-tap **Smart Connect** for **OpenRouter** (`openrouter/free`), **Google Gemini** (`gemini-helium`), **Groq** (`openai/gpt-oss-120b`), **NVIDIA NIM**, and **Custom OpenAI-compatible** APIs.

---

## Direct APK Download (No Laptop, No Unzip!)

Download **`ROSE-OS-latest.apk`** directly from [GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest) and read **[docs/BEGINNER_GUIDE.md](docs/BEGINNER_GUIDE.md)** for the 2-minute setup.
