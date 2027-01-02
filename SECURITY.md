# ROSE OS — Security & Privacy Model (`v10.0.0-genesis1`)

## Core Security Guarantees
- **Fail-Closed Tool Permissions (`core/security/UserSecurity.kt`)**: Unknown tool names default to `RoseCapability.SECURITY_SETTINGS` (owner-only + strong biometric/PIN confirmation required).
- **Zero Secret Duplication & Redaction**:
  - Raw API keys and the optional fine-grained GitHub Evolution PAT live exclusively in `SecureKeyVault` (`Android Keystore`) via opaque aliases.
  - `SecretScrubber.redact()` runs before persisting `episodes`, `dream_insights`, `evolution_proposals`, `AgentMessage`s, and logs, and blocks credential-like memories in `addMemory()` / `importBackupBundle()`.
- **Guest Mode Persistence & Isolation**:
  - `is_guest_locked` is persisted inside `SecureKeyVault` so process death cannot reset Guest lock back to Owner.
  - `chat_messages`, `episodes`, `lessons` (failure recording), UI traces, and passive learning are strictly blocked or tagged for Guest Mode; `unlockOwnerSession()` purges ephemeral Guest rows (`deleteGuestEpisodes()` + chat rows).
- **Accessibility Privacy Guard & `SensitiveActionGuard`**:
  - Passive app-structure learning defaults strictly to **OFF** until enabled by the Owner in **Studio → Phone**, and strips leaf text (`stripLeafText`) to view IDs/structure only.
  - Canonical `SensitiveActionGuard` uses word-boundary regexes across destructive/financial labels and blocks banking, UPI, wallet, authenticator, password manager, and keyguard packages from reading, tapping, typing, replay, and screenshots.
  - On-demand screenshots (API 30+) respect `FLAG_SECURE` at the Android OS level, never persist to disk, and recycle bitmaps immediately. *Note: Android apps cannot override `FLAG_SECURE` on protected windows — ROSE honestly reports refusal.*
- **Self-Evolution Sandboxing (`EvolutionAllowlist` & `evolution-guard.yml`)**:
  - Tier-2 `GepaPromptEvolver` protects `security` and `verifier` prompts from autonomous mutation, evaluates deterministically before any live call, and keeps 1-tap rollback snapshots.
  - Tier-3 autonomous PRs (`rose-evo/*`) are restricted to ≤3 `.kt`/`.md` files and ≤25 KB under narrow prefixes (`core/orchestrator/skills/`, `core/prompts/`, `core/proactive/`, `core/ui/`, or `added`-only under `app/src/test/java/com/rose/os/evolution/`). Build scripts, Manifest, workflows, security/keyvault/OTA/evolution-engine files, and existing tests are explicitly denied.
  - `.github/workflows/evolution-guard.yml` runs on `pull_request_target` with **API-only inspection** (`curl` + `jq`, `permissions: contents: read, pull-requests: read`) and **never checks out or executes untrusted PR code**.
  - Optional GitHub PAT scope: fine-grained token restricted to **this repo only** with `Contents: Read & Write`, `Pull requests: Read & Write`, and `Actions: Read`.
  - Tier-3 merge strictly requires `BiometricPrompt` + live `pr.head.sha == ciRun.head_sha` + `ciRun.conclusion == "success"`.
- **Verified Cert-Pinned OTA Self-Updater**:
  - Every OTA APK download requires a matching SHA-256 digest from `ROSE-OS-latest.apk.sha256` and (when built with GitHub Actions stable keystore secrets) matching signing certificate SHA-256 (`BuildConfig.OTA_EXPECTED_CERT_SHA256`) before `PackageInstaller` installation. Unverified/mismatched APKs are deleted immediately.
- **Disabled Elevated Bridge Stub (`NoOpElevatedBridge`)**:
  - Any future elevated Android bridge (e.g., Shizuku) is strictly disabled by default and never bundled or auto-enabled.
- **Network & Workspace Containment**:
  - HTTPS-only with `instanceFollowRedirects = false` and `2 MB` response cap; `ExternalUrlGuard` blocks loopback/RFC1918/IPv6 link-local/cloud metadata hosts.
  - `WorkspaceFileStore` canonicalizes all paths inside `rose_workspace/` with `.history/` overwrite backups.
