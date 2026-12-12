# Configuration Options

Complete guide to configuring Claude SDK behavior using `ClaudeAgentOptions`.

## Table of Contents
- [Overview](#overview)
- [Builder Pattern](#builder-pattern)
- [Tool Configuration](#tool-configuration)
- [System Prompt](#system-prompt)
- [MCP Servers](#mcp-servers)
- [Permission Settings](#permission-settings)
- [Session Management](#session-management)
- [Limits](#limits)
- [Model Configuration](#model-configuration)
- [Working Directory and CLI](#working-directory-and-cli)
- [Environment Variables](#environment-variables)
- [Callbacks](#callbacks)
- [Hooks](#hooks)
- [Advanced Features](#advanced-features)
- [Complete Examples](#complete-examples)

## Overview

`ClaudeAgentOptions` provides 30+ configuration options to control Claude SDK behavior. It uses an immutable builder pattern for type-safe configuration.

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .maxTurns(10)
    .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
    .build();
```

## Builder Pattern

### Creating Options

```java
// Start with builder
ClaudeAgentOptions.Builder builder = ClaudeAgentOptions.builder();

// Configure
builder.model("claude-sonnet-5")
       .maxTurns(10);

// Build immutable instance
ClaudeAgentOptions options = builder.build();
```

### Default Options

```java
// Use defaults
ClaudeAgentOptions options = ClaudeAgentOptions.defaults();
```

### Modifying Existing Options

```java
// Create from existing
ClaudeAgentOptions modified = options.toBuilder()
    .maxTurns(20)
    .model("claude-opus-4-6")
    .build();
```

## Tool Configuration

### tools()

Specify which tools Claude can use.

```java
// Use all available tools (default)
.tools(null)

// Specify list of tool names
.tools(List.of("Read", "Write", "Bash"))

// Use preset
.tools(new ToolsPreset("code-editing"))
```

**Tool Names**:
- `Read` - Read files
- `Write` - Write/create files
- `Edit` - Edit existing files
- `Bash` - Execute bash commands
- `Grep` - Search file contents
- `Glob` - Find files by pattern
- `Task` - Spawn subagents
- `WebFetch` - Fetch web content
- `WebSearch` - Search the web
- MCP tools: `mcp__<server>__<tool>`

### allowedTools()

Whitelist specific tools.

```java
.allowedTools(List.of(
    "Read",
    "Grep",
    "Glob",
    "mcp__calc__add"
))
```

### disallowedTools()

Blacklist specific tools.

```java
.disallowedTools(List.of(
    "Bash",      // Block shell access
    "Write",     // Block file writing
    "WebFetch"   // Block web access
))
```

**Priority**: `disallowedTools` takes precedence over `allowedTools`.

## System Prompt

### systemPrompt()

Set custom system prompt to guide Claude's behavior.

```java
// String prompt
.systemPrompt("You are a code reviewer. Focus on security and performance.")

// Multi-line prompt
.systemPrompt("""
    You are a helpful coding assistant.
    - Be concise
    - Provide working code examples
    - Explain your reasoning
    """)

// Use Claude Code preset
.systemPrompt(SystemPromptPreset.claudeCode())

// Use Claude Code preset with additional instructions
.systemPrompt(SystemPromptPreset.claudeCode("Always respond in JSON format."))

// Use Claude Code preset with exclude_dynamic_sections for cross-user caching
.systemPrompt(SystemPromptPreset.claudeCode("Custom instructions", true))

// Custom prompt in the form that can also set snapshot (see below)
.systemPrompt(SystemPromptCustom.of("You are a release bot.", false))

// Use prompt from file
.systemPrompt(new SystemPromptFile("/path/to/prompt.md"))
```

| Form | Sent to the CLI as |
|------|--------------------|
| `String` | `--system-prompt=<text>` |
| `SystemPromptCustom` | `--system-prompt=<prompt>`, plus `snapshot` on the `initialize` request |
| `SystemPromptPreset` | `--append-system-prompt=<append>` when `append` is set; `excludeDynamicSections` and `snapshot` on the `initialize` request |
| `SystemPromptFile` | `--system-prompt-file=<path>` |
| not set (`null`) | `--system-prompt=` (no system prompt) |

Since 0.2.9 the prompt is attached to its flag as one argument, so a prompt
that begins with `-` can't be read as a CLI option (see [Transport Layer →
Option values as `--flag=value`](./feature-transport-layer.md#option-values-as---flagvalue-029)).
A `SystemPromptCustom` with a null `prompt`, or a `SystemPromptFile` with a
null `path`, fails `connect()` with `CLIConnectionException` naming the flag.

#### Snapshot

By default, Claude Code builds the system prompt on a session's first request,
records it, and reuses it on every later request, including after you resume
the session. A changed custom prompt, or changed `append` text on the preset,
then has no effect until the session is compacted or you start a new session.
To rebuild the prompt on every request instead, for example while you iterate
on its wording, set `snapshot` to `false`:

```java
.systemPrompt(SystemPromptCustom.of("You are a release bot.", false))
.systemPrompt(SystemPromptPreset.claudeCode("Be concise.").withSnapshot(false))
```

`snapshot` rides on the `initialize` control request as `systemPromptSnapshot`.
It is sent whenever set, including `false`, and omitted when `null`, so the
CLI's default applies: `true`, except in bare mode (`--bare`), where it acts as
`false`. Only the preset and custom forms carry it. Requires Claude Code CLI
2.1.257 or later; before 2.1.265, a session with an `append` or custom prompt
recorded it only when `snapshot` was `true`.

## MCP Servers

### mcpServers()

Configure Model Context Protocol servers for custom tools.

```java
// SDK MCP server (in-process)
McpSdkServerConfig sdkServer = ClaudeSDK.createSdkMcpServer(
    "my-tools",
    new MyTools()
);

.mcpServers(Map.of("tools", sdkServer))

// External stdio server
McpStdioServerConfig externalServer = new McpStdioServerConfig(
    "node",
    List.of("server.js"),
    Map.of("NODE_ENV", "production")
);

.mcpServers(Map.of(
    "sdk", sdkServer,
    "external", externalServer
))

// From file path (passed as-is to --mcp-config; Java does not expand "~")
.mcpServers(Path.of(System.getProperty("user.home"), ".claude", "mcp_servers.json"))

// From an inline JSON string (also passed as-is to --mcp-config)
.mcpServersJson("""
    {"mcpServers": {
        "server1": {"type": "stdio", "command": "node", "args": ["server.js"]}
    }}
    """)
```

A map is serialized as `{"mcpServers": {...}}` before it reaches
`--mcp-config`; a path or JSON string is passed through untouched, so a JSON
string must use that same top-level `mcpServers` key. A map that cannot be
serialized fails `connect()` with `CLIConnectionException` (since 0.2.6; the
flag used to be dropped with a warning). Unset fields of a server config are
left out of the JSON rather than sent as `null`, so
`new McpStdioServerConfig("node")` or `new McpHttpServerConfig(url)` loads as
expected.

## Permission Settings

### permissionMode()

Control how tool permissions are handled.

```java
.permissionMode(PermissionMode.BYPASS_PERMISSIONS)
```

**Modes**:
- `DEFAULT` (the CLI's default) - Standard permission behavior
- `ACCEPT_EDITS` - Auto-accept file edits, ask for others
- `PLAN` - Planning mode; no tools are executed
- `BYPASS_PERMISSIONS` - Skip permission checks entirely
- `DONT_ASK` - Don't ask; deny anything not pre-approved by allow rules
- `AUTO` - A model classifier approves or denies each tool call

### permissionPromptToolName()

Specify tool for permission prompts (advanced, usually set automatically).

```java
.permissionPromptToolName("stdio")
```

## Session Management

### continueConversation()

Continue previous conversation.

```java
.continueConversation(true)  // Continue from last session
.continueConversation(false) // Start fresh (default)
```

Without a `sessionStore`, this sends `--continue` and the CLI continues the
most recent local session for the working directory. With a `sessionStore`,
the store decides instead: the SDK picks the store's most recently modified
session that is not a sidechain and resumes it. When the store has nothing to
continue (no sessions, or only sidechains), a fresh session starts. Since
0.2.9 `--continue` is never sent with a store; before, the CLI still got it
and continued the newest local transcript for the cwd, which could belong to
another store. See [sessionStore()](#sessionstore).

### resume()

Resume specific session by ID.

```java
.resume("session-12345")
```

### sessionId()

Specify a session ID for the new session.

```java
.sessionId("my-custom-session-id")
```

### forkSession()

Fork resumed session into new session (keeps context, new ID).

```java
.resume("session-12345")
.forkSession(true)
```

### sessionStore()

Mirror session transcripts to an external store (S3, Postgres, Redis, custom backend). When set, the SDK adds `--session-mirror` to the CLI invocation and forwards every transcript line to `store.appendAsync(...)`. Resume + `sessionStore` materializes from the store into a temp `CLAUDE_CONFIG_DIR` so the CLI can pick up the conversation locally. See the [Session Store guide](./feature-session-store.md) for the full feature.

```java
import in.vidyalai.claude.sdk.types.session.InMemorySessionStore;

InMemorySessionStore store = new InMemorySessionStore();

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .build();
```

**Validation guards** (rejected with `IllegalArgumentException` before subprocess spawn):
- `continueConversation + sessionStore` requires `store.implementsListSessions()` (unless `resume` is also set). The store, not the CLI, picks the session to continue; see [continueConversation()](#continueconversation).
- `sessionStore + enableFileCheckpointing` is rejected — checkpoints are local-disk only.

**Results wait for the store; control calls don't (since 0.2.7).** Each `ResultMessage`, and every message after it, is held until the store has appended the turn, so you never see a result the store lacks. The reader keeps reading meanwhile, so a control call such as `interrupt()` is answered at once, and the CLI's `canUseTool` and hook requests are served. A turn that starts before the previous result is delivered (streaming-input prompts sent ahead, a background-agent follow-up turn) can therefore have its callback run before you receive its `tool_use`; sending the next prompt after `receiveResponse()` returns is not affected. `close()` waits for the final flush. Each wait is bounded by the batcher's flush timeout, 181 s by default. See the [Session Store guide](./feature-session-store.md#flush-mode-batched-vs-eager).

### sessionStoreFlush()

Controls when transcript-mirror entries are flushed to the configured `sessionStore`. Defaults to `SessionStoreFlushMode.BATCHED` (flush once per turn or on buffer overflow). Use `SessionStoreFlushMode.EAGER` to schedule a background flush after every frame for near-real-time delivery — appends remain serialized in enqueue order, but a slow adapter will not stall the read loop between results (the flush before each `ResultMessage` still waits for it, in both modes). Ignored when `sessionStore` is unset.

```java
import in.vidyalai.claude.sdk.types.session.SessionStoreFlushMode;

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .sessionStoreFlush(SessionStoreFlushMode.EAGER)
    .build();
```

See [Flush Mode (Batched vs Eager)](./feature-session-store.md#flush-mode-batched-vs-eager) for the trade-offs.

### loadTimeoutMs()

Per-call timeout for `store.loadAsync()` and `listSubkeysAsync()` during resume materialization, in milliseconds. Defaults to `60_000`. If an adapter doesn't settle within this window, the query fails with a clear error rather than hanging the iterator.

```java
.loadTimeoutMs(30_000)  // 30 seconds
```

## Limits

### maxTurns()

Maximum conversation turns.

```java
.maxTurns(10)  // Limit to 10 turns
```

`0` counts as unset: like the Python SDK, the SDK omits `--max-turns` for it, so the CLI's default applies.
The same holds for an empty string in `model`, `fallbackModel`,
`permissionPromptToolName`, `resume`, `sessionId` and `settings`, and an empty
`mcpServersJson`: since 0.2.6 the flag is left out rather than sent empty.

**Use cases**:
- Budget control
- Prevent runaway conversations
- Quick queries: `.maxTurns(1)`

### maxBudgetUsd()

Maximum cost in US dollars.

```java
.maxBudgetUsd(1.0)  // Limit to $1.00
```

Stops execution when budget exceeded.

### taskBudget()

API-side task budget in tokens. When set, the model is made aware of its remaining token budget.

```java
.taskBudget(new TaskBudget(100000))  // 100K token budget
```

### maxBufferSize()

Maximum bytes for buffering CLI stdout.

```java
.maxBufferSize(10 * 1024 * 1024)  // 10MB
```

Default: 100MB. Increase for large outputs.

### thinking()

**NEW**: Control extended thinking behavior with fine-grained configuration.

```java
// Adaptive thinking (32K token default)
.thinking(new ThinkingConfigAdaptive())

// Fixed token budget
.thinking(new ThinkingConfigEnabled(10000))

// Disable thinking
.thinking(new ThinkingConfigDisabled())
```

**Types**:
- `ThinkingConfigAdaptive` - Adaptive thinking with 32,000 token default
- `ThinkingConfigEnabled(int budgetTokens)` - Fixed token budget (zero or more; `0` is sent as `--max-thinking-tokens=0`)
- `ThinkingConfigDisabled` - No thinking tokens

**Note**: This option takes precedence over the deprecated `maxThinkingTokens()`.

See [Extended Thinking Configuration](./feature-thinking-config.md) for complete guide.

### effort()

Set thinking depth/intensity level. Two overloads — pass either the raw string
or the type-safe [`EffortLevel`](#effortlevel-enum) enum.

```java
// String overload
.effort("low")     // Minimal thinking, fastest responses
.effort("medium")  // Moderate thinking
.effort("high")    // Deep reasoning (default)
.effort("xhigh")   // Extended depth (Opus 4.7 only; falls back to "high")
.effort("max")     // Maximum reasoning

// Enum overload (recommended for type safety)
.effort(EffortLevel.HIGH)
.effort(EffortLevel.XHIGH)
.effort((EffortLevel) null)  // clear
```

**Valid values**: `"low"`, `"medium"`, `"high"`, `"xhigh"`, `"max"`

`"xhigh"` is Opus 4.7-specific and falls back to `"high"` on other models.

Works in conjunction with `thinking()` to control reasoning depth.

See [Extended Thinking Configuration](./feature-thinking-config.md) for examples.

### EffortLevel enum

Public enum at `in.vidyalai.claude.sdk.types.config.EffortLevel` mirroring
Python's `EffortLevel` type alias. Exposed so downstream SDK wrappers can
reference the type directly.

| Constant | Wire value | Description |
|----------|------------|-------------|
| `EffortLevel.LOW` | `"low"` | Minimal thinking, fastest responses |
| `EffortLevel.MEDIUM` | `"medium"` | Moderate thinking |
| `EffortLevel.HIGH` | `"high"` | Deep reasoning (default) |
| `EffortLevel.XHIGH` | `"xhigh"` | Extended reasoning (Opus 4.7 only; falls back to `HIGH`) |
| `EffortLevel.MAX` | `"max"` | Maximum effort |

Helpers:
- `EffortLevel.getValue()` returns the lowercase wire value (also the `@JsonValue` serializer).
- `EffortLevel.fromValue(String)` parses a wire value back into an enum constant; throws `IllegalArgumentException` for unknown values.

```java
EffortLevel level = EffortLevel.fromValue("xhigh");
String wire = level.getValue(); // "xhigh"
```

### maxThinkingTokens()

**DEPRECATED**: Use `thinking()` instead: adaptive, enabled with a token
budget, or disabled.

Maximum tokens for thinking blocks. On newer models this value is treated as
on/off (0 = disabled, any other value = adaptive).

```java
.maxThinkingTokens(10000)  // Deprecated - use thinking() instead
```

### maxMsgQSize()

Maximum message queue size.

```java
.maxMsgQSize(1000)
```

Default: 1000. When the queue is full, the reader waits until your code takes
a message (back-pressure, like the Python SDK's awaited send), so a slow
consumer slows the CLI down rather than losing output. Before 0.2.6 a message
that found the queue full for 5 seconds was dropped. The end of the stream and
any error are always delivered, even to an iterator created later. Increase
the size for high-throughput scenarios.

It is a soft limit (since 0.2.6). While a control request the SDK sent
(`interrupt()`, `setModel()`, `getMcpStatus()`, ...) waits for its answer, the
reader keeps reading past the limit, because that answer arrives on the same
stdout as the messages. A control call made before anyone drains the queue
therefore no longer times out behind a full queue. Nothing is dropped and the
order is kept. Messages held back for a slow `sessionStore` count toward the
limit, and while any are held the overflow has a hard ceiling of four times
`maxMsgQSize` (since 0.2.7): you cannot drain held messages, so past it the
reader waits even while a control request is pending, and in that extreme case
the control call can time out. With nothing held there is no ceiling. The value must be at least 1: `Builder.maxMsgQSize` rejects a smaller
one with `IllegalArgumentException`.

## Model Configuration

### model()

Set the AI model.

```java
.model("claude-sonnet-5")
```

**Available Models**:
- `claude-opus-4-6` - Most capable, expensive
- `claude-sonnet-4-5` - Balanced (default)
- `claude-haiku-4-5` - Fast, economical

### fallbackModel()

Fallback if primary model unavailable.

```java
.model("claude-opus-4-6")
.fallbackModel("claude-sonnet-4-5")
```

### betas()

Enable beta features.

```java
.betas(List.of(
    SdkBeta.PROMPT_CACHING,
    SdkBeta.EXTENDED_THINKING
))
```

See [Anthropic API Beta Headers](https://docs.anthropic.com/en/api/beta-headers).

## Working Directory and CLI

### cwd()

Set working directory for file operations.

```java
.cwd(Path.of("/path/to/project"))
```

**Important**: Always set for file operations to ensure correct paths.

### cliPath()

Custom path to Claude Code CLI.

```java
.cliPath(Path.of("/custom/path/to/claude"))
```

Default: searches for the CLI. On POSIX that is `PATH`, then a few common
install locations. On Windows only a native `claude.exe` is found, and only in
absolute `PATH` entries, then `~/.local/bin/claude.exe`; see [Transport Layer →
Windows CLI discovery](./feature-transport-layer.md#windows-cli-discovery-order-0121).

**Wrapper scripts (breaking since 0.2.9):** option values reach the CLI as
one `--flag=value` argument, for example `--model=claude-sonnet-5`, where they
used to be two. A wrapper at `cliPath` that parses `--flag value` pairs itself
must accept `--flag=value` too; one that passes `"$@"` through unchanged needs
no change. A few flags keep two arguments, among them `--settings` and
`--mcp-config`; see [Transport Layer → Option values as
`--flag=value`](./feature-transport-layer.md#option-values-as---flagvalue-029).

**Windows:** a `.bat`/`.cmd` path (npm's `claude.cmd` shim) is refused — the OS would run it through `cmd.exe`, which re-parses the command line. Point this at a `claude.exe`, or see `allowUnsafeWindowsBatchCli()` below.

### allowUnsafeWindowsBatchCli()

Waives the Windows batch-script refusal for deployments that cannot migrate to a native `claude.exe`. Default `false`.

```java
.cliPath(Path.of("C:\\Users\\Administrator\\AppData\\Roaming\\npm\\claude.cmd"))
.allowUnsafeWindowsBatchCli(true)
```

This is **not** a plain bypass — a bare waiver would restore the full `cmd.exe` re-parse hole. Enabling it additionally:

1. **Requires `-Djdk.lang.Process.allowAmbiguousCommands=false`** on the JVM. That property defaults to `true`, under which the JDK quotes nothing but whitespace around a batch spawn; `false` makes it quote `" < > & | ^` and reject arguments containing a quote. `connect()` throws `CLIConnectionException` if the flag is missing.
2. **Rejects `& | < > ^ % ! "` and CR/LF in every CLI argument**, throwing `IllegalArgumentException` naming the offending option. `%` and `!` are absent from the JDK's escape set and quoting does not stop `%VAR%` expansion.
3. **Logs a `WARNING`** naming the accepted risk.

The opt-in also lets CLI discovery return npm's `claude.cmd` shim (or a
`claude.bat`) from an absolute `PATH` entry when no `claude.exe` exists, so
`cliPath()` can be left unset. Without it, discovery never returns a shim.

**Residual risk:** cmd.exe still expands `%VAR%` from the environment. Use only where the CLI path and every argument value are administrator-controlled. Ignored on POSIX. See [Transport Layer → batch-CLI opt-in](./feature-transport-layer.md#windows-batch-cli-opt-in-0122).

### settings()

Path to an additional settings JSON file, or an inline JSON string.

```java
.settings("/path/to/settings.json")
.settings("{\"permissions\": {\"allow\": [\"Read\"]}}")
```

Without `sandbox()`, the value is passed as-is to `--settings`. With
`sandbox()` also set, the two are merged into one JSON string: a value that
starts with `{` and ends with `}` is parsed as JSON, anything else is read as a
file path. A relative path is resolved against `cwd()` when it is set, as the
CLI resolves it, and a UTF-8 byte-order mark is stripped. The sandbox option is
then merged into the settings' `sandbox` block key by key (since 0.2.9; it used
to replace the block): see [Merging with settings](#merging-with-settings).
These load into the CLI's "flag settings" layer, the highest priority among
user-controlled settings.

Unlike most options, `--settings` and its value stay two arguments, because
Claude Code 2.0.69 and earlier ignore `--settings=<value>`. A path that begins
with `-` is sent as `./<path>` (since 0.2.9), the same file, so the CLI can't
read it as an option.

With `sandbox()` set and `settings` left null, an `extraArgs` entry
`"settings"` is used in its place, and it is never sent as a second
`--settings` flag, which would replace the merged value (since 0.2.9). See
[extraArgs()](#extraargs).

When the settings can't be merged, `connect()` fails with
`CLIConnectionException("Failed to load settings: ...")` rather than launching
the CLI with only the sandbox settings, which would silently drop your
permission rules and hooks. That covers a missing or unreadable file, a
directory, invalid JSON (inline or in a file), JSON that is not an object, and
content after the object. The message gives the line and column of a JSON
error but never quotes the settings text, which can hold secrets:

| Problem | Message |
|---------|---------|
| Invalid JSON, or content after the object | `Failed to load settings: not valid JSON (line L, column C)` |
| File can't be read | `Failed to load settings: cannot read <path> (<exception class>)` |
| Can't be read as a file and contains `{` (likely malformed inline JSON) | `Failed to load settings: not valid JSON and not a readable file (<exception class>)` |
| File holds JSON that is not an object | `Failed to load settings: <path> must contain a JSON object, got <type>` |

### addDirs()

Additional directories to add to context.

```java
.addDirs(List.of(
    Path.of("/path/to/lib"),
    Path.of("/path/to/docs")
))
```

## Environment Variables

### env()

Set environment variables for CLI process.

```java
.env(Map.of(
    "API_KEY", "secret-key",
    "DEBUG", "true",
    "NODE_ENV", "production"
))
```

The map is merged over the parent process's environment: entries here override
inherited values. `CLAUDECODE` is dropped from the inherited set, and
`CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP` is always dropped, since one inherited
from an outer SDK session names that session's app. The transport also sets:

| Variable | When | Overridable here |
|----------|------|------------------|
| `CLAUDE_CODE_ENTRYPOINT=sdk-java` | always | yes |
| `CLAUDE_AGENT_SDK_VERSION` | always | no |
| `CLAUDE_AGENT_SDK_CLIENT_APP` | `clientApp(...)` is set (see [clientApp()](#clientapp)) | no: `clientApp()` wins |
| `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` | unless this map or the inherited environment already names it (in any letter case) | yes |
| `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true` | `enableFileCheckpointing(true)` | — |
| `PWD` | `cwd(...)` is set | — |
| `TRACEPARENT` / `TRACESTATE` | an OpenTelemetry span is active (see [Trace Context](./feature-trace-context.md)) | yes |

Two variables here tune how long a one-shot query keeps stdin open for hooks
and SDK MCP calls (see [Architecture → Stdin Lifecycle](./architecture.md#stdin-lifecycle-and-the-end-of-a-run)):
`CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` bounds the wait between turns (default
`600000`, `0` for no limit), and `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1` opts
you in to the CLI's `session_state_changed` frames.

### clientApp()

Your app or library identifier, sent on requests to the API.

```java
.clientApp("my-app/1.0.0")
```

Sets `CLAUDE_AGENT_SDK_CLIENT_APP` for the CLI subprocess. It wins over a value
for that variable in `env()` or the inherited environment. Pass `""` to send no
identifier; `null` (the default) leaves the environment as it is. The value
must be valid in an HTTP header: a character above U+00FF stops every request.

Unlike the Python SDK, this SDK never derives a default identifier. Python
derives one only for the CLI bundled in its wheel, and this SDK ships no
bundled CLI.

### extraArgs()

Pass arbitrary CLI flags.

```java
.extraArgs(Map.of(
    "replay-user-messages", "",   // flag with no value: --replay-user-messages
    "debug", "api"                // flag with a value: --debug api
))
```

Keys are flag names **without** the leading `--`; the transport adds it. A
`null` or blank value emits a bare flag. A value starting with `-` is sent in
the `--flag=value` form so it cannot be parsed as a separate flag; any other
value is sent as two tokens. That differs from the SDK's own options, which
are all sent as `--flag=value` since 0.2.9: an extra arg may name a flag the
CLI declares without a value, and the CLI rejects `--flag=value` for those.

With [`sandbox()`](#sandbox) set, a `"settings"` entry is not sent as a flag
(since 0.2.9). Claude Code reads only the last `--settings` flag, so it used to
replace the merged settings and sandbox. When `settings()` is null, the
entry's value is merged with the sandbox in its place; when `settings()` is
set, the entry is ignored.

Since 0.2.6 the map may hold `null` values (the Python SDK's spelling of a bare
flag), and the flags are passed in the map's iteration order. `Map.of` holds
no nulls and has no defined order, so use a `LinkedHashMap` when either
matters:

```java
Map<String, String> flags = new LinkedHashMap<>();
flags.put("replay-user-messages", null);   // --replay-user-messages
flags.put("debug", "api");                  // --debug api, always after it
.extraArgs(flags)
```

## Callbacks

### canUseTool()

Custom permission callback for tools. Mutually exclusive with
`permissionPromptToolName`.

```java
.canUseTool((toolName, input, context) -> {
    // Check permission
    if (isAllowed(toolName)) {
        return CompletableFuture.completedFuture(
            new PermissionResultAllow()
        );
    } else {
        return CompletableFuture.completedFuture(
            new PermissionResultDeny("Tool not allowed")
        );
    }
})
```

**Signature** (`ClaudeAgentOptions.CanUseTool`):
```java
CompletableFuture<PermissionResult> apply(String toolName, Map<String, Object> input,
        ToolPermissionContext context);
```

### askWhenAutoModeCannotCheck()

Ask `canUseTool` about tool calls that auto mode cannot check (since 0.2.9).

```java
.permissionMode(PermissionMode.AUTO)
.canUseTool(askAPerson)
.askWhenAutoModeCannotCheck(true)
```

Where auto mode's safety check isn't available, such as behind a gateway that
drops it, the CLI refuses the calls that need it. With this option on, it
sends them to `canUseTool` instead, with
`ToolPermissionContext.autoModeUnchecked()` set to `true`. Show such a call to
a person: `decisionReason()` has the sentence to show, and since it can be the
tool's own reason for asking, also say that nothing checked the call. An allow
covers that call only, so the CLI drops any `updatedPermissions` returned with
it. See [Permissions → Auto mode calls that cannot be checked](./feature-permissions.md#auto-mode-calls-that-cannot-be-checked).

- Turn it on only if a person answers `canUseTool`: a callback that allows
  everything would run those calls with no check.
- Calls stay refused when the check fails or times out, and under auto mode
  deny rules.
- Has no effect without `canUseTool`.
- Sent on the `initialize` control request (no CLI flag), and only when
  `true`. Requires Claude Code 2.1.339 or later; older versions ignore the
  field and keep refusing the calls.

Matches the TypeScript SDK's `askWhenAutoModeCannotCheck` and the Python SDK's
`ask_when_auto_mode_cannot_check`.

### stderrCallback()

Receive stderr output from CLI. Invoked once per stderr line as the CLI emits
it. Stderr is piped only when this callback is set. Without one, the CLI
inherits the JVM's stderr since 0.2.6, as in the Python SDK, so its output
appears on your process's stderr. (It used to be piped and never read, which
could block the CLI once it had written more than a pipe buffer.)

Lines are framed as the Python SDK frames them: split on `\n` only (a bare
`\r`, as a progress line uses, stays in the line), trailing whitespace
stripped, and blank lines skipped. A line longer than `maxBufferSize` is passed
on in pieces, and a last line without a newline is still delivered.

```java
.stderrCallback(line -> {
    System.err.println("CLI stderr: " + line);
})
```

**Exception isolation:** if your callback throws, the exception is caught,
logged at `FINE` (`java.util.logging`), and stderr reading continues. A buggy
callback can no longer silently terminate the read loop and drop every
subsequent stderr line for the rest of the session.

## Hooks

### hooks()

Register hook callbacks for lifecycle events.

```java
HookMatcher.HookCallback beforeRead = (input, context) -> {
    System.out.println("About to read file");
    return CompletableFuture.completedFuture(HookOutput.empty());
};

.hooks(Map.of(
    HookEvent.PRE_TOOL_USE, List.of(new HookMatcher("Read", List.of(beforeRead)))
))
```

A callback receives the typed `HookInput` and a `HookContext`, and returns a
`CompletableFuture<HookOutput>`. See [Hooks](./feature-hooks.md) for the
inputs, outputs and hook-specific outputs.

A matcher can also set a timeout and an `onFailure` policy. With
`HookOnFailure.BLOCK`, a callback that fails blocks the action instead of
letting it run:

```java
new HookMatcher("Bash", List.of(guard), null, HookOnFailure.BLOCK)
```

See [Hooks → Failure policy](./feature-hooks.md#failure-policy-onfailure).

**Available Events**:
- `PRE_TOOL_USE` - Before tool execution
- `POST_TOOL_USE` - After tool success
- `POST_TOOL_USE_FAILURE` - After tool failure
- `USER_PROMPT_SUBMIT` - User submits message
- `STOP` - Session stops
- `SUBAGENT_START` - Subagent starts
- `SUBAGENT_STOP` - Subagent stops
- `PRE_COMPACT` - Before message compaction
- `NOTIFICATION` - Notification events
- `PERMISSION_REQUEST` - Permission requested

## Advanced Features

### user()

**Deprecated, and not supported by the Java SDK.** The Python SDK runs the CLI
subprocess as this OS user; Java's `ProcessBuilder` cannot switch users. Up to
0.2.5 the option was accepted and silently ignored, so the CLI ran as the JVM's
user. Since 0.2.6, `connect()` (and `ClaudeSDK.query(...)`) fails with
`CLIConnectionException` when it is set. Remove it from your options. To run
the CLI as another user, point [`cliPath()`](#clipath) at a wrapper script that
switches users (for example one that runs `sudo -u <user> claude "$@"`).

### includePartialMessages()

Enable partial message streaming.

```java
.includePartialMessages(true)
```

Receive `StreamEvent` messages with deltas as content is generated, one per API
stream event.

### verbatimPrompts()

Deliver every prompt to Claude as written.

```java
.verbatimPrompts(true)
```

Claude Code normally expands an `@/absolute/path` in prompt text into the
contents of that file, outside the working directory and without a tool call,
and dispatches a leading `/command` as a slash command. That suits text a user
typed; it does not suit text your application assembled from somewhere else
(earlier turns, tool results, third-party content). With this option on, every
user message the SDK writes is marked `client_composed: true`, and Claude Code
delivers it exactly as given. That covers `ClaudeSDK.query` string and streamed
prompts, and `ClaudeSDKClient.connect(String)`, `query(String)` and
`query(Iterator)`.

- The stamp goes on a copy; your message maps are never modified.
- While the option is on it overwrites any `client_composed` value on a
  streamed message. For per-turn control, leave it off and put
  `"client_composed": true` on individual streamed messages; the SDK passes
  that through untouched.
- On current Claude Code versions a verbatim turn also skips the turn-start
  attachment pass: `@server:resource` MCP mentions are not expanded, and the
  prompt is sent without the context normally attached alongside it (nested
  `CLAUDE.md` and rules files, skill and tool listings, other per-turn
  reminders). Most of that context arrives after the turn's first tool call
  instead.
- Requires Claude Code 2.1.248 or later. Older versions ignore the field, and
  the transport logs a `WARNING` at connect time when it detects one.

See `examples/VerbatimPromptsExample.java`.

### forwardSubagentText()

Forward a subagent's text and thinking blocks into the message stream.

```java
.forwardSubagentText(true)
```

By default only a subagent's `tool_use` / `tool_result` blocks reach the parent
stream, as `AssistantMessage` / `UserMessage` objects whose `parentToolUseId`
is the id of the Agent `tool_use` block that spawned the subagent — enough for
a progress heartbeat, not enough to render what the subagent said. With this
enabled, its text and thinking blocks arrive the same way.

Sent to the CLI on the `initialize` control request rather than as a flag, and
only when enabled; older CLIs ignore it. See
[Agents → Observing a subagent's output](./feature-agents.md#observing-a-subagents-output).

### waitForBackgroundAgents()

Make `ClaudeSDKClient.receiveResponse()` wait for background sub-agents
(since 0.2.9).

```java
.waitForBackgroundAgents(true)
```

By default `receiveResponse()` stops at the first `ResultMessage`. A sub-agent
Claude started in the background can still be running then. When it finishes,
Claude runs a turn of its own to handle the result, and that turn's messages
wait for the next read. If the app calls `disconnect()` while the sub-agent is
still running, the sub-agent is stopped and its work is lost.

With this option on, `receiveResponse()` keeps yielding messages, including
those later turns' `ResultMessage` objects, until Claude reports that it is
idle. The response can then hold several `ResultMessage` objects and can end
on another message.

- The wait ends early if you send another prompt after the answer to yours
  has arrived.
- It has no time limit while a background sub-agent or workflow that the SDK
  saw start is still running. Anything else that keeps Claude busy between
  turns ends the wait once `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` passes with
  no new turn starting: milliseconds, read from `env()` and then the process
  environment, 10 minutes by default, `0` for no limit. That clock stops while
  Claude waits for your `canUseTool` callback to answer a permission request.
- It does not wait for a background shell command (`Bash` with
  `run_in_background`): Claude Code does not count one as keeping it busy.
- Needs Claude Code 2.1.284 or later, and has no effect if
  `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` or
  `CLAUDE_CODE_SDK_READS_SESSION_STATE=0` is set; `receiveResponse()` then
  stops at the first result as before.
- To match results to prompts, every prompt is sent with a `uuid` (a non-empty
  string `uuid` you set on a streamed message is kept).
- `ClaudeSDK.query()` ignores it. The option is read when the session starts.

Mirrors the Python SDK's `wait_for_background_agents`. See [Interactive
Conversations → Waiting for background sub-agents](./feature-interactive-conversations.md#waiting-for-background-sub-agents).

### agents()

Define custom agent configurations.

```java
.agents(Map.of(
    "my-agent", new AgentDefinition(
        "Custom agent",
        "claude-sonnet-4-5",
        List.of("Read", "Write"),
        "You are a specialized agent"
    )
))
```

### settingSources()

Control which settings files to load.

```java
.settingSources(List.of(
    SettingSource.USER,     // ~/.claude/
    SettingSource.PROJECT,  // .claude/ in project
    SettingSource.LOCAL     // .claude.local/
))
```

**Empty list disables all sources.** Pass `List.of()` to send `--setting-sources=` (empty) to the CLI, which suppresses every filesystem settings source. When the option is **omitted entirely** (the default), no `--setting-sources` flag is added and the CLI applies its own defaults, which load every source.

Use `List.of()` to isolate a session from filesystem settings, for example when `cwd` may be untrusted: project settings can run hooks. Include `SettingSource.PROJECT` to load `CLAUDE.md` files.

### skills() / skillsAll()

Top-level skills allowlist for the main session. The SDK auto-injects matching `Skill(name)` entries into `allowedTools` and defaults `settingSources` to user/project so the CLI discovers installed skills without extra wiring. The list is also propagated via the initialize control request so a supporting CLI can filter which skills are loaded into the system prompt (older CLIs ignore the field).

```java
// Enable every discovered skill
.skillsAll()

// Enable only the listed skills
.skills(List.of("commit", "review"))

// Suppress every skill from the listing
.skills(List.of())
```

Three modes:

| Builder call | `allowedTools` injection | `settingSources` default | Initialize wire field |
|---|---|---|---|
| _omitted_ (null) | none | none | omitted |
| `.skillsAll()` | adds bare `Skill` | `[user, project]` | omitted |
| `.skills(List.of("a", "b"))` | adds `Skill(a)`, `Skill(b)` | `[user, project]` | `["a", "b"]` |
| `.skills(List.of())` | none | `[user, project]` | `[]` |

Behavior details:
- **Idempotent injection** — if `allowedTools` already contains `Skill` or `Skill(name)`, the SDK does not duplicate it.
- **Non-mutating** — applying skills defaults builds a new list; the original `ClaudeAgentOptions` is never modified.
- **Explicit `settingSources` wins** — if you set `.settingSources(...)` alongside `.skills(...)`, your value is preserved.
- **Names are validated** (0.1.22) — each listed name must be the skill's SKILL.md `name` / directory name, or `plugin:skill`. Rule delimiters (parentheses, commas), control characters, wildcards (`"*"`, `"pdf:*"`), a leading `/`, and surrounding whitespace throw `IllegalArgumentException` at `connect()`. **Breaking:** `skills(List.of("*"))` and `skills(List.of("plugin:*"))` previously built a wildcard rule and now throw — use `.skillsAll()`. See [Skills → Name Validation](./feature-skills.md#name-validation-0122).
- **Context filter, not a sandbox** — unlisted skills are hidden from the model's listing and cannot be invoked via the `Skill` tool, but their files remain on disk; a session with `Read`/`Bash` can still access `.claude/skills/**` directly.

### sandbox()

Configure the sandbox Claude Code runs Bash commands in.

When enabled, Bash commands run in a sandbox that limits what they can read,
write and reach; the `filesystem`, `network` and `credentials` components set
those limits. These apply to sandboxed commands only. Claude Code's own tools,
such as `Read`, `Edit` and `WebFetch`, follow permission rules instead, and
`Read` and `Edit` rules also add to the sandbox's filesystem lists. Setting a
sandbox also changes how `settings()` is passed; see
[Merging with settings](#merging-with-settings).

```java
// Minimal: just enable sandboxing.
.sandbox(new SandboxSettings(true))
```

Every component is optional: `null` leaves it unset, and it is left out of the
JSON. With many components, `SandboxSettings.builder()` and
`SandboxNetworkConfig.builder()` (since 0.2.9) read better than the positional
constructors:

```java
SandboxSettings sandbox = SandboxSettings.builder()
    .enabled(true)
    .autoAllowBashIfSandboxed(true)
    .excludedCommands(List.of("git"))
    .failIfUnavailable(true)
    .network(SandboxNetworkConfig.builder()
        .allowedDomains(List.of("api.example.com", "*.npmjs.org"))
        .deniedDomains(List.of("malicious.example.com"))
        .allowUnixSockets(List.of("/var/run/docker.sock"))
        .allowLocalBinding(true)
        .build())
    .filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.ssh")))
    .credentials(SandboxCredentialsConfig.ofEnvVars(List.of(
        new SandboxCredentialEnvVarEntry("GITHUB_TOKEN", SandboxCredentialMode.MASK))))
    .build();

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sandbox(sandbox)
    .build();
```

The positional constructors from before 0.2.9 still work and leave the new
components `null`: `SandboxSettings`'s 7-argument constructor (up to
`enableWeakerNestedSandbox`), and `SandboxNetworkConfig`'s 9-argument (up to
`socksProxyPort`) and 5-argument
`(allowUnixSockets, allowAllUnixSockets, allowLocalBinding, httpProxyPort, socksProxyPort)`
constructors. All the types below are in `in.vidyalai.claude.sdk.types.config`,
and every JSON key is the component's name.

#### SandboxSettings

| Component | Type | Description |
|-----------|------|-------------|
| `enabled` | `Boolean` | Enable Bash sandboxing (macOS and Linux only). Default `false` |
| `autoAllowBashIfSandboxed` | `Boolean` | Auto-approve Bash commands when sandboxed. Default `true` |
| `excludedCommands` | `List<String>` | Commands that run outside the sandbox, e.g. `git`, `docker` |
| `allowUnsandboxedCommands` | `Boolean` | Allow commands to bypass the sandbox via `dangerouslyDisableSandbox`. When `false`, every command runs sandboxed (or is in `excludedCommands`). Default `true` |
| `network` | `SandboxNetworkConfig` | Network access for sandboxed commands |
| `ignoreViolations` | `SandboxIgnoreViolations` | Violations to leave unreported (see below) |
| `enableWeakerNestedSandbox` | `Boolean` | Weaker sandbox for unprivileged Docker environments (Linux only). Reduces security. Default `false` |
| `failIfUnavailable` | `Boolean` | Exit with an error at startup when `enabled` is `true` but the sandbox cannot start. When `false`, commands run unsandboxed with a warning instead. Default `false`. Since 0.2.9 |
| `filesystem` | `SandboxFilesystemConfig` | Filesystem access for sandboxed commands. Since 0.2.9 |
| `credentials` | `SandboxCredentialsConfig` | Credential files and environment variables to hide from sandboxed commands. Since 0.2.9 |
| `enableWeakerNetworkIsolation` | `Boolean` | macOS only: allow access to the `trustd` service, which some tools need to check TLS certificates through a custom proxy. Reduces security. Default `false`. Since 0.2.9 |
| `allowAppleEvents` | `Boolean` | macOS only: allow sandboxed commands to send Apple Events, which lets them launch other applications outside the sandbox. Default `false`. Since 0.2.9 |
| `ripgrep` | `SandboxRipgrepConfig` | A custom ripgrep command. Since 0.2.9 |

`ignoreViolations` takes a `SandboxIgnoreViolations`: a map from a command
pattern (`"*"` for every command) to substrings of the violation text. A
violation is left unreported when the command's text contains the pattern and
the violation's text contains one of the strings. Both checks are plain
substring matches, not globs, and the setting changes which violations are
reported, not what the sandbox blocks. It serializes as the bare map:

```java
SandboxIgnoreViolations.forAllCommands(List.of("/etc/hosts"))   // {"*": ["/etc/hosts"]}

SandboxIgnoreViolations.of(Map.of(
    SandboxIgnoreViolations.ALL_COMMANDS, List.of("/etc/hosts"),
    "npm test", List.of("registry.npmjs.org")))
```

The deprecated `(file, network)` constructor from before 0.2.4 puts both lists
under `"*"`.

#### SandboxNetworkConfig

| Component | Type | Description |
|-----------|------|-------------|
| `allowedDomains` | `List<String>` | Domains sandboxed processes can reach |
| `deniedDomains` | `List<String>` | Domains that are always blocked, even if matched by `allowedDomains` |
| `allowManagedDomainsOnly` | `Boolean` | When `true` in managed settings, only managed-settings `allowedDomains` are respected |
| `allowUnixSockets` | `List<String>` | Unix socket paths accessible in the sandbox (e.g. SSH agents) |
| `allowAllUnixSockets` | `Boolean` | Allow all Unix sockets (less secure) |
| `allowLocalBinding` | `Boolean` | Allow binding to localhost ports (macOS only) |
| `allowMachLookup` | `List<String>` | macOS only: XPC/Mach service names to allow; supports a trailing wildcard |
| `httpProxyPort` | `Integer` | HTTP proxy port, if you bring your own proxy |
| `socksProxyPort` | `Integer` | SOCKS5 proxy port, if you bring your own proxy |
| `strictAllowlist` | `Boolean` | When `true`, hosts not in `allowedDomains` are denied instead of prompting. Applies to sandboxed commands only. Since 0.2.9 |
| `tlsTerminate` | `SandboxTlsTerminateConfig` | Experimental. Lets the sandbox's proxy see HTTPS request bodies, using the given CA certificate and key. Since 0.2.9 |

`SandboxTlsTerminateConfig(caCertPath, caKeyPath)` holds the paths to the CA
certificate and its private key. `new SandboxTlsTerminateConfig()` leaves both
out, so the sandbox generates a certificate for the session.

#### SandboxFilesystemConfig (since 0.2.9)

| Component | Type | Description |
|-----------|------|-------------|
| `allowWrite` | `List<String>` | Extra paths sandboxed commands may write. Combined with paths from `Edit` allow rules |
| `denyWrite` | `List<String>` | Paths sandboxed commands may not write. Combined with paths from `Edit` deny rules |
| `denyRead` | `List<String>` | Paths sandboxed commands may not read. Combined with paths from `Read` deny rules |
| `allowRead` | `List<String>` | Paths inside `denyRead` that may be read again |
| `allowManagedReadPathsOnly` | `Boolean` | When `true` in managed settings, only managed-settings `allowRead` paths are used |
| `disabled` | `Boolean` | macOS and Linux only: turn off filesystem isolation while keeping network isolation. This also drops `denyRead`, `credentials.files` deny entries, and mask entries that Claude Code denies because it can't mask them. Default `false` |

`SandboxFilesystemConfig.denyingRead(paths)` creates one that only sets
`denyRead`.

#### SandboxCredentialsConfig (since 0.2.9)

| Component | Type | Description |
|-----------|------|-------------|
| `files` | `List<SandboxCredentialFileEntry>` | Credential files or directories to protect |
| `envVars` | `List<SandboxCredentialEnvVarEntry>` | Environment variables to protect |
| `allowPlaintextInject` | `Boolean` | Allow the real value to be sent over plain HTTP. Default `false` |
| `awsPairs` | `List<SandboxAwsPair>` | Masked variables that form one AWS credential, for variable names other than the standard AWS ones |
| `sigv4` | `SandboxSigv4Config` | How to handle AWS requests the proxy cannot re-sign |

`SandboxCredentialsConfig.ofFiles(files)` and `ofEnvVars(envVars)` create one
that sets only that list.

A credential entry is protected in one of two `SandboxCredentialMode`s:
`DENY` (`"deny"`) blocks reads of the file, or unsets the variable; `MASK`
(`"mask"`) shows sandboxed commands a placeholder that the proxy swaps for the
real value on the way out. On macOS and Windows, mask works like deny for
files.

`SandboxCredentialFileEntry` (`path` and `mode` are required; the
`(path, mode)` constructor sets only those):

| Component | Type | Description |
|-----------|------|-------------|
| `path` | `String` | Path to the file or directory. Required |
| `mode` | `SandboxCredentialMode` | `DENY` or `MASK`. Required |
| `extract` | `String` | Regex whose first group marks each value to mask, instead of masking the whole file. Mask only |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | When nothing matches: `WARN` (default) leaves the file readable as it is, `DENY` blocks reading it, `ERROR` stops at sandbox setup. Mask only |
| `decode` | `SandboxCredentialDecode` | `JWT` to mask JSON Web Tokens. Mask only |
| `maskClaims` | `List<String>` | Token claims to mask instead of the whole token. Requires `decode`. Mask only |
| `maskDuplicates` | `Boolean` | Also mask copies of each value found elsewhere in the file. Mask only |
| `injectHosts` | `List<String>` | Hosts the real value is sent to. Mask only |

`SandboxCredentialEnvVarEntry` (`name` and `mode` are required; the
`(name, mode)` constructor sets only those):

| Component | Type | Description |
|-----------|------|-------------|
| `name` | `String` | Variable name. Required |
| `mode` | `SandboxCredentialMode` | `DENY` unsets the variable; `MASK` shows a placeholder. Required |
| `extract` | `String` | Regex whose first group marks each value to mask, instead of masking the whole value. Mask only |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | When nothing matches: `WARN` (default) leaves the variable unmasked, `DENY` unsets it, `ERROR` stops at sandbox setup. With `decode`, only `WARN` is accepted. Mask only |
| `decode` | `SandboxCredentialDecode` | `JWT` to mask a JSON Web Token. Cannot be combined with `extract`. Mask only |
| `maskClaims` | `List<String>` | Token claims to mask instead of the whole token. Requires `decode`. Mask only |
| `injectHosts` | `List<String>` | Hosts the real value is sent to. Mask only |

`SandboxAwsPair(accessKeyIdVar, secretAccessKeyVar, sessionTokenVar)` names
the masked variables holding the access key ID and the secret access key (both
required) and, optionally, the session token; the two-argument constructor
leaves out the session token.

`SandboxSigv4Config(streaming, presigned, sigv4a)` sets how the proxy handles
an AWS request it cannot re-sign, per kind: streaming uploads with per-chunk
signatures, presigned URLs, and SigV4A asymmetric signatures. Each is a
`SandboxSigv4Handling`: `DENY` (`"deny"`, the default) refuses the request,
`PASSTHROUGH` (`"passthrough"`) forwards it without re-signing.

```java
SandboxCredentialsConfig credentials = new SandboxCredentialsConfig(
    List.of(new SandboxCredentialFileEntry("~/.aws/credentials", SandboxCredentialMode.DENY)),
    List.of(new SandboxCredentialEnvVarEntry("GITHUB_TOKEN", SandboxCredentialMode.MASK)),
    /* allowPlaintextInject */ null,
    List.of(new SandboxAwsPair("MY_AWS_KEY_ID", "MY_AWS_SECRET")),
    new SandboxSigv4Config(SandboxSigv4Handling.PASSTHROUGH, null, null));
```

#### SandboxRipgrepConfig (since 0.2.9)

`SandboxRipgrepConfig(command, args)`: the ripgrep executable to run
(required) and the arguments to pass to it. `new SandboxRipgrepConfig(command)`
passes none.

#### Enums

Each enum's `getValue()` returns the wire value (it is also the JSON
serializer), and `fromValue(String)` parses one, throwing
`IllegalArgumentException` for an unknown value.

| Enum | Constants (wire value) |
|------|------------------------|
| `SandboxCredentialMode` | `DENY` (`"deny"`), `MASK` (`"mask"`) |
| `SandboxExtractNoMatch` | `WARN` (`"warn"`), `DENY` (`"deny"`), `ERROR` (`"error"`) |
| `SandboxCredentialDecode` | `JWT` (`"jwt"`) |
| `SandboxSigv4Handling` | `DENY` (`"deny"`), `PASSTHROUGH` (`"passthrough"`) |

A required component that is `null` (`path`, `name` or `mode` of a credential
entry, either variable of a `SandboxAwsPair`, a `SandboxRipgrepConfig`'s
`command`) throws `NullPointerException` naming it when the record is
constructed.

#### Merging with settings

The sandbox reaches the CLI inside the `--settings` JSON, as its `sandbox`
key. When [`settings()`](#settings) also has a `sandbox` block, the option is
merged over it key by key (since 0.2.9; before, the option replaced the whole
block, so keys only `settings` set, such as `filesystem.denyRead` or
`credentials`, were dropped silently):

1. The option is turned into JSON with every `null` left out, so a component
   you leave `null` never overrides `settings`.
2. A key the option sets replaces the value from `settings`; a key it leaves
   out keeps the value from `settings`. Nested objects (`network`,
   `filesystem`, `credentials`, `ignoreViolations`, ...) are merged the same
   way, key by key.
3. Two nested objects are replaced whole instead: `ripgrep` and
   `network.tlsTerminate`. Each describes one command or one certificate and
   key pair, so mixing halves from two places would pair one side's command or
   certificate with the other side's arguments or key.
4. Five lists are combined instead of replaced: `filesystem.denyRead`,
   `filesystem.denyWrite`, `network.deniedDomains`, `credentials.files` and
   `credentials.envVars`. The entries from `settings` come first, then the
   option's, with repeated strings dropped (credential objects are all kept).
   Every other list the option sets, such as `network.allowedDomains`,
   `excludedCommands` or an `ignoreViolations` entry's list, replaces the one
   from `settings`, since combining it would allow, exempt or hide more than
   the option chose.
5. Two values from `settings` are dropped when they would undo the option:
   - `filesystem.disabled: true`, when the option sets `filesystem` or any
     `credentials.files` entry but not `filesystem.disabled`. Claude Code would
     otherwise turn off filesystem isolation and its denies.
   - `network.httpProxyPort` and `network.socksProxyPort`, each when the
     option sets `network.allowedDomains` (even an empty list), a non-empty
     `network.deniedDomains` or `network.strictAllowlist(true)`, but not that
     port. Traffic to the settings' own proxy would otherwise skip those lists.

A `sandbox` value in `settings` that is not a JSON object counts as empty. The
other keys of `settings` (`permissions`, `hooks`, ...) pass through unchanged.

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .settings("""
        {"permissions": {"allow": ["Read"]},
         "sandbox": {"filesystem": {"denyRead": ["~/.aws"], "disabled": true},
                     "network": {"allowedDomains": ["a.example.com"], "httpProxyPort": 8080}}}
        """)
    .sandbox(SandboxSettings.builder()
        .enabled(true)
        .network(SandboxNetworkConfig.builder()
            .allowedDomains(List.of("b.example.com"))
            .build())
        .filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.ssh")))
        .build())
    .build();

// --settings {"permissions":{"allow":["Read"]},
//             "sandbox":{"filesystem":{"denyRead":["~/.aws","~/.ssh"]},
//                        "network":{"allowedDomains":["b.example.com"]},
//                        "enabled":true}}
```

With `sandbox` set and `settings` null, an `extraArgs` entry `"settings"`
supplies the settings to merge with (a blank value counts as none), and it is
never sent as a second `--settings` flag, which used to replace the merged
value. When `settings` is set, that entry is ignored.

### plugins()

Load Claude Code plugins from local directories.

```java
.plugins(List.of(
    ClaudeAgentOptions.SdkPluginConfig.local("/path/to/my-plugin")
))
```

Each `local` plugin becomes `--plugin-dir=<path>`; a null path makes `connect()` throw `CLIConnectionException` (since 0.2.9). Any other `type` makes `connect()` throw `IllegalArgumentException` (since 0.2.6; it used to be skipped). See [Plugin System](./feature-plugin-system.md).

### outputFormat()

Structured output format (Messages API style).

```java
.outputFormat(Map.of(
    "type", "json_schema",
    "schema", Map.of(
        "type", "object",
        "properties", Map.of(
            "name", Map.of("type", "string"),
            "age", Map.of("type", "integer")
        ),
        "required", List.of("name")
    )
))
```

The schema is sent as `--json-schema=<json>`. One that cannot be serialized fails
`connect()` with `CLIConnectionException` rather than being dropped.

### enableFileCheckpointing()

Enable file checkpointing for rewinding.

```java
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))  // so UserMessage carries a uuid
```

Sets `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true` on the CLI process and
allows `ClaudeSDKClient.rewindFiles(userMessageId)`. Replaying user messages is
what gives you the `uuid` to rewind to. Cannot be combined with `sessionStore()`.

## Complete Examples

### Example 1: Read-Only Code Analysis

```java
var options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .cwd(Path.of("/path/to/codebase"))
    .allowedTools(List.of("Read", "Grep", "Glob"))
    .disallowedTools(List.of("Write", "Edit", "Bash"))
    .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
    .maxTurns(10)
    .maxBudgetUsd(0.50)
    .systemPrompt("You are a code analyzer. Only read and analyze code.")
    .build();
```

### Example 2: Interactive Development

```java
var calcServer = ClaudeSDK.createSdkMcpServer("calc", new Calculator());

var options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .cwd(Path.of("/project"))
    .allowedTools(List.of(
        "Read", "Write", "Edit", "Grep", "Glob",
        "mcp__calc__add", "mcp__calc__multiply"
    ))
    .mcpServers(Map.of("calc", calcServer))
    .permissionMode(PermissionMode.ACCEPT_EDITS)
    .maxTurns(50)
    .enableFileCheckpointing(true)
    .systemPrompt("""
        You are a development assistant.
        - Write clean, tested code
        - Follow project conventions
        - Ask before major changes
        """)
    .build();
```

### Example 3: Budget-Conscious Batch Processing

```java
var options = ClaudeAgentOptions.builder()
    .model("claude-haiku-4-5")  // Cheapest model
    .maxTurns(1)                // Single turn only
    .maxBudgetUsd(0.10)         // 10 cent limit
    .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
    .systemPrompt("Be extremely concise.")
    .build();

for (String item : batchItems) {
    String result = ClaudeSDK.queryForText(item, options);
    processResult(result);
}
```

### Example 4: Custom Tools with Hooks

```java
var tools = new MyCustomTools();
var server = ClaudeSDK.createSdkMcpServer("tools", tools);

var options = ClaudeAgentOptions.builder()
    .mcpServers(Map.of("tools", server))
    .allowedTools(List.of("mcp__tools__process"))
    .hooks(Map.of(
        HookEvent.PRE_TOOL_USE, List.of(
            new HookMatcher("mcp__tools__process", List.of((input, context) -> {
                if (input instanceof PreToolUseHookInput pre) {
                    log("Processing: " + pre.toolInput());
                }
                return CompletableFuture.completedFuture(HookOutput.empty());
            }))
        ),
        HookEvent.POST_TOOL_USE, List.of(
            new HookMatcher("mcp__tools__process", List.of((input, context) -> {
                log("Completed processing");
                return CompletableFuture.completedFuture(HookOutput.empty());
            }))
        )
    ))
    .build();
```

### Example 5: Resuming Sessions

```java
// First session
var options1 = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .build();

try (var client = ClaudeSDK.createClient(options1)) {
    client.connect("What is Java?");
    // ... conversation
    // Note session ID from messages
}

// Resume later with context
var options2 = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .resume("previous-session-id")
    .build();

try (var client = ClaudeSDK.createClient(options2)) {
    client.connect("Tell me more about lambdas");
    // Has context from previous session
}
```

### Example 6: Streaming with Permission Callback

```java
var options = ClaudeAgentOptions.builder()
    .canUseTool((toolName, input, context) -> {
        // Custom permission logic
        boolean allowed = checkPermission(toolName, context.path());

        if (allowed) {
            return CompletableFuture.completedFuture(
                new PermissionResultAllow()
            );
        } else {
            return CompletableFuture.completedFuture(
                new PermissionResultDeny("Access denied to " + context.path())
            );
        }
    })
    .build();

// Must use streaming mode
var messages = List.of(
    Map.of("type", "user", "session_id", "default",
           "message", Map.of("role", "user", "content", "Read sensitive.txt"))
);

List<Message> responses = ClaudeSDK.query(messages.iterator(), options);
```

## Best Practices

### 1. Always Set Working Directory for File Operations

```java
// ✅ Good
.cwd(Path.of("/project/root"))

// ❌ Bad: Undefined behavior
// No cwd set, files relative to CLI process directory
```

### 2. Use Appropriate Models

```java
// ✅ Good: Match model to task
.model("claude-haiku-4-5")  // Simple tasks
.model("claude-sonnet-5") // Balanced
.model("claude-opus-4-6")   // Complex reasoning

// ❌ Bad: Always using most expensive
.model("claude-opus-4-6")  // For everything!
```

### 3. Set Budget Limits

```java
// ✅ Good: Protect against unexpected costs
.maxBudgetUsd(1.0)
.maxTurns(10)

// ❌ Bad: No limits
// Could get expensive!
```

### 4. Configure Tools Appropriately

```java
// ✅ Good: Explicit tool control
.allowedTools(List.of("Read", "Grep"))
.disallowedTools(List.of("Bash"))

// ❌ Bad: All tools allowed by default
// Potential security risk
```

### 5. Use System Prompts

```java
// ✅ Good: Guide behavior
.systemPrompt("You are a code reviewer. Focus on security.")

// ❌ Bad: No guidance
// Claude may not understand context
```

### 6. Enable Checkpointing for File Operations

```java
// ✅ Good: Enable for safety
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))

// Allows rewinding if mistakes: pass the uuid of a replayed UserMessage
client.rewindFiles(userMessageUuid);
```

### 7. Handle Sensitive Data Carefully

```java
// ✅ Good: Don't pass secrets in env
.env(Map.of("CONFIG_PATH", "/path/to/config"))

// ❌ Bad: Secrets in environment
.env(Map.of("API_KEY", "secret-123"))  // Logged!
```

## See Also

- [Simple Queries](./feature-simple-queries.md) - Using options with queries
- [Interactive Conversations](./feature-interactive-conversations.md) - Using options with client
- [MCP Servers](./feature-mcp-servers.md) - Configuring MCP servers
- [Hooks](./feature-hooks.md) - Hook configuration
- [Permissions](./feature-permissions.md) - Permission system
