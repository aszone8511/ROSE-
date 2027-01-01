# ROSE OS — Per-Agent Model Registry & Intelligent Routing Design

> **Objective:** Let every specialist agent use its own optimal provider, model, parameters, context budget, timeout, and fallback chain across multiple configured free-tier API keys — **without duplicating secrets or silently degrading models**.

---

## 1. Current Problems Found in Code

| Issue | Exact Location | Impact |
|---|---|---|
| Single global `AiRouter` and `preferredProviderId` | `RoseApplication.kt:293-297` | Research, coding, planning, automation, and security all share one model. |
| `AiProviderConfig` bundles key + model + URL together | `AiRouter.kt:17-29` | Users cannot bind two different models on the same OpenRouter/Gemini/Groq key without duplicating the key. |
| Hardcoded `temperature = 0.5` on OpenAI; omitted on Gemini | `AiRouter.kt:654,724-730` | Coding/verification need low temp (`0.1–0.2`); creative writing wants higher temp (`0.7`); Gemini ignores sampling/token caps. |
| Consecutive same-role messages not merged in `callGemini` | `AiRouter.kt:716-723` | Strict Gemini endpoints reject back-to-back `user` turns (e.g., steering + tool result) with HTTP 400. |
| Silent model downgrade | `AiRouter.kt:316-326` | When primary model fails with 429/404/503, caller never receives `fallbackUsed`, `primaryModel`, or `fallbackReason`. |
| Unverified HTTPS & redirects on authenticated calls | `AiRouter.kt:57,76,295,349` | `instanceFollowRedirects = true` can forward credentials on redirect; code checks `startsWith("http")` instead of enforcing `https://`. |
| Unbounded HTTP response reading | `AiRouter.kt:96-97` | `BufferedReader.readText()` has no byte limit — a malicious or broken server reply could OOM a mid-range phone. |
| Stale User-Agent | `AiRouter.kt:108` | Reports `ROSE-OS-Android/5.0` on v8.0+. |

---

## 2. Target Data Model (Zero Secret Duplication)

Separate **Provider Accounts (secrets live ONLY in `SecureKeyVault`)** from **Agent Model Bindings (non-secret references stored in SQLite/prefs)**.

```kotlin
enum class ModelCapability {
    TEXT,
    REASONING,
    TOOL_CALLING,
    CODING,
    VISION,
    LONG_CONTEXT,
    FAST_LATENCY
}

enum class CapabilityConfidence {
    VERIFIED_LIVE,    // Probed successfully (e.g., ping / JSON tool call / vision test)
    PROVIDER_METADATA,// Declared by /models API response
    HEURISTIC,        // Inferred from model name pattern
    UNKNOWN           // Not yet checked
}

/** Non-secret pointer to a key stored solely inside SecureKeyVault. */
@JvmInline
value class VaultKeyRef(val alias: String) // e.g. "api_key_openrouter-free"

/** Represents one API account/endpoint. Multiple agents may share or pick separate accounts. */
data class ProviderAccount(
    val accountId: String,              // e.g. "openrouter-main", "groq-fast", "gemini-personal"
    val displayName: String,
    val type: AiProviderType,           // OPENAI_COMPATIBLE | GEMINI_REST
    val baseUrl: String,                // HTTPS enforced (localhost opt-in only)
    val apiKeyRef: VaultKeyRef,         // Never contains raw secret!
    val enabled: Boolean = true,
    val isFreeTier: Boolean = true,
    val discoveredModels: List<ModelDescriptor> = emptyList(),
    val lastHealthStatus: String = "UNTESTED",
    val lastCheckedMs: Long = 0L
)

data class ModelDescriptor(
    val accountId: String,
    val modelId: String,
    val capabilities: Set<ModelCapability>,
    val confidence: CapabilityConfidence,
    val supportsTemperature: Boolean = true,
    val supportsJsonMode: Boolean = false,
    val maxContextHint: Int? = null,
    val lastLatencyMs: Long? = null,
    val isFreeConfirmed: Boolean = true
)

data class ModelTarget(
    val accountId: String,
    val modelId: String
)

data class ContextPolicy(
    val maxHistoryMessages: Int = 8,
    val maxContextChars: Int = 14_000,
    val includeMemories: Boolean = true,
    val includeLearnedApps: Boolean = false,
    val includeActiveSkills: Boolean = true
)

data class TimeoutPolicy(
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 45_000,
    val maxRetries: Int = 1,
    val retryBackoffMs: Long = 800L
)

data class AgentModelConfig(
    val agentId: String,                         // "planner" | "researcher" | "coder" | "automation" | "vision" | "memory_docs" | "security" | "verifier"
    val primaryTarget: ModelTarget? = null,      // null = use global default from ModelRegistry
    val fallbackTargets: List<ModelTarget> = emptyList(),
    val systemInstructions: String = "",
    val temperature: Float? = 0.4f,              // omitted when unsupported by model/provider
    val maxOutputTokens: Int? = 2048,
    val contextPolicy: ContextPolicy = ContextPolicy(),
    val timeoutPolicy: TimeoutPolicy = TimeoutPolicy(),
    val requiredCapabilities: Set<ModelCapability> = setOf(ModelCapability.TEXT),
    val allowGlobalFallback: Boolean = true
)
```

