# ROSE OS — Personal AI Operating Environment for Android

**Project ROSE** is a free, open-source, phone-first Android assistant, **circular home screen launcher**, and **futuristic lock screen overlay** designed to run completely on a \$0 budget with no laptop required.

> Built in **Kotlin + Jetpack Compose + Material 3** (`minSdk 26`, `targetSdk 35`) with automated **GitHub Actions** APK builds.

---

## Architecture at a Glance

```text
ROSE (Central Intelligence & Ecosystem Interface)
├── FRIDAY  (Fast Action & OS Handler — apps, screen read, Termux, quick commands)
├── JARVIS  (Master Planner & Strategist — multi-step plans, research, coordination)
└── ULTRON  (Quality Checker & Auditor — verifies real execution evidence, security & costs)
      └── 10 Specialized Departments (100 Total Sub-Agent Profiles)
          ├── 1. Engineering & IT Systems (16)
          ├── 2. Automation & Workflow (12)
          ├── 3. Research & Intelligence (12)
          ├── 4. Content & Social Media (10)
          ├── 5. Design & Multimedia (10)
          ├── 6. Marketing, SEO & Ads (10)
          ├── 7. Commercial & Business (10)
          ├── 8. Product & R&D (8)
          ├── 9. Finance & Legal (6)
          └── 10. Memory, Admin & Knowledge (6)
```

---

## What Works Today (`v1.0.0-alpha1`)

- **Circular Animated Home Screen Launcher (`CATEGORY_HOME`)** — expanding radial app drawer over real installed apps, swipe/filter search, live battery/storage badge, orb size/glow/speed customizer.
- **Futuristic Lock Screen Overlay (`LockScreenActivity`)** — animated shield UI using Android's `BiometricPrompt` alongside your real hardware lock (never weakens Android security), Owner vs. Guest mode, failed-attempt logging, and alert notifications.
- **Unique Interfaces for ROSE, FRIDAY, JARVIS & ULTRON** — distinct color palettes, orbital animations, quick actions, plan step traces, and ULTRON audit badges.
- **Interactive 2D Virtual AI Office** — animated architectural floorplan with all 10 department rooms, 100 status-colored agent dots, live communication packets driven by the real event bus, and tap-to-open Department Workspaces.
- **Animated 3D Neural Galaxy** — say *"Show me the whole structure"* or tap **Galaxy** to explore ROSE → 3 core branches → 10 department clusters → 100 orbiting sub-agents with drag-to-rotate and expand/contract zoom.
- **Zero-Cost AI Router** — supports **OpenRouter (free models)**, **Google Gemini (free tier)**, **Groq (free tier)**, and **local Ollama / llama.cpp on Termux**. API keys are encrypted locally using Android Keystore (`AES-256-GCM`).
- **Evidence-Based Verification (`ULTRON`)** — blocks unverified tool claims; records failures into the **Self-Improvement Engine** persisted in SQLite.
- **Android Accessibility Service** — reads visible screen elements, learns visited app layouts into SQLite, and exposes click/scroll/type helpers.
- **Voice, Multi-User & Security** — Android `SpeechRecognizer` + `TextToSpeech`, selective wake-word/ambient gating (`SelectiveResponseGate`), multi-user access levels (Owner / Trusted Guest / Limited Guest / Unauthorized), and acoustic voice profile matcher.
- **Camera Vision Preview** — live CameraX preview (on-demand after granting permission).
- **Termux / Termux:API Bridge** — safe `RUN_COMMAND` dispatcher, result receiver, and copyable safe git-branch self-edit & Ollama scripts.
- **Universal Capability Marketplace** — live GitHub repository search & README inspection, MCP JSON-RPC 2.0 `tools/list` inspector, `agentskills` `SKILL.md` parser/generator, security & free-tier cost auditor, strict lifecycle (`DISCOVERED → ANALYZED → PREPARED → INSTALLED → TESTED → ACTIVE`), and rollback snapshots.

---

## Verified Research Candidates (Pre-Seeded in Marketplace)

| Repository | License | Notes |
| --- | --- | --- |
| [ModalityDance/PalmClaw](https://github.com/ModalityDance/PalmClaw) | AGPL-3.0 | Real PalmClaw repo (`aahl/palmclaw` does not exist). Architecture studied cleanly. |
| [agentskills/agentskills](https://github.com/agentskills/agentskills) | Apache-2.0 | Open `SKILL.md` standard implemented directly in `AgentSkillParser`. |
| [modelcontextprotocol/servers](https://github.com/modelcontextprotocol/servers) | Mixed / Verify | Official MCP reference servers (verify individual server license). |
| [punkpeye/awesome-mcp-servers](https://github.com/punkpeye/awesome-mcp-servers) | MIT | Community directory of MCP servers for discovery. |
| [termux/termux-api](https://github.com/termux/termux-api) | Verify LICENSE | Android hardware/API bridge companion for Termux. |

---

## Honest Roadmap (Next Iterations)

These items are architected in v1 and ready to deepen next:
- Always-on low-power offline wake-word engine (e.g. open-source Porcupine/openWakeWord model bundled locally).
- Multimodal frame upload from CameraX directly into Gemini/vision-capable free models.
- Autonomous multi-step Accessibility macro execution loop (currently reads screen + learns structures + exposes click/type/scroll primitives).
- Deep speaker diarization embeddings (currently uses an 8-band acoustic fingerprint matcher — always paired with Android `BiometricPrompt` for sensitive operations).
- Persistent SQLite storage for marketplace extensions & full Stdio MCP runner via Termux.

---

## Beginner Setup (No Laptop Needed!)

Read **[docs/BEGINNER_GUIDE.md](docs/BEGINNER_GUIDE.md)** for step-by-step phone instructions: downloading the APK from GitHub Actions, installing, enabling permissions, adding a free AI key, and connecting Termux / AntiGem.

## Build & Test Locally

```bash
gradle testDebugUnitTest
gradle assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.
