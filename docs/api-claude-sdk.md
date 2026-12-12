# ClaudeSDK API Reference

Static facade for simple queries and client creation.

## Class Overview

```java
public final class ClaudeSDK
```

Utility class providing static methods for common SDK operations.

## Query Methods

### query(String prompt)

```java
public static List<Message> query(String prompt)
```

Execute query with default options.

**Returns**: `List<Message>`

### query(String prompt, ClaudeAgentOptions options)

```java
public static List<Message> query(
    String prompt,
    ClaudeAgentOptions options
)
```

Execute query with custom options.

**Parameters**:
- `prompt` - The prompt
- `options` - Configuration options

**Returns**: `List<Message>`

**Throws**:
- `IllegalArgumentException` - If both canUseTool and permissionPromptToolName are set
- `CLIConnectionException` - Connection failed
- `ProcessException` - CLI process failed
- `QueryFailedException` - The run ended in an error result (`error_max_turns`, `error_max_budget_usd`, a resume refused by `resumeDropsTurn`), or, since 0.2.6, the calling thread was interrupted while waiting for messages. Carries the messages collected before it — see below. On an interrupt the cause is a `ClaudeSDKException` caused by the `InterruptedException`, the CLI is still shut down gracefully, and the interrupt flag is restored (before 0.2.6 an interrupt returned a truncated list).

### query(Iterator<Map<String, Object>> messageStream, ClaudeAgentOptions options)

```java
public static List<Message> query(
    Iterator<Map<String, Object>> messageStream,
    ClaudeAgentOptions options
)
```

Execute streaming query with multiple messages.

**Parameters**:
- `messageStream` - Iterator of message dictionaries
- `options` - Configuration options

**Returns**: `List<Message>`

**Throws**: same as above, including `QueryFailedException`.

Each message in the stream owes a run of its own: with hooks, a `canUseTool`
callback or SDK MCP servers configured, stdin stays open until the *last*
message's run has ended (see [When the query returns](#when-the-query-returns)).
With `verbatimPrompts(true)`, each message is written with `client_composed: true`,
on a copy; your maps are not modified.

