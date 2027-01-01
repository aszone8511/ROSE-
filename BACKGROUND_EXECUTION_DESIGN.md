# ROSE OS — Silent Wake-Word, Cross-App Overlay & Background Execution Design

> **Covers:** Improvement 3 (Silent & Reliable Wake-Word System), Improvement 4 (Cross-App & Background Integration), and the Android-compliant execution portion of Improvement 6 (Background Agent Collaboration).
> **Target SDK:** `minSdk 26` (Android 8.0) → `targetSdk 35` (Android 15). Zero paid SDKs (no Picovoice Porcupine paid key requirement).

---

## 1. Root-Cause Diagnosis: Why Wake-Word Beeps Every ~1 Second

Inspected directly in `app/src/main/java/com/rose/os/platform/voice/VoiceAndSpeakerEngine.kt`:

```
RoseVoiceService.startWakeRecognizerLoop()  [lines 442-513]
  └─ SpeechRecognizer.createSpeechRecognizer(this)  [line 457]
  └─ recognizer?.startListening(intent)             [line 507]
       ├─ onError(NO_MATCH | SPEECH_TIMEOUT)  → scheduleRestart(280L)   [line 475]
       ├─ onResults(...)                      → scheduleRestart(300L)   [line 495]
       ├─ onError(RECOGNIZER_BUSY)            → scheduleRestart(900L)   [line 476]
       └─ onError(other)                      → scheduleRestart(1200L)  [line 481]
```

**Why you hear a repeated beep every ~1 second:**
1. Android's `SpeechRecognizer` backend (Google app / Speech Services by Google) **automatically plays an OS mic-open/close chime** on every `startListening()` / session termination.
2. Google does **not** expose a reliable `RecognizerIntent` extra to suppress that earcon across OEM ROMs.
3. Because `RoseVoiceService` destroys and recreates `SpeechRecognizer` in a tight loop (`280ms–1200ms` delay), that one-shot chime becomes a nonstop ~1 Hz beep while burning CPU, battery, and network bandwidth.
4. No `AudioRecord` / VAD gate runs before `SpeechRecognizer`; no explicit wake-word state machine exists; no sound-feedback toggle exists.

*(Additional voice defects found in the same pass: `SelectiveResponseGate` at `UserSecurity.kt:140-146` triggers mid-sentence on words like `"rose"` or `"friday"`; `VoiceEngine.captureVoiceSignature()` at `VoiceAndSpeakerEngine.kt:290-307` only computes 8 amplitude bins; `VoiceEngine.speak()` has no `AudioFocusRequest`; `RoseVoiceService.kt:546-553` lets `JARVIS`/`FRIDAY`/`ULTRON` speak directly; `RoseApplication.kt:215` ignores `speak_replies = false`.)*

---

## 2. Silent Two-Stage Wake-Word Architecture

**Golden Rule:** NEVER run `android.speech.SpeechRecognizer` in a polling/restart loop for standby listening.

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> LISTENING: User starts Hands-Free\n(mic permission granted)
    LISTENING --> WAKE_DETECTED: Stage 1 KWS match\nOR manual Orb/Tile tap
    WAKE_DETECTED --> LISTENING: False trigger / empty
    WAKE_DETECTED --> PROCESSING: Stage 2 single-shot ASR\ntranscript received
    PROCESSING --> SPEAKING: ROSE composes reply\n& speak_replies=true
    PROCESSING --> LISTENING: Reply silent (visual only)
    SPEAKING --> LISTENING: TTS done + optional\nfollow-up window
    LISTENING --> TEMPORARILY_PAUSED: User pause / phone call /\nAudioFocus loss / mic stolen
    PROCESSING --> TEMPORARILY_PAUSED: User Stop / Cancel
    SPEAKING --> TEMPORARILY_PAUSED: Barge-in Stop
    TEMPORARILY_PAUSED --> LISTENING: Resume
    LISTENING --> ERROR: Mic revoked / init fail\n(backoff, NO spam chime!)
    ERROR --> IDLE: User stops or retries
