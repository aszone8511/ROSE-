# Changelog

## `v10.0.0-genesis1` (2027-01-02) — GENESIS Edition
### Major Architectural Upgrades
- **Dual-Process Cognitive Routing (`CognitiveRouter`)**: Zero-token System-1 fast paths and compiled skill replay before escalating to System-2 (`SYS2_SIMPLE`, `SYS2_STP_DAG`, `SYS2_CRITIQUE_REVISE`).
- **EAM UI World Graph & Zero-Token Skill Compiler (`UiWorldGraph`, `SkillCompiler`, `SkillReplayEngine`)**: Layout-stable `StructuralFingerprinter`, Beta-posterior reliable edges, sensitive-edge-avoiding Dijkstra pathfinding, `app_maps` dual-write for `v9` compatibility, deterministic slot extraction from ≥2 verified non-guest traces, per-edge `SensitiveActionGuard`, and System-2 drift fallback.
- **Semantic Task Programs, Parallel Lane-Safe DAG & Active Verifier**: Added `SemanticTaskProgram` (typed vars, safe predicates, loop cap), `GlobalBeliefState`, parallel wave scheduling with deterministic mutex lanes (`SCREEN_UI`, `TERMUX`, sorted `FILE_PATH:<norm>` locks), targeted `error_class` replanning (max 2 repairs), and 0-token `ProcessRewardVerifier`.
- **Causal Episode Memory, Brier Calibration & Bandit Routing (`EpisodeStore`, `BanditModelRouter`)**: Full AI telemetry (`usage`/`usageMetadata`, actual model, `Retry-After` 429 cooldowns), Brier calibration scorecard, tokens-saved tracking, and empirical fallback selection.
- **3-Tier Verified Self-Evolution & Budgeted Dream Cycle (`core/evolution/`)**:
  - **Tier 1**: Auto-promoted verified UI skills (≥2 non-guest traces, 1-tap toggle/delete).
  - **Tier 2**: `GepaPromptEvolver` + `ParetoFrontier` gated by 24 zero-call deterministic JVM checks (`DryRunSandboxEvalSuite`), split live eval budget, immutable `security`/`verifier` prompts, pre-promotion snapshots, 1-tap `Rollback`, and auto-rollback on ≥15% regression over ≥5 owner runs.
  - **Tier 3**: Atomic Git Data API Draft PRs (`GitHubEvolutionClient`, `EvolutionProposalManager`) guarded by `EvolutionAllowlist` + API-only `.github/workflows/evolution-guard.yml` (`pull_request_target`) + `BiometricPrompt` + `head_sha` + green CI merge gate.
  - **Dream Cycle (`RoseMaintenanceJobService`, `DREAM_JOB_ID = 9002`)**: Native Doze-aware job gated by charging + battery ≥ 40% + network + no 429 cooldown + daily HTTP attempt cap (default `12`).
- **Consolidated Evolution Lab UI (`EvolutionLabScreen`)**: Full-screen Obsidian Nebula hub with 4 tabs (**Score**, **Skills**, **GEPA**, **PRs**) opened from cards in **Office → Pulse** and **Studio → AI Brain**.
- **Verified Cert-Pinned OTA Self-Updater**: Added `ReleaseUpdateChecker` (ETag caching), `ApkDownloader`, `ApkIntegrityVerifier` (SHA-256 + optional pinned cert SHA-256), `OtaInstaller` (`REQUEST_INSTALL_PACKAGES` + unexported `OtaInstallStatusReceiver`), and CI release emission of `ROSE-OS-latest.apk.sha256` with optional stable signing secrets.
- **SQLite Schema v5 & Portable Backup Codec v2**: 10 additive v5 tables (`episodes`, `tool_reliability`, `ui_nodes`, `ui_edges`, `compiled_skills`, `eval_cases`, `eval_runs`, `prompt_variants`, `dream_insights`, `evolution_proposals`) and v2 JSON backup (backward-compatible decoding `v1`, strips sensitive UI edges & secrets).

### Security & Reliability Fixes
- Persisted `is_guest_locked` in `SecureKeyVault` and blocked Guest failure entries from poisoning owner `lessons` / `episodes`.
- Canonical `SensitiveActionGuard` with word-boundary regexes across destructive/financial labels.
- Fixed `AiRouter` `lastRetryAfterSeconds` propagation and `ModelRegistry` HTTP-attempt budget guard (`HTTP_BUDGET_EXCEEDED`).
- Added disabled-by-default `NoOpElevatedBridge` stub (no elevated bridge bundled).
- Split GitHub Actions `build-apk.yml` permissions (`contents: read` for build/test/lint, `contents: write` only on `publish-release`) and added `gradle lintDebug` CI gate.

---

## `v9.0.0-helix1` (2027-01-01) — Helix Upgrade
- Independent per-agent model routing across 8 specialist runners, DAG planner + `IndependentEvidenceVerifier`, silent standby wake engine, cross-app floating overlay orb & Quick Settings tile, single-voice ROSE communication policy, `AgentMessageBus`, Operations Workspace (`Office`) + Real-Telemetry `Topology`, SQLite v4 Guest isolation, and `RoseMaintenanceJobService`.

---

## `v8.0.0-nova1`
- Obsidian Nebula design system, reduced-motion support, adaptive phone/tablet shell, Studio split into 4 modular tabs, on-device diagnostics checklist, and browser-chrome HTML preview.
