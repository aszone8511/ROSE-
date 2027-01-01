# ROSE OS v9.0.0-helix1 — Testing & Verification Report

## Automated Verification (Executed on Headless Linux Build Host)

**Command executed:**

```bash
gradle testDebugUnitTest assembleDebug lintDebug --offline --console=plain
```

**Environment:** Gradle `8.8`, AGP `8.6.1`, Kotlin `2.0.21`, `compileSdk 35`, `minSdk 26`, `targetSdk 35`, offline cache (zero extra Maven dependencies added; Maven Central returned HTTP 429 from this shared host).

| Check | Result | Details |
| --- | --- | --- |
| `compileDebugKotlin` | **PASSED** | 0 errors, 0 compiler warnings |
| `testDebugUnitTest` | **PASSED** | **85 tests, 0 failures, 0 errors, 0 skipped** across 24 JUnit suites |
| `assembleDebug` | **PASSED** | `app/build/outputs/apk/debug/app-debug.apk` (20M) |
| `lintDebug` | **PASSED** | **0 errors, 15 warnings** (10 `GradleDependency`, 1 `OldTargetApi`, 1 `SdCardPath` for Termux `/data/data/com.termux/files/usr/bin/bash`, 1 `SwitchIntDef`, 2 `SetTextI18n` in overlay header) |
| Ollama exclusion check (`rg -in "ollama" app/src/main`) | **PASSED** | 0 matches in production source (`AiRouterV3Test` verifies exclusion) |

### Unit Test Breakdown (24 Suites / 85 Tests)

- **New Helix v9.0 suites (23 tests):**
  - `AccessibilityPrivacyGuardTest` — 2 tests
  - `AgentMessageBusTest` — 1 test (redaction, dedup, hop limit, task message cap boundary, LLM budget cap, cancellation)
  - `CommunicationPolicyTest` — 6 tests (`SecretScrubber`, `RoseResponseComposer`, single-personality filtering)
  - `ModelRegistryTest` — 2 tests (independent specialist routing, HTTP 401 fallback + broken-account skip)
  - `MultiAgentPlannerTest` — 3 tests (balanced JSON extraction, DAG cycle/validation, plan execution)
  - `RoutingAndSecurityHardeningTest` — 5 tests (fail-closed permissions, start-anchored `SelectiveResponseGate`, `SafeMathEvaluator` date rejection, `ExternalUrlGuard`, GitHub repo name validation)
  - `WakeWordStateMachineTest` — 4 tests (7-state transitions, chime default OFF, backoff schedule)
- **Existing suites preserved & passing (62 tests):**
  - `AgentRegistryTest` (4), `AiRouterV3Test` (8), `VisionPayloadTest` (2), `ExtensionsTest` (5, updated to verify HTTP loopback rejection + HTTPS MCP `tools/list`), `MarketplacePersistenceTest` (2), `AgenticToolLoopTest` (3), `ContextMemoryAndHistoryTest` (3), `LocalSkillEngineTest` (4), `OrchestratorTest` (6), `ProactiveBriefEngineTest` (2), `AegisSecurityAndToolsTest` (5), `PermissionPolicyTest` (4), `SentinelSecurityTest` (2), `WakePhraseTest` (2), `RoseBackupCodecTest` (3), `NovaFormattersAndMarkdownTest` (5), `WorkspaceFileExtractorTest` (2).

### Issues Found & Fixed During Verification

