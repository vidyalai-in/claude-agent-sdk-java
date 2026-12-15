# Architecture Overview

This document provides a comprehensive overview of the Claude Agent SDK for Java's architecture, design patterns, and internal structure.

## Table of Contents
- [High-Level Architecture](#high-level-architecture)
- [Core Components](#core-components)
- [Design Patterns](#design-patterns)
- [Data Flow](#data-flow)
- [Concurrency Model](#concurrency-model)
- [Type System](#type-system)
- [Dependencies](#dependencies)

## High-Level Architecture

The SDK follows a layered architecture with clear separation of concerns:

```
┌─────────────────────────────────────────────────────────┐
│           Public API Layer                              │
│  ┌──────────────────┐    ┌────────────────────────┐   │
│  │   ClaudeSDK      │    │  ClaudeSDKClient       │   │
│  │   (Facade)       │    │  (Interactive Client)  │   │
│  └──────────────────┘    └────────────────────────┘   │
│            │                        │                   │
│            └────────────────────────┘                   │
│                     │                                   │
├─────────────────────┼───────────────────────────────────┤
│                     ▼                                   │
│           Configuration Layer                           │
│  ┌─────────────────────────────────────────────────┐  │
│  │       ClaudeAgentOptions (Builder)              │  │
│  └─────────────────────────────────────────────────┘  │
├─────────────────────────────────────────────────────────┤
│           Protocol & Control Layer                      │
│  ┌──────────────────┐    ┌────────────────────────┐   │
│  │   QueryHandler   │◄───┤   MessageParser        │   │
│  │  (Control Proto) │    │   (JSON Parsing)       │   │
│  └──────────────────┘    └────────────────────────┘   │
│            │                                            │
├─────────────┼────────────────────────────────────────────┤
│            ▼                                            │
│           Transport Layer                               │
│  ┌─────────────────────────────────────────────────┐  │
│  │  Transport Interface                            │  │
│  │  └─ SubprocessCLITransport (default impl)      │  │
│  └─────────────────────────────────────────────────┘  │
│            │                                            │
├─────────────┼────────────────────────────────────────────┤
│            ▼                                            │
│           External Process                              │
│  ┌─────────────────────────────────────────────────┐  │
│  │         Claude Code CLI Process                 │  │
│  │         (stdin/stdout communication)            │  │
│  └─────────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────┘
```

## Core Components

### 1. Public API Layer

#### ClaudeSDK (Facade)
- **Purpose**: Static facade for simple, stateless queries
- **Use Case**: One-shot questions, batch processing, fire-and-forget operations
- **Key Methods**:
  - `query(String prompt)` - Simple query with defaults
  - `query(String prompt, ClaudeAgentOptions options)` - Query with custom options
  - `query(Iterator<Map> stream, ClaudeAgentOptions options)` - Streaming query
  - `queryForText()` / `queryForResult()` - Convenience methods
  - `createClient()` - Factory method for ClaudeSDKClient
  - `createSdkMcpServer()` - Factory for MCP servers

**Design Pattern**: Facade + Factory

#### ClaudeSDKClient
- **Purpose**: Interactive, stateful client for multi-turn conversations
- **Use Case**: Chat interfaces, REPL-like interactions, long-running sessions
- **Key Methods**:
  - `connect()` - Establish connection
  - `sendMessage()` / `query()` - Send messages
  - `receiveMessages()` / `receiveResponse()` - Receive messages. With `waitForBackgroundAgents(true)` (since 0.2.9), `receiveResponse()` returns an `UntilIdleIterator` that reads past a `ResultMessage` until the CLI reports idle (see [Reading until idle](#reading-until-idle-waitforbackgroundagents))
  - Control methods: `interrupt()`, `setModel()`, `setPermissionMode()`, etc.
  - `disconnect()` / `close()` from inside a receive loop end that loop without an error
- **Thread Safety**: Partially thread-safe with documented guarantees. `connect()`, `disconnect()` and `close()` are serialized on one lifecycle lock (since 0.2.6); a `close()` that arrives during `connect()` makes the connect release everything and throw `IllegalStateException`
- **Resource Management**: Implements AutoCloseable for proper cleanup

**Design Pattern**: Builder + Resource Management (try-with-resources)

### 2. Configuration Layer

#### ClaudeAgentOptions
- **Purpose**: Immutable configuration object using builder pattern
- **Features**:
  - 30+ configuration options
  - Type-safe API with enums and sealed interfaces
  - Fluent builder with `toBuilder()` for modifications
- **Key Configuration Areas**:
  - Tools: `tools()`, `allowedTools()`, `disallowedTools()`
  - Permissions: `permissionMode()`, `canUseTool()`
  - Sessions: `continueConversation()`, `resume()`, `forkSession()`, `sessionStore()`, `loadTimeoutMs()`
  - Limits: `maxTurns()`, `maxBudgetUsd()`, `maxThinkingTokens()`
  - Model: `model()`, `fallbackModel()`, `betas()`
  - Environment: `cwd()`, `env()`, `cliPath()`
  - Hooks: `hooks()`
  - MCP: `mcpServers()`
  - Agents: `agents()` (sent via stdin initialize request, no size limit)
  - System prompt: `systemPrompt()` — string, `SystemPromptPreset`, `SystemPromptCustom` or `SystemPromptFile`
  - Advanced: `sandbox()` (merged key by key into the `sandbox` block of `settings` since 0.2.9), `outputFormat()`, `enableFileCheckpointing()`, `forwardSubagentText()`, `verbatimPrompts()`, `askWhenAutoModeCannotCheck()`, `waitForBackgroundAgents()`

**Design Pattern**: Builder + Immutable Object

### 3. Protocol & Control Layer

#### QueryHandler
- **Purpose**: Manages bidirectional control protocol on top of Transport
- **Responsibilities**:
  - Control request/response routing
  - Hook callbacks
  - Tool permission callbacks
  - Message streaming
  - Initialization handshake (includes hooks, agent definitions, `excludeDynamicSections`, `systemPromptSnapshot`, the skills allowlist, `forwardSubagentText`, and since 0.2.9 `askWhenAutoModeCannotCheck`, sent only when true)
  - **Prompt stamping**: with `verbatimPrompts`, every user message `streamInput()` writes gets `client_composed: true` (`stampUserMessage`, which copies rather than mutates); `ClaudeSDKClient` stamps its own writes the same way
  - **Prompt tracking** (since 0.2.9, only with `readUntilIdle`, i.e. `waitForBackgroundAgents`): `trackPrompt()` gives every user message a `uuid` (keeping a non-empty string one the caller set, on a copy) and records it as unanswered until a result answers it; see [Reading until idle](#reading-until-idle-waitforbackgroundagents)
  - **Run-end tracking**: decides when stdin can close from the CLI's `session_state_changed` frames, the in-flight task ledger and a between-turns ceiling, and drops the `sdk_host_only` state frames the SDK asked for, unless `readUntilIdle` keeps them for `receiveResponse()` (see [Stdin Lifecycle](#stdin-lifecycle-and-the-end-of-a-run))
  - **Permission answers**: passes `autoModeUnchecked` to the `canUseTool` context (true only for a JSON `true` in the request, read by `StrictBooleanDeserializer`), and since 0.2.9 sends a `PermissionResultDeny` whose message is null, empty or whitespace as `"Permission to use <tool> has been denied."`, because the CLI can put the message in an error tool result and the API refuses an empty one
  - MCP server lifecycle management
  - **Actionable error replacement**: tracks the most recent error result's payload while reading the stream; when a `ProcessException` follows a result with `is_error=true`, it is replaced by a `ResultException` carrying that payload and the message `"Claude Code returned an error result: <text>"` (built from the result's `errors` array, then its `result` text, then a non-`success` `subtype`, then the API error status) instead of the generic `"Command failed with exit code N"`. Resets on any non-result, non-`session_state_changed` traffic. The exception object rides on the synthetic `{"type":"error"}` frame, so the consumer iterator rethrows it with its type and payload intact.
- **Thread Safety**: Fully thread-safe with atomic operations and synchronization
- **Key Features**:
  - Async control protocol using CompletableFuture
  - Request ID generation and tracking
  - Bounded message queue (`maxMsgQSize`, default 1000) with **back-pressure**: when it is full the reader waits for the consumer instead of dropping the message, as the Python SDK's awaited send does. Before 0.2.6 a message that waited 5 seconds was dropped. The end of the stream and any error are recorded as terminal state, so a full queue can delay them but never lose them, and an iterator created later still sees them
  - The limit is **soft**: while an outbound control request waits for its `control_response`, the reader keeps reading past it, since the response comes on the same stdout. A control call made by a thread that is not draining messages therefore cannot time out behind a full queue. The queue stays one FIFO, so order is unchanged. `MirrorErrorMessage` reports are queued past the limit too
  - **Interrupts**: a consumer interrupted while waiting in `hasNext()` gets a `ClaudeSDKException` caused by the `InterruptedException`, with the flag restored, not a normal end of stream. `close()` clears the flag for its duration and sets it again on return, so an interrupted caller still closes gracefully
  - **Closing from a callback**: `close()` called from a `canUseTool`, hook or SDK MCP callback cancels the request that callback serves (it is never answered) but neither interrupts nor waits for the closing thread
  - Background reader thread (virtual on Java 21+)
  - Control executor for async callbacks
  - **Timeouts**: an *outbound* control request (SDK to CLI, such as `interrupt`, `setModel` or `setPermissionMode`) keeps its 60-second deadline; `initialize` has its own, set by `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT`. *Inbound* requests (`canUseTool`, hook callbacks, SDK MCP calls) have no SDK-side deadline since 0.2.6, as in the Python SDK; they end when the callback answers, on a `control_cancel_request`, or on `close()`. The CLI enforces a hook matcher's own `timeout`
  - **Lenient control responses**: a `control_response` without a known `request_id` is ignored, any `subtype` other than `"error"` counts as success, and a success body that is not an object reads as empty, so a malformed frame can no longer kill the reader
  - **Transcript-mirror waits**: the flush before each `result`, at end of stream and on close is awaited with no outer cap (it was cut off at 5 s before 0.2.6), so the store holds the turn by the time the consumer sees its result, and any `MirrorErrorMessage` for the turn arrives before its `ResultMessage`. Since 0.2.7 the reader does not wait for the pre-result flush: the result and the messages after it are held in ordered segments, each released when its flush completes, while control frames keep flowing. Mirror errors are routed by drain number (`MirrorErrorSink`) to the segment whose result they precede. Held messages count toward the queue's soft limit, and while any are held the reader stops at a hard ceiling of four times `maxMsgQSize` even with a control request pending (with nothing held there is no ceiling, as the consumer can drain). End of stream is published only after every held segment and the final flush. The batcher itself bounds every flush; see [TranscriptMirrorBatcher](#transcriptmirrorbatcher-internal)

**Design Pattern**: Async Request/Response + Observer (for hooks)

#### MessageParser
- **Purpose**: Parse JSON messages from CLI and convert to typed Message objects
- **Features**:
  - Jackson-based JSON parsing
  - Support for all message types (user, assistant, system, result, stream_event)
  - Content block parsing (text, thinking, tool_use, tool_result)
  - Error handling and validation
  - Lenient optional fields (since 0.2.6): an explicit `null` or a wrong-typed optional field, or a non-string `type`, no longer fails the frame. Wire values the typed fields cannot hold stay readable (`UserMessage.toolUseResultRaw()`, `AssistantMessage.errorRaw()`, `TaskNotificationMessage.statusValue()`)

**Design Pattern**: Parser + Factory

### 4. Transport Layer

#### Transport Interface
- **Purpose**: Abstract I/O layer for communication with Claude Code
- **Default Implementation**: SubprocessCLITransport
- **Custom Implementations**: Allows for remote Claude Code connections
- **Key Methods**:
  - `connect()` - Establish connection
  - `write(String data)` - Send data
  - `readMessages()` - Receive messages as iterator
  - `endInput()` - Close input stream
  - `isReady()` - Check connection status
  - `close()` - Cleanup resources

**Design Pattern**: Strategy + Template Method

#### SubprocessCLITransport
- **Purpose**: Default transport using subprocess for Claude Code CLI
- **Features**:
  - Manages CLI subprocess lifecycle
  - Stdin/stdout communication
  - Buffered reading with configurable limits
  - NDJSON stdout framing on `\n` only: a complete line that starts with `{` but is not exactly one JSON object raises `CLIJSONDecodeException`; other non-JSON lines are skipped (see [Transport Layer → Line framing](./feature-transport-layer.md#line-framing-and-back-pressure-026))
  - Stderr piped only for a `stderrCallback`, otherwise inherited by the JVM; piped lines framed as the Python SDK frames them, with per-line exception isolation (a throwing user callback does not kill the read loop)
  - Spawn failures: only a missing executable is `CLINotFoundException`; any other failure is `CLIConnectionException` with the cause chained
  - Bounded `close()`: 5 s for the write lock, 5 s for the CLI to exit after stdin EOF, SIGTERM then 5 s, SIGKILL then 5 s. An interrupt does not cut a step short: an interrupted caller still sends stdin EOF and waits out the grace period, and the flag is set again on return. Since 0.2.9, a CLI still alive after the grace period gets one `WARNING` before SIGTERM (`stoppedRunningCliWarning`): it names the pid and the grace period, says unfinished work such as a reply, a sub-agent or a background shell command was lost, and points to reading `ClaudeSDK.query()` to the end or `waitForBackgroundAgents(true)`. The SIGKILL fallback is logged at `FINE`
  - **Argument form** (since 0.2.9): every option value goes out as one `--flag=value` argument (`flagWithValue`), so a value that begins with dashes (a system prompt, a model name, a directory) is never read as a flag of its own; only the fixed `stream-json` values stay separate. The exceptions are two-argument on purpose: `--settings` (Claude Code 2.0.69 and earlier ignore `--settings=<value>`; a value starting with `-` can only be a path and gets a `./` prefix), the `--mcp-config` JSON built from a server map, and a `String`/`Path` `mcpServers` or an `extraArgs` value that does not begin with `-` (`flagAndValue`; `extraArgs` may name a flag declared without a value, and the CLI rejects `--flag=value` for those). A null value for a flag that needs one (`SystemPromptCustom.prompt`, `SystemPromptFile.path`, a plugin path) throws `CLIConnectionException` naming the flag
  - **Sandbox merge** (since 0.2.9): with `sandbox` set, the option is merged over the `sandbox` block of `settings` key by key (`mergeSandboxSettings`) rather than replacing it. Nested objects merge, except `ripgrep` and `network.tlsTerminate`, which are replaced whole; `filesystem.denyRead`, `filesystem.denyWrite`, `network.deniedDomains`, `credentials.files` and `credentials.envVars` are combined (settings entries first, repeated strings dropped); every other key the option sets wins. `filesystem.disabled: true` and the `settings` proxy ports are dropped when they would undo the option. `extraArgs` `"settings"` stands in for a null `settings` and is then never sent as a second `--settings` flag
  - `--continue` is sent only without a `sessionStore` (since 0.2.9): with one, a session the store has was already rewritten to `--resume` by [SessionResume](#sessionresume-internal), and a store with nothing to continue starts a fresh session instead of the CLI continuing a local transcript the store never saw
  - Automatic process cleanup
  - **JVM shutdown hook**: a static `ConcurrentHashMap.newKeySet()` tracks every spawned `Process`; a `Runtime.addShutdownHook` registered at class init calls `destroy()` on each live child so stray `claude` subprocesses do not leak when the parent JVM exits before `close()`. Mirrors the Python SDK's `atexit` handler.
- **Implementation Details**:
  - Uses ProcessBuilder for subprocess management
  - Dedicated thread for stdout reading (virtual on Java 21+)
  - BufferedReader with line-based parsing
  - Jackson for JSON serialization/deserialization

**Design Pattern**: Subprocess Management + Buffered I/O

### 5. MCP (Model Context Protocol) Support

#### SdkMcpServer
- **Purpose**: In-process MCP server for custom tools
- **Advantages over external servers**:
  - No IPC overhead (same process)
  - Simpler deployment
  - Easier debugging
  - Direct access to application state
- **Features**:
  - Tool registration and execution
  - Automatic schema generation from @Tool annotations
  - CompletableFuture-based async execution
  - Server info, and `initialize` version negotiation over
    `2025-11-25` / `2025-06-18` / `2024-11-05`
  - Typed `@Tool` parameter schemas (`ToolSchemas`): one binding per Java type
    drives both the published schema and the argument conversion, so a schema
    never admits arguments the method cannot receive
  - One session per connection (`openSession()`): tools and schemas are
    shared, while the calls in flight, their cancellation and `close()` are per
    client
  - MCP protocol messages (`initialize`, `ping`, `tools/list`, `tools/call`)
  - Argument validation against each tool's `inputSchema`, compiled once when
    the server is constructed
  - Cancellation: `notifications/cancelled` settles the pending call and
    signals the handler
- **Message classification**: a `method` with an `id` is a request and is
  answered; a `method` without one is a notification and is *never* answered,
  as JSON-RPC requires — the enclosing control request is acknowledged
  instead. A message with no `method` is a response, or junk, and is ignored:
  this server sends the CLI no requests, so nothing arriving that way is its
  to match.
- **Failure classification**: everything a `tools/call` can run into is a
  *tool execution error* — a result carrying `isError: true` — including an
  unknown tool, a schema-invalid argument and a handler that threw. A JSON-RPC
  error is reserved for what a *model* never causes and never sees: an
  unimplemented method (`-32601`), malformed `params` (`-32602`), and a call
  the CLI cancelled (`-32800`). An `isError` result reaches the model as tool
  output it can read and correct; a JSON-RPC error says the request could not
  be processed at all.
- **Fail-closed validation**: each `inputSchema` is checked against its own
  dialect's meta-schema at construction, and a tool whose schema does not pass
  is logged and made uncallable. The validator would otherwise accept a
  malformed schema and mis-validate against it — `{"type": "bogus"}` matches
  nothing, `"properties": "a string"` is ignored — so a handler would run on
  arguments nobody checked, or every call would fail citing the wrong thing.

#### McpMessageHandler
- **Purpose**: the seam `McpSdkServerConfig` actually holds, so an application
  can serve MCP itself — resources, prompts, completions, or an adapter over a
  third-party MCP library — instead of using `SdkMcpServer`.
- **Contract**: `handleMessage` returns the JSON-RPC response for a request and
  `null` for anything that expects no reply. `close()` means "the connection
  using you is going away", not "shut down": one handler can serve more than
  one client, so it must be idempotent and stay usable.
- **Per-client sessions**: each client calls `openSession()` once per server
  when it starts, routes that server's messages to the handler returned, and
  closes that handler when it shuts down. The default returns `this`;
  `SdkMcpServer` returns a fresh session, so concurrent clients sharing one
  server cannot collide on JSON-RPC ids, cancel each other's calls, or fail
  each other's calls on close.

#### ToolCallContext
- **Purpose**: lets a running tool see that its call was cancelled.
- **Why it must exist**: `CompletableFuture.cancel(true)` does not interrupt a
  running task — it completes the future and leaves the work going. Without an
  explicit signal, cancelling would stop the *wait* but not the *work*, and a
  tool with side effects would keep applying them after the CLI gave up.

#### SdkMcpTool
- **Purpose**: Tool definition and execution wrapper
- **Creation Methods**:
  - `SdkMcpTool.create()` - Programmatic creation
  - `@Tool` annotation - Declarative creation
- **Features**:
  - Generic type parameter for input
  - CompletableFuture-based async execution
  - JSON Schema for input validation
  - Automatic parameter extraction

**Design Pattern**: Command + Factory + Annotation Processing

### 6. SessionStore Subsystem

#### SessionStore (Adapter Protocol)
- **Purpose**: Mirror session transcripts to external storage (S3, Postgres, Redis, custom backends) so sessions are durable beyond local disk and resumable across hosts.
- **Required methods**: `append(SessionKey, List<SessionStoreEntry>)`, `load(SessionKey)`.
- **Optional methods** (with `implements*()` capability probes): `listSessions`, `listSessionSummaries`, `delete`, `listSubkeys`.
- **Sync + Async API**: every method has a `*Async` (`CompletableFuture`) variant. Adapters with native non-blocking clients (AWS SDK v2 async, R2DBC, Lettuce reactive) override the `*Async` methods directly to avoid a thread hop. The default executor is configured via `SessionStoreExecutor` (one thread per task; virtual on Java 21+, daemon platform threads otherwise).

**Design Pattern**: Adapter + Capability Negotiation + Dual-API (Sync/Async)

#### TranscriptMirrorBatcher (internal)
- **Purpose**: Buffer `transcript_mirror` frames the CLI emits on stdout and flush them to `store.appendAsync(...)`.
- **Key behaviors**:
  - Eager flush thresholds: `MAX_PENDING_ENTRIES=500`, `MAX_PENDING_BYTES=1 MiB`.
  - Explicit flush before each `result` message and at end-of-stream / close.
  - Coalesces frames per `filePath` so each unique file gets one `append` call per flush.
  - Bounded retry: `MIRROR_APPEND_MAX_ATTEMPTS=3` attempts with `[200ms, 800ms]` backoff. Timeouts are not retried (in-flight call may still land).
  - Strictly FIFO drains: each drain is chained behind every earlier one, so eager drains and explicit flushes append in enqueue order.
  - Bounded completion: `flush()` and `close()` always complete within `flushTimeoutMs()` (append timeout × attempts + backoff, 181 000 ms by default); past that the future completes anyway and the drain carries on in the background.
  - Frames whose path falls outside the configured `projectsDir` are dropped with a warning.
  - Failures surface as `MirrorErrorMessage` in the consumer's stream — never block the conversation.

**Design Pattern**: Producer-Consumer Buffer + Retry with Exponential Backoff

#### SessionResume (internal)
- **Purpose**: Materialize a stored session into a temp `CLAUDE_CONFIG_DIR` so the CLI subprocess can resume from local disk.
- **Flow**:
  1. Load entries via `store.loadAsync()` (or pick the most-recently-modified non-sidechain session for `continueConversation`). When the store has nothing to resume or continue, nothing is materialized; since 0.2.9 the transport then leaves out `--continue`, so `continueConversation` starts a fresh session.
  2. Write JSONL to a temp directory laid out like `~/.claude/`.
  3. Copy `.credentials.json` (with `refreshToken` redacted to prevent token consumption from the temp dir) and `.claude.json`. On macOS, when no `CLAUDE_CONFIG_DIR`, `ANTHROPIC_API_KEY` or `CLAUDE_CODE_OAUTH_TOKEN` is set, the login is read from the Keychain instead (`security find-generic-password`), as in the Python SDK. This copy is what CLIs that predate `CLAUDE_SECURESTORAGE_CONFIG_DIR` fall back to.
  4. Materialize subagent transcripts and `.meta.json` sidecars when the store implements `listSubkeys`.
  5. Spawn the CLI with `CLAUDE_CONFIG_DIR=<temp dir>` (`applyMaterializedOptions`, which also sets `resume` and clears `continueConversation`). Since 0.2.9 it also sets `CLAUDE_SECURESTORAGE_CONFIG_DIR`, so the CLI looks up its login in the OS credential store under the caller's config dir rather than the temp one. Precedence: a `CLAUDE_SECURESTORAGE_CONFIG_DIR` in `options.env` is left alone; otherwise a `CLAUDE_CONFIG_DIR` in `options.env` is used (`""` if its value is null); otherwise an inherited `CLAUDE_SECURESTORAGE_CONFIG_DIR` is left to pass through; otherwise the inherited `CLAUDE_CONFIG_DIR` is used, or `""` (the default entry) when that is unset. A variable in `options.env` beats an inherited one, so an inherited value cannot select a different account's login.
  6. Cleanup on disconnect with retry on transient Windows AV/indexer locks.

**Design Pattern**: Materialized View + Retry Cleanup

#### SessionStoreValidation (internal)
- **Purpose**: Pre-flight option checks before subprocess spawn. Rejects invalid combinations with `IllegalArgumentException`:
  - `continueConversation + sessionStore` requires `store.implementsListSessions()`.
  - `sessionStore + enableFileCheckpointing` is rejected (checkpoints are local-only).

**Design Pattern**: Fail-Fast Validation

#### SessionStoreConformance (public testing helper)
- **Location**: `in.vidyalai.claude.sdk.testing.SessionStoreConformance`
- **Purpose**: Framework-agnostic 14-contract behavioral test suite for `SessionStore` adapters. Uses plain `AssertionError` so it works under any test framework (JUnit, TestNG, Spock, plain `main`).

**Design Pattern**: Contract Testing

## Design Patterns

### 1. Sealed Interfaces (Pattern Matching)
Used extensively for type-safe message handling:

```java
sealed interface Message permits UserMessage, AssistantMessage,
    SystemMessage, TaskStartedMessage, TaskProgressMessage,
    TaskNotificationMessage, TaskUpdatedMessage, MirrorErrorMessage,
    HookEventMessage, ResultMessage, StreamEvent, RateLimitEvent {}

// Usage with pattern matching
switch (message) {
    case UserMessage u -> handleUser(u);
    case AssistantMessage a -> handleAssistant(a);
    case ResultMessage r -> handleResult(r);
    case MirrorErrorMessage m -> handleMirrorError(m);
    case HookEventMessage h -> handleHookEvent(h);
    case SystemMessage s -> handleSystem(s);
    case StreamEvent e -> handleStreamEvent(e);
    // ... task and rate-limit cases
}
```

**Benefits**:
- Exhaustive pattern matching at compile time
- No default case needed
- Type safety guaranteed
- Clear type hierarchy

### 2. Builder Pattern
Used for configuration objects:

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-4-5")
    .maxTurns(10)
    .permissionMode(PermissionMode.ACCEPT_EDITS)
    .build();

// Modify existing options
ClaudeAgentOptions modified = options.toBuilder()
    .maxTurns(20)
    .build();
```

**Benefits**:
- Readable configuration
- Optional parameters
- Immutable objects
- Chainable API

### 3. Facade Pattern
ClaudeSDK provides simplified interface:

```java
// Simple facade
List<Message> messages = ClaudeSDK.query("Hello");

// Hides complexity of:
// - Transport creation
// - QueryHandler setup
// - Message parsing
// - Resource cleanup
```

**Benefits**:
- Simple API for common cases
- Hides internal complexity
- Single entry point

### 4. Virtual Threads (Concurrency)
Leverages Project Loom for lightweight concurrency where the runtime offers it.

The SDK compiles against Java 17, where `Thread.ofVirtual()` does not exist, so
every thread and executor is created through `internal.Threads`. It resolves the
Java 21 entry points reflectively once, into `static final` method handles, and
falls back to named daemon platform threads when they are absent:

```java
// Background reader thread
Thread reader = Threads.start("ClaudeSDK-Reader-", () -> readLoop());

// Executor for control protocol
ExecutorService executor = Threads.newSingleThreadExecutor("ClaudeSDK-Reader-");
```

Thread names are identical on both paths, so thread dumps read the same way
regardless of runtime. Set `-Dclaude.sdk.virtualThreads=false` to force the
platform path on any JDK.

**Benefits on Java 21+**:
- Lightweight threads (thousands possible)
- Blocking I/O without thread pool exhaustion
- Simpler async code
- Better resource utilization

**On Java 17-20**: the same code runs on daemon platform threads. The executors
stay *unbounded* rather than becoming fixed pools — `QueryHandler`'s control
executor parks a thread for the duration of an SDK MCP tool call, and the
cancellation that ends it arrives as a separate task, so a bounded pool would
deadlock. The cost is an OS thread per in-flight control request instead of a
virtual one.

### 5. CompletableFuture (Async Operations)
Used for async callbacks and control protocol:

```java
// Permission callback
CompletableFuture<PermissionResult> future =
    canUseTool.apply(toolName, input, context);

// Control protocol request/response
CompletableFuture<ControlResponse> response =
    sendControlRequest(request);
```

**Benefits**:
- Non-blocking operations
- Composable async chains
- Error handling
- Timeout support

## Data Flow

### Query Execution Flow

```
User Code
    │
    ├─► ClaudeSDK.query(prompt, options)
    │       │
    │       ├─► Validate options
    │       ├─► Create Transport
    │       ├─► Create QueryHandler
    │       │       │
    │       │       ├─► Start reader thread
    │       │       └─► Process messages
    │       │               │
    │       │               ├─► Parse JSON
    │       │               ├─► Handle control protocol
    │       │               ├─► Invoke hooks
    │       │               ├─► Check permissions
    │       │               └─► Add to message queue
    │       │
    │       └─► Collect messages
    │               │
    └─────────────► Return List<Message>
```

### Interactive Client Flow

```
User Code
    │
    ├─► ClaudeSDKClient.connect()
    │       │
    │       ├─► Create Transport
    │       ├─► Create QueryHandler
    │       ├─► Start reader thread
    │       └─► Initialize (control protocol handshake)
    │
    ├─► client.sendMessage("Hello")
    │       │
    │       └─► Write to transport stdin
    │
    ├─► client.receiveResponse()
    │       │
    │       └─► Iterator reads from message queue
    │               │
    │               ├─► Blocks until message available
    │               ├─► Returns messages until ResultMessage
    │               │     (waitForBackgroundAgents: until the CLI reports idle)
    │               └─► Auto-closes iterator
    │
    └─► client.close()
            │
            ├─► Close QueryHandler (a receive loop still running ends, no error)
            ├─► Close Transport
            │       ├─► stdin EOF, wait up to 5 s for the CLI to exit
            │       └─► still running: log one WARNING, SIGTERM, then SIGKILL
            └─► Cleanup resources
```

### Hook Invocation Flow

```
QueryHandler.initialize()
    │
    └─► Registers each callback under an ID ("hook_0", "hook_1", ...) and
        sends the matchers in the initialize request:
            "hooks": {"PreToolUse": [{"matcher": "Bash", "hookCallbackIds": ["hook_0"],
                                      "timeout": 30, "onFailure": "block"}], ...}

CLI Process
    │
    ├─► Matches the event against those matchers itself
    │
    └─► Sends one control request per matched callback via stdout
            │
            └─► {"type": "control_request", "request_id": "...",
                 "request": {"subtype": "hook_callback", "callback_id": "hook_0",
                             "input": {...}, "tool_use_id": "..."}}

QueryHandler (one thread per control request)
    │
    ├─► Look up the callback by callback_id (unknown ID → error response)
    ├─► Read input into its HookInput record (raw() keeps every key sent)
    ├─► Call it with HookContext(toolUseId) and wait for its future
    │       │
    │       └─► No SDK-side deadline: the CLI enforces the matcher's timeout and
    │           sends control_cancel_request, which cancels the future; no reply
    │
    └─► Send hook response via stdin
            │
            ├─► {"type": "control_response",
            │    "response": {"subtype": "success", "request_id": "...",
            │                 "response": {...HookOutput.toMap()...}}}
            │
            └─► Callback threw, or returned a null future or null output:
                {"type": "control_response",
                 "response": {"subtype": "error", "request_id": "...", "error": "..."}}
```

### Control Request Failure Handling

Every inbound `control_request` is handled on its own thread, submitted
with `ExecutorService.submit(...)` — whose `Future` nothing reads. So a
`Throwable` escaping the handler used to disappear without a trace, and because
the CLI blocks until it receives the matching `control_response`, the run hung
with no diagnostic on either side.

`handleControlRequest` therefore catches `Throwable`, not `Exception`. Any
failure is logged (at `WARNING` for an ordinary exception, `SEVERE` for an
`Error`) and answered with an error control response so the CLI is never left
waiting; a genuine `Error` is then rethrown rather than swallowed. A request
that arrives with no recoverable `request_id` can only be logged, since there
is nothing to answer.

This is not theoretical. A stale IDE-compiled class carrying an "unresolved
compilation problem" `Error` made every SDK MCP control request hang silently
until this catch was widened.

### Cancelled Control Requests

The CLI can abandon a control request it sent, for example when a turn is
interrupted, by sending `control_cancel_request` with the same `request_id`.
`QueryHandler` keeps each handler it submits in a map keyed by `request_id`;
the handler removes its own entry when it finishes, so a cancel that arrives
late, or names an unknown id, does nothing. On a cancel it:

1. cancels the `CompletableFuture` the user callback returned (hook,
   `canUseTool`, or the SDK MCP server's response), so code composed on it can
   stop. For an SDK MCP tool call, `SdkMcpServer` reacts to that by cancelling
   the call's `ToolCallContext`, as `notifications/cancelled` does;
2. interrupts the handler thread, which also reaches a callback that blocks its
   own thread; and
3. writes no `control_response`: the CLI is no longer waiting for one.

A request ends exactly one way, answered or cancelled, settled by one
compare-and-set. A handler that loses the race drops its response, and a cancel
that loses it does nothing, so a cancel never interrupts a response halfway
through being written to stdin. This matches the Python SDK, which cancels the
handler's task and skips the response.

`close()` does the same for every inbound request still being answered, at
once, without answering any of them. Before 0.2.6 it waited up to 5 seconds
for them first.

### Stdin Lifecycle and the End of a Run

> **`controlExecutor` must stay thread-per-task.** An SDK MCP tool call parks
> its control thread until the tool answers, and the `notifications/cancelled`
> that ends it arrives as a *separate* control request. Under any bounded pool
> that cancellation would queue behind the very call it exists to cancel, and
> deadlock. No test would catch it — a fixed pool of two passes everything.

When hooks, SDK MCP servers, or a `canUseTool` permission callback are registered, the control protocol needs stdin open for as long as the CLI may still call back, so `QueryHandler.streamInput()` waits for **the end of the run** before calling `transport.endInput()`. All three are served the same way — the CLI writes a `control_request` and blocks until the SDK writes the matching `control_response` to stdin — so all three count as bidirectional needs (`hasBidirectionalNeeds()`). Without any of them, stdin closes as soon as the prompts are written. Closing too early is not benign, and the close cannot simply be deferred to `close()` either: the CLI in stream-json mode exits **only** on stdin EOF, so that would hang a one-shot `query()` forever.

**A stream that writes no prompt** (since 0.2.9). Resuming a session whose tool call a hook deferred sends no prompt: the CLI reruns the deferred call on its own, and that rerun needs the app's hooks, `canUseTool` and SDK MCP servers. So when `streamInput()` ends having written nothing, it waits only if the CLI reports a run under way (`cliHasRunUnderWay()`): the latest `session_state_changed` state is `running` or `requires_action`, or, before any such frame has been read, the `initialize` response has `resumes_deferred_tool: true` or one of those states as its `session_state`. It then sets `waitsWithoutPrompt`, which lets **any** `idle` end the run, since no result for a prompt of ours will arrive. With no run reported, stdin closes at once, as before. Python also adds `--await-initialize` automatically, but only for its bundled CLI; the Java SDK ships no CLI and never adds it, so a caller on Claude Code 2.1.261 or later passes it as `extraArgs` `"await-initialize"` with a null value.

The subtlety is that **a `result` frame ends one turn, not the run**. A background subagent keeps running past it, and when it finishes, its completion wakes the parent for a follow-up turn. That turn's hook, permission and SDK MCP requests need stdin too. Closing too early made those requests fail with `"Stream closed"` and — more quietly — skipped `PreToolUse` hooks, so built-in tools ran with no callback and deny-gate hooks stopped gating.

`QueryHandler` decides when the run is over from two sources.

**1. The CLI's session state (primary).** The transport sets `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` on the CLI process (unless the caller's `options.env` or the inherited environment already names it, in any letter case). A CLI that honors it sends `system` / `session_state_changed` frames marked `sdk_host_only: true`: it stays `running` while a background agent is live or its completion is still owed a turn, `requires_action` while it waits on the host, and reports `idle` once no further turn is owed. The reader tracks the latest state and **drops frames marked `sdk_host_only`** before they reach the consumer, except with `readUntilIdle` (`waitForBackgroundAgents`), where they stay on the queue for `receiveResponse()` and only `receiveMessages()` skips them. Unmarked frames — sent because the caller opted in with `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS` — drive the run end the same way and are passed through.

**2. The task ledger (fallback, and a guard).** `QueryHandler` keeps a ledger of in-flight tasks, populated from `system` task lifecycle frames:

```
system: task_started (task_type ∈ DEFERRING_TASK_TYPES)  ─►  add task_id
system: task_notification                                ─►  remove task_id
system: task_updated (patch.status ∈ TERMINAL_TASK_STATUSES) ─► remove task_id
```

The run-end rules, all under one `runLock`:

```
result frame
    ├─ state is null (CLI sends none) or "idle", or no bidirectional needs
    │      └─ ledger empty      ─►  end the run  ─►  endInput()
    │      └─ ledger non-empty  ─►  keep stdin open (log at FINE)
    ├─ state is "requires_action" ─►  wait (a request is being answered)
    └─ state is "running"         ─►  wait, and arm the run-end ceiling

session_state_changed
    ├─ "idle" after a result  ─►  end the run, unless the ledger is non-empty
    ├─ "idle" before a result ─►  nothing (the prompt's run has not produced a result yet),
    │                             unless streamInput wrote no prompt (waitsWithoutPrompt): end the run
    ├─ "requires_action"      ─►  reopen the run if it had ended; stop the ceiling
    └─ "running" (or other)   ─►  reopen the run if it had ended; restart the ceiling if past a result
```

Some hosts send `idle` just *before* the result; the result then ends the run. A CLI that sends no state at all (older CLIs, and Claude Code 2.1.283, which does not yet honor `CLAUDE_CODE_SDK_READS_SESSION_STATE`) leaves the state `null`, so the first result with an empty ledger ends the run — the pre-0.2.3 behavior.

**The run-end ceiling.** The CLI's own background-wait ceiling only starts counting once stdin is closed, so without a bound of its own, work that never finishes would hold `running` — and stdin — open forever. After a result with the CLI still reporting `running`, `QueryHandler` starts a sleeper on a thread from `Threads`; if no new turn starts before it wakes, it ends the run. The duration is `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`, read the way the CLI will see it — `options.env` first, then the process environment — with `0` meaning no limit, anything that is not a non-negative integer falling back to the CLI's default of 600000 ms (10 minutes), and values past `Integer.MAX_VALUE` ms (~24.8 days) clamped to it. The ceiling counts only the wait **between** turns:

- A main-thread `assistant` or `stream_event` frame (`parent_tool_use_id == null`) marks a turn under way: the ceiling stops, and the run reopens even if the ceiling had already ended it. A subagent's own messages do **not** stop it — they are the very work it bounds.
- A result restarts it; so does `running` arriving after a result.
- `requires_action` stops it until the `running` that follows.
- A tracked agent still in flight when it fires is not cut off; the ceiling starts over once the ledger empties.

Each sleeper carries a generation number, and clearing or re-arming the ceiling bumps it and interrupts the sleeper, so a sleeper that wakes late stands down.

**Reopening.** Ending the run completes a `CompletableFuture`; work the CLI takes up afterwards (a finished background task waking it) swaps in a fresh one, so a waiter that has not yet started waiting — `streamInput`, still writing prompts — waits for the new work too. Each prompt `streamInput` writes owes a run of its own: before writing it, the run is reopened and "result received" reset, so a multi-message prompt waits for its *last* prompt's run rather than the first one's. Once stdin is closed, or the reader has exited, the run is final and stays ended, and no ceiling is armed for frames that arrive while the CLI winds down. `close()` and the reader's `finally` block both end the run, so the waiter can never hang.

There is no other timeout on the wait. Java previously also capped it at `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` (60 s), which cut off any background agent running over a minute; that cap is gone, and `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` now only sets the `initialize` timeout.

`DEFERRING_TASK_TYPES` is `{"local_agent", "local_workflow"}`. The exclusions are deliberate, not oversights: background shells (`local_bash`) and monitors run indefinitely by design, and teammates stay `running` for their whole lifetime, so none of them reliably reaches a terminal status. Tracking one would withhold the close *forever* rather than briefly — and with no process exit, not even the reader's `finally` would run. Anything added to this set must be a type that reliably terminates.

`background_tasks_changed` frames are ignored in both directions. That payload is the live *background* set, but a subagent is registered in the foreground and only flips to backgrounded later without a second `task_started` — so narrowing against it would drop exactly the agent this ledger exists to protect, and widening from it could admit an id no later frame ever clears.

Known limitation: from a CLI that reports no session state, a result for an earlier prompt of a multi-message prompt iterator still ends the run even when a later prompt is already queued CLI-side, so control requests from that later turn can find stdin closed. Single-message and string prompts, the common one-shot shapes, are fully covered.

### Reading until idle (`waitForBackgroundAgents`)

The run-end machinery above decides when *stdin* closes. `ClaudeSDKClient` never closes stdin between prompts, so for the client the question is a different one: where `receiveResponse()` should stop. By default it stops at the first `ResultMessage`, which leaves a background sub-agent's follow-up turn for the next read, or loses it to `disconnect()`. Since 0.2.9, `waitForBackgroundAgents(true)` moves that stop to the point where the CLI reports `idle`.

`ClaudeSDKClient.connect()` passes the option to `QueryHandler` as `readUntilIdle`; `ClaudeSDK.query()` always passes `false`. With it on:

- **Frames.** The reader keeps the `sdk_host_only` `session_state_changed` frames on the queue. `receiveMessages()`'s iterator skips them (`isHostOnlyFrame`), so they never reach the app; `receiveResponse()` consumes them without yielding them.
- **Consumer-side state.** `receiveFrame(deadline, stop)` takes the next raw frame off the queue. It waits on a `messageArrived` condition rather than a blocking take, so a deadline or a stop check never takes a frame it then cannot return. As it hands each frame over it updates `consumedSessionState`, the state as of the last frame the *consumer* took, not the reader's position, which runs ahead. Once the handler is closed it returns `null`, which is how `disconnect()` inside the loop ends the response without an error.
- **Prompt accounting.** `trackPrompt()` gives each user message a `uuid` and adds it to `pendingPrompts`. A result removes the prompts it names in `user_message_uuids` (or `user_message_uuid`). For a CLI whose results name no prompts, each result the app's own prompt started (no `origin`, or origin kind `human`) answers the oldest one, and an `idle` with no prompt written since the last answer clears them all. A `command_lifecycle` frame reporting a prompt `completed`, `cancelled` or `discarded` marks it to be dropped at the next result or `idle`, so a prompt the CLI dropped (say, blocked by a `UserPromptSubmit` hook) does not end every later response at its first result.

`ClaudeSDKClient.UntilIdleIterator` drives the wait. It ends:

- at the first result, if the CLI reports no session state at all;
- at a result that answers one of this call's prompts while another prompt is unanswered or queued (`queued_turn_count > 0`); that one is the next call's;
- at a result or an `idle` read between turns, once the CLI is idle. Other frames never end it, even while the state reads `idle`;
- 5 seconds (`idleResultGrace`) after an `idle`, if this call's own prompt has not started a turn by then, or if an `idle` arrives inside a turn and its result does not follow (some CLI versions send `idle` just before the result);
- after `interrupt()`, at an `idle` with no prompt outstanding, even with no result read;
- when a later prompt is sent, once this call has read its own answer;
- at the end of the stream, or when the client disconnects;
- when `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` (`QueryHandler.runEndCeiling`, the same value and default as the run-end ceiling) passes between turns. The clock restarts at each result, at each `running` and when the last tracked background agent finishes. It is off during a turn (a `system`/`init` frame, or a main-thread `assistant` or `stream_event` frame, opens one), while the state is `requires_action`, and while a background agent or workflow in the task ledger is running.

Each step runs when the next message is asked for, as a Python generator's would, so what the loop body does with a message (send another prompt, call `interrupt()`) is seen before the iterator decides whether that message ended the response, and the time the body spends does not count against a deadline. Background shells are not in the ledger and Claude Code does not report itself busy for them, so they are not waited for.

## Concurrency Model

### Thread Architecture

The SDK uses a multi-threaded architecture (virtual threads on Java 21+, daemon platform threads on 17-20):

1. **Main Thread**: User's application thread
2. **Reader Thread**: Reads from CLI stdout
3. **Control Executor**: Thread pool for async control protocol operations
4. **Streaming Executor**: Optional thread for streaming input messages
5. **Hook Executors**: One thread per in-flight hook or tool call

### Thread Safety

- **AtomicBoolean**: Used for connection and closed state
- **Volatile**: Used for visibility of QueryHandler and Transport
- **Synchronization**: Used for connect() to prevent race conditions
- **BlockingQueue**: Thread-safe, bounded message queue; a full queue blocks the producer (back-pressure) rather than dropping
- **ConcurrentHashMap**: Thread-safe control request tracking

### Resource Management

All resources implement AutoCloseable:

```java
try (ClaudeSDKClient client = ClaudeSDK.createClient()) {
    // Use client
} // Automatic cleanup: QueryHandler, Transport, Executors
```

## Type System

### Message Type Hierarchy

```
Message (sealed interface)
    ├── UserMessage (record)
    ├── AssistantMessage (record)
    │       └── content: List<ContentBlock>   (sealed interface)
    │               ├── TextBlock
    │               ├── ThinkingBlock
    │               ├── ToolUseBlock
    │               ├── ToolResultBlock
    │               ├── ServerToolUseBlock
    │               ├── ServerToolResultBlock
    │               ├── ImageBlock        - PDF page render
    │               ├── DocumentBlock     - whole PDF
    │               └── UnknownBlock      - forward-compat fallback
    ├── SystemMessage (record)
    │       └── initData() → SystemInitData (typed "init" payload)
    ├── ResultMessage (record)
    │       └── modelUsage: Map<String, ModelUsage>
    └── StreamEvent (record)
```

Both sealed hierarchies are exhaustive-`switch` friendly, which means adding a member is a deliberate source-breaking event for callers. `ContentBlock` gained three members in 0.1.20; `UnknownBlock` exists so that *unmodelled* types no longer require an SDK change at all — the parser preserves them whole and logs once per type instead of throwing.

### Configuration Types

```
ClaudeAgentOptions
    ├── PermissionMode (enum)
    ├── ToolsPreset (record)
    ├── SystemPromptPreset (record)
    ├── SdkBeta (enum)
    ├── SettingSource (enum)
    ├── SandboxSettings (record, builder())
    │       ├── network: SandboxNetworkConfig (record, builder())
    │       │       └── tlsTerminate: SandboxTlsTerminateConfig (record)      - since 0.2.9
    │       ├── ignoreViolations: SandboxIgnoreViolations (command pattern → substrings)
    │       ├── filesystem: SandboxFilesystemConfig (record)                  - since 0.2.9
    │       ├── credentials: SandboxCredentialsConfig (record)                - since 0.2.9
    │       │       ├── files: List<SandboxCredentialFileEntry> (record)
    │       │       ├── envVars: List<SandboxCredentialEnvVarEntry> (record)
    │       │       │       (both: mode SandboxCredentialMode {DENY, MASK},
    │       │       │        onExtractNoMatch SandboxExtractNoMatch {WARN, DENY, ERROR},
    │       │       │        decode SandboxCredentialDecode {JWT})
    │       │       ├── awsPairs: List<SandboxAwsPair> (record)
    │       │       └── sigv4: SandboxSigv4Config (record)
    │       │               (streaming / presigned / sigv4a: SandboxSigv4Handling {DENY, PASSTHROUGH})
    │       └── ripgrep: SandboxRipgrepConfig (record)                        - since 0.2.9
    ├── ThinkingConfig (sealed interface)
    │       ├── ThinkingConfigAdaptive (record)
    │       ├── ThinkingConfigEnabled (record)
    │       └── ThinkingConfigDisabled (record)
    ├── McpServerConfig (sealed interface)
    │       ├── McpStdioServerConfig
    │       ├── McpSseServerConfig
    │       ├── McpHttpServerConfig
    │       └── McpSdkServerConfig
    ├── HookEvent (enum) - 10 events
    ├── HookMatcher (record)
    └── AgentDefinition (record)
```

### Permission Types

```
PermissionResult (sealed interface)
    ├── PermissionResultAllow (record)
    └── PermissionResultDeny (record)
            ├── message: String   (blank → "Permission to use <tool> has been denied." on the wire, since 0.2.9)
            └── interrupt: boolean

ToolPermissionContext (record)       - canUseTool's third argument
    └── autoModeUnchecked: boolean   (since 0.2.9; see askWhenAutoModeCannotCheck)
```

### Hook Types

```
HookInput (sealed interface)          - every input: promptId, effort (HookEffort)
    ├── PreToolUseHookInput
    ├── PostToolUseHookInput             - durationMs
    ├── PostToolUseFailureHookInput      - durationMs
    ├── UserPromptSubmitHookInput
    ├── StopHookInput                    - backgroundTasks, sessionCrons
    ├── SubagentStopHookInput            - backgroundTasks, sessionCrons
    ├── SubagentStartHookInput
    ├── PreCompactHookInput
    ├── NotificationHookInput
    └── PermissionRequestHookInput

HookOutput (class, builder)
    └── hookSpecificOutput: HookSpecificOutput (sealed interface, 21 records)
            ├── one per HookEvent that takes event-specific output
            │   (PreToolUse, PostToolUse, PostToolUseFailure, UserPromptSubmit,
            │    Notification, SubagentStart, PermissionRequest, Stop, SubagentStop)
            └── outputs for events HookEvent does not list yet
                (SessionStart, UserPromptExpansion, PostToolBatch, PermissionDenied,
                 Pre/PostModelSwitch, Elicitation, ElicitationResult, CwdChanged,
                 FileChanged, WorktreeCreate, MessageDisplay)
```

`HookSpecificOutput` is serialized polymorphically on `hookEventName`. Records
for events a callback cannot yet register for are typed for parity with the
Python and TypeScript SDKs.

## Dependencies

### Runtime Dependencies

1. **Jackson** (2.21.0)
   - `jackson-databind` - JSON serialization/deserialization
   - `jackson-annotations` - JSON annotations
   - Purpose: Parse CLI JSON messages, serialize control protocol

2. **JSpecify** (1.0.0)
   - Nullability annotations (`@Nullable`, `@NonNull`)
   - Purpose: Better null safety and IDE support

3. **networknt json-schema-validator** (2.0.4)
   - Purpose: Validate SDK MCP tool arguments against a tool's declared
     `inputSchema` before the handler runs, as the MCP specification requires
     of servers
   - Pinned to the 2.x line deliberately: 3.x is built against Jackson 3
     (`tools.jackson`) and would place a second complete JSON stack beside the
     Jackson 2 above. 2.0.4 is the newest release that reuses our databind.
   - Its YAML schema reader is excluded (tool schemas arrive as parsed maps),
     as is a Surefire report formatter it declares compile-scope by mistake
   - Brings `slf4j-api` (2.0.17) transitively. The SDK logs through
     `java.util.logging` and ships **no** SLF4J binding — choosing one is the
     application's call. An application with no provider sees a one-time
     `No SLF4J providers were found` notice on stderr the first time it
     constructs an SDK MCP server; adding any binding removes it.

### Test Dependencies

1. **JUnit 5** (6.0.2)
   - Testing framework
   - Purpose: Unit and integration tests

2. **AssertJ** (3.27.7)
   - Fluent assertion library
   - Purpose: Readable test assertions

3. **Mockito** (5.21.0)
   - Mocking framework
   - Purpose: Mock dependencies in tests

### Build Dependencies

1. **Maven Compiler Plugin** (3.14.1)
   - Java 17 compilation (`<release>17</release>`) with the `-parameters` flag
   - Purpose: Preserve parameter names for @Tool annotation

2. **Flatten Maven Plugin** (1.7.3)
   - Resolves `${revision}` property
   - Purpose: CI-friendly versioning

3. **Templating Maven Plugin** (3.1.0)
   - Generate SdkVersion.java from template
   - Purpose: Inject version at build time

## Design Principles

1. **Type Safety**: Leverage Java's type system (sealed interfaces, records, enums)
2. **Immutability**: Configuration objects are immutable
3. **Thread Safety**: Document and enforce thread safety guarantees
4. **Resource Management**: AutoCloseable for proper cleanup
5. **Builder Pattern**: Fluent, readable configuration
6. **Fail Fast**: Validate early and throw meaningful exceptions
7. **Pattern Matching**: Use modern Java features for cleaner code
8. **Virtual Threads**: Lightweight concurrency on Java 21+, transparently
9. **Separation of Concerns**: Clear layer boundaries
10. **Extensibility**: Plugin system and custom transports

## Performance Considerations

1. **Virtual Threads**: Thousands of concurrent operations possible on Java 21+
2. **Buffered I/O**: Reduces system calls for subprocess communication
3. **Message Queue**: Configurable size to balance memory and throughput; a full queue slows the CLI down rather than losing messages
4. **Lazy Initialization**: QueryHandler created only when needed
5. **Resource Pooling**: Reuse ExecutorService across operations
6. **Direct Memory**: Jackson uses efficient buffer handling
7. **Minimal Copying**: Message objects use records (no defensive copying)

## Future Extensibility

The architecture supports future enhancements:

1. **Custom Transports**: Implement Transport interface for remote Claude Code
2. **Additional Message Types**: Add to sealed interface hierarchy
3. **New Hook Events**: Add to HookEvent enum
4. **Plugin System**: SdkPluginConfig for custom extensions
5. **Alternative Protocols**: Replace control protocol implementation
6. **Streaming Improvements**: Enhanced partial message support
7. **Caching**: Add caching layer between SDK and CLI
8. **Metrics**: Add telemetry and performance monitoring
