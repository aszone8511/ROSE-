# ROSE OS — APEX Edition (`v4.0.0-apex1`)

**Project ROSE** is a free, open-source, phone-first Android AI assistant, **circular home screen launcher**, and **biometric lock screen overlay** — built with **Kotlin + Jetpack Compose + Material 3** (`minSdk 26`, `targetSdk 35`) and **zero paid dependencies**.

---

## What's New in `v4.0.0-apex1` (APEX Edition)

### Hands-Free Cross-App Wake-Word Voice (`ROSE`, `JARVIS`, `FRIDAY`, `ULTRON`)
- **Always-Listening Foreground Mic Service** (`RoseVoiceService`) keeps listening **even while you're using other apps** (WhatsApp, Instagram, Chrome, etc.) — no need to tap the mic button every time!
- Supports wake phrases for all 4 core agents: **`Hey Rose`**, **`Hey Jarvis`**, **`Hey Friday`**, **`Hey Ultron`** — and routes your spoken command directly to that agent.
- **15-second active conversation follow-up window** after ROSE replies so you can talk naturally back and forth.
- **Floating Cross-App Overlay HUD Pill** (optional overlay permission) + **high-priority live reply notifications** + TTS speech with echo avoidance + notification bar `Pause`/`Stop` controls.

### Live Progress Stream + Interrupt & Mid-Task Steering
- **Never wait in the dark**: long multi-step tasks stream real-time progress steps (`◌ Running`, `✓ Verified`, `⇄ Steered`, `⚠ Check`) with an elapsed timer right inside the Talk feed!
- **Input & mic stay unlocked while busy**: type or speak new instructions *mid-task* to **steer** the running agent live, or tap **`STOP`** / say `"Jarvis stop"` to halt immediately.

### Real File Creation + Auto-Extraction + Sandboxed Live HTML Preview
- Built-in workspace tools: **`file_write`**, **`file_read`**, **`file_list`**, **`preview_html`**, **`clipboard_write`**, **`github_search`**, **`create_skill`**, **`proactive_brief`**.
- **Automatic HTML/CSS/JS extraction**: when you ask ROSE to build a landing page or website, even if a free model replies with markdown code blocks instead of calling `file_write`, ROSE automatically saves the real files into `rose_workspace/`, bundles linked CSS/JS, and attaches **`👁 Live Preview`** + **`↓ Downloads`** buttons right in the chat bubble!
- Full-screen **Sandboxed Live WebView Preview** with **Mobile / Desktop toggle**, **Code / Preview toggle**, **Reload**, **Copy Code**, and **Save to Downloads (`Downloads/ROSE/`)**.

### Mini Luminous Particle HUD + APEX Intelligence Upgrades
- **96-particle swirling mini-particle field** (replaces plain dots) with velocity trails, diamond sparks, constellation filaments, and state-reactive vortex/listening waves, plus orbiting micro-sparks around each core's Arc Reactor.
- **Bounded ReAct Tool Loop** (`AgenticToolLoop`) with `ULTRON` verification on every tool call.
- **Camera Vision AI** (`Studio → Phone`): capture a real CameraX photo and analyze it via `AiRouter.analyzeImage(...)` (Gemini / OpenRouter / Groq vision-capable free models).
- **Proactive Whisper Pill** on Home + **Notification Digest** (`Summarize AI` / `Clear`).
- **Blueprint 2D Office** **`Send Task →`** department dispatch + **3D Neural Galaxy** live status pills & department focus chips + haptic feedback.

### Cloud AI Connection (`v3.0` Fix Preserved — Zero Ollama)
- 1-tap **Smart Connect** (`Studio → AI Brain`) auto-detects **OpenRouter** (`openrouter/free`), **Google Gemini** (`gemini-helium`), **Groq** (`openai/gpt-oss-120b`), **NVIDIA NIM**, and **Custom OpenAI-compatible** APIs, fetches live models, verifies connectivity, and stores keys encrypted in Android Keystore. *(All offline/local Ollama presets remain removed as requested.)*

---

## Direct APK Download (No Laptop, No Unzip!)

Download **`ROSE-OS-latest.apk`** directly from [GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest) and read **[docs/BEGINNER_GUIDE.md](docs/BEGINNER_GUIDE.md)** for the 2-minute setup.