### Key Ownership & Multi-Key Honesty
- Adding two API keys from **the same provider** creates two `ProviderAccount` entries (`openrouter-account-1`, `openrouter-account-2`) with separate `VaultKeyRef` aliases, so ROSE clearly reports whether two keys point to the same provider endpoint (shared model catalog) or distinct providers (true model diversity / separate quota pools).
- Raw API keys are resolved **solely** inside `SecureHttpExecutor` right before writing the HTTP header. Neither `AgentMessage`, `TaskPlan`, `AgentModelConfig`, `RoseBackupCodec`, nor any LLM prompt ever sees an API key.

---

## 3. Recommended Default Specialist Profiles (Free-Tier Cloud Only — Zero Ollama)

| Agent ID | Recommended Model Trait | Temp | Max Tokens | Context Budget | Required Capabilities |
|---|---|---|---|---|---|
| `planner` | Strong multi-step reasoning | `0.25` | `2048` | `16,000` chars | `REASONING`, `TOOL_CALLING` |
| `researcher` | Reasoning + structured extraction | `0.30` | `2048` | `18,000` chars | `REASONING`, `TOOL_CALLING` |
| `coder` | Programming & debugging strength | `0.15` | `4096` | `20,000` chars | `CODING` |
| `automation` | Ultra-fast + reliable JSON/tool calling | `0.10` | `1024` | `8,000` chars | `FAST_LATENCY`, `TOOL_CALLING` |
| `vision` | Multimodal image/screenshot understanding | `0.25` | `1536` | `6,000` chars | `VISION` |
| `memory_docs` | Efficient summarization & doc writing | `0.35` | `2048` | `14,000` chars | `TEXT`, `LONG_CONTEXT` |
| `security` | Skeptical, deterministic analysis | `0.05` | `1024` | `12,000` chars | `REASONING` |
| `verifier` | Deterministic evidence evaluation | `0.05` | `1024` | `10,000` chars | `REASONING`, `FAST_LATENCY` |

*Note:* Actual model IDs are populated dynamically from live `/models` discovery on the user's connected free API keys (e.g., OpenRouter `:free`, Gemini free tier, Groq free tier, NVIDIA NIM free tier, or custom HTTPS OpenAI-compatible free endpoint). **No Ollama presets and no paid API dependencies.**

---

## 4. Routing & Recorded Fallback Algorithm

