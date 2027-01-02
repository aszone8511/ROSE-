# ROSE OS v10.0 — GENESIS Architecture & Hardened Master Plan (Round 5 Final)

> **Status:** Proposal awaiting Owner approval (`v9.0.0-helix1` remains untouched on `main` at `2aca91b`).
> **Constraint Check:** \$0 student budget · Phone-only (Android + Termux/AntiGem + GitHub Actions free tier) · Free cloud AI APIs only (zero Ollama in `app/src/main`) · Zero unverified self-modifying binaries · Zero new heavy Maven dependencies (pure Kotlin + Android SDK + `org.json` + SQLite v5 + extended `HttpTransport`).
> **Revision History:** Iterated across **5 adversarial rounds** — Round 1 (Naive AGI rejected) → Round 2 (CI + UI Graph flawed) → Round 3 (3-Tier + GEPA + Dream subtle flaws) → Round 4 (Initial GENESIS lock) → **Round 5 (Independent Principal Builder Audit: 10 real code/Android/CI flaws fixed below)**.

---

## 1. Research Foundation (2025–2026 Frontier Agent Literature)

| Frontier Research | Key Finding | Direct Translation into ROSE v10 |
| --- | --- | --- |
| **[Executable Agentic Memory (EAM)](https://arxiv.org/abs/2605.12294)** (May 2026) | Treating GUI memory as a state-transition graph `(state, action) → next_state` with action-group mining beats UI-TARS-7B by up to **+19.6%** on AndroidWorld, cuts token cost **6×**, and hits **2.8s** average latency. | Add a real **UI World Graph** + compiled multi-step macro skills (0 LLM tokens on cache hits), keeping `app_maps` as a compatibility projection. |
| **[Evidence-Constrained Trace Reuse](https://arxiv.org/html/2610.31712v1)** (Oct 2026) | Replay fails when apps update unless guarded by **precondition checks**, **confidence scores**, and fallback/repair to reasoning. | Structural multi-anchor fingerprints + Beta-posterior edge reliability + precondition/postcondition checks; fall back to System-2 repair on UI drift. |
| **[AgentProg](https://arxiv.org/abs/2512.10371)** (Dec 2025) | Long-horizon GUI tasks collapse when history grows linearly. A **Semantic Task Program (STP)** with variables, branches, loops, and a **Global Belief State** prevents context collapse. | Upgrade [MultiAgentPlanner.kt](file:///home/antigravity/aszone8511/ROSE-/app/src/main/java/com/rose/os/core/orchestrator/MultiAgentPlanner.kt) from flat `Map<String, String>` artifacts to typed `ProgramState` + `BeliefState` + conditional replanning. |
| **[GUI-PRA](https://aclanthology.org/2026.emnlp-main.1304.pdf)** (EMNLP 2026) | Passive single-pass critics miss errors. Synthesizing explicit **verification criteria** first and actively gathering evidence improves success **+5.0 to +6.5 SR pts**. | Upgrade `UltronVerifier` to **Criterion-Driven Active Verification** (0-token deterministic checks by default; optional budgeted LLM criteria for deep tasks). |
| **[GEPA: Reflective Prompt Evolution](https://arxiv.org/abs/2507.19457)** (ICLR 2026 Oral) | Reflecting on failure trajectories in natural language + selecting non-dominated candidates on a **Pareto frontier** outperforms GRPO by up to **+20%** with **35× fewer rollouts** — with **frozen model weights**. | Build **Tier-2 Self-Evolution**: mutate `AgentModelConfig` prompts/sampling via failure reflection, test on split deterministic + micro live evals, and promote Pareto winners without fine-tuning. |
| **[Darwin Gödel Machine (DGM)](https://arxiv.org/abs/2505.22954)** (May 2025) & **[HyperAgents (DGM-H)](https://arxiv.org/abs/2603.19461)** (Mar 2026) | Branching variant archive + empirical benchmark gate in a **sandbox** + editable **meta-improvement strategy** (persistent insights, causal hypotheses). | Build **Tier-3 Evolution** via atomic GitHub PR + **read-only-CI-guarded GitHub Actions sandbox** + editable `dream_insights` log — strictly scoped to an explicit safe allowlist + human `BiometricPrompt` gate. |
| **Non-Root Elevated Android Tooling** ([Shizuku](https://github.com/RikkaApps/Shizuku), [Pradeo 2026 analysis](https://pradeo.com/en/blog/shizuku-the-legitimate-tool-that-gives-malware-access-to-android/)) | Shizuku exposes `uid 2000` shell APIs without root, creating high abuse risk if granted broadly. | Keep official Android APIs + Accessibility + Termux `RUN_COMMAND` default; leave `ElevatedBridge` as a disabled-by-default stub for future opt-in power users. |

---

## 2. Verified Gaps in ROSE OS `v9.0.0-helix1`

Confirmed directly from the current codebase (`85` passing JUnit tests, no `gradlew` wrapper, no Robolectric):
1. **`app_maps`** ([RoseDatabaseHelper.kt](file:///home/antigravity/aszone8511/ROSE-/app/src/main/java/com/rose/os/platform/storage/RoseDatabaseHelper.kt#L73)) stores flat `known_elements` lists — no screen IDs, actions, transitions, or preconditions.
2. **`MultiAgentPlanExecutor`** ([MultiAgentPlanner.kt](file:///home/antigravity/aszone8511/ROSE-/app/src/main/java/com/rose/os/core/orchestrator/MultiAgentPlanner.kt#L287-L349)) retries the exact same failed call, has unsynchronized mutable maps/lists, no failure diagnosis/replanning, no belief state, and truncates artifacts at `take(1800)`.
3. **`AgenticToolLoop`** bypasses `ModelRegistry` and calls `AiRouter.complete()` directly; `RoseOrchestrator` only reads `lastEventForAgent("planner")` after DAG runs, dropping specialist call telemetry.
4. **`AiRouter`** ([AiRouter.kt](file:///home/antigravity/aszone8511/ROSE-/app/src/main/java/com/rose/os/core/ai/AiRouter.kt)) does not parse `usage` / Gemini `usageMetadata`, does not read OpenAI response `model` (hiding actual model family behind `openrouter/free`), does not persist `Retry-After` / 429 cooldowns, and `UrlConnectionTransport` only offers `get()` / `postJson()` (UTF-8, 2 MB cap, no redirects).
5. **`canUseDag`** ([RoseOrchestrator.kt](file:///home/antigravity/aszone8511/ROSE-/app/src/main/java/com/rose/os/core/orchestrator/RoseOrchestrator.kt#L694)) uses `" and "` / `" then "` / `>= 12 words`.
6. **Guest-mode leak (REAL pre-existing bug found in Round 5!):** `RoseApplication._isGuestLocked` is in-memory only (process kill resets it to `false`/Owner!), and `RoseOrchestrator` calls `selfImprovement.recordFailure(prompt, ...)` even when `canReadPrivateContext == false`, leaking Guest prompts into Owner SQLite `lessons`!
7. **OTA & CI gaps:** `build-apk.yml` has top-level `permissions: contents: write` (even on `pull_request`), no `lintDebug` step, hardcoded `tag_name: v9.0.0-helix1`, no stable signing keystore (every debug APK gets a different cert!), no `.sha256` sidecar, and `AndroidManifest.xml` lacks `REQUEST_INSTALL_PACKAGES`.
8. **Accessibility replay gaps:** `ScreenElement` lacks `boundsInScreen`, `isEnabled`, `isChecked`, `indexInParent`; `RoseAccessibilityService` exits early when `passiveLearningEnabled == false`, ignores click/scroll/text events, doesn't filter out IME/overlay windows, and doesn't `recycle()` nodes on API 26–33.
9. **`RoseMaintenanceJobService`** lacks `setRequiredNetworkType`, `setRequiresCharging`, and coroutine cancellation in `onStopJob()`.
10. **Navigation constraint:** `SetupAndVisionScreen` (`AI Brain`, `Phone`, `Voice`, `Memory`) and `OfficeScreen` (`Pulse`, `Docs`, `Tasks`, `Roster`) both already fill 4-slot `RoseSegmentedBar`s (`weight(1f)` + ellipsis), so a 5th tab truncates on narrow phones.

---

## 3. Iterative Design & Self-Critique Log (Rounds 1 → 5)

| Round | Focus | Key Flaws Caught & Eliminated |
| --- | --- | --- |
| **Round 1** | Naive unbounded Termux self-editing AGI | **REJECTED:** burns free quotas overnight; Termux Gradle OOMs (4–8 GB RAM); unverified edits to `main` / security can brick the phone or disable `BiometricPrompt`. |
| **Round 2** | UI Graph + GitHub CI PR + GEPA | **FIXED in R3:** lacked frozen eval bench (Goodhart trap), raw text replay broke across app updates, no Self-Model/calibration, flat string artifacts, no dual-process token economy. |
| **Round 3** | 3-Tier Evolution + Dual-Process + Dream Cycle | **FIXED in R4:** LLM self-judging bias → cross-provider judge; prompt bloat → `promptChars` Pareto penalty; broad PAT risk → fine-grained PAT + CI guard; mid-replay sensitive screens → per-edge guard; upfront PAT blocker → graceful zero-PAT degradation. |
| **Round 4** | Initial GENESIS Lock | **Sent to fresh adversarial Principal Builder Reviewer** — uncovered **10 concrete Android/CI/security/quota contradictions** (summarized below). |
| **Round 5** | **Hardened Final Spec (this document)** | Fixed all 10 findings directly in architecture, security, DB schema, CI, and phase breakdown: (1) stable CI signing keystore + dynamic versioning + `.sha256` + streaming allowlisted redirect downloader + `REQUEST_INSTALL_PACKAGES` + `FLAG_MUTABLE` receiver + ETag caching; (2) split 0-call deterministic suite + 3–4 case stratified live micro-eval + hard **HTTP-attempt** budget + persisted 429 cooldown + `usage`/`model` parsing + graceful 1-key provisional mode; (3) `build-apk.yml` `contents: read` default + `pull_request_target` API-only `evolution-guard.yml` + **explicit narrow allowlist** (no edits to existing tests, Gradle, Manifest, `res/xml`, security, updater, evolution, or `MainActivity`); (4) atomic Git Data API commits + `putJson`/`patchJson` + search/replace patches + `head_sha` CI match; (5) realistic `FLAG_SECURE` note (cannot detect via Accessibility!) + ROSE-executed default capture + extended `ScreenElement` + window filtering + unified destructive guard + `PermissionPolicy` gate on replay + slot extraction rule; (6) resource-lane mutexes for parallel DAG + Main-confined `onProgress` + 0-token deterministic GUI-PRA default + `CognitiveRouter` scoring; (7) **fix existing Guest-lock persistence & `lessons` leak** + separate charging/network Dream `JobInfo` + `onStopJob` cancel + `SecretScrubber` before `episodes` insert; (8) route `AgenticToolLoop` via `ModelRegistry` + per-node routing events + cached `hasApiKey` + `TaskClass` enum + `N >= 5` bandit warm-up; (9) complete SQLite v5 columns/constraints/indexes/pruning + dual-written `app_maps` compat + `RoseBackupCodec` v2 + pure-Kotlin repo fakes for JVM tests; (10) single dedicated `EvolutionLabScreen` (no cramped 5th tab!) + `lintDebug` in CI. |

---

## 4. Approaches Considered

| Approach | Summary | Trade-off | Decision |
| --- | --- | --- | --- |
| **A. Incremental Patch (v9.1)** | OTA checker + a few phone tools + static macros. | Low risk, low ambition — still a conventional assistant. | Rejected. |
| **B. On-Device Termux Builds + Local Weights Tuning** | Compile APKs / tune models inside Termux. | Phone RAM OOMs; violates zero-Ollama constraint; unsafe without sandboxed CI. | Rejected. |
| **C. GENESIS (Round 5 Hardened)** | Dual-Process core + EAM World Graph + 3-Tier Verified Evolution (split evals, allowlisted CI PRs, cert-pinned OTA) + Evolution Lab. | Larger scope (shipped cleanly across 5 independent phases `10A`–`10E`), genuinely frontier-grade, \$0, safe, measurable. | **Recommended ✅** |

---

## 5. Hardened GENESIS Architecture

```text
User (Voice / Overlay Orb / Quick Settings / Talk)
   │
   ▼
[Dual-Process Cognitive Router]  (0-token complexity + skill-confidence scoring;
   │                              preserves explicit fast-paths & preferredCore)
   ├── System-1 FAST PATH (0 LLM tokens, <150ms–2s)
   │     ├── CompiledSkill replay (PermissionPolicy + BiometricPrompt + unified destructive guard)
   │     ├── UI World Graph shortest reliable path (edge Beta score ≥ 0.78, target-window filtered)
   │     └── Official Android fast-path tools
   │
   └── System-2 DEEP REASONING PATH (lane-mutex safe, interruptible, hard HTTP-attempt budget)
         ├── Semantic Task Program (STP) + GlobalBeliefState (AgentProg-lite)
         ├── Lane-aware parallel DAG scheduler:
         │     ├── Serial mutex lanes: SCREEN_UI, TERMUX, FILE_PATH:<norm>
         │     └── Parallel allowed: read-only, network, LLM, disjoint file paths
         ├── Plan-Critique-Revise (only when high-uncertainty & budget allows)
         ├── Bandit-Aware ModelRegistry (routes AgenticToolLoop too; N≥5 warm-up; caches hasApiKey)
         ├── Targeted Failure Diagnosis & Replanning (max 2 targeted repairs, never blind retry)
         └── Criterion-Driven Active Verifier (GUI-PRA: 0-token deterministic default; budgeted LLM opt-in)
   │
   ▼
[Causal Episode Logger + Calibrated Self-Model]  ──► SQLite v5 (SecretScrubber before insert; Guest excluded)
   │
   ▼
[3-Tier Verified Self-Evolution Engine]  (separate charging + network Dream Job, hard HTTP-attempt cap)
   ├── TIER 1 · Skill & Macro Compiler (≥2 verified ROSE-executed traces; auto-promote w/ 1-tap Undo)
   ├── TIER 2 · GEPA-lite Reflective Policy Archive
   │     ├── Split eval: 0-call Deterministic JVM Suite + 3–4 stratified Live Micro-Eval cases/night
   │     ├── Cross-model judge ONLY when ≥2 distinct response model families exist; else PROVISIONAL
   │     └── Pareto frontier (passRate ↑, avgTokens ↓, avgLatencyMs ↓, promptChars ↓); 1-tap Rollback
   └── TIER 3 · DGM-H Code Evolution via Atomic GitHub PR + CI
         ├── Git Data API atomic commit (blobs → tree → commit → ref), search/replace patch (≤3 files)
         ├── STRICT ALLOWLIST (only pure-Kotlin non-security feature/skill/prompt-template/new-test paths)
         ├── `evolution-guard.yml` on `pull_request_target` (API file-list check ONLY; never executes PR code)
         ├── Poll `/actions/runs?branch=...` -> require `pr.head.sha == run.head_sha && conclusion == "success"`
         └── Owner `BiometricPrompt` Approve & Merge -> Signed Cert-Pinned + SHA-256 Verified OTA Installer
```

### Security Invariants (Hardened Round 5)
1. **Tier-3 Explicit Allowlist** (far safer than a denylist — anything outside this list is rejected both in-app by `EvolutionAllowlist.kt` AND on GitHub by `evolution-guard.yml`):
   - **ALLOWED for Tier-3 PRs:**
     - `app/src/main/java/com/rose/os/core/orchestrator/skills/` *(new/updated declarative local skills)*
     - `app/src/main/java/com/rose/os/core/prompts/` *(specialist prompt templates)*
     - `app/src/main/java/com/rose/os/core/proactive/` *(non-security brief rules)*
     - `app/src/main/java/com/rose/os/core/ui/` *(formatters & markdown helpers)*
     - **NEW** files only under `app/src/test/java/com/rose/os/evolution/` *(never modify/delete any existing test file!)*
   - **ALWAYS FORBIDDEN (implicit denial):** `build.gradle.kts`, `app/build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `AndroidManifest.xml`, `app/src/main/res/xml/*`, `.github/workflows/*`, `core/security/*`, `SecureKeyVault.kt`, `RoseAccessibilityService.kt`, `OtaInstaller.kt`, `ApkIntegrityVerifier.kt`, `GitHubEvolutionClient.kt`, `EvolutionProposalManager.kt`, `EvolutionAllowlist.kt`, `GepaPromptEvolver.kt`, `ParetoFrontier.kt`, `DryRunSandboxEvalSuite.kt`, `MainActivity.kt`, `LockScreenActivity.kt`, `CommunicationPolicy.kt`, `ExtensionsEngine.kt`, `AndroidToolExecutor.kt`, `RoseDatabaseHelper.kt`, `ModelRegistry.kt`, and any modification/deletion of existing tests.
2. **CI Privilege Split:** `build-apk.yml` uses **top-level `permissions: contents: read`**. Only the dedicated `publish-release` job (gated by `if: github.event_name == 'push' && github.ref == 'refs/heads/main'`) gets `permissions: contents: write`. Add `gradle lintDebug --stacktrace` to CI.
3. **GitHub Branch Protection:** On a public repo (free GitHub tier), protect `main` requiring `evolution-guard` + `build` checks and disallowing direct PAT pushes to `main`. *(If repo is private, fine-grained PAT cannot enforce branch protection on Free — confirm repo visibility!)*
4. **OTA Integrity:** Commit a **stable release/debug signing config driven by GitHub Actions Secrets** (`ROSE_KEYSTORE_BASE64`, `ROSE_KEYSTORE_PASSWORD`, `ROSE_KEY_ALIAS`, `ROSE_KEY_PASSWORD`) so updates share a constant signing certificate! (Note: the *first* transition from the current ephemeral-signed `v9.0.0-helix1` APK requires one manual uninstall/reinstall or adopting the stable cert starting at `v10.0.0`; all subsequent OTAs verify seamlessly!) Emit `ROSE-OS-latest.apk.sha256` alongside `ROSE-OS-latest.apk` and check **both** SHA-256 and signing-cert digest before `PackageInstaller`.
5. **Unified Destructive UI Guard:** Single canonical `SensitiveActionGuard` shared by `SkillReplayEngine`, `UiWorldGraph`, and `AccessibilityService`: blocks `pay`, `send`, `transfer`, `delete`, `uninstall`, `buy`, `purchase`, `checkout`, `place order`, `submit`, `confirm`, `post`, `otp`, `verify code`, `pin`, plus halts on unexpected foreground package, `isSensitivePackage()`, ambiguous multiple matches, or icon-only unlabeled terminal buttons. *(Honest limitation: Android Accessibility API cannot read `FLAG_SECURE` directly; we rely on `isSensitivePackage()` + user-approved auto-replay app allowlist + `accessibilityDataSensitive` respect on API 34+, NOT fake per-tap screenshot probing.)*
6. **Guest Isolation Hard Fix:** Persist `is_guest_locked` inside `SecureKeyVault`, gate `selfImprovement.recordFailure()` and `episodes` / `ui_nodes` / `compiled_skills` / `dream_insights` strictly on `!isGuestLocked && canReadPrivateContext`, and run `SecretScrubber.redact()` **before** inserting `episodes.goal_text` or `error_detail`.

---

## 6. SQLite Schema v5 (Additive Migration + Dual-Written Compatibility)

All new repositories sit behind **pure-Kotlin interfaces** tested on JVM via in-memory fakes (zero Robolectric needed). Existing `app_maps` stays **dual-written as a read-compatible projection** so `StudioMemoryTab`, `ProactiveBriefEngine`, and `RoseBackupCodec` v1 continue working without breakage. `RoseBackupCodec` upgrades to `SCHEMA_VERSION = 2` (exports `compiled_skills`, `ui_nodes`/`ui_edges` non-sensitive structure, `prompt_variants`; excludes raw `episodes`, `eval_runs`, `dream_insights`, and any Guest rows).

1. `ui_nodes` (`node_hash PK`, `package_name`, `activity_hint`, `structural_sig`, `anchor_labels_json`, `visit_count`, `last_seen_ms`) + index `(package_name)` — cap **500 nodes**, LRU prune.
2. `ui_edges` (`edge_id PK` = `sha256(from_node|action_kind|target_selector|to_node)`, `package_name`, `from_node`, `to_node`, `action_kind`, `target_selector`, `success_alpha`, `fail_beta`, `is_sensitive`, `avg_latency_ms`, `last_used_ms`) + `UNIQUE(from_node, action_kind, target_selector, to_node)` + index `(package_name, from_node)` — cap **1500 edges**.
3. `compiled_skills` (`skill_id PK`, `name`, `intent_pattern`, `slots_json`, `steps_json`, `preconditions_json`, `postconditions_json`, `origin_episode_ids`, `success_count`, `fail_count`, `enabled`, `version`, `created_at_ms`) — cap **150 skills**.
4. `episodes` (`episode_id PK`, `task_id`, `goal_text` [redacted], `task_class`, `route_mode` [`SYS1_SKILL`/`SYS1_TOOL`/`SYS2_SIMPLE`/`SYS2_DAG`], `skill_id`, `prompt_variant_id`, `agent_model_map_json`, `outcome_status`, `error_class`, `error_detail` [redacted], `verifier_checks_json`, `repaired_from_sys1`, `predicted_conf`, `verified_score`, `tokens_est`, `latency_ms`, `is_guest`, `created_at_ms`) + index `(task_class, created_at_ms)` — cap **1000 rows**.
5. `tool_reliability` (`key PK` [`tool:pkg` or `model:taskClass`], `sample_count`, `alpha`, `beta`, `avg_latency_ms`, `avg_tokens_est`, `last_updated_ms`) — cap **500 keys**.
6. `eval_cases` (`case_id PK`, `category`, `prompt`, `fixture_json`, `expected_checks_json`, `eval_tier` [`DETERMINISTIC`/`LIVE_MICRO`], `is_frozen`, `source_episode_id`, `created_at_ms`) — cap **200 cases**.
7. `eval_runs` (`run_id PK`, `variant_id`, `agent_id`, `eval_tier`, `pass_rate`, `avg_tokens`, `avg_latency_ms`, `prompt_chars`, `judge_mode` [`DETERMINISTIC`/`CROSS_MODEL`/`PROVISIONAL_SINGLE_KEY`], `judge_model_id`, `details_json`, `created_at_ms`) — cap **300 runs**.
8. `prompt_variants` (`variant_id PK`, `parent_id`, `agent_id`, `instructions`, `temperature`, `max_tokens`, `fallback_targets_json`, `context_policy_json`, `timeout_policy_json`, `base_config_snapshot_json`, `pareto_active`, `status` [`CANDIDATE`/`PROMOTED`/`ARCHIVED`/`ROLLED_BACK`], `eval_run_id`, `promoted_at_ms`, `created_at_ms`) — cap **200 variants**.
9. `dream_insights` (`insight_id PK`, `kind` [`FAILURE_CLUSTER`/`OPPORTUNITY`/`META_RULE`], `hypothesis`, `evidence_count`, `status`, `created_at_ms`) — cap **200 insights**.
10. `evolution_proposals` (`proposal_id PK`, `tier` [`1`/`2`/`3`], `title`, `rationale`, `target_ref`, `branch_name`, `pr_number`, `pr_url`, `head_sha`, `ci_status`, `diff_summary`, `score_delta_json`, `status` [`PENDING`/`AUTO_APPLIED`/`APPROVED`/`REJECTED`/`ROLLED_BACK`], `created_at_ms`) — cap **200 proposals**.

*(Additional Vault/Prefs keys: `is_guest_locked`, `dream_budget_date`, `dream_http_attempts_today`, `account_429_until_<accountId>`, `github_releases_etag`, `auto_promote_tier1`, `auto_promote_tier2`, `dream_daily_http_cap`.)*

---

## 7. Phased Modular Rollout (`10A` → `10E`)

Each phase compiles cleanly, passes unit tests + `lintDebug` + CI, and ships standalone value:

### Phase 10A — Security Foundations, Telemetry, Causal Memory, Bandit Routing & Verified OTA
- **Fixes first:** Persist `is_guest_locked` in `SecureKeyVault`; gate `selfImprovement.recordFailure()` on `!isGuestLocked && canReadPrivateContext`; split `build-apk.yml` permissions (`contents: read` top-level, `contents: write` release-only) + add `gradle lintDebug --stacktrace` + stable signing keystore secrets + dynamic version tag/code + `.sha256` sidecar.
- **Core:**
  - `AiRouter.kt`: parse OpenAI `usage` + Gemini `usageMetadata` + OpenAI response `model` + `Retry-After` headers; persist per-account 429 cooldowns.
  - `ProviderAccount`: cache non-secret `hasApiKey` flag (avoid Keystore decrypt on routing checks).
  - `AgenticToolLoop.kt` routed through `ModelRegistry`; `MultiAgentPlanExecutor` returns all per-node `ModelRoutingEvent`s.
  - `core/memory/EpisodeStore.kt` (`TaskClass` enum, `ErrorClass`, `SecretScrubber`, Brier score, Guest exclusion).
  - `core/ai/BanditModelRouter.kt` (respects explicit user primary; UCB/Thompson fallback ranking **only when `sample_count >= 5`**).
  - `core/update/ReleaseUpdateChecker.kt` (ETag/`If-None-Match` + optional PAT header + semver/versionCode compare), `platform/update/ApkDownloader.kt` (streaming HTTPS binary downloader, allows 302 redirects **strictly** to `github.com`, `release-assets.githubusercontent.com`, `objects.githubusercontent.com`, strips `Authorization` header on redirect), `platform/update/ApkIntegrityVerifier.kt` (SHA-256 + signing-cert digest pin), `platform/update/OtaInstaller.kt` (`REQUEST_INSTALL_PACKAGES` + `canRequestPackageInstalls()` + `ACTION_MANAGE_UNKNOWN_APP_SOURCES` + API 31+ `PendingIntent.FLAG_MUTABLE` `PackageInstaller` status receiver).
- *Unit tests:* Brier score, Guest isolation, `hasApiKey` cache, usage/model parsing, `Retry-After` 429 cooldown, bandit warm-up, redirect allowlist + auth stripping, SHA-256/cert mismatch rejection, semver compare.

### Phase 10B — EAM UI World Graph & Zero-Token Compiled Skills (System-1)
- **Accessibility upgrades:** Extend `ScreenElement` with `boundsInScreen`, `isEnabled`, `isChecked`, `indexInParent`; filter active `windows` by target package (skip IME & ROSE's own overlay); `recycle()` nodes safely on API 26–33; capture ROSE-executed action traces by default (passive non-ROSE capture stays opt-in `OFF` and strips raw chat/message leaf text).
- **Core:**
  - `core/world/StructuralFingerprinter.kt`, `core/world/UiWorldGraph.kt` (deterministic `edge_id`, Dijkstra shortest reliable path, Beta posterior update, dual-write projection to `app_maps`).
  - `core/security/SensitiveActionGuard.kt` (unified canonical destructive-action guard + package check).
  - `core/skills/CompiledSkill.kt`, `core/skills/SkillCompiler.kt` (compile from ≥2 verified traces; deterministic slot extraction by diffing `type_text` args & varying leaf labels), `core/skills/SkillReplayEngine.kt` (gated by `PermissionPolicy` + `BiometricPrompt`, edge settle timeouts 300–2500ms, per-edge `SensitiveActionGuard`, immediate abort to System-2 repair on UI drift).
- *Unit tests:* Fingerprinting stability across minor label shifts, window-filter exclusion of overlay/IME, Dijkstra pathfinding, deterministic slot extraction, `PermissionPolicy` guest block on replay, destructive-edge abort, mid-replay drift fallback.

### Phase 10C — AgentProg-lite STP, Lane-Safe Parallel DAG & Deterministic Active Verifier (System-2)
- **Core:**
  - `core/orchestrator/CognitiveRouter.kt` (0-token scoring: explicit regex fast-path → `CompiledSkill` match → `preferredCore` → `SYS2_SIMPLE` vs `SYS2_STP_DAG` vs `SYS2_CRITIQUE_REVISE`).
  - `core/orchestrator/SemanticTaskProgram.kt` + `GlobalBeliefState.kt` (typed vars, `if` branch, bounded loop `maxIterations = 5`, belief invalidation on contradicting observation).
  - Upgrade `MultiAgentPlanner.kt`: synchronized state + Main-confined `onProgress`; **resource-lane mutexes** (`SCREEN_UI`, `TERMUX`, `FILE_PATH:<norm>`) so only safe read/LLM/network/disjoint-file nodes execute in parallel; targeted `error_class` replanning (max 2 repairs instead of blind identical retry).
  - `core/orchestrator/ProcessRewardVerifier.kt`: **0-token deterministic criterion checks** by default; optional LLM criterion/critique gated on explicit per-task HTTP budget (`maxLlmCallsPerTask` raised selectively only for deep `SYS2_CRITIQUE_REVISE` tasks, strictly bounded).
- *Unit tests:* Router precedence, lane-mutex serialization of UI/same-file nodes + concurrency of disjoint nodes, belief invalidation, conditional skip, replanning recovery on mock failure, criterion rejection of fake tool success.

### Phase 10D — Split Eval Harness, GEPA-lite Evolution & Budgeted Dream Cycle
- **Core:**
  - `core/evolution/EvolutionAllowlist.kt` (explicit narrow allowlist, mirrored in CI).
  - `core/evolution/DryRunSandboxEvalSuite.kt`: **two distinct tiers** — (a) 20+ case **0-call Deterministic JVM Suite** (routing, JSON extraction, permissions, tool-arg extraction, skill replay) and (b) **3–4 case stratified Live Micro-Eval** (actually sends `systemInstructions` to the cloud model, accumulated across nights or run manually).
  - `core/evolution/ParetoFrontier.kt` (multi-objective: `passRate ↑`, `avgTokens ↓`, `avgLatencyMs ↓`, `promptChars ↓`).
  - `core/evolution/GepaPromptEvolver.kt`: reflects on failure clusters, enforces **hard HTTP-attempt budget** (counting retries + fallbacks!), runs cross-model judge **only** if ≥2 distinct response model families are configured (else marks candidate `PROVISIONAL_SINGLE_KEY` until deterministic + user feedback confirm), **auto-promotes strictly dominating non-security Tier-2 winners** with `base_config_snapshot_json` & automatic regression rollback.
  - `core/evolution/DreamCycleEngine.kt` + **new charging+network+battery-not-low `JobInfo` (`DREAM_JOB_ID`)** in `RoseMaintenanceJobService` (cancels coroutines in `onStopJob()`, returns `true` for backoff; skips if `isGuestLocked`, battery < 40%, or `account_429_until > now`; hard persisted `dream_http_attempts_today` cap default **12 HTTP attempts/day** ≈ 4–6 logical calls incl. retries). Includes **HyperAgent-lite `dream_insights`** meta-insight log + opportunity miner (repeated manual sequences → Tier-1 skill proposals).
  - Deprecate unbounded `lessons` prompt injection once `prompt_variants` is active (keep read-only legacy view capped at 3 non-guest lessons or migrate cleanly).
- *Unit tests:* Pareto dominance & `promptChars` penalty, HTTP-attempt counter incl. retries/fallbacks, single-key `PROVISIONAL` vs cross-model judge enforcement, auto-rollback on regression, Guest-locked skip after simulated restart, daily cap persistence.

### Phase 10E — Atomic Tier-3 GitHub Evolution PR Engine & Consolidated Evolution Lab UI
- **CI & Network:**
  - `.github/workflows/evolution-guard.yml` running on `pull_request_target`: inspects changed files **via GitHub API only** (never checks out/executes PR code!), rejects any PR touching paths outside `EvolutionAllowlist` or modifying/deleting existing files under `app/src/test/`.
  - Extend `HttpTransport` with `putJson()` and `patchJson()` (`UrlConnectionTransport` + fakes).
- **Core:**
  - `core/evolution/GitHubEvolutionClient.kt`: atomic multi-file commits via Git Data API (`blobs` → `tree` → `commit` → `ref`) on `rose-evo/<id>` branch; **exact search/replace patch blocks** (rejects files >25 KB or patches >3 files); Draft PR creation; polls `/actions/runs?branch=...` (requires `Contents: RW`, `Pull requests: RW`, `Actions: R` — **no `Checks: R` needed!**); verifies **`pr.head.sha == ciRun.head_sha && ciRun.conclusion == "success"`** before merge.
  - `core/evolution/EvolutionProposalManager.kt` (lifecycle, diff summary, rollback tracking, `ElevatedBridge` disabled-by-default stub).
- **UI (zero cramped 5th tab!):**
  - Single dedicated **`EvolutionLabScreen.kt`** (Obsidian Nebula design, reduced-motion aware), pushed from quick-access cards in **Office → Pulse** and **Studio → AI Brain**, wired directly to `MainActivity`'s `onRequestBiometric` callback!
  - Sections: **Scorecard** (System-1 %, Pass Rate, Brier Calibration, Tokens Saved, Latency) · **UI World Graph & Compiled Skills** (inspect/run/edit/disable/delete) · **GEPA Pareto Frontier** (baseline vs active vs candidates + 1-tap Rollback) · **Dream Log & Tier-3 PRs** (CI badge, diff preview, `BiometricPrompt` Approve & Merge) · **GitHub PAT Setup** (fine-grained instructions, stored in `SecureKeyVault`) · **OTA Self-Update Banner** (version diff, SHA-256 + cert-match badge, 1-tap Download & Install).
  - `RoseBackupCodec` v2 update.
- *Unit tests:* `EvolutionAllowlist` exhaustive allow/deny tests (including Gradle/Manifest/existing tests), atomic Git Data API request ordering, `head_sha` mismatch merge refusal, patch `>3 files` / `>25 KB` rejection, `RoseBackupCodec` v1→v2 compatibility.

---

## 8. Verified Metrics Plan ("Genius Proof")

Every v10 release note will report **real measured numbers only** (zero fabrication):
- **JVM unit tests:** target **150+ passing** (extending v9's 85), covering pure-Kotlin engines + adversarial red-team tests.
- **Frozen deterministic eval + live micro-eval delta:** baseline v9 default prompts vs evolved v10 Pareto winner (`passRate`, `avgTokens`, `avgLatencyMs`, `promptChars`, `judgeMode`).
- **CI gates green:** `testDebugUnitTest`, `lintDebug` (0 errors), `assembleDebug`, and `evolution-guard.yml`.
- **Honest on-device checklist:** live API usage/model parsing, charging Dream Cycle trigger, real-app UI graph replay safety, fine-grained PAT PR creation/merge, and signed OTA APK upgrade on a physical Android phone.

---

## 9. Owner Decisions Needed Before Coding Begins

*(Verified: `aszone8511/ROSE-` is **PUBLIC** on `main` — free GitHub Actions, zero-auth release checks, and branch Rulesets on `main` are all supported at \$0.)*

1. **Tier-1 / Tier-2 autonomous promotion:**
   - *(Recommended)* Auto-promote Tier-1 compiled skills (≥2 verified runs) & Tier-2 GEPA winners (strictly dominating eval suite, non-security only, 1-tap `Undo`/`Rollback`). **Tier-3 Kotlin PRs** always require `BiometricPrompt`.
   - *Alternative:* Require manual approval for all 3 tiers.
2. **Dream Cycle daily free-API budget:**
   - *(Recommended)* **12 HTTP attempts/day max** (~4–6 logical calls incl. retries) while charging + battery ≥ 40% + no recent 429s.
   - *Alternative:* Manual `"Run Dream Cycle"` button only until tested on your phone.
3. **Ship order / checkpoint:**
   - *(Recommended)* Build sequentially **`10A` → `10B` → `10C` → `10D` → `10E`**, stopping after each phase passes tests + lint + CI so you always have a clean installable APK.
   - *Alternative:* Ship `10A + 10B + 10C` first as `v10.0-alpha`, test on your phone, then build `10D + 10E`.
4. **Stable OTA Signing Keystore:** Confirm whether to configure `signingConfigs` via GitHub Actions Secrets (one manual `v10.0` install transitions off ephemeral debug signing, then *every future* OTA update verifies the exact signing-cert pin automatically).
