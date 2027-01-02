# ROSE OS — Beginner Setup Guide (`v10.0.0-genesis1`)

Welcome, Raza! Everything takes about 2 minutes directly on your Android phone (zero laptop, \$0 budget).

---

## Step 1: Install the Latest APK
1. Open **[GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest)** on your phone.
2. Tap **`ROSE-OS-latest.apk`** — it downloads directly (no zip file).
3. Tap the downloaded APK → **Install / Update**.
   - *(Note: If you later add stable signing secrets in Step 5 below, upgrading from an ephemeral-signed `v9` APK to the first stably signed `v10+` APK requires one manual uninstall/reinstall or export-then-import Backup v2. After that, cert-pinned in-app OTAs update seamlessly without losing data!)*

---

## Step 2: Connect Free Cloud AI Keys (`Smart Connect` + Per-Agent Models)
1. Grab one or more **free** API keys:
   - **OpenRouter:** `https://openrouter.ai/keys` (`sk-or-`)
   - **Google Gemini (great for Vision):** `https://aistudio.google.com/apikey` (`AIza`)
   - **Groq (super fast):** `https://console.groq.com/keys` (`gsk_`)
   - **NVIDIA NIM:** `https://build.nvidia.com/settings/api-keys` (`nvapi-`)
2. Open **ROSE OS → Studio → AI Brain**.
3. Paste each key into **Smart Connect** and tap **Connect** (ROSE auto-detects the provider, fetches live models, tests latency, and stores keys encrypted in Android Keystore).
4. Scroll down to **Agent Model Assignments** to bind distinct models across **Planner**, **Researcher**, **Coder**, **Automation**, **Vision**, **Memory & Docs**, **Security**, and **Verifier**.

*(Zero Ollama presets are included — free cloud APIs only.)*

---

## Step 3: Silent Cross-App Assistant
1. In **Studio → Phone**, grant **Mic / Cam**, **Overlay HUD**, and **No Battery Kill**.
2. Tap **Start Wake** to launch the **silent** background service and glowing **Floating Overlay Orb** (draggable over Chrome, WhatsApp, YouTube, etc.).
3. Add the **`Ask ROSE`** Quick Settings tile if you want silent single-tap voice input.
4. In **Studio → Voice**, **Optional wake chime** defaults to **OFF** so standby stays quiet.

---

## Step 4: Explore the v10 GENESIS Evolution Lab
Open **World → Office → Pulse → `GENESIS EVOLUTION LAB`** (or **Studio → AI Brain → `EVOLUTION LAB`**):
- **Score**: View real System-1 hit rate, verified pass rate, Brier calibration, tokens saved, Dream Cycle daily budget (`12` HTTP attempts/day default), run **24 zero-call deterministic checks**, trigger a manual **Dream Cycle**, and **Check / Download / Verify / Install OTA Updates**.
- **Skills**: Inspect UI World Graph node/edge counts and enable/disable/delete compiled 0-token skills.
- **GEPA**: Toggle `Auto-promote Tier 2` prompt winners, adjust daily HTTP cap (`2–40`), inspect eval runs, and tap **Rollback to Snapshot** anytime.
- **PRs**: View Dream insights, manage Tier-3 allowlisted Draft PRs, poll CI status, and approve merges using **Android BiometricPrompt**.

---

## Step 5 (Optional, Recommended Once): Phone/Termux Setup for Seamless OTA Signing
Without these secrets, GitHub Actions still builds APKs using an ephemeral debug keystore. Adding them **once** lets every future update install in-place with cert-pinning:

1. In **Termux** on your phone, generate a free personal keystore (never commit `.jks` to Git!):
   ```bash
   pkg install -y openjdk-17
   keytool -genkeypair -v -keystore ~/rose-stable.jks \
     -alias rose -keyalg RSA -keysize 2048 -validity 10000
   base64 -w 0 ~/rose-stable.jks > ~/rose-stable.b64
   ```
2. Open your repo on GitHub → **Settings → Secrets and variables → Actions → New repository secret** and add these 4 secrets:
   - `ROSE_KEYSTORE_BASE64`: paste the single-line contents of `~/rose-stable.b64`
   - `ROSE_KEYSTORE_PASSWORD`: the keystore password you chose
   - `ROSE_KEY_ALIAS`: `rose`
   - `ROSE_KEY_PASSWORD`: the key password you chose (same as keystore password if you pressed Enter)
3. Delete `~/rose-stable.b64` after saving, and keep `~/rose-stable.jks` backed up safely off GitHub.

---

## Step 6 (Optional): Enable Tier-3 Autonomous Code PRs
1. On GitHub → **Settings → Developer settings → Fine-grained tokens → Generate new token**.
2. Scope to **Only select repositories → `aszone8511/ROSE-`** with ONLY:
   - **Contents:** Read and write
   - **Pull requests:** Read and write
   - **Actions:** Read-only
3. Paste it into **Evolution Lab → PRs → GitHub Evolution PAT** (stored encrypted in Android Keystore).
4. Optional extra protection: In repo **Settings → Branches**, add a branch protection rule for `main` requiring status checks (`evolution-guard` and `build`) before merge.
