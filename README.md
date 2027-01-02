# ROSE OS — GENESIS Edition (`v10.0.0-genesis1`)

**Project ROSE** is a free, open-source, phone-first Android AI assistant, **circular home screen launcher**, and **biometric lock screen overlay** — built with **Kotlin + Jetpack Compose + Material 3** (`minSdk 26`, `targetSdk 35`), **zero paid dependencies**, and **free cloud AI APIs only** (zero Ollama presets).

---

## What's New in `v10.0.0-genesis1` (GENESIS Edition)

- **Dual-Process System-1 / System-2 Intelligence (`CognitiveRouter`)**: Deterministic tasks and learned UI skills execute at **0 tokens**, escalating novel or complex goals to parallel DAG planning or critique-and-revise execution.
- **EAM UI World Graph & Compiled Skills**: ROSE remembers app layouts via structural fingerprints (`stripLeafText` privacy protection), avoids sensitive edges with Dijkstra routing, and compiles ≥2 verified non-guest traces into reusable slot-parameterized skills with automatic System-2 drift recovery.
- **Semantic Task Programs & Lane-Safe Parallel DAG**: Executes independent waves in parallel with deterministic `SCREEN_UI`, `TERMUX`, and `FILE_PATH` mutex lanes, shared `GlobalBeliefState`, targeted `error_class` replanning, and 0-token `ProcessRewardVerifier` checks.
- **Causal Memory, Brier Calibration & Bandit Routing**: Tracks real token usage, served models, latency, 429 cooldowns, Brier calibration, and empirically ranks fallback models via `BanditModelRouter`.
- **3-Tier Verified Self-Evolution & Budgeted Dream Cycle**:
  - **Tier 1**: Verified UI skill compiler (1-tap toggle/delete).
  - **Tier 2**: `GepaPromptEvolver` + `ParetoFrontier` gated by 24 zero-call deterministic JVM checks, protected `security`/`verifier` prompts, 1-tap `Rollback`, and auto-rollback on regression.
  - **Tier 3**: Atomic Git Data API Draft PRs (`rose-evo/*`) enforced by `EvolutionAllowlist` + API-only `evolution-guard.yml` + `BiometricPrompt` + matching `head_sha` + green CI.
  - **Dream Cycle**: Native charging-only `JobScheduler` maintenance (battery ≥ 40%, default `12` HTTP attempts/day cap).
- **Consolidated Evolution Lab UI**: Full-screen Obsidian Nebula hub (**Score**, **Skills**, **GEPA**, **PRs**) accessible from **Office → Pulse** and **Studio → AI Brain**.
- **Verified Cert-Pinned OTA Self-Updater**: Checks GitHub Releases (ETag-cached), verifies `ROSE-OS-latest.apk.sha256` + optional pinned signing cert SHA-256, and hands verified APKs to Android `PackageInstaller`.
- **Backup Codec v2 & Security Hardening**: Persisted `is_guest_locked`, canonical `SensitiveActionGuard`, `SecretScrubber` on all evolution tables, and v2 JSON backups (backward-compatible with v1, excluding sensitive edges and secrets).

---

## Documentation
- **[docs/BEGINNER_GUIDE.md](docs/BEGINNER_GUIDE.md)** — Phone setup, optional stable signing secrets & fine-grained PAT guide
- **[ARCHITECTURE.md](ARCHITECTURE.md)** — GENESIS v10.0 system architecture
- **[SECURITY.md](SECURITY.md)** — Security, privacy & evolution sandbox model
- **[TESTING.md](TESTING.md)** — Automated verification vs. on-device checklist
- **[CHANGELOG.md](CHANGELOG.md)** — Release history

---

## Direct APK Download (No Laptop, No Unzip!)
Download **`ROSE-OS-latest.apk`** (and optional **`ROSE-OS-latest.apk.sha256`**) directly from [GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest).