An empty stream is how you resume a session whose tool call a hook deferred:
since 0.2.9, when the stream ends without a prompt but the CLI reports a run
under way (such as the deferred call it reruns on resume), stdin stays open
until that run ends, so your hooks and `canUseTool` are asked about the call.
See [Hooks → Resuming a deferred call](./feature-hooks.md#resuming-a-deferred-call).

### query(..., Transport transport)

```java
public static List<Message> query(String prompt, ClaudeAgentOptions options, Transport transport)
public static List<Message> query(Iterator<Map<String, Object>> messageStream,
                                  ClaudeAgentOptions options, Transport transport)
```

The same, over a custom [`Transport`](./feature-transport-layer.md#custom-transport)
instead of a spawned CLI subprocess (`null` selects the default). The SDK calls
its `connect()`, delivers the prompt over `write()`, and sends hooks, agents and
the other `initialize`-request settings through the control protocol.
Command-line options (model, cwd, permission mode, tools, `env`, …) are not
applied to a custom transport, and store-backed session resume is skipped.

### When the query returns

`query(...)` returns once the CLI's output ends, which happens after the SDK
closes the CLI's stdin. Without hooks, `canUseTool` or SDK MCP servers, stdin
closes as soon as the prompt is written. With any of them, the CLI may still
call back after a `result` — for example in the follow-up turn a finished
background subagent wakes — so the SDK keeps stdin open until the run ends:

- at `idle`, when the CLI reports session state;
- otherwise at the first `result` with no background task in flight;
- or, while the CLI keeps reporting `running`, after
  `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` (default 10 minutes, `0` = no limit)
  pass with no new turn.

With an empty prompt stream and any of those configured, stdin closes at once
unless the CLI reports a run under way; then any `idle` ends the wait, result
or not (since 0.2.9).

`ClaudeAgentOptions.waitForBackgroundAgents` has no effect here: it changes
only `ClaudeSDKClient.receiveResponse()`. Reading a `query(...)` to the end is
what lets background sub-agents finish. If Claude Code is still running when the
SDK has to close it (5 seconds after stdin is closed), for example because the
query was interrupted, it is stopped and, since 0.2.9, a `WARNING` is logged
saying that unfinished work was lost.

See [Architecture → Stdin Lifecycle](./architecture.md#stdin-lifecycle-and-the-end-of-a-run)
and [Agents → Background subagents and callbacks](./feature-agents.md#background-subagents-and-callbacks).

### Error results and partial messages

The CLI reports `error_max_turns` and `error_max_budget_usd` by emitting a
*complete* turn — assistant messages plus a final `ResultMessage` carrying the
subtype, cost and usage — and only then exiting non-zero, on purpose, for shell
consumers.

These collecting methods must either return a list or throw, so when that
happens they throw `QueryFailedException` and hand the collected messages back
on it. Nothing is lost:

```java
try {
    List<Message> messages = ClaudeSDK.query(prompt, options);
} catch (QueryFailedException e) {
    ResultMessage result = e.resultMessage();       // the final result, or null
    List<Message> partial = e.partialMessages();    // everything received first
    if (result != null && "error_max_budget_usd".equals(result.subtype())) {
        System.out.printf("Stopped after $%.4f%n", result.totalCostUsd());
    }
}
```

Catch it whenever you set `maxTurns` or `maxBudgetUsd` — reaching a cap you
configured is an expected outcome, not a crash. When you want the result's
payload (`subtype()`, `terminalReason()`, `apiErrorStatus()`, …) rather than
the collected messages, read it from the cause, which is a
[`ResultException`](./api-exceptions.md#resultexception).

The streaming APIs on [`ClaudeSDKClient`](./api-claude-sdk-client.md) never
needed this exception at all: they hand each message over as it arrives, and
`receiveResponse()` stops at the `ResultMessage` (or, with
`waitForBackgroundAgents(true)`, can yield several) — check its `isError()` and
`subtype()` directly. See
[Exceptions](./api-exceptions.md#queryfailedexception).

## Convenience Methods

### queryForText(String prompt, ClaudeAgentOptions options)

```java
public static String queryForText(
    String prompt,
    ClaudeAgentOptions options
)
```

Get only text content from assistant messages.

**Returns**: `String` - Combined text

### queryForResult(String prompt, ClaudeAgentOptions options)

```java
public static ResultMessage queryForResult(
    String prompt,
    ClaudeAgentOptions options
)
```

Get only the result message.

**Returns**: `ResultMessage` or null

## Client Factory Methods

### createClient()

```java
public static ClaudeSDKClient createClient()
```

Create client with default options.

**Returns**: `ClaudeSDKClient`

### createClient(ClaudeAgentOptions options)

```java
public static ClaudeSDKClient createClient(
    ClaudeAgentOptions options
)
```

Create client with custom options.

**Returns**: `ClaudeSDKClient`

## MCP Server Factory Methods

### createSdkMcpServer(String name, List<SdkMcpTool<?>> tools)

```java
public static McpSdkServerConfig createSdkMcpServer(
    String name,
    List<SdkMcpTool<?>> tools
)
```

Create SDK MCP server from tools list.

**Parameters**:
- `name` - Server name
- `tools` - List of tools

**Returns**: `McpSdkServerConfig`

### createSdkMcpServer(String name, String version, List<SdkMcpTool<?>> tools)

```java
public static McpSdkServerConfig createSdkMcpServer(
    String name,
    String version,
    List<SdkMcpTool<?>> tools
)
```

Create SDK MCP server with version.

### createSdkMcpServer(String name, Object instance)

```java
public static McpSdkMcpServer createSdkMcpServer(
    String name,
    Object instance
)
```

Create SDK MCP server from @Tool annotated methods.

**Parameters**:
- `name` - Server name
- `instance` - Object with @Tool methods

**Returns**: `McpSdkServerConfig`

## Session History Methods

### listSessions()

```java
public static List<SDKSessionInfo> listSessions()
```

List all sessions across all projects, sorted by most-recently-modified first. Reads from `~/.claude/projects/` without fully parsing JSONL files — only first and last 64 KB per file.

**Returns**: `List<SDKSessionInfo>` sorted by last-modified descending

### listSessions(Path directory)

```java
public static List<SDKSessionInfo> listSessions(Path directory)
```

List sessions for a specific project directory and its git worktrees.

The directory is canonicalized (symlinks resolved, NFC-normalized) before it is matched against the project directories. When it is inside a git repository with more than one worktree, sessions from every worktree are included, the same as `listSessions(directory, null, true)`. Before 0.2.6 this overload read only the directory itself; pass `includeWorktrees = false` to the three- or four-argument overload to keep that behavior.

**Parameters**:
- `directory` - the project working directory to filter by

**Returns**: `List<SDKSessionInfo>` sorted by last-modified descending

### listSessions(Path directory, Integer limit, boolean includeWorktrees)

```java
public static List<SDKSessionInfo> listSessions(
    Path directory,
    Integer limit,
    boolean includeWorktrees
)
```

List sessions with full control.

**Parameters**:
- `directory` - project directory to filter by (null = all projects)
- `limit` - maximum sessions to return (null = no limit)
- `includeWorktrees` - whether to include git worktree directories

**Returns**: `List<SDKSessionInfo>`

### getSessionInfo(String sessionId)

```java
@Nullable
public static SDKSessionInfo getSessionInfo(String sessionId)
```

Look up a single session by ID. Searches all project directories under `~/.claude/projects/`. No O(n) directory scan — reads only the target session file.

**Parameters**:
- `sessionId` - UUID of the session to look up

**Returns**: `SDKSessionInfo` for the session, or `null` if not found, is a sidechain session, or has no extractable summary

### getSessionInfo(String sessionId, Path directory)

```java
@Nullable
public static SDKSessionInfo getSessionInfo(
    String sessionId,
    Path directory
)
```

Look up a single session by ID within a specific project directory.

**Parameters**:
- `sessionId` - UUID of the session to look up
- `directory` - project working directory to search in

**Returns**: `SDKSessionInfo` or `null`

### getSessionMessages(String sessionId)

```java
public static List<SessionMessage> getSessionMessages(String sessionId)
```

Return the full conversation messages for a session. Searches all project directories.

**Parameters**:
- `sessionId` - UUID of the session

**Returns**: `List<SessionMessage>` in conversation order

### getSessionMessages(String sessionId, Path directory)

```java
public static List<SessionMessage> getSessionMessages(
    String sessionId,
    Path directory
)
```

Return messages for a session in a specific project.

**Parameters**:
- `sessionId` - UUID of the session
- `directory` - project working directory to search in

**Returns**: `List<SessionMessage>`

### getSessionMessages(String sessionId, Path directory, Integer limit, int offset)

```java
public static List<SessionMessage> getSessionMessages(
    String sessionId,
    Path directory,
    Integer limit,
    int offset
)
```

Return messages with full control over filtering.

**Parameters**:
- `sessionId` - UUID of the session
- `directory` - project directory to search in (null = all projects)
- `limit` - maximum messages to return (null = no limit)
- `offset` - number of messages to skip from the start

**Returns**: `List<SessionMessage>`

## Subagent Transcript Methods

When a session spawns subagents (via the `Task` tool or programmatic agent definitions), each subagent's transcript is written to `~/.claude/projects/<project>/<sessionId>/subagents/agent-<agentId>.jsonl`. These files may also live under nested directories such as `subagents/workflows/<runId>/`.

### listSubagents(String sessionId)

```java
public static List<String> listSubagents(String sessionId)
```

List subagent IDs for a session by scanning the session's `subagents/` directory across all project directories.

**Parameters**:
- `sessionId` - UUID of the parent session

**Returns**: `List<String>` of subagent IDs. Empty when the session is not found, the `sessionId` is not a valid UUID, or the session has no subagents.

### listSubagents(String sessionId, Path directory)

```java
public static List<String> listSubagents(String sessionId, Path directory)
```

List subagent IDs scoped to a specific project directory.

**Parameters**:
- `sessionId` - UUID of the parent session
- `directory` - Project working directory to find the session in

### getSubagentMessages(String sessionId, String agentId)

```java
public static List<SessionMessage> getSubagentMessages(
    String sessionId,
    String agentId
)
```

Read a subagent's user/assistant messages from its JSONL transcript. Walks `parentUuid` links to reconstruct the chain. Each message's `parentToolUseId` is the Agent `tool_use` in the parent session that spawned this subagent, and `parentAgentId` names the spawning subagent for nested ones; both come from the `agent-<agentId>.meta.json` sidecar beside the transcript, since the transcript lines themselves do not record them, and both are null when that sidecar is missing or unusable.

**Parameters**:
- `sessionId` - UUID of the parent session
- `agentId` - Subagent ID (as returned by `listSubagents`)

**Returns**: `List<SessionMessage>` in chronological order. Empty when the session or subagent is not found, the `sessionId` is not a valid UUID, or the transcript contains no user/assistant messages.

### getSubagentMessages(String sessionId, String agentId, Path directory)

```java
public static List<SessionMessage> getSubagentMessages(
    String sessionId,
    String agentId,
    Path directory
)
```

Read a subagent's messages scoped to a specific project directory.

### getSubagentMessages(String sessionId, String agentId, Path directory, Integer limit, int offset)

```java
public static List<SessionMessage> getSubagentMessages(
    String sessionId,
    String agentId,
    @Nullable Path directory,
    @Nullable Integer limit,
    int offset
)
```

Read subagent messages with full control over filtering and pagination.

**Parameters**:
- `sessionId` - UUID of the parent session
- `agentId` - Subagent ID
- `directory` - Project directory to search in (null = all projects)
- `limit` - Maximum messages to return (null or `0` = no limit)
- `offset` - Number of messages to skip from the start

## Session Mutation Methods

### renameSession(String sessionId, String title)

```java
public static void renameSession(
    String sessionId,
    String title
) throws IOException
```

Rename a session by appending a custom-title entry. Most recent rename wins. Searches all project directories.

**Parameters**:
- `sessionId` - UUID of the session to rename
- `title` - New session title (stripped of leading/trailing whitespace)

**Throws**:
- `IllegalArgumentException` - If `sessionId` is not a valid UUID or `title` is empty
- `FileNotFoundException` - If the session file cannot be found
- `IOException` - If the write fails

### renameSession(String sessionId, String title, Path directory)

```java
public static void renameSession(
    String sessionId,
    String title,
    Path directory
) throws IOException
```

Rename a session scoped to a specific project directory. When the session is not in that directory's project, the directory's git worktrees are tried next. The entry is written with an atomic append that never creates the file, so it cannot overwrite a line a running CLI has just appended.

**Parameters**:
- `sessionId` - UUID of the session to rename
- `title` - New session title
- `directory` - Project working directory to search in

### tagSession(String sessionId, String tag)

```java
public static void tagSession(
    String sessionId,
    @Nullable String tag
) throws IOException
```

Tag a session. Pass `null` to clear an existing tag. Tags are Unicode-sanitized before storage. Searches all project directories.

**Parameters**:
- `sessionId` - UUID of the session to tag
- `tag` - Tag string, or `null` to clear. Must be non-empty after sanitization (unless `null`).

**Throws**:
- `IllegalArgumentException` - If `sessionId` is invalid or `tag` is empty after sanitization
- `FileNotFoundException` - If the session file cannot be found
- `IOException` - If the write fails

### tagSession(String sessionId, String tag, Path directory)

```java
public static void tagSession(
    String sessionId,
    @Nullable String tag,
    Path directory
) throws IOException
```

Tag a session scoped to a specific project directory. Like `renameSession`, it falls back to the directory's git worktrees and writes with an atomic append.

**Parameters**:
- `sessionId` - UUID of the session to tag
- `tag` - Tag string, or `null` to clear
- `directory` - Project working directory to search in

### deleteSession(String sessionId)

```java
public static void deleteSession(String sessionId) throws IOException
```

Delete a session permanently by removing its JSONL file. Also recursively removes the sibling `<sessionId>/` directory containing subagent transcripts (if it exists). Soft-delete callers should use `tagSession(id, "__hidden")` and filter on listing instead.

**Parameters**:
- `sessionId` - UUID of the session to delete

**Throws**:
- `IllegalArgumentException` - If `sessionId` is not a valid UUID
- `FileNotFoundException` - If the session file cannot be found
- `IOException` - If the delete fails (subagent dir cleanup is best-effort and never fails the call)

### deleteSession(String sessionId, Path directory)

```java
public static void deleteSession(
    String sessionId,
    Path directory
) throws IOException
```

Delete a session scoped to a specific project directory.

### forkSession(String sessionId)

```java
public static ForkSessionResult forkSession(String sessionId) throws IOException
```

Fork a session into a new branch with fresh UUIDs.

**Returns**: `ForkSessionResult` containing the new session's UUID

**Throws**:
- `IllegalArgumentException` - If `sessionId` is not a valid UUID
- `FileNotFoundException` - If the session file cannot be found
- `IOException` - If the fork fails

### forkSession(String sessionId, Path directory)

```java
public static ForkSessionResult forkSession(
    String sessionId,
    Path directory
) throws IOException
```

Fork a session scoped to a specific project directory.

### forkSession(String sessionId, Path directory, String upToMessageId, String title)

```java
public static ForkSessionResult forkSession(
    String sessionId,
    @Nullable Path directory,
    @Nullable String upToMessageId,
    @Nullable String title
) throws IOException
```

Fork a session with optional truncation point and custom title.

**Parameters**:
- `sessionId` - UUID of the source session
- `directory` - Project directory (null searches all projects)
- `upToMessageId` - Slice transcript at this message UUID (inclusive); null or empty copies all
- `title` - Custom title for the fork; null derives from the original's custom title, AI title or first prompt + " (fork)"

The forked transcript is created with mode `0600` on file systems with POSIX permissions.

### listSessions(Path directory, Integer limit, int offset, boolean includeWorktrees)

```java
public static List<SDKSessionInfo> listSessions(
    Path directory,
    Integer limit,
    int offset,
    boolean includeWorktrees
)
```

List sessions with offset pagination support.

**Parameters**:
- `directory` - Project directory (null for all projects)
- `limit` - Maximum number of sessions to return
- `offset` - Number of sessions to skip (for pagination)
- `includeWorktrees` - Include sessions from git worktrees

## SessionStore-Backed Methods

These methods read/write sessions through a `SessionStore` adapter rather than the local `~/.claude/projects/` filesystem. See the [Session Store guide](./feature-session-store.md) for the full feature documentation.

### projectKeyForDirectory(Path directory)

```java
public static String projectKeyForDirectory(@Nullable Path directory)
```

Compute the `SessionStore` `project_key` for a directory using the same realpath + NFC normalization + djb2-hashed sanitization the CLI uses. Defaults to the current working directory when `directory == null`.

**Returns**: Sanitized project key string suitable for `SessionKey.projectKey()`.

### listSessionsFromStore(SessionStore, Path, Integer, int)

```java
public static List<SDKSessionInfo> listSessionsFromStore(
    SessionStore sessionStore,
    @Nullable Path directory,
    @Nullable Integer limit,
    int offset)
```

List sessions from a `SessionStore`. Uses the fast path when `store.implementsListSessionSummaries()` returns `true`; falls back to bounded-concurrency (16) per-session loads otherwise.

**Throws**: `IllegalStateException` if the store implements neither `listSessionSummaries()` nor `listSessions()`.

### getSessionInfoFromStore(SessionStore, String, Path)

```java
public static @Nullable SDKSessionInfo getSessionInfoFromStore(
    SessionStore sessionStore, String sessionId, @Nullable Path directory)
```

Read metadata for a single session from a store. Returns `null` for invalid UUIDs, missing sessions, sidechain sessions, or sessions with no extractable summary.

The loaded entries are serialized to JSONL and parsed exactly like a local transcript: `fileSize` is the JSONL byte size, `firstPrompt` and `createdAt` come from its first 64 KB, and `lastModified` is the last entry's `timestamp`. An exception thrown by the adapter's `load()` propagates; it is not reported as a missing session.

### getSessionMessagesFromStore(SessionStore, String, Path, Integer, int)

```java
public static List<SessionMessage> getSessionMessagesFromStore(
    SessionStore sessionStore, String sessionId,
    @Nullable Path directory, @Nullable Integer limit, int offset)
```

Read a session's full conversation transcript from a store. Returns an empty list for invalid UUIDs or missing sessions.

### listSubagentsFromStore(SessionStore, String, Path)

```java
public static List<String> listSubagentsFromStore(
    SessionStore sessionStore, String sessionId, @Nullable Path directory)
```

List subagent IDs for a session by enumerating store subkeys under `subagents/agent-<id>`.

**Throws**: `IllegalStateException` if the store doesn't implement `listSubkeys()`.

### getSubagentMessagesFromStore(SessionStore, String, String, Path, Integer, int)

```java
public static List<SessionMessage> getSubagentMessagesFromStore(
    SessionStore sessionStore, String sessionId, String agentId,
    @Nullable Path directory, @Nullable Integer limit, int offset)
```

Read a subagent's transcript from a store. The synthetic `agent_metadata` entry is not returned as a message; it is read to populate each message's `parentToolUseId` (the Agent `tool_use` that spawned the subagent) and `parentAgentId` (the spawning subagent, for nested subagents). Both are null when that entry is absent or carries non-string ids.

### renameSessionViaStore(SessionStore, String, String, Path)

```java
public static void renameSessionViaStore(
    SessionStore sessionStore, String sessionId, String title,
    @Nullable Path directory)
```

Append a `custom-title` entry to the session in the store.

**Throws**: `IllegalArgumentException` if `sessionId` is not a valid UUID or `title` is empty/whitespace-only.

### tagSessionViaStore(SessionStore, String, String, Path)

```java
public static void tagSessionViaStore(
    SessionStore sessionStore, String sessionId, @Nullable String tag,
    @Nullable Path directory)
```

Append a `tag` entry. Pass `null` for `tag` to clear; tags are Unicode-sanitized before storing.

**Throws**: `IllegalArgumentException` for invalid UUID or empty-after-sanitization tag.

### deleteSessionViaStore(SessionStore, String, Path)

```java
public static void deleteSessionViaStore(
    SessionStore sessionStore, String sessionId, @Nullable Path directory)
```

Delete a session from the store. No-op if the store doesn't implement `delete()` (appropriate for WORM/append-only backends).

### forkSessionViaStore(SessionStore, String, Path, String, String)

```java
public static ForkSessionResult forkSessionViaStore(
    SessionStore sessionStore, String sessionId, @Nullable Path directory,
    @Nullable String upToMessageId, @Nullable String title) throws java.io.IOException
```

Fork a session into a new branch with fresh UUIDs via the store. Runs the same UUID-remap transform as the on-disk fork — a storage-layer copy is NOT sufficient. Without a `title`, the fork title falls back to the source's custom title, AI title or first prompt, as on disk.

**Throws**: `IllegalArgumentException` for invalid UUIDs; `FileNotFoundException` if the source session is not found in the store.

### importSessionToStore(String, SessionStore, Path)

```java
public static void importSessionToStore(
    String sessionId, SessionStore sessionStore, @Nullable Path directory)
    throws java.io.IOException
```

Replay a local on-disk session transcript into a `SessionStore`. Convenience overload using `includeSubagents=true` and the default batch size (`TranscriptMirrorBatcher.MAX_PENDING_ENTRIES = 500`).

### importSessionToStore(String, SessionStore, Path, boolean, int)

```java
public static void importSessionToStore(
    String sessionId, SessionStore sessionStore, @Nullable Path directory,
    boolean includeSubagents, int batchSize) throws java.io.IOException
```

Full version with explicit options.

**Parameters**:
- `includeSubagents` — recursively import `<sessionDir>/subagents/**/*.jsonl` and `.meta.json` sidecars
- `batchSize` — entries per `store.append()` call; values `≤ 0` use the default

**Throws**: `IllegalArgumentException` on invalid UUID; `NoSuchFileException` if the session file isn't found.

## Version Method

### getVersion()

```java
public static String getVersion()
```

Get SDK version string.

**Returns**: Version (e.g., "0.1.3-SNAPSHOT")

## See Also
- [Simple Queries Guide](./feature-simple-queries.md)
- [MCP Servers Guide](./feature-mcp-servers.md)
- [Session History Guide](./feature-session-history.md)
- [Session Store Guide](./feature-session-store.md)