1. **Missing `httpCode` propagation in `AiRouter` (`ModelRegistryTest` failure caught a real bug):** `AiRouter.complete()` and `AiRouter.analyzeImage()` returned `httpCode = 0` on `ALL_PROVIDERS_FAILED` / `VISION_FAILED`, causing `ModelRegistry` to retry HTTP 401 errors and fail to add broken accounts to `failedAuthAccounts`. Fixed by propagating `lastHttpCode`.
2. **Loopback HTTPS bypass in `ExternalUrlGuard`:** Tightened `ExternalUrlGuard.validateHttpsUrl()` so `localhost` / `127.0.0.1` / `::1` / `10.0.2.2` are also rejected over HTTPS when `allowLocalhostHttp = false`.
3. **API 26–29 crash risk caught by `lintDebug` (`NewApi`):** `RoseAccessibilityService.captureScreenshotBase64()` referenced `TakeScreenshotCallback` and `Bitmap.wrapHardwareBuffer()` inside a lambda guarded only by an early `if (SDK_INT < R) return`. Extracted into `@RequiresApi(Build.VERSION_CODES.R) private suspend fun captureScreenshotApi30(...)` so minSdk 26–29 devices stay lint-clean and crash-safe.
4. **Deprecated icon & obsolete SDK checks:** Switched `Icons.Rounded.DriveFileMove` to `Icons.AutoMirrored.Rounded.DriveFileMove` in `OfficeProjectsDocsTab.kt` and removed 5 redundant `Build.VERSION.SDK_INT >= Build.VERSION_CODES.O` checks (`minSdk = 26`).
5. **Test alignment fixes:** Passed `ambientActive = false` in `RoutingAndSecurityHardeningTest`, verified 3rd-allowed / 4th-dropped message cap in `AgentMessageBusTest`, and asserted HTTP loopback rejection alongside HTTPS `tools/list` in `ExtensionsTest`.

---

## On-Device Android Verification Checklist (Not Tested on This Headless VM)

Physical Android hardware, live microphone/audio routing, Android system UI overlays, biometric hardware, and user API keys are unavailable on this Linux build VM. Verify these directly on your Android phone after installing `ROSE-OS-latest.apk`:

- [ ] **Silent wake-word & audio lifecycle:** Enable wake listening in **Studio → Voice**, leave idle for 2+ minutes, confirm zero repeating ~1 Hz beeps, confirm `Optional wake chime` defaults to `OFF`, and test Pause/Stop from the notification shade.
- [ ] **Single-voice ROSE TTS & `speak_replies`:** Confirm only ROSE speaks (no `ULTRON`/`JARVIS`/`FRIDAY` chatter), toggling `speak_replies` mutes both foreground and background speech, and TTS ducks media cleanly via `AudioFocusRequest`.
- [ ] **Cross-app floating orb & sheet:** Grant `Display over other apps`, open Chrome / WhatsApp / YouTube, drag the `48dp` orb, tap to expand, verify inline typing (`FLAG_NOT_FOCUSABLE` toggling), Speak, Screen read, Vision, and Stop buttons.
- [ ] **Quick Settings tile (`"Ask ROSE"`):** Add the tile from Android Quick Settings and confirm tapping starts a single listen session without trapping you inside the app.
- [ ] **Accessibility Privacy Guard & API 30+ Screenshot:** Confirm passive learning defaults to `OFF`, verify banking/UPI/password screens return `FLAG_SECURE` / Privacy Guard refusal, and test on-demand screenshot vision on an ordinary app (Android 11+).
- [ ] **Official phone controls:** Test media play/pause/next, volume, brightness, Downloads search, browser open, and share intents; verify honest failure/permission messages when blocked.
- [ ] **Per-agent model routing with live free API keys:** Connect free Gemini / OpenRouter / Groq / NVIDIA keys in **Studio → AI Brain**, assign distinct models to two specialists, trigger a complex multi-step prompt, and verify the collapsible `"Behind the scenes"` trace shows real model usage and recorded fallback events.
- [ ] **Office & Topology UI:** Check `Office` (`Pulse`, `Docs`, `Tasks`, `Roster` — confirm zero `"Demo Flow"` data) and `Topology` (static layered view by default, `3D Orbit` toggle OFF by default, tap-to-inspect drawer, real age-decayed message edges).
- [ ] **Guest isolation & `BiometricPrompt` gate:** Switch to Guest mode, send a message, unlock Owner with fingerprint/device credential, confirm Guest messages auto-purge from DB v4, and confirm enabling a `HIGH`-risk Marketplace extension prompts `BiometricPrompt`.
- [ ] **Doze-aware `JobScheduler` maintenance:** Confirm periodic 6-hour job registers cleanly via `adb shell dumpsys jobscheduler` (optional) and battery stays healthy overnight.
- [ ] **Upgrade migration (`v8.0.0-nova1` → `v9.0.0-helix1`):** Install over existing app and confirm DB v3→v4 migration preserves owner history, API keys, and Marketplace records.
