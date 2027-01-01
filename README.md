# ROSE OS — NOVA Edition (`v8.0.0-nova1`)

**Project ROSE** is a free, open-source, phone-first Android AI assistant, **circular home screen launcher**, and **biometric lock screen overlay** — built with **Kotlin + Jetpack Compose + Material 3** (`minSdk 26`, `targetSdk 35`) and **zero paid dependencies**.

---

## What's New in `v8.0.0-nova1` (NOVA Edition)

### Obsidian Nebula Design System, Motion Architecture & Studio Diagnostics
- **Obsidian Nebula Design System ([`RoseTheme.kt`](app/src/main/java/com/rose/os/ui/theme/RoseTheme.kt) & [`RoseDesignSystem.kt`](app/src/main/java/com/rose/os/ui/components/RoseDesignSystem.kt))**: Unified layered OLED palette, tabular-numeral `Typography`, `Shapes`, `RoseSpacing`, `RoseRadii`, `RoseMotion` easing/spring curves, and reusable `RoseActionButton`, `RoseChip`, `RoseSegmentedBar`, `RoseSectionHeader`, `RoseKpiTile`, `RoseEmptyState`, `RoseCollapsibleCard`, and `RoseMarkdownText` components.
- **Reduced Motion & Performance**: Detects Android's `ANIMATOR_DURATION_SCALE` via `LocalReducedMotion` across the particle backdrop, orb reactor, lock screen, status badges, waveform, virtual office, and 3D galaxy; pre-allocated float coordinate buffers eliminate per-frame particle list allocations in `SciFiBackdrop`.
- **Adaptive Phone & Tablet Shell**: Floating frosted bottom dock on phones (`< 600dp`) and an obsidian **Navigation Rail** on tablets/foldables/landscape (`>= 600dp`), with live task indicator dot, haptics, and `AnimatedContent` transitions.
- **Home Launcher & Lock Screen**: Calibrated orbital guide ring with spring scale+alpha app bloom, press-scale micro-interactions, adaptive full-grid app drawer with search clear + empty state, unlimited incremental icon loading, and an Obsidian Nebula biometric lock screen + refined adaptive launcher icon.
- **Talk Workspace (Markdown + Mission Control)**: Styled zero-dependency Markdown renderer (`**bold**`, `*italic*`, `` `code` ``, headings, bullets, copyable fenced code blocks), message copy buttons, starter hero empty state, formatted file sizes (`RoseFormatters`), and a **Mission Control** live task timeline (`1s` timer, step completion counter, status nodes, quick-steer chips).
- **Blueprint Office v2, Neural Galaxy v2 & Marketplace v2**: Real **Core Command Bridge** hub routing (`ROSE`, `FRIDAY`, `JARVIS`, `ULTRON`) inside the blueprint canvas, balanced dot spacing for 100 specialists, live signal feed + KPI strip, and tablet side-by-side split view; Neural Galaxy v2 with Reset View & KPI tiles; Marketplace v2 with Library search, ALL 7 `ExtensionKind` filters, KPI strip, expandable audit cards, and selectable snapshot rollback dialog.
- **Modular Control Studio + On-Device Diagnostics Checklist**: Refactored the 1,074-line `SetupAndVisionScreen` monolith into 4 focused tabs (`StudioAiTab`, `StudioPhoneTab`, `StudioVoiceTab`, `StudioMemoryTab`) with expandable AI provider accordions, collapsible Memory/Backup/Termux sections, and a live **On-Device Diagnostics Checklist** (real Accessibility snapshot, TTS audio test, Wake Mic/Overlay toggle, and Termux `RUN_COMMAND` ping).
- **Browser-Chrome HTML Preview**: Vector icons, `Live` / `Source` and `Mobile` / `1024px` segmented switches, line-numbered code viewer, and expandable multi-entry JS Console drawer.

---

## Core Capabilities (Preserved from `v7.0` AEGIS, `v6.0` SENTINEL, `v5.0` FORGE & `v4.0` APEX)
- **Centralized Guest Lock & Tool Permission Policy** (`PermissionPolicy.capabilityForTool`), isolated Guest Mode chat feed, per-guest capability toggle chips, Android SAF `Save File…`/`Load File…` no-secret backups, canonical workspace path checks, `scroll_back`, and MCP `SecurityAuditor`.
- **Real Biometric Approval Gate, Live Termux Streaming + Diff/Revert, Grounded Memory, HTTPS-Only Network Policy & CameraX Rotation Fix**.
- **Hands-Free Cross-App Wake-Word Voice** (`Hey Rose`, `Hey Jarvis`, `Hey Friday`, `Hey Ultron`) with 15s follow-up window, core-colored floating overlay pill, and persistent notification Pause/Stop controls.
- **Cloud AI Connection (Zero Ollama)**: 1-tap **Smart Connect** for **OpenRouter** (`openrouter/free`), **Google Gemini** (`gemini-helium`), **Groq** (`openai/gpt-oss-120b`), **NVIDIA NIM**, and **Custom OpenAI-compatible** APIs.

---

## Direct APK Download (No Laptop, No Unzip!)

Download **`ROSE-OS-latest.apk`** directly from [GitHub Releases](https://github.com/aszone8511/ROSE-/releases/latest) and read **[docs/BEGINNER_GUIDE.md](docs/BEGINNER_GUIDE.md)** for the 2-minute setup.
