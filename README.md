# ROSE OS — Aura Edition (`v3.0.0-aura1`)

**Project ROSE** is a free, open-source, phone-first Android AI assistant, **circular home screen launcher**, and **biometric lock screen overlay** — built with **Kotlin + Jetpack Compose + Material 3** (`minSdk 26`, `targetSdk 35`) and **zero paid dependencies**.

---

## What Changed in `v3.0.0-aura1` (Major Fix + Redesign)

### Fixed Why API Keys Failed to Connect
Every previous hardcoded model ID had been retired or replaced by late 2026:
- OpenRouter's `meta-llama/llama-3.3-70b-instruct:free` → replaced with **`openrouter/free`** (live auto-router across free models) + live **`Fetch Models`** chip selector!
- Google Gemini's `gemini-2.0-flash` → replaced with **`gemini-helium`** (`gemini-3.8-flash`, `gemini-3.5-flash-lite` fallbacks), sent safely via **`x-goog-api-key`** header, filtering `thought: true` parts!
- Groq's `llama-3.3-70b-versatile` (shut down Aug 16, 2026) → replaced with **`openai/gpt-oss-120b`** (`openai/gpt-oss-20b`, `qwen/qwen3.8-27b` fallbacks)!
- Added **NVIDIA NIM** (`nvapi-`) and **Custom OpenAI-Compatible** endpoints (`router.huggingface.co/v1`, etc.).
- **Removed all offline/local Ollama presets completely** (cloud-only AI models per user request!).
- Added **Smart Connect** (`Studio → AI Brain`): paste *any* key (`sk-or-...`, `AIza...`, `gsk_...`, `nvapi-...`) → auto-detects provider, strips whitespace/`Bearer `, fetches live active models, pings with `User-Agent`, diagnoses exact HTTP errors (`401`/`402`/`403`/`404`/`429`/`503`), verifies Keystore roundtrip, and saves!

### Aura Cinema HUD Redesign
- True OLED Void (`#020408`) backdrop with astrolabe rings, sweeping radar scanline, and parallax micro-starfield.
- **Smooth 550ms atmospheric color cross-fading** across the entire OS as you switch between **ROSE**, **FRIDAY**, **JARVIS**, and **ULTRON**, each with unique multi-layer **Stark Arc Reactor** geometry.
- **Aura Circular Home Launcher** with spinnable real-icon orbital app wheel, full grid + search, persistent reactor calibration, and live `AI ONLINE` / `SETUP AI` LED pill.
- **Talk Workspace** with live **Model Switcher Pill**, **streaming typewriter reveal**, collapsible **ULTRON verification trace**, and one-tap **Fix AI Connection** link.
- **Blueprint 2D Virtual Office** with curved fiber-optic comet conduits, glowing glass bays, live counts, and a clearly labeled `Demo Flow` simulator.
- **Z-Buffered 3D Neural Galaxy** displaying all **114 nodes** (`1 ROSE + 3 Core + 10 Departments + 100 Sub-Agents`) with orbital ellipses and depth-faded labels.
- **Biometric Iris Lock Overlay** with sweeping laser scanline alongside Android's hardware lock.

---

## Direct APK Download (No Laptop, No Unzip!)

Download **`ROSE-OS-latest.apk`** directly from [GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest) and read **[docs/BEGINNER_GUIDE.md](docs/BEGINNER_GUIDE.md)** for the 3-tap setup.
