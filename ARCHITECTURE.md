# ROSE OS — Architecture (`v10.0.0-genesis1`)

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
   ├── CognitiveRouter (Dual-Process System-1 / System-2)
   │      ├── SYS1_FAST_PATH (0 tokens: math, time, app launch, device controls)
   │      ├── SYS1_SKILL     (0 tokens: CompiledSkill replay over EAM UI World Graph)
   │      ├── SYS2_SIMPLE    (single-agent AgenticToolLoop)
   │      ├── SYS2_STP_DAG   (SemanticTaskProgram + GlobalBeliefState + parallel lane-safe DAG)
   │      └── SYS2_CRITIQUE_REVISE (multi-step + budgeted ProcessRewardVerifier critique)
   │
   ├── ModelRegistry (8 independent specialist configs -> ProviderAccount -> VaultKeyRef -> SecureKeyVault)
   │      ├── planner, researcher, coder, automation, vision, memory_docs, security, verifier
   │      ├── BanditModelRouter (Thompson-style fallback ordering from real telemetry + 429 cooldowns)
   │      └── Recorded fallback log (SQLite model_routing_logs, bounded 500 rows)
   │
   ├── EpisodeStore + BrierCalibrationCalculator (causal episodes, tokens, latency, confidence calibration)
   │
   ├── Self-Evolution Ecosystem (3 Verified Tiers)
   │      ├── Tier 1: SkillCompiler (≥2 verified non-guest traces -> parameterized CompiledSkill)
   │      ├── Tier 2: GepaPromptEvolver + ParetoFrontier + DreamCycleEngine (24 0-call checks + daily cap)
   │      └── Tier 3: GitHubEvolutionClient (atomic Git Data API Draft PR + evolution-guard.yml + BiometricPrompt)
   │
   └── AgentMessageBus (structured AgentMessage, hop/msg/LLM budgets, SHA-256 dedup, SecretScrubber)
          └── Bridges to AgentEventBus + Galaxy Topology + Office Ops Pulse + Evolution Lab