```

### Stage 1 — Silent Standby Detector (Zero Beeps, Zero Network)
- Uses **`android.media.AudioRecord`** (`16 kHz`, mono, PCM-16, `MediaRecorder.AudioSource.VOICE_RECOGNITION`) directly — **`AudioRecord` plays ZERO system chimes!**
- Runs a tiny **adaptive RMS Energy / Zero-Crossing VAD gate** with exponential noise-floor tracking: when the room is quiet, zero ASR or neural inference runs.
- **Open-Source Wake-Word Options ($0, user-selectable):**
  - **Mode A (Default, zero extra download, smallest APK):** Silent standby via Floating Orb / Quick Settings Tile / Notification Action / Headset tap + **single-shot** `SpeechRecognizer` only on tap (100% silent standby, near-zero battery!).
  - **Mode B (Opt-in Hands-Free, downloadable free model pack):** Open-source offline keyword spotter (e.g., **Sherpa-ONNX KWS** or **Vosk small** — Apache-2.0/MIT, ~15–40 MB downloaded to app files on explicit user tap, NOT bundled in base APK) triggered only after VAD detects voice energy. Listens for `"hey rose"` / `"rose"` (single unified wake phrase; internal agents do NOT have separate user-facing wake personalities!).
- **Optional Sound Feedback Setting (Default: `OFF`):**
  - `wake_chime_enabled` = **`false`** by default.
  - When `true`, plays a soft, subtle synthesized/bundled tick *once* on `WAKE_DETECTED` only — never on loop ticks, retries, or errors.
- **Silent Failure & Backoff:** On `ERROR` (e.g., mic in use by WhatsApp call), pause cleanly, update notification text silently, apply capped exponential backoff (`2s → 5s → 15s → 30s`), and **never** emit TTS error announcements or repeated chimes.

### Stage 2 — Single-Shot Command Transcription
- Triggered **once** per wake/tap event (never looped!).
- Stops/pauses `AudioRecord` cleanly first so Android doesn't report mic contention.
- Requests transient `AudioFocusRequest` (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) before TTS and abandons focus immediately on `onDone()` / `onError()`.
- After a reply completes, offers a single configurable follow-up window (default **OFF** or 8 seconds after explicit wake with silent visual ring on orb — user toggleable).

### Stricter `SelectiveResponseGate` Fix
- Anchor wake phrase to **invocation position** (`^(?:hey|ok|okay|hi|yo)?\s*rose\b[,:\s-]*`), preventing false wakes on *"I bought a rose today"* or *"on Friday I have exams"*.
- Remove `jarvis`, `friday`, `ultron` as direct separate speaker personas (optional alias redirects silently to ROSE without changing speaker identity).

### Honest Speaker Recognition Upgrade
- Replace the 8 time-domain amplitude bins (`VoiceAndSpeakerEngine.kt:290-307`) with proper **log-mel / MFCC statistics + delta vectors** (pure JVM/Kotlin DSP, zero paid SDK) OR optional on-device speaker-embedding ONNX model if downloaded later.
- **Explicit security note:** Voice matching is for *personalization and guest convenience only*. Sensitive/destructive actions **always** require Android `BiometricPrompt` (fingerprint/PIN).

---

## 3. True Cross-App Assistant Experience

So you can stay inside **Chrome, WhatsApp, YouTube, Instagram, or Files** without switching back to ROSE:

### A. Interactive Floating ROSE Overlay (`OverlayAssistantController`)
Replaces the passive auto-hiding `showOverlayPill()` toast (`VoiceAndSpeakerEngine.kt:572-636`).
- **Collapsed State (Draggable Orb):**
  - Compact `48dp` glowing obsidian orb anchored to screen edge (remembers X/Y position, snaps to edge, dims gently to 45% opacity when idle).
  - Visually reflects real `WakeWordStateMachine` & `TaskRunState` (`IDLE`, `LISTENING`, `THINKING`, `EXECUTING`, `ERROR`) — zero fake animations.
  - Drag to move; drag to bottom `×` dismiss zone to hide cleanly.
- **Expanded State (Compact Frosted Action Sheet — stays OVER the active app!):**
  - Quick one-tap buttons: **`Speak`**, **`Read Screen`**, **`Summarize Screen`**, **`Visual Analyze`** (API 30+ `takeScreenshot()`), **`Stop`**, and **`Open Full ROSE`**.
  - Inline mini text composer (requests `FLAG_NOT_FOCUSABLE` cleared *only* while expanded & typing so the underlying app keeps full keyboard control otherwise!).
  - Live task progress bar + **ROSE-only** concise answer card right above Chrome/WhatsApp without launching `MainActivity`.
- Requires `SYSTEM_ALERT_WINDOW` ("Display over other apps") — gracefully falls back to Quick Settings Tile + notification actions when not granted.

### B. Quick Settings Tile (`RoseTileService`) & Persistent Notification
- Android Quick Settings tile: pull down shade from any app → tap **ROSE** → opens overlay or triggers single-shot listen.
- Ongoing foreground notification actions: **`Ask`**, **`Read Screen`**, **`Pause`/`Resume`**, **`Stop`** (all controlled cleanly via explicit `PendingIntent`s; notification channel importance `LOW` + `setSilent(true)` so zero notification sounds ever fire!).

### C. Privacy-Safe `RoseAccessibilityService` Upgrades
1. **Fix passive background scraping bug:** Change `onAppStructureLearned` to **opt-in** (default `OFF` for background persistence), stop running `captureSnapshot()` on every 400ms event when no screen request is active, and skip:
   - Any node where `node.isPassword == true`.
   - Configurable **Sensitive App Blocklist** (defaults include banking/UPI/wallet keywords, password managers, `com.android.settings` credential dialogs, and user-added packages).
2. **Explicit-request-only visual capture (API 30+):** Add `AccessibilityService.takeScreenshot(DEFAULT_DISPLAY, ...)` triggered **only** when the user explicitly taps/asks *"look at my screen"* or *"summarize this page"*. Compress JPEG down to ≤ `768px` max side, send strictly to an agent with `VISION` capability, **never** persist screenshots to disk by default, and recycle bitmaps immediately.
3. **Gesture Helpers:** Wire `dispatchGesture()` for swipe up/down/left/right using the already-declared `android:canPerformGestures="true"` (`rose_accessibility_service.xml:6`).
4. **Richer tree snapshot:** Increase node cap dynamically (e.g., `160` prioritized clickable/editable/visible-text nodes) only during explicit `read_screen` calls (not idle!).

### D. Real Official-API Phone Control Tools
Add to `AndroidToolExecutor`:
- `media_control` (`play`, `pause`, `toggle`, `next`, `previous`) via `AudioManager.dispatchMediaKeyEvent` (works with YouTube/Spotify/players without Accessibility!).
- `volume_set` (`media`, `ring`, `alarm`, `percent` or `up`/`down`) via `AudioManager` + independent readback verification.
- `brightness_set` (`0–100`) via `Settings.System.SCREEN_BRIGHTNESS` (checks `Settings.System.canWrite()`, opens settings prompt honestly if missing).
- `browser_open` (`https://` URL via `Intent.ACTION_VIEW`).
- `share_content` (text/workspace file via `FileProvider` + `Intent.ACTION_SEND`).
- `file_mkdir`, `file_move`, `file_delete` (destructive → `BiometricPrompt`!), `downloads_search` (`MediaStore.Downloads` scoped query).
- `mcp_call` (wires existing `McpJsonRpcClient.callTool()` behind HTTPS/SSRF guard + `SENSITIVE` permission check + tool allowlist!).

