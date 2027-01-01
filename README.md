# ROSE OS — Helix Edition (`v9.0.0-helix1`)

**Project ROSE** is a free, open-source, phone-first Android AI assistant, **circular home screen launcher**, and **biometric lock screen overlay** — built with **Kotlin + Jetpack Compose + Material 3** (`minSdk 26`, `targetSdk 35`), **zero paid dependencies**, and **free cloud AI APIs only** (zero Ollama presets).

---

## What's New in `v9.0.0-helix1` (Helix Edition)

- **Single-Voice ROSE Interface**: Unified Talk screen under **ROSE** with a collapsible **"Behind the scenes"** trace drawer. Internal agent chatter is stripped before display and TTS, and `speak_replies` is respected consistently in foreground and background.
- **Independent Per-Agent Model Routing (`Studio → AI Brain`)**: Assign separate free providers, models, fallback targets, temperatures, and context budgets across 8 specialist runners (`planner`, `researcher`, `coder`, `automation`, `vision`, `memory_docs`, `security`, `verifier`). Raw API keys stay strictly inside `SecureKeyVault` via opaque `VaultKeyRef` aliases, and every fallback is recorded.
- **Multi-Step Autonomous DAG Planner**: Breaks complex natural-language requests into dependency-ordered steps with cycle rejection, live steering, tool permission guards, retries, and independent evidence verification (disk existence/location, foreground app, volume/brightness readback).
- **Silent Standby Wake Engine (No More Repeating Beeps)**: Removed the ~1 Hz `SpeechRecognizer` standby loop. Default Mode A stays completely silent using the **Floating Overlay Orb**, **Ask ROSE Quick Settings tile**, or **Notification Ask action**, with an optional chime toggle (**default `OFF`**) and a pluggable Mode B `OfflineKeywordSpotter` hook.
- **Cross-App Floating Overlay Orb**: Draggable `48dp` glowing orb over Chrome, WhatsApp, and YouTube expanding into a compact sheet with **Speak**, **Screen**, **Vision** (API 30+ on-demand screenshot analysis), **Stop**, and inline text input.
- **Enterprise Operations Workspace (`Office`)**: 4 real-telemetry tabs (**Pulse**, **Docs**, **Tasks**, **Roster**) with folder creation, file move/preview/export, live DAG progress, and real `AgentMessage` logs (removed `"Demo Flow"`).
- **Real-Telemetry Intelligence Topology (`Topology`)**: Static layered architectural map by default showing genuine age-decayed directional `AgentMessage` edges and a tap-to-inspect drawer (optional `3D Orbit` mode OFF by default).
- **Security & Privacy Hardening**: Fail-closed tool permissions, SQLite v4 Guest chat isolation (auto-purged on Owner unlock), `BiometricPrompt` gate for `HIGH`-risk Marketplace activations, opt-in Accessibility passive learning (default `OFF`) + banking/UPI/password blocklist, `SecretScrubber`, `ExternalUrlGuard`, `requestId`-correlated Termux results, and zero-dependency Doze-aware local maintenance (`RoseMaintenanceJobService`).

---

## Documentation
- **[docs/BEGINNER_GUIDE.md](docs/BEGINNER_GUIDE.md)** — 2-minute phone setup guide
- **[ARCHITECTURE.md](ARCHITECTURE.md)** — Helix v9.0 system architecture
- **[SECURITY.md](SECURITY.md)** — Security & privacy model
- **[TESTING.md](TESTING.md)** — Automated verification vs. on-device checklist
- **[CHANGELOG.md](CHANGELOG.md)** — Release history

---

## Direct APK Download (No Laptop, No Unzip!)
Download **`ROSE-OS-latest.apk`** directly from [GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest).
