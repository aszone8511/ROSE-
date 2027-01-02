# ROSE OS `v10.0.0-genesis1` — Testing & Verification Report

## Automated Verification (Executed on Headless Linux Build Host)

**Command executed:**

```bash
gradle testDebugUnitTest assembleDebug lintDebug --offline --console=plain
```

**Environment:** Gradle `8.8`, AGP `8.6.1`, Kotlin `2.0.21`, `compileSdk 35`, `minSdk 26`, `targetSdk 35`, offline cache (zero new Maven dependencies added; Maven Central hits HTTP 429 from this shared host).

| Check | Result | Details |
| --- | --- | --- |
| `compileDebugKotlin` & `compileDebugUnitTestKotlin` | **PASSED** | 0 errors |
| `testDebugUnitTest` | **PASSED** | **109 tests, 0 failures, 0 errors, 0 skipped** across **29 JUnit suites** |
| `assembleDebug` | **PASSED** | `app/build/outputs/apk/debug/app-debug.apk` (`20M`, `versionName = 10.0.0-genesis1`, `versionCode = 11`) |
| `lintDebug` (offline) | **PASSED** | **0 errors, 5 warnings** (`OldTargetApi`: 1, `SdCardPath`: 1 for Termux `/data/data/com.termux/files/usr/bin/bash`, `SwitchIntDef`: 1, `SetTextI18n`: 2). *(Note: online GitHub Actions CI also evaluates remote `GradleDependency` hints.)* |
| Ollama exclusion check (`rg -in "ollama" app/src/main`) | **PASSED** | 0 matches in production source |
| Secret scan (`app/src/main` & `.github/`) | **PASSED** | Only dummy test literal in `DryRunSandboxEvalSuite.kt` verifying `SecretScrubber.redact()` |
| `evolution-guard.yml` bash syntax (`bash -n`) | **PASSED** | Exit code 0 |

### New GENESIS `v10.0.0-genesis1` Unit Test Suites (+24 Tests)
- **`Phase10ATest` (5 tests)**: AI telemetry parsing (`usage`/`usageMetadata`/actual `model`/`Retry-After`), `ModelRegistry` HTTP-attempt budget guard (`HTTP_BUDGET_EXCEEDED`), causal episode store & Brier scorecard, `BanditModelRouter` ranking, and `ApkIntegrityVerifier` SHA-256 verification.
- **`Phase10BTest` (5 tests)**: `SensitiveActionGuard` word-boundary regexes & package blocks, `StructuralFingerprinter` (`stripLeafText`), `UiWorldGraph` Dijkstra sensitive-edge avoidance & Beta posteriors, `SkillCompiler` slot extraction (≥2 non-guest traces), and `SkillReplayEngine` guard/drift fallback.
- **`Phase10CTest` (5 tests)**: `CognitiveRouter` dual-process escalation, `SemanticTaskProgram` safe predicate evaluator & loop cap, `GlobalBeliefState`, parallel lane-safe DAG mutexes (`SCREEN_UI`, `TERMUX`, sorted `FILE_PATH`), and `ProcessRewardVerifier` (`disk_exists`/`disk_verified_exists`, `disk_moved`/`disk_dest_exists && disk_source_removed`, error classification).
- **`Phase10DTest` (4 tests)**: `EvolutionAllowlist` denials/limits, 24-check zero-call `DryRunSandboxEvalSuite`, `ParetoFrontier` strict dominance, `GepaPromptEvolver` immutable `security`/`verifier` guards & snapshot rollback, and `DreamCycleEngine` charging/battery/429/budget guards.
- **`Phase10ETest` (5 tests)**: `GitHubEvolutionClient` atomic Git Data API request ordering (`git/ref` → `commits` → `contents` → `blobs` → `trees` → `commits` → `refs` → `pulls`) + unique search/replace match check + `EvolutionAllowlist` denials + `mergeIfCiGreen` biometric/`head_sha`/CI-success gate, `EvolutionProposalManager` + disabled `NoOpElevatedBridge` stub, and `RoseBackupCodec` v1 decode + v2 round-trip excluding sensitive UI edges.

