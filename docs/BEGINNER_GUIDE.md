# ROSE OS — Beginner Setup Guide (`v7.0.0-aegis1`)

Welcome, Raza! This guide takes 2 minutes directly on your Android phone (zero laptop, \$0 budget).

---

## Step 1: Install the Latest APK (Direct One-Tap Download)

1. Open **[GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest)** on your phone.
2. Tap **`ROSE-OS-latest.apk`** — it downloads directly (no zip file!).
3. Tap the downloaded APK → **Install / Update**.

---

## Step 2: Connect a Free Cloud AI Key in 1 Tap (`Smart Connect`)

1. Pick **any one** free provider and copy your API key:
   - **OpenRouter (Recommended — auto-routes free models):** `https://openrouter.ai/keys` (starts with `sk-or-`)
   - **Google Gemini (Free tier + Vision):** `https://aistudio.google.com/apikey` (starts with `AIza`)
   - **Groq (Super fast free tier):** `https://console.groq.com/keys` (starts with `gsk_`)
   - **NVIDIA NIM (Free endpoints):** `https://build.nvidia.com/settings/api-keys` (starts with `nvapi-`)
2. Open **ROSE OS → Studio → AI Brain**.
3. Paste your key into **⚡ SMART CONNECT** and tap **Connect**.
4. ROSE automatically detects the provider, cleans stray spaces or `"Bearer "`, fetches live active models, tests latency, and saves encrypted in Android Keystore.

*(Note: All local/offline Ollama presets were removed as requested—AI reasoning uses free cloud APIs only.)*

---

## Step 3: Turn On Hands-Free Cross-App Wake Word (`Studio → Phone`)

1. Tap **`Grant Mic/Cam`** (accept Microphone, Camera, and Notifications).
2. Tap **`Start Wake`** (or the **`Wake`** pill on the Home screen!).
3. Optional but recommended for talking **while using other apps** (WhatsApp, Chrome, Instagram):
   - Tap **`Overlay HUD`** → allow ROSE to display over other apps so a sleek floating reply pill appears on screen.
   - Tap **`No Battery Kill`** → allow unrestricted battery so Android won't stop the listener in the background.
4. Now just say:
   - **`"Hey Jarvis, build a dark sci-fi landing page"`**
   - **`"Friday, open YouTube"`**
   - **`"Ultron, audit all integrations"`**
   - **`"Rose, what do you remember"`**
   - **`"Jarvis stop"`** (cancels an active task anytime!)

After ROSE finishes speaking, you have a **15-second follow-up window** to keep talking without repeating the wake phrase.

*(Honest Android note: On some OEM phones like Samsung or Xiaomi, Android's built-in `SpeechRecognizer` plays a soft beep between listening cycles. You can tap Pause/Stop anytime in the persistent notification bar.)*

---

## Step 4: Create & Preview Real Websites / Files

1. In **Talk** (or by voice), say: **`"Build a futuristic portfolio landing page"`**.
2. Watch the **Live Progress Card** stream each step as it runs — you can type/speak updates *while it works* to steer it!
3. When done, tap **`👁 Live Preview`** right inside the reply bubble (or say **`"Show preview"`** anytime).
4. Inside Live Preview you can toggle **Mobile / Desktop**, view **Code**, **Copy**, or tap **`↓ Downloads`** to save straight to `Downloads/ROSE/`!
5. Revisit, export, or delete past files anytime by tapping the **folder icon (`Files`)** right in **Talk** (or via **Studio → Memory → Workspace Files**).
6. When you run sensitive **Termux** commands (`termux: ls`), **ULTRON** now shows an **`🔐 Authenticate & Run`** button that verifies your fingerprint or phone PIN, runs the command, and posts Termux's real output right inside Talk.

---

## Step 5: Explore More

- **Camera Vision AI:** `Studio → Phone → CAMERA VISION AI → Open → Analyze Scene` (now automatically rotates upright!)
- **Guest Lock Mode & Per-Guest Permissions:** Tap `Lock Overlay → Guest Mode` when handing your phone to someone — owner chat history, private files, notifications, memory, camera, voice profiles & Termux stay hidden and blocked until you verify with fingerprint/PIN. Customize trusted guests anytime with the **Apps / Research / Camera / Screen / Files/Mem** toggle chips in `Studio → Voice`.
- **Portable Backup (No Secrets):** `Studio → Memory → PORTABLE BACKUP` includes **`Save File…`** / **`Load File…`** (Android file picker) plus `Downloads`, `Copy JSON`, and `Restore Clip` without ever exporting API keys.
- **Termux Diff & Revert:** `Studio → Memory → TERMUX SAFE SELF-EDIT BRANCH` includes one-tap **Status & Diff** and **Revert Changes** (both gated by **ULTRON** biometric/PIN approval).
- **2D Blueprint Office:** Say **`Open the office`**, tap any bay, and tap **`Send Task →`**
- **3D Neural Galaxy:** Say **`Show me the whole structure`**, check live status pills & tap department focus chips
- **Orb Home Launcher:** Tap the orb to spin real app icons · **Hold the orb** for instant voice · Set ROSE as Home App in `Studio → Phone → Set Home App`