```

## Key Subsystems

1. **Dual-Process Cognitive Routing (`core/orchestrator/CognitiveRouter.kt`)**
   - Routes deterministic commands and previously compiled UI skills down **0-token System-1 paths**, escalating novel or multi-step goals to **System-2** (`SYS2_SIMPLE`, `SYS2_STP_DAG`, or `SYS2_CRITIQUE_REVISE`) based on prompt complexity and active preference.
   - If a compiled skill drifts at runtime, `SkillReplayEngine` cleanly hands off to System-2 recovery.

2. **EAM UI World Graph & Zero-Token Compiled Skills (`core/world/`, `core/skills/`)**
   - `StructuralFingerprinter` hashes normalized accessibility hierarchies (`stripLeafText` strips leaf text during passive observation) into layout-stable screen node hashes.
   - `UiWorldGraph` stores nodes and Beta-posterior edges (`successAlpha`, `failBeta`, `isSensitive`), plans safe Dijkstra routes avoiding sensitive/unreliable edges, and dual-writes to legacy `app_maps` for `v9` compatibility.
   - `SkillCompiler` distills ≥2 verified non-guest traces into slot-parameterized `CompiledSkill`s; `SkillReplayEngine` enforces `PermissionPolicy`, Guest isolation, `BiometricPrompt`, and per-edge `SensitiveActionGuard` before each tap/type.

3. **Semantic Task Programs, Parallel Lane-Safe DAG & Active Verifier (`core/orchestrator/`)**
   - `SemanticTaskProgram` carries typed variables, safe predicate evaluation (`conditionExpr`), and bounded loop caps (`maxIterations = 5`).
   - `GlobalBeliefState` holds verified facts shared across specialist waves.
   - `MultiAgentPlanExecutor` executes independent waves concurrently inside `coroutineScope` using deterministic lane mutexes (`SCREEN_UI`, `TERMUX`, `FILE_PATH:<norm>` with sorted multi-lock ordering for `file_move`) and targeted `error_class` replanning (max 2 repairs).
   - `ProcessRewardVerifier` performs 0-token deterministic checks (`disk_exists`/`disk_verified_exists`, `disk_moved`/`disk_dest_exists && disk_source_removed`, foreground app, readbacks) plus optional budgeted critique.

4. **Causal Memory, Calibration & Bandit Fallback Routing (`core/memory/EpisodeStore.kt`, `core/ai/BanditModelRouter.kt`)**
   - Tracks real HTTP usage tokens, actual model served, latency, `Retry-After` 429 cooldowns, confidence vs. verified outcome (Brier score), and estimated tokens saved.
   - `BanditModelRouter` ranks eligible fallback models using empirical success/latency/cost while logging every fallback decision.

5. **Three-Tier Verified Self-Evolution & Dream Cycle (`core/evolution/`)**
   - **Tier 1 (`SkillCompiler`)**: Auto-promotes verified UI skills (≥2 non-guest runs); reversible in Evolution Lab.
   - **Tier 2 (`GepaPromptEvolver` + `ParetoFrontier`)**: Runs 24 zero-call JVM deterministic checks (`DryRunSandboxEvalSuite`) before spending any live `LIVE_MICRO` eval calls. Only strictly Pareto-dominating non-security variants auto-promote (with pre-promotion snapshots, 1-tap `Rollback`, and auto-rollback on ≥15% regression over ≥5 owner runs).
   - **Tier 3 (`GitHubEvolutionClient` + `EvolutionProposalManager`)**: Atomic Git Data API Draft PRs (`blobs -> tree -> commit -> ref`) restricted to `EvolutionAllowlist` (≤3 files, ≤25 KB, exact unique search/replace, `added`-only under `app/src/test/java/com/rose/os/evolution/`). Verified server-side by `.github/workflows/evolution-guard.yml` (`pull_request_target`, API-only). Merge strictly requires `BiometricPrompt`, matching `head_sha`, and green CI.
   - **`DreamCycleEngine`**: Native `JobScheduler` job (`DREAM_JOB_ID = 9002`, charging + battery ≥ 40% + network + no active 429 cooldown + daily HTTP attempt cap default `12`). `onStopJob()` cancels active coroutines and requests backoff.

6. **Verified OTA Self-Updater (`core/update/`, `platform/update/`)**
   - `ReleaseUpdateChecker` queries GitHub Releases with ETag caching.
   - `ApkDownloader` + `ApkIntegrityVerifier` verify SHA-256 checksum against `ROSE-OS-latest.apk.sha256` and optional pinned signing certificate (`BuildConfig.OTA_EXPECTED_CERT_SHA256`) before invoking `OtaInstaller` (`PackageInstaller` session).

7. **SQLite Schema v5 & Backup Codec v2 (`RoseDatabaseHelper.kt`, `RoseBackupCodec.kt`)**
   - Additive v5 tables: `episodes`, `tool_reliability`, `ui_nodes`, `ui_edges`, `compiled_skills`, `eval_cases`, `eval_runs`, `prompt_variants`, `dream_insights`, `evolution_proposals`.
   - `RoseBackupCodec` encodes `schemaVersion = 2` (exports non-sensitive `uiEdges`, `uiNodes`, `compiledSkills`, `promptVariants`; excludes secrets/episodes/evals/Guest) while remaining backward-compatible decoding `v1` backups.

8. **Existing Core Subsystems Preserved**
   - Single-voice `RoseResponseComposer` & `VoiceEngine`, silent `WakeWordStateMachine`, cross-app `OverlayAssistantController`, `RoseTileService`, `Office` (`Pulse`, `Docs`, `Tasks`, `Roster`), `Topology`, and **Control Studio** (`AI Brain`, `Phone`, `Voice`, `Memory`) — plus the new full-screen **`Evolution Lab`** (`Score`, `Skills`, `GEPA`, `PRs`) launched from cards in `Office → Pulse` and `Studio → AI Brain`.
