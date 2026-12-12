# ClaudeAgentOptions API Reference

Configuration options builder.

## Class Overview

```java
public final class ClaudeAgentOptions
```

Immutable configuration object using builder pattern.

## Creating Options

```java
// Builder
ClaudeAgentOptions.builder()
    .option1(value)
    .build()

// Defaults
ClaudeAgentOptions.defaults()

// From existing
options.toBuilder()
    .modifiedOption(newValue)
    .build()
```

## All Configuration Options

Options that become CLI flags send their value attached to the flag, as one `--flag=value` argument (since 0.2.9; it used to be two arguments). `--settings`, the `--mcp-config` JSON and ordinary `extraArgs` values stay two arguments. A value that reaches its flag as null throws `CLIConnectionException` naming the flag. See [Transport Layer → Option values as `--flag=value`](./feature-transport-layer.md#option-values-as---flagvalue-029).

### Tool Configuration
- `tools(Object)` - Tool list or preset
- `allowedTools(List<String>)` - Whitelist
- `disallowedTools(List<String>)` - Blacklist

### System Prompt
- `systemPrompt(String)` - Custom system prompt (`--system-prompt=<text>`; unset sends `--system-prompt=`, no system prompt)
- `systemPrompt(SystemPromptPreset)` - Claude Code preset, optionally with `append`, `excludeDynamicSections` and `snapshot`
- `systemPrompt(SystemPromptCustom)` - Custom prompt that can also set `snapshot`; `SystemPromptCustom.of(prompt, snapshot)`. A null `prompt` throws `CLIConnectionException` at `connect()`
- `systemPrompt(SystemPromptFile)` - Prompt loaded from a file (`--system-prompt-file=<path>`). A null `path` throws `CLIConnectionException` at `connect()`

`snapshot` (preset and custom forms only) controls whether the session keeps the prompt it recorded on its first request (`true`) or rebuilds it every request (`false`); it is sent on the `initialize` request as `systemPromptSnapshot` and omitted when `null`. Requires Claude Code 2.1.257+. See [Configuration Options → Snapshot](./feature-configuration-options.md#snapshot).

### MCP Servers
- `mcpServers(Map<String, McpServerConfig>)` - Server configs, serialized as `{"mcpServers": {...}}` for `--mcp-config` (sent as two arguments, the flag and then the JSON)
- `mcpServers(Path)` / `mcpServersPath(Path)` - MCP config file, passed as-is to `--mcp-config`
- `mcpServersJson(String)` - Inline MCP config JSON, passed as-is to `--mcp-config`
- `strictMcpConfig(boolean)` - When `true`, the CLI ignores project `.mcp.json`, user/global settings, and plugin-provided MCP servers — only the servers passed via `mcpServers(...)` are loaded. Maps to `--strict-mcp-config`.

### Permissions
- `permissionMode(PermissionMode)` - Permission mode
- `permissionPromptToolName(String)` - Tool for prompts
- `canUseTool(CanUseTool)` - Custom callback. **Fires only on `"ask"` decisions** — not for tool calls already permitted by `allowedTools`, `permissionMode`, or `permissions.allow` rules. Use a `PreToolUse` hook to gate every call regardless of decision. The SDK logs an advisory `WARNING` at connection time if this callback is visibly shadowed by whole-tool `allowedTools` entries or `BYPASS_PERMISSIONS`; see [Shadowing Warning](feature-permissions.md#shadowing-warning).
- `askWhenAutoModeCannotCheck(boolean)` - When auto mode's safety check isn't available (for example behind a gateway that drops it), send the tool calls the CLI would refuse to `canUseTool` instead, with `ToolPermissionContext.autoModeUnchecked()` set. Turn it on only if a person answers `canUseTool`: a callback that allows everything would run those calls with no check. Calls stay refused when the check fails or times out, and under auto mode deny rules; no effect without `canUseTool`. Sent on the `initialize` control request, only when `true`. Requires Claude Code 2.1.339+ (since 0.2.9). See [askWhenAutoModeCannotCheck()](./feature-configuration-options.md#askwhenautomodecannotcheck) and [Permissions → Auto mode calls that cannot be checked](./feature-permissions.md#auto-mode-calls-that-cannot-be-checked)

### Sessions
- `continueConversation(boolean)` - Continue last session (`--continue`). With a `sessionStore`, the store's most recent non-sidechain session is resumed instead, and an empty store (or one holding only sidechains) starts a fresh session; `--continue` is never sent with a store (since 0.2.9). See [continueConversation()](./feature-configuration-options.md#continueconversation)
- `resume(String)` - Resume specific session
- `forkSession(boolean)` - Fork resumed session
- `resumeSessionAt(String)` - Truncating resume: load the resumed conversation only up to and including this transcript-entry UUID, branching from an earlier point. Use with `resume` and usually `forkSession`. Accepts any transcript-entry UUID — typically an `AssistantMessage.uuid()` observed live, or a `SessionMessage.uuid()` from `ClaudeSDK.getSessionMessages(...)`. Emitted as `--resume-session-at=<value>`. See [Truncating Resume](./feature-session-history.md#truncating-resume).
- `resumeDropsTurn(String)` - With `resumeSessionAt`: the UUID of the user prompt whose turn the truncation intends to discard. The CLI then validates at load time that *every* entry after the fork point belongs to that turn and refuses otherwise — so a queued user message or task notification the session absorbed mid-turn is never silently dropped. A refusal surfaces as an exception whose message contains `Resume rejected by --resume-drops-turn:`; treat it as deterministic and resume plainly rather than retrying. Forwarded whenever non-null, so an empty string reaches the CLI and is rejected there as malformed rather than silently disarming the guard. Emitted as `--resume-drops-turn=<value>`.
- `sessionStore(SessionStore)` - Mirror transcripts to an external store and resume from it (see [Session Store](./feature-session-store.md)). When set, the SDK forwards `--session-mirror` to the CLI and routes `transcript_mirror` frames to `store.appendAsync(...)`. Pre-flight validation rejects `continueConversation + sessionStore` without `listSessions()` support and `sessionStore + enableFileCheckpointing`. Each `ResultMessage` is delivered only after the store has the turn. Since 0.2.7 a slow store no longer holds up control calls meanwhile: the result and what follows it are held while the reader keeps reading. `close()` still waits for the final flush, up to 181 s by default.
- `sessionStoreFlush(SessionStoreFlushMode)` - When transcript-mirror entries are flushed to `sessionStore`. `BATCHED` (default) coalesces entries and flushes once per turn or when the buffer exceeds 500 entries / 1 MiB; `EAGER` schedules a background flush after every frame for near-real-time delivery. Ignored when `sessionStore` is unset. See [Flush Mode](./feature-session-store.md#flush-mode-batched-vs-eager).
- `loadTimeoutMs(long)` - Per-call timeout for `store.loadAsync()` / `listSubkeysAsync()` during resume materialization, in milliseconds (default `60_000`). A value of `0` means immediate timeout; large values effectively disable.

### Limits
- `maxTurns(Integer)` - Max conversation turns; `0` is treated as unset and sends no `--max-turns`
- `maxBudgetUsd(Double)` - Max cost in USD
- `maxBufferSize(Integer)` - Max stdout buffer bytes
- `thinking(ThinkingConfig)` - Extended thinking configuration
- `effort(String)` - Thinking depth level (`"low"`, `"medium"`, `"high"`, `"xhigh"`, `"max"`). `"xhigh"` is Opus 4.7-specific and falls back to `"high"` on other models.
- `effort(EffortLevel)` - Same as above, but type-safe using the [`EffortLevel`](feature-configuration-options.md#effortlevel-enum) enum (`LOW`, `MEDIUM`, `HIGH`, `XHIGH`, `MAX`). Pass `null` to clear.
- `maxThinkingTokens(Integer)` - **DEPRECATED** Use `thinking()` instead. On newer models the value is treated as on/off (0 = disabled, anything else = adaptive)
- `maxMsgQSize(Integer)` - Max message queue size (default 1000, at least 1). A full queue holds the reader back until you consume a message (back-pressure); no message is dropped. A soft limit: while an outbound control request (`interrupt()`, `setModel()`, ...) waits for its answer, the reader keeps reading past it so the answer can arrive, and while a slow `sessionStore` holds messages back it stops at a hard ceiling of four times the limit (since 0.2.7), so memory stays bounded

### Model
- `model(String)` - AI model name; an empty string sends no `--model` (as with `fallbackModel`, `permissionPromptToolName`, `resume`, `sessionId` and `settings`)
- `fallbackModel(String)` - Fallback model
- `betas(List<SdkBeta>)` - Beta features

### Environment
- `cwd(Path)` - Working directory
- `cliPath(Path)` - Custom CLI path (a Windows `.bat`/`.cmd` path is refused; see below). When unset, the SDK searches for the CLI; on Windows it finds only `claude.exe`, in absolute `PATH` entries, then `~/.local/bin/claude.exe`. **Breaking since 0.2.9:** a wrapper script that parses `--flag value` pairs itself must accept `--flag=value`; see [cliPath()](./feature-configuration-options.md#clipath)
- `allowUnsafeWindowsBatchCli(boolean)` - Waive the Windows batch-script refusal; also requires `-Djdk.lang.Process.allowAmbiguousCommands=false` and rejects cmd.exe metacharacters in every argument (default `false`). Also lets CLI discovery return a `claude.cmd`/`claude.bat` shim when no `claude.exe` exists
- `settings(String)` - Settings file path or inline JSON string; passed as-is to `--settings` (two arguments; a path that begins with `-` is sent as `./<path>`), or, when a sandbox is set, loaded and sent as one JSON string with the `sandbox` option merged into its `sandbox` block key by key (since 0.2.9). A relative path resolves against `cwd`; settings that can't be loaded for that merge fail `connect()` with `CLIConnectionException`. See [settings()](./feature-configuration-options.md#settings)
- `addDirs(List<Path>)` - Additional context dirs
- `env(Map<String, String>)` - Environment variables, merged over the inherited environment. The SDK also sets `CLAUDE_CODE_ENTRYPOINT` (overridable), `CLAUDE_AGENT_SDK_VERSION`, and `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` unless already named, and drops an inherited `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP`; see [env()](./feature-configuration-options.md#env)
- `clientApp(String)` - Your app/library identifier (e.g. `"my-app/1.0.0"`), sent on API requests as `CLAUDE_AGENT_SDK_CLIENT_APP`; wins over `env` and the inherited value, `""` sends none. See [clientApp()](./feature-configuration-options.md#clientapp)
- `extraArgs(Map<String, ? extends @Nullable String>)` - Extra CLI flags; keys without the leading `--`, `null` or blank value for a bare flag. A value is sent as two arguments (`--key`, `value`), or as `--key=value` when it begins with `-`. Passed in the map's iteration order (use a `LinkedHashMap` when order matters). With `sandbox` set, a `"settings"` entry is merged with the sandbox when `settings` is null, and is never sent as a second `--settings` flag (since 0.2.9); see [extraArgs()](./feature-configuration-options.md#extraargs)

### Callbacks
- `stderrCallback(Consumer<String>)` - Called once per CLI stderr line (split on `\n`, trailing whitespace stripped, blank lines skipped). Without it, the CLI inherits the JVM's stderr; see [stderrCallback()](./feature-configuration-options.md#stderrcallback)

### Hooks
- `hooks(Map<HookEvent, List<HookMatcher>>)` - Hook callbacks. A `HookMatcher` can set `timeoutSeconds` and an `onFailure` policy (`HookOnFailure.CONTINUE` or `BLOCK`); see [Hooks → Failure policy](./feature-hooks.md#failure-policy-onfailure)
- `includeHookEvents(boolean)` - When `true`, the CLI streams hook lifecycle events (`PreToolUse`, `PostToolUse`, `Stop`, …) into the message stream as `HookEventMessage` objects. The `SessionStart` and `Setup` hook events are emitted regardless. Maps to `--include-hook-events`. See [Hooks → Hook Lifecycle Events on the Stream](./feature-hooks.md#hook-lifecycle-events-on-the-stream).

### Advanced
- `user(String)` - **Deprecated, unsupported.** `connect()` throws `CLIConnectionException` when it is set, since Java cannot run the CLI as another OS user; see [user()](./feature-configuration-options.md#user)
- `includePartialMessages(boolean)` - Emit a `StreamEvent` per API stream event (`--include-partial-messages`)
- `verbatimPrompts(boolean)` - Mark every user message the SDK sends `client_composed`, so Claude Code delivers it as written: no `@path` expansion, no slash-command dispatch. Overwrites any per-message value while on. Requires Claude Code 2.1.248+ (the SDK warns on older CLIs). See [verbatimPrompts()](./feature-configuration-options.md#verbatimprompts)
- `forwardSubagentText(boolean)` - When `true`, subagent text and thinking blocks are forwarded into the message stream alongside the `tool_use` / `tool_result` blocks that are always forwarded. Sent on the `initialize` control request (no CLI flag). See [Agents → Observing a subagent's output](./feature-agents.md#observing-a-subagents-output).
- `waitForBackgroundAgents(boolean)` - When `true`, `ClaudeSDKClient.receiveResponse()` keeps yielding messages past a `ResultMessage`, including the turns Claude runs when a background sub-agent finishes and their `ResultMessage` objects, until Claude reports that it is idle. No time limit while a background sub-agent or workflow the SDK saw start is running; other busy time between turns ends the wait after `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` (from `env`, then the process environment; 10 minutes by default, `0` for no limit). Does not wait for background shell commands. Every prompt is then sent with a `uuid`. Needs Claude Code 2.1.284+; no effect with `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` or `CLAUDE_CODE_SDK_READS_SESSION_STATE=0`. `ClaudeSDK.query()` ignores it (since 0.2.9). See [waitForBackgroundAgents()](./feature-configuration-options.md#waitforbackgroundagents) and [Interactive Conversations → Waiting for background sub-agents](./feature-interactive-conversations.md#waiting-for-background-sub-agents)
- `agents(Map<String, AgentDefinition>)` - Custom agents
- `settingSources(List<SettingSource>)` - Settings sources (empty list disables all sources via `--setting-sources=`, isolating the session from filesystem settings; omitted keeps CLI defaults, which load every source)
- `skills(List<String>)` - Skills allowlist (auto-injects `Skill(name)` into `allowedTools` and defaults `settingSources` to user/project). Names must be exact — wildcards, rule delimiters, and surrounding whitespace throw `IllegalArgumentException` at `connect()`
- `skillsAll()` - Enable every discovered skill (auto-injects bare `Skill` tool)
- `sandbox(SandboxSettings)` - Sandbox for Bash commands: what sandboxed commands may read, write and reach (Claude Code's own tools follow permission rules instead). Merged into the `sandbox` block of `settings` key by key (since 0.2.9; it used to replace the block): keys the option sets win, keys it leaves `null` keep the `settings` value, `filesystem.denyRead`, `filesystem.denyWrite`, `network.deniedDomains`, `credentials.files` and `credentials.envVars` are combined, `ripgrep` and `network.tlsTerminate` are replaced whole, and `filesystem.disabled: true` and the proxy ports from `settings` are dropped when they would undo the option. See [sandbox()](./feature-configuration-options.md#sandbox) and [Merging with settings](./feature-configuration-options.md#merging-with-settings)
  - `SandboxSettings` components (JSON keys are the component names): `enabled`, `autoAllowBashIfSandboxed`, `excludedCommands`, `allowUnsandboxedCommands`, `network` (`SandboxNetworkConfig`), `ignoreViolations` (`SandboxIgnoreViolations`), `enableWeakerNestedSandbox`, and since 0.2.9 `failIfUnavailable`, `filesystem` (`SandboxFilesystemConfig`), `credentials` (`SandboxCredentialsConfig`), `enableWeakerNetworkIsolation`, `allowAppleEvents`, `ripgrep` (`SandboxRipgrepConfig`). `SandboxSettings.builder()` since 0.2.9; the 7-argument constructor still works
  - `SandboxNetworkConfig`: `allowedDomains`, `deniedDomains`, `allowManagedDomainsOnly`, `allowUnixSockets`, `allowAllUnixSockets`, `allowLocalBinding`, `allowMachLookup`, `httpProxyPort`, `socksProxyPort`, and since 0.2.9 `strictAllowlist` and `tlsTerminate` (`SandboxTlsTerminateConfig(caCertPath, caKeyPath)`). `SandboxNetworkConfig.builder()` since 0.2.9; the 9- and 5-argument constructors still work
  - `SandboxFilesystemConfig` (since 0.2.9): `allowWrite`, `denyWrite`, `denyRead`, `allowRead`, `allowManagedReadPathsOnly`, `disabled`; `denyingRead(paths)` factory
  - `SandboxCredentialsConfig` (since 0.2.9): `files` (`SandboxCredentialFileEntry`), `envVars` (`SandboxCredentialEnvVarEntry`), `allowPlaintextInject`, `awsPairs` (`SandboxAwsPair`), `sigv4` (`SandboxSigv4Config`); `ofFiles(...)` / `ofEnvVars(...)` factories
  - `SandboxCredentialFileEntry`: `path` and `mode` (`SandboxCredentialMode.DENY`/`MASK`) required; mask-only `extract`, `onExtractNoMatch` (`SandboxExtractNoMatch.WARN`/`DENY`/`ERROR`), `decode` (`SandboxCredentialDecode.JWT`), `maskClaims`, `maskDuplicates`, `injectHosts`. `SandboxCredentialEnvVarEntry`: `name` and `mode` required; the same mask-only fields except `maskDuplicates`
  - `SandboxAwsPair`: `accessKeyIdVar` and `secretAccessKeyVar` required, `sessionTokenVar` optional. `SandboxSigv4Config`: `streaming`, `presigned`, `sigv4a`, each `SandboxSigv4Handling.DENY` (default) or `PASSTHROUGH`. `SandboxRipgrepConfig`: `command` required, `args`
  - A required component passed as `null` throws `NullPointerException` naming it when the record is constructed
- `plugins(List<SdkPluginConfig>)` - Local plugin directories, `SdkPluginConfig.local(path)` → `--plugin-dir=<path>`; any other type throws `IllegalArgumentException` at `connect()`, and a null path throws `CLIConnectionException`
- `outputFormat(Map<String, Object>)` - Output format
- `enableFileCheckpointing(boolean)` - Enable file checkpointing for `rewindFiles()`; incompatible with `sessionStore`

## See Also
- [Configuration Options Guide](./feature-configuration-options.md)