```mermaid
flowchart TD
    Req["AgentRequest(agentId, taskId, messages, requiredCaps)"] --> Load["Load AgentModelConfig\n(defaults + user overrides)"]
    Load --> Candidates["Build Ordered Candidate List:\n1. primaryTarget\n2. agent.fallbackTargets\n3. eligible global accounts matching requiredCaps (if allowGlobalFallback)"]
    Candidates --> Filter["Filter: account.enabled & key exists in vault & HTTPS valid"]
    Filter --> Empty{Any candidate?}
    Empty -- No --> Fail["Return AiCompletionResult(success=false, error=NO_ELIGIBLE_MODEL)"]
    Empty -- Yes --> Loop["Try candidate with timeoutPolicy + 1 transient retry (503/timeout)"]
    Loop --> Ok{HTTP 2xx & valid text?}
    Ok -- Yes --> LogEvt["Emit ModelRoutingEvent\n(isFallback = candidate != primary)"]
    LogEvt --> Done["Return result + routingMetadata"]
    Ok -- 401/403 --> SkipAcct["Mark account auth-error;\nskip remaining models on SAME account"]
    SkipAcct --> Loop
    Ok -- 402/404/429/5xx --> Next["Record failure reason; try next candidate"]
    Next --> Loop
```

### Fallback Audit Trail (`ModelRoutingEvent`)
Every call — especially fallbacks — records:
```kotlin
data class ModelRoutingEvent(
    val id: Long,
    val taskId: String?,
    val agentId: String,
    val primaryTarget: ModelTarget?,
    val usedTarget: ModelTarget,
    val isFallback: Boolean,
    val fallbackReason: String?,     // e.g. "HTTP 429 rate limit on groq-main"
    val httpCode: Int,
    val latencyMs: Long,
    val timestampMs: Long = System.currentTimeMillis()
)
```
Stored in a bounded SQLite table (`model_routing_logs`, max 500 rows) and displayed in **Office → Ops Pulse**, **Galaxy node inspector**, and **Talk → Behind the Scenes**. **Zero silent downgrades.**

---

## 5. HTTP & Payload Hardening Fixes

1. **HTTPS Enforcement:** Reject any non-`https://` URL for cloud providers in code (not just relying on OS `network_security_config.xml`), allowing `http://` only for explicit user-confirmed `localhost` / `127.0.0.1` test servers.
2. **Redirect Safety:** Set `instanceFollowRedirects = false` on authenticated requests in `UrlConnectionTransport`. Never forward `Authorization` or `x-goog-api-key` headers across hosts.
3. **Response Size Cap:** Read streams with a hard `2 MB` cap before buffering into memory (prevents OOM crashes on mid-range Android devices).
4. **Gemini Role Normalizer:** Merge consecutive messages of the same mapped role (`user`/`model`) with `\n\n`, ensure the first message is `user`, and pass `generationConfig` (`temperature`, `maxOutputTokens`) when configured.
5. **OpenAI Compatibility:** Omit `temperature` if a model rejects it (e.g., certain reasoning models returning HTTP 400 `"temperature unsupported"` — retry once without it and cache `supportsTemperature = false`).
6. **Live Capability Probe:** Add an optional **"Probe"** action in Studio that verifies (a) basic `PONG`, (b) strict JSON output (`TOOL_CALLING` confidence → `VERIFIED_LIVE`), and (c) optional tiny 1×1 PNG check for `VISION`.
7. **User-Agent:** Replace hardcoded `"ROSE-OS-Android/5.0"` with `"ROSE-OS-Android/${BuildConfig.VERSION_NAME}"`.

---

## 6. Studio → Agent Models UI Design

Add a compact, mobile-friendly **Agent Models** section inside `Studio → AI Brain`:
- **Provider Accounts** (collapsed cards): add multiple accounts, auto-detect key type, fetch live free models, show key health (`OK` / `401` / `429`), never display raw saved key.
- **Per-Agent Routing Matrix** (8 expandable rows: `Planner`, `Researcher`, `Coder`, `Automation`, `Vision`, `Memory & Docs`, `Security`, `Verifier`):
  - Shows active target (`Account · Model`), capability pills, and recent fallback badge (e.g., `Fallback used 2m ago`).
  - Expanded controls: Provider Account selector, Model dropdown (from live cached catalog), Fallback target selector, Temperature slider (`0.0–1.0`), Max Tokens chip (`512/1024/2048/4096`), Context budget selector, `Allow global fallback` switch, and **`Test Agent Model`** button.
  - **Reset to Default** option to keep setup simple for beginners.
