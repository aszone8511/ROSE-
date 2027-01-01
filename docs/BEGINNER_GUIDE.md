# ROSE OS — Beginner Setup Guide (`v9.0.0-helix1`)

Welcome, Raza! Everything takes about 2 minutes directly on your Android phone (zero laptop, \$0 budget).

---

## Step 1: Install the Latest APK
1. Open **[GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest)** on your phone.
2. Tap **`ROSE-OS-latest.apk`** — it downloads directly (no zip file).
3. Tap the downloaded APK → **Install / Update**.

---

## Step 2: Connect Free Cloud AI Keys (`Smart Connect` + Per-Agent Models)
1. Grab one or more **free** API keys:
   - **OpenRouter:** `https://openrouter.ai/keys` (`sk-or-`)
   - **Google Gemini (great for Vision):** `https://aistudio.google.com/apikey` (`AIza`)
   - **Groq (super fast):** `https://console.groq.com/keys` (`gsk_`)
   - **NVIDIA NIM:** `https://build.nvidia.com/settings/api-keys` (`nvapi-`)
2. Open **ROSE OS → Studio → AI Brain**.
3. Paste each key into **Smart Connect** and tap **Connect** (ROSE auto-detects the provider, fetches live models, tests latency, and stores keys encrypted in Android Keystore).
4. Scroll down to **Agent Model Assignments** to bind different models for **Planner**, **Researcher**, **Coder**, **Automation**, **Vision**, **Memory & Docs**, **Security**, and **Verifier**—plus optional fallback targets and temperature!

*(Zero Ollama presets are included — free cloud APIs only.)*

---

## Step 3: Silent Cross-App Assistant (No More Repeating Beeps!)
1. In **Studio → Phone**, tap **Grant Mic/Cam** and enable **Overlay HUD** + **No Battery Kill**.
2. Tap **Start Wake** to launch the **silent** background service and glowing **Floating Overlay Orb** (draggable over Chrome, WhatsApp, YouTube, etc.).
3. Tap the **Orb** anytime to **Speak**, read **Screen**, run on-demand **Vision** screenshot analysis (Android 11+), type inline, or **Stop** a running task.
4. You can also add the **`Ask ROSE`** tile in your Android Quick Settings shade or tap **Ask / Screen** right in the silent notification bar.
5. In **Studio → Voice**, **Optional wake chime** is **OFF** by default so standby stays completely quiet.

---

## Step 4: Try Multi-Step Tasks & New Workspace Tools
- **Talk**: Ask **`"Find free Android AI tools, compare them, and save a summary in docs/tools.md"`** — ROSE builds a real step-by-step plan internally, answers in one voice, and lets you tap **`Behind the scenes`** to inspect every internal message & fallback.
- **World → Office**: Switch between **Pulse** (live metrics & message stream), **Docs** (create folders, move, preview, export, delete), **Tasks** (live DAG steps & cancel), and **Roster** (8 specialist runners with bound models).
- **World → Topology**: Static architectural map showing genuine directional message flows with age decay (tap any node to inspect; optional `3D Orbit` toggle is OFF by default).
- **Studio → Phone Privacy Guard**: Banking, UPI, wallet, authenticator, and password-manager apps are always blocked from screen reading/screenshots. Passive app-structure learning stays **OFF** until you explicitly opt in.
