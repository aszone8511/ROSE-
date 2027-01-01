# ROSE OS — Security & Privacy Model (`v9.0.0-helix1`)

## Core Security Guarantees
- **Fail-Closed Tool Permissions (`core/security/UserSecurity.kt`)**: Unknown tool names default to `RoseCapability.SECURITY_SETTINGS` (owner-only + strong biometric/PIN confirmation required) rather than `CHAT`.
- **Zero Secret Duplication**: `ModelRegistry`, SQLite (`provider_accounts`, `agent_model_configs`, `model_routing_logs`), backups, and `AgentMessageBus` never store raw API keys. Only opaque `VaultKeyRef` aliases leave `SecureKeyVault`.
- **Secret Scrubbing (`core/communication/CommunicationPolicy.kt`)**: `SecretScrubber` redacts OpenRouter, OpenAI, Gemini, Groq, NVIDIA, GitHub PAT, and Bearer tokens before publishing `AgentMessage`s or writing logs, and rejects credential-like memories (`looksLikeCredentialMemory`) in `addMemory()` and `importBackupBundle()`.
- **Guest Mode Isolation**: `chat_messages` tags rows with `is_guest` and `session_owner_id`. Guest views never expose owner history, private workspace files, memories, notifications, or Termux execution; `unlockOwnerSession()` purges ephemeral guest chat rows.
- **Biometric Gate for High-Risk Extensions**: Activating any `RiskLevel.HIGH` Marketplace extension requires Android `BiometricPrompt` owner verification (`BIOMETRIC_STRONG` or `DEVICE_CREDENTIAL`).
- **Network Safety (`ExternalUrlGuard` & `AiRouter`)**:
  - HTTPS-only enforcement with `instanceFollowRedirects = false` and `2 MB` response cap.
  - Blocks loopback/private RFC1918/IPv6 link-local/cloud metadata hosts for external `web_fetch` and `mcp_call`.
  - `GitHubRepoClient.fetchReadme()` strictly validates `owner/repo` regex before issuing requests.
- **Accessibility Privacy Guard (`RoseAccessibilityService.kt`)**:
  - Passive app-structure learning defaults strictly to **OFF** until the owner opts in via **Studio → Phone**.
  - Banking, UPI, wallet, authenticator, password manager, and keyguard packages—plus user-added custom blocklist entries—are always blocked from screen reading, tapping, typing, and screenshot capture.
  - `node.isPassword` text is stripped from snapshots, and `typeIntoFocused()` refuses password inputs.
  - On-demand screenshots (API 30+) respect `FLAG_SECURE`, never persist to disk, and recycle bitmaps immediately after JPEG compression.
- **Workspace Containment**: `WorkspaceFileStore` canonicalizes every read/write/mkdir/move/delete path inside `rose_workspace/` and stores overwrite backups under `.history/` (capped at 20).