### Preserved v8/v9 Suites (24 Suites / 85 Tests)
- `RoseBackupCodecTest` updated to assert `schemaVersion = 2` on encode (v1 decode verified in `Phase10ETest`).
- All remaining Helix `v9` and Nova `v8` suites pass unmodified (`0` failures, `0` errors).

### Issues Found & Fixed During Phase 10E Verification
1. Replaced nonexistent `RoseButtonVariant.SECONDARY` references with `RoseButtonVariant.OUTLINE` in `EvolutionLabScreen.kt`.
2. Fixed `ApkVerificationResult.verified` → `ApkVerificationResult.ok` in `EvolutionLabScreen.kt`.
3. Updated `Phase10ETest.kt` test patch path from `core/evolution/Sample.kt` to allowlisted `core/prompts/Sample.kt` to match `EvolutionAllowlist` and `.github/workflows/evolution-guard.yml`.
4. Updated `RoseBackupCodecTest.kt` encode assertion from `schemaVersion: 1` to `schemaVersion: 2`.

---

## On-Device Android Verification Checklist (Not Tested on This Headless VM)

Physical Android hardware, live microphone/audio routing, Android Accessibility UI trees, biometric hardware, GitHub Secrets/PAT, and user API keys are unavailable on this Linux build VM. Verify these on your phone after installing `ROSE-OS-latest.apk`:

- [ ] **Upgrade migration (`v9` → `v10`):** Install over `v9.0.0-helix1` (same ephemeral signing key until you configure stable keystore secrets) and verify SQLite DB v4→v5 migration preserves history, API keys, and Marketplace items. *(If switching to stable keystore secrets, export Backup v2 first before the one-time reinstall.)*
- [ ] **Evolution Lab UI (`Office → Pulse` and `Studio → AI Brain`):** Open **Evolution Lab**, verify all 4 tabs (**Score**, **Skills**, **GEPA**, **PRs**) render cleanly on narrow screens, and run **Run 0-Call Eval** (expect 24/24 passed in ms, 0 tokens).
- [ ] **Live AI telemetry & calibration:** Connect free Gemini / OpenRouter / Groq / NVIDIA keys, run a multi-step prompt, and confirm real token counts, served model name, and Brier scorecard update in **Evolution Lab → Score**.
- [ ] **UI World Graph & Compiled Skills:** Perform a harmless 2-step Accessibility workflow twice as Owner, verify a compiled skill appears under **Skills**, verify replay works and stops on sensitive screens / drift, and confirm Guest Mode records zero traces or failures.
- [ ] **Budgeted Dream Cycle (`DREAM_JOB_ID = 9002`):** Confirm charging + battery ≥ 40% trigger runs within your daily HTTP cap (default `12`), and test 1-tap **Rollback to Snapshot** under **GEPA**.
- [ ] **Tier-3 GitHub Evolution PR (optional):** Save a fine-grained PAT (`Contents: RW`, `Pull requests: RW`, `Actions: R` on `aszone8511/ROSE-` only), verify `evolution-guard.yml` inspects `rose-evo/*` PRs API-only, and verify merging requires `BiometricPrompt` + green CI matching `head_sha`.
- [ ] **Verified OTA Self-Updater:** In **Evolution Lab → Score**, tap **Check Releases**, verify ETag check and SHA-256 verification against `ROSE-OS-latest.apk.sha256` (plus cert-pin check once stable keystore secrets are configured).
- [ ] **Core v9 regression checks:** Silent wake-word standby (no ~1 Hz beeps), single-voice ROSE TTS, cross-app floating orb, Quick Settings tile, Privacy Guard/`FLAG_SECURE` honesty, and Guest Mode persistence across force-stop/reopen.
