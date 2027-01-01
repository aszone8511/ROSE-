# ROSE OS — Professional UI/UX Redesign Plan (Office, Galaxy, Talk & Studio)

> **Visual Identity:** Preserve **Obsidian Nebula** (`#03060D` OLED void, restrained electric blue/cyan `#22D3EE`, subtle neural violet `#818CF8`, precision glass surfaces, crisp tabular numerals) while eliminating toy/game-like decorations.
> **Core Design Shift:** Every pixel must communicate **real state, real data, and actionable control** — never decorative motion pretending agents are working.

---

## 1. Honest Critique of Current UI

| Screen | What Looks Amateurish / Incomplete Today | Exact Root Cause |
|---|---|---|
| **Office** (`VirtualOfficeScreen.kt`) | Flat grid of rectangles filled with tiny unlabeled dots; `"Demo Flow"` button invents fake events and calls `registry.resetAllToIdle()` (`line 142`); no projects, documents, tasks, search, or model bindings. | Built as a Canvas diagram (`lines 162-327`) rather than a functional AI workspace. |
| **Neural Galaxy** (`GalaxyStructureScreen.kt`) | Unlabeled 3D spheres spinning endlessly (`autoOrbit = !reducedMotion`, `line 82`); straight un-arrowed lines that never fade with age; zero tap-to-inspect; no model/health/dependency info. | Visualizes static hardcoded circles (`lines 196-251`) instead of an inspectable live telemetry graph. |
| **Talk** (`CoreAgentWorkspaceScreen.kt`) | Forces the user to switch between 4 separate chatbots (`ROSE`, `FRIDAY`, `JARVIS`, `ULTRON`, `lines 186-194`); raw internal `"ULTRON Approved:"` text pollutes bubbles; no compact behind-the-scenes trace toggle. | Reflects internal architecture directly instead of presenting one polished ROSE assistant. |
| **Studio** (`StudioAiTab.kt`, `StudioVoiceTab.kt`) | One global default provider switch only; no per-agent model routing UI; no silent-wake/chime toggle; no Accessibility privacy app blocklist; no Keystore fallback warning banner. | Missing configuration surfaces for upgrades 1, 3, 4, and 7. |

---

## 2. Design System Refinements (Professional Restraint)

- **Color Restraint:** Use `#03060D` OLED background, `#0B111E` elevated glass card, `1dp` subtle `#FFFFFF14` borders. Reserve vivid accents strictly for **semantic meaning**:
  - Electric Cyan (`#22D3EE`): Active / Executing / Interactive focus
  - Soft Violet (`#818CF8`): Planning / Reasoning / Neural links
  - Emerald (`#10B981`): Verified / Healthy
  - Amber (`#F59E0B`): Warning / Fallback used / Awaiting input
  - Crimson (`#F43F5E`): Error / Blocked / Destructive action
- **Typography:** Clear hierarchy (Inter/Roboto system sans + monospace strictly for IDs, paths, metrics, timestamps, and code). Eliminate microscopic `7.8.sp`–`8.5.sp` Canvas text (minimum readable `10.sp–11.sp` on phones).
- **Motion Discipline:** Respect `LocalReducedMotion`. Replace continuous idle spinning with calm state-driven transitions (`160–280ms` ease-out cubic). Ambient backdrop particles dimmed (`<= 0.25` alpha) behind data-heavy Office/Galaxy views so readability comes first.
- **No Fake Activity:** Remove `"Demo Flow"` from primary Office chrome. (If kept at all for developer layout preview, tuck it inside Diagnostics behind a clear `"Local UI Preview (isolated)"` flag that **never** touches the live `AgentMessageBus` or resets real agent states!)

---

## 3. Office Redesign → Enterprise AI Operations Workspace

Replace the toy Canvas dot-grid with a clean **4-section productivity & operations console** (phone: segmented tabs; tablet `>= 600dp`: left navigation rail + split master/detail inspector):

### Section 1: **Ops Pulse** (Executive Dashboard)
- **Active Runs Banner:** Live DAG progress cards for currently executing tasks (goal, elapsed time, active node, `Steer` / `Stop` controls).
- **Operational KPI Strip (4 compact tiles):** Active Tasks · Verified Today · Pending Approvals · Model Fallbacks (real SQLite/runtime counts — `0` when idle!).
- **Provider & System Health Matrix:** Compact rows per `ProviderAccount` (status, avg latency, recent 429/401 count, fallback alert if triggered) + Android bridge pills (Mic, Accessibility, Overlay, Termux).
- **Recent Verified Activity Feed:** Real `TaskRun` outcomes with timestamp, artifact link, and tap-to-open trace.

### Section 2: **Projects & Docs** (Real Workspace Manager)
- Folder tree / breadcrumb bar over `WorkspaceFileStore` (`All Files`, `projects/`, `skills/`, HTML previews).
- Search & filter by type (`Markdown`, `HTML`, `Code`, `JSON`).
- Actions per document: **Preview** (HTML), **Read/Inspect**, **Move to Folder** (uses real `file_move`!), **Export to Downloads**, **Share**, **Delete** (`BiometricPrompt` confirm).
- Create **New Folder** button (`file_mkdir`).

