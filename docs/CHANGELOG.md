# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.2.9] - 2026-12-12

Synced on 2026-12-12 with Python SDK v0.2.192 (commit `fbab8c5`), from v0.2.183 plus #1502. The bundled-CLI bumps in between (2.1.327 → 2.1.346) do not apply to this SDK.

### Breaking
- **Option values go to the CLI as one `--flag=value` argument** (Python SDK #1501). A value that begins with dashes, such as a system prompt, model name or directory, could be read as a flag of its own. Every command line changes shape, so a `cliPath` wrapper that parses `--flag value` pairs itself must accept `--flag=value`. `--settings` stays two arguments (a dash-leading path gets a `./` prefix), as do the `--mcp-config` JSON and `extraArgs` values that don't begin with a dash. A null `SystemPromptCustom.prompt`, `SystemPromptFile.path` or plugin path now throws `CLIConnectionException` naming the flag.
- **The `sandbox` option is merged into the `sandbox` block of `settings` instead of replacing it** (#1500). Keys only `settings` set, such as `filesystem.denyRead` or `credentials`, used to be dropped silently. Now a key the option sets wins, keys it leaves out keep the `settings` value, and `filesystem.denyRead`, `filesystem.denyWrite`, `network.deniedDomains`, `credentials.files` and `credentials.envVars` are combined. `ripgrep` and `network.tlsTerminate` are replaced whole. `filesystem.disabled: true` and the proxy ports from `settings` are dropped when they would undo the option. With `sandbox` set, `extraArgs` `"settings"` is used when `settings` is null, and is never sent as a second `--settings` flag, which used to replace the merged value.

### Added
- **`ClaudeAgentOptions.waitForBackgroundAgents(boolean)`** (#1620). `ClaudeSDKClient.receiveResponse()` keeps reading past a `ResultMessage` while Claude Code reports it is busy, for example while a background sub-agent runs, and yields the turns it runs when that work finishes, until the CLI is idle. Every prompt is then sent with a `uuid` so results can be matched to prompts. `ClaudeSDK.query()` ignores the option.
- **`ClaudeAgentOptions.askWhenAutoModeCannotCheck(boolean)`** and **`ToolPermissionContext.autoModeUnchecked()`** (#1626). When auto mode's safety check isn't available, the CLI sends the calls it would refuse to `canUseTool` instead. Needs Claude Code 2.1.339 or later.
- **Sandbox settings** (#1500): `SandboxSettings` gains `failIfUnavailable`, `filesystem`, `credentials`, `enableWeakerNetworkIsolation`, `allowAppleEvents` and `ripgrep`. `SandboxNetworkConfig` gains `strictAllowlist` and `tlsTerminate`. There are new types `SandboxFilesystemConfig`, `SandboxCredentialsConfig`, `SandboxCredentialFileEntry`, `SandboxCredentialEnvVarEntry`, `SandboxAwsPair`, `SandboxSigv4Config`, `SandboxRipgrepConfig` and `SandboxTlsTerminateConfig`, with enums for their fixed values. Both records get a `builder()`. Every existing constructor still works.
- **A warning when `close()` has to stop a running CLI** (#1620). If Claude Code is still running after the grace period once its stdin is closed, the SDK logs that unfinished work, such as a reply or a background sub-agent, was lost before it terminates the process.

### Fixed
- **A deny with a blank message is sent as `Permission to use <tool> has been denied.`** (#1504). The CLI put the empty message in an error tool result, which the Messages API refuses, and the bad result stayed in the conversation.
- **Session lookups no longer act on another project's directory for paths over 200 characters** (#1503). The hash-mismatch fallback took any directory with the same 200-character prefix, so `listSessions`, `getSessionInfo`, `getSessionMessages`, rename, tag, fork and delete could reach a sibling project. A prefix match is now used only when one of its sessions records this path (the last `relocated` stamp, else the first top-level `cwd`). The worktree scan in `listSessions` resolves each worktree the same way, so whatever it lists can also be read, renamed and deleted.
- **`continueConversation` with a `sessionStore` that has nothing to continue starts a fresh session** (#1388). The CLI still got `--continue` and continued the newest local transcript for the cwd, which could belong to another store.
- **Resuming from a `SessionStore` keeps the OS credential-store login** (#1621). The SDK sets `CLAUDE_SECURESTORAGE_CONFIG_DIR` to the caller's config dir (`""` for the default), unless the caller set it.
- **A resumed deferred tool call reaches the app's hooks and `canUseTool`** (#1602, the SDK half). When a prompt stream ends without a prompt and the CLI reports a run under way, stdin now stays open until that run ends. The `--await-initialize` flag that Python adds for its bundled CLI is not added automatically; on Claude Code 2.1.261 or later, pass `extraArgs` `"await-initialize"` with a null value.
- **`disconnect()` called from inside a `receiveResponse()` loop** (#1635) ends the loop with no error. Java already behaved this way; the new tests pin it, with and without `waitForBackgroundAgents`.

### Changed
- **`IncludePartialMessagesExample` uses `claude-sonnet-5-5` and adaptive thinking** (`ThinkingConfigAdaptive(ThinkingDisplay.SUMMARIZED)`), following the Python SDK's e2e test (#1453). With the new model, a fixed thinking budget streamed no thinking at all. `MultiTurnConversation` switches to `claude-sonnet-5-5` as well.

## [0.2.8] - 2026-11-17

Synced on 2026-11-17 with Python SDK v0.2.183 plus #1502 (commit `8ed58af`), from v0.2.182. v0.2.183 itself only bumps the bundled CLI (2.1.326), which does not apply to this SDK.

### Breaking
- **Permission updates the CLI used to ignore now take effect** (Python SDK #1502). When a `canUseTool` callback returns `PermissionResultAllow` with `updatedPermissions`, Claude Code checks every update and ignores the whole list if one of them doesn't fit its schema. An update with no `destination` didn't fit. It is now sent as `"session"`, for every update type, so a grant made without a destination can be revoked the same way. If your callback returned updates without a destination, they now change the session's permissions. Updates that were already valid go out unchanged.
- **`PermissionUpdate.toMap()` throws `IllegalArgumentException`** when a field the update's type needs is `null`: `rules` and `behavior` for `addRules`, `replaceRules` and `removeRules`, `mode` for `setMode`, and `directories` for `addDirectories` and `removeDirectories`. Claude Code would have ignored the update and every other update sent with it. In a `canUseTool` answer, the SDK then sends none of the updates and logs a WARNING that names the update and the missing field. The tool call is still allowed. It's all or nothing because the update that failed may be a restriction the others were meant to come with. A suggestion from the CLI that lacks such a field is still passed to the callback, but echoing it fails the same way. A hook output that carries such an update (for example in a `PermissionRequestHookSpecificOutput` decision) is answered with an error frame naming the missing field, so the hook counts as failed and `onFailure` applies. This is Java-only: Python's hook output is a plain dict.

### Fixed
- **A control response that cannot be serialized is answered with an error frame.** Before, the SDK logged the failure and wrote nothing, which left the CLI waiting until its own timeout.

### Deprecated
- **`PermissionUpdate.removeRules(rules, destination)`**, deprecated for removal. Claude Code needs a `behavior` on a `removeRules` update, and this factory has no way to set one, so the CLI ignored every list that contained one. Its updates now fail `toMap()`. Use the new `removeRules(rules, behavior, destination)`.

### Added
- **`PermissionUpdate.removeRules(List, PermissionBehavior, PermissionUpdateDestination)`**, with the field set Python's `PermissionUpdate` and the CLI use.

## [0.2.7] - 2026-11-16

### Changed
- **A slow `SessionStore` no longer holds up control calls.** Before each `ResultMessage` the SDK waits for the store to append the turn, so a result is never seen before the store has it. Until now the reader thread did that waiting itself, and read nothing else from the CLI meanwhile: `interrupt()`, `setModel()`, `getMcpStatus()` and other control calls timed out after 60 seconds behind a slow store, and the CLI's `canUseTool` and hook requests waited. The reader now starts the flush and keeps reading. The result, and every message after it, is held in order and released when the flush completes. The guarantees are unchanged:
  - a result is delivered only after the store has its turn;
  - a `MirrorErrorMessage` arrives before the result of the turn it belongs to;
  - messages keep stdout order;
  - the end of the stream comes after everything held.

  Control responses and the CLI's requests are handled at once. Messages within a turn are never held, but when a turn starts before the previous turn's result has been delivered (streaming-input prompts sent ahead, background-agent follow-up turns, or a prompt sent without waiting for `receiveResponse()`), its `canUseTool` or hook callback can now run before the consumer receives that turn's `tool_use`, by up to the flush bound (181 s by default). Sending the next prompt after `receiveResponse()` returns is not affected. `close()` still waits for the final flush. The Python SDK blocks its reader instead; this is a Java-only improvement.
- **`maxMsgQSize` has a hard ceiling of four times its value while messages are held for the store.** The soft limit lets the reader read past it while a control request waits for its answer. Held messages count toward it, and since the consumer cannot drain them, a stuck store could otherwise grow the buffer without bound; past the ceiling the reader now waits even with a control request pending, which can then time out. With nothing held there is no ceiling, as in 0.2.6.
- **A `MirrorErrorMessage` reported after the stream has ended** is logged at WARNING, with its session and error, instead of being queued where no iterator would read it.

## [0.2.6] - 2026-11-16

A full parity audit against Python SDK v0.2.182 (commit `4720d36`). Earlier syncs ported only the Python commits made since the previous sync, so a gap one sync missed was never looked at again. This release compares the current code of both SDKs area by area: control protocol, transport, message parsing, hook/permission/config types, SDK MCP servers, local sessions and SessionStore. It fixes every difference found, or records it below and in `PYTHON_SDK_PARITY.md` as deliberate.

### Breaking
- **`ClaudeAgentOptions.user(...)` now fails `connect()`** with `CLIConnectionException`, and is deprecated. The option was accepted and silently ignored: the CLI ran as the JVM's user. Python runs the CLI as that user, which a Java `ProcessBuilder` cannot do.
- **`ClaudeSDK.listSessions(Path)` includes the directory's git worktrees**, as Python's default does. Pass `includeWorktrees=false` to the three- or four-argument overload to opt out.
- **New record components:**
  - `UserMessage.toolUseResultRaw`, `AssistantMessage.errorRaw` and `AgentDefinition.numericEffort`.
  - A `raw` component on all ten hook input records.

  Every previous constructor is kept. Record deconstruction patterns on JDK 21+ must add the new components.
- **Exceptions and failures that change:**
  - Spawn errors other than a missing executable (EACCES, for example) are now `CLIConnectionException` with the cause chained, no longer `CLINotFoundException`.
  - A plugin whose type isn't `local` now throws, as do an MCP config and a JSON schema that can't be serialized. These used to be skipped with a warning.
  - A complete stdout line that starts like JSON but doesn't parse, or has content after the object, now throws `CLIJSONDecodeException`.
  - `getSessionInfoFromStore` lets an adapter's `load()` failure propagate instead of reporting the session as not found.
- **`PermissionUpdateDestination.CLI_ARG`** is a new constant, so an exhaustive `switch` over the enum needs a case for it.

### Added
- **`@ToolParam(name, description, required)`** for `@Tool` method parameters and record components. The description goes on the property; `name` covers code compiled without `-parameters`; `required = false` makes a parameter optional. `AutoSchemaGeneration` shows it with `typed` (`-Dexec.args="typed"`).
- **`@Tool` parameter types** get real schemas, and arguments are converted with the same per-type rules:
  - `List`/`Set`/arrays with typed `items`;
  - enums as a string `enum`;
  - `char` as a one-character string;
  - `Optional<T>` as an optional `T`;
  - `UUID`, `URI`, `Path` and `java.time` types as formatted strings;
  - `Map<String, V>`;
  - records as nested objects.
- **Input-schema shorthand** `Map.of("text", String.class)`, which expands to an object schema with every key required, as Python's `{"text": str}` does. Only a map whose values are all Java types (`Class`, `Type`, `TypeReference`) is the shorthand; any other map is a JSON Schema and is published as written. One without a top-level `type` gets `"type": "object"`, which MCP requires. A map with no JSON Schema keyword (such as `Map.of("text", "string")`) is logged as a warning.
- **`McpMessageHandler.openSession()` / `SdkMcpServer.openSession()`**: every client gets its own session of a shared SDK MCP server.
- **MCP protocol version 2025-11-25** is now offered and is the latest.
- **`HookInput.raw()`**: the CLI's hook input exactly as sent, including fields newer than the typed record.
- **`HookOutput.Builder.extraField(...)` / `extraFields(...)`** for output keys the typed builder doesn't model.
- **Numeric agent effort:** `AgentDefinition.withEffort(int)` is sent as a JSON number. `withEffort(String)` and `withEffort(EffortLevel)` are also new. `AgentsExample` uses it.
- **`UserMessage.toolUseResultRaw()`**: `tool_use_result` exactly as sent, even when it isn't an object.
- **`AssistantMessage.errorRaw()`**: the wire `error` value, kept when it maps to `UNKNOWN`.
- **`TaskNotificationMessage.statusValue()`** and `TaskNotificationStatus.fromValueOrNull(String)`.
- **macOS Keychain credentials on store resume.** When `CLAUDE_CONFIG_DIR`, `ANTHROPIC_API_KEY` and `CLAUDE_CODE_OAUTH_TOKEN` are unset, the SDK reads the login from the Keychain (`security find-generic-password`), as Python does. It writes it into the temporary config directory with the refresh token redacted.
- **`ClaudeAgentOptions.extraArgs`** accepts `null` values (a bare flag) and keeps insertion order. A blank value still means a bare flag.
- **`ThinkingConfigEnabled(0)`** is accepted and sends `--max-thinking-tokens 0`, as Python does.

### Changed
- **`canUseTool` and hook callbacks have no SDK-side time limit**, as in Python. They used to be cut off after 60 seconds, which failed a human approval or a hook whose own `timeout` was longer. Cancellation (`control_cancel_request`, `close()`) still stops them. Outbound control requests keep their 60-second timeout.
- **A full message queue applies back-pressure** instead of dropping messages after 5 seconds. The end of the stream and any error are always delivered, even to an iterator created later.
- **Transcript-mirror flushes** before a result, at the end of the stream and on close now wait for the store. They are no longer cut off at 5 seconds, so the store holds the turn when the result arrives. Every flush still finishes within `TranscriptMirrorBatcher.flushTimeoutMs()`: append timeout × attempts plus backoff, 181 seconds by default.
- **`close()` cancels in-flight `canUseTool` and hook callbacks** at once, instead of waiting up to 5 seconds.
- **Control messages keep `null` values.** Tool input, `updatedInput`, MCP results and hook outputs are sent exactly as given, as Python's `json.dumps` sends them.
  - Initialize sends `"hooks": null` and `"matcher": null`.
  - String prompts send `"parent_tool_use_id": null`.
  - A JSON-RPC error sends `"id": null`.
- **Empty strings and `0` are no longer sent as CLI flags.** This covers `model`, `fallbackModel`, `maxTurns`, `permissionPromptToolName`, `resume`, `sessionId`, `settings` and an empty `mcpServersJson`, which Python omits by truthiness.
- **CLI stderr is inherited** by the JVM when no `stderrCallback` is set, as in Python. It used to be piped and never read.
- **stderr lines reach `stderrCallback` as Python frames them:**
  - split on `\n` only;
  - trailing whitespace stripped;
  - blank lines skipped;
  - a line is cut at `maxBufferSize`.
- **`connect("")` sends the empty prompt**, as Python does.
- **Interrupting a thread that waits for messages throws** `ClaudeSDKException` (cause `InterruptedException`, interrupt flag restored), instead of ending the stream as if it were complete. `ClaudeSDK.query` throws `QueryFailedException` with the messages collected so far instead of returning a truncated list.
- **`maxMsgQSize` is a soft limit.** The reader waits when the queue is full, but keeps reading while an outbound control request (`interrupt()`, `setModel()`, `getMcpStatus()`, ...) waits for its answer, so that answer can arrive. Nothing is dropped, and order is kept. The overflow lasts at most until that request is answered or times out (60 seconds). `Builder.maxMsgQSize` now rejects values below 1 immediately, instead of after `connect()` has started the CLI.
- **`connect()`, `disconnect()` and `close()` are serialized.** A `close()` that arrives while `connect()` is running makes `connect()` release everything and throw `IllegalStateException`.
- **A `@Tool` method that returns `null`**, or whose future completes with `null`, is answered with an error result ("no result"), as Python answers a handler returning `None`. A method declared `void`, `Void` or `CompletableFuture<Void>` still answers with a success whose text is `"null"`, as before.
- **First-prompt extraction matches Python.** It covers `firstPrompt`, the summary fallback, fork titles and the `SessionSummary` fold.
  - The same skip rules, including `[Request interrupted…]`, IDE tags, `<tick>` and `<goal>`.
  - The slash-command fallback for any text that has a command tag.
  - Compact summaries are skipped.
  - Newlines collapse to spaces, and every text block is tried.
- **Session paths:**
  - Directories are canonicalized (realpath + NFC) before session lookups, for disk and store alike. `CLAUDE_CONFIG_DIR` is NFC-normalized too.
  - An empty `customTitle`, `gitBranch` or `cwd` falls through to the next source.
- **Store-derived `SDKSessionInfo`** goes through the disk parser:
  - `fileSize` is the JSONL byte size.
  - `firstPrompt` and `createdAt` come from the first 64 KB.
  - `lastModified` comes from the last line.
  - A row whose load failed has `cwd = null`.
- **`SessionStoreEntry` no longer requires a `type`**, and `type()` may be null, as Python's entries are opaque. `SessionStoreEntry.of` keeps key order. `importSessionToStore` no longer stops at an untyped line.
- **`transcript_mirror` entries that are not JSON objects are skipped with a warning**, where they used to be dropped silently. The object entries of the same frame are still mirrored. Python passes such entries to the store, but a `SessionStoreEntry` wraps an object, so the typed `SessionStore` API cannot carry them. The CLI writes transcript lines as objects.
- **`SessionStoreConformance` is stricter.** It rejects `null` where an empty list is required, and rejects a summarized session missing from `listSessions`. A third-party adapter that returns `null` lists now fails it.
- **The `TaskNotificationMessage.status()` Javadoc** says it is nullable: an unknown status reads as `null`.
- **`PreCompactHookInput.trigger()` can be null**, for an unknown value.
- **`AssistantMessage.model()` is `@Nullable`**: an explicit `"model": null` from the CLI is now read as `null` instead of failing the frame.
- **`getServerInfo()` returns `{}`**, not null, when the initialize response has no body.

### Fixed
- **MCP server configs and sandbox settings were sent with unset fields as `null`.**
  - The CLI silently dropped the MCP server: `new McpStdioServerConfig(cmd)`, `(cmd, args)`, `new McpHttpServerConfig(url)` and `new McpSseServerConfig(url)` never loaded.
  - A sandbox without `network` failed the run.
  - An MCP config record inside `AgentDefinition.mcpServers` lost its `"type"`.
- **Connect failures leaked resources.** `ClaudeSDKClient.connect()` and `ClaudeSDK.query(...)` left the process, the threads and the temporary `CLAUDE_CONFIG_DIR` (with its credentials copy) behind when initialize or the spawn failed. They now clean all of it up and rethrow.
- **`@Tool` tool parameters:**
  - A `List`, array, enum, `char` or `Optional` parameter got a schema that rejected every valid argument, so the tool could not be called.
  - A tool whose future completed with `null` never answered.
  - A tool exception without a message was reported as `NullPointerException`.
- **One `SdkMcpServer` shared by concurrent clients mixed their calls.** Request ids collided, one client's cancel reached the other's call, and one client's close failed the other's calls.
- **Message stream:**
  - An unknown `task_notification` status ended the message stream.
  - A malformed `control_response` killed the reader.
  - One malformed stdout line swallowed every message after it.
- **Permission and hook leniency:**
  - A permission suggestion with an unknown type, destination, behavior or mode stopped `canUseTool` from being called; the suggestion is now skipped.
  - An unknown `PreCompact` trigger failed the hook.
- **Process lifecycle:**
  - `close()` could hang forever on a CLI that stayed silent or on a blocked write. Every step now has a bound: 5 s for the lock, 5 s wait, SIGTERM then 5 s, SIGKILL then 5 s.
  - A non-zero CLI exit could go unreported.
- **Undrained stderr** could block the CLI once more than a pipe buffer of it had been written.
- **`disconnect()`/`close()` from a `canUseTool`, hook or SDK MCP tool callback, or from an interrupted thread,** no longer kills the CLI without closing stdin. The CLI gets EOF and its grace period, and the interrupt flag is preserved. The callback's own request is left unanswered.
- **A control call made while nobody drains the message queue** (`interrupt()`, `setModel()`, `getMcpStatus()` before `receiveResponse()`) no longer times out after 60 seconds behind a full queue.
- **A `MirrorErrorMessage` always arrives before the `ResultMessage` of its turn**, and before the error that ends a failed stream. In eager mode it could arrive after the result, and on a reader failure it could be lost.
- **Concurrent `disconnect()`/`close()` calls** could delete a store-backed resume's temporary `CLAUDE_CONFIG_DIR` while the CLI was still exiting.
- **Transcript mirroring:** in eager mode, drains could append batches out of order. Drains are now strictly FIFO.
- **Local sessions:**
  - Lookups could return a different project whose name merely started with the same 50 characters.
  - Symlinked, relative and NFD directories missed their sessions.
  - A 0-byte stub transcript hid the real session in a worktree.
  - The worktree scan included the parent repository's sessions.
- **Session mutations:**
  - `renameSession`/`tagSession` had no worktree fallback.
  - They wrote with seek-then-write, which could overwrite a line a running CLI had just appended. They now use an atomic append that never creates the file, and they report real write errors.
  - Uppercase session ids were rejected.
  - An empty `upToMessageId` means a full fork.
  - Forked transcripts are created with mode 0600.
- **Store sessions:**
  - `tagSessionViaStore` now sanitizes like `tagSession` (NFKC plus format and private-use characters).
  - A `forkSessionViaStore` title falls back to the first prompt.
  - The fold's `command_fallback` is replaced when it is empty.
  - Timestamps without an offset are read as UTC.
- **Transcript reading:**
  - A truncated last field value is ignored.
  - A line holding two JSON objects is skipped.
  - `simpleHash` no longer gives a negative suffix.
- **Message parsing:**
  - An explicit `null` or a wrong-typed optional field no longer fails the frame.
  - A non-object `input`, `content` or `source` on a block no longer fails it.
  - A non-boolean `is_error` no longer fails it.
  - A non-string `type` is skipped instead of throwing `ClassCastException`.
  - A non-object `tool_use_result` is wrapped with the value itself instead of its `toString()`.
- **SDK MCP request handling:**
  - A malformed content block in a tool result became an empty success; it is now an error result.
  - A malformed `mcp_message` was answered with success.
  - Non-object `arguments` were treated as `{}`.
  - Tools were listed in hash order instead of registration order.
- **The task, hook-event and mirror-error message Javadoc** said they were `SystemMessage` subclasses. They are sibling records: `type()` is `"system"`, and they carry `subtype()` and `data()`.

## [0.2.5] - 2026-11-15

Synced on 2026-11-15 with Python SDK v0.2.182 (commit `4720d36`), from v0.2.168. Most of the 14 releases are bundled-CLI bumps (2.1.304 → 2.1.325) and CI work. The changes below are the ones that affect the SDK.

### Breaking
- **`settings` that can't be merged with `sandbox` now fail `connect()`** (Python SDK #1426). When both are set, the SDK reads the settings and merges the sandbox in. Before, a settings file that was missing, unreadable or not valid JSON was logged, and the CLI launched with only the sandbox settings, silently losing the caller's permission rules and hooks. Now `connect()` throws `CLIConnectionException("Failed to load settings: ...")`. That covers a missing file, a directory, malformed JSON (inline or in a file), JSON that isn't an object, and content after the object (rejected as Python's `json.loads` does, where Jackson's default would drop it). The message never quotes the settings text, which can hold secrets. Two smaller changes: a relative settings path is resolved against `cwd` when `cwd` is set (the way the CLI resolves it), and a UTF-8 BOM is stripped. Without `sandbox`, the value still goes through to `--settings` as-is.
- **Windows CLI discovery only finds `claude.exe`, and only in absolute `PATH` entries** (Python SDK #1484). Relative entries (`""`, `"."`, `tools`) resolve against the working directory, so they are skipped: someone else could plant a binary there. Without `allowUnsafeWindowsBatchCli(true)`, npm's `claude.cmd` shim and an extensionless git-bash/WSL wrapper are no longer returned as a last resort. On such a machine, building the transport now throws `CLINotFoundException`, whose message names the `claude.cmd` shim. Before, `connect()` threw the batch-script refusal (`CLIConnectionException`) or a spawn error. The fallback to `~/.local/bin/claude.exe` stays. **Java-only:** callers who opted in with `allowUnsafeWindowsBatchCli(true)` still get the shim (`claude.cmd`, then `claude.bat`) when no `claude.exe` exists, also from absolute entries only. The Python SDK has no such opt-in.
- **New record components.** `AssistantMessage`, `ResultMessage` and `StreamEvent` gain `userMessageUuid` and `userMessageUuids`, and `HookMatcher` gains `onFailure`. Every previous constructor signature is kept, so source that calls `new` still compiles. Record deconstruction patterns on JDK 21+ (`case ResultMessage(var a, ...)`) must add the new components.

### Added
- **`userMessageUuid()` / `userMessageUuids()`** on `ResultMessage`, `AssistantMessage` and `StreamEvent` (Python SDK #1505). They return the `uuid` of the user messages a turn took in, so a streaming-input app can find the result for a prompt it sent with a top-level `uuid`. `origin` can't do this reliably: a prompt sent during an injected turn can be answered inside that turn and then carries that turn's origin. An empty list (an interrupted turn) stays distinct from `null` (absent, or an older CLI). Non-string entries are dropped without failing the frame. The `MessageOrigin` and `ResultMessage.origin` docs now say so, and `MessageOriginExample` sends a prompt with a `uuid` and checks for it on the result.
- **`HookMatcher.onFailure`** (new `HookOnFailure` enum: `CONTINUE`, `BLOCK`; Python SDK #1460). It is sent on the initialize request as `onFailure`. With `BLOCK`, a callback that fails blocks the action: its future completes exceptionally, it completes with `null`, or the CLI rejects what it returns. A callback with no opinion must return `HookOutput.empty()`. For a `BLOCK` matcher, `initialize()` closes the transport and throws `CLIConnectionException` when the CLI doesn't report `hook_on_failure_supported` (a CLI too old to honor it), or reports `hooks_applied: false` (an already-running session that didn't register the hooks). Either way the guard would otherwise fail open or never run. `Hooks.java` uses `BLOCK` for its dangerous-command guard. The guard now covers `Bash` and `PowerShell`, following #1467's shell-tool change in the e2e tests, and the example reports a refusal and moves on instead of aborting. Python takes a free string, and the CLI reads an unknown value as `block`. Java's enum makes that case impossible.
- **`control_cancel_request` is handled** (Python SDK #751, v0.1.52). The 0.1.52 sync listed it as ported, but the frame was ignored. When the CLI abandons a control request it sent (a hook callback, a `canUseTool` check or an SDK MCP message), the SDK now stops answering it. The callback's `CompletableFuture` is cancelled, so code composed on it can stop; the thread waiting on it is interrupted, which also reaches a callback that blocks its thread; and no response is written for that request. For an SDK MCP tool call, the tool's `ToolCallContext` is cancelled, as with `notifications/cancelled`. A cancel for a request that has already been answered, or an unknown id, changes nothing. Before, the callback ran to completion and its answer was sent to a CLI that no longer expected it.
- **`ParallelToolSessionReadsExample`**, the counterpart of the Python SDK's `e2e-tests/test_parallel_tool_session_reads.py`. It runs a turn with three parallel calls to a slow SDK MCP tool, then checks that `getSessionMessages` and `getSessionMessagesFromStore` both return every call and every result, each result after its call. It reports a skip when the model made the calls one at a time, and exits non-zero when a reader gets the turn wrong.
- **`ClaudeAgentOptions.clientApp(String)`** (Python SDK #1432). Sets `CLAUDE_AGENT_SDK_CLIENT_APP` for the CLI subprocess, the app/library identifier sent on API requests. It wins over `env` and the inherited value; `""` opts out. `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP` inherited from an outer SDK session is always dropped. Python also *derives* a default label from the installed distribution behind `python -m`, but only for the CLI bundled in its wheel, and behind a CLI-version gate that no release meets yet. This SDK ships no bundled CLI, so it derives nothing.

### Changed
- **The CLI version is read from its first `system`/`init` message** instead of running `cliPath -v` before `connect()` (Python SDK #1483). `cliPath` is now executed only to start the session. The check runs once per transport. A CLI too old to report `claude_code_version` gets one warning naming its path; the version itself is no longer compared against the minimum. `verbatimPrompts` on a CLI that reports no version now warns too, with the version shown as `unknown`. The old too-old warning was also printed to `System.err`; it now goes only to the logger. `CLAUDE_AGENT_SDK_SKIP_VERSION_CHECK` still turns the check off.
- **A hook that completes with `null`, or returns a `null` future, now answers with a clear error message** instead of an NPE. It was already answered as an error frame, which `onFailure(BLOCK)` relies on.
- **`settingSources` Javadoc** explains the `null` default (all sources load, like the CLI's default), and that `List.of()` isolates the session from filesystem settings, for example when `cwd` may be untrusted, since project settings can run hooks (Python SDK #1486).

### Fixed
- **`getSessionMessages` / `getSessionMessagesFromStore` return a parallel tool turn whole** (Python SDK #1422). The CLI writes N parallel tool calls as N assistant entries that share `message.id`, each with its own tool_result child, so the transcript forks. The `parentUuid` walk kept one branch and dropped the other calls and results. They are now put back right after the response's last entry on the chain. Calls are ordered by timestamp, then results by completion. A result is matched to its call through its parent, `sourceToolAssistantUUID` or `tool_use_id`, never across agents, and never twice for a call the chain already answers. Paging counts the recovered entries. Subagent transcripts are unchanged.
- **`getSessionMessagesFromStore` / `getSubagentMessagesFromStore` paging applied `limit` before `offset`.** `limit=3, offset=4` returned the 5th message onward of the first 3, which is nothing. Both store readers now take `messages[offset:offset+limit]`, as the local-disk readers and the Python SDK do. `getSessionMessages` now also treats `limit=0` as no limit; before, it returned an empty list.
- **Main-chain leaf selection now matches the Python SDK.** Each terminal entry's nearest user/assistant entry is a leaf. The most recent main-chain leaf (not sidechain, meta or team) wins, and only when there is none does the most recent leaf of any kind win. Before, the SDK walked past sidechain, meta and team entries to a main ancestor and ranked that ancestor by its own file position. So a trailing meta entry could pick an older branch, and a transcript whose only terminal was a sidechain lost the sidechain tail. The `isSidechain`, `isMeta` and `teamName` flags are read with Python truthiness in the chain, the visibility filter and the parallel-tool recovery: an empty `teamName` is no team. A non-string `uuid` is skipped, and a non-string or empty `parentUuid` reads as no parent, instead of throwing `ClassCastException`.
- **Documentation snippets that did not compile.** Eleven examples looped over `ClaudeSDKClient.receiveMessages()` with a for-each, but it returns an `Iterator`, not an `Iterable`; they now use `hasNext()`/`next()`. Five streaming examples called `StreamEvent.delta()`, which does not exist; they now read `event.event().get("delta")`. Fixed in English and all five translations.

## [0.2.4] - 2026-10-19

Synced with Python SDK v0.2.168 plus the commits after it up to `498e063` (from v0.2.160): the `include_hook_events` docs change (#1336) and the bundled CLI 2.1.302/2.1.303 bumps.

### Breaking
- **`SandboxIgnoreViolations` is now a command-pattern map** (Python SDK v0.2.166, PR #1380). The `{file, network}` shape never matched the CLI's schema. It was sent as `{"file": [...], "network": [...]}`, so the CLI read `"file"` and `"network"` as *command patterns*: it suppressed violations only for commands whose text contained those words. The CLI's actual schema maps a command pattern (`"*"` for every command) to substrings of the violation text. Both are plain substring matches, and the setting affects which violations are reported, not what the sandbox blocks. The record now has a single `patterns` component and serializes as the bare map. Build it with `SandboxIgnoreViolations.forAllCommands(List.of("/etc/hosts"))` or `SandboxIgnoreViolations.of(Map.of("*", ..., "npm test", ...))`. The `file()` and `network()` accessors are gone. The two-list constructor remains, deprecated for removal, and now does what its parameters described: it puts both lists under `"*"`.

### Added
- **Typed hook-specific outputs for 14 more hook events** (Python SDK v0.2.166, PR #1331): `SessionStartHookSpecificOutput` (`additionalContext`, `initialUserMessage`, `sessionTitle`, `watchPaths`, `reloadSkills`), `UserPromptExpansionHookSpecificOutput`, `PostToolBatchHookSpecificOutput`, `StopHookSpecificOutput` and `SubagentStopHookSpecificOutput` (non-error `additionalContext` that keeps the model going), `PermissionDeniedHookSpecificOutput` (`retry`), `PreModelSwitchHookSpecificOutput` (`permissionDecision` of allow, deny or ask; `DEFER` is rejected), `PostModelSwitchHookSpecificOutput`, `ElicitationHookSpecificOutput` and `ElicitationResultHookSpecificOutput` (`action` as the new `ElicitationAction` enum, `content`), `CwdChangedHookSpecificOutput` and `FileChangedHookSpecificOutput` (`watchPaths`), `WorktreeCreateHookSpecificOutput` (required `worktreePath`) and `MessageDisplayHookSpecificOutput` (`displayContent`). Python added 13 of these; `SessionStartHookSpecificOutput` already existed in Python and was simply missing from Java until now. `UserPromptSubmitHookSpecificOutput` gains `sessionTitle` and `suppressOriginalPrompt`, and its one-argument constructor remains. As in the Python SDK, `HookEvent` is unchanged. SDK hook callbacks still register only for its ten events, so most of the new types describe outputs for events a callback cannot yet receive.
- **New hook input fields** (Python SDK v0.2.166, PR #1331). Every `HookInput` now reports `promptId()` (the prompt's UUID, matching `prompt.id` on OpenTelemetry events) and `effort()` (a new `HookEffort` record with the turn's effort `level`). `PostToolUseHookInput` and `PostToolUseFailureHookInput` gain `durationMs`, the tool's execution time excluding permission prompts and hooks. `StopHookInput` and `SubagentStopHookInput` gain `lastAssistantMessage`, `backgroundTasks` (`BackgroundTaskSummary`) and `sessionCrons` (`SessionCronSummary`). All of these are `null` when the CLI omits them. New components are appended, and each hook input record keeps its previous canonical signature as a constructor overload.
- **`SystemInitData`** (Python SDK v0.2.166, PR #1332). A typed view of the `system`/`init` payload: model, cwd, tools, MCP servers (`SystemInitMcpServer`), plugins (`SystemInitPlugin`) and plugin load failures (`SystemInitPluginError`), slash commands, permission mode, fast mode state (`FastModeState`, `FastModeDisabledReason`) and the CLI's `capabilities` for feature detection. Read it with `SystemMessage.initData()`, which returns `null` for other subtypes. The parser still returns a plain `SystemMessage`, and the payload is not validated: omitted fields are `null`, and an enum value this SDK doesn't recognize reads as `null` while the raw value stays in `data()`.

### Changed
- **`includeHookEvents` Javadoc** now notes that the CLI emits the `SessionStart` and `Setup` hook events regardless of the setting (Python SDK #1336).
- **`IncludePartialMessagesExample` asks for summarized thinking explicitly**, using `ThinkingConfigEnabled(8000, ThinkingDisplay.SUMMARIZED)` instead of `MAX_THINKING_TOKENS`. Since CLI 2.1.287, thinking text is omitted unless requested: the `thinking_delta` events still arrive, but empty (Python SDK #1367).
- **`VerbatimPromptsExample` checks the session transcript as well as the reply**, mirroring the Python e2e test. The CLI records an expanded `@`-mention as a `file` attachment. With no tools, the model sometimes dismisses that expansion as a forged tool result and answers UNKNOWN, so the reply alone could understate what was read. The example resolves the transcript from the run's cwd with `ClaudeSDK.projectKeyForDirectory`, and still flags a marker that shows up in the reply.
- **The README's sandbox and hook snippets now compile**, in English and in all five translations. The sandbox snippet passed a `Path` where `allowUnsandboxedCommands` goes and used the old `SandboxIgnoreViolations` shape. The hook snippet called a `HookSpecificOutput.preToolUse()` builder that does not exist; it now constructs a `PreToolUseHookSpecificOutput`. The message-handling snippet also shows `SystemMessage.initData()`.

### Fixed
- **Maven Central publishing works under Maven 3.10.** `central-publishing-maven-plugin` moves from 0.11.0 to 0.12.0. GitHub's Ubuntu 24.04 runner image moved from Maven 3.9.16 to 3.10.0 (Maven Resolver 2), and under it 0.11.0 staged Maven's local-repository bookkeeping, `maven-metadata-local.xml` and `_remote.repositories`, into the bundle. Central rejected that bundle with "Bundle has content that does NOT have a .pom file", which failed the first 0.2.4 publish attempt; nothing was released. With 0.12.0 the bundle again holds only the artifacts, their signatures and checksums, under Maven 3.10.0, 3.9.16 and 3.8.7. The published artifacts are unaffected.

## [0.2.3] - 2026-09-26

Synced with Python SDK v0.2.160 (from v0.2.140).

### Fixed
- **stdin now stays open until the CLI reports the run idle, so a background agent's follow-up turn is served** (Python SDK v0.2.160, PR #1279, issue #1190). The 0.1.24 in-flight task ledger kept stdin open while a tracked background agent was running, but it could not see one that settled *just before* the turn's `result`. That completion still wakes the parent for a follow-up turn, and that turn's hook, permission and SDK MCP requests then failed with "Stream closed", or hooks were silently skipped. The transport now sets `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` unless the caller already named it (in any letter case). The CLI then reports `session_state_changed` frames, and the SDK closes stdin at `idle` after a result instead of at the result itself. Frames marked `sdk_host_only` exist only for the SDK and are dropped before your iterator; opting in with `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS` still shows the unmarked ones. A CLI that sends no state frames behaves as before.
  - The wait for `idle` is bounded **between turns** by `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`, the CLI's own background-wait ceiling (default 10 minutes, `0` for no limit, read from `options.env` before the process environment). The clock restarts at each result and each `running`, and is stopped by main-thread output, by `requires_action`, and by a tracked agent still in flight.
  - **CLI support is still rolling out.** Claude Code 2.1.283, the latest at the time of this release, does not yet honor `CLAUDE_CODE_SDK_READS_SESSION_STATE`. With that CLI the SDK sees no state frames, and stdin still closes at the first result (the Python SDK behaves the same way). To get the fix with such a CLI, opt in yourself with `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1` in `options.env`. The CLI then reports state and the SDK waits for `idle`, but the frames also reach your iterator.
  - Each prompt a streamed `ClaudeSDK.query(Iterator, ...)` writes now waits for its own run, so a later prompt's turn no longer loses stdin because an earlier prompt's run ended. Work the CLI takes up after `idle` (a background task waking it) reopens the run while input is still open.
- **A background agent running longer than 60 seconds no longer loses stdin.** Java still capped the stdin-close wait with `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` (60s by default), a timeout the Python SDK dropped long ago (#731). That cap overrode both the in-flight ledger and the new idle wait. The ceiling above replaces it. `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` now only sets the `initialize` timeout, as it does in Python.

- **Corrected Javadoc that described superseded behavior.** A failed mirror batch is dropped after its retries (or a single timed-out attempt), not delivered at-most-once. `SessionStore.load()` runs once per resume candidate and per subpath, and the store-reading helpers call it too. `SandboxSettings`' `network` key configures the sandbox's own network isolation. `stopTask` completion arrives as a terminal `task_updated`. `MirrorErrorMessage` no longer claims the store is always missing the batch, since a timed-out `append` may still land. The `rewindFiles` Javadoc now uses Java syntax instead of Python's. The `env`, `settings`, `mcpServers` and `sandbox` Javadoc now describes what the transport actually does with each: how `env` merges over the parent environment and which variables the SDK sets, when `settings` is passed as-is or merged with the sandbox settings, and that `mcpServers` paths and JSON strings go straight to `--mcp-config`. The custom-`Transport` overloads now say which options are not applied to a custom transport. `DynamicControlExample` now switches models by the `haiku` alias, because the CLI rejects retired model IDs.

### Added
- **`verbatimPrompts` option** (Python SDK v0.2.157, PR #1269). `ClaudeAgentOptions.builder().verbatimPrompts(true)` marks every user message the SDK writes `client_composed: true`: string and streamed prompts to `ClaudeSDK.query`, and `ClaudeSDKClient.connect(String)`, `query(String)` and `query(Iterator)`. Claude Code then delivers the text exactly as written, with no `@path` file-mention expansion and no slash-command dispatch. Use it when prompt text includes content the end user did not type, so an `@/absolute/path` inside it cannot make Claude Code read a local file. While the option is on, it overwrites any per-message `client_composed`; leave it off and set the field yourself for per-turn control. Requires Claude Code 2.1.248 or later, and the transport logs a warning when an older CLI is detected.
- **`VerbatimPromptsExample` and `BackgroundAgentHooksExample`**, the Java counterparts of the Python SDK's new `test_verbatim_prompts.py` and `test_run_end.py` e2e tests. `SystemPromptExample` gains a `snapshot` demo, and the README gains a "System Prompt" section.
- **System prompt `snapshot`, and `SystemPromptCustom`** (Python SDK v0.2.153, PR #1268). `snapshot` controls whether a session keeps the system prompt it recorded on its first request (`true`) or rebuilds it on every request (`false`), which is useful while iterating on `append` text across resumed calls. Set it with `SystemPromptPreset.claudeCode(...).withSnapshot(...)`, or with the new `SystemPromptCustom.of(prompt, snapshot)`, which is a custom prompt sent as `--system-prompt` like a plain string. It rides on the `initialize` request as `systemPromptSnapshot`: it is sent when `false`, and omitted when unset so the CLI default applies. Requires Claude Code 2.1.257 or later. `SystemPromptPreset` gains a fourth record component; its existing two- and three-argument constructors remain.

## [0.2.2] - 2026-09-17

### Fixed
- **Restored the last missing piece of the Javadoc, by dropping `Automatic-Module-Name`.** 0.2.1 fixed 0.2.0's empty javadoc jar but not completely: `legacyMode=true` keeps `maven-javadoc-plugin` out of modular processing, but it also silently drops packages containing only a `package-info.java`. `in.vidyalai.claude.sdk` is exactly that, so its page was never generated and the 32 `{@link in.vidyalai.claude.sdk.types}` references across the message, hook and permission types resolved to nothing — 32 build warnings, and dead text where a link belonged. Measured across all three configurations: `Automatic-Module-Name` alone documents nothing (0.2.0), with `legacyMode` documents everything but that package (0.2.1), and without either documents everything with zero warnings. `Automatic-Module-Name` was added in 0.2.0 as a convenience for JPMS consumers and has now cost two javadoc regressions, so it is gone; the honest way to get a stable module name is a real `module-info.java`, which this SDK does not yet have. JPMS consumers fall back to the filename-derived `claude.agent.sdk.java`, as they did up to 0.1.25.

## [0.2.1] - 2026-09-17

### Fixed
- **0.2.0's Javadoc jar was empty; this restores it.** 532 bytes and four entries against 1.47 MB and 504 files in 0.1.25, its only content an empty `src/in.vidyalai.claude.sdk/` directory — the modular-javadoc output layout, and the tell. `maven-javadoc-plugin` reads `Automatic-Module-Name` out of `maven-jar-plugin`'s `manifestEntries`, concludes the project is a named module, and switches to modular processing; with no `module-info.java` it then found nothing to document, reported `error: No source files for package in.vidyalai.claude.sdk.types`, and wrote an empty jar. `failOnError=false` kept the build green while publishing it. `legacyMode=true` holds the plugin on non-modular processing: the jar is back to 1.36 MB / 495 files **and** `Automatic-Module-Name` stays in the manifest, so the JPMS module name and the documentation were never actually a trade-off. Maven Central artifacts cannot be replaced, so 0.2.0's javadoc jar stays empty — hence this release.

### Changed
- **The release workflow's `softprops/action-gh-release` step moved from `v2` to `v3`.** The `v2` tag is pinned to the 2.x line, which declares `using: node20`; GitHub-hosted runners now force those onto Node 24 and warn, and once the forcing stops the step breaks rather than warns. `v3.0.0` moved the runtime and changed nothing else, so the step's inputs are unaffected. No effect on published artifacts.
- **The Maven and Gradle install snippets in the READMEs now point at a current release.** They still read `0.1.21`, four releases behind and — since 0.2.0 — contradicting the "Java 17 or newer" requirement stated directly above them, because 0.1.21 requires Java 25.

## [0.2.0] - 2026-09-17

### Changed
- **The Java baseline is now 17, down from 25** ([#3](https://github.com/vidyalai-in/claude-agent-sdk-java/issues/3)). The SDK is compiled with `<release>17</release>`, so it runs on any JDK from 17 onwards. Nothing in the published API changed: sealed interfaces and records are Java 17 features, so consumers on JDK 21+ can still write exhaustive pattern switches over `Message`, `ContentBlock` and `ThinkingConfig` exactly as before. The Java 25 requirement rested on two things — pattern-matching `switch` in six internal methods, and virtual threads — and neither needed to be a requirement of the *consumer's* toolchain.
- **Virtual threads are now selected at runtime rather than required at compile time.** All SDK threads and executors come from a new internal `Threads` helper, which resolves `Thread.ofVirtual()` and `Executors.newThreadPerTaskExecutor` reflectively once into `static final` method handles. On Java 21+ the behaviour is identical to before. On 17-20 it falls back to named daemon platform threads from an unbounded cached pool. Thread names (`QueryHandler-Reader-0`, `SPCTransport-Stderr-0`, `session-store-0`, …) are unchanged on both paths, so thread dumps read the same way. Set `-Dclaude.sdk.virtualThreads=false` to force the platform path on any JDK.
  - The fallback is deliberately **unbounded**, not a fixed pool. `QueryHandler`'s control executor parks a thread for the duration of an SDK MCP tool call, and the `notifications/cancelled` that ends it arrives as a *separate* control request; under a bounded pool that cancellation would queue behind the call it exists to cancel and deadlock.
  - The fallback threads are **daemon** threads, because virtual threads always are. Anything else would turn every SDK thread into a JVM-exit blocker for applications on a 17 runtime.
- **`SessionStoreExecutor`'s documented default is now runtime-dependent.** It is still one thread per task named `session-store-<n>`; those are virtual threads on Java 21+ and daemon platform threads on 17-20. Anyone who called `setDefault(...)` is unaffected.
- **The SDK jar now declares `Automatic-Module-Name: in.vidyalai.claude.sdk`**, so JPMS consumers get a stable module name instead of one derived from the jar filename.

### Fixed
- **Intermittent `cannot find symbol` build failures.** The root cause was `<useIncrementalCompilation>false</useIncrementalCompilation>` in the compiler plugin config. The flag is inverted: setting it to `false` does not disable incremental compilation, it switches the plugin from "recompile the module when anything changed" to timestamp-based stale-source selection, which hands javac a partial source set and relies on javac's *implicit* compilation to supply the rest. That is unsound for Java — a file whose own timestamp did not move is never recompiled even when a type it depends on changed, and any class outside the reference closure of the "stale" files is never written at all. Observed directly: `mvn clean test-compile` reported "Compiling 1 source file" for a module with 47 test sources, and touching a main source produced "Nothing to compile". `SdkVersion.java` kept it permanently armed, because `templating-maven-plugin` regenerates it on every run, so it was always the single stale file javac was given. Removing the flag makes every build compile the full source set.

- **Listing sessions from a `SessionStore` deadlocked under a bounded executor.** `SessionStores.deriveInfosViaLoadConcurrent` fans out one `loadAsync` per session, and the default `loadAsync` submits to `SessionStoreExecutor`. Because the fan-out itself ran as a task on that same executor and then blocked on `.get()`, it was waiting for a slot it was occupying. With the default unbounded thread-per-task executor that merely costs a thread, but with a bounded one — the configuration `SessionStoreExecutor`'s own javadoc offers as an example (`setDefault(Executors.newFixedThreadPool(8))`) — every worker parked and `listSessionsFromStore` never returned. The loads are now issued from the calling thread, with the semaphore parking the caller rather than an executor thread; concurrency is bounded exactly as before at 16. `SessionStoreBoundedExecutorTest` covers single-thread, fixed-pool, paginated and default-executor configurations, and each test carries a `SEPARATE_THREAD` `@Timeout` so a regression fails the build instead of hanging it.

- **Transcript mirroring was dropped entirely under a bounded executor.** Same self-submission shape as the listing bug above: `TranscriptMirrorBatcher` ran each drain as a task on the configured `SessionStoreExecutor`, and the drain then blocked on the `appendAsync` it submitted — which the default implementation submits to that same executor. With a bounded executor the append could never be scheduled, so every flush waited out `sendTimeoutMs` (60s by default) and the batch was dropped through `onError`; `close()` blew its own 5-second budget too. Drains now run on a small shared, daemon, thread-per-task executor owned by the SDK. The adapter itself still runs on the configured executor — that is the caller's lever for bounding their own store work, and only the SDK's blocking coordinator moved off it. `TranscriptMirrorBatcherBoundedExecutorTest` covers flush, repeated flushes and `close()` under a single-threaded executor, and asserts the adapter still runs on the caller's pool.

- **A racy assertion in `TranscriptMirrorBatcherTest`.** `receiveLoop_eagerFlushMode_appendsPerFrameBeforeResult` failed 14 times in 25 runs on Java 17. Two bugs, both in the test rather than in the batcher: its recording `SessionStore` collected entries into a plain `ArrayList` mutated from two executor threads, which corrupts `size()` rather than merely reordering; and it asserted `appendCalls == 2` on the assumption that `flush()` joins an eager drain already in flight, which it does not. It passed on 21+ only because virtual threads happened to win that race. The list is now synchronized and the second append is awaited explicitly, so the test still fails if EAGER ever coalesces frames — which is what it exists to catch.

### Added
- **A CI workflow** (`.github/workflows/ci.yml`) building and testing on JDK 17, 21 and 25 on every push and pull request. The repository previously had no build workflow at all — only a `workflow_dispatch` publish job — so nothing caught a baseline regression. The 17 leg is the baseline; 21 and 25 cover the runtimes where `Threads` takes the virtual-thread path, which `--release 17` alone cannot check. A final step asserts the emitted bytecode is class-file major version 61.
- **`SealedExhaustivenessTest`**, the tripwire that replaces the compiler's exhaustiveness check. A pattern switch over a sealed type with no `default` fails to compile the moment a new subtype is permitted; an `instanceof` chain silently falls through to its `else` instead. This test fails on any new permitted subtype of `Message`, `ContentBlock`, `SDKControlRequestData`, `ControlResponseData`, `PermissionResult` or `ThinkingConfig`, and names every dispatch site to update.
- **`ThreadsTest`**, which exercises both threading paths on any JDK. It reloads `Threads` in a throwaway classloader with `claude.sdk.virtualThreads=false`, so the Java 17 fallback — its naming, its daemon status, and its unboundedness under 64 concurrent blocking tasks — is covered even when the build runs on 25.

## [0.1.25] - 2026-08-20

### Breaking
- **`McpSdkServerConfig.instance()` is now an `McpMessageHandler`, not an `SdkMcpServer`.** `McpSdkServerConfig` is a record, so both the accessor's return type *and* the canonical constructor's descriptor changed: code compiled against 0.1.24 that reads or constructs one needs a recompile. Anyone using `SdkMcpServer.toConfig()` — the documented path — is unaffected. The widening is what makes "bring your own MCP server" possible; see the new SPI below.
- **An unknown tool is now an `isError` result, not a JSON-RPC `-32601`.** The text is Python's verbatim: `Tool '<name>' not found`. The previous behaviour was argued from the MCP specification's error-handling section, which does list unknown tools as protocol errors — but the practical point decides it: an `isError` result reaches the model, which can read it and correct itself, while a JSON-RPC error never does. This removes the last deliberate SDK-MCP divergence from the Python SDK.
- **A tool whose `inputSchema` is not valid JSON Schema is no longer callable.** Validation now fails **closed**, as Python's does. Each schema is checked against its own dialect's meta-schema when the server is built; a tool that fails is logged at `WARNING` and every call to it returns `isError` without running the handler. This is not hypothetical strictness: the validator accepts a malformed schema and then mis-validates against it — `{"type": "bogus"}` compiles and matches nothing, so every call failed citing the caller's arguments rather than the real defect, and `"properties": "a string"` was ignored outright so every call was waved through unchecked. Unknown/vendor keywords remain legal.

### Added
- **`notifications/cancelled` cancels a running tool** (the behaviour Python gained in PR #1218). The CLI does send this — verified live: with `MCP_TOOL_TIMEOUT=5000` and a sleeping tool, an SDK MCP server receives `[initialize, notifications/initialized, tools/list, tools/call, notifications/cancelled]`. The pending call is now answered `-32800 Request cancelled` and any late result is discarded. Because `CompletableFuture.cancel(true)` does **not** interrupt a running task, a handler can only stop if it can see the cancellation: the new **`ToolCallContext`** is that signal, taken as an optional second handler parameter (`(args, context) -> ...`), with `isCancelled()`, `onCancel(Runnable)` and `throwIfCancelled()`. Existing one-argument handlers compile and behave exactly as before. A `@Tool`-annotated method may declare a `ToolCallContext` parameter anywhere in its signature; it is injected and never appears in the published schema.
- **`McpMessageHandler`**, the SPI `McpSdkServerConfig` now holds. Implement it to serve parts of MCP that `SdkMcpServer` does not — resources, prompts, completions — or to adapt a third-party MCP library, without the SDK taking that dependency for everyone. Its `handleMessage` returns `null` for a message that expects no reply, and `default void close()` signals that the connection using the handler is going away (idempotent; the handler stays usable for the next one).
- **`ping` is answered.** It was `-32601`, which a conformant client may read as a dead connection.
- **MCP protocol version negotiation.** The client's requested version was previously ignored and `2024-11-05` returned unconditionally. The server now advertises `2025-06-18` and `2024-11-05` and echoes a requested version it speaks, else answers with the newest it does. `2025-03-26` is deliberately **not** claimed: it made JSON-RPC batching mandatory to receive, and a batch is a top-level array, which `SDKControlMcpMessageRequest.message` types as a map and cannot represent.
- **`ToolResult.json(...)`, `ToolResult.ofContent(...)`, `addJson`, `addResourceLink`, `addResource`, `addContent`.** `json(...)` and a raw-content factory were documented but did not exist. The content factories port Python's `_convert_tool_content`: text and image pass through, a `resource_link` flattens to its name/URI/description, a text resource contributes its text, and binary or unrecognized blocks are dropped with a warning.

### Fixed
- **A notification no longer gets a JSON-RPC response.** Only `notifications/initialized` was special-cased (and it replied with a malformed `{jsonrpc, result}` carrying no `id`); every other notification was answered `-32601` — an error response to a notification, which JSON-RPC forbids. Notifications now produce no reply at all, and the control request that carried one is acknowledged with `{"jsonrpc": "2.0", "result": {}}`, matching Python.
- **A message with no `method` no longer throws.** `switch (method)` on a null threw `NullPointerException` straight out of `handleMessage`, bypassing all the error handling below it; a non-`Map` `params` threw `ClassCastException` the same way. A message with no method is a JSON-RPC response and is now ignored (this server sends the CLI no requests), and malformed `params` is `-32602`.
- **`"arguments": null` no longer reaches the handler as null.** `getOrDefault` returns the *stored* null, so a handler was handed null and typically NPE'd on it. Absent, explicitly null, and non-object all mean no arguments now, as in Python.
- **A tool's `title` is no longer dropped when it declares no annotations.** `tools/list` skipped the whole annotations block when `annotations()` was null — but that block is what emits the title. The title is now sent both at the top level (where MCP 2025-06-18 puts it) and inside `annotations` (where earlier revisions look).
- **An unknown SDK MCP server, or a handler that fails, no longer fails the whole control request.** Both threw, producing a `control_response` error. They are now reported as JSON-RPC `-32601` / `-32603` *inside* `mcp_response`, so one MCP call fails and the control channel stays healthy — the Python SDK's behaviour.
- **The 60-second cap on an SDK MCP tool is gone.** It did not do what it looked like: on timeout the tool kept running (the future was abandoned, never cancelled) and the failure was reported as a control-protocol error, turning "slow" into "broken" while bounding nothing. The CLI already owns this timeout and now signals it, and `close()` drains whatever is left, so there are two real escape hatches where there were none. Python has no SDK-side cap either.
- **Closing a client no longer waits out the control-executor join timeout** when a tool is in flight: `QueryHandler.close()` now tells each SDK MCP server to abandon its pending calls, which nothing else can interrupt.
- **An `Error` thrown while handling a control request no longer vanishes.** Control requests run on a `submit()`ed task whose `Future` nobody reads, so an `Error` disappeared silently and left the CLI waiting forever for a response that could never arrive. It is now logged at `SEVERE`, answered with an error control response, and rethrown. This was found the hard way: a stale IDE-compiled class carrying an "unresolved compilation problem" `Error` made every MCP control request hang with no trace whatsoever.

### Examples
- **`ToolUsage` no longer aborts halfway through.** Three of its four sections capped `maxTurns(3)`. The CLI now spends a turn loading a tool's schema before using it, so `writeFiles()` overran the budget, threw `QueryFailedException`, and killed the process before the Bash and Multiple Tools sections ever ran. Those budgets are 8 now — the failing run needed the headroom for an ordinary retry, having first tried a path outside the working directory.
- **`PermissionCallbacks` actually exercises its callbacks.** Only one of its four sections disabled setting sources; in the other three an allow rule in the user's `settings.json` shadowed the callback exactly as an `allowedTools` entry would, so it never fired — "Simple Allow/Deny" printed an empty tool-use summary, and the input-modification section's redirect never happened, which is how a stray `hello.txt` ended up in the repository root instead of `/tmp`. All four sections now load no settings files. `feature-permissions.md` gains a "Keeping a callback deterministic" section recording the trap and the remedy.
- **`SubagentTranscriptExample` finds transcripts that exist.** It scanned only the 10 most recent sessions, so on a machine with any history it reported "none found" while transcripts sat a few sessions further back. It scans 100 now and says how many it looked through.
- **`McpServer` gains a cancellation and result-content section**, and `examples/README.md` lists all 30 examples rather than 15.

### Notes
- **The official MCP Java SDK was evaluated and deliberately not adopted.** `io.modelcontextprotocol.sdk` 2.0.1 is published by Anthropic, targets Java 17, and `mcp-json-jackson2` pins the very `json-schema-validator` 2.0.4 this SDK already uses. But `mcp-core` hard-depends on `reactor-core`, which would add roughly 2.5MB (three quarters of it Reactor) to a ~3MB runtime footprint and sit oddly beside this SDK's virtual-thread idiom — and 2.0.1 has no `notifications/cancelled` support of its own, so the headline gap would have remained ours to fix regardless. The `McpMessageHandler` SPI is the answer instead: anyone who wants the full protocol surface can adapt the official SDK in their own project and pay for Reactor there.
- **Tests:** 50 new (1032 total), including the first end-to-end coverage of an `mcp_message` control request. That hole is how four of these defects survived.

[0.1.25]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.25

## [0.1.24] - 2026-08-19

### Added
- **SDK MCP tool arguments are validated against the tool's `inputSchema`** before the handler runs, as the MCP specification requires of servers ("Servers **MUST** validate all tool inputs"). A call that does not match the schema comes back as a `tools/call` result with `isError: true` and the text `Input validation error: …`, and the handler is never invoked. Previously nothing was validated: the arguments went straight to the handler, which typically failed on them and leaked JVM internals to the model — `class java.lang.String cannot be cast to class java.lang.Number (… loader 'bootstrap')` for a mistyped argument, an NPE message for a missing one. Neither tells a model what to fix, and a tool with side effects could have half-applied one before throwing. New dependency: `com.networknt:json-schema-validator`, pinned to the 2.x line because 3.x is built against Jackson 3 and would add a second JSON stack beside the Jackson 2 this SDK ships. It brings `slf4j-api` transitively — see the SLF4J note in `CLAUDE.md`; the SDK deliberately ships no logging binding.
- **`ResultException` carries the error result's payload** (Python SDK v0.2.140, PR #1205): the CLI ends a failed run by emitting a `result` message with `is_error: true` and *then* exiting non-zero. The SDK already replaced the bare "exit code 1" `ProcessException` with the result's error text, but the text was all the caller got — branching on *why* a run failed meant string-matching it. That replacement is now a **`ResultException`**, a `ProcessException` subclass (so existing `catch (ProcessException e)` handlers are unaffected) exposing `subtype()`, `errors()`, `result()`, `apiErrorStatus()`, `terminalReason()`, `sessionId()` and the raw `data()`, with the original exit error as its `getCause()`. The message-stream iterator now rethrows the exception the reader actually failed with instead of flattening it to a `ClaudeSDKException(String)`, so a `CLIConnectionException` or `CLIJSONDecodeException` keeps its type and payload too. You normally meet it as `QueryFailedException.getCause()` — the collecting `ClaudeSDK.query(...)` wraps it so the messages already received are not lost; it is thrown directly only by a failed control request, such as an `initialize` the CLI refuses at startup. `ClaudeSDKClient.receiveResponse()` does not throw it: that iterator stops at the `ResultMessage` (exactly as Python's `receive_response()` does), so check `ResultMessage.isError()` there instead.
- **`forwardSubagentText` option** (Python SDK v0.2.140, PR #1206): a subagent spawned through the Agent tool only surfaces its `tool_use` / `tool_result` blocks in the parent stream — enough for a progress heartbeat, not enough to render what it said. `ClaudeAgentOptions.builder().forwardSubagentText(true)` asks the CLI to forward the subagent's text and thinking blocks the same way, as `AssistantMessage` objects whose `parentToolUseId` is the spawning Agent `tool_use` id. Sent on the `initialize` control request and only when enabled, so older CLIs see the request unchanged. New `ForwardSubagentTextExample` runs the same prompt with the option off and on, and `feature-agents.md` gains an "Observing a subagent's output" section.
- **`SessionMessage.parentAgentId()`**, and `parentToolUseId()` is now populated for subagent reads (Python SDK v0.2.140, PR #1207): a subagent's transcript lines do not record which Agent `tool_use` spawned it — that lives in the `agent-<id>.meta.json` sidecar next to the transcript (and in the `agent_metadata` entry a `SessionStore` receives in its place). `getSubagentMessages()` and `getSubagentMessagesFromStore()` now read it, so every message they return is attributable to the spawning tool call, with `parentAgentId` naming the spawning subagent for nested subagents. A missing, corrupt, non-object, or non-string-valued sidecar degrades to null rather than failing the read. `SessionMessage` gains a backwards-compatible constructor without the new field, and `SubagentTranscriptExample` now reports which Agent `tool_use` spawned each transcript it prints.

### Changed
- **A tool handler that throws is now reported as an `isError` result, not a JSON-RPC error.** A tool that fails while running has produced a result, not an unprocessable request, and the specification reports those "in tool results with `isError: true`" so the model can read the failure and adapt. In practice the CLI already degraded the old `-32603` into an `isError` result, so the visible change is that the text arrives verbatim instead of prefixed with `Tool invocation failed: ` — confirmed against CLI 2.1.235, where a throwing tool and a tool returning `isError` are now indistinguishable to the model. An unknown tool is still answered with `-32601`: the specification lists "Unknown tools" under protocol errors, so Java keeps that deliberately, diverging from Python.

  **Breaking for anyone asserting on the wire shape:** a failing `tools/call` no longer produces a JSON-RPC `error` object. `SdkMcpTest.testServerErrorHandling` was updated accordingly.
- **`canUseTool` works with string prompts** (Python SDK v0.2.140, PR #1204): `ClaudeSDK.query(String, options)` rejected a `canUseTool` callback with "requires streaming mode". That restriction never reflected the transport: a string prompt is written over stdin as a single streamed message like any other, so the control protocol — and therefore the callback — was available all along. The `IllegalArgumentException` is gone; the callback and `permissionPromptToolName` remain mutually exclusive. The validation is now shared by `query()` and `ClaudeSDKClient.connect()` instead of being duplicated with a divergent set of checks. `PermissionCallbacks` gains a section demonstrating the one-shot form; it disables setting sources, because an allow rule in the user's `settings.json` (a bare `Write(*)` is enough) shadows the callback just like an `allowedTools` entry does, and the shadowing advisory cannot see settings-file rules to warn about it.
- **A typed control-request failure is no longer wrapped** (same PR family): `initialize()` and `sendControlRequest()` wrapped every failure in `ClaudeSDKException("Failed to initialize: …")` / `("Control request failed: …")`, which flattened the `ResultException` built for a refused resume back into an opaque base exception. An already-typed `ClaudeSDKException` now propagates as-is (matching Python's `raise result`); opaque failures still get the wrapper.

### Fixed
- **`canUseTool` alone no longer closes stdin early** (Python SDK v0.2.140, PR #1204): permission prompts are served over the control protocol exactly like hooks and SDK MCP servers — the CLI blocks on a `control_response` arriving over stdin. `streamInput()` held stdin open for hooks and SDK MCP servers but not for a `canUseTool` callback, so a run configured with only a callback closed stdin at end of input and every later permission request failed CLI-side with "Stream closed". The callback now counts as a bidirectional need.
- **A failing prompt iterator no longer hangs the run** (same PR): if the caller's `Iterator` threw, `streamInput()` skipped `endInput()` entirely — the CLI then waited for input that would never come and the consumer's iteration never finished. The close now happens on that path too. Conversely, when *nothing* was written there is no result to wait for, so stdin closes immediately instead of waiting out the stream-close timeout.
- **A stray `type` key in a subagent's `.meta.json` no longer shadows the `agent_metadata` marker** (Python SDK v0.2.140, PR #1207): `importSessionToStore()` built the store entry by writing the synthetic `"type": "agent_metadata"` discriminator *first* and then merging the CLI-owned sidecar over it, so a sidecar carrying its own `type` silently replaced the marker — the entry was then read back as a transcript line. The discriminator is written last. In the same path, a corrupt or non-object sidecar aborted the whole import with an `IOException`; it is now treated as absent, and the transcript still imports.
- **A malformed `errors` field no longer rejects the whole result frame**: `MessageParser` cast `errors` to `List<String>` unchecked, so a bare string (or any other shape) from an older or buggy emitter raised `MessageParseException` and the caller lost the result entirely. A bare string is now kept as a single-element list and any other shape is ignored, matching Python, which does no type check on this field. The error text built from the field tolerates the same shapes, and drops blank entries so the text and `ResultException.errors()` always agree.
- **An API failure no longer reports itself as "success"**: a run that ends on an API error arrives as `subtype: "success"` with `is_error: true`, an empty `errors[]` and the prose in `result` — which produced the self-contradictory `Claude Code returned an error result: success`. The text is now picked as `errors[]`, then `result`, then a non-`success` `subtype`, then `API error (HTTP <status>)`.

### Notes
- Python SDK v0.2.139 is a bundled-CLI version bump only (2.1.233). v0.2.140 also bumps the bundled CLI to 2.1.235. The Java SDK resolves the CLI from `PATH` rather than bundling it, so there is nothing to track.
- **Known divergence, unchanged by this release:** the in-process SDK MCP server reports a failed `tools/call` (unknown tool, handler exception) as a JSON-RPC error, where Python returns a successful response with `isError: true`, and Java does not validate arguments against a tool's declared input schema before invoking the handler. This pre-dates the sync — Python inherited that behavior from the `mcp` library's `@call_tool` decorator, and PR #1218 only moved it into SDK code so both mcp majors match. Tracked in `docs/PYTHON_SDK_PARITY.md` (§7, Known Behavioral Divergences).
- Python SDK PR #1218 ("Support mcp 2.x alongside 1.x for in-process SDK MCP servers") is **not applicable**: it makes the Python SDK work against both major versions of the `mcp` PyPI package by delegating JSON-RPC dispatch to that library's in-memory transport. The Java SDK's `SdkMcpServer` is self-contained — it has no third-party MCP library to be compatible with — so there is no equivalent change.

### Synced
- Python SDK v0.2.138 → v0.2.140 (commits 961aff8c..a4eaba4a)

[0.1.24]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.24

## [0.1.23] - 2026-08-14

### Added
- **`ConversationResetMessage` for the CLI's `conversation_reset` frame** (Python SDK v0.2.137, PR #1196): in streaming-input mode one connection carries many user turns, and a `/clear` — or any other flow that discards the transcript mid-session — resets the conversation *and* zeroes the running totals reported on subsequent `ResultMessage` objects. The CLI announces this with a top-level `conversation_reset` frame, which `MessageParser` dropped through its forward-compatibility fallthrough, so applications never saw resets they did not initiate and had no signal to snapshot totals before they zero. The frame now parses into a `ConversationResetMessage` record (`newConversationId`, `uuid`, `sessionId`). Note that `newConversationId` is a UI key for the fresh transcript, *not* the `sessionId` of subsequent messages — read that from the next message. **Breaking:** this widens the sealed `Message` interface, so an exhaustive `switch` over `Message` with no `default` no longer compiles until a `ConversationResetMessage` case is added. Code that raises on unrecognised message classes will now also see a frame that was previously dropped silently.
- **Message origin on `UserMessage` and `ResultMessage`** (Python SDK v0.2.137, PR #1199): in streaming-input mode one connection interleaves the turns the application sends with turns the session injects on its own — background-task notifications, fired scheduled-task prompts, MCP channel messages, messages relayed from peer sessions. The CLI attributes these with an `origin` object on user messages and forwards the triggering message's origin on each result; the parser dropped the field entirely, so a consumer could not tell "this result answers my prompt" from a task-notification follow-up. New `origin()` accessor on both types, typed as `MessageOrigin` with the per-kind fields (`server`, `from`, `name`, `fromSession`, `senderTaskId`, `body`, `verifiedPeerPid`, `subkind`) plus `MessageOriginKind` and `TaskNotificationOriginSubkind` enums. Null means the CLI did not attribute the message — prompts sent through `query()` arrive that way unless the host stamps `"origin": {"kind": "human"}` on the message map itself (only the `human` kind is honored from an SDK host). Both records gain a backwards-compatible constructor without the new field.

  Where Python passes the CLI's dict through verbatim as a `TypedDict`, Java models the documented keys and keeps the full object on `raw()`, following `RateLimitInfo`/`ModelUsage`. A kind or sub-kind newer than this SDK models leaves the enum null rather than rejecting the frame; the wire string stays readable via `kindValue()` / `raw()`, and `isHuman()` is false for it — matching Python's "treat anything unrecognized as not human".
- **`resumeSessionAt` / `resumeDropsTurn` for truncating resume** (Python SDK v0.2.137, PR #1198): `resumeSessionAt` loads a resumed conversation only up to and including a given transcript-entry UUID, branching from an earlier point (pair with `forkSession`). `resumeDropsTurn` makes that truncation safe: given the UUID of the user prompt whose turn you intend to discard, the CLI validates at load time that every entry past the fork point belongs to that turn and refuses otherwise — so a queued user message or task notification the session absorbed mid-turn, which the caller never observed, is not silently discarded. A refusal surfaces as an exception whose message contains `Resume rejected by --resume-drops-turn:`; treat it as deterministic and resume plainly rather than retrying. Both are emitted in `--flag=value` form with the same Windows cmd-metacharacter rejection as `resume`/`sessionId`. `resumeDropsTurn` is forwarded whenever non-null — an empty string reaches the CLI and is rejected there as malformed, rather than being dropped by the SDK and silently disarming a guard the caller believes is armed. No SDK-side validation of the option combination is added; like the TypeScript SDK this defers to the CLI.

### Fixed
- **Seed user `settings.json` into the temp config dir on `SessionStore` resume** (Python SDK v0.2.137, PR #1197): on a `SessionStore`-backed resume the SDK runs the CLI under a temporary `CLAUDE_CONFIG_DIR` seeded from the caller's real one. The seed was `.credentials.json` (refresh token redacted) and `.claude.json` only — user `settings.json` was left behind, and with it `apiKeyHelper` (a fourth auth mechanism alongside the credentials file, the macOS Keychain and env vars) plus the user's `env`, `hooks` and `permissions`. A host authenticating solely via `apiKeyHelper` therefore failed with **"Not logged in"** the moment it resumed from the store, with nothing in the error pointing at why. `settings.json` and `cowork_settings.json` are now copied through a transform that drops only the keys that misbehave under a redirected config dir: `enabledPlugins` / `extraKnownMarketplaces` (which would reconcile against the always-empty temp plugin cache and network-install every declared marketplace on each resume) and `env.CLAUDE_CONFIG_DIR` (which would point the subprocess's config reads away from the temp dir). A UTF-8 BOM (PowerShell-written settings) is tolerated; content that is not valid UTF-8, or does not parse as a JSON object, is copied byte-for-byte; output is written owner-only inside the owner-only temp dir.
- **An unreadable seed file no longer aborts a resume that would otherwise succeed** (same PR): the seed files are best-effort enrichment, so anything other than "missing" — a permissions error, or a directory or FIFO where a file was expected — is now logged and skipped rather than propagated. A FIFO in particular would have blocked the read forever. A copy that fails midway removes the partial destination so the subprocess cannot misparse a truncated file.
- **`ClaudeSDKClient.query(Iterator)` no longer ends the session** (Java-side parity fix, found while validating the examples for this release): the overload handed its iterator to `QueryHandler.streamInput()`, which closes the CLI's stdin once the iterator is exhausted — that is correct for the one-shot `ClaudeSDK.query()` API it was written for, but on a live client it ended the session. The CLI exited, and the next `query()`/`sendMessage()` failed with `ProcessTransport is not ready for writing`, so the only API that can send a raw message map was effectively single-shot. Since a raw map is the only way to stamp `origin`, send structured content blocks, or set an explicit `uuid`, this made those features unusable beyond the first turn. The client now writes each message straight to the transport and leaves stdin open, matching Python's `ClaudeSDKClient.query()`; the one-shot path still uses `streamInput()` and is unchanged. Messages are written before the call returns, so successive calls stay ordered — drive a lazy or unbounded iterator from your own thread. **Also:** `session_id` is now filled in with `"default"` on any streamed message that omits it (Python does the same), a new `query(Iterator, String sessionId)` overload takes the session explicitly, and the caller's maps are copied rather than mutated when the field is added. With the background submit gone, the client's per-connection streaming `ExecutorService` — created on every `connect()` and torn down on every `disconnect()` — had no remaining use and was removed along with its shutdown path; internal only, no API change.
- **A collecting query no longer discards the messages it already gathered** (Java-side parity fix, found while running the examples for this release): the CLI reports `error_max_turns` and `error_max_budget_usd` by emitting a *complete* turn — assistant messages plus a final `ResultMessage` carrying the subtype, cost and usage — and only then exiting non-zero. `ClaudeSDK.query(...)` collected those messages into a list and then rethrew bare from the iterator, so the list was dropped on the floor and the caller was left with an error string. A streaming consumer never had this problem (`receiveMessages()`/`receiveResponse()` hand over each message and raise only at the end), and neither does Python, whose `query()` is a generator that yields everything before raising. The collecting API must either return or throw, so it now throws the new **`QueryFailedException`** — a `ClaudeSDKException` subclass, so existing `catch` blocks are unaffected — carrying `partialMessages()` plus a `resultMessage()` convenience accessor for the final result. This makes `maxTurns`/`maxBudgetUsd` genuinely usable: reaching a cap you set yourself is an expected outcome, and you can now see what was spent getting there. `MaxBudgetExample` was rewritten around it (it had been dying at its second section, never reaching the "tight budget" demo it exists to show).
- **A refused resume reports why, not just "exit code 1"** (Python SDK v0.2.137, PR #1198): the CLI reports a refused resume as an error result on stdout followed by a non-zero exit, *before* it answers the SDK's `initialize` request. The read loop already replaced the bare `ProcessException` with the result's error text for the message stream, but pending control requests — including that in-flight `initialize` — still received the raw exception, so callers saw `Command failed with exit code 1` with the actual reason discarded. Pending control requests now receive a `ProcessException` carrying the same `Claude Code returned an error result: …` text and the original exit code. This also improves e.g. resuming a nonexistent session, which takes the same path.

### Notes
- Python SDK v0.2.131–v0.2.136 and v0.2.138 are bundled-CLI version bumps only (2.1.223–2.1.228, 2.1.231–2.1.232). The Java SDK resolves the CLI from `PATH` rather than bundling it, so there is nothing to track.

### Synced
- Python SDK v0.2.130 → v0.2.138 (commits e8238a3c..961aff8c)

[0.1.23]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.23

## [0.1.22] - 2026-08-05

### Added
- **`allowUnsafeWindowsBatchCli` opt-in for npm `claude.cmd` deployments** ([#2](https://github.com/vidyalai-in/claude-agent-sdk-java/issues/2)): the Windows batch-script refusal added in 0.1.21 left centrally-managed deployments — where software distribution is controlled and migrating to the native `claude.exe` needs a longer transition — with no option but to pin an old SDK or fork it. `ClaudeAgentOptions.builder().allowUnsafeWindowsBatchCli(true)` waives the refusal. Default is `false`; nothing changes for callers who do not set it.

  This is deliberately not a plain bypass, because a bare waiver would restore the whole `cmd.exe` re-parse hole. Investigating the JDK showed why the refusal was right on Java's own terms and how to narrow the waiver: `ProcessImpl` reads `jdk.lang.Process.allowAmbiguousCommands` with a default of `"true"`, which selects a legacy mode whose escape set is **empty** — nothing but whitespace is quoted and embedded quotes are accepted. On a stock JVM, Java is exposed to this class exactly as Node.js was. Setting the property to `false` instead selects `VERIFICATION_CMD_BAT` for a non-`.exe` target, where the JDK quotes `" < > & | ^` and rejects any argument carrying a quote.

  So the opt-in requires that mode and supplies the part the JDK omits: (1) `connect()` throws `CLIConnectionException` unless `jdk.lang.Process.allowAmbiguousCommands=false`, matching the JDK's own `!"false".equalsIgnoreCase(value)` reading rather than inventing separate truthiness; (2) every CLI argument is swept for `& | < > ^ % ! "` and CR/LF, throwing `IllegalArgumentException` naming the offending option — `%` and `!` are absent from the JDK's escape set, and quoting does not stop `%VAR%` expansion, so an unquoted `%FOO%` expanding to `x&calc` would be re-parsed; (3) a `WARNING` is logged once per transport naming the accepted risk. The net attack surface is narrower than simply not having the check. **Residual risk:** cmd.exe still expands `%VAR%` from the environment, which an argv sweep cannot address. POSIX is unaffected. The default refusal message now names the opt-in so users who hit the wall can find it.

### Security
- **Validate skill names before they reach `--allowedTools`** (Python SDK v0.2.129, PR #1145): names passed to `ClaudeAgentOptions.builder().skills(List)` were formatted into the CLI's `--allowedTools` value unchecked. The CLI splits that value into permission rules on commas and spaces outside parentheses, and its tokenizer honors no escape sequences — escaping exists only in the per-rule grammar, applied *after* splitting — so a name carrying a delimiter cannot be passed through reliably: what it tokenizes into depends on what surrounds it. `skills(List.of("x),Bash(*"))` emitted `Skill(x),Bash(*)`, granting the session unrestricted `Bash`. `applySkillsDefaults()` now validates each name before formatting it, so the rejection surfaces at `connect()` before the CLI is spawned. Rejected with `IllegalArgumentException`: parentheses, commas, control characters (C0, DEL, C1), byte-order marks, and empty or whitespace-only names. Ordinary names are unaffected — plugin-qualified (`myplugin:pdf`), interior spaces, single backslashes, and non-ASCII all still build the same argv as before.

### Changed
- **Skill names that could never match are now rejected instead of silently ignored** (same PR). **Breaking:** `skills(List.of("*"))` and `skills(List.of("plugin:*"))` throw — use `.skillsAll()` to enable every skill, or add a `Skill(...)` entry to `allowedTools` directly for prefix matching. A leading `/` (`"/commit"` — the slash-command form rather than the canonical name), surrounding whitespace (the Skill tool trims the invoked name before matching), consecutive backslashes (the per-rule parser collapses them, so the rule would name a different skill), and a trailing unpaired backslash now throw as well. Each previously built a well-formed rule that matched nothing, leaving the skill quietly unavailable.
- Two checks diverge from the Python SDK, deliberately. **Surrogates:** Python rejects every surrogate code point — sound there, since a `str` holds code points and an astral character is one non-surrogate item, so any surrogate present is unpaired by construction. Java strings are UTF-16, where an astral character *is* a high/low pair, so that rule would reject ordinary names like `"𝕤kill"`; only lone surrogates are rejected here. **Whitespace:** `String.strip()` follows `Character.isWhitespace`, which leaves the non-breaking spaces (U+00A0, U+2007, U+202F) that Python's `str.strip()` removes, so the padding check unions it with `Character.isSpaceChar`. U+FEFF stays out of both and is rejected as an invalid character, exactly as in Python.
- Python's `_reject_non_list_skills` guard is ported as `rejectNonListSkills` even though Java's builder (`skills(List)` / `skillsAll()`) already makes a bare string or non-list iterable unreachable — a raw-typed or reflective caller now fails closed rather than silently installing no skill filter.

### Notes
- Python SDK v0.2.130 is a bundled-CLI version bump only (2.1.222). The Java SDK resolves the CLI from `PATH` rather than bundling it, so there is nothing to track.

[0.1.22]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.22

## [0.1.21] - 2026-07-29

### Security
- **Refuse to spawn `.bat`/`.cmd` CLI scripts on Windows** (Python SDK v0.2.124, PR #1127): follow-up to the argv-injection fix in #1123. Windows has no shebang mechanism — the OS runs a batch script by rewriting the spawn into `cmd.exe /c`, and cmd.exe re-parses the whole command line. Argument quoting follows the MSVCRT argv rules, not cmd.exe's, so cmd.exe metacharacters inside an argument value (a `--resume` session title, the `--mcp-config` JSON, a system prompt) reach cmd.exe unescaped and can execute injected commands before the CLI even starts. The `--flag=value` form from #1123 does not help here: once cmd.exe re-parses the string there is no argv boundary left to protect. This is the "BatBadBut" class (CVE-2024-27980), and refusing is the same remediation Node.js shipped. `SubprocessCLITransport.connect()` now rejects a `.bat`/`.cmd` path immediately after the CLI path is resolved and before anything is spawned with it, so it covers PATH discovery, an explicit `cliPath`, and the version probe alike. The extension test normalizes the path the way Win32 does — trailing dots and spaces stripped, NTFS alternate-data-stream specs (`claude.cmd:stream`, `claude:evil.cmd`) covered in both directions, drive-relative `C:claude.cmd`, a bare `.cmd` treated as an extension — and classifies *every* path component, so no `.`/`..` normalization trick reaches the spawn. Plain string logic, not `Path`, so it behaves identically on the POSIX hosts the tests run on and the Windows hosts it guards. **Behavior change on Windows only:** launching a `.bat`/`.cmd` CLI now throws `CLIConnectionException`; use the native installer (`irm https://claude.ai/install.ps1 | iex`) or point `cliPath` at a `claude.exe`.
- **Windows CLI discovery prefers a native `claude.exe`** (same PR): PATH is now swept for `claude.exe` in full before any extensionless entry is considered, so a git-bash / WSL wrapper script named `claude` in an early PATH directory no longer shadows a real `claude.exe` installed in a later one. The Windows fallback probes only `~/.local/bin/claude.exe` — the POSIX-shaped locations are skipped because an extensionless match there would preempt the explanatory refusal with an opaque spawn failure, and a driveless `/usr/local/bin/claude` resolves against the current drive, a path another local user can create. When nothing native is discoverable, `claude.cmd`/`claude.bat` is returned as a last resort specifically so `connect()` raises the batch-script refusal (with remediation) rather than a bare not-found error. POSIX discovery is unchanged.
- **Reject cmd.exe metacharacters in `resume`/`sessionId` on Windows** (same PR): defense in depth. With batch spawning refused these characters are already harmless, but `resume` and `sessionId` are the values applications most often take from external input, so they now throw `IllegalArgumentException` on Windows when they contain `& | < > ^ % ! "` or CR/LF — keeping them inert even if a cmd.exe hop is ever reintroduced. No format is imposed beyond that (resume values may be arbitrary session titles, not only UUIDs). POSIX behavior is unchanged.
- **Bind dash-leading `extraArgs` values with `--flag=value`** (same PR): the remaining two-token call site. A dash-leading value in the two-token form parses as a separate CLI flag rather than as the option's value — the same injection class #1123 closed for `resume`/`sessionId`.

### Added
- **`ResultMessage.terminalReason`** (Python SDK v0.2.126, PR #1142): surfaces why the query loop ended — `"completed"`, `"max_turns"`, `"aborted_streaming"`, `"aborted_tools"`, etc. The CLI has always emitted `terminal_reason` on the result frame; the SDK was dropping it. A value of `"aborted_streaming"` or `"aborted_tools"` means the turn was cancelled via `ClaudeSDKClient.interrupt()`, giving callers an explicit cancelled marker without a new result subtype. Null when the CLI did not report one (older CLI versions, or a result that bypassed the query loop such as a local slash command). Mirrors the TypeScript SDK's `SDKResultMessage.terminal_reason`.
- **`ModelUsage` type for `ResultMessage.modelUsage`** (Python SDK v0.2.126, PR #1143): `modelUsage` is now `Map<String, ModelUsage>` instead of `Map<String, Object>`. `ModelUsage` mirrors the TypeScript SDK's shape (`inputTokens`, `outputTokens`, `cacheReadInputTokens`, `cacheCreationInputTokens`, `webSearchRequests`, `costUsd`, `contextWindow`, `maxOutputTokens`) plus the two fields a newer CLI adds: `canonicalModel`, a stable key for client-side rate-table lookups across provider-specific model ids and aliases (Bedrock ARNs → `claude-opus-4-7`), and `provider` (`firstParty`, `bedrock`, `vertex`, …). Following the house pattern set by `RateLimitInfo`, each entry also keeps the verbatim CLI map as `raw()`, so unmodeled fields stay reachable. Unlike Python — where the change is type-only because a `TypedDict` is a `dict` at runtime — this is a **source-incompatible change** for callers that read `modelUsage()` values as `Map`; read the typed accessors, or `raw()` for the old shape.

### Fixed
- **Do not close stdin on a result frame while tasks are in flight** (Python SDK v0.2.127, PR #1103, issue #1088): a `result` frame ends one *turn*, not the *run*. A background task keeps running past it and still needs stdin for hook and SDK-MCP control responses, but `QueryHandler` closed stdin on the first result frame — so a still-running subagent's SDK-MCP tool calls failed with `"Stream closed"` and its `PreToolUse` hooks were *silently bypassed*, letting built-in tools execute with no callback delivered and deny-gate hooks stop gating. `QueryHandler` now tracks in-flight tasks from the `task_started` / `task_notification` / terminal `task_updated` lifecycle frames and only treats a result as run-ending when none are in flight; each task completion wakes the parent for a follow-up turn that ends in such a result, which also makes *chained* background tasks work. Only `local_agent` and `local_workflow` are tracked: a background shell may never reach a terminal status, and since the CLI in stream-json mode exits only on stdin EOF, tracking one would withhold the close forever rather than briefly.

### Synced
- Python SDK v0.2.123 → v0.2.128 (commits 2d4ef946..f8b9ec92)
- v0.2.124: Windows batch-script refusal (#1127, ported above).
- v0.2.125, v0.2.128: CLI bumps 2.1.217 and 2.1.220 (no API changes). Java resolves the CLI from `PATH` rather than bundling it, so CLI version bumps are informational only.
- v0.2.126: `terminal_reason` (#1142) and typed `model_usage` (#1143), both ported above.
- v0.2.127: in-flight task tracking before stdin closure (#1103, ported above).

[0.1.21]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.21

## [0.1.20] - 2026-07-23

### Added
- **`ImageBlock` and `DocumentBlock` content blocks.** Reading a PDF with the `Read` tool makes the CLI emit a short `tool_result` announcing the page count, followed by a *separate* user message carrying the file itself — either as one `image` block per rendered page (`image/jpeg`, base64) or as a single `document` block holding the whole PDF (`application/pdf`, base64). Both shapes were observed from CLI 2.1.218 against the same 1.5 MB file on different runs, so both are modelled. `MessageParser` previously rejected both with `MessageParseException: Unknown content block type`, which meant *any* agent granted `Read` over a directory of PDFs died mid-run without ever mentioning images or documents in its own configuration. `source` is kept as the raw map — the API defines `base64`, `url`, `file`, `text` and `content` source shapes and can add more — with `sourceType()`, `mediaType()` and `data()` covering the base64 case.
- **`UnknownBlock` for unmodelled content block types.** `MessageParser.parse()` already returns `null` for an unrecognised *message* type so that a newer CLI does not crash an older SDK; content blocks now get the same forward compatibility instead of throwing. An unrecognised block is preserved whole as an `UnknownBlock` (`type()` plus the raw map) and logged once per type at `WARNING` from `in.vidyalai.claude.sdk.internal.MessageParser`. This is what `image` and `document` needed and did not have: the old behaviour killed the reader thread, discarded every other block in the message — including text the model had already produced — and surfaced as a JSON decode failure naming a type the caller never asked for.

### Notes
- `ContentBlock` is sealed, and its `permits` clause has grown by three. An exhaustive `switch` over it in caller code will no longer compile until the new types are handled; add an `UnknownBlock` branch rather than a `default`, so the next addition is still a compile error rather than a silent fallthrough.
- **Reading PDFs requires raising `ClaudeAgentOptions.maxBufferSize`.** These blocks are base64, four bytes per three, on a single line of CLI stdout: a 1.5 MB PDF is a ~2.1 MB line against the 1 MB default. The default is unchanged (it matches the Python SDK), so callers that read files of any size must set it explicitly.

[0.1.20]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.20

## [0.1.19] - 2026-07-19

### Security
- **Pass `resume`/`sessionId` as `--flag=value` to prevent argv flag injection** (Python SDK v0.2.120, PR #1123): `SubprocessCLITransport.buildCommand()` now emits `--resume=<value>` and `--session-id=<value>` as single argv tokens instead of the two-token form (`--resume`, `<value>`). The CLI declares `--resume` with an *optional* value, so in the two-token form a dash-leading value is not bound to the flag and is parsed as an independent CLI flag — letting an application that routes untrusted input into `resume`/`sessionId` (e.g. a "resume my session" endpoint taking a session ID from a request) inject arbitrary flags. For example, `resume("--version")` silently ran `claude --version` and yielded zero messages; an injected value-taking flag escalates further. The equals form always binds the value to the flag, and the CLI then rejects a dash-leading value as an invalid session ID. This is argv-level (one argument per option, no shell involved) — flag injection, not command execution — and only affects apps forwarding untrusted input into these options. Matches the `--setting-sources=` style already used elsewhere in `buildCommand()`; the TypeScript SDK shipped the same fix in 0.3.208.

### Synced
- Python SDK v0.2.113 → v0.2.123 (commits 5513b209..2d4ef946)
- v0.2.120: `--resume`/`--session-id` flag-injection fix (#1123, ported above). Also PR #1117 (validate `CLAUDE_CLI_VERSION` + drop shell interpolation in build scripts) — Python build-script hardening, N/A for Java, which resolves the CLI from `PATH` rather than bundling it.
- v0.2.114-0.2.119, v0.2.121-0.2.123: CLI bumps 2.1.205-2.1.215 (no API changes) plus Python-repo CI/tooling only — Slack-notification field escaping (#1116), workspace-trust for project-scoped grants (#1085), and new build/download-CLI test coverage. Java resolves the CLI from `PATH`, so CLI version bumps are informational only.

[0.1.19]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.19

## [0.1.18] - 2026-07-08

### Added
- **`canUseTool` shadowing warning** (Python SDK v0.2.111, PR #1081): a new `CanUseToolShadow` helper logs a `WARNING` when a `canUseTool` callback is registered alongside options that auto-approve tool calls before the callback would ever fire — `allowedTools` entries that allow a whole tool (`"Read"`, `"Read()"`, `"Read(*)"`) or `permissionMode=BYPASS_PERMISSIONS`. Emitted once per query construction from `ClaudeSDKClient.connect()` and `ClaudeSDK.query(Iterator)` streaming setup. Advisory only (never throws): shadowing can be intentional. `skills("all")` is accounted for (it injects a bare `Skill` allow rule). Java uses `java.util.logging` in place of Python's `warnings`/`CanUseToolShadowedWarning`; suppress by configuring the `in.vidyalai.claude.sdk.internal.CanUseToolShadow` logger level.

### Fixed
- **`MessageParseException` on non-dict content blocks** (Python SDK v0.2.111, PR #1058): `MessageParser` now raises an explicit `MessageParseException` ("Invalid content block (expected dict, got …)" / "Invalid assistant content (expected list, got …)") when the CLI emits a message whose `content` is a bare string or whose content list holds a non-object element, instead of surfacing a raw `ClassCastException`. Both `user` and `assistant` messages are covered.
- **No longer stop tracking a still-running CLI child on close** (Python SDK v0.2.111, PR #1082): `SubprocessCLITransport.close()` now removes the process from the active-children set only after confirming it is no longer alive (`!process.isAlive()`). A process that survived the terminate/kill escalation (kill raced, or `waitFor` timed out) stays tracked so the JVM shutdown-hook reaper still gets a chance at it, instead of being leaked.

### Synced
- Python SDK v0.2.103 → v0.2.113 (commits 7f74cdf6..5513b209)
- v0.2.111: four bug fixes — `canUseTool` shadowing warning (#1081, ported above); non-dict message content → `MessageParseException` (#1058, ported above); shield subprocess cleanup from cancellation + keep an un-reaped child tracked (#1082, behavioral part ported; the anyio `CancelScope` shielding is Python-async-specific — Java's `close()` is synchronous and always runs to completion); e2e stderr test cwd fix (#1084 — Python test infra, N/A).
- v0.2.111: **silent whitespace loss on NDJSON lines >64 KiB (#1083) — N/A for Java.** The Python fix reframes chunk-based stream reads for stdout *and* stderr (anyio yields ≤64 KiB chunks, and the old code stripped each chunk, dropping whitespace at a seam inside a JSON string). Java reads both stdout and stderr with `BufferedReader.readLine()`, which reassembles partial reads and returns a *complete* line regardless of length, stripping only the complete line — the chunk-seam bug is structurally impossible. The associated new tests are all sub-line chunk-framing simulations that `readLine()` handles transparently. (Behaviors that outlive the framing rewrite — oversized-line rejection, non-JSON skip, final-line-without-newline delivery, truncated-tail drop — are already covered by `SubprocessBufferingTest`.)
- v0.2.104-0.2.110, v0.2.112-0.2.113: CLI bumps 2.1.181-2.1.204 (no API changes). Java resolves the CLI from `PATH` rather than bundling it, so CLI version bumps are informational only.

[0.1.18]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.18

## [0.1.17] - 2026-06-17

### Added
- **`TaskUpdatedMessage` typed lifecycle message** (Python SDK v0.2.101, PR #1016): the CLI emits `system`/`task_updated` events as a background task moves through its lifecycle, and a task's terminal state sometimes arrives *only* as a `task_updated` patch with no accompanying `TaskNotificationMessage` — e.g. a task stopped via `TaskStop` reports `status="killed"` here. `MessageParser` now routes `task_updated` to a new `TaskUpdatedMessage` record (a `Message` sealed-interface member, `type()` = `"system"`) exposing `taskId`, `patch` (the changed fields), `status`, `sessionId`, and `uuid`. Parsed defensively — a missing/non-Map `patch` falls back to an empty map and an unknown/absent status to `null`, so a lifecycle event never crashes parsing.
- **`TaskUpdatedStatus` enum** in `in.vidyalai.claude.sdk.types.message` (Python SDK v0.2.101): mirrors Python's `TaskUpdatedStatus` literal — `PENDING`, `RUNNING`, `PAUSED` (non-terminal) and `COMPLETED`, `FAILED`, `KILLED` (terminal). Note `task_updated` reports the raw `killed`; the CLI maps that to `stopped` only when it emits a `task_notification`. `fromValueOrNull(String)` resolves a raw status without throwing on unknown/null values.
- **`TaskUpdatedMessage.TERMINAL_TASK_STATUSES`** (Python SDK v0.2.101): Java equivalent of Python's top-level `TERMINAL_TASK_STATUSES` frozenset — `{"completed", "failed", "stopped", "killed"}`, spanning both lifecycle vocabularies so consumers can treat the status of a `TaskNotificationMessage` and a `TaskUpdatedMessage` the same way. A convenience `TaskUpdatedMessage.isTerminal()` returns whether the update's status is terminal.

### Synced
- Python SDK v0.2.95 → v0.2.103 (commits 7c37e347..7f74cdf6)
- v0.2.96-0.2.103: `TaskUpdatedMessage` / `TaskUpdatedStatus` / `TERMINAL_TASK_STATUSES` (PR #1016, ported above); `deps: pin mcp below 2.0.0` (PR #1028 — Python package constraint, N/A for Java); CLI 2.1.172-2.1.179 (no API changes).

[0.1.17]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.17

## [0.1.16] - 2026-06-01

### Added
- **`EffortLevel` enum** in `in.vidyalai.claude.sdk.types.config` (Python SDK v0.2.82, PR #951): mirrors Python's `EffortLevel` type alias with the same five values — `LOW`, `MEDIUM`, `HIGH`, `XHIGH`, `MAX` — each carrying the lowercase wire value via `@JsonValue`. Available as a public API for downstream wrappers and type annotations. `ClaudeAgentOptions.Builder.effort(EffortLevel)` overload added alongside the existing `effort(String)` setter; passing `null` clears the field. Backward-compatible — the `effort()` getter still returns `String`.

### Fixed
- **Stderr callback isolation** in `SubprocessCLITransport.handleStderr` (Python SDK v0.2.82, PR #932): a `try/catch` around each `stderrCallback.accept(line)` invocation guarantees a throwing callback no longer kills the read loop and silently drops every subsequent stderr line for the rest of the session. Outer-loop exceptions are now logged at `FINE` instead of being silently swallowed.

### Changed
- **Hooks dispatch concurrency** documented on `ClaudeAgentOptions.hooks()` / `Builder.hooks(Map)` and `HookMatcher` Javadoc (Python SDK v0.2.82, PR #956): clarifies that matchers registered on the same event are dispatched concurrently by the CLI, not sequentially. Existing behavior — Javadoc-only update.

### Synced
- Python SDK v0.1.80 → v0.2.82 (commits 694e4f3b..c352a509)
- v0.1.81: CLI 2.1.139 (no API changes)
- v0.2.82: `EffortLevel` export; stderr callback isolation; `_swallow_done_exception` for `CancelledError` in eager-flush done callback (Python-asyncio-only — N/A for Java's `CompletableFuture`); tighter `permission_suggestions` on `SDKControlPermissionRequest` (Java already tighter via `PermissionUpdate.fromMap` `@JsonCreator`); hooks dispatch concurrency docs; `mcp>=1.23.0` floor for GHSA-9h52-p55h-vw2f (Python package metadata only — N/A for Java); CLI 2.1.140-2.1.143
- Python SDK v0.2.82 → v0.2.87 (commits c352a509..6218b9b4) — **no Java-relevant API or behavioral changes**.
- v0.2.83-0.2.87: Ported the Python `session_store` resume/listing/mirroring path from `asyncio` to `anyio` so it runs under both the asyncio and trio event-loop backends (PR #990). This is Python-concurrency-backend portability only:
  - `_internal/session_resume.py`, `_internal/sessions.py`, `_internal/transcript_mirror_batcher.py`: `asyncio.sleep`/`wait_for`/`gather`/`Semaphore`/`Lock` → `anyio` equivalents. Java already uses `CompletableFuture`/virtual threads and a `ReentrantLock`-serialized synchronous flush executor — N/A.
  - Removed the asyncio-only `_swallow_done_exception` eager-flush done-callback helper (its "unretrieved exception" warning has no `CompletableFuture` equivalent; `TranscriptMirrorBatcher.scheduleDrain` already documents this).
  - Python `TranscriptMirrorBatcher.close()` flush is now shielded from cancellation; Java's executor-backed `close()` already completes its final flush during teardown.
  - New `tests/test_session_store_anyio.py` (trio backend) and `test_transcript_mirror.py` updates are backend-specific — N/A for Java.
- CLI 2.1.144-2.1.159 (no API changes).
- Python SDK v0.2.87 → v0.2.95 (commits 6218b9b4..7c37e347) — **no Java-relevant API or behavioral changes**.
- v0.2.88: Completed the `asyncio` → `anyio` port of the session-store code paths (`TranscriptMirrorBatcher`, `session_resume`, `sessions`), fixing a `TypeError: trio.run received unrecognized yield message` crash when passing `session_store=` to `query()`/`ClaudeSDKClient` under trio (PR #990). Python-concurrency-backend portability only — Java uses `CompletableFuture`/virtual threads and a synchronous flush executor, so N/A. The conformance docstring example switched `@pytest.mark.asyncio` → `@pytest.mark.anyio` (Python test-infra — N/A).
- v0.2.91: Switched the Python test suite from `pytest-asyncio` to anyio's pytest plugin, running every async test under both asyncio and trio backends (PR #1021). Python test-infrastructure only — N/A for Java.
- CI: e2e jobs switched from a static API key to workload identity federation (short-lived OIDC tokens, PR #1018) — Python-repo CI only, N/A.
- CLI 2.1.160-2.1.170 (no API changes).

[0.1.16]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.16

## [0.1.15] - 2026-05-09

### Added
- **`includeHookEvents` option on `ClaudeAgentOptions` + `HookEventMessage`** (Python SDK v0.1.74): when `true`, the transport adds `--include-hook-events`. The CLI then streams `system/hook_started` and `system/hook_response` envelopes which `MessageParser` routes to a new `HookEventMessage` (`Message` sealed-interface member). The message exposes `subtype`, `hookEventName`, `sessionId`, `uuid`, and the full raw `data` map.
- **`"defer"` hook decision + `DeferredToolUse` on `ResultMessage`** (Python SDK v0.1.74): `PermissionDecision.DEFER` serializes to `"defer"`. `MessageParser.parseResultMessage` deserializes the `deferred_tool_use` payload into a new `DeferredToolUse` record (`id` / `name` / `input`). The pre-enrichment 11-arg / 15-arg `ResultMessage` constructors are preserved for callers who don't use the new fields.
- **`strictMcpConfig` option on `ClaudeAgentOptions`** (Python SDK v0.1.74): when `true`, the transport adds `--strict-mcp-config` so the CLI ignores project / user / global / plugin MCP configurations and uses only the servers passed via `mcpServers`.
- **`ToolPermissionContext` enrichment** (Python SDK v0.1.74): `decisionReason`, `blockedPath`, `title`, `displayName`, `description`. `SDKControlPermissionRequest` carries the new fields off the wire (with a backwards-compatible 6-arg constructor) and `QueryHandler` forwards them into the context handed to `canUseTool`. The pre-enrichment 4-arg `ToolPermissionContext` constructor is preserved.
- **`updatedToolOutput` on `PostToolUseHookSpecificOutput`** (Python SDK v0.1.74): replaces any tool's output (built-ins included), in addition to the existing `updatedMCPToolOutput` for MCP-only replacements. The 2-arg constructor is preserved.
- **`"xhigh"` effort level** (Python SDK v0.1.74): documented on `ClaudeAgentOptions.effort()` and `AgentDefinition.effort` Javadoc as an Opus 4.7-specific level that falls back to `"high"` on other models. The field type stays `String` so callers can pass any future effort value.
- **`apiErrorStatus` on `ResultMessage`** (Python SDK v0.1.76): `Integer` field surfacing the HTTP status code (e.g. 429, 500, 529) of the failing API call when `isError=true` and `subtype="success"`. Safe to log (no message content). `MessageParser` populates it from the CLI's `api_error_status` field.

### Changed
- **JVM shutdown hook for live CLI subprocesses** in `SubprocessCLITransport` (Python SDK v0.1.74): a static `ConcurrentHashMap.newKeySet()` tracks every spawned `Process`; a `Runtime.addShutdownHook` registered at class init calls `destroy()` on each live child, preventing orphaned `claude` processes from leaking when the parent JVM exits before `close()`. Mirrors the Python SDK's `atexit` handler.
- **Actionable error message after error result** in `QueryHandler.readMessages` (Python SDK v0.1.77): tracks the last error result's text while reading; when the read loop catches a `ProcessException` after a result with `is_error=true`, the synthetic `{"type":"error"}` message carries `"Claude Code returned an error result: <text>"` instead of the generic `"Command failed with exit code N"`. The text is built from the `errors` array (joined by `"; "`) or the result `subtype` when the array is missing. Resets on any non-result, non-`session_state_changed` traffic so a fresh crash later in the run keeps its original `ProcessException` message.
- **`createdAt` head-buffer scan** in `Sessions.parseSessionInfoFromLite` (Python SDK v0.1.74 fix #907): `extractCreatedAtFromFirstLine` now scans the entire `head` buffer instead of only the first JSONL line. Sessions whose first record is a metadata-only entry (e.g. `permission-mode`) without a `timestamp` field now correctly report a `createdAt` from the next record's timestamp.

### Synced
- Python SDK v0.1.72 → v0.1.80 (commits 0a69e944..694e4f3b)
- v0.1.73: CLI 2.1.128 (no API changes — `session_store_flush` shipped in Java v0.1.14)
- v0.1.74: `include_hook_events` + `HookEventMessage`, `"defer"` decision + `DeferredToolUse`, `strict_mcp_config`, `ToolPermissionContext` enrichment, `updatedToolOutput`, `"xhigh"` effort, parent-exit subprocess cleanup, sessions `created_at` head-scan fix; CLI 2.1.129
- v0.1.75: CLI 2.1.131 (no API changes)
- v0.1.76: `api_error_status` on `ResultMessage`; permission-suggestions deserialization fix (Java already correct via `PermissionUpdate.fromMap` `@JsonCreator`); CLI 2.1.132
- v0.1.77: actionable error after error result; `"Skill"` deprecation in `allowed_tools`; CLI 2.1.133
- v0.1.78-0.1.80: CLI updates 2.1.136-2.1.138 (no API changes)

[0.1.15]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.15

## [0.1.14] - 2026-05-04

### Added
- **`sessionStoreFlush` option on `ClaudeAgentOptions`**: New `SessionStoreFlushMode` enum (`BATCHED` / `EAGER`) controlling when transcript-mirror entries are flushed to the configured `SessionStore` adapter. `BATCHED` (default) coalesces entries and flushes once per turn or on buffer overflow; `EAGER` zeroes the `TranscriptMirrorBatcher` thresholds so every enqueued frame schedules a background drain for near-real-time delivery. Wired through `SessionResume.buildMirrorBatcher()` from both `ClaudeSDK.query(stream)` and `ClaudeSDKClient.connect()`. Matches Python SDK v0.1.72.
- **Domain allowlist fields on `SandboxNetworkConfig`** (matching Python SDK v0.1.71): `allowedDomains` (domains sandboxed processes can access), `deniedDomains` (always-blocked overrides), `allowManagedDomainsOnly` (managed-settings exclusivity flag), and `allowMachLookup` (macOS XPC/Mach service names with trailing-wildcard support). The pre-v0.1.71 5-arg constructor is preserved for backward compatibility — existing callers continue to compile and the new fields default to `null`.

### Synced
- Python SDK v0.1.68 → v0.1.72 (commits 8348d1f8..0a69e944)
- v0.1.69: Docstrings on `ClaudeAgentOptions` fields (Java already has Javadoc); CLI 2.1.121
- v0.1.70: `spawn_detached` stderr reader fix (Python/trio-specific — N/A for Java); `mcp>=1.19.0` dependency floor (Python package metadata only — N/A for Java); CLI 2.1.122
- v0.1.71: Domain allowlist fields on `SandboxNetworkConfig`; CLI 2.1.123
- v0.1.72: `session_store_flush` option for eager `SessionStore` mirroring; CLI 2.1.126

[0.1.14]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.14

## [0.1.13] - 2026-04-27

### Added
- **`SessionStore` adapter protocol**: New `in.vidyalai.claude.sdk.types.session.SessionStore` interface for mirroring session transcripts to external storage (S3, Postgres, Redis, custom backends). Required: `append(SessionKey, List<SessionStoreEntry>)` and `load(SessionKey)`. Optional: `listSessions`, `listSessionSummaries`, `delete`, `listSubkeys` (with `implements*()` probe flags). Adapters can override either sync or async variants — the unimplemented one defaults to wrapping the implemented one. Matches Python SDK v0.1.64.
- **Async SessionStore variants with configurable executor**: `appendAsync`/`loadAsync`/`listSessionsAsync`/`listSessionSummariesAsync`/`deleteAsync`/`listSubkeysAsync` default methods returning `CompletableFuture`. Each has overloads taking an explicit `Executor`. Default executor is configured globally via `SessionStoreExecutor.setDefault(Executor)`; built-in default is per-task virtual thread (`Thread.ofVirtual()`). Adapters with native async clients (AWS SDK v2 async, R2DBC, Lettuce reactive) should override the `*Async` methods directly to avoid a thread hop. The mirror batcher and resume materializer call `*Async` so async adapters preserve parallelism end-to-end.
- **Runtime mirror integration**: `TranscriptMirrorBatcher` ports the Python batcher 1:1 (~100ms cadence, `MAX_PENDING_ENTRIES=500` / `MAX_PENDING_BYTES=1 MiB` thresholds, 3-attempt retry with `[200ms, 800ms]` backoff, no retry on timeout). Coalesces frames per `filePath`, drops frames whose path falls outside `projectsDir` with a warning, and surfaces final-attempt failures via `onError` → `MirrorErrorMessage`.
- **`SessionResume.materializeResumeSession()`**: loads from store, writes to a temp `CLAUDE_CONFIG_DIR` so the CLI subprocess can resume from local disk; copies `.credentials.json` (with `refreshToken` redacted) and `.claude.json`; cleans up on disconnect with retry on transient Windows AV/indexer locks. Subagent transcripts and `.meta.json` sidecars are reconstructed when the store implements `listSubkeys`. Subpath safety check rejects empty/absolute/`..`-containing keys.
- **`SessionResume.applyMaterializedOptions()` / `buildMirrorBatcher()`**: helpers wired into both `ClaudeSDKClient.connect()` and the static `ClaudeSDK.query(stream)` path. The batcher uses the temp dir's `projects/` when materialized, otherwise resolves from `options.env().CLAUDE_CONFIG_DIR` or the process environment.
- **`SessionStoreValidation.validate()`**: fail-fast pre-flight check called before subprocess spawn. Rejects `continueConversation + sessionStore` without `listSessions()`, and `sessionStore + enableFileCheckpointing`.
- **`QueryHandler.setTranscriptMirrorBatcher()` / `reportMirrorError()`**: peels `transcript_mirror` frames off stdout (never yielded to consumers), enqueues them on the batcher, flushes before yielding `result` and again at end-of-stream / close. `reportMirrorError` enqueues a `mirror_error` system message into the consumer stream.
- **`ClaudeSDK.importSessionToStore()`**: local→store replay helper (Python's `import_session_to_store`). Streams the on-disk JSONL line-by-line and calls `store.append` in batches of 500 entries / 1 MiB. Recursively imports subagent transcripts and `.meta.json` sidecars when `includeSubagents=true`.
- **`SessionStoreConformance` test harness**: public, framework-agnostic 14-contract suite at `in.vidyalai.claude.sdk.testing.SessionStoreConformance`. Runs against the bundled `InMemorySessionStore` in `SessionStoreConformanceTest` and is the recommended way for adapter authors to validate their own implementations. Uses plain `AssertionError` so it works under JUnit, TestNG, Spock, or a smoke `main()`.
- **`InMemorySessionStore.filePathToSessionKey(filePath, projectsDir)`**: static helper for resolving an on-disk transcript path back to a `SessionKey`. Used internally by the mirror batcher; exposed for adapter implementations that need the same mapping.
- **SessionStore types**: `SessionKey`, `SessionListSubkeysKey`, `SessionStoreEntry` (map-backed structural supertype), `SessionStoreListEntry`, `SessionSummaryEntry` in `in.vidyalai.claude.sdk.types.session`. Matches Python SDK v0.1.64.
- **`InMemorySessionStore`**: Reference adapter for tests/dev with full `SessionStore` protocol coverage including incremental summary maintenance. Matches Python SDK v0.1.64.
- **`SessionSummary` helpers**: `foldSessionSummary()` and `summaryEntryToSdkInfo()` for incremental sidecar maintenance inside `append()`. Matches Python SDK v0.1.64.
- **SessionStore-backed APIs on `ClaudeSDK`**: `listSessionsFromStore()`, `getSessionInfoFromStore()`, `getSessionMessagesFromStore()`, `listSubagentsFromStore()`, `getSubagentMessagesFromStore()`. Mirrors Python's `*_from_store` functions as synchronous methods. Matches Python SDK v0.1.64.
- **SessionStore-backed mutations on `ClaudeSDK`**: `renameSessionViaStore()`, `tagSessionViaStore()`, `deleteSessionViaStore()`, `forkSessionViaStore()`. Internal fork transform extracted to `SessionMutations.buildForkLines()` so disk and store paths share the UUID-remap logic. Matches Python SDK v0.1.64.
- **`projectKeyForDirectory()`** on `ClaudeSDK` and `SessionStores`. Derives the SessionStore project key using the same realpath + NFC normalization + djb2-hashed sanitization the CLI uses for project directory names. Matches Python SDK v0.1.64.
- **`sessionStore` and `loadTimeoutMs` options** on `ClaudeAgentOptions`. When `sessionStore` is set, the transport adds `--session-mirror` to the CLI command so the CLI emits transcript-mirror traffic. Default `loadTimeoutMs=60000`. Matches Python SDK v0.1.64.
- **`MirrorErrorMessage`**: New `Message` sealed-interface member for non-fatal `SessionStore.append()` failures. Parser dispatches the `mirror_error` system-message subtype and decodes the associated `SessionKey`. Matches Python SDK v0.1.64.
- **`ServerToolUseBlock`/`ServerToolResultBlock`/`ServerToolName`**: New `ContentBlock` sealed-interface members for server-side tools (advisor, web_search, web_fetch, code_execution, bash_code_execution, text_editor_code_execution, tool_search_tool_regex, tool_search_tool_bm25). Parser handles `server_tool_use` and `advisor_tool_result` content-block types. Matches Python SDK v0.1.65 (PR #836).
- **`ThinkingDisplay`** enum (`SUMMARIZED`/`OMITTED`) with optional `display` field on `ThinkingConfigAdaptive` and `ThinkingConfigEnabled`. Transport forwards `--thinking-display` CLI flag for adaptive/enabled (never for disabled). Matches Python SDK v0.1.65 (PR #830).
- **`SessionStoreExample.java`**: New example demonstrating the `SessionStore` protocol — direct usage, wiring into `ClaudeAgentOptions`, handling `MirrorErrorMessage`.

### Changed
- **Stderr piping condition** narrowed: the transport now pipes stderr only when `stderrCallback` is registered. The legacy `--debug-to-stderr` extra-arg detection was removed in upstream prep for the CLI flag's deprecation. The `StderrCallbackExample` was updated to drop `extraArgs(Map.of("debug-to-stderr", ""))`. Matches Python SDK v0.1.65 (PR #860).
- **Permission mode docs** corrected: `dontAsk` is now described as "Deny anything not pre-approved by allow rules" and `auto` as "A model classifier approves or denies each tool call". Matches Python SDK v0.1.65 (PR #863).

### Synced
- Python SDK v0.1.63 → v0.1.68 (commits 7ca64f67..8348d1f8)
- v0.1.64: `SessionStore` protocol + types, `InMemorySessionStore`, `*_from_store` listing APIs, `*_via_store` mutations, `MirrorErrorMessage`, `--session-mirror` CLI flag, S3/Redis/Postgres reference adapters (Java ports the protocol; external adapters left for users to wrap their preferred client); CLI 2.1.116
- v0.1.65: `ThinkingDisplay` + `display` field on adaptive/enabled thinking configs with `--thinking-display` flag forwarding; `server_tool_use`/`advisor_tool_result` content blocks (`ServerToolUseBlock`/`ServerToolResultBlock`); `SessionStore.list_session_summaries` batch fetch; transport drops `--debug-to-stderr` detection; `dontAsk`/`auto` permission_mode docs corrected; `import_session_to_store` (Java callers can `store.append` directly); CLI 2.1.117-2.1.118
- v0.1.66: CLI 2.1.119; trio compatibility fix (Python-only)
- v0.1.67: CLI 2.1.120 (no API changes)
- v0.1.68: Docstrings on `ClaudeAgentOptions` fields (Java already has Javadoc); CLI 2.1.119

[0.1.13]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.13

## [0.1.12] - 2026-04-19

### Added
- **Top-level `skills` option on `ClaudeAgentOptions`**: New `skills(List<String>)` and `skillsAll()` builder methods. The SDK auto-injects `Skill(name)` entries (or the bare `Skill` tool for `skillsAll()`) into `allowedTools` and defaults `settingSources` to user/project so the CLI discovers installed skills without extra wiring. The allowlist is also propagated via the initialize control request so a supporting CLI can filter which skills are loaded into the system prompt; older CLIs ignore the field. Empty list suppresses every skill from the listing (matching Python SDK v0.1.62)
- **`ClaudeSDK.listSubagents()` / `getSubagentMessages()`**: New session helpers for reading subagent transcripts under `<project>/<sessionId>/subagents/`, including nested directories like `subagents/workflows/<runId>/`. Added 2 + 3 overloads each; mirrors Python SDK helpers (matching Python SDK v0.1.60)
- **W3C trace context propagation**: When OpenTelemetry is on the classpath and an active span exists, the SDK injects `TRACEPARENT`/`TRACESTATE` into the CLI subprocess environment so its spans parent under the caller's distributed trace. Best-effort via reflection through the public `OpenTelemetry` / `ContextPropagators` / `TextMapPropagator` interfaces (concrete `GlobalOpenTelemetry$ObfuscatedOpenTelemetry` is package-private). No hard dependency on `opentelemetry-api`; also handles stale-env scrubbing, baggage-only carriers, and propagator errors (matching Python SDK v0.1.60)
- **`SkillsExample.java`** and **`SubagentTranscriptExample.java`**: New examples demonstrating the skills option modes and subagent transcript helpers

### Changed
- **`deleteSession()` cascades subagent transcripts**: Removing a session now also recursively deletes the sibling `<sessionId>/` directory containing subagent transcripts (matching Python SDK v0.1.60, TypeScript SDK behavior)

### Fixed
- **Empty `settingSources` list**: `settingSources(List.of())` is now passed as `--setting-sources=` (single token) so the CLI knows to disable all filesystem settings. Previously the empty list was silently dropped, falling back to CLI defaults. Regression of the v0.1.10 omit-when-empty behavior — explicit empty now wins (matching Python SDK v0.1.60)

### Synced
- Python SDK v0.1.58 → v0.1.63 (commits c26fd62..7ca64f6)
- v0.1.59: CLI 2.1.105 (no API changes)
- v0.1.60: `list_subagents`/`get_subagent_messages`, W3C trace context propagation, `delete_session` subagent cascade, fix `--setting-sources=` for empty list; CLI 2.1.107-2.1.111
- v0.1.61: CLI 2.1.112 (no API changes)
- v0.1.62: Top-level `skills` option on `ClaudeAgentOptions`; CLI 2.1.113
- v0.1.63: CLI 2.1.114 (no API changes)

[0.1.12]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.12

## [0.1.11] - 2026-04-13

### Added
- **`auto` permission mode**: New `PermissionMode.AUTO` enum value for automatically determining permission mode (matching Python SDK v0.1.57)
- **`excludeDynamicSections` on `SystemPromptPreset`**: Strip per-user dynamic sections (working directory, auto-memory, git status) for cross-user prompt caching; wired through initialize request to CLI (matching Python SDK v0.1.57)
- **`maxResultSizeChars` on `ToolAnnotations`**: Controls the CLI's layer-2 tool-result spill threshold for large MCP results; forwarded via `_meta` with `anthropic/maxResultSizeChars` key in tools/list JSONRPC response to bypass Zod annotation stripping (matching Python SDK v0.1.55)

### Fixed
- **Thinking config CLI flags**: `--thinking adaptive` and `--thinking disabled` are now passed as proper flags instead of being converted to `--max-thinking-tokens` values. `thinking` config takes strict precedence over the deprecated `maxThinkingTokens` (matching Python SDK v0.1.57)

### Synced
- Python SDK v0.1.54 → v0.1.58 (commits 574044a..c26fd62)
- v0.1.55: Forward maxResultSizeChars via `_meta` to bypass Zod annotation stripping; CLI 2.1.91
- v0.1.56: CLI 2.1.92 (no API changes)
- v0.1.57: `exclude_dynamic_sections` on SystemPromptPreset, `--thinking` flag fix, `auto` permission mode; CLI 2.1.94-2.1.96
- v0.1.58: CLI 2.1.97 (no API changes)

[0.1.11]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.11

## [0.1.10] - 2026-04-02

### Added
- **`dontAsk` permission mode**: New `PermissionMode.DONT_ASK` enum value for allowing all tools without prompting (matching Python SDK v0.1.51)
- **`SystemPromptFile` support**: New `SystemPromptFile` record for loading system prompts from files via `--system-prompt-file` CLI flag (matching Python SDK v0.1.51)
- **`TaskBudget` option**: New `TaskBudget` record and `taskBudget()` builder method for API-side token budget management via `--task-budget` CLI flag (matching Python SDK v0.1.51)
- **`AgentDefinition` new fields**: Added `disallowedTools`, `initialPrompt`, `maxTurns`, `background`, `effort`, `permissionMode`; `model` field relaxed from `AIModel` enum to `String` to support full model IDs (matching Python SDK v0.1.51-v0.1.54)
- **Preserved fields on `AssistantMessage`**: New `messageId`, `stopReason`, `sessionId`, `uuid` fields capturing API-level identifiers (matching Python SDK v0.1.51)
- **New fields on `ResultMessage`**: Added `modelUsage`, `permissionDenials`, `errors`, `uuid` for richer result metadata (matching Python SDK v0.1.51)
- **`toolUseId`/`agentId` on `ToolPermissionContext`**: Expose tool call ID and sub-agent ID in permission callbacks (matching Python SDK v0.1.52)
- **`sessionId` on `ClaudeAgentOptions`**: New `sessionId()` builder method for specifying session ID via `--session-id` CLI flag (matching Python SDK v0.1.52)
- **`getContextUsage()` on `ClaudeSDKClient`**: Returns `ContextUsageResponse` with token usage breakdown by category, matching the CLI's `/context` command (matching Python SDK v0.1.52)
- **`ContextUsageResponse`/`ContextUsageCategory` types**: Typed response for context window usage data (matching Python SDK v0.1.52)
- **`deleteSession()` API**: Delete a session permanently by removing its JSONL file (matching Python SDK v0.1.51)
- **`forkSession()` API**: Fork a session into a new branch with UUID remapping, optional truncation, and title derivation. Returns `ForkSessionResult` (matching Python SDK v0.1.51)
- **Offset pagination in `listSessions()`**: New `offset` parameter for paginated session listing (matching Python SDK v0.1.51)

### Fixed
- **Setting sources flag**: No longer sends `--setting-sources ""` when setting sources list is empty or null (matching Python SDK v0.1.53)
- **String prompt in `connect()`**: String prompts are now sent via `transport.write()` directly during connection instead of being dropped (matching Python SDK v0.1.52)
- **Non-JSON stdout lines**: Lines not starting with `{` are now skipped when the JSON buffer is empty, preventing parse corruption from CLI debug output (matching Python SDK v0.1.51)
- **`CLAUDECODE` env var filtered**: SDK-spawned subprocesses no longer inherit the `CLAUDECODE` environment variable (matching Python SDK v0.1.51)
- **MCP `isError` propagation**: `ToolResult.toMap()` now uses `isError` key (was `is_error`) to match MCP protocol conventions (matching Python SDK v0.1.51)

### Synced
- Python SDK v0.1.50 → v0.1.54 (commits a7fd631..574044a)
- v0.1.51: AgentDefinition fields, ResultMessage errors/modelUsage/uuid, AssistantMessage preserved fields, delete/fork session, offset pagination, task_budget, dontAsk, SystemPromptFile, non-JSON skip, CLAUDECODE filter, MCP isError; CLI 2.1.83-2.1.85
- v0.1.52: get_context_usage, session_id option, tool_use_id/agent_id in ToolPermissionContext, control_cancel_request handling, string prompt connect fix; CLI 2.1.86-2.1.87
- v0.1.53: Fix setting-sources empty, spawn wait_for_result as task; CLI 2.1.88
- v0.1.54: AgentDefinition background/effort/permissionMode; CLI 2.1.89-2.1.90

[0.1.10]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.10

## [0.1.9] - 2026-03-22

### Added
- **Per-turn `usage` on `AssistantMessage`**: New optional `usage` field (Map) preserving the API's full usage dict (input_tokens, output_tokens, cache token breakdown) on every assistant message (matching Python SDK v0.1.50)
- **`AgentDefinition` new fields**: Added `skills` (List<String>), `memory` (String: "user"/"project"/"local"), and `mcpServers` (List<Object>) to agent definitions for richer agent configuration (matching Python SDK v0.1.50)
- **`SDKSessionInfo` new fields**: Added `tag` (user-set session tag) and `createdAt` (creation time from first entry timestamp) fields; `fileSize` changed from `long` to nullable `Long` for remote storage compatibility (matching Python SDK v0.1.50)
- **`getSessionInfo()` single-session lookup**: New `ClaudeSDK.getSessionInfo(sessionId)` and `getSessionInfo(sessionId, directory)` methods for O(1) session metadata retrieval without directory scan (matching Python SDK v0.1.50)
- **Enhanced session summary resolution**: Session summary now considers `aiTitle` (AI-generated title) and `lastPrompt` in addition to `customTitle` and `summary`, matching the updated Python SDK priority order (matching Python SDK v0.1.50)

### Changed
- **ENTRYPOINT default-if-absent**: `CLAUDE_CODE_ENTRYPOINT` is now set as a default before merging user env vars, allowing callers to override it via `ClaudeAgentOptions.env()` (matching Python SDK v0.1.50)
- **Graceful subprocess shutdown**: Transport close now waits up to 5 seconds for the subprocess to exit after stdin EOF before sending SIGTERM, preventing session file corruption (matching Python SDK v0.1.50)
- **Removed `System.setProperty` calls**: Removed `CLAUDE_CODE_ENTRYPOINT` system property setting from `ClaudeSDK` and `ClaudeSDKClient` constructors; entrypoint is now only set via process environment (matching Python SDK v0.1.50)

### Synced
- Python SDK v0.1.49 → v0.1.50 (commits 302ceb6..a7fd631)
- v0.1.50: Per-turn usage, AgentDefinition skills/memory/mcpServers, SDKSessionInfo tag/created_at, get_session_info(), aiTitle/lastPrompt summary, ENTRYPOINT override, graceful shutdown; CLI 2.1.77-2.1.81

[0.1.9]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.9

## [0.1.8] - 2026-03-15

### Added
- **Typed `RateLimitEvent` message**: `rate_limit_event` messages from the CLI are now parsed into a typed `RateLimitEvent` record (matching Python SDK v0.1.49). Previously returned `null` (forward-compat). New types:
  - `RateLimitEvent` — implements `Message`, includes `rateLimitInfo`, `uuid`, `sessionId`
  - `RateLimitInfo` — fields: `status` (`"allowed"`, `"allowed_warning"`, `"rejected"`), `resetsAt`, `rateLimitType`, `utilization`, `overageStatus`, `overageResetsAt`, `overageDisabledReason`, `raw`
- **Session mutation APIs**: Two new static methods on `ClaudeSDK` (matching Python SDK v0.1.49):
  - `renameSession(String sessionId, String title)` — rename a session by appending a `custom-title` entry to its JSONL file
  - `renameSession(String sessionId, String title, Path directory)` — rename within a specific project directory
  - `tagSession(String sessionId, String tag)` — tag a session (pass `null` to clear)
  - `tagSession(String sessionId, String tag, Path directory)` — tag within a specific project directory
  - Tags are Unicode-sanitized (removes zero-width chars, directional marks, private-use chars) for CLI filter compatibility
  - Internal `SessionMutations` class mirrors Python SDK's `_internal/session_mutations.py`

### Fixed
- **Reverted fine-grained tool streaming**: Removed automatic `CLAUDE_CODE_ENABLE_FINE_GRAINED_TOOL_STREAMING=1` env var when `includePartialMessages=true` (matching Python SDK revert in v0.1.49, commit 21560e3)

### Synced
- Python SDK v0.1.48 → v0.1.49 (commits d6f0352..302ceb6)
- v0.1.49: Typed `RateLimitEvent`, `rename_session`, `tag_session` APIs; CLI bumps to 2.1.72-2.1.76; revert FGTS

[0.1.8]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.8

## [0.1.6] - 2026-03-07

### Added
- **Typed MCP Status Response**: `getMcpStatus()` on `ClaudeSDKClient` now returns typed `McpStatusResponse` instead of raw `Map<String, Object>`. New types added: `McpStatusResponse`, `McpServerStatus`, `McpServerInfo`, `McpToolInfo`, `McpToolAnnotations` (matching Python SDK v0.1.45)
- **MCP Control Methods**: Three new methods on `ClaudeSDKClient`:
  - `reconnectMcpServer(String serverName)` — reconnect a disconnected or failed MCP server
  - `toggleMcpServer(String serverName, boolean enabled)` — enable or disable an MCP server
  - `stopTask(String taskId)` — stop a running task (emits `task_notification` with status `"stopped"`)
- **Typed Task System Messages**: `parseSystemMessage` now dispatches to typed subclasses (matching Python SDK v0.1.45):
  - `TaskStartedMessage` — emitted when a task starts (fields: `taskId`, `description`, `uuid`, `sessionId`, `toolUseId`, `taskType`)
  - `TaskProgressMessage` — emitted while a task is in progress (adds `usage`, `lastToolName`)
  - `TaskNotificationMessage` — emitted when a task completes/fails/stops (adds `status`, `outputFile`, `summary`, `usage`)
  - All three implement `Message` and are sealed variants of the interface
- **`stop_reason` on `ResultMessage`**: New optional `stopReason` field on `ResultMessage` (matching Python SDK v0.1.45)
- **`agent_id`/`agent_type` on tool-lifecycle hook inputs**: Added optional `agentId` and `agentType` fields to `PreToolUseHookInput`, `PostToolUseHookInput`, `PostToolUseFailureHookInput`, and `PermissionRequestHookInput` for sub-agent attribution (matching Python SDK v0.1.45)
- **Session listing APIs**: Full implementation of `ClaudeSDK.listSessions()` and `ClaudeSDK.getSessionMessages()` (matching Python SDK v0.1.45):
  - `listSessions()` — list all sessions across all projects from `~/.claude/projects/`
  - `listSessions(Path directory)` — list sessions for a specific project directory
  - `listSessions(Path directory, Integer limit, boolean includeWorktrees)` — full control
  - `getSessionMessages(String sessionId)` — retrieve full conversation history for a session
  - `getSessionMessages(String sessionId, Path directory)` — search within a specific project
  - `getSessionMessages(String sessionId, Path directory, Integer limit, int offset)` — full control
  - Sessions are read directly from JSONL files using lightweight head/tail reads (64 KB each) for listing and full reads for messages
  - Internal `Sessions` class mirrors Python SDK's `_internal/sessions.py` including path sanitization, hash algorithm, sidechain filtering, and conversation chain reconstruction
- **Session listing types**: Added `SDKSessionInfo` and `SessionMessage` record types (matching Python SDK v0.1.45)
- **New control protocol request types**: `SDKControlMcpReconnectRequest`, `SDKControlMcpToggleRequest`, `SDKControlStopTaskRequest`

### Fixed
- **Fine-grained tool streaming**: When `includePartialMessages` option is `true`, the env var `CLAUDE_CODE_ENABLE_FINE_GRAINED_TOOL_STREAMING=1` is now set automatically so tool input parameters stream eagerly rather than being buffered (matching Python SDK v0.1.48)

### Synced
- Python SDK v0.1.39 → v0.1.48 (commits 146e3d6..d6f0352)
- v0.1.40-v0.1.44: CLI bumps to 2.1.51-2.1.59 (no API changes)
- v0.1.45: Major API additions (task messages, MCP control, session types, stop_reason, typed MCP status)
- v0.1.46: Fix string prompt stdin closing (already correct in Java SDK); CLI 2.1.68-2.1.69
- v0.1.47: CLI bump to 2.1.70 (no API changes)
- v0.1.48: Fine-grained tool streaming for partial messages; CLI 2.1.71

[0.1.6]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.6

## [0.1.5] - 2026-02-21

### Fixed
- **Forward-Compatible Message Parsing**: `MessageParser.parse()` now returns `null` for unknown message types instead of throwing `MessageParseException`, matching Python SDK v0.1.39 behavior. This makes the SDK forward-compatible with newer CLI versions that may emit new message types (e.g., `rate_limit_event` introduced in CLI v2.1.45+). The message iterator in `QueryHandler` silently skips null messages.

### Synced
- Python SDK v0.1.36 → v0.1.39 (commits 4d74748..146e3d6)
- v0.1.37: CLI bump to 2.1.44 (no API changes)
- v0.1.38: CLI bumps to 2.1.45 and 2.1.47 (no API changes)
- v0.1.39: Fix unknown message types (rate_limit_event, etc.) to return null instead of crashing

[0.1.5]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.5

## [0.1.4] - 2026-02-16

### Added
- **ThinkingConfig Types**: Added `ThinkingConfig` sealed interface with three variants for controlling extended thinking behavior (matching Python SDK v0.1.36):
  - `ThinkingConfigAdaptive` — uses adaptive thinking with default 32,000 token budget
  - `ThinkingConfigEnabled` — enables thinking with a specified token budget
  - `ThinkingConfigDisabled` — disables extended thinking
- **Thinking Configuration Option**: Added `thinking` field to `ClaudeAgentOptions` that takes precedence over the deprecated `maxThinkingTokens` field
- **Effort Option**: Added `effort` field to `ClaudeAgentOptions` for controlling thinking depth with values: "low", "medium", "high", "max" (matching Python SDK v0.1.36)

### Changed
- Updated thinking token resolution logic in `SubprocessCLITransport` to support new `ThinkingConfig` types
- `thinking` config now takes precedence over deprecated `maxThinkingTokens` field
- Thinking config resolves to `--max-thinking-tokens` CLI flag: adaptive → 32,000 (default), enabled → budget_tokens, disabled → 0
- Effort level is passed to CLI via `--effort` flag

### Documentation
- Updated `docs/PYTHON_SDK_PARITY.md` to reflect 100% parity with Python SDK v0.1.36
- Added 4 new type definitions (ThinkingConfig, ThinkingConfigAdaptive, ThinkingConfigEnabled, ThinkingConfigDisabled)
- Updated configuration options count from 35+ to 37+ options

[0.1.4]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.4

## [0.1.3] - 2026-02-08

### Added
- **MCP Tool Annotations Support**: Added `ToolAnnotations` class with support for `readOnlyHint`, `destructiveHint`, `idempotentHint`, and `openWorldHint` to provide semantic hints about tool behavior (matching Python SDK v0.1.31)
- Annotations can be specified via `@Tool` annotation attributes or `SdkMcpTool.Builder.annotations()`
- Annotations are automatically included in MCP `tools/list` responses when set
- **LargeAgentsExample**: New example demonstrating that 260KB+ agent definitions work correctly via the initialize request, covering both `ClaudeSDKClient` and `query()` usage

### Changed
- **Agent Definitions Fix**: Agents are now sent via initialize request through stdin instead of CLI `--agents` flag, avoiding platform-specific ARG_MAX limits and enabling arbitrarily large agent definitions (260KB+) (matching Python SDK v0.1.31)
- Removed `--agents` CLI flag handling from `SubprocessCLITransport`
- Updated `SDKControlInitializeRequest` to include optional `agents` field
- All agent definitions are now passed through the control protocol initialization handshake

### Fixed
- Large agent definitions (260KB+) no longer fail silently due to command-line argument length limits
- Agents are properly registered when using both `query()` and `ClaudeSDKClient`

[0.1.3]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.3

## [0.1.2] - 2026-02-05

### Added
- **New hook events**: Added support for three new hook event types to match Python SDK v0.1.29:
  - `Notification` — for handling notification events with `NotificationHookInput` and `NotificationHookSpecificOutput`
  - `SubagentStart` — for handling subagent startup with `SubagentStartHookInput` and `SubagentStartHookSpecificOutput`
  - `PermissionRequest` — for handling permission requests with `PermissionRequestHookInput` and `PermissionRequestHookSpecificOutput`

- **Enhanced hook input types**: Added missing fields to existing hook types:
  - `PreToolUseHookInput`: added `toolUseId` field
  - `PostToolUseHookInput`: added `toolUseId` field
  - `SubagentStopHookInput`: added `agentId`, `agentTranscriptPath`, and `agentType` fields

- **Enhanced hook output types**: Added new fields to hook-specific output types:
  - `PreToolUseHookSpecificOutput`: added `additionalContext` field
  - `PostToolUseHookSpecificOutput`: added `updatedMCPToolOutput` field

- **New examples**: Added four new comprehensive examples to improve SDK documentation:
  - `AgentsExample.java` — demonstrates programmatic subagent definitions
  - `FilesystemAgentsExample.java` — shows filesystem-based agent configuration
  - `SystemPromptExample.java` — illustrates custom system prompt usage
  - `IncludePartialMessagesExample.java` — demonstrates streaming with partial message updates

### Fixed
- **AssistantMessage error field**: Ensured the `error` field in `AssistantMessage` is correctly populated from top-level response data (matching Python SDK v0.1.28 bug fix). The Java implementation already had the correct behavior with proper documentation.

### Documentation
- Updated `PYTHON_SDK_PARITY.md` with comprehensive comparison against Python SDK v0.1.29
- Verified 100% feature parity with all functional features from Python SDK v0.1.29
- Updated documentation to reflect 76+ types with complete parity
- Documented all 10 hook events with enhanced fields

[0.1.2]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.2

## [0.1.1] - 2026-01-30

### Added
- `PostToolUseFailure` hook event type for handling tool use failures
- `PostToolUseFailureHookInput` type with fields for tool name, input, use ID, error, and optional interrupt flag
- `HookSpecificOutput.postToolUseFailure()` builder method for creating hook responses

[0.1.1]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.1

## [0.1.0] - 2026-01-29

### Added
- Initial release of Claude Agent SDK for Java
- Core `ClaudeSDK` facade with static helper methods for one-shot queries
- `ClaudeSDKClient` for bidirectional, multi-turn conversations
- Support for custom MCP servers with `@Tool` annotation
- Hook system for pre/post tool use callbacks
- Permission callbacks for tool execution control
- Comprehensive example suite (15 examples covering all major features)
- Full Java 25 support with sealed interfaces and virtual threads

### Features
- One-shot queries with `ClaudeSDK.query()`
- Multi-turn conversations with `ClaudeSDKClient`
- Custom tool creation via SDK MCP servers
- File checkpointing and rewind with `rewindFiles()`
- Streaming events support
- Sandbox configuration
- Permission mode management
- Dynamic model switching
- Error handling with custom exceptions
- Automatic version detection via templating

[0.1.0]: https://github.com/vidyalai-in/claude-agent-sdk-java/releases/tag/v0.1.0
