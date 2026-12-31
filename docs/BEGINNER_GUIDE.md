# ROSE OS — Step-by-Step Beginner Guide (Phone Only, \$0 Budget)

Welcome, Raza! You do **not** need a laptop or coding experience to install, run, and evolve ROSE. Follow these simple steps directly on your Android phone.

---

## Step 1: Download the Installable APK (Free!)

Every time code is pushed to GitHub, GitHub's free servers build a fresh Android app (`.apk`) for you automatically:

1. Open your GitHub repository in Chrome: `https://github.com/aszone8511/ROSE-`
2. Tap the **Actions** tab at the top.
3. Tap the latest green workflow run named **Build ROSE Android APK**.
4. Scroll down to **Artifacts** and tap **`ROSE-OS-debug-apk`** to download the `.zip` file.
5. Open your phone's **Files** app, unzip `ROSE-OS-debug-apk.zip`, and tap **`app-debug.apk`**.
6. If Android asks to allow installing apps from your browser/Files app, tap **Settings → Allow from this source**, then tap **Install**.

*(Tip: You can also keep using **AntiGem** or **Termux** to ask AI coding agents to edit this repo on a branch and push—GitHub Actions will automatically build your next APK!)*

---

## Step 2: Give ROSE a Free AI Brain (\$0!)

Without an AI key, ROSE still launches apps, reads your screen, and shows the Office/Galaxy—and she honestly tells you when no AI provider is connected. To unlock full intelligent reasoning for free:

Pick **any one** (or add all three so ROSE automatically switches if one hits a free limit!):

### Option A — OpenRouter Free Models (Easiest)
1. Visit `https://openrouter.ai` and sign up free.
2. Create a free API key under **Keys**.
3. Open **ROSE OS → Setup → Free AI Providers**.
4. Paste the key under **OpenRouter (Free Models)** and tap **Save**.
5. Keep the model set to a free model ending in `:free` (like `meta-llama/llama-3.3-70b-instruct:free`).

### Option B — Google Gemini Free Tier
1. Visit `https://aistudio.google.com` and sign in with Google.
2. Tap **Get API key → Create API key**.
3. Paste it in **ROSE OS → Setup → Google Gemini (Free Tier)** and tap **Save**.

### Option C — Groq Free Fast Tier
1. Visit `https://console.groq.com`, sign up free, and create an API key.
2. Paste it in **ROSE OS → Setup → Groq (Free Fast Tier)** and tap **Save**.

### Option D — 100% Offline Local AI via Termux (No API Key!)
If your phone has 6GB+ RAM and you want offline AI:
1. Open **ROSE OS → Setup → Self-Editing & Local Termux Bridge → Copy Ollama**.
2. Paste it into **Termux** and follow the steps to run Ollama locally on `http://127.0.0.1:11434/v1`.

*Security note:* All keys are encrypted on your phone using Android's hardware Keystore (`AES-256-GCM`) and excluded from cloud backups.

---

## Step 3: Turn On Android Superpowers (Optional, One Tap Each)

Open **ROSE OS → Setup → Android System Bridges**:

- **Grant Mic/Cam:** Lets you speak to ROSE and open the live Camera Vision preview.
- **Accessibility:** Turns on *ROSE Screen & Action Engine* so FRIDAY can read visible buttons/text on your screen and learn app layouts over time. *(Android shows a scary warning for all Accessibility apps—this stays completely private on your phone.)*
- **Set Home:** Lets you choose **ROSE Home Launcher** as your phone's default home screen. You can switch back to your old launcher anytime in **Android Settings → Apps → Default apps → Home app**.
- **Notifications:** Lets ROSE become aware of incoming notifications.
- **Wake Service:** Starts the low-power foreground voice notification when you want voice standby active.
- **Lock Overlay:** Opens the futuristic ROSE security shield overlay using your phone's real fingerprint/PIN lock.

---

## Step 4: Connect Termux & AntiGem (For Self-Editing!)

1. Install **Termux** and **Termux:API** from **F-Droid** or GitHub Releases (avoid the outdated Play Store version).
2. Inside Termux, run once:
   ```bash
   mkdir -p ~/.termux
   echo "allow-external-apps = true" >> ~/.termux/termux.properties
   ```
   Then restart Termux.
3. In **ROSE OS → Setup → Self-Editing & Local Termux Bridge**, tap **Copy Script** to start editing on a **safe git branch** (`rose-self-edit`) so your working app can never be broken by an experimental edit.

---

## Step 5: Cool Commands to Try First!

- Tap the **Home Orb** → expands into your circular radial app drawer!
- Tap **Tune (sliders)** on Home → customize ring size, glow, and orbit speed.
- Type or say **`Open YouTube`** → routes straight to **FRIDAY** (fast-path!).
- Type or say **`Show me the whole structure`** → opens the rotating **3D Neural Galaxy** of all 100 agents!
- Type or say **`Open the office`** → opens the interactive **2D Virtual AI Office** (tap any of the 10 rooms to inspect its agents!).
- Type or say **`ULTRON, audit all installed integrations`** → runs the real Marketplace security & status audit.
- Open **Market** → search real GitHub repositories, inspect licenses/risk flags, test an MCP server URL, or create a brand-new `SKILL.md` skill!
