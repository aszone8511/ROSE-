# ROSE OS v10.0 GENESIS — Implementation Plan

> **For agentic workers:** Implementing sequentially (`10A` → `10B` → `10C` → `10D` → `10E`) with offline Gradle verification (`testDebugUnitTest`, `assembleDebug`, `lintDebug`), clean commits, and CI checkpoints after each phase.

**Goal:** Transform ROSE OS from `v9.0.0-helix1` into a dual-process, memory-grounded, self-evaluating, self-evolving Android AI environment (`v10.0.0-genesis1`, `versionCode = 11`) with verified OTA self-updates — at \$0 cost with zero extra Maven dependencies.

**Architecture:** Additive SQLite v5 schema behind pure-Kotlin repository interfaces (tested on JVM with in-memory fakes); System-1 zero-token compiled skill & UI World Graph replay with unified `SensitiveActionGuard`; System-2 lane-safe parallel `MultiAgentPlanExecutor` + `SemanticTaskProgram` + `GlobalBeliefState` + 0-token `ProcessRewardVerifier`; budgeted Idle Dream Cycle running GEPA-lite Pareto evolution over split deterministic + micro live evals; atomic Git Data API Tier-3 PRs gated by `EvolutionAllowlist` + `pull_request_target` CI guard + `BiometricPrompt`; cert-pinned SHA-256 OTA installer.

**Tech Stack:** Kotlin `2.0.21`, Android SDK (`minSdk 26`, `targetSdk 35`), Jetpack Compose Material 3, `org.json`, SQLite v5, `HttpURLConnection`, GitHub Actions (`ubuntu-latest`), JUnit 4 + `kotlinx-coroutines-test` (already cached offline).

**Spec:** `docs/superpowers/specs/2027-01-02-rose-v10-genesis-design.md`

## Global Constraints
- Zero new Maven dependencies (offline Gradle cache only).
- Zero Ollama presets in `app/src/main`.
- Zero hardcoded secrets, tokens, or committed keystores.
- All Guest Mode data isolated (`is_guest_locked` persisted in `SecureKeyVault`), excluded from learning/evolution, and purged on Owner unlock.
- `SecretScrubber.redact()` runs before persisting `episodes`, `dream_insights`, or `evolution_proposals`.
- Tier-1 & Tier-2 auto-promote non-security improvements with 1-tap `Undo`/`Rollback`; Tier-3 Kotlin PRs always require `BiometricPrompt` + `pr.head.sha == ciRun.head_sha && conclusion == "success"`.
- Dream Cycle capped at `12` HTTP attempts/day (counting retries + fallbacks), charging + battery ≥ 40% + no active 429 cooldown.
- Keep `app_maps` dual-written for `v9` compatibility; keep all existing 85 tests green.

---

### Phase 10A — Security Foundations, Telemetry, Causal Memory, Bandit Routing & Verified OTA
1. **CI & Signing hardening:**
   - Modify `app/build.gradle.kts`: `versionCode = 11`, `versionName = "10.0.0-genesis1"`, dynamic `OTA_EXPECTED_CERT_SHA256` `BuildConfig` field, optional env-driven `signingConfigs` (`ROSE_KEYSTORE_PATH`, `ROSE_KEYSTORE_PASSWORD`, `ROSE_KEY_ALIAS`, `ROSE_KEY_PASSWORD`) falling back cleanly to debug signing when unset.
   - Modify `.github/workflows/build-apk.yml`: top-level `permissions: contents: read`; add `gradle lintDebug --stacktrace`; decode `ROSE_KEYSTORE_BASE64` secret if present; emit `ROSE-OS-latest.apk.sha256`; separate `publish-release` job with `permissions: contents: write` gated on push to `main` and dynamic `v${VERSION_NAME}` tag (reading `versionName` from Gradle).
   - Modify `app/src/main/AndroidManifest.xml`: add `android.permission.REQUEST_INSTALL_PACKAGES` and `OtaInstallStatusReceiver` (unexported).