### Section 3: **Tasks & Plans** (Live DAG Board)
- Grouped cleanly: `Active`, `Awaiting Auth`, `Completed`, `Failed / Cancelled`.
- Expanding a task renders its **TaskNode dependency timeline** (`n1 → n2 → n3`), showing assigned specialist runner, bound model, retry count, independent verification status, and output artifact link.
- Supports `Cancel`, `Retry Failed Node`, and `Approve` (triggers `BiometricPrompt`).

### Section 4: **Teams & Roster** (Specialists + Model Assignments)
- Searchable, filterable list of the **8 real Specialist Runners** (top pinned cards showing exact bound `ProviderAccount · Model`, temp, fallback status, tool permissions, active status) + **10 Department directory** below showing which domain sub-agent roles map to each runner.
- Tapping a runner opens its **Inspector Sheet**: recent `AgentMessage`s sent/received, bound tools, success/error counts, and quick link **"Configure Model"** (jumps straight to `Studio → Agent Models`).

---

## 4. Neural Galaxy Redesign → Live Telemetry Intelligence Graph

Transform `GalaxyStructureScreen.kt` from a decorative spinning orb into a **precise, inspectable system graph**:

### Layout & Interaction Modes
- **Default Mode — Architectural Topology (Static, High-Clarity, Zero Dizzy Spin):**
  - Clean concentric/layered rings:
    - **Center:** `ROSE` (Single Interface Core + overall status ring)
    - **Ring 1:** Orchestrator + Dynamic DAG Planner + Permission Gate
    - **Ring 2:** 8 Real Specialist Runners (sized subtly by load; colored **muted slate when IDLE**, semantic accent only when active/error)
    - **Ring 3:** Bound `ProviderAccount · Model` nodes & Active Tool/MCP nodes
- **Optional Toggle — 3D Orbit View (`OFF` by default):** Subtle damped user-draggable 3D projection (never auto-rotates unless user flips it on and reduced motion is off).

### Real Telemetry Visuals (Zero Decorative Lies)
- **Edges reflect REAL `AgentMessage` traffic only:**
  - Drawn with smooth bezier curves + **directional arrowheads**.
  - **Age Decay:** Active (`< 5s`) = `100%` opacity + single traveling pulse packet; Recent (`5s–60s`) = `45%` dashed; Stale (`> 60s`) = hidden unless `History` filter toggled on.
  - Edge color encodes `MessageType` (`TASK_REQUEST` blue, `FINDINGS` cyan, `REVIEW_REQUEST`/`CHALLENGE` amber, `ERROR_REPORT` crimson, `COMPLETION` emerald).
- **Empty State Honesty:** When ROSE is idle with no recent messages, show clean muted standby topology + subtle footer: `"No active agent traffic — idle to preserve battery & API quota."`
- **Filter Bar:** `All` | `Active Only` | `By Task ID` | `By Message Type` | `Show Models` | `Show Tools`.
- **Tap-to-Inspect Bottom/Side Sheet (Real Hit-Testing!):**
  - Tapping any node highlights its direct upstream/downstream edges and opens its inspector:
    - Node identity, runner vs mapped department role, live state.
    - Bound provider/model, last latency, fallback warning badge.
    - Scrollable mini log of the last 10 `AgentMessage`s touching that node.
    - Action button: jump to `Studio → Agent Models` or `Office → Tasks`.
- **Performance Guard:** Pre-measure/cache label `TextLayoutResult`s per node ID/zoom tier outside `onDraw`; keep node count compact in default view (~20–30 primary nodes) with department drill-down to avoid crowding a 360dp phone screen.

---

## 5. Talk & Studio Refinements

### `Talk` Screen (Single ROSE Identity)
- Remove the 4-bot switcher (`ROSE / FRIDAY / JARVIS / ULTRON`) as primary header chrome. Header shows **`ROSE`** + calm live status (`Standby`, `Listening`, `Planning`, `Working`, `Verifying`, `Speaking`) + compact active model summary chip (`Multi-model · N accounts`).
- Replies always speak and sign as **ROSE**.
- Add a clean, collapsed footer pill on multi-step replies: **`Behind the scenes (4 steps · 2 models · Verified)`** — expanding shows the real `AgentMessage` handoffs, `ModelRoutingEvent` fallback notes, and independent verification evidence.
- Live **Mission Control** card stays sleek with concise human-readable step status + `Steer` + `Stop`.

### `Studio` Additions
- **`Studio → AI Brain`:** Split into **Provider Accounts** (multi-key management, live model fetch, key health, Keystore warning banner if `lastVaultWarning != null`) and **Agent Models** (8-row per-agent model routing matrix with fallback, temperature, token cap, context policy, and live `Test`).
- **`Studio → Voice`:** Explicit **7-state Wake Monitor**, **Standby Mode selector** (`Tap/Orb Only — Silent` default vs `Opt-in Offline Wake Pack`), **Optional Wake Sound toggle (default `OFF`)**, **Speaker Profile** notice explaining biometric requirement.
- **`Studio → Phone`:** **Accessibility Privacy Guard** toggle (opt-in structure learning, default `OFF`) + **Sensitive App Blocklist** editor + Overlay Orb quick settings + Battery/FGS guidance card.