---

## 4. Android-Compliant Background Execution Matrix

What can genuinely run on a non-rooted Android 8–15 phone without wasting battery or violating OS policies:

| Tier | Mechanism | Runs When Screen Off / App Closed? | Allowed Work | Battery / API Cost |
|---|---|---|---|---|
| **1. Local Lightweight Events** | In-process coroutines (`AgentEventBus` / `AgentMessageBus`) | Only while process is alive / FGS active | Routing, dedup, SQLite state updates, privacy filtering | Negligible (0 API calls) |
| **2. Scheduled Checks** | `androidx.work:work-runtime-ktx` (`WorkManager`) | Yes (Doze-aware, min **15 min** periodic interval) | Workspace cleanup, stale integration checks, low-battery/morning local digest prep, cache prune | Very low (local-first; optional opt-in cloud check) |
| **3. Active User-Authorized Tasks** | Foreground Service (`microphone` or `shortService` / `dataSync` where compliant) | Yes while user task executes & notification is visible | Multi-step DAG task execution, overlay voice interaction, verified file ops | Moderate during task; stops automatically when done |
| **4. Cloud-Based Agent Processing** | HTTPS REST calls from active `TaskPlan` | Yes during active task (subject to network/Doze) | Planning, research, coding, verification on free cloud APIs | Governed by `CollaborationGovernor` caps |
| **5. Foreground-UI-Only Work** | `MainActivity` / `BiometricPrompt` / `MediaProjection` consent | **No** — requires screen on & user interaction | Biometric approval, camera preview, `MediaProjection` grant, OAuth/settings screens | Only when opened |

### Explicit Android Platform Limitations (No Overpromising)
- **Android 14/15 FGS Microphone Restriction:** Apps cannot silently launch a `FOREGROUND_SERVICE_TYPE_MICROPHONE` service from the background (e.g., after reboot or force-stop); the user must launch ROSE or tap the Quick Settings tile first.
- **`FLAG_SECURE` Screens:** Banking, UPI, DRM video (Netflix), and password fields return black/blocked frames from `takeScreenshot()` and hide text nodes from Accessibility. ROSE must state *"This app protects its screen from reading"* honestly.
- **No Unprivileged Global Hotword DSP:** Always-on CPU audio listening uses significantly more battery than `"Hey Google"` (which runs on privileged OEM DSP firmware). Mode A (orb/tile tap) is recommended for daily battery life; Mode B (opt-in offline KWS) is clearly marked with battery trade-off.
- **OEM Task Killers (Xiaomi/MIUI/HyperOS, Oppo/Realme, Vivo, Samsung):** Aggressive vendor battery managers can still kill foreground services unless the user sets **Unrestricted** battery mode.
- **Third-Party Private App Data:** Android sandboxing prevents reading WhatsApp/Instagram databases directly; only visible Accessibility nodes (when user-requested) and posted `NotificationListenerService` alerts are accessible.
- **No Continuous Unbounded Background LLM Loops:** Free API tiers return HTTP 429 quickly, so agents never "chat autonomously in the background" while idle.
