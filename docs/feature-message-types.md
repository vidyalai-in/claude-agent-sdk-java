# Message Types

Understanding the message type system for processing Claude conversations.

## Table of Contents
- [Overview](#overview)
- [Forward Compatibility](#forward-compatibility)
- [Message Type Hierarchy](#message-type-hierarchy)
- [UserMessage](#usermessage)
- [AssistantMessage](#assistantmessage)
- [SystemMessage](#systemmessage)
- [Task Messages](#task-messages)
- [MirrorErrorMessage](#mirrorerrormessage)
- [HookEventMessage](#hookeventmessage)
- [ResultMessage](#resultmessage)
- [StreamEvent](#streamevent)
- [RateLimitEvent](#ratelimitevent)
- [Content Blocks](#content-blocks)
- [Pattern Matching](#pattern-matching)
- [Examples](#examples)

## Overview

The SDK uses a sealed interface hierarchy for type-safe message handling. All messages implement the `Message` sealed interface, enabling exhaustive pattern matching.

```java
sealed interface Message permits UserMessage, AssistantMessage,
    SystemMessage, TaskStartedMessage, TaskProgressMessage,
    TaskNotificationMessage, TaskUpdatedMessage, MirrorErrorMessage,
    HookEventMessage, ResultMessage, StreamEvent, RateLimitEvent {}
```

## Forward Compatibility

The `MessageParser` is designed for forward compatibility with newer CLI versions. When the CLI emits a message type that the SDK does not recognize, the parser returns `null` instead of throwing an exception. The message iterator automatically skips `null` messages, so your code continues to work correctly even when connected to a newer CLI that emits new message types.

```java
// MessageParser.parse() returns @Nullable Message
// Unknown types return null and are silently skipped by the iterator
for (Message msg : ClaudeSDK.query(prompt)) {
    // Only known message types arrive here; unknown types are silently skipped
    switch (msg) { ... }
}
```

**Unknown type vs. malformed content.** Returning `null` applies to an *unrecognized message type*. A *known* type (`user` / `assistant`) whose structure is invalid is a different case — the parser raises a `MessageParseException` rather than silently dropping it, so a real protocol violation is not hidden. Since 0.1.18 this is enforced explicitly: an `assistant` message whose `content` is not a list (e.g. a bare string) raises `"Invalid assistant content (expected list, got …)"`, and a `content` list element that is not an object (for both `user` and `assistant` messages) raises `"Invalid content block (expected dict, got …)"`. Previously these surfaced as a raw `ClassCastException`; they are now consistently reported as `MessageParseException` (matching the parser's other structural validations).

Since 0.2.6 the parser is lenient about *optional* fields, as the Python SDK is. An explicit `null` or a wrong-typed optional field no longer fails the frame. On a content block, a non-object `input`, `content` or `source`, or a non-boolean `is_error`, no longer fails the frame either (where the typed record cannot hold the value, it reads as `null`), and a block or message whose `type` is not a string is skipped instead of raising `ClassCastException`. A message without a `type` field, and the structural errors above, still raise `MessageParseException`.

## Message Type Hierarchy

```
Message (sealed interface)
├── UserMessage (record) - Messages from user or tool results
├── AssistantMessage (record) - Messages from Claude
│   └── content: List<ContentBlock>
│       ├── TextBlock - Plain text
│       ├── ThinkingBlock - Claude's reasoning (extended thinking)
│       ├── ToolUseBlock - Tool invocation (caller executes)
│       ├── ToolResultBlock - Tool results
│       ├── ServerToolUseBlock - Server-side tool invocation (advisor, web_search, etc.)
│       └── ServerToolResultBlock - Server-side tool result
├── SystemMessage (record) - System notifications
├── TaskStartedMessage (record) - Task lifecycle: task started
├── TaskProgressMessage (record) - Task lifecycle: task in progress
├── TaskNotificationMessage (record) - Task lifecycle: task completed/failed/stopped
├── TaskUpdatedMessage (record) - Task lifecycle: state-change patch (may be the only terminal signal)
├── MirrorErrorMessage (record) - Non-fatal SessionStore.append() failure
├── HookEventMessage (record) - Hook lifecycle events (when includeHookEvents enabled)
├── ResultMessage (record) - Final result with cost/usage/timing
├── StreamEvent (record) - Partial streaming updates
├── RateLimitEvent (record) - Rate limit status change notifications
└── ConversationResetMessage (record) - Conversation replaced mid-session (e.g. /clear)
```

> **Compatibility note (v0.1.23).** `ConversationResetMessage` widened this
> sealed union, so an exhaustive `switch` with no `default` branch stops
> compiling until a case is added. See [Pattern Matching](#pattern-matching).

## UserMessage

Represents messages from the user. Content can be a simple string or a list of structured content blocks (e.g., when tool results are included).

### Fields

```java
record UserMessage(
    Object content,                          // String or List<ContentBlock>
    @Nullable String uuid,                   // Unique message identifier
    @Nullable String parentToolUseId,        // Set when inside a subagent tool use
    @Nullable Map<String, Object> toolUseResult, // Tool execution metadata (file edits, etc.)
    @Nullable MessageOrigin origin,          // Provenance; null when unattributed
    @Nullable Object toolUseResultRaw        // tool_use_result exactly as sent
) implements Message
```

`toolUseResultRaw` (since 0.2.6) is `tool_use_result` as the CLI sent it: a
`Map` for a JSON object (the same map as `toolUseResult`), otherwise a `String`,
`List`, `Number` or `Boolean`. `toolUseResult` wraps a non-object value as
`{"unknown": value}`; that wrapping is deprecated, so read `toolUseResultRaw`
when the value may not be an object. Constructors without `toolUseResultRaw`
and without `origin` are kept. See [Message Origin](#message-origin).

### Methods

| Method | Description |
|--------|-------------|
| `type()` | Returns `"user"` |
| `contentAsString()` | Returns content as String, or null if structured |
| `contentAsBlocks()` | Returns content as `List<ContentBlock>`, or null if string |

### Example

```java
if (msg instanceof UserMessage user) {
    // Simple string content
    String text = user.contentAsString();
    if (text != null) {
        System.out.println("User said: " + text);
    }

    // Structured content blocks
    List<ContentBlock> blocks = user.contentAsBlocks();
    if (blocks != null) {
        for (ContentBlock block : blocks) {
            if (block instanceof ToolResultBlock result) {
                System.out.println("Tool result for: " + result.toolUseId());
            }
        }
    }

    // Check if this message is from a subagent
    if (user.parentToolUseId() != null) {
        System.out.println("Subagent message, parent tool: " + user.parentToolUseId());
    }

    // Access tool execution metadata (e.g., file edit details)
    Map<String, Object> toolResult = user.toolUseResult();
    if (toolResult != null) {
        System.out.println("File edited: " + toolResult.get("filePath"));
    }

    // The value as sent, which need not be an object
    Object raw = user.toolUseResultRaw();
    if (raw instanceof String s) {
        System.out.println("Tool result text: " + s);
    }
}
```

## AssistantMessage

Represents messages from Claude, containing one or more content blocks.

### Fields

```java
record AssistantMessage(
    List<ContentBlock> content,              // List of content blocks
    String model,                            // Model that generated this response
    @Nullable String parentToolUseId,        // Set when inside a subagent tool use
    @Nullable AssistantMessageError error,   // Error if the response contains an error
    @Nullable Map<String, Object> usage,     // Per-turn token usage (input_tokens, output_tokens, cache tokens, etc.)
    @Nullable String messageId,              // Unique message ID from the API (e.g. "msg_01HRq...")
    @Nullable String stopReason,             // Reason the model stopped (e.g. "end_turn")
    @Nullable String sessionId,              // Session ID this message belongs to
    @Nullable String uuid,                   // Unique identifier in the session transcript
    @Nullable String userMessageUuid,        // uuid of the user message this turn is answering
    @Nullable List<String> userMessageUuids, // uuid of every user message this turn has taken in so far
    @Nullable Object errorRaw                // top-level "error" exactly as sent (normally a String)
) implements Message
```

The `usage` map contains per-turn API token consumption data when available, including keys like `input_tokens`, `output_tokens`, and cache-related fields. The `messageId`, `stopReason`, `sessionId`, and `uuid` fields capture API-level identifiers. These are nullable and absent for partial/streaming messages. `userMessageUuid` and `userMessageUuids` are set only on the first top-level assistant message after their value is set or changes; see [Matching a result to your prompt](#matching-a-result-to-your-prompt). Backwards-compatible constructors without the newer fields are also available.

`error` reads as `UNKNOWN` for a value this SDK version does not recognize, or one that is not a string. `errorRaw` (since 0.2.6) keeps the wire value, so `assistant.errorRaw()` shows what the CLI actually sent.

### Methods

| Method | Description |
|--------|-------------|
| `type()` | Returns `"assistant"` |
| `getTextContent()` | Concatenates text from all `TextBlock` content blocks |
| `hasToolUse()` | Returns `true` if message contains at least one `ToolUseBlock` |

### AssistantMessageError Values

| Enum Constant | String Value | Description |
|---------------|-------------|-------------|
| `AUTHENTICATION_FAILED` | `"authentication_failed"` | API key invalid or missing |
| `BILLING_ERROR` | `"billing_error"` | Billing issue |
| `RATE_LIMIT` | `"rate_limit"` | Rate limit exceeded |
| `INVALID_REQUEST` | `"invalid_request"` | Malformed request |
| `SERVER_ERROR` | `"server_error"` | Internal server error |
| `UNKNOWN` | `"unknown"` | Unknown or unrecognized error (the wire value is on `errorRaw()`) |

### Example

```java
if (msg instanceof AssistantMessage assistant) {
    // Get all text
    String text = assistant.getTextContent();
    System.out.println("Claude: " + text);

    // Which model responded
    System.out.println("Model: " + assistant.model());

    // Process content blocks
    for (ContentBlock block : assistant.content()) {
        switch (block) {
            case TextBlock text ->
                System.out.println("Text: " + text.text());
            case ThinkingBlock thinking ->
                System.out.println("Thinking: " + thinking.thinking());
            case ToolUseBlock tool ->
                System.out.println("Used tool: " + tool.name() + " with input: " + tool.input());
            case ToolResultBlock result ->
                System.out.println("Tool result: " + result.content());
        }
    }

    // Check for errors
    if (assistant.error() != null) {
        System.err.println("Error: " + assistant.error().getValue());
    }

    // Check if this is from a subagent
    if (assistant.parentToolUseId() != null) {
        System.out.println("Subagent response, parent: " + assistant.parentToolUseId());
    }
}
```

## SystemMessage

System-level notifications and events from the CLI.

### Fields

```java
record SystemMessage(
    String subtype,           // Message subtype (e.g., "init")
    Map<String, Object> data  // Full raw message data
) implements Message
```

### Example

```java
if (msg instanceof SystemMessage system) {
    System.out.println("System event: " + system.subtype());
    System.out.println("Data: " + system.data());
}
```

### The `init` message: `SystemInitData`

At the start of each turn the CLI sends a `SystemMessage` with subtype
`"init"` describing the session. `initData()` returns a typed view of it, and
`null` for every other subtype:

```java
if (msg instanceof SystemMessage system) {
    SystemInitData init = system.initData();
    if (init != null) {
        System.out.println("Model: " + init.model() + ", CLI " + init.claudeCodeVersion());
        System.out.println("Tools: " + init.tools());
        for (SystemInitMcpServer server : init.mcpServers()) {
            System.out.println("MCP " + server.name() + ": " + server.status());
        }
        // Feature-detect instead of comparing versions; ignore values you don't recognize
        if (init.capabilities() != null && init.capabilities().contains("interrupt_receipt_v1")) {
            System.out.println("CLI supports interrupt receipts");
        }
    }
}
```

`SystemInitData` fields, with the JSON keys the CLI sends:

| Accessor | JSON key | Type | Notes |
|----------|----------|------|-------|
| `type()` / `subtype()` | `type` / `subtype` | `String` | Always `"system"` / `"init"` |
| `uuid()` | `uuid` | `String` | |
| `sessionId()` | `session_id` | `String` | |
| `agents()` | `agents` | `@Nullable List<String>` | |
| `apiKeySource()` | `apiKeySource` | `String` | `"ANTHROPIC_API_KEY"`, `"apiKeyHelper"`, `"/login managed key"`, or `"none"` (e.g. a claude.ai login or a third-party cloud provider) |
| `betas()` | `betas` | `@Nullable List<String>` | |
| `claudeCodeVersion()` | `claude_code_version` | `String` | |
| `cwd()` | `cwd` | `String` | |
| `tools()` | `tools` | `List<String>` | |
| `mcpServers()` | `mcp_servers` | `List<SystemInitMcpServer>` | `name`, `status`, and `source` (`"sdk"`, `"plugin"`, or a config scope such as `"user"`; null on older CLIs) |
| `model()` | `model` | `String` | |
| `permissionMode()` | `permissionMode` | `PermissionMode` | |
| `slashCommands()` | `slash_commands` | `List<String>` | |
| `terminalSlashCommands()` | `terminal_slash_commands` | `@Nullable List<String>` | Entries of `slashCommands` bound to the local terminal (e.g. `exit`); present only when non-empty |
| `outputStyle()` | `output_style` | `String` | |
| `skills()` | `skills` | `List<String>` | |
| `plugins()` | `plugins` | `List<SystemInitPlugin>` | `name`, `path`, and `version` (from the plugin manifest; null when it declares none) |
| `pluginErrors()` | `plugin_errors` | `@Nullable List<SystemInitPluginError>` | `plugin`, `type`, `message`, `path`. Omitted when nothing failed, but an omitted key does not by itself prove a clean load: older CLIs and some hosted sessions never send it |
| `fastModeState()` | `fast_mode_state` | `@Nullable FastModeState` | `OFF`, `COOLDOWN`, `ON` |
| `fastModeDisabledReason()` | `fast_mode_disabled_reason` | `@Nullable FastModeDisabledReason` | Names the check that blocks fast mode, when something does |
| `capabilities()` | `capabilities` | `@Nullable List<String>` | Protocol capabilities for feature detection. Open set. Absent on CLIs before 2.1.205 |

The payload is read as the CLI sent it, not validated. A field the CLI omits
is `null`, unknown keys are ignored, and an enum value this SDK does not
recognize (a newer fast-mode reason, say) reads as `null`; the raw value stays
in `data()`. `initData()` throws `IllegalArgumentException` only if a field
has the wrong JSON shape. `SystemInitData.from(Map)` reads a payload you
already hold. The parser itself still returns a plain `SystemMessage` for
`init`, so existing code that reads `data()` or `get(...)` is unaffected.

## Task Messages

Task messages are typed subtypes of system messages emitted during subagent task lifecycle events. They implement `Message` directly and have `type()` returning `"system"`. Existing `instanceof SystemMessage` checks do **not** match these — use the specific type.

### TaskStartedMessage

Emitted when a task (subagent) starts.

```java
record TaskStartedMessage(
    String subtype,               // always "task_started"
    Map<String, Object> data,     // raw message data
    String taskId,                // unique task identifier
    String description,           // human-readable description
    String uuid,                  // message UUID
    String sessionId,             // session identifier
    @Nullable String toolUseId,   // tool use ID (may be null)
    @Nullable String taskType     // task type (may be null)
) implements Message
```

| Method | Description |
|--------|-------------|
| `type()` | Returns `"system"` |
| `get(String key)` | Gets a value from the raw data map |

### TaskProgressMessage

Emitted periodically while a task is running.

```java
record TaskProgressMessage(
    String subtype,                  // always "task_progress"
    Map<String, Object> data,        // raw message data
    String taskId,                   // unique task identifier
    String description,              // human-readable description
    TaskUsage usage,                 // token/tool usage so far
    String uuid,                     // message UUID
    String sessionId,                // session identifier
    @Nullable String toolUseId,      // tool use ID (may be null)
    @Nullable String lastToolName    // last tool used (may be null)
) implements Message
```

| Method | Description |
|--------|-------------|
| `type()` | Returns `"system"` |
| `get(String key)` | Gets a value from the raw data map |

### TaskNotificationMessage

Emitted when a task completes, fails, or is stopped.

```java
record TaskNotificationMessage(
    String subtype,                  // always "task_notification"
    Map<String, Object> data,        // raw message data
    String taskId,                   // unique task identifier
    @Nullable TaskNotificationStatus status, // COMPLETED, FAILED, STOPPED; null if unknown (see statusValue())
    String outputFile,               // path to task output file
    String summary,                  // human-readable summary
    String uuid,                     // message UUID
    String sessionId,                // session identifier
    @Nullable String toolUseId,      // tool use ID (may be null)
    @Nullable TaskUsage usage        // final usage statistics (may be null)
) implements Message
```

| Method | Description |
|--------|-------------|
| `type()` | Returns `"system"` |
| `statusValue()` | The `status` string exactly as the CLI sent it (null if absent or not a string) |
| `get(String key)` | Gets a value from the raw data map |

`status()` is `null` when the CLI reports a status this SDK version does not
model. Read `statusValue()` then. Before 0.2.6 an unknown status ended the
message stream.

```java
if (msg instanceof TaskNotificationMessage n) {
    String status = n.status() != null ? n.status().getValue() : n.statusValue();
    System.out.println("Task " + n.taskId() + " ended: " + status);
}
```

### TaskNotificationStatus

```java
enum TaskNotificationStatus {
    COMPLETED("completed"),
    FAILED("failed"),
    STOPPED("stopped")
}
```

`fromValue(String)` throws on an unknown value; `fromValueOrNull(String)` returns `null` for an unknown or `null` value.

### TaskUpdatedMessage

Emitted on `system`/`task_updated` events as a background task moves through its lifecycle. `patch` carries the changed fields (e.g. `status`, `end_time`).

A task's terminal state sometimes arrives **only** as a `TaskUpdatedMessage` with no accompanying `TaskNotificationMessage` — for example a task stopped via `TaskStop` reports `status="killed"` here, and the matching notification is sometimes suppressed. Consumers that track active task IDs should clear them on a terminal status from **either** message.

Parsing is defensive — a missing or non-map `patch` falls back to an empty map, and an unknown/absent status to `null`, so a lifecycle event never crashes parsing.

```java
record TaskUpdatedMessage(
    String subtype,                     // always "task_updated"
    Map<String, Object> data,           // raw message data
    String taskId,                      // unique task identifier ("" if absent)
    Map<String, Object> patch,          // changed fields; never null (empty if absent)
    @Nullable TaskUpdatedStatus status, // patch.status, or null if absent/unknown
    @Nullable String sessionId,         // session identifier (may be null)
    @Nullable String uuid               // message UUID (may be null)
) implements Message
```

| Method | Description |
|--------|-------------|
| `type()` | Returns `"system"` |
| `isTerminal()` | `true` if `status` is present and in `TERMINAL_TASK_STATUSES` |
| `get(String key)` | Gets a value from the raw data map |
| `TaskUpdatedMessage.TERMINAL_TASK_STATUSES` | `Set.of("completed", "failed", "stopped", "killed")` — terminal statuses spanning both task lifecycle vocabularies |

### TaskUpdatedStatus

`task_updated` reports the raw `KILLED`; the CLI maps that to `STOPPED` (`TaskNotificationStatus`) only when it emits a `task_notification`.

```java
enum TaskUpdatedStatus {
    PENDING("pending"),     // non-terminal
    RUNNING("running"),     // non-terminal
    PAUSED("paused"),       // non-terminal
    COMPLETED("completed"), // terminal
    FAILED("failed"),       // terminal
    KILLED("killed")        // terminal
}
```

`TaskUpdatedStatus.fromValueOrNull(String)` resolves a raw status without throwing on an unknown or `null` value (used during defensive parsing); `fromValue(String)` throws on an unknown value.

### TaskUsage

Usage statistics for a task:

```java
record TaskUsage(
    int totalTokens,   // total tokens used
    int toolUses,      // number of tool invocations
    int durationMs     // task duration in milliseconds
)
```

### Example: Handling Task Messages

```java
Iterator<Message> messages = client.receiveMessages();
while (messages.hasNext()) {
    Message msg = messages.next();
    switch (msg) {
        case TaskStartedMessage task ->
            System.out.println("Task started: " + task.taskId() + " - " + task.description());
        case TaskProgressMessage task -> {
            TaskUsage usage = task.usage();
            System.out.printf("Task progress: %s | tokens=%d tools=%d%n",
                task.taskId(), usage.totalTokens(), usage.toolUses());
        }
        case TaskNotificationMessage task -> {
            System.out.printf("Task %s: %s (%s)%n",
                task.status(), task.taskId(), task.summary());
            if (task.usage() != null) {
                System.out.println("Final tokens: " + task.usage().totalTokens());
            }
        }
        case TaskUpdatedMessage task -> {
            System.out.printf("Task updated: %s -> %s%n", task.taskId(), task.status());
            if (task.isTerminal()) {
                // Terminal state may arrive ONLY here (no TaskNotificationMessage),
                // e.g. status=KILLED for a task stopped via TaskStop.
                System.out.println("Task finished (terminal): " + task.taskId());
            }
        }
        default -> {}
    }
}
```

## MirrorErrorMessage

Non-fatal system message emitted when a `SessionStore.append()` call fails after retries are exhausted (`MIRROR_APPEND_MAX_ATTEMPTS=3`). The local-disk transcript is already durable, so the session continues unaffected — the mirrored copy in the external store will be missing the failed batch.

```java
record MirrorErrorMessage(
    String subtype,                    // always "mirror_error"
    Map<String, Object> data,          // raw payload
    @Nullable SessionKey key,          // store key the failed append targeted (null if pre-resolution)
    String error                       // failure description
) implements Message
```

Modeled as a top-level `Message` sealed-interface member (Java records can't extend records). `subtype` is always `"mirror_error"`; the base `data` field carries the raw payload for `SystemMessage`-style downcasts.

### Example: Recovering from a mirror error

```java
import in.vidyalai.claude.sdk.types.message.MirrorErrorMessage;

for (Message msg : ClaudeSDK.query(prompt, options)) {
    switch (msg) {
        case MirrorErrorMessage err -> {
            String sid = err.key() != null ? err.key().sessionId() : "<unknown>";
            log.warn("Session {} mirror gap: {}. Will catch up via importSessionToStore.",
                     sid, err.error());
            // Optional: schedule a one-shot import to backfill from the local file
            //   ClaudeSDK.importSessionToStore(sid, store, null);
        }
        case AssistantMessage a -> System.out.println(a.getTextContent());
        // ... other cases
        default -> { }
    }
}
```

See [Session Store](./feature-session-store.md) for the full mirror flow and retry semantics.

## HookEventMessage

Hook lifecycle event surfaced into the message stream. Only emitted when `includeHookEvents(true)` is set on `ClaudeAgentOptions`. See [Hooks → Hook Lifecycle Events on the Stream](./feature-hooks.md#hook-lifecycle-events-on-the-stream).

```java
record HookEventMessage(
    String subtype,                       // "hook_started" or "hook_response"
    Map<String, Object> data,             // full raw event dict from the CLI
    String hookEventName,                 // e.g. "PreToolUse", "PostToolUse", "Stop"
    @Nullable String sessionId,           // session ID this event belongs to
    @Nullable String uuid                 // unique event ID
) implements Message {
    String type();                        // returns "system"
    <T> T get(String key);                // typed lookup into data
}
```

`type()` returns `"system"` for symmetry with `SystemMessage`, but `HookEventMessage` is a separate sealed-interface member — `instanceof SystemMessage` does **not** match. Branch on `HookEventMessage` directly.

`subtype` values:

- `"hook_started"` — when a hook begins executing.
- `"hook_response"` — when a hook completes; `data` includes `output`, `exit_code`, and `outcome` keys.

```java
for (Message msg : ClaudeSDK.query(prompt, options.toBuilder().includeHookEvents(true).build())) {
    if (msg instanceof HookEventMessage hook) {
        System.out.printf("[%s] %s%n", hook.subtype(), hook.hookEventName());
        if ("hook_response".equals(hook.subtype())) {
            System.out.println("  outcome: " + hook.get("outcome"));
        }
    }
}
```

## ResultMessage

Final result sent at the end of each conversation turn with timing, cost, and usage information.

### Fields

```java
record ResultMessage(
    String subtype,                               // "success", "error_during_execution", etc.
    int durationMs,                               // Total duration in milliseconds
    int durationApiMs,                            // API call duration in milliseconds
    boolean isError,                              // Whether the result is an error
    int numTurns,                                 // Number of conversation turns
    String sessionId,                             // Session identifier
    @Nullable String stopReason,                  // Reason the session stopped
    @Nullable Double totalCostUsd,                // Total cost in USD
    @Nullable Map<String, Object> usage,          // Token usage breakdown
    @Nullable String result,                      // Result text
    @Nullable Object structuredOutput,            // Structured output (when json_schema used)
    @Nullable Map<String, ModelUsage> modelUsage,  // Per-model usage breakdown
    @Nullable List<Object> permissionDenials,     // Permission denials during session
    @Nullable DeferredToolUse deferredToolUse,    // Tool call deferred by a PreToolUse hook
    @Nullable List<String> errors,                // Error messages from the CLI
    @Nullable Integer apiErrorStatus,             // HTTP status of failing API call when isError=true and subtype="success"
    @Nullable String uuid,                        // Unique message identifier in session
    @Nullable String terminalReason,              // Why the query loop terminated
    @Nullable MessageOrigin origin,               // What started the turn (see Message Origin)
    @Nullable String userMessageUuid,             // uuid of the user message that started the turn
    @Nullable List<String> userMessageUuids       // uuid of every user message the turn took in
) implements Message
```

The `errors` field contains a list of error messages from the CLI, useful for diagnosing non-zero exit codes. The `modelUsage` field provides per-model token breakdowns, typed as `ModelUsage` — see [API Reference → ModelUsage](./api-message-types.md#modelusage). The `deferredToolUse` field is set when a `PreToolUse` hook returned `permissionDecision: "defer"` — see [Hooks → Permission Decision: `"defer"`](./feature-hooks.md#permission-decision-defer). The `apiErrorStatus` field carries the HTTP status code (e.g. `429`, `500`, `529`) of the failing API call when `isError=true` and `subtype="success"` (the API failed but the session itself completed); it is safe to log because it carries no message content. Backwards-compatible constructors without the newer fields are also available.

The `terminalReason` field reports why the query loop ended — `"completed"`, `"max_turns"`, `"aborted_streaming"`, `"aborted_tools"`. The two `aborted_*` values mean the turn was cancelled via `ClaudeSDKClient.interrupt()`, which gives callers an explicit cancelled marker without a distinct result subtype:

```java
try (var client = ClaudeSDK.createClient()) {
    client.connect("Long running task");
    client.interrupt();

    for (Message msg : client.receiveResponse()) {
        if (msg instanceof ResultMessage result) {
            // "aborted_streaming" or "aborted_tools" after an interrupt
            System.out.println("Ended because: " + result.terminalReason());
        }
    }
}
```

It is `null` when the CLI reported no terminal reason — older CLI versions, or a result that bypassed the query loop such as a local slash command.

#### Several results in one response

Each turn ends in its own `ResultMessage`, and by default `receiveResponse()` stops after the first. With `ClaudeAgentOptions.waitForBackgroundAgents(true)` (since 0.2.9), `receiveResponse()` keeps reading while Claude Code reports it is busy, for example while a background sub-agent runs, and yields the turns Claude runs when that work finishes, each with its own `ResultMessage`, until Claude Code is idle. Code that reads `result()` or sums `totalCostUsd()` in a `receiveResponse()` loop should then expect more than one, and can use `origin()` (see [Message Origin](#message-origin)) to tell a background follow-up turn from the turn your prompt started:

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
        .waitForBackgroundAgents(true)
        .build();

try (ClaudeSDKClient client = new ClaudeSDKClient(options)) {
    client.connect("Start a background agent to review the module, then summarize");
    for (Message msg : client.receiveResponse()) {
        if (msg instanceof ResultMessage result) {
            MessageOrigin origin = result.origin();
            boolean followUp = origin != null
                    && origin.kind() == MessageOriginKind.TASK_NOTIFICATION;
            System.out.println((followUp ? "Follow-up: " : "Result: ") + result.result());
        }
    }
}
```

The response can also end on a message other than a `ResultMessage`, and `disconnect()` ends it early without an error. See [Interactive Conversations](./feature-interactive-conversations.md) for when the wait ends.

### DeferredToolUse

```java
record DeferredToolUse(
    String id,                       // unique identifier of the deferred tool call
    String name,                     // tool name
    Map<String, Object> input        // tool input arguments
)
```

### Common Subtypes

- `"success"` - Conversation completed successfully
- `"error_max_budget_usd"` - Budget limit reached
- `"error_max_turns"` - Max turns limit reached

### Example

```java
if (msg instanceof ResultMessage result) {
    System.out.println("Conversation complete!");
    System.out.println("Subtype: " + result.subtype());
    System.out.println("Duration: " + result.durationMs() + "ms");
    System.out.println("API duration: " + result.durationApiMs() + "ms");
    System.out.println("Turns: " + result.numTurns());
    System.out.println("Session: " + result.sessionId());

    if (result.totalCostUsd() != null) {
        System.out.println("Cost: $" + result.totalCostUsd());
    }

    if (result.usage() != null) {
        System.out.println("Input tokens: " + result.usage().get("input_tokens"));
        System.out.println("Output tokens: " + result.usage().get("output_tokens"));
    }

    if (result.result() != null) {
        System.out.println("Result: " + result.result());
    }

    if (result.structuredOutput() != null) {
        System.out.println("Structured: " + result.structuredOutput());
    }
}
```

## StreamEvent

Partial message updates during streaming. Only emitted when `includePartialMessages` is enabled.

### Fields

```java
record StreamEvent(
    String uuid,                             // Unique event identifier
    String sessionId,                        // Session identifier
    Map<String, Object> event,               // Raw Anthropic API stream event data
    @Nullable String parentToolUseId,        // Set when inside a subagent tool use
    @Nullable String userMessageUuid,        // uuid of the user message this turn is answering
    @Nullable List<String> userMessageUuids  // uuid of every user message this turn has taken in so far
) implements Message
```

### Methods

| Method | Description |
|--------|-------------|
| `type()` | Returns `"stream_event"` |
| `eventType()` | Returns event type string from inner event map, or null |

### Common Event Types (from `event.get("type")`)

- `"content_block_start"` - New content block started
- `"content_block_delta"` - Incremental content update
- `"content_block_stop"` - Content block complete
- `"message_start"` - Message started
- `"message_delta"` - Message update
- `"message_stop"` - Message complete

### Example

```java
if (msg instanceof StreamEvent event) {
    System.out.println("Stream event: " + event.eventType());
    System.out.println("UUID: " + event.uuid());
    System.out.println("Session: " + event.sessionId());
    // Access raw event data
    Object delta = event.event().get("delta");
    if (delta != null) {
        System.out.println("Delta: " + delta);
    }
}
```

## RateLimitEvent

Emitted by the CLI whenever the rate limit status transitions. Use this to warn users before they hit a hard limit or to gracefully back off when the limit is exceeded.

### Fields

```java
record RateLimitEvent(
    RateLimitInfo rateLimitInfo,  // Detailed rate limit status information
    String uuid,                  // Unique identifier for this event
    String sessionId              // Session identifier
) implements Message
```

### RateLimitInfo

```java
record RateLimitInfo(
    RateLimitStatus status,                      // Current rate limit status
    @Nullable Long resetsAt,                     // Unix timestamp when the rate limit window resets
    @Nullable RateLimitType rateLimitType,       // Which rate limit window applies
    @Nullable Double utilization,               // Fraction of the rate limit consumed (0.0–1.0)
    @Nullable RateLimitStatus overageStatus,    // Status of overage/pay-as-you-go usage
    @Nullable Long overageResetsAt,             // Unix timestamp when overage window resets
    @Nullable String overageDisabledReason,     // Why overage is unavailable if rejected
    @Nullable Map<String, Object> raw           // Full raw map including any unmodeled fields
)
```

### RateLimitStatus

| Enum Constant | String Value | Description |
|---------------|-------------|-------------|
| `ALLOWED` | `"allowed"` | Within rate limits, no action needed |
| `ALLOWED_WARNING` | `"allowed_warning"` | Approaching the rate limit — warn the user |
| `REJECTED` | `"rejected"` | Rate limit has been hit — requests will be rejected |

### RateLimitType

| Enum Constant | String Value | Description |
|---------------|-------------|-------------|
| `FIVE_HOUR` | `"five_hour"` | 5-hour rolling window |
| `SEVEN_DAY` | `"seven_day"` | 7-day rolling window |
| `SEVEN_DAY_OPUS` | `"seven_day_opus"` | 7-day rolling window for Opus models |
| `SEVEN_DAY_SONNET` | `"seven_day_sonnet"` | 7-day rolling window for Sonnet models |
| `OVERAGE` | `"overage"` | Overage / pay-as-you-go limit |

### Example

```java
for (Message msg : ClaudeSDK.query(prompt, options)) {
    if (msg instanceof RateLimitEvent rle) {
        RateLimitInfo info = rle.rateLimitInfo();
        switch (info.status()) {
            case ALLOWED -> {
                // No action needed
            }
            case ALLOWED_WARNING -> {
                System.out.printf("Rate limit warning: %.0f%% used%n",
                    info.utilization() != null ? info.utilization() * 100 : 0);
                if (info.resetsAt() != null) {
                    System.out.println("Resets at: " + Instant.ofEpochSecond(info.resetsAt()));
                }
            }
            case REJECTED -> {
                System.err.println("Rate limit exceeded! Limit type: " + info.rateLimitType());
                if (info.resetsAt() != null) {
                    System.err.println("Resets at: " + Instant.ofEpochSecond(info.resetsAt()));
                }
            }
        }
    }
}
```

## ConversationResetMessage

Emitted when the session's conversation is replaced without ending the
connection — after `/clear`, or any other flow that discards the transcript
mid-session. Before v0.1.23 the parser dropped this frame silently, so
applications never saw resets, including ones they did not initiate.

### Fields

```java
record ConversationResetMessage(
    String newConversationId,  // Opaque id for the fresh conversation
    String uuid,               // Unique identifier of this message
    String sessionId           // The session that was reset (the outgoing one)
) implements Message
```

### Why it matters

A reset clears the conversation history *and* zeroes the running totals reported
on subsequent `ResultMessage` objects. If you accumulate cost or token usage
across a long-lived streaming session, this frame is your only signal to
snapshot them before they restart at zero.

It also marks a session-id boundary: `newConversationId` is a key for a UI to
hang an empty transcript on, **not** the `sessionId` of what follows. Messages
after the reset carry a new `sessionId` — read it from the next message.

```java
double runningCostUsd = 0.0;

for (Message msg : client.receiveResponse()) {
    switch (msg) {
        case ResultMessage r -> {
            if (r.totalCostUsd() != null) runningCostUsd += r.totalCostUsd();
        }
        case ConversationResetMessage reset -> {
            System.out.printf("Reset: %s -> new conversation %s%n",
                    reset.sessionId(), reset.newConversationId());
            archive(runningCostUsd);   // CLI counters restart from zero here
        }
        default -> { }
    }
}
```

## Message Origin

`UserMessage.origin()` and `ResultMessage.origin()` expose *why* a turn was
initiated. In streaming-input mode one connection interleaves the turns your
application sends with turns the session injects on its own — background-task
notifications, fired scheduled-task prompts, MCP channel messages, messages
relayed from peer sessions. On a `ResultMessage` the field reports what
*started* that turn, such as a background-task notification.

```java
MessageOrigin origin = result.origin();
if (origin == null || origin.isHuman()) {
    // a turn this application submitted
} else if (origin.kind() == MessageOriginKind.TASK_NOTIFICATION) {
    // follow-up turn driven by a background task
    render(origin.subkind());   // scheduled-trigger / peer-send-message, or null
}
```

`origin` is null when the CLI did not attribute the message — which is the
normal case for prompts you send. To have your own turns attributed, stamp the
message map yourself and send it through `ClaudeSDKClient.query(Iterator)`:

```java
Map<String, Object> message = new HashMap<>();
message.put("type", "user");
message.put("message", Map.of("role", "user", "content", prompt));
message.put("parent_tool_use_id", null);
message.put("origin", Map.of("kind", "human"));

client.query(List.of(message).iterator());
```

Only the `human` kind is honored from an SDK host, and it requires Claude Code
>= 2.1.210. Tool-result user messages never carry an origin.

### Matching a result to your prompt

`origin` does not tell you whether a result covers *your* prompt: a prompt sent
while an injected turn is running can be answered inside that turn, and the
result then carries the injected turn's origin. To find the result for a
prompt, put a fresh top-level `uuid` on the message map you send, and look for
it in `userMessageUuid()` / `userMessageUuids()`:

```java
String myUuid = UUID.randomUUID().toString();
message.put("uuid", myUuid);
client.query(List.of(message).iterator());

Iterator<Message> messages = client.receiveMessages();
while (messages.hasNext()) {
    if (messages.next() instanceof ResultMessage result) {
        List<String> uuids = result.userMessageUuids() != null ? result.userMessageUuids() : List.of();
        if (myUuid.equals(result.userMessageUuid()) || uuids.contains(myUuid)) {
            // this turn took in the prompt sent with myUuid
            break;
        }
    }
}
```

Read with `receiveMessages()`: `receiveResponse()` stops at the first result,
which can be an injected turn's (with `waitForBackgroundAgents(true)` it reads
on to the later results, see [Several results in one response](#several-results-in-one-response)). Use a new uuid for every message, as the CLI
can skip one whose uuid it has already seen. Error results carry the uuid too,
so check `isError()` and `terminalReason()` before treating the prompt as
answered. `userMessageUuids()` is an empty list on an interrupted turn and null
on older CLIs. Prompts sent as a plain string have no uuid you can match
(with `waitForBackgroundAgents(true)` the SDK sends every prompt with one since
0.2.9, but generates it itself); for those, an `origin` that is null or `HUMAN`
is only a best effort. `MessageOriginExample`
runs this round trip. Field details:
[ResultMessage → userMessageUuid and userMessageUuids](./api-message-types.md#usermessageuuid-and-usermessageuuids).

Unrecognized kinds stay visible rather than becoming errors: `kind()` is null
while `kindValue()` holds the wire string, and `isHuman()` is false — so
unknown attribution always reads as "not human". The full CLI object is retained
on `raw()`. Field-by-field reference:
[MessageOrigin](./api-message-types.md#messageorigin).

Fields such as `from`, `name` and `fromSession` are **sender-asserted** — use
them for reply routing and display, never as proof of identity.

## Content Blocks

Assistant messages (and structured user messages) contain content blocks.

### ContentBlock Hierarchy

```java
sealed interface ContentBlock permits TextBlock, ThinkingBlock,
    ToolUseBlock, ToolResultBlock,
    ServerToolUseBlock, ServerToolResultBlock,
    ImageBlock, DocumentBlock, UnknownBlock {}
```

Because the interface is sealed, an exhaustive `switch` over it stops compiling whenever the `permits` clause grows. Prefer handling `UnknownBlock` explicitly over adding a `default` branch — that way the next new block type is a compile error you can act on rather than a silent fallthrough.

### TextBlock

Plain text content from Claude.

```java
record TextBlock(
    String text  // Text content
) implements ContentBlock
```

### ThinkingBlock

Claude's internal reasoning when extended thinking is enabled. Includes a cryptographic signature.

```java
record ThinkingBlock(
    String thinking,   // Thinking content
    String signature   // Cryptographic signature for the thinking block
) implements ContentBlock
```

### ToolUseBlock

Tool invocation by Claude.

```java
record ToolUseBlock(
    String id,                          // Tool use ID (matches ToolResultBlock.toolUseId)
    String name,                        // Tool name (e.g., "Bash", "Read")
    @Nullable Map<String, Object> input // Tool input parameters
) implements ContentBlock
```

### ToolResultBlock

Results from tool execution.

```java
record ToolResultBlock(
    String toolUseId,          // Corresponding ToolUseBlock.id
    @Nullable Object content,  // Result content (String or structured)
    @Nullable Boolean isError  // Whether this is an error result
) implements ContentBlock
```

### ServerToolUseBlock

Server-side tool invocation that the API executes on the model's behalf — the caller never returns a result. Used for `advisor`, `web_search`, `web_fetch`, `code_execution`, `bash_code_execution`, `text_editor_code_execution`, `tool_search_tool_regex`, and `tool_search_tool_bm25`.

```java
record ServerToolUseBlock(
    String id,                  // Server tool use ID
    String name,                // One of ServerToolName values (kept as raw String for forward compat)
    Map<String, Object> input   // Tool input parameters
) implements ContentBlock
```

The `name` field is a discriminator — branch on it to know which server tool was invoked. The `ServerToolName` enum lists the recognized values:

```java
public enum ServerToolName {
    ADVISOR("advisor"),
    WEB_SEARCH("web_search"),
    WEB_FETCH("web_fetch"),
    CODE_EXECUTION("code_execution"),
    BASH_CODE_EXECUTION("bash_code_execution"),
    TEXT_EDITOR_CODE_EXECUTION("text_editor_code_execution"),
    TOOL_SEARCH_TOOL_REGEX("tool_search_tool_regex"),
    TOOL_SEARCH_TOOL_BM25("tool_search_tool_bm25");
}
```

### ServerToolResultBlock

Result block returned for a server-side tool call. Mirrors `ToolResultBlock`'s shape; `content` is the raw map from the API, opaque to this layer — callers that care about a specific server tool's result schema can inspect `content.get("type")`.

The CLI emits these as `advisor_tool_result` content blocks (the only currently shipped server-tool result type); they parse into `ServerToolResultBlock`.

```java
record ServerToolResultBlock(
    String toolUseId,            // Matches the corresponding ServerToolUseBlock.id
    Map<String, Object> content  // Raw result content (e.g. {"type":"advisor_result", ...})
) implements ContentBlock
```

For the advisor tool specifically, the `content` map's `type` field will be one of:
- `"advisor_result"` — text result with a `text` field
- `"advisor_redacted_result"` — encrypted blob with an `encrypted_content` field
- `"advisor_tool_result_error"` — error payload

### ImageBlock and DocumentBlock

Both arrive from the same flow: reading a PDF with the `Read` tool. The `tool_result` itself only announces the page count, and the file follows in a **separate user message**. The CLI uses one of two shapes for that message, and both have been observed from CLI 2.1.218 against the same 1.5 MB file on different runs:

- one `image` block per rendered page (`image/jpeg`, base64), or
- a single `document` block holding the whole PDF (`application/pdf`, base64).

```java
record ImageBlock(Map<String, Object> source) implements ContentBlock
record DocumentBlock(Map<String, Object> source) implements ContentBlock
```

`source` is kept as the raw map because the API defines `base64`, `url`, `file`, `text` and `content` source shapes and can add more. Three accessors cover the base64 case, each returning `null` if the key is missing or not a string:

```java
for (ContentBlock block : userMessage.contentAsBlocks()) {
    switch (block) {
        case ImageBlock image -> System.out.printf("page image: %s, %d base64 chars%n",
                image.mediaType(), image.data() == null ? 0 : image.data().length());
        case DocumentBlock doc -> System.out.printf("document: %s%n", doc.mediaType());
        default -> { }
    }
}
```

| Method | Returns |
|---|---|
| `sourceType()` | `source["type"]`, e.g. `"base64"` |
| `mediaType()` | `source["media_type"]`, e.g. `"image/jpeg"` or `"application/pdf"` |
| `data()` | `source["data"]`, the base64 payload |

> **Reading PDFs requires raising `maxBufferSize`.** These blocks are base64 — four bytes per three — on a single line of CLI stdout, so a 1.5 MB PDF is roughly a 2.1 MB line against the 1 MB default. The default is unchanged (it matches the Python SDK), so callers reading files of any size must set it explicitly:
>
> ```java
> ClaudeAgentOptions options = ClaudeAgentOptions.builder()
>     .allowedTools(List.of("Read"))
>     .maxBufferSize(16 * 1024 * 1024)
>     .build();
> ```
>
> Without this, any agent granted `Read` over a directory of PDFs fails mid-run.

### UnknownBlock

Forward compatibility for block types this SDK version does not model.

```java
record UnknownBlock(
    String type,             // The unrecognised discriminator
    Map<String, Object> raw  // The block, preserved whole
) implements ContentBlock
```

`MessageParser` already returns `null` for an unrecognised *message* type so a newer CLI cannot crash an older SDK; content blocks now behave the same way instead of throwing. The unrecognised block is preserved whole and logged once per type at `WARNING` from `in.vidyalai.claude.sdk.internal.MessageParser`.

This is exactly what `image` and `document` needed and did not have. The previous behaviour threw `MessageParseException`, which killed the reader thread, discarded every other block in the message — including text the model had already produced — and surfaced as a JSON decode failure naming a type the caller never asked for.

## Pattern Matching

Java's pattern matching makes message handling elegant and type-safe.

### Switch Expression

```java
String result = switch (message) {
    case UserMessage u -> "User: " + u.contentAsString();
    case AssistantMessage a -> "Claude: " + a.getTextContent();
    case SystemMessage s -> "System: " + s.subtype();
    case TaskStartedMessage t -> "Task started: " + t.taskId();
    case TaskProgressMessage t -> "Task progress: " + t.taskId();
    case TaskNotificationMessage t -> "Task done: " + t.status();
    case TaskUpdatedMessage t -> "Task updated: " + t.status();
    case MirrorErrorMessage m -> "Mirror error: " + m.error();
    case HookEventMessage h -> "Hook " + h.subtype() + ": " + h.hookEventName();
    case ResultMessage r -> "Cost: $" + r.totalCostUsd();
    case StreamEvent e -> "Streaming: " + e.eventType();
    case RateLimitEvent rle -> "Rate limit: " + rle.rateLimitInfo().status();
    case ConversationResetMessage c -> "Conversation reset: " + c.newConversationId();
};
```

Because `Message` is sealed, a `switch` like this one — with no `default` —
must list every permitted type, and the compiler enforces it. That is the point:
when a new message type is added, you get a compile error at each exhaustive
switch rather than silently dropping frames at runtime.

The trade-off is that adding a type is a source-breaking change for such code.
`ConversationResetMessage` did exactly that in v0.1.23. If you would rather
absorb future additions silently, add a `default` branch:

```java
String result = switch (message) {
    case AssistantMessage a -> "Claude: " + a.getTextContent();
    case ResultMessage r -> "Cost: $" + r.totalCostUsd();
    default -> "(other)";        // future message types land here
};
```

### Nested Pattern Matching

```java
switch (message) {
    case AssistantMessage assistant -> {
        for (ContentBlock block : assistant.content()) {
            switch (block) {
                case TextBlock text ->
                    System.out.println(text.text());
                case ThinkingBlock thinking ->
                    System.out.println("[Thinking] " + thinking.thinking());
                case ToolUseBlock tool ->
                    System.out.println("[Tool] " + tool.name() + ": " + tool.input());
                case ToolResultBlock result ->
                    System.out.println("[Result] " + result.content());
                case ServerToolUseBlock stu ->
                    System.out.println("[Server Tool] " + stu.name() + ": " + stu.input());
                case ServerToolResultBlock str ->
                    System.out.println("[Server Tool Result] " + str.content());
            }
        }
    }
    case MirrorErrorMessage err ->
        System.err.println("Mirror error: " + err.error());
    case ResultMessage result ->
        System.out.println("Done in " + result.durationMs() + "ms, cost: $" + result.totalCostUsd());
    default -> {}
}
```

### Instance of with Pattern Variables

```java
if (message instanceof AssistantMessage assistant) {
    // 'assistant' variable available here
    for (ContentBlock block : assistant.content()) {
        if (block instanceof ToolUseBlock tool) {
            // 'tool' variable available here
            processToolUse(tool.name(), tool.input());
        }
    }
}
```

## Examples

### Example 1: Processing All Messages

```java
for (Message msg : ClaudeSDK.query(prompt, options)) {
    switch (msg) {
        case UserMessage user ->
            log("User", user.contentAsString());

        case AssistantMessage assistant -> {
            log("Claude", assistant.getTextContent());
            log("Model", assistant.model());
            for (ContentBlock block : assistant.content()) {
                if (block instanceof ToolUseBlock tool) {
                    log("Tool Used", tool.name());
                }
            }
        }

        case ResultMessage result -> {
            log("Result", "Cost: $" + result.totalCostUsd());
            log("Result", "Duration: " + result.durationMs() + "ms");
            if (result.usage() != null) {
                log("Tokens", result.usage().get("input_tokens") + " in / " +
                             result.usage().get("output_tokens") + " out");
            }
        }

        case SystemMessage system ->
            log("System", system.subtype());

        case StreamEvent event ->
            log("Stream", event.eventType());

        case RateLimitEvent rle ->
            log("RateLimit", rle.rateLimitInfo().status().getValue());
    }
}
```

### Example 2: Extracting Specific Information

```java
List<Message> messages = ClaudeSDK.query(prompt, options);

// Find last assistant message
Optional<AssistantMessage> lastAssistant = messages.stream()
    .filter(m -> m instanceof AssistantMessage)
    .map(m -> (AssistantMessage) m)
    .reduce((first, second) -> second);

// Get all text content
String allText = messages.stream()
    .filter(m -> m instanceof AssistantMessage)
    .map(m -> ((AssistantMessage) m).getTextContent())
    .collect(Collectors.joining("\n\n"));

// Get result
Optional<ResultMessage> result = messages.stream()
    .filter(m -> m instanceof ResultMessage)
    .map(m -> (ResultMessage) m)
    .findFirst();

// Get all tool uses
List<ToolUseBlock> toolUses = messages.stream()
    .filter(m -> m instanceof AssistantMessage)
    .flatMap(m -> ((AssistantMessage) m).content().stream())
    .filter(b -> b instanceof ToolUseBlock)
    .map(b -> (ToolUseBlock) b)
    .toList();
```

### Example 3: Handling Errors

```java
for (Message msg : messages) {
    switch (msg) {
        case AssistantMessage assistant -> {
            if (assistant.error() != null) {
                System.err.println("Assistant error: " + assistant.error().getValue());
                handleAssistantError(assistant.error());
            }
        }

        case ResultMessage result -> {
            if (result.isError()) {
                System.err.println("Result error subtype: " + result.subtype());
                handleResultError(result);
            }
        }

        default -> {}
    }
}
```

### Example 4: Tool Use Tracking

```java
Map<String, Integer> toolUsage = new HashMap<>();

for (Message msg : messages) {
    if (msg instanceof AssistantMessage assistant) {
        for (ContentBlock block : assistant.content()) {
            if (block instanceof ToolUseBlock tool) {
                toolUsage.merge(tool.name(), 1, Integer::sum);
            }
        }
    }
}

System.out.println("Tool usage:");
toolUsage.forEach((tool, count) ->
    System.out.println(tool + ": " + count + " times"));
```

### Example 5: Cost and Token Analysis

```java
double totalCost = 0.0;
int totalDurationMs = 0;
int inputTokens = 0;
int outputTokens = 0;

for (Message msg : messages) {
    if (msg instanceof ResultMessage result) {
        totalDurationMs += result.durationMs();
        if (result.totalCostUsd() != null) {
            totalCost += result.totalCostUsd();
        }
        if (result.usage() != null) {
            Object in = result.usage().get("input_tokens");
            Object out = result.usage().get("output_tokens");
            if (in instanceof Number n) inputTokens += n.intValue();
            if (out instanceof Number n) outputTokens += n.intValue();
        }
    }
}

System.out.println("Total cost: $" + totalCost);
System.out.println("Total duration: " + totalDurationMs + "ms");
System.out.println("Input tokens: " + inputTokens);
System.out.println("Output tokens: " + outputTokens);
```

### Example 6: Subagent Message Filtering

```java
// Separate top-level messages from subagent messages
List<AssistantMessage> topLevel = new ArrayList<>();
List<AssistantMessage> subagent = new ArrayList<>();

for (Message msg : messages) {
    if (msg instanceof AssistantMessage assistant) {
        if (assistant.parentToolUseId() != null) {
            subagent.add(assistant);
        } else {
            topLevel.add(assistant);
        }
    }
}
```

## See Also

- [Simple Queries](./feature-simple-queries.md) - Processing messages from queries
- [Interactive Conversations](./feature-interactive-conversations.md) - Processing messages from client
- [Streaming Events](./feature-streaming-events.md) - StreamEvent details
- [API Reference: Message Types](./api-message-types.md) - Complete API documentation