2. **Transport, AI Telemetry & Keystore Cache:**
   - Modify `app/src/main/java/com/rose/os/core/ai/AiRouter.kt`: add `putJson` and `patchJson` defaults on `HttpTransport` (implemented in `UrlConnectionTransport`); parse `usage` (`prompt_tokens`/`completion_tokens`/`total_tokens`), Gemini `usageMetadata`, actual OpenAI response `model` ID, and `Retry-After` seconds on `429` into `AiCompletionResult`.
   - Modify `app/src/main/java/com/rose/os/core/ai/ModelRegistry.kt`: cache non-secret `hasApiKey: Boolean` on `ProviderAccount`; track `account_429_until_<id>` cooldown hooks & optional `BanditModelRouter` fallback ranking hook; accept optional `attemptBudgetCounter: (() -> Boolean)?` so Dream Cycle strictly caps HTTP attempts including retries + fallbacks.
   - Modify `app/src/main/java/com/rose/os/core/orchestrator/AgenticToolLoop.kt`: support routing through `ModelRegistry` (preserving existing `AiRouter` constructor compatibility).
3. **Guest-Lock Persistence & `lessons` Leak Fix:**
   - Modify `app/src/main/java/com/rose/os/RoseApplication.kt`: persist `is_guest_locked` in `SecureKeyVault` on lock/unlock so process death cannot reset Guest Mode to Owner.
   - Modify `app/src/main/java/com/rose/os/core/orchestrator/RoseOrchestrator.kt`: guard all `selfImprovement.recordFailure(...)` calls on `permissionPolicy.isAllowed(speaker, RoseCapability.SYSTEM_FILES)` (`canReadPrivateContext`).
4. **Causal Episode Memory & Bandit Fallback Router:**
   - Create `app/src/main/java/com/rose/os/core/memory/EpisodeStore.kt`: `TaskClass`, `RouteMode`, `ErrorClass`, `EpisodeRecord`, `ToolReliabilityStats`, `EpisodeRepository` interface, `InMemoryEpisodeRepository`, `BrierCalibrationCalculator`, `EvolutionScorecard`.
   - Create `app/src/main/java/com/rose/os/core/ai/BanditModelRouter.kt`: respects explicit primary target; ranks fallbacks by UCB score **only when `sampleCount >= 5`**.
5. **SQLite v5 Additive Schema (`RoseDatabaseHelper.kt`):**
   - Bump `DB_VERSION = 5`, add all 10 tables, deterministic `edge_id` + `UNIQUE` + indexes + bounded retention pruning helpers (`pruneV5Tables()`), plus `EpisodeRepository` / `UiWorldGraphRepository` / `SkillRepository` / `EvolutionRepository` CRUD implementations.
6. **Verified OTA Self-Updater:**
   - Create `app/src/main/java/com/rose/os/core/update/ReleaseUpdateChecker.kt`: semver/tag comparator, zero-auth GitHub `releases/latest` parser with `ETag` / `If-None-Match`, extracts APK URL + `.sha256` URL (or `assets[].digest`).
   - Create `app/src/main/java/com/rose/os/platform/update/ApkIntegrityVerifier.kt`: streaming SHA-256 + `PackageInfo` signing-certificate SHA-256 pin checker.
   - Create `app/src/main/java/com/rose/os/platform/update/ApkDownloader.kt`: streaming HTTPS binary downloader allowing 302 redirects **strictly** to `github.com`, `release-assets.githubusercontent.com`, `objects.githubusercontent.com` (strips `Authorization` header on cross-host redirect; 120 MB cap).
   - Create `app/src/main/java/com/rose/os/platform/update/OtaInstaller.kt`: `canRequestPackageInstalls()` check + `ACTION_MANAGE_UNKNOWN_APP_SOURCES` intent + `PackageInstaller.Session` commit with API 31+ `PendingIntent.FLAG_MUTABLE` status receiver.
7. **Tests (`Phase10ATest.kt`):** Usage/model/`Retry-After` parsing, `hasApiKey` cache, HTTP-attempt cap across retries/fallbacks, Guest-lock persistence & `lessons` leak fix, Brier calibration, bandit `N>=5` warm-up, semver compare, redirect allowlist + auth stripping, SHA-256 & cert-pin mismatch rejection.

### Phase 10B — EAM UI World Graph & Zero-Token Compiled Skills (System-1)
- Create `app/src/main/java/com/rose/os/core/security/SensitiveActionGuard.kt` (unified canonical destructive-label + sensitive-package guard).
- Upgrade `RoseAccessibilityService.kt`: extend `ScreenElement` (`boundsInScreen`, `isEnabled`, `isChecked`, `indexInParent`), target-package window filtering (skip IME & overlay), safe API 26–33 `recycle()`, ROSE-driven trace hook (passive non-ROSE capture stays opt-in `OFF` with leaf text stripped).
- Create `core/world/StructuralFingerprinter.kt`, `core/world/UiWorldGraph.kt` (deterministic `edge_id`, Dijkstra shortest reliable path, Beta posterior update, dual-write projection to `app_maps`).
- Create `core/skills/CompiledSkill.kt`, `core/skills/SkillCompiler.kt` (≥2 verified traces, deterministic slot extraction), `core/skills/SkillReplayEngine.kt` (`PermissionPolicy` + `BiometricPrompt` gate, settle timeouts, per-edge `SensitiveActionGuard`, drift fallback to System-2).
- Tests: `Phase10BTest.kt`.

### Phase 10C — AgentProg-lite STP, Lane-Safe Parallel DAG & Deterministic Active Verifier (System-2)
- Create `core/orchestrator/CognitiveRouter.kt` (0-token scoring + fast-path/`preferredCore` precedence).
- Create `core/orchestrator/SemanticTaskProgram.kt` & `core/orchestrator/GlobalBeliefState.kt`.
- Create `core/orchestrator/ProcessRewardVerifier.kt` (0-token deterministic criteria default; budgeted LLM opt-in).
- Upgrade `MultiAgentPlanner.kt` (lane mutexes `SCREEN_UI`/`TERMUX`/`FILE_PATH:<norm>`, concurrent read/LLM/network/disjoint-file nodes, synchronized state, Main-confined `onProgress`, targeted `error_class` replanning max 2 repairs, return per-node `ModelRoutingEvent`s) & wire into `RoseOrchestrator.kt`.
- Tests: `Phase10CTest.kt`.

### Phase 10D — Split Eval Harness, GEPA-lite Evolution & Budgeted Dream Cycle
- Create `core/evolution/EvolutionAllowlist.kt` (explicit narrow allowlist).
- Create `core/evolution/DryRunSandboxEvalSuite.kt` (20+ 0-call deterministic cases + stratified 3–4 case live micro-eval).
- Create `core/evolution/ParetoFrontier.kt` (`passRate ↑`, `avgTokens ↓`, `avgLatencyMs ↓`, `promptChars ↓`).
- Create `core/evolution/GepaPromptEvolver.kt` (HTTP-attempt budget, cross-model judge vs `PROVISIONAL_SINGLE_KEY`, auto-promote non-security Tier-2 winners w/ snapshot & regression rollback).
- Create `core/evolution/DreamCycleEngine.kt` + upgrade `RoseMaintenanceJobService.kt` with separate charging+network+battery-not-low `DREAM_JOB_ID`, coroutine cancellation in `onStopJob()`, persisted `dream_http_attempts_today` (default 12), 429 cooldown & Guest-lock guards, HyperAgent-lite `dream_insights` & opportunity mining.
- Bound legacy `lessons` injection when `prompt_variants` is active.
- Tests: `Phase10DTest.kt`.

### Phase 10E — Atomic Tier-3 GitHub Evolution PR Engine & Consolidated Evolution Lab UI
- Create `.github/workflows/evolution-guard.yml` (`pull_request_target`, API file-list inspection only, mirrors `EvolutionAllowlist`, blocks edits/deletions of existing `app/src/test/` files).
- Create `core/evolution/GitHubEvolutionClient.kt` (atomic Git Data API commits, exact search/replace patch blocks `<=3 files` & `<=25 KB`, Draft PR, `/actions/runs?branch=...` poll, `pr.head.sha == ciRun.head_sha` merge guard).
- Create `core/evolution/EvolutionProposalManager.kt` + disabled-by-default `ElevatedBridge.kt` stub interface.
- Update `core/storage/RoseBackupCodec.kt` to `SCHEMA_VERSION = 2` (v1 backward-compatible read).
- Create `ui/screens/evolution/EvolutionLabScreen.kt` (Scorecard, UI World Graph & Skills manager, GEPA Pareto Frontier w/ Rollback, Dream Log & Tier-3 PRs w/ `BiometricPrompt` Approve & Merge, Fine-grained GitHub PAT setup, OTA Self-Update banner). Wire entry cards in `OfficeOpsPulseTab.kt` and `StudioAiTab.kt` (no 5th tab!) + `MainActivity.kt` biometric hook.
- Update `ARCHITECTURE.md`, `SECURITY.md`, `CHANGELOG.md`, `README.md`, `TESTING.md`, `docs/BEGINNER_GUIDE.md` (incl. 1-time GitHub Secrets keystore setup guide).
- Tests: `Phase10ETest.kt`.
