# Claude Agent SDK: Python vs Java - Feature Parity Analysis

**Analysis Date:** 2026-12-12 (sync to v0.2.192; full side-by-side audit on 2026-11-16)
**Java SDK Version:** 0.2.9
**Python SDK Version:** [0.2.192](https://github.com/anthropics/claude-agent-sdk-python/commit/fbab8c5abe4a66b2059db7210ac15158f542d6b6) (latest, plus #1620, #1626 and #1635 merged after the release)
**Status:** ✅ **Feature parity, verified by a full code audit on 2026-11-16** (deliberate differences listed in §7)

> **What "parity" means here.** Each sync ports the Python commits made since the previous sync, so on its own it cannot catch a gap an earlier sync missed. On 2026-11-16 (Java 0.2.6) the current code of both SDKs was compared side by side, area by area: control protocol, transport and options, message parsing, hook/permission/config types, SDK MCP servers, local sessions, and SessionStore. Every difference found was either fixed (see the 0.2.6 entry in `CHANGELOG.md`) or is listed under *Deliberate differences found by the 0.2.6 audit* in §7. The percentages below mean "nothing known to be missing", not "every line re-verified on every sync".

---

## Executive Summary

The **Java SDK has achieved and maintains 100% feature parity** with the Python SDK. All core functionality, types, examples, and features have been successfully implemented. The Java implementation uses idiomatic Java patterns (sealed interfaces, records, builders, virtual threads) while maintaining full compatibility with the Python SDK's capabilities.

**Recent Python SDK Updates (v0.1.22-0.2.192):** Since the initial parity analysis on 2026-01-22, the Python SDK has been updated from v0.1.21 to v0.2.192. These updates include:
- **v0.2.184-0.2.192 + #1620, #1626, #1635** - Ten SDK-facing changes. The rest is bundled-CLI bumps (2.1.327 → 2.1.346, N/A), an approvals policy (#1628) and the e2e/example model move to `claude-sonnet-5-5` (#1453, mirrored in `IncludePartialMessagesExample` and `MultiTurnConversation`). `test_include_partial_messages.py` also switched to adaptive thinking, and `IncludePartialMessagesExample` follows it with `ThinkingConfigAdaptive(SUMMARIZED)`: run live on CLI 2.1.346, `claude-sonnet-5-5` streamed no thinking at all with `ThinkingConfigEnabled(8000, SUMMARIZED)` and did with adaptive. Ported to Java:
  - **`--flag=value`** (#1501). `SubprocessCLITransport.argumentText`/`flagWithValue`/`flagAndValue` port `_argument_text`/`_flag_with_value`/`_flag_and_value`, and `buildCommand()` sends every option as Python does. `--settings` stays two arguments (dash-leading → `./` prefix), the `--mcp-config` JSON stays two arguments, `extraArgs` uses `flagAndValue`, and the `stream-json` values are unchanged. A null value Java can reach (`SystemPromptCustom.prompt`, `SystemPromptFile.path`, a plugin path) throws `CLIConnectionException` naming the flag. The Windows batch-CLI argv sweep names the flag inside a `--flag=value` argument.
  - **Sandbox merge** (#1500). `buildSettingsValue()` ports `_merge_sandbox_settings` on the JSON tree (the option is converted with the NON_NULL mapper and null list entries are dropped, matching `_without_none`), including the combined lists, the replace-whole blocks, the `filesystem.disabled` and proxy-port drops, and `extraArgs` `"settings"` as a fallback that is never sent twice. New records: `SandboxTlsTerminateConfig`, `SandboxFilesystemConfig`, `SandboxCredentialsConfig`, `SandboxCredentialFileEntry`, `SandboxCredentialEnvVarEntry`, `SandboxAwsPair`, `SandboxSigv4Config`, `SandboxRipgrepConfig`. The `Literal`s are the enums `SandboxCredentialMode`, `SandboxExtractNoMatch`, `SandboxCredentialDecode` and `SandboxSigv4Handling`. New fields go at the end of `SandboxSettings`/`SandboxNetworkConfig`; every old constructor is kept and both records get a `builder()`. *Difference:* the TypedDict's `Required` keys (credential `path`/`name` + `mode`, both AWS key variables, ripgrep `command`) are null-checked in the record constructors.
  - **`--continue` only without a `sessionStore`** (#1388). `ContinueWithEmptyStoreTest` ports the client-level `test_connect_continue_with_nothing_in_store_starts_fresh` (empty store and sidechain-only store) through `ClaudeSDKClient.connect()`.
  - **Close warning** (#1620, transport part). `close()` logs one WARNING before SIGTERM when the CLI is still alive after the grace period, and none if it has already exited. It names the actual grace period, not a fixed 5 s. The follow-up "forcing kill" line is now FINE, as Python logs nothing there.
  - **Blank deny** (#1504). `QueryHandler` sends `Permission to use <tool> has been denied.` for a null, empty or whitespace message. Whitespace is checked per code point to match `str.isspace`.
  - **Long-path project dirs** (#1503). `Sessions.findProjectDir` returns a prefix match only when `dirBelongsToProject` finds a session recording the path (`readSessionProjectPath`: the last top-level `relocated` stamp, else the first top-level `cwd`, read line by line past the head window). `listSessionsForProject`'s worktree scan now resolves each worktree through `findProjectDir`. `SessionsParityTest`'s old Windows case-folding worktree test is replaced by a case-folding test of the prefix candidates, since the exact lookup now goes through the file system.
  - **Secure-storage login on store resume** (#1621). `SessionResume.applyMaterializedOptions` sets `CLAUDE_SECURESTORAGE_CONFIG_DIR` by Python's precedence; the inherited env is read through the existing `AuthEnvironment` seam.
  - **Resumed deferred tool call** (#1602). `streamInput` encodes and tracks a prompt before reopening the run, and with no prompt written waits for the run end when `cliHasRunUnderWay()` (latest session state, else the initialize response's `resumes_deferred_tool`/`session_state`). `waitsWithoutPrompt` lets `idle` end that run. *N/A:* Python's automatic `--await-initialize` applies only to its bundled CLI; Java users can pass `extraArgs` `"await-initialize"` → null.
  - **`waitForBackgroundAgents`** (#1620). `QueryHandler` gains `readUntilIdle`, `trackPrompt`, prompt accounting (`accountResult`, finished-prompt notes from `command_lifecycle`), `receiveFrame(deadline, stop)` (a `Condition` on the queue lock, so a frame arriving at the deadline is never lost), `consumedSessionState`, `interrupted` and the frame predicates. `ClaudeSDKClient.receiveResponse()` uses an `UntilIdleIterator` that ports `_receive_until_idle`; its post-message logic runs at the next `hasNext()`, as a Python generator resumes. `ClaudeSDK.query()` ignores the option.
  - **`askWhenAutoModeCannotCheck`** (#1626) → `ClaudeAgentOptions.askWhenAutoModeCannotCheck(boolean)` (initialize `askWhenAutoModeCannotCheck`) and `ToolPermissionContext.autoModeUnchecked()` (set only by a JSON `true`). The old constructors of `ToolPermissionContext`, `SDKControlPermissionRequest` and `SDKControlInitializeRequest` are kept.
  - **`disconnect()` inside the loop** (#1635). Java already ended cleanly; the tests are ported for both iterators.
  - *Tests.* `TransportFlagValueTest` (#1501: the dash-leading matrix, value types, settings form), `TransportSandboxMergeTest` (all of `test_transport_sandbox.py` plus the `extraArgs` cases), `SandboxTypesTest`, `SessionsLongPathTest` (all 15 #1503 cases; the worktree ones use real git repos where Python monkeypatches), the `SessionResumeTest` secure-storage matrix, `PermissionAnswersAndInitializeTest`, `ResumeDeferredToolTest`, `QueryHandlerReadUntilIdleTest`, and `ReceiveResponseBackgroundTest` (64 cases, including #1635). The existing transport tests were updated to the new argument shapes. Not ported: str-Enum/bytes/PathLike/container value cases (Java's options are typed), the `--await-initialize` bundled-CLI tests, `test_message_send_stream.py` (anyio's `_NotifyingSendStream` has no Java counterpart; its no-frame-lost behavior is covered in `QueryHandlerReadUntilIdleTest`), trio parametrizations, and the client prompt-stream `connect()` form (Java's client has none).
- **v0.2.183 + #1502** - One SDK-facing change, merged after the release; v0.2.183 itself bumps the bundled CLI to 2.1.326 (N/A: Java uses the installed CLI). Ported to Java:
  - **Permission updates are sent in the shape Claude Code accepts** (#1502). Claude Code checks every update in a `canUseTool` allow against its schema and ignores the whole list when one does not fit. `PermissionUpdate.toMap()` now sends `"session"` when `destination` is `null`, and throws `IllegalArgumentException` (Python: `ValueError`) when a field the type needs is `null`: `rules`/`behavior` for the three rules types, `mode` for `setMode`, `directories` for the two directory types. A `null` `ruleContent` was already left out in Java. `QueryHandler.permissionUpdatesToWire` ports `_permission_updates_to_wire`: if any update cannot be sent, none are, a WARNING names its index and the reason, and the call is still allowed. Python's unknown-`type` error is N/A, because `PermissionUpdateType` is an enum.
    - *Java-side follow-through.* `PermissionUpdate.removeRules(rules, destination)` had no `behavior` parameter, so every list that contained one was ignored by the CLI. The new `removeRules(rules, behavior, destination)` matches Python's field set. The old overload is deprecated for removal, and an update built with it now fails `toMap()`, as Python's `PermissionUpdate(type="removeRules")` without a behavior does.
    - *Hook path (Java-only).* `toMap()` is `PermissionUpdate`'s `@JsonValue`, so a hook output that holds an unsendable update (e.g. in a `PermissionRequestHookSpecificOutput` decision) now fails serialization. `sendControlResponse` used to log such a failure and write nothing, leaving the CLI waiting for its hook timeout. A success response that cannot be serialized is now answered with an error frame. Python has no counterpart path, because its hook output is a plain dict.
  - *Tests.* `PermissionUpdateWireShapeTest` ports the new `TestPermissionUpdate` cases in `test_types.py`: whole-tool rules, empty `ruleContent`, the `session` default for all six types, a missing required field for each type, and CLI suggestions that round-trip unchanged. It adds cases for the deprecated factory and for incomplete suggestions read by `fromMap`. `PermissionUpdatesResponseTest` ports the two new `test_tool_callbacks.py` cases (echoing whole-tool suggestions; one malformed update sends none, with the warning) and adds the deprecated factory, the default destination on the wire, and the two hook-output cases (error frame for an unsendable update, `session` default for a valid one). `PermissionSuggestionLeniencyTest` and `AdditionalTypesTest` were updated for the new `toMap()` behavior.
- **v0.2.169-0.2.182** - Eight SDK-facing changes; the rest is bundled-CLI bumps (2.1.304 → 2.1.325), PyPI trusted publishing and hash-pinned build tools (#1415, #1418, #1455), wheel packaging, and removal of the `@claude` workflow (#1485). Ported to Java:
  - **`user_message_uuid` / `user_message_uuids`** (#1505) on `ResultMessage`, `AssistantMessage` and `StreamEvent` → `userMessageUuid()` / `userMessageUuids()`. The parser keeps an empty list distinct from an absent one (`null`) and drops non-string entries. `MessageOrigin`'s Javadoc no longer suggests `origin` identifies your result; it shows the uuid match instead. `MessageOriginExample` sends a prompt with a `uuid` and checks for it on the result, mirroring the updated `e2e-tests/test_message_origin.py`.
  - **`HookMatcher.on_failure`** (#1460) → `HookMatcher.onFailure` with a new `HookOnFailure` enum (`CONTINUE`, `BLOCK`), sent as `onFailure`. For a `BLOCK` matcher, `QueryHandler.initialize()` throws `CLIConnectionException` unless the reply reports `hook_on_failure_supported`, and when it reports `hooks_applied: false`. A hook that completes with `null` or returns a `null` future already answered with an error frame; it now has an explicit message. `Hooks.java` puts its dangerous-command guard on `BLOCK`.
  - **`client_app`** (#1432) → `ClaudeAgentOptions.clientApp(String)`. It sets `CLAUDE_AGENT_SDK_CLIENT_APP`, winning over `env` and the inherited value, and `""` opts out. `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP` is always dropped from the child environment. Python's derived label (`_client_app.py`) is N/A: it applies only to the wheel's bundled CLI and sits behind a `999.0.0` CLI-version gate, and Java ships no bundled CLI.
  - **Settings fail closed when merged with `sandbox`** (#1426). Unloadable settings throw `CLIConnectionException("Failed to load settings: ...")` instead of being logged and dropped. A relative path resolves against `cwd`, and a BOM is stripped. Jackson quotes the offending source in its messages, so Java reports only the line and column and attaches no cause, keeping inline secrets out of the exception.
  - **Version read from the init message** (#1483). The `cliPath -v` probe is gone; `checkClaudeVersion(Map)` runs on the first `system`/`init` frame in the reader loop, once per transport. A CLI that reports no `claude_code_version` is logged as too old, and `verbatimPrompts` then warns with version `unknown`.
  - **Windows `claude.exe` lookup in absolute `PATH` entries only** (#1484). `isWindowsNativeExe` and the shim/wrapper fallbacks are gone, and `findInPath` is POSIX-only now. **Java divergence:** with `allowUnsafeWindowsBatchCli(true)`, Java still returns `claude.cmd`/`claude.bat` (absolute entries only) when no `claude.exe` exists, so callers who opted in keep auto-discovery.
  - **Parallel tool calls in session reads** (#1422). `Sessions.recoverOrphanedParallelToolResults` ports `_recover_orphaned_parallel_tool_results` and runs at the end of `buildConversationChain`, so both `getSessionMessages` and `getSessionMessagesFromStore` return the whole turn.
  - **Found in independent re-verification and fixed:**
    - Both store readers paged `limit` before `offset`, now `messages[offset:offset+limit]`. Disk `limit=0` meant empty, now no limit.
    - Java's main-chain leaf selection, kept from the initial port, now matches `_build_conversation_chain`, using Python truthiness for the `isSidechain`/`isMeta`/`teamName` flags.
    - Settings with trailing JSON now fail (`FAIL_ON_TRAILING_TOKENS`, on this read only).
    - `hook_on_failure_supported` is read with Python truthiness.
    - `Hooks.java`'s guard covers `Bash|PowerShell` (#1467).
    - Each fix has tests, checked against the Python implementation on the same inputs.
  - **Correction: `control_cancel_request` was not handled until now** (#751, v0.1.52). The v0.1.52 entry below listed it, but `QueryHandler` ignored the frame behind a TODO. It now tracks each control request from the CLI by `request_id`. On a cancel it cancels the callback's future, interrupts the handler thread and writes no response, which is what Python's task cancellation does. An SDK MCP tool call also gets its `ToolCallContext` cancelled. A request ends exactly one way, answered or cancelled, so a cancel cannot interrupt a response being written. `ControlCancelRequestTest` ports `TestControlCancelRequest` (cancelled hook, unknown id, late cancel after completion) and adds blocking hooks, `canUseTool`, SDK MCP and one-of-several cases.
  - **`ParallelToolSessionReadsExample`** ports `e2e-tests/test_parallel_tool_session_reads.py` (#1422): live tool ids against both readers, a skip when the transcript did not fork, a non-zero exit on a mismatch.
  - **Docs** (#1486). The `settingSources` Javadoc explains the `null` default and the isolation use of `List.of()`. The `PermissionUpdate.to_dict` refactor in the same commit is behavior-neutral, so there is nothing to port.
  - *Tests.* `ParallelToolSessionReadsTest` ports the new `TestGetSessionMessages`/`TestBuildConversationChain` cases, the store case and the e2e scenario's shape. `HookOnFailureTest` ports the `test_query.py` initialize cases (the unknown-value case is N/A with an enum) and `test_failed_hook_sends_error_response`. `UserMessageUuidsParsingTest` ports the `test_message_parser.py` cases. `SettingsClientAppVersionTransportTest` ports the sandbox-settings cases, the `TestPrecedence` env cases that don't involve derivation, and the init-message version tests. `SubprocessCLIWindowsRefusalTest$Discovery` ports `TestWindowsCliLookup` and adds the opt-in shim cases. `RunEndSubprocessTest`'s stand-in CLI now reports its version in the init frame and no longer answers `-v`. Not ported: the wheel/`download_cli.py` tests and the client-app derivation tests (no bundled CLI). The relative-settings-without-`cwd` case is also skipped, because the JVM cannot `chdir`.
- **v0.2.161-0.2.168** - Three type-level changes, all in v0.2.166; everything else is bundled-CLI bumps (2.1.284 → 2.1.303), CI hardening (#1328, #1329, #1366, #1368) and e2e-test fixes. Ported to Java:
  - **Hook-specific output types and missing hook input fields** (PR #1331). Fourteen new `HookSpecificOutput` records (Python added 13; `SessionStartHookSpecificOutput` already existed in Python and had been missed in Java): `SessionStart` (`additionalContext`, `initialUserMessage`, `sessionTitle`, `watchPaths`, `reloadSkills`), `UserPromptExpansion`, `PostToolBatch`, `Stop`, `SubagentStop`, `PermissionDenied` (`retry`), `PreModelSwitch` (`permissionDecision` limited to allow/deny/ask — the record rejects `DEFER`), `PostModelSwitch`, `Elicitation`/`ElicitationResult` (`action` as the new `ElicitationAction` enum, `content`), `CwdChanged`/`FileChanged` (`watchPaths`), `WorktreeCreate` (required `worktreePath`) and `MessageDisplay` (`displayContent`). `UserPromptSubmitHookSpecificOutput` gains `sessionTitle` and `suppressOriginalPrompt`. All are registered in `@JsonSubTypes` and `permits`. Every `HookInput` gains `promptId()` and `effort()` (new `HookEffort` record); `PostToolUse`/`PostToolUseFailure` gain `durationMs`; `Stop`/`SubagentStop` gain `lastAssistantMessage`, `backgroundTasks` (`BackgroundTaskSummary`) and `sessionCrons` (`SessionCronSummary`). New components are appended and each record keeps its previous canonical signature as an overload. As in Python, `HookEvent` is unchanged, so SDK callbacks still cannot register for the events that only have outputs.
  - **`SystemInitData`** (PR #1332): the `system`/`init` payload as a record, with `SystemInitMcpServer`, `SystemInitPlugin`, `SystemInitPluginError` and the `FastModeState`/`FastModeDisabledReason` enums. Python narrows with `cast(SystemInitData, msg.data)`; Java reads it with `SystemMessage.initData()` (null for other subtypes) or `SystemInitData.from(map)`. The parser still returns a plain `SystemMessage`. Unknown keys are ignored and an unrecognized enum value reads as `null` (Python's literals are an open set too), with the raw value left in `data()`.
  - **`SandboxSettings.ignoreViolations` type fix** (PR #1380): now a command-pattern → violation-substrings map, matching the CLI schema. `SandboxIgnoreViolations` is a single-component record (`patterns`) serialized as the bare map via `@JsonValue`, with `of(Map)`, `forAllCommands(List)` and `ALL_COMMANDS`. The old `(file, network)` constructor stays, deprecated for removal, and now puts both lists under `"*"`. It used to send `"file"`/`"network"` as command patterns. The `file()`/`network()` accessors are gone (breaking).
  - **Docs** (#1336): `includeHookEvents` Javadoc notes that `SessionStart` and `Setup` hook events are emitted regardless.
  - **e2e fixes**: `test_include_partial_messages.py` now asks for `thinking={"type": "enabled", "budget_tokens": 8000, "display": "summarized"}` because CLI 2.1.287+ omits thinking text otherwise; `IncludePartialMessagesExample` makes the same switch from `MAX_THINKING_TOKENS`. `test_verbatim_prompts.py` decides by the transcript's `file` attachments instead of the model's reply; `VerbatimPromptsExample` now also reads the session transcript, resolved from the run's cwd via `ClaudeSDK.projectKeyForDirectory`, and flags the marker in either the transcript or the reply.
  - *Tests.* `HookAndInitTypesTest` ports `TestHookSpecificOutputTypes`' new cases, `TestHookInputFieldParity` and `TestSystemInitData`. Key sets are checked against each record's `@JsonProperty` names and JSpecify `@Nullable` markers, the way Python checks `__required_keys__`/`__optional_keys__`. `SubprocessCLITransportTest.testSandboxIgnoreViolationsPassedThrough` ports the `--settings` passthrough test. `AdditionalTypesTest.testSandboxIgnoreViolationsIsCommandPatternMapOnTheWire` is the counterpart of `test_sandbox_ignore_violations_is_command_pattern_map`: it reads and writes the bare map, alone and nested in `SandboxSettings`.
- **v0.2.141-0.2.160** - Three behavioral changes; everything else is bundled-CLI bumps (2.1.236 → 2.1.283), wheel/CI packaging work, and a docstring pass (#1293). Ported to Java:
  - **Keep stdin open until the CLI reports idle** (PR #1279, v0.2.160, issue #1190): the #1088 task ledger cannot see a background agent that settles *before* the turn's result, yet that completion still wakes the parent for a follow-up turn whose hook, permission and SDK MCP requests need stdin. The transport now sets `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` (unless the caller named it, in any case), so the CLI sends `session_state_changed` frames marked `sdk_host_only`; `QueryHandler` reads them and drops the marked ones before the consumer. With state reported, the run ends at `idle` after a result (still deferring to the ledger); without it, at the first result with nothing tracked in flight, as before. The wait for `idle` is bounded **between turns** by `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` (default 600000, `0` = none, read from `options.env` over the ambient environment): restarted at each result and each `running`, stopped by main-thread `assistant`/`stream_event` frames and by `requires_action`, and it never cuts off a tracked agent. Each prompt `streamInput` writes owes a run of its own, so a multi-message prompt waits for its last prompt's run, and work the CLI takes up after `idle` reopens the run while input is still open. 23 tests in `QueryHandlerRunEndTest`, plus the transport env default in `SystemPromptAndSessionStateTransportTest`.
    - *Stand-in CLI test.* `tests/test_run_end_subprocess.py` is ported as `RunEndSubprocessTest`: the real `SubprocessCLITransport` spawns `FakeSessionStateCli` (a Java program behind a shell script), so the env default, frame filtering, a hook served in the follow-up turn, and the `options.env` ceiling are all exercised through `ClaudeSDK.query`. The same stand-in drives the `verbatimPrompts` older-CLI warning through the real version check.
    - *e2e.* `e2e-tests/test_run_end.py` is ported as `BackgroundAgentHooksExample`. Run live against CLI 2.1.283 (2026-09-26): that CLI does **not** yet send frames for `CLAUDE_CODE_SDK_READS_SESSION_STATE` — neither the Python nor the Java SDK receives any, which is the case Python's e2e test skips — so without an opt-in stdin still closes at the first result and the follow-up hook is served only when timing allows (1 in 3 runs failed, identically to the Python SDK's behavior). With the caller opt-in `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1`, the Java SDK closed stdin at `idle` and served the follow-up turn's hook in 3 of 3 runs.
    - *Java-side follow-through.* Java's `streamInput` still bounded its wait with `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` (60s) — the timeout Python removed in #731 and Java never did, so a background agent running over a minute lost stdin regardless of the #1088 ledger. The ceiling replaces it; `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` now only sets the initialize timeout, as in Python. `QueryHandlerInflightTaskTest`'s harness fed frames before the prompt was written; since writing a prompt now reopens the run, it waits for the write first, as a real CLI does.
  - **`verbatimPrompts`** (PR #1269, v0.2.157): marks every user message the SDK writes — `ClaudeSDK.query` string and streamed prompts, `ClaudeSDKClient.connect(String)`, `query(String)` and `query(Iterator)` — `client_composed: true`, overwriting any caller value, so Claude Code skips `@path` expansion and slash-command dispatch. The transport logs a warning when the option is on and the CLI predates 2.1.248. Python captures the flag at `connect()` because its options are mutable (`test_option_is_captured_at_connect`); Java's `ClaudeAgentOptions` are immutable, so reading them is equivalent and that test has no Java counterpart. Python's `test_connect_with_streamed_prompt` has none either: `ClaudeSDKClient` has no `connect(Iterator)` overload. `VerbatimPromptsTest`, plus the warning in `RunEndSubprocessTest`; `e2e-tests/test_verbatim_prompts.py` is ported as `VerbatimPromptsExample`, which run live against CLI 2.1.283 shows the marker leaking by default and not with the option, via both `query` and the client.
  - **Docstring pass** (PR #1293, v0.2.160): mostly Python-only wording. Where the Java docs made the same stale claims they were corrected: `reportMirrorError` (batches are retried before being dropped, not at-most-once), `SessionStore` (the `CLAUDE_CONFIG_DIR=/tmp` hint; when `load()` is called), `SandboxSettings` (the `network` key configures the sandbox's own isolation), `stopTask` (the task's end arrives as a terminal `task_updated`), `MirrorErrorMessage`, `rewindFiles` (was written in Python syntax), `getServerInfo`, `PermissionMode.AUTO`, the custom-`Transport` overloads of `ClaudeSDK.query` and the `ClaudeSDKClient` constructor (CLI-flag options are not applied, store-backed resume is skipped), the `env` / `settings` / `mcpServers` / `includePartialMessages` / `maxThinkingTokens` / `sandbox` builder docs (each checked against the transport's actual behavior first), and current model names in examples. Every hunk of the Python source and test diff was re-walked on 2026-09-26 and mapped to Java code or a Java test, or recorded as N/A. `e2e-tests/test_dynamic_control.py` switched `set_model` to the `haiku` alias because the CLI rejects retired model IDs; `DynamicControlExample` does the same. The e2e `conftest.py` model pin is Python test infrastructure, N/A.
  - **System prompt `snapshot`, and `SystemPromptCustom`** (PR #1268, v0.2.153): `SystemPromptPreset` gains a `snapshot` component (and `withSnapshot(boolean)`), and the new `SystemPromptCustom(prompt, snapshot)` is the custom-prompt form that can carry one (sent as `--system-prompt`, like a plain string). Either one's `snapshot` rides on the `initialize` request as `systemPromptSnapshot`, sent even when `false` and omitted when unset; a `SystemPromptFile` or plain string never sends it. `SystemPromptSnapshotTest`.
- **v0.2.139-0.2.140** - Four behavioral changes and one Python-packaging change, all landed in v0.2.140; v0.2.139 is a CLI-version bump only (2.1.233), and v0.2.140 bumps it again (2.1.235). Ported to Java:
  - **`ResultException` (Python `ResultError`)** (PR #1205, v0.2.140): the CLI ends a failed run by emitting a `result` with `is_error: true` and then exiting non-zero. The SDK already swapped the bare "exit code 1" `ProcessException` for one carrying the result's error text, but the text was all the caller got. The replacement is now a typed `ResultException extends ProcessException` exposing `subtype()`, `errors()`, `result()`, `apiErrorStatus()`, `terminalReason()`, `sessionId()` and the raw `data()`, with the original exit error as its cause. Two text fixes come with it: a run that ends on an API failure arrives as `subtype: "success"` with the prose in `result`, which used to render as the self-contradictory "returned an error result: success" (the text is now `errors[]` → `result` → non-`success` `subtype` → `API error (HTTP n)`), and blank or non-list `errors` no longer produce an empty suffix. The synthetic error frame the reader puts on the message queue now carries the exception object, so the consumer iterator rethrows it as-is instead of flattening every failure to `ClaudeSDKException(String)` — a `CLIConnectionException` or `CLIJSONDecodeException` keeps its type and payload too.
    - *Java-side follow-through.* `MessageParser` cast the result frame's `errors` to `List<String>` unchecked, so the malformed shapes Python's tests exercise (a bare string, an int) raised `MessageParseException` and the caller lost the whole result. Python type-checks nothing there; Java now keeps a bare string as a single-element list and ignores any other shape. Separately, `initialize()` and `sendControlRequest()` wrapped every failure in a base `ClaudeSDKException`, which re-flattened the very exception this PR exists to type; an already-typed `ClaudeSDKException` now propagates as-is, matching Python's `raise result`, and only opaque failures keep the wrapper.
  - **`forwardSubagentText`** (PR #1206, v0.2.140): a subagent spawned through the Agent tool surfaces only its `tool_use` / `tool_result` blocks in the parent stream, as messages whose `parentToolUseId` is the spawning Agent `tool_use` id — enough for a progress heartbeat, not enough to render the nested transcript. The new option asks the CLI to forward the subagent's text and thinking blocks the same way. Sent on the `initialize` control request (there is no CLI flag) and only when true, so older CLIs see the request byte-for-byte unchanged. 2 tests asserting the wire shape in both states, plus builder/`toBuilder()` coverage and `ForwardSubagentTextExample`.
  - **Parent ids on subagent session reads** (PR #1207, v0.2.140): a subagent's transcript lines do not say which Agent `tool_use` spawned it; the `agent-<id>.meta.json` sidecar beside the transcript does (and the synthetic `agent_metadata` entry a `SessionStore` gets in its place). `getSubagentMessages()` and `getSubagentMessagesFromStore()` now read it, so `SessionMessage.parentToolUseId()` is populated for subagent reads and the new `parentAgentId()` names the spawning subagent for nested ones. A missing, corrupt, non-object, or non-string-valued sidecar degrades to null rather than failing the read; top-level session reads stay null on both fields, as in Python. The same PR fixed a real bug in the import path that Java shared verbatim: `importSessionToStore()` wrote the synthetic `"type": "agent_metadata"` discriminator *before* merging the CLI-owned sidecar over it, so a sidecar carrying its own `type` silently replaced the marker and the entry was read back as a transcript line. A corrupt sidecar also aborted the whole import; it is now treated as absent.
    - *Java-side note.* `Sessions.toSessionMessage()` used to read `parentToolUseId` off the transcript entry. Python hardcoded `None` there and now takes both ids as explicit arguments; Java follows, so top-level reads are documented-and-enforced null rather than incidentally null.
  - **`canUseTool` with string prompts, and stdin held open for it** (PR #1204, v0.2.140): `ClaudeSDK.query(String, options)` rejected a `canUseTool` callback outright. The restriction never matched the transport — a string prompt is written over stdin as one streamed message like any other, so the control protocol was available for it all along — and it is now gone; the callback and `permissionPromptToolName` stay mutually exclusive, with the validation shared by `query()` and `ClaudeSDKClient.connect()` rather than duplicated. The matching fix: `streamInput()` held stdin open for hooks and SDK MCP servers but not for a `canUseTool` callback, so a run configured with only a callback closed stdin at end of input and every later permission request failed CLI-side with "Stream closed". Two edges come with it — a prompt iterator that throws now still closes stdin (it used to skip `endInput()` entirely, leaving the CLI waiting for input forever), and when nothing was written stdin closes at once, since no result can arrive to release the hold. 5 tests in `StdinCloseBehaviorTest`.
  - **Ported, not skipped: the behaviors behind mcp 2.x support** (PR #1218, v0.2.140): the Python SDK's in-process MCP server is an `mcp.server.Server` from the `mcp` PyPI package, and the PR replaces its hand-rolled JSON-RPC dispatch with the library's own in-memory transport so both majors work. There is no Java counterpart to *that* change — `SdkMcpServer` has no third-party MCP library to be compatible with, and the Java SDK deliberately keeps it that way (the official `io.modelcontextprotocol.sdk` would add ~2.5MB including Reactor, and as of 2.0.1 has no `notifications/cancelled` support of its own). But the user-visible behaviors the PR brings to Python were **not** properties of that library: they are things the CLI actually does, and Java now does them too — negotiated `initialize` versions, `notifications/cancelled` cancelling a running tool, and an in-flight request-id reuse refused. Delivered in 0.1.25; see the SDK-MCP entries there.
    - *Correction.* An earlier revision of this document recorded `notifications/cancelled` as "not applicable" to Java on the grounds that `SdkMcpServer` is self-contained. That was wrong: instrumenting a live run shows the CLI sending `[initialize, notifications/initialized, tools/list, tools/call, notifications/cancelled]` to an SDK MCP server once `MCP_TOOL_TIMEOUT` fires. Java was answering that notification with a `-32601` — a response to a notification, which JSON-RPC forbids — and cancelling nothing.
    - *Resolved in 0.1.25.* Python answers an unknown tool, schema-invalid arguments, or a handler exception with a **successful** `tools/call` response carrying `isError: true`. Java answered a JSON-RPC error (`-32601` unknown tool, `-32603` handler exception) and did not validate arguments at all. Argument validation and the handler-exception case were aligned in 0.1.24; the unknown-tool case and fail-closed schema handling followed in 0.1.25, leaving no divergence in this area.
- **v0.2.131-0.2.138** - Three type/API additions and two bug fixes, all landed in v0.2.137; v0.2.131-0.2.136 and v0.2.138 are CLI-version bumps only (2.1.223-2.1.228, 2.1.231-2.1.232). Ported to Java:
  - **`ConversationResetMessage`** (PR #1196, v0.2.137): the CLI's top-level `conversation_reset` frame — emitted when `/clear`, or any other flow that discards the transcript mid-session, replaces the conversation without ending the connection. `MessageParser` dropped it through the forward-compatibility fallthrough, so applications never saw resets (including ones they did not initiate) and had no signal to snapshot running totals before a reset zeroes them. Parsed into a record with `newConversationId`, `uuid` and `sessionId`; a missing required field raises `MessageParseException`, matching its siblings. **Breaking, as in Python:** this widens the sealed `Message` interface, so an exhaustive `switch` over `Message` with no `default` stops compiling until a `ConversationResetMessage` case is added (`TypesTest.patternMatchingOnMessage` needed exactly that). Mirrors the TS SDK's `SDKConversationResetMessage`.
  - **`MessageOrigin` on `UserMessage` and `ResultMessage`** (PR #1199, v0.2.137): in streaming-input mode one connection interleaves the turns the application sends with turns the session injects on its own (background-task notifications, fired scheduled-task prompts, MCP channel messages, peer-relayed messages). The CLI attributes these with an `origin` object on user messages and forwards the triggering message's origin on each result; the parser dropped it, so a consumer could not tell its own result from a task-notification follow-up. New `origin()` on both types, plus `MessageOriginKind` (`human`, `channel`, `peer`, `task-notification`, `coordinator`, `unclassified`, `observer`, `auto-continuation`, `observer-activity`) and `TaskNotificationOriginSubkind` (`scheduled-trigger`, `peer-send-message`). Null when the CLI did not attribute the message — prompts sent through `query()` arrive that way unless the host stamps `"origin": {"kind": "human"}` on the message map (only `human` is honored from an SDK host). Both records keep a backwards-compatible constructor without the field. Mirrors the TS SDK's `SDKMessageOrigin`.
    - *Modelling divergence.* Python types this as a `TypedDict` and passes the CLI's dict through untouched, so unmodelled keys stay visible for free. Java models the documented keys as a record and retains the full object on `raw()`, the pattern already set by `RateLimitInfo` and `ModelUsage`. Forward compatibility is preserved the same way the rest of the SDK does it: an unrecognized `kind` or `subkind` leaves the enum null instead of rejecting the frame, `kindValue()` carries the verbatim wire string, and `isHuman()` is false for it — Python's "treat anything unrecognized as not human" rule, enforced by the type system rather than by convention. Verified by running Python's `parse_message` and Java's `MessageParser.parse` over a 28-frame corpus (every modelled kind, unknown kinds and sub-kinds, absent/non-object/kind-less origins, non-integer `verifiedPeerPid`, and the `conversation_reset` happy path plus each missing-field case): all 28 agree on message type, origin presence, and the retained origin object, and Java's typed accessors agree with `raw()` on all 16 origins.
  - **`resumeSessionAt` / `resumeDropsTurn`** (PR #1198, v0.2.137): the CLI's headless lane can resume a session truncated at an earlier transcript entry (`--resume-session-at=<uuid>`) and validate that truncation against a declared discarded turn (`--resume-drops-turn=<prompt uuid>`) — every entry past the fork point must be attributable to that turn, otherwise the resume is refused with an `error_during_execution` result whose message starts with `Resume rejected by --resume-drops-turn:`. That lets a caller rewind to "before my last prompt" without silently discarding a queued message or task notification the session absorbed mid-turn that the caller never observed. Both options are emitted in `--flag=value` form with the same Windows cmd-metacharacter rejection as `resume`/`sessionId`; `resumeDropsTurn` is forwarded whenever non-null, so an empty string reaches the CLI and is rejected there as malformed rather than being dropped by the SDK and silently disarming the guard. No SDK-side validation of the option combination, matching Python and the TS SDK. 4 tests in `SubprocessCLITransportTest`, 2 in `SubprocessCLIWindowsRefusalTest`, and 3 in `ClaudeAgentOptionsTest` covering the `toBuilder()` round trip (the materialized-resume path rebuilds options through it) and the empty-vs-unset distinction on `resumeDropsTurn`. The emitted argv was also checked against Python's `_build_command()` directly over 8 option combinations — including empty and dash-leading values — and matches token-for-token, in the same order.
  - **Actionable error text for pending control requests** (same PR): a refused resume is reported by the CLI as an error result on stdout followed by a non-zero exit, *before* it answers the SDK's `initialize` request. `QueryHandler.readMessages()` already replaced the bare `ProcessException` with the result's error text for the message stream, but pending control requests — including that in-flight `initialize` — still received the raw exception, so callers saw `Command failed with exit code 1` with the actual reason discarded. They now receive a `ProcessException` carrying the same `Claude Code returned an error result: …` text and the original exit code (stderr deliberately not carried over: the transport's value is a generic placeholder). Also improves `resume` of a nonexistent session, which takes the same path. `QueryHandlerErrorResultReplacementTest.pendingInitializeGetsResultErrorText` fails with the source change reverted.
  - **`ClaudeSDKClient.query(Iterator)` keeps stdin open** — a pre-existing Java-side divergence, found while running the new examples against a live CLI and fixed in this release. Python's `ClaudeSDKClient.query()` writes each streamed message straight to the transport, so the call is repeatable across a session; `Query.stream_input()` — which ends stdin once the iterable is exhausted — is reserved for the one-shot `query()` API. Java wired the client overload to `QueryHandler.streamInput()` instead, so the first streamed batch closed stdin, the CLI exited, and the next write failed with `ProcessTransport is not ready for writing`. Because a raw message map is the only way to stamp `origin`, send structured content blocks, or set an explicit `uuid`, those features were unusable past the first turn. The client now writes directly and leaves stdin open; `ClaudeSDK.query(Iterator, ...)` still uses `streamInput()` and is unchanged (verified live: it still terminates rather than hanging). Also aligned with Python: `session_id` defaults onto any message that omits it, with a new `query(Iterator, String sessionId)` overload — though Java copies the caller's map instead of mutating it in place, since the map may be immutable. 4 tests in `StreamingClientTest`, all 4 of which fail with the fix reverted.
  - **Collecting queries keep their messages when a run ends in an error result** — a second pre-existing Java-side divergence, found while running the full example suite and fixed in this release. Python's `query()` is an async generator: it yields every message the CLI produced and raises only when the iterator finishes, so a consumer still sees the final `ResultMessage` (with `error_max_turns` / `error_max_budget_usd`, its cost and usage) before the error surfaces. Java's `ClaudeSDK.query(...)` collects into a `List` and rethrew bare from the iterator, discarding everything it had gathered. Java's streaming APIs already match Python here; only the collecting facade lost data. Since a collecting call must either return or throw, it now throws `QueryFailedException` (extending `ClaudeSDKException`, so existing catch blocks are unaffected) carrying `partialMessages()` and a `resultMessage()` accessor. Python needs no equivalent type — its generator shape gives it the same information for free — so this is an additive Java-side type in service of information parity, not an API divergence. 3 tests in `ClaudeSDKQueryFailureTest`, 2 of which fail with the fix reverted.
  - **Seed user `settings.json` into the temp config dir on `SessionStore` resume** (PR #1197, v0.2.137): `SessionResume.copyAuthFiles()` seeded `.credentials.json` (refresh token redacted) and `.claude.json` only. User `settings.json` was left behind, and with it `apiKeyHelper` — a fourth auth mechanism alongside the credentials file, the macOS Keychain and env vars — plus the user's `env`, `hooks` and `permissions`, so a host authenticating solely via `apiKeyHelper` failed with "Not logged in" the moment it resumed from the store. `settings.json` and `cowork_settings.json` are now copied through `stripSettingsForResume`, which drops only the keys that misbehave under a redirected config dir: `enabledPlugins` / `extraKnownMarketplaces` (they would reconcile against the always-empty temp plugin cache and network-install every declared marketplace on each resume) and `env.CLAUDE_CONFIG_DIR` (it would point the subprocess's config reads away from the temp dir). A UTF-8 BOM (PowerShell-written settings) is tolerated; content that does not parse as a JSON object is copied byte-for-byte; output is written owner-only inside the owner-only temp dir. `readIfPresent` now treats any failure other than "missing" as log-and-skip, and a failed copy removes the partial destination — these files are best-effort enrichment, so an unreadable one must not abort (or, for a FIFO, hang) a resume that would otherwise succeed. 10 tests in `SessionResumeTest`, 7 of which fail with the source change reverted.
    - *Overflow guard.* Python passes `allow_nan=False` when re-serializing, so a spec-valid overflow like `1e999` (which parses to infinity) falls back to the original bytes rather than emitting the bare `Infinity` token the CLI rejects. Jackson has no equivalent throwing mode — with `QUOTE_NON_NUMERIC_NUMBERS` it would silently write `"Infinity"` as a string, changing the value — so the Java port scans the parsed structure for non-finite numbers before serializing and falls back the same way.
    - *Decoding.* Python's `content.decode("utf-8-sig")` raises `UnicodeDecodeError` on invalid UTF-8, which the transform catches to pass the bytes through untouched. Java's `new String(bytes, UTF_8)` would instead substitute U+FFFD and silently rewrite the file, so `stripSettingsForResume` decodes through a reporting `CharsetDecoder` and falls back on `CharacterCodingException`. (`.credentials.json` keeps lenient decoding: Python would abort the whole resume there, which is exactly the failure mode this PR set out to remove.)
    - *Re-serialization encoding.* Verified by running Python's `_strip_settings_for_resume` and Java's `stripSettingsForResume` over a 26-case corpus: 24 cases are **byte-identical** and all 26 are semantically identical. The two byte-level differences are JSON encoding style on the strip path only, and both forms parse to the same value in the CLI: Jackson writes exponents as `1.0E10` where Python writes `10000000000.0`, and Jackson emits non-ASCII as raw UTF-8 where Python emits `\uXXXX` escapes. Files that need no strip — the overwhelming majority — are copied byte-for-byte and are unaffected.
    - *Config-dir precedence* is unchanged (`options.env["CLAUDE_CONFIG_DIR"]` → process env → `~/.claude`); the Java tests exercise the first tier, since a JVM cannot portably mutate its own process environment.
- **v0.2.129-0.2.130** - One security fix (v0.2.129); v0.2.130 is a CLI-version bump only (2.1.222). Ported to Java:
  - **Skill-name validation in `ClaudeAgentOptions.skills`** (PR #1145, v0.2.129): names from `skills(List)` were formatted into the `--allowedTools` value unchecked. The CLI splits that value into permission rules on commas and spaces outside parentheses, and its tokenizer honors no escape sequences — escaping exists only in the per-rule grammar, applied after splitting — so a name carrying a delimiter cannot be passed through reliably: `skills(List.of("x),Bash(*"))` emitted `Skill(x),Bash(*)`, granting unrestricted `Bash`. `applySkillsDefaults()` now validates each name before formatting it, so the rejection surfaces at `connect()` before anything is spawned. Rejected: parentheses, commas, control characters (C0, DEL, C1), byte-order marks, empty/whitespace-only names, a literal `*` and wildcard suffixes (`:*`, ` *`); plus shapes that tokenize cleanly but can never match the listed skill — surrounding whitespace, a leading `/`, consecutive backslashes, and a trailing unpaired backslash. Ordinary names are unaffected, including plugin-qualified names, interior spaces, single backslashes, and non-ASCII. Python raises `ValueError`/`TypeError`; Java raises `IllegalArgumentException` throughout, the same mapping used for the `resume`/`sessionId` metacharacter checks. 47 tests in `SkillNameValidationTest`, 32 of which fail with the source change reverted. **Breaking:** `skills(List.of("*"))` and `skills(List.of("plugin:*"))` now throw — use `skillsAll()`, or a `Skill(...)` entry in `allowedTools` for prefix matching. `skills(List.of(" name"))` and `skills(List.of("/name"))` now throw as well; both previously built a rule that could never match, so the skill was silently unavailable.
    - *Two deliberate divergences.* **Surrogates:** Python rejects every surrogate code point, sound there because a `str` holds code points and an astral character is a single non-surrogate item, so any surrogate present is unpaired by construction. Java strings are UTF-16, where an astral character *is* a high/low pair, so the Python rule would reject ordinary names like `"𝕤kill"`; Java rejects only lone surrogates. **Whitespace:** `String.strip()` follows `Character.isWhitespace`, which — unlike Python's `str.strip()` — leaves the non-breaking spaces (U+00A0, U+2007, U+202F) in place, so the padding check unions it with `Character.isSpaceChar`. U+FEFF stays out of both, rejected as an invalid character exactly as in Python.
    - *Value-shape check.* Python's `_reject_non_list_skills` guards against a bare string (which iterates as characters, building `Skill(p),Skill(d),Skill(f)`) and against non-list iterables (which build rules but are then dropped from the initialize request, installing no skill filter at all). In Java the builder's `skills(List)` / `skillsAll()` pair makes both unreachable — the type system does the work — but `rejectNonListSkills` is kept and tested directly so a raw-typed or reflective caller fails closed rather than silently no-opping. Its message carries Python's `Did you mean [...]?` hint, rendered as the Java call the caller should have written (`Did you mean List.of("pdf")?`). The one other `_SKILLS_ALL` use site Python touched — `_warn_if_can_use_tool_shadowed`, which credits `skills="all"` with the bare `Skill` rule the transport injects — already exists in Java as `CanUseToolShadow.shadowedWarningFor`; that hunk was a pure constant extraction with no behavior change, so the Java literal is left as is.
- **v0.2.124-0.2.128** - One security fix (v0.2.124), two type/API additions (v0.2.126) and one bug fix (v0.2.127); v0.2.125 and v0.2.128 are CLI-version bumps only (2.1.217, 2.1.220). Ported to Java:
  - **Windows `.bat`/`.cmd` CLI refusal** (PR #1127, v0.2.124): follow-up to #1123. Windows has no shebang mechanism — the OS runs a batch script by rewriting the spawn into `cmd.exe /c`, and cmd.exe re-parses the whole command line. Argument quoting follows the MSVCRT argv rules, not cmd.exe's, so cmd.exe metacharacters inside an argument value reach cmd.exe unescaped and can execute injected commands before the CLI starts; the `--flag=value` form from #1123 does not help, because once cmd.exe re-parses the string there is no argv boundary left to protect. This is the "BatBadBut" class (CVE-2024-27980) and refusing is the remediation Node.js shipped. `SubprocessCLITransport.connect()` now calls `rejectWindowsBatchCli()` immediately after the CLI path is resolved and before anything is spawned, covering PATH discovery, an explicit `cliPath`, and the version probe. `isWindowsBatchCli()` normalizes the way Win32 does (trailing dots/spaces stripped, NTFS stream specs in both directions, drive-relative `C:claude.cmd`, bare `.cmd`) and classifies every path component, so `.`/`..` tricks cannot reach the spawn; plain string logic rather than `Path`, so POSIX CI and Windows agree. Discovery also prefers a native `claude.exe` within each PATH directory, and on Windows probes only `~/.local/bin/claude.exe` (an extensionless WSL/git-bash artifact would preempt the explanatory refusal, and a driveless `/usr/local/bin/claude` resolves against the current drive — a binary-planting probe). Defense in depth: `resume`/`sessionId` reject cmd.exe metacharacters and CR/LF on Windows (`IllegalArgumentException`; POSIX unchanged), and `extraArgs` emits `--flag=value` for dash-leading values. 58 tests in `SubprocessCLIWindowsRefusalTest`, 27 of which fail with the source change reverted.
    - *Discovery divergence, resolved:* Python's `shutil.which("claude")` resolves npm's `claude.cmd` through `PATHEXT`, whereas Java's PATH probe only ever looked for `claude` and `claude.exe` — so the shim was unreachable and an npm-only Windows box would have hit an opaque "not a valid Win32 application" spawn failure instead of the explanatory refusal. `findInPath` now sweeps the whole PATH for `claude.exe` before considering any extensionless entry (matching Python's guard against an early-PATH wrapper shadowing a later native install), and `findCli` probes `claude.cmd`/`claude.bat` as a last resort so the refusal — with its remediation — is what the user actually sees. `findCli(String pathEnv)` and `findInPath(String, String)` are package-private with `PATH` injected so this order is testable on POSIX CI.
  - **`ResultMessage.terminalReason`** (PR #1142, v0.2.126): surfaces why the query loop ended (`"completed"`, `"max_turns"`, `"aborted_streaming"`, `"aborted_tools"`). `"aborted_streaming"`/`"aborted_tools"` mean the turn was cancelled via `interrupt()`, an explicit cancelled marker without a new result subtype. Parsed from the result frame's `terminal_reason`; null when the CLI reports none. Mirrors the TS SDK's `SDKResultMessage.terminal_reason`.
  - **`ModelUsage` type** (PR #1143, v0.2.126): `ResultMessage.modelUsage` is now `Map<String, ModelUsage>`. Mirrors the TS SDK shape plus `canonicalModel` (stable key for client-side rate-table lookups across provider-specific ids and aliases) and `provider`. Each entry retains the verbatim CLI map as `raw()`, following `RateLimitInfo`. Type-only in Python (a `TypedDict` is a `dict` at runtime); in Java it is a real conversion and a source-incompatible change for callers reading the values as `Map`.
  - **In-flight task tracking before stdin closure** (PR #1103, v0.2.127, issue #1088): a `result` frame ends one turn, not the run. `QueryHandler` closed stdin on the first result, so a still-running background subagent's SDK-MCP calls failed with `"Stream closed"` and its `PreToolUse` hooks were silently bypassed. It now tracks `task_started` / `task_notification` / terminal `task_updated` frames and only treats a result as run-ending when no tasks are in flight. Only `local_agent`/`local_workflow` are tracked — a background shell may never reach a terminal status, and the CLI exits only on stdin EOF, so tracking one would withhold the close forever. 8 tests in `QueryHandlerInflightTaskTest`, 5 of which fail with the guard reverted.
- **v0.2.114-0.2.123** - One security fix landed in v0.2.120; the rest are CLI-version bumps (2.1.205-2.1.215) and Python-repo CI/tooling only. Ported to Java:
  - **`resume`/`sessionId` argv flag-injection fix** (PR #1123, v0.2.120): `SubprocessCLITransport.buildCommand()` now emits `--resume=<value>` and `--session-id=<value>` as single argv tokens instead of the two-token form. The CLI declares `--resume` with an *optional* value, so a dash-leading value in the two-token form is parsed as an independent CLI flag rather than the option's value — an app routing untrusted input into `resume`/`sessionId` could inject arbitrary flags (e.g. `resume("--version")` silently ran `claude --version`). The equals form always binds the value to the flag; the CLI then rejects a dash-leading value as an invalid session ID. Argv-level (no shell) — flag injection, not command execution. Matches the `--setting-sources=` style already used in `buildCommand()`. Two regression tests added (`testBuildCommandResumeAndSessionId`, `testBuildCommandResumeAndSessionIdDoNotInjectFlags`); TS SDK shipped the same fix in 0.3.208.
  - Validate `CLAUDE_CLI_VERSION` + remove shell interpolation from build scripts (PR #1117) — Python build-script hardening (`download_cli.py`/`update_cli_version.py`), N/A for Java, which resolves the CLI from `PATH` rather than bundling it.
  - CI/tooling only, N/A: Slack-notification untrusted-field escaping (PR #1116), trust-workspace for project-scoped grants (PR #1085), new `test_download_cli.py`/`test_update_cli_version.py` build-tooling coverage.
- **v0.2.104-0.2.113** - Four bug fixes landed in v0.2.111 (PRs #1058/#1081/#1082/#1083); v0.2.104-0.2.110 and v0.2.112-0.2.113 are CLI-version bumps only (2.1.181-2.1.204, no API changes — Java resolves the CLI from `PATH` rather than bundling it, so these are informational). Ported to Java:
- **v0.2.104-0.2.113** - Four bug fixes landed in v0.2.111 (PRs #1058/#1081/#1082/#1083); v0.2.104-0.2.110 and v0.2.112-0.2.113 are CLI-version bumps only (2.1.181-2.1.204, no API changes — Java resolves the CLI from `PATH` rather than bundling it, so these are informational). Ported to Java:
  - **`canUseTool` shadowing warning** (PR #1081): new `CanUseToolShadow` internal helper (`wholeToolAllowed`/`getShadowedWarning`/`shadowedWarningFor`/`warnIfShadowed`) mirrors Python's `_whole_tool_allowed`/`_get_can_use_tool_shadowed_warning`/`_warn_if_can_use_tool_shadowed`. Logs a `WARNING` (via `java.util.logging`, in place of Python's `warnings`/`CanUseToolShadowedWarning`) when a `canUseTool` callback is set alongside `allowedTools` entries that allow a whole tool (`"Read"`/`"Read()"`/`"Read(*)"`) or `permissionMode=BYPASS_PERMISSIONS`, since those auto-approve tool calls before the callback runs. Called once per query construction from `ClaudeSDKClient.connect()` and `ClaudeSDK` streaming-query setup. `skills("all")` injection of a bare `Skill` allow rule is accounted for. Advisory only — never throws.
  - **Non-dict message content → `MessageParseException`** (PR #1058): `MessageParser` now raises an explicit `MessageParseException` for a bare-string assistant `content` or a non-object content-block element (both `user` and `assistant`), instead of leaking a raw `ClassCastException`. Java already wrapped the `ClassCastException` into a `MessageParseException`; the explicit `instanceof Map`/`List` guards match Python's clearer messages and are defensive.
  - **Keep an un-reaped CLI child tracked on `close()`** (PR #1082, behavioral part): `SubprocessCLITransport.close()` removes the process from the active-children set only when `!process.isAlive()`, so a child that survived the terminate/kill escalation stays available to the JVM shutdown-hook reaper. The rest of #1082 (anyio `CancelScope` shielding of cleanup) is Python-async-specific — Java's `close()` is synchronous and always runs to completion, and the JVM shutdown hook already reaps live children.
  - **NDJSON whitespace loss on lines >64 KiB (PR #1083) — N/A for Java.** Python's `anyio` stream yields ≤64 KiB *chunks*, and the old reader stripped each chunk before accumulating, dropping whitespace at a read seam inside a JSON string value. The fix reframes reads with a `_LineFramer` (split on `\n`, strip only complete lines) and applies the same framing to stderr. Java reads **both** stdout (`readLoop`) and stderr (`handleStderr`) with `BufferedReader.readLine()`, which internally reassembles partial reads and returns a *complete* line of any length, stripping only the complete line — so the chunk-seam bug is structurally impossible in production. This covers the associated new tests, which are all chunk-boundary simulations: `test_subprocess_buffering.py::test_whitespace_at_chunk_boundary_preserved` / `test_whitespace_preserved_across_realistic_64kib_chunking` and `test_transport.py::test_stderr_line_split_across_chunks_is_reassembled` / `test_stderr_line_without_newline_is_flushed_at_buffer_limit` / `test_stderr_pending_line_is_flushed_when_task_is_cancelled` all exercise sub-line chunk framing that `readLine()` handles transparently. Behaviors that survive the model shift are already covered by Java's `SubprocessBufferingTest` (oversized complete line → `CLIJSONDecodeException`; non-JSON `[SandboxDebug]` lines skipped; final message without a trailing newline still yielded; truncated tail dropped, not raised). **Superseded in 0.2.6:** the transport now ports Python's `_LineFramer`/`_parse_stdout_line` semantics. Non-JSON stdout lines are skipped and a truncated final line is dropped, as in Python; a complete line starting with `{` that fails to parse, or has content after the object, raises `CLIJSONDecodeException`. (Before 0.2.6 a malformed line was buffered and swallowed every later message until 1 MB accumulated.)
  - e2e stderr test cwd fix (PR #1084) — Python test infrastructure, N/A.
- **v0.2.96-0.2.103** - `TaskUpdatedMessage` typed lifecycle message (PR #1016): the CLI sometimes signals a background task's terminal state only via a `system`/`task_updated` patch (no accompanying `task_notification`) — e.g. a task stopped via `TaskStop` reports `status="killed"` here. Ported to Java as the `TaskUpdatedMessage` record (a `Message`, `type()` = `"system"`), the `TaskUpdatedStatus` enum (`pending`/`running`/`paused`/`completed`/`failed`/`killed`), and `TaskUpdatedMessage.TERMINAL_TASK_STATUSES` (Java equivalent of the top-level `TERMINAL_TASK_STATUSES` frozenset, spanning both lifecycle vocabularies: `completed`/`failed`/`stopped`/`killed`) plus an `isTerminal()` helper. Parsed defensively — a missing/non-`dict` patch falls back to empty and an unknown/absent status to `null`, so a lifecycle event never crashes parsing. Also: `deps: pin mcp below 2.0.0` (PR #1028 — Python package constraint, N/A for Java). CLI 2.1.172-2.1.179
- **v0.2.88-0.2.95** - Completed the `asyncio` → `anyio` port of the session-store code paths (`TranscriptMirrorBatcher`, `session_resume`, `sessions`), fixing a `TypeError: trio.run received unrecognized yield message` crash when passing `session_store=` to `query()`/`ClaudeSDKClient` under trio (PR #990). This is Python-concurrency-backend portability only — Java already uses `CompletableFuture`/virtual threads and a synchronous flush executor, so N/A. Also Python test/CI infrastructure: the test suite moved from `pytest-asyncio` to anyio's pytest plugin to run every async test under both asyncio and trio backends (PR #1021), and e2e CI jobs switched from a static API key to workload identity federation (PR #1018) — both Python-repo-only, N/A. No Java-relevant API or behavioral changes. CLI 2.1.160-2.1.170
- **v0.2.83-0.2.87** - Port the `session_store` resume/listing/mirroring code path from `asyncio` to `anyio` so it runs under both the asyncio and trio backends (PR #990 — Python-concurrency-backend portability only; Java already uses `CompletableFuture`/virtual threads and a synchronous flush executor, so N/A). The Python `_swallow_done_exception` eager-flush done-callback helper was removed (its asyncio "unretrieved exception" warning has no `CompletableFuture` equivalent — Java's `TranscriptMirrorBatcher.scheduleDrain` already documents this). Python `TranscriptMirrorBatcher.close()` flush is now shielded from cancellation; Java's synchronous executor-backed `close()` already completes its final flush during teardown. No Java-relevant API or behavioral changes. CLI 2.1.144-2.1.159
- **v0.2.82** - `EffortLevel` type export for downstream wrappers; fix: stderr callback isolation (a raise no longer kills the read loop); fix: `CancelledError` in eager-flush done callback (Python-asyncio-only); tighter `permission_suggestions` type on `SDKControlPermissionRequest` (Java already tighter via `PermissionUpdate`); docs: hooks dispatch is concurrent, not sequential; CLI 2.1.140-2.1.143
- **v0.1.81** - CLI update to 2.1.139 (no API changes)
- **v0.1.78-0.1.80** - CLI updates to 2.1.136-2.1.138 (no API changes)
- **v0.1.77** - Actionable error messages after error results (replaces generic "exit code 1" with structured CLI error text); deprecated `"Skill"` in `allowed_tools` in favor of the `skills` option; CLI 2.1.133
- **v0.1.76** - `api_error_status: int | None` on `ResultMessage` (HTTP status of failing API calls when `is_error=True`); fix: deserialize `permission_suggestions` into `PermissionUpdate` instances; CLI 2.1.132
- **v0.1.75** - CLI update to 2.1.131 (no API changes)
- **v0.1.74** - `include_hook_events` option + `HookEventMessage` for hook lifecycle events in the message stream; `"defer"` hook decision + `DeferredToolUse` on `ResultMessage`; `strict_mcp_config` option; permission context enrichment (`decision_reason`, `blocked_path`, `title`, `display_name`, `description` on `ToolPermissionContext`); `updatedToolOutput` on `PostToolUseHookSpecificOutput` (works for all tools, not only MCP); `"xhigh"` effort level (Opus 4.7 — falls back to `"high"` on other models); JVM shutdown hook to terminate live CLI subprocesses on parent exit; fix: scan head buffer (not first line) for `created_at` timestamp; CLI 2.1.129
- **v0.1.73** - CLI update to 2.1.128 (no API changes — `session_store_flush` shipped in Java v0.1.14)
- **v0.1.72** - `session_store_flush` option on `ClaudeAgentOptions` (`"batched"` / `"eager"`) for eager mirroring of transcript entries to a custom `SessionStore` adapter; CLI update to 2.1.126
- **v0.1.71** - Domain allowlist fields on `SandboxNetworkConfig` (`allowedDomains`, `deniedDomains`, `allowManagedDomainsOnly`, `allowMachLookup`); CLI update to 2.1.123
- **v0.1.70** - CLI update to 2.1.122 (no API changes); fix(transport): use `spawn_detached` for stderr reader to avoid trio nursery corruption (Python-only — N/A for Java); fix(deps): require `mcp>=1.19.0` for in-process SDK MCP tools (Python package — N/A for Java)
- **v0.1.69** - CLI update to 2.1.121 (no API changes); docs: added docstrings to `ClaudeAgentOptions` fields
- **v0.1.68** - Added docstrings to `ClaudeAgentOptions` fields; CLI update to 2.1.119 (no API changes)
- **v0.1.67** - CLI update to 2.1.120 (no API changes)
- **v0.1.66** - CLI update to 2.1.119 (no API changes); fix(query): restore trio compatibility via sniffio dispatch (Python-only — N/A for Java)
- **v0.1.65** - CLI update to 2.1.118 (no API changes); `import_session_to_store()` for local→store replay; `SessionStore.append()` bounded retry on mirror append + uuid idempotency docs; `ThinkingDisplay` (`display` field on `ThinkingConfigAdaptive`/`ThinkingConfigEnabled`) with `--thinking-display` CLI flag forwarding; `dontAsk`/`auto` permission_mode docs corrected; transport: drop `--debug-to-stderr` detection (prep for CLI flag removal); CLI 2.1.117; fix: parse `server_tool_use` and `advisor_tool_result` content blocks; `SessionStore.list_session_summaries` for batch summary fetch
- **v0.1.64** - CLI update to 2.1.116 (no API changes); examples: S3, Redis, Postgres `SessionStore` reference adapters; `SessionStore` adapter — TS parity (protocol, mirror, resume, helpers including `*_via_store` mutations and `*_from_store` listing variants)
- **v0.1.63** - CLI update to 2.1.114 (no API changes)
- **v0.1.62** - CLI update to 2.1.113; top-level `skills` option on `ClaudeAgentOptions` for enabling skills on the main session without manually configuring `allowed_tools` and `setting_sources`
- **v0.1.61** - CLI update to 2.1.112 (no API changes)
- **v0.1.60** - CLI update to 2.1.111; `list_subagents()` and `get_subagent_messages()` session helpers; W3C trace context (`TRACEPARENT`/`TRACESTATE`) propagation to CLI subprocess; `delete_session()` cascades subagent transcript directory; fix: pass `--setting-sources=` for empty list to disable filesystem settings
- **v0.1.59** - CLI update to 2.1.105 (no API changes)
- **v0.1.58** - CLI update to 2.1.97 (no API changes)
- **v0.1.57** - `exclude_dynamic_sections` on `SystemPromptPreset` for cross-user prompt caching; fix: pass `--thinking` flag for adaptive/disabled instead of `--max-thinking-tokens`; `auto` permission mode; forward `maxResultSizeChars` via `_meta` to bypass Zod annotation stripping; CLI 2.1.91-2.1.96
- **v0.1.56** - CLI update to 2.1.92 (no API changes)
- **v0.1.55** - Fix(mcp): forward maxResultSizeChars via `_meta` to bypass Zod annotation stripping; CLI 2.1.91
- **v0.1.54** - `background`, `effort`, `permissionMode` fields on `AgentDefinition`; CLI 2.1.89-2.1.90
- **v0.1.53** - Fix: omit `--setting-sources` flag when empty; fix: spawn wait_for_result as background task for string prompts; CLI 2.1.88
- **v0.1.52** - Fix: send string prompt in `connect()` instead of dropping it; `control_cancel_request` handling (ported in Java only in 0.2.5; see the correction above); `get_context_usage()` method; `Annotated` support for `@tool` parameter descriptions; `tool_use_id`/`agent_id` in `ToolPermissionContext`; `session_id` option; CLI 2.1.86-2.1.87
- **v0.1.51** - `disallowedTools`, `maxTurns`, `initialPrompt` on `AgentDefinition`; `errors` field on `ResultMessage`; `delete_session`/`fork_session` APIs; offset pagination in `list_sessions`; `task_budget` option; `dontAsk` permission mode; `SystemPromptFile` support; resource_link/embedded resource handling in MCP; `isError` propagation; skip non-JSON lines on stdout; filter `CLAUDECODE` env var; preserved fields on `AssistantMessage`/`ResultMessage` (`message_id`, `stop_reason`, `session_id`, `uuid`, `model_usage`, `permission_denials`, `errors`); CLI 2.1.83-2.1.85
- **v0.1.50** - Per-turn `usage` on `AssistantMessage`; `skills`/`memory`/`mcpServers` fields on `AgentDefinition`; `tag`/`created_at` on `SDKSessionInfo` (file_size now optional); `get_session_info()` single-session lookup; `aiTitle`/`lastPrompt` in summary resolution; ENTRYPOINT default-if-absent (caller can override); graceful subprocess shutdown (wait before SIGTERM); CLI 2.1.77-2.1.81
- **v0.1.49** - Typed `RateLimitEvent` message; `rename_session`/`tag_session` APIs; CLI 2.1.72-2.1.76; revert FGTS env var
- **v0.1.48** - Fix: enable fine-grained tool streaming when `include_partial_messages=True`, CLI 2.1.71 *(reverted in v0.1.49)*
- **v0.1.47** - CLI update to 2.1.70 (no API changes)
- **v0.1.46** - Fix: string prompt no longer closes stdin before MCP server init completes; CLI 2.1.68-2.1.69
- **v0.1.45** - CLI updates to 2.1.61-2.1.63 (no API changes)
- **v0.1.44** - CLI updates to 2.1.58-2.1.59 (no API changes)
- **v0.1.43** - CLI update to 2.1.56 (no API changes)
- **v0.1.42** - CLI update to 2.1.55 (no API changes)
- **v0.1.41** - CLI update to 2.1.52 (no API changes)
- **v0.1.40** - CLI update to 2.1.51 (no API changes)
- **v0.1.45 (features)** - Added `stop_reason` to `ResultMessage`; typed `McpServerStatus`/`McpStatusResponse`; MCP control methods (`reconnect_mcp_server`, `toggle_mcp_server`, `stop_task`); typed task system messages (`TaskStartedMessage`, `TaskProgressMessage`, `TaskNotificationMessage`); session listing APIs (`list_sessions`, `get_session_messages`); `agent_id`/`agent_type` fields on tool-lifecycle hook inputs; CLI 2.1.63
- **v0.1.39** - Fix: unknown message types (e.g., rate_limit_event from CLI 2.1.45+) now return null instead of crashing; forward compatibility improvement
- **v0.1.38** - CLI updates to 2.1.45 and 2.1.47 (no API changes)
- **v0.1.37** - CLI update to 2.1.44 (no API changes)
- **v0.1.36** - Added ThinkingConfig types and effort option, CLI update to 2.1.42
- **v0.1.35** - CLI update to 2.1.39 (CLI version only)
- **v0.1.34** - CLI update to 2.1.38 (CLI version only)
- **v0.1.33** - CLI update to 2.1.37 and CI model updated to opus-4-6 (no API changes)
- **v0.1.32** - CLI update to 2.1.36 (CLI version only)
- **v0.1.31** - Agent definitions sent via initialize request (fixes ARG_MAX limits), MCP tool annotations support, CLI 2.1.33
- **v0.1.30** - CLI update to 2.1.32 (CLI version only)
- **v0.1.29** - Three new hook events (Notification, SubagentStart, PermissionRequest) and enhanced hook input/output types with additional fields (tool_use_id, agent_id, additionalContext, updatedMCPToolOutput), CLI 2.1.31
- **v0.1.28** - Bug fix: AssistantMessage.error field now correctly populated from top-level response data, CLI 2.1.30
- **v0.1.27** - CLI update to 2.1.29 (CLI version only)
- **v0.1.26** - PostToolUseFailure hook event, CLI 2.1.27
- **v0.1.25** - CLI update to 2.1.23 (CLI version only)
- **v0.1.24** - CLI update to 2.1.22 (CLI version only)
- **v0.1.23** - `get_mcp_status()` made public, CLI 2.1.20 (already in Java SDK)
- **v0.1.22** - `tool_use_result` field added to UserMessage, CLI 2.1.19 (already in Java SDK)

✅ **All new features from Python SDK v0.1.50 are now implemented in Java SDK v0.1.9**. This includes:
- ✅ Per-turn `usage` field on `AssistantMessage` (v0.1.50)
- ✅ `skills`, `memory`, `mcpServers` fields on `AgentDefinition` (v0.1.50)
- ✅ `tag`, `createdAt` fields on `SDKSessionInfo`; `fileSize` now nullable `Long` (v0.1.50)
- ✅ `getSessionInfo()` single-session metadata lookup (v0.1.50)
- ✅ `aiTitle` and `lastPrompt` support in session summary resolution (v0.1.50)
- ✅ ENTRYPOINT default-if-absent: `CLAUDE_CODE_ENTRYPOINT` can be overridden via `env` option (v0.1.50)
- ✅ Graceful subprocess shutdown: wait for process to exit before SIGTERM (v0.1.50)
- ✅ Removed System.setProperty calls for ENTRYPOINT from ClaudeSDK/ClaudeSDKClient (v0.1.50)

✅ **All new features from Python SDK v0.1.54 are now implemented in Java SDK v0.1.10**. This includes:
- ✅ `dontAsk` permission mode (v0.1.51)
- ✅ `SystemPromptFile` support for `--system-prompt-file` flag (v0.1.51)
- ✅ `TaskBudget` type and `--task-budget` CLI flag (v0.1.51)
- ✅ `disallowedTools`, `maxTurns`, `initialPrompt` fields on `AgentDefinition` (v0.1.51)
- ✅ `background`, `effort`, `permissionMode` fields on `AgentDefinition` (v0.1.54)
- ✅ `AgentDefinition.model` type relaxed from `AIModel` enum to `String` for full model IDs (v0.1.51)
- ✅ `errors` field on `ResultMessage` (v0.1.51)
- ✅ `modelUsage`, `permissionDenials`, `uuid` fields on `ResultMessage` (v0.1.51)
- ✅ `messageId`, `stopReason`, `sessionId`, `uuid` fields on `AssistantMessage` (v0.1.51)
- ✅ `toolUseId`, `agentId` fields on `ToolPermissionContext` (v0.1.52)
- ✅ `sessionId` option on `ClaudeAgentOptions` (v0.1.52)
- ✅ `getContextUsage()` method on `ClaudeSDKClient` (v0.1.52)
- ✅ `ContextUsageResponse` and `ContextUsageCategory` types (v0.1.52)
- ✅ `deleteSession()` and `forkSession()` session mutation APIs (v0.1.51)
- ✅ `ForkSessionResult` type (v0.1.51)
- ✅ Offset pagination in `listSessions()` (v0.1.51)
- ✅ Fix: omit `--setting-sources` flag when empty/unset (v0.1.53)
- ✅ Fix: send string prompt in `connect()` via `transport.write()` (v0.1.52/v0.1.53)
- ✅ Fix: skip non-JSON lines on CLI stdout to prevent buffer corruption (v0.1.51)
- ✅ Fix: filter `CLAUDECODE` env var from subprocess environment (v0.1.51)
- ✅ MCP: `isError` propagation from SDK tool results (v0.1.51)

✅ **All new features from Python SDK v0.1.58 are now implemented in Java SDK v0.1.11**. This includes:
- ✅ `auto` permission mode added to `PermissionMode` enum (v0.1.57)
- ✅ `excludeDynamicSections` field on `SystemPromptPreset` for cross-user prompt caching (v0.1.57)
- ✅ `excludeDynamicSections` wired through initialize request to CLI (v0.1.57)
- ✅ Fix: pass `--thinking` flag for adaptive/disabled instead of `--max-thinking-tokens` (v0.1.57)
- ✅ `maxResultSizeChars` field on `ToolAnnotations` for large MCP result support (v0.1.55)
- ✅ Forward `maxResultSizeChars` via `_meta` in tools/list JSONRPC response to bypass Zod stripping (v0.1.55)

✅ **All new features from Python SDK v0.2.82 are now implemented in Java SDK v0.1.16**. This includes:
- ✅ **`EffortLevel` enum** in `in.vidyalai.claude.sdk.types.config` (v0.2.82, PR #951). Mirrors Python's exported `EffortLevel` type alias (`"low"`, `"medium"`, `"high"`, `"xhigh"`, `"max"`). Available as a public API for downstream wrappers; `ClaudeAgentOptions.Builder.effort(EffortLevel)` overload added alongside the existing `String` setter. Backward-compatible — the `effort()` getter still returns `String`.
- ✅ **Stderr callback isolation** in `SubprocessCLITransport.handleStderr` (v0.2.82, PR #932). A `try/catch` around each `stderrCallback.accept(line)` invocation guarantees that a throwing callback no longer kills the read loop and silently drops subsequent lines. Outer-loop exceptions are now logged at `FINE` instead of being silently swallowed.
- ✅ **Hooks dispatch concurrency** documented on `ClaudeAgentOptions.hooks()` / `Builder.hooks(Map)` and `HookMatcher` Javadoc (v0.2.82, PR #956). Matchers registered on the same event are dispatched concurrently by the CLI — independent design required.
- ✅ N/A: `_swallow_done_exception` helper (v0.2.82, PR #931) — Python-asyncio-only failure mode (the "Exception in callback" warning when `Task.exception()` raises `CancelledError` from a done-callback). Java's `CompletableFuture` doesn't emit equivalent warnings; `TranscriptMirrorBatcher.drainAndReport` already catches all internal exceptions and `close()` wraps with `.exceptionally()`. A comment in `scheduleDrain()` documents this.
- ✅ N/A: `permission_suggestions` type tightening on `SDKControlPermissionRequest` (v0.2.82, PR #955) — the Java SDK types this field as `List<PermissionUpdate>`. (Updated 0.2.6: parsing is now lenient per entry, so one unrepresentable suggestion is skipped instead of failing the whole `can_use_tool` request.)
- ✅ N/A: `mcp>=1.23.0` dependency floor for GHSA-9h52-p55h-vw2f (v0.2.82, PR #927) — Python package metadata only; Java SDK uses its own JSON-RPC implementation for in-process SDK MCP tools.
- ✅ N/A: bundled CLI version constants (v0.1.81, v0.2.82) — Java SDK uses the system-installed CLI, no `_cli_version.py` equivalent.

✅ **All new features from Python SDK v0.1.80 are now implemented in Java SDK v0.1.15**. This includes:
- ✅ **`includeHookEvents` option** on `ClaudeAgentOptions` and **`HookEventMessage`** message type (v0.1.74). When the option is set the transport adds `--include-hook-events` and the CLI streams `system/hook_started` and `system/hook_response` envelopes; `MessageParser` routes them to `HookEventMessage` (added to the `Message` sealed interface) which exposes `subtype`, `hookEventName`, `sessionId`, `uuid`, and the full raw `data` map.
- ✅ **`"defer"` permission decision** + **`DeferredToolUse`** type on `ResultMessage` (v0.1.74). `PermissionDecision.DEFER` serializes to `"defer"`; `MessageParser.parseResultMessage` deserializes the `deferred_tool_use` payload into a `DeferredToolUse` record (`id` / `name` / `input`).
- ✅ **`strictMcpConfig` option** on `ClaudeAgentOptions` (v0.1.74). When `true` the transport adds `--strict-mcp-config` so the CLI ignores project / user / global / plugin MCP configs and uses only `mcpServers`.
- ✅ **`ToolPermissionContext` enrichment** (v0.1.74): `decisionReason`, `blockedPath`, `title`, `displayName`, `description`. `SDKControlPermissionRequest` carries them off the wire and `QueryHandler` forwards them into the context handed to `canUseTool`. The pre-enrichment 4-arg constructor is preserved.
- ✅ **`updatedToolOutput`** field on `PostToolUseHookSpecificOutput` (v0.1.74) for replacing any tool's output (built-ins included), in addition to the existing `updatedMCPToolOutput`. The 2-arg constructor is preserved.
- ✅ **`"xhigh"` effort level** documented on `ClaudeAgentOptions.effort()` and `AgentDefinition.effort` (v0.1.74). The field stays a `String` so callers can pass any future effort value; the Javadoc now includes `"xhigh"` as an Opus 4.7-specific level that falls back to `"high"` on other models.
- ✅ **JVM shutdown hook** in `SubprocessCLITransport` (v0.1.74). A static `ConcurrentHashMap.newKeySet()` tracks every spawned `Process`; a registered shutdown hook calls `destroy()` on each live child so they don't leak when the parent JVM exits before `close()`. Mirrors the Python `atexit` handler.
- ✅ **`api_error_status`** field on `ResultMessage` (v0.1.76) — surfaces the HTTP status (e.g. 429, 500, 529) of the failing API call when `isError=true`.
- ✅ **Permission suggestions deserialization** (v0.1.76): `permission_suggestions` already deserialize into `PermissionUpdate` instances via `PermissionUpdate.fromMap` (declared `@JsonCreator`) — Java was already correct here, the Python fix #920 brings parity to the Python side.
- ✅ **Actionable error after error result** in `QueryHandler.readMessages` (v0.1.77). Tracks `lastErrorResultText` while reading; when the read loop catches a `ProcessException` after a result with `is_error=true`, the synthetic `{"type":"error"}` message carries `"Claude Code returned an error result: <text>"` instead of the generic exit-code message. Resets on any non-result, non-`session_state_changed` traffic.
- ✅ **`"Skill"` deprecation in `allowed_tools`** (v0.1.77) — the Java SDK already directs callers to `skills(...)` / `skillsAll()`. Javadoc on `AgentDefinition.tools` notes the same deprecation as the Python SDK.
- ✅ **`created_at` head-buffer scan** in `Sessions.parseSessionInfoFromLite` (v0.1.74 fix #907) — `extractCreatedAtFromFirstLine(head)` now scans the entire head buffer, so sessions whose first record is a metadata-only entry (e.g. permission-mode) still report a `createdAt` from the next record's timestamp.
- ✅ N/A: bundled CLI version constants (v0.1.78-0.1.80) — Java SDK uses the system-installed CLI, no `_cli_version.py` equivalent.
- ✅ N/A: `close_receive_stream` `ResourceWarning` fix (v0.1.74) — Python anyio-specific resource lifecycle; Java's `BlockingQueue`-based message stream has no equivalent warning.
- ✅ N/A: trio nursery / receive-stream double-close fixes (v0.1.74) — Python/anyio-specific.

✅ **All new features from Python SDK v0.1.72 are now implemented in Java SDK v0.1.14**. This includes:
- ✅ **`sessionStoreFlush` option** on `ClaudeAgentOptions` with `SessionStoreFlushMode` enum (`BATCHED` / `EAGER`) (v0.1.72). `EAGER` zeroes the `TranscriptMirrorBatcher` thresholds so every enqueued frame schedules a background drain; `BATCHED` keeps the defaults (flush on `result` or 500-entry / 1 MiB overflow). Wired through `SessionResume.buildMirrorBatcher()` from both `ClaudeSDK.query(stream)` and `ClaudeSDKClient.connect()`.
- ✅ **Domain allowlist fields** on `SandboxNetworkConfig` (v0.1.71): `allowedDomains`, `deniedDomains`, `allowManagedDomainsOnly`, `allowMachLookup`. The pre-v0.1.71 5-arg constructor is preserved for backward compatibility (new fields default to `null`).
- ✅ N/A: `spawn_detached` stderr reader fix — Python/trio-specific (v0.1.70).
- ✅ N/A: `mcp>=1.19.0` dependency floor — Python package metadata only; Java SDK uses its own JSON-RPC implementation for in-process SDK MCP tools (v0.1.70).
- ✅ N/A: `ClaudeAgentOptions` field docstrings — Java equivalents are Javadoc and have always been present (v0.1.69).
- ✅ N/A: bundled CLI version constants — Java SDK uses the system-installed CLI (v0.1.69-0.1.72).

✅ **All new features from Python SDK v0.1.68 are now implemented in Java SDK v0.1.13**. This includes:
- ✅ **`SessionStore` adapter protocol** (v0.1.64): `SessionStore` interface with required `append`/`load` and optional `listSessions`/`listSessionSummaries`/`delete`/`listSubkeys` methods, plus probe flags (`implementsListSessions()`, etc.) so callers can detect optional capabilities without `instanceof`. Java exposes both synchronous and asynchronous (`CompletableFuture`) variants — adapters can override either; the unimplemented variant defaults to wrapping the implemented one (sync→async via configurable executor, async→sync via `.join()`).
- ✅ **Async SessionStore variants** with **configurable executor**: `appendAsync`/`loadAsync`/`listSessionsAsync`/`listSessionSummariesAsync`/`deleteAsync`/`listSubkeysAsync` default methods. Each has overloads that take an explicit `Executor` for per-call control. The default executor is configured globally via `SessionStoreExecutor.setDefault(Executor)`; the built-in default is one thread per task (`Thread.ofVirtual()` on Java 21+, a named daemon platform thread on 17-20). Adapters with native async clients (AWS SDK v2 async, R2DBC, Lettuce reactive) should override the `*Async` methods directly to avoid a thread hop. The mirror batcher and resume materializer call the `*Async` variants so async adapters preserve parallelism end-to-end.
- ✅ **SessionStore types** (v0.1.64): `SessionKey`, `SessionListSubkeysKey`, `SessionStoreEntry` (map-backed structural supertype), `SessionStoreListEntry`, `SessionSummaryEntry`, all in `in.vidyalai.claude.sdk.types.session`.
- ✅ **`InMemorySessionStore`** reference implementation for tests/dev with full conformance coverage (v0.1.64). Includes `InMemorySessionStore.filePathToSessionKey(filePath, projectsDir)` static helper for resolving paths back to keys.
- ✅ **`SessionSummary`** helpers — `foldSessionSummary()` and `summaryEntryToSdkInfo()` for incremental sidecar maintenance (v0.1.64).
- ✅ **SessionStore-backed APIs** (v0.1.64): `ClaudeSDK.listSessionsFromStore()`, `getSessionInfoFromStore()`, `getSessionMessagesFromStore()`, `listSubagentsFromStore()`, `getSubagentMessagesFromStore()`. Mirrors Python's `*_from_store` async functions as synchronous methods.
- ✅ **SessionStore-backed mutations** (v0.1.64): `ClaudeSDK.renameSessionViaStore()`, `tagSessionViaStore()`, `deleteSessionViaStore()`, `forkSessionViaStore()`. Internal fork transform refactored into `SessionMutations.buildForkLines()` so disk and store paths share the UUID-remap logic.
- ✅ **`projectKeyForDirectory()`** helper for deriving the SessionStore project key from a directory (v0.1.64).
- ✅ **`sessionStore` and `loadTimeoutMs` options** on `ClaudeAgentOptions` (v0.1.64). When `sessionStore` is set, the transport adds `--session-mirror` to the CLI command.
- ✅ **`MirrorErrorMessage`** message type for non-fatal `SessionStore.append()` failures (v0.1.64). Added to the `Message` sealed interface; the message parser dispatches the `mirror_error` subtype.
- ✅ **Runtime mirror integration** — `TranscriptMirrorBatcher` ports the Python batcher 1:1 (~100ms cadence, `MAX_PENDING_ENTRIES=500` / `MAX_PENDING_BYTES=1 MiB` thresholds, `MIRROR_APPEND_MAX_ATTEMPTS=3` retries with `[200ms, 800ms]` backoff, no retry on timeout). It coalesces frames per `filePath`, drops frames whose path falls outside `projectsDir` with a warning, and surfaces final-attempt failures via `onError` → `MirrorErrorMessage` (v0.1.64).
- ✅ **`SessionResume.materializeResumeSession()`** — loads from store, writes to a temp `CLAUDE_CONFIG_DIR` so the CLI subprocess can resume from local disk; copies `.credentials.json` (with `refreshToken` redacted), `.claude.json`, and user `settings.json` / `cowork_settings.json` (plugin declarations and `env.CLAUDE_CONFIG_DIR` stripped, v0.1.23); cleans up on disconnect with retry on transient Windows AV/indexer locks. Subagent transcripts and `.meta.json` sidecars are reconstructed when the store implements `listSubkeys`. Subpath safety check rejects empty / absolute / `..`-containing keys (v0.1.64).
- ✅ **`SessionResume.applyMaterializedOptions()`** — copies options with `CLAUDE_CONFIG_DIR` injected into env, `resume` set, `continueConversation` cleared (v0.1.64).
- ✅ **`SessionResume.buildMirrorBatcher()`** — constructs the batcher with the right `projectsDir` (temp dir if materialized, otherwise the effective config dir from env). Wired into both `ClaudeSDKClient.connect()` and the static `ClaudeSDK.query(stream)` path (v0.1.64).
- ✅ **`SessionStoreValidation.validate()`** — fail-fast pre-flight check called before subprocess spawn. Rejects `continueConversation + sessionStore` without `listSessions()`, and `sessionStore + enableFileCheckpointing` (v0.1.64).
- ✅ **`QueryHandler.setTranscriptMirrorBatcher()` / `reportMirrorError()`** — peels `transcript_mirror` frames off stdout (never yielded to consumers), enqueues them on the batcher, flushes before yielding `result` and again at end-of-stream / close. `reportMirrorError` enqueues a `mirror_error` system message into the consumer stream (v0.1.64).
- ✅ **`SessionImport.importSessionToStore()`** — local→store replay helper (Python's `import_session_to_store`). Streams the on-disk JSONL line-by-line and calls `store.append` in batches of 500 entries / 1 MiB. Recursively imports subagent transcripts and `.meta.json` sidecars when `includeSubagents=true`. Exposed via `ClaudeSDK.importSessionToStore()`.
- ✅ **`SessionStoreConformance` test harness** (Python's `session_store_conformance`) — public, framework-agnostic 14-contract suite at `in.vidyalai.claude.sdk.testing.SessionStoreConformance`. Runs against the bundled `InMemorySessionStore` in `SessionStoreConformanceTest` and is the recommended way for adapter authors to validate their own implementations. Uses plain `AssertionError` so it works under JUnit, TestNG, Spock, or a smoke `main()`.
- ✅ **`ServerToolUseBlock` / `ServerToolResultBlock` / `ServerToolName`** content blocks for server-side tools (advisor, web_search, web_fetch, code_execution, etc.) (v0.1.65). Added to the `ContentBlock` sealed interface; parser handles `server_tool_use` and `advisor_tool_result` types.
- ✅ **`ThinkingDisplay`** enum (`SUMMARIZED` / `OMITTED`) with `display` field on `ThinkingConfigAdaptive` and `ThinkingConfigEnabled`; transport forwards `--thinking-display` CLI flag (v0.1.65).
- ✅ **Drop `--debug-to-stderr` detection** in the transport stderr-pipe condition — prep for the CLI flag's removal (v0.1.65). The `StderrCallbackExample` was updated to drop the flag.
- ✅ **Permission mode docstrings** updated for `dontAsk` ("Deny anything not pre-approved by allow rules") and `auto` ("A model classifier approves or denies each tool call") (v0.1.65).
- ✅ **`ClaudeAgentOptions` field documentation** — Javadoc already present per Java conventions (v0.1.68).
- ✅ N/A: trio/sniffio dispatch — Python-asyncio specific (v0.1.66).
- ✅ N/A: bundled CLI version constant — Java SDK uses the system-installed CLI, no bundled-version constant to track.
- ✅ N/A: `s3_session_store.py`, `redis_session_store.py`, `postgres_session_store.py` reference adapters — these depend on heavyweight external Python clients (`boto3`, `redis-py`, `asyncpg`); the Java SDK ships only `InMemorySessionStore` and the `SessionStore` interface so adapter implementations remain external. The protocol shape is fully compatible — users can wrap AWS SDK / Lettuce / JDBC adapters at the call site, validate them with the bundled `SessionStoreConformance` harness, and override the `*Async` methods to plug in native non-blocking clients.

✅ **All new features from Python SDK v0.1.63 are now implemented in Java SDK v0.1.12**. This includes:
- ✅ Top-level `skills` option on `ClaudeAgentOptions` (`builder().skills(List)` and `.skillsAll()`) — auto-injects `Skill(name)` entries into `allowedTools` and defaults `settingSources` to user/project (v0.1.62)
- ✅ `skills` allowlist propagated via initialize control request so the CLI can filter loaded skills; older CLIs ignore the field (v0.1.62)
- ✅ Skill names validated before they reach `--allowedTools` — delimiters, wildcards, control characters, and never-matching shapes throw `IllegalArgumentException` at `connect()` (v0.2.129)
- ✅ `ClaudeSDK.listSubagents()` and `ClaudeSDK.getSubagentMessages()` helpers for reading subagent transcripts under `<project>/<sessionId>/subagents/` (v0.1.60)
- ✅ Recursive scan of nested subagent dirs (e.g. `subagents/workflows/<runId>/`) (v0.1.60)
- ✅ W3C distributed-trace context (`TRACEPARENT`/`TRACESTATE`) propagation to CLI subprocess — best-effort via reflection so OpenTelemetry remains an optional dependency (v0.1.60)
- ✅ `deleteSession()` cascades the sibling `<sessionId>/` subagent transcript directory (v0.1.60)
- ✅ Fix: pass `--setting-sources=` for empty list to disable filesystem settings (regression of v0.1.53 omit-when-empty behavior) (v0.1.60)
- ✅ N/A: bundled CLI version constant — Java SDK uses the system-installed CLI, no bundled-version constant to track

All features from Python SDK v0.1.49 and earlier were already implemented. This includes:
- ✅ `stop_reason` field added to `ResultMessage` (v0.1.45)
- ✅ Typed `McpServerStatus`, `McpServerInfo`, `McpToolInfo`, `McpToolAnnotations`, `McpStatusResponse` types (v0.1.45)
- ✅ `getMcpStatus()` now returns typed `McpStatusResponse` instead of raw Map (v0.1.45)
- ✅ `reconnectMcpServer(serverName)` method on `ClaudeSDKClient` (v0.1.45)
- ✅ `toggleMcpServer(serverName, enabled)` method on `ClaudeSDKClient` (v0.1.45)
- ✅ `stopTask(taskId)` method on `ClaudeSDKClient` (v0.1.45)
- ✅ Typed `TaskStartedMessage`, `TaskProgressMessage`, `TaskNotificationMessage` system message subclasses (v0.1.45)
- ✅ Session listing APIs: `listSessions()`, `getSessionMessages()` with full filesystem implementation (v0.1.45)
- ✅ Session listing types: `SDKSessionInfo`, `SessionMessage` (v0.1.45)
- ✅ `agent_id`/`agent_type` fields on `PreToolUseHookInput`, `PostToolUseHookInput`, `PostToolUseFailureHookInput`, `PermissionRequestHookInput` (v0.1.45)
- ✅ New control protocol types: `SDKControlMcpReconnectRequest`, `SDKControlMcpToggleRequest`, `SDKControlStopTaskRequest` (v0.1.45)
- ✅ Typed `RateLimitEvent` and `RateLimitInfo` types; `rate_limit_event` messages parsed into typed records (v0.1.49)
- ✅ `renameSession(sessionId, title)` and `tagSession(sessionId, tag)` session mutation APIs (v0.1.49)
- ✅ Reverted FGTS: removed auto-set of `CLAUDE_CODE_ENABLE_FINE_GRAINED_TOOL_STREAMING` env var (v0.1.49)
- ✅ Bug fix: string prompt stdin closed only after first result (already correct in Java SDK) (v0.1.46)
- ✅ Forward-compatible message parsing: unknown message types return null instead of throwing (v0.1.39)
- ✅ ThinkingConfig types (ThinkingConfigAdaptive, ThinkingConfigEnabled, ThinkingConfigDisabled)
- ✅ thinking field in ClaudeAgentOptions (takes precedence over deprecated maxThinkingTokens)
- ✅ effort option in ClaudeAgentOptions ("low", "medium", "high", "max")
- ✅ Agent definitions sent via initialize request (commit 8a7c0a7)
- ✅ MCP tool annotations support (commit 451f2f4)
- ✅ All hook events and enhanced hook types
- ✅ AssistantMessage.error field fix

---

## 1. CORE API PARITY ✅ 100%

### Core Entry Points

| Feature | Python | Java | Status |
|---------|--------|------|--------|
| One-shot queries | `query()` function | `ClaudeSDK.query()` | ✅ Full parity |
| Interactive client | `ClaudeSDKClient` class | `ClaudeSDKClient` class | ✅ Full parity |
| Client creation | `ClaudeSDKClient(options)` | `ClaudeSDK.createClient(options)` | ✅ Full parity |
| List sessions | `list_sessions()` | `ClaudeSDK.listSessions()` (3 overloads) | ✅ Full parity |
| Get session messages | `get_session_messages()` | `ClaudeSDK.getSessionMessages()` (3 overloads) | ✅ Full parity |
| List subagents | `list_subagents()` | `ClaudeSDK.listSubagents()` (2 overloads) | ✅ Full parity |
| Get subagent messages | `get_subagent_messages()` | `ClaudeSDK.getSubagentMessages()` (3 overloads) | ✅ Full parity |
| Rename session | `rename_session()` | `ClaudeSDK.renameSession()` (2 overloads) | ✅ Full parity |
| Tag session | `tag_session()` | `ClaudeSDK.tagSession()` (2 overloads) | ✅ Full parity |
| Convenience methods | N/A | `queryForText()`, `queryForResult()` | ✅ Java enhancement |

### ClaudeSDKClient Methods

| Method | Python | Java | Status |
|--------|--------|------|--------|
| Connect | `connect(prompt)` | `connect(prompt)` | ✅ |
| Send message | `query(prompt, session_id)` | `sendMessage(prompt)` / `query(prompt)` | ✅ |
| Receive all | `receive_messages()` | `receiveMessages()` | ✅ |
| Receive until result | `receive_response()` | `receiveResponse()` | ✅ |
| Interrupt | `interrupt()` | `interrupt()` | ✅ |
| Change model | `set_model(model)` | `setModel(model)` | ✅ |
| Change permissions | `set_permission_mode(mode)` | `setPermissionMode(mode)` | ✅ |
| Rewind files | `rewind_files(id)` | `rewindFiles(id)` | ✅ |
| Get MCP status | `get_mcp_status()` | `getMcpStatus()` (returns `McpStatusResponse`) | ✅ |
| Reconnect MCP server | `reconnect_mcp_server(name)` | `reconnectMcpServer(name)` | ✅ |
| Toggle MCP server | `toggle_mcp_server(name, enabled)` | `toggleMcpServer(name, enabled)` | ✅ |
| Stop task | `stop_task(task_id)` | `stopTask(taskId)` | ✅ |
| Get server info | `get_server_info()` | `getServerInfo()` | ✅ |
| Disconnect | `disconnect()` | `disconnect()` / `close()` | ✅ |
| Context manager | `async with` | `try-with-resources` | ✅ |
| Connection status | N/A | `isConnected()` | ✅ Java enhancement |

---

## 2. TYPE SYSTEM PARITY ✅ 100%

### Message Types

| Type | Python | Java | Status |
|------|--------|------|--------|
| Base message | `Message` union | `Message` sealed interface | ✅ |
| User message | `UserMessage` dataclass (with `tool_use_result`) | `UserMessage` record (with `tool_use_result`) | ✅ |
| Assistant message | `AssistantMessage` dataclass (with `user_message_uuid(s)`) | `AssistantMessage` record (with `userMessageUuid(s)`) | ✅ |
| System message | `SystemMessage` dataclass | `SystemMessage` record | ✅ |
| Init payload | `SystemInitData` TypedDict (+ `SystemInitMcpServer`, `SystemInitPlugin`, `SystemInitPluginError`) | `SystemInitData` record via `SystemMessage.initData()` (+ nested records) | ✅ |
| Fast mode literals | `FastModeState`, `FastModeDisabledReason` Literals | `FastModeState`, `FastModeDisabledReason` enums | ✅ |
| Task started message | `TaskStartedMessage` dataclass | `TaskStartedMessage` record | ✅ |
| Task progress message | `TaskProgressMessage` dataclass | `TaskProgressMessage` record | ✅ |
| Task notification message | `TaskNotificationMessage` dataclass | `TaskNotificationMessage` record | ✅ |
| Result message | `ResultMessage` dataclass (with `stop_reason`, `terminal_reason`, `origin`, `user_message_uuid(s)`) | `ResultMessage` record (with `stopReason`, `terminalReason`, `origin`, `userMessageUuid(s)`) | ✅ |
| Per-model usage | `ModelUsage` TypedDict | `ModelUsage` record (plus `raw()`) | ✅ |
| Stream event | `StreamEvent` dataclass (with `user_message_uuid(s)`) | `StreamEvent` record (with `userMessageUuid(s)`) | ✅ |
| Rate limit event | `RateLimitEvent` dataclass | `RateLimitEvent` record | ✅ |
| Rate limit info | `RateLimitInfo` dataclass | `RateLimitInfo` record | ✅ |
| Conversation reset | `ConversationResetMessage` dataclass | `ConversationResetMessage` record | ✅ |
| Message origin | `MessageOrigin` TypedDict | `MessageOrigin` record (plus `raw()`) | ✅ |
| Message origin kind | `MessageOriginKind` Literal | `MessageOriginKind` enum | ✅ |
| Task notification origin sub-kind | `TaskNotificationOriginSubkind` Literal | `TaskNotificationOriginSubkind` enum | ✅ |

**Java Enhancements:**
- `AssistantMessage.getTextContent()` - Convenience method
- `AssistantMessage.hasToolUse()` - Helper method
- `UserMessage.contentAsString()` - String conversion

### Content Block Types

| Type | Python | Java | Status |
|------|--------|------|--------|
| Base content | `ContentBlock` union | `ContentBlock` sealed interface | ✅ |
| Text block | `TextBlock` dataclass | `TextBlock` record | ✅ |
| Thinking block | `ThinkingBlock` dataclass | `ThinkingBlock` record | ✅ |
| Tool use block | `ToolUseBlock` dataclass | `ToolUseBlock` record | ✅ |
| Tool result block | `ToolResultBlock` dataclass | `ToolResultBlock` record | ✅ |

### Configuration Types

| Type | Python | Java | Status |
|------|--------|------|--------|
| Options class | `ClaudeAgentOptions` dataclass | `ClaudeAgentOptions` builder | ✅ |
| Permission mode | `PermissionMode` Literal | `PermissionMode` enum | ✅ |
| Hook events | `HookEvent` Literal | `HookEvent` enum | ✅ |
| AI models | String literals | `AIModel` enum | ✅ Java enhancement |
| System prompt preset | TypedDict | `SystemPromptPreset` class | ✅ |
| System prompt custom (with `snapshot`) | TypedDict | `SystemPromptCustom` record | ✅ |
| Tools preset | TypedDict | `ToolsPreset` class | ✅ |
| Thinking config (base) | Union type | `ThinkingConfig` sealed interface | ✅ |
| Thinking config adaptive | `ThinkingConfigAdaptive` TypedDict | `ThinkingConfigAdaptive` record | ✅ |
| Thinking config enabled | `ThinkingConfigEnabled` TypedDict | `ThinkingConfigEnabled` record | ✅ |
| Thinking config disabled | `ThinkingConfigDisabled` TypedDict | `ThinkingConfigDisabled` record | ✅ |
| Effort level | `EffortLevel` Literal/TypeAlias | `EffortLevel` enum | ✅ |

### Permission System (8 types)

| Type | Python | Java | Status |
|------|--------|------|--------|
| Permission result | Union type | `PermissionResult` sealed interface | ✅ |
| Allow result | `PermissionResultAllow` | `PermissionResultAllow` record | ✅ |
| Deny result | `PermissionResultDeny` | `PermissionResultDeny` record | ✅ |
| Permission update | `PermissionUpdate` | `PermissionUpdate` record | ✅ |
| Permission context | `ToolPermissionContext` | `ToolPermissionContext` record | ✅ |
| Callback function | `CanUseTool` callable | `CanUseTool` functional interface | ✅ |
| Permission behavior | `PermissionBehavior` | `PermissionBehavior` enum | ✅ |
| Permission rule value | `PermissionRuleValue` | `PermissionRuleValue` enum | ✅ |

### Hook System (38 types)

| Type | Python | Java | Status |
|------|--------|------|--------|
| Hook input (base) | `HookInput` union (`BaseHookInput` with `prompt_id`, `effort`) | `HookInput` sealed interface (`promptId()`, `effort()`) | ✅ |
| Hook effort | `HookEffort` TypedDict | `HookEffort` record | ✅ |
| Background task summary | `BackgroundTaskSummary` TypedDict | `BackgroundTaskSummary` record | ✅ |
| Session cron summary | `SessionCronSummary` TypedDict | `SessionCronSummary` record | ✅ |
| PreToolUse input | `PreToolUseHookInput` (with tool_use_id) | `PreToolUseHookInput` (with toolUseId) | ✅ |
| PostToolUse input | `PostToolUseHookInput` (with tool_use_id, duration_ms) | `PostToolUseHookInput` (with toolUseId, durationMs) | ✅ |
| PostToolUseFailure input | `PostToolUseFailureHookInput` (with duration_ms) | `PostToolUseFailureHookInput` record (with durationMs) | ✅ |
| UserPromptSubmit input | `UserPromptSubmitHookInput` | `UserPromptSubmitHookInput` record | ✅ |
| Stop input | `StopHookInput` (with last_assistant_message, background_tasks, session_crons) | `StopHookInput` record (with lastAssistantMessage, backgroundTasks, sessionCrons) | ✅ |
| SubagentStop input | `SubagentStopHookInput` (with agent_id, agent_transcript_path, agent_type, last_assistant_message, background_tasks, session_crons) | `SubagentStopHookInput` (with agentId, agentTranscriptPath, agentType, lastAssistantMessage, backgroundTasks, sessionCrons) | ✅ |
| SubagentStart input | `SubagentStartHookInput` | `SubagentStartHookInput` record | ✅ |
| PreCompact input | `PreCompactHookInput` | `PreCompactHookInput` record | ✅ |
| Notification input | `NotificationHookInput` | `NotificationHookInput` record | ✅ |
| PermissionRequest input | `PermissionRequestHookInput` | `PermissionRequestHookInput` record | ✅ |
| Hook matcher | `HookMatcher` (with `timeout`, `on_failure`) | `HookMatcher` record (with `timeoutSeconds`, `onFailure`) | ✅ |
| Hook failure policy | `on_failure: Literal["continue", "block"]` | `HookOnFailure` enum | ✅ |
| Hook output | `HookJSONOutput` | `HookOutput` class | ✅ |
| Hook context | `HookContext` | `HookContext` record | ✅ |
| Hook specific output (base) | `HookSpecificOutput` union (21 members) | `HookSpecificOutput` sealed interface (21 permitted records) | ✅ |
| PreToolUse specific output | With additionalContext | With additionalContext | ✅ |
| PostToolUse specific output | With additionalContext, updatedMCPToolOutput | With additionalContext, updatedMCPToolOutput | ✅ |
| PostToolUseFailure specific output | `PostToolUseFailureHookSpecificOutput` | `PostToolUseFailureHookSpecificOutput` | ✅ |
| UserPromptSubmit specific output | `UserPromptSubmitHookSpecificOutput` (with sessionTitle, suppressOriginalPrompt) | `UserPromptSubmitHookSpecificOutput` (with sessionTitle, suppressOriginalPrompt) | ✅ |
| SessionStart specific output | `SessionStartHookSpecificOutput` | `SessionStartHookSpecificOutput` | ✅ |
| UserPromptExpansion / PostToolBatch / Stop / SubagentStop specific outputs | `*HookSpecificOutput` TypedDicts | `*HookSpecificOutput` records | ✅ |
| PermissionDenied / PreModelSwitch / PostModelSwitch specific outputs | `*HookSpecificOutput` TypedDicts | `*HookSpecificOutput` records | ✅ |
| Elicitation / ElicitationResult specific outputs | `*HookSpecificOutput` TypedDicts (`action` Literal) | `*HookSpecificOutput` records (`ElicitationAction` enum) | ✅ |
| CwdChanged / FileChanged / WorktreeCreate / MessageDisplay specific outputs | `*HookSpecificOutput` TypedDicts | `*HookSpecificOutput` records | ✅ |
| Notification specific output | `NotificationHookSpecificOutput` | `NotificationHookSpecificOutput` | ✅ |
| SubagentStart specific output | `SubagentStartHookSpecificOutput` | `SubagentStartHookSpecificOutput` | ✅ |
| PermissionRequest specific output | `PermissionRequestHookSpecificOutput` | `PermissionRequestHookSpecificOutput` | ✅ |

### MCP Server Types (5 types)

| Type | Python | Java | Status |
|------|--------|------|--------|
| Server config (base) | `McpServerConfig` union | `McpServerConfig` interface | ✅ |
| Stdio config | `McpStdioServerConfig` | `StdioMcpServerConfig` class | ✅ |
| SSE config | `McpSSEServerConfig` | `SseMcpServerConfig` class | ✅ |
| HTTP config | `McpHttpServerConfig` | `HttpMcpServerConfig` class | ✅ |
| SDK config | `McpSdkServerConfig` | `McpSdkServerConfig` class | ✅ |
| SDK tool | `SdkMcpTool[T]` generic | `SdkMcpTool<T>` generic | ✅ |

### Sandbox Types (11 types)

| Type | Python | Java | Status |
|------|--------|------|--------|
| Sandbox settings | `SandboxSettings` TypedDict | `SandboxSettings` class | ✅ |
| Network config | `SandboxNetworkConfig` TypedDict | `SandboxNetworkConfig` class | ✅ |
| TLS termination | `SandboxTlsTerminateConfig` TypedDict | `SandboxTlsTerminateConfig` record | ✅ |
| Filesystem | `SandboxFilesystemConfig` TypedDict | `SandboxFilesystemConfig` record | ✅ |
| Credentials | `SandboxCredentialsConfig`, `SandboxCredentialFileEntry`, `SandboxCredentialEnvVarEntry`, `SandboxAwsPair`, `SandboxSigv4Config` TypedDicts | Records of the same names, `Literal`s as enums | ✅ |
| Ripgrep | `SandboxRipgrepConfig` TypedDict | `SandboxRipgrepConfig` record | ✅ |
| Ignore violations | `SandboxIgnoreViolations` alias for `dict[str, list[str]]` | `SandboxIgnoreViolations` record serialized as the bare map | ✅ |

### Exception Types (7 exceptions)

| Exception | Python | Java | Status |
|-----------|--------|------|--------|
| Base exception | `ClaudeSDKError` | `ClaudeSDKException` | ✅ |
| Connection error | `CLIConnectionError` | `CLIConnectionException` | ✅ |
| CLI not found | `CLINotFoundError` | `CLINotFoundException` | ✅ |
| Process error | `ProcessError` | `ProcessException` | ✅ |
| Error result | `ResultError` | `ResultException` | ✅ |
| JSON decode error | `CLIJSONDecodeError` | `CLIJSONDecodeException` | ✅ |
| Message parse error | `MessageParseError` | `MessageParseException` | ✅ |

Java additionally has `QueryFailedException`, which has no Python counterpart:
Python's `query()` is a generator that yields every message before raising, so
nothing is lost when a run ends in an error result. Java's collecting
`ClaudeSDK.query(...)` must either return a list or throw, so it throws this
instead — carrying the messages it gathered, with the `ResultException` as its
cause.

**Total Type Count:** 80+ types with 100% parity

---

## 3. MCP (MODEL CONTEXT PROTOCOL) PARITY ✅ 100%

> **Tool-failure reporting** in the in-process SDK MCP server matches Python:
> arguments are validated against a tool's declared `inputSchema` before the
> handler runs, a schema that is not valid JSON Schema makes the tool
> uncallable, and an unknown tool, a handler that throws and a schema-invalid
> call are all reported as `isError` results rather than JSON-RPC errors. See
> §7 for what is left.

### MCP Features

| Feature | Python | Java | Status |
|---------|--------|------|--------|
| In-process MCP servers | ✅ `create_sdk_mcp_server()` | ✅ `ClaudeSDK.createSdkMcpServer()` | ✅ |
| External MCP servers | ✅ stdio/SSE/HTTP configs | ✅ stdio/SSE/HTTP configs | ✅ |
| Tool decorator | ✅ `@tool` decorator | ✅ `@Tool` annotation | ✅ |
| Tool builder API | ✅ `SdkMcpTool.create()` | ✅ `SdkMcpTool.create()` / builder | ✅ |
| Reflection-based tools | ✅ From decorated functions | ✅ From annotated methods | ✅ |
| Mixed servers | ✅ SDK + external | ✅ SDK + external | ✅ |
| Tool result types | ✅ Text/error/image | ✅ Text/error/image | ✅ |
| Async tool handlers | ✅ `async def` | ✅ `CompletableFuture` | ✅ |

---

## 4. CONFIGURATION OPTIONS PARITY ✅ 100%

All 37+ configuration options are implemented with 100% parity:

| Option Category | Python | Java | Status |
|----------------|--------|------|--------|
| **Tool configuration** (3 options) | ✅ | ✅ | ✅ |
| **System prompt** (1 option) | ✅ | ✅ | ✅ |
| **Model selection** (3 options) | ✅ | ✅ | ✅ |
| **Thinking configuration** (2 options) | ✅ | ✅ | ✅ |
| **MCP servers** (1 option) | ✅ | ✅ | ✅ |
| **Permission control** (4 options, incl. `askWhenAutoModeCannotCheck`) | ✅ | ✅ | ✅ |
| **Session management** (5 options, incl. `resumeSessionAt` / `resumeDropsTurn`) | ✅ | ✅ | ✅ |
| **Resource limits** (4 options) | ✅ | ✅ | ✅ |
| **Environment** (5 options, incl. `clientApp`) | ✅ | ✅ | ✅ |
| **Hooks** (1 option) | ✅ | ✅ | ✅ |
| **Agents** (1 option) | ✅ | ✅ | ✅ |
| **Sandbox** (1 option) | ✅ | ✅ | ✅ |
| **Plugins** (1 option) | ✅ | ✅ | ✅ |
| **Advanced features** (8 options, incl. `forwardSubagentText`, `verbatimPrompts`, `waitForBackgroundAgents`) | ✅ | ✅ | ✅ |
| **Callbacks** (1 option) | ✅ | ✅ | ✅ |

**Total: 40+ configuration options - 100% parity**

---

## 5. EXAMPLES PARITY ✅ 100%

### All Examples Implemented

| Example | Python | Java | Status |
|---------|--------|------|--------|
| Quick start | ✅ `quick_start.py` | ✅ `QuickStart.java` | ✅ |
| Multi-turn conversations | ✅ `streaming_mode.py` | ✅ `MultiTurnConversation.java` | ✅ |
| Tool usage | ✅ Covered in multiple | ✅ `ToolUsage.java` | ✅ |
| Permission callbacks | ✅ `tool_permission_callback.py` | ✅ `PermissionCallbacks.java` | ✅ |
| MCP tools | ✅ `mcp_calculator.py` | ✅ `McpServer.java` | ✅ |
| Hooks | ✅ `hooks.py` | ✅ `Hooks.java` | ✅ |
| Streaming events | ✅ `include_partial_messages.py` | ✅ `StreamingEvents.java` | ✅ |
| Error handling | ✅ Covered in docs | ✅ `ErrorHandling.java` | ✅ |
| Advanced features | ✅ Multiple files | ✅ `AdvancedFeatures.java` | ✅ |
| **Tools configuration** | ✅ `tools_option.py` | ✅ `ToolsConfigurationExample.java` | ✅ **NEW** |
| **Max budget** | ✅ `max_budget_usd.py` | ✅ `MaxBudgetExample.java` | ✅ **NEW** |
| **Setting sources** | ✅ `setting_sources.py` | ✅ `SettingSourcesExample.java` | ✅ **NEW** |
| **Stderr callback** | ✅ `stderr_callback_example.py` | ✅ `StderrCallbackExample.java` | ✅ **NEW** |
| **Plugins** | ✅ `plugin_example.py` | ✅ `PluginsExample.java` | ✅ |
| Agents | ✅ `agents.py` | ✅ `AgentsExample.java` | ✅ |
| System prompts | ✅ `system_prompt.py` | ✅ `SystemPromptExample.java` | ✅ |
| Filesystem agents | ✅ `filesystem_agents.py` | ✅ `FilesystemAgentsExample.java` | ✅ |
| Include partial messages | ✅ `include_partial_messages.py` | ✅ `IncludePartialMessagesExample.java` | ✅ |
| **Large agents** | ✅ e2e tests in `test_agents_and_settings.py` | ✅ `LargeAgentsExample.java` | ✅ **NEW** |
| **Skills option** | ✅ Documented in `types.py` | ✅ `SkillsExample.java` | ✅ **NEW** |
| **Subagent transcripts** | ✅ Public helpers in `__init__.py` | ✅ `SubagentTranscriptExample.java` | ✅ **NEW** |
| **Truncating resume** | ✅ `e2e-tests/test_truncating_resume.py` | ✅ `TruncatingResumeExample.java` | ✅ **NEW** |
| **Message origin / conversation reset** | ✅ `e2e-tests/test_message_origin.py`, `test_conversation_reset.py` | ✅ `MessageOriginExample.java` | ✅ **NEW** |
| **Forward subagent text** | ✅ `e2e-tests/test_forward_subagent_text.py` | ✅ `ForwardSubagentTextExample.java` | ✅ **NEW** |
| **Typed error results** | ✅ `e2e-tests/test_error_results.py` | ✅ `ErrorHandling.java` (`errorResultMessages()`) | ✅ |
| **`canUseTool` with a string prompt** | ✅ `e2e-tests/test_tool_permissions.py` | ✅ `PermissionCallbacks.java` (`oneShotStringPrompt()`) | ✅ |
| **Subagent session reads** | ✅ `e2e-tests/test_subagent_session_reads.py` | ✅ `SubagentTranscriptExample.java` | ✅ |
| **Parallel tool session reads** | ✅ `e2e-tests/test_parallel_tool_session_reads.py` | ✅ `ParallelToolSessionReadsExample.java` | ✅ **NEW** |
| **Verbatim prompts** | ✅ `e2e-tests/test_verbatim_prompts.py` | ✅ `VerbatimPromptsExample.java` | ✅ **NEW** |
| **Follow-up turn after a background subagent (run end)** | ✅ `e2e-tests/test_run_end.py` | ✅ `BackgroundAgentHooksExample.java` | ✅ **NEW** |
| **System prompt `snapshot`** | ✅ README "System Prompt" | ✅ `SystemPromptExample.java` (`snapshotOff()`), README "System Prompt" | ✅ |
| Trio async | ✅ `streaming_mode_trio.py` | N/A (Java uses threads) | N/A |
| IPython interactive | ✅ `streaming_mode_ipython.py` | N/A (Java nature) | N/A |

**Python Examples: 16 files**
**Java Examples: 32 files** (covers all functionality plus additional examples)
**Coverage: 100%** - All Python SDK features have Java examples, plus additional Java-specific examples

---

## 6. TEST COVERAGE PARITY ✅ 100%

### Test Areas

| Test Area | Python | Java | Status |
|-----------|--------|------|--------|
| Integration tests | ✅ `test_integration.py` | ✅ `IntegrationTest.java` | ✅ |
| Client tests | ✅ `test_streaming_client.py` | ✅ `StreamingClientTest.java` | ✅ |
| Options/config tests | ✅ Covered | ✅ `ClaudeAgentOptionsTest.java` | ✅ |
| Message parser | ✅ `test_message_parser.py` | ✅ `MessageParserTest.java` | ✅ |
| Type tests | ✅ `test_types.py` | ✅ `TypesTest.java` + `AdditionalTypesTest.java` | ✅ |
| Transport tests | ✅ `test_transport.py` | ✅ `SubprocessCLITransportTest.java` | ✅ |
| Buffering tests | ✅ `test_subprocess_buffering.py` | ✅ `SubprocessBufferingTest.java` | ✅ |
| Callback tests | ✅ `test_tool_callbacks.py` | ✅ `CallbacksTest.java` | ✅ |
| MCP tests | ✅ `test_sdk_mcp_integration.py` | ✅ `SdkMcpTest.java` | ✅ |
| Exception tests | ✅ `test_errors.py` | ✅ `ExceptionsTest.java` | ✅ |

**Python Tests: 22 files (12 unit + 10 e2e)**
**Java Tests: 11 files** (equivalent coverage)
**Coverage: 100%** - All functionality tested

---

## 7. IMPLEMENTATION DIFFERENCES

### Language-Specific Adaptations (Idiomatic & Appropriate)

| Aspect | Python | Java | Assessment |
|--------|--------|------|------------|
| **Async model** | `async/await` (asyncio/trio) | Blocking I/O on virtual threads (Java 21+) or daemon platform threads (17-20) | ✅ Idiomatic |
| **Type system** | Union types, Literal | Sealed interfaces, enums | ✅ Idiomatic |
| **Data structures** | `@dataclass` | `record` | ✅ Idiomatic |
| **Pattern matching** | `isinstance()` checks | `switch` expressions | ✅ Idiomatic |
| **Resource management** | `async with` | `try-with-resources` | ✅ Idiomatic |
| **Callbacks** | Async functions | `CompletableFuture` | ✅ Idiomatic |
| **Iterators** | `AsyncIterator` | `Iterator` (blocking) | ✅ Idiomatic |
| **Builder pattern** | Dataclass constructor | Builder pattern | ✅ Idiomatic |
| **Nullability** | Optional type hints | `@Nullable` annotations | ✅ Idiomatic |
| **Collections** | `list`, `dict` | `List`, `Map` | ✅ Idiomatic |
| **Generics** | `Generic[T]` | `<T>` | ✅ Idiomatic |
| **String paths** | `str | Path` union | Overloaded methods | ✅ Idiomatic |

### Design Enhancements in Java

| Enhancement | Description | Assessment |
|-------------|-------------|------------|
| **Convenience methods** | `queryForText()`, `queryForResult()` | ✅ Good addition |
| **Helper methods** | `getTextContent()`, `hasToolUse()`, `contentAsString()` | ✅ Good addition |
| **Connection status** | `isConnected()` method | ✅ Good addition |
| **AI model enum** | Type-safe model constants | ✅ Good addition |
| **Builder pattern** | Fluent configuration API | ✅ Idiomatic Java |
| **Method overloading** | Multiple signatures for flexibility | ✅ Idiomatic Java |

### Known Behavioral Divergences

| Area | Python | Java | Assessment |
|------|--------|------|------------|
| **SDK-MCP unknown tool** | A successful `tools/call` response with `isError: true` (`Tool 'x' not found`) | Same | ✅ Aligned (0.1.25). Previously a JSON-RPC `-32601`, argued from the specification's error-handling section. Python's classification wins on the practical point: an `isError` result reaches the model, a JSON-RPC error does not. |
| **SDK-MCP malformed `inputSchema`** | `jsonschema` raises `SchemaError`; the call is an `isError` result and the handler does not run | Same, with clearer text | ⚠️ Aligned in classification, different wording. Java checks each schema against its dialect's meta-schema at construction and reports `Tool 'x' has an inputSchema this server cannot use...`, deliberately *not* prefixed `Input validation error:` — a broken schema is a server defect the model cannot route around, and telling it to fix its arguments invites an endless retry. |
| **SDK-MCP server-initiated traffic** | Notifications are dropped; requests (roots, sampling, elicitation) are refused `-32601` | No path for a server to initiate anything | ⚠️ Structural. The Java SPI is request-in/response-out, so progress notifications, sampling and elicitation from a server have nowhere to go. Not reachable through `SdkMcpServer`, which never initiates. |
| **SDK-MCP invalid arguments** | Validated against `inputSchema`; `Input validation error: ...` as an `isError` result, handler not called | Same | ✅ Aligned (0.1.24). Previously Java did not validate at all, so bad arguments reached the handler and surfaced as a leaked `ClassCastException`/NPE. |
| **stdin-close wait** | No timeout; bounded between turns by `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` | Same | ✅ Aligned (Python v0.2.160 sync). Java previously kept a 60s `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` cap on the wait that Python dropped in #731. |
| **Client app label** | `client_app` sets `CLAUDE_AGENT_SDK_CLIENT_APP`; with none set, a label is derived from the installed distribution for the bundled CLI only (gated off for every current CLI) | `clientApp` sets the same variable; nothing is derived | ⚠️ Structural. Java ships no bundled CLI, the only case Python derives for. Both drop an inherited `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP`. |
| **Windows CLI discovery with the batch-CLI opt-in** | No opt-in exists; only `claude.exe` is found | Same without the opt-in. With `allowUnsafeWindowsBatchCli(true)`, `claude.cmd`/`claude.bat` is found as a last resort (absolute `PATH` entries only) | ⚠️ Intentional (Python v0.2.182 sync). Keeps auto-discovery for callers who already accepted the batch-CLI risk. |
| **SDK-MCP handler exception** | `isError` result carrying the exception text | Same | ✅ Aligned (0.1.24). Previously a JSON-RPC `-32603`, which the CLI degraded into an `isError` result prefixed `Tool invocation failed: `. |

### Deliberate differences found by the 0.2.6 audit

Everything else the 2026-11-16 audit found was fixed. These differences remain on purpose:

| Area | Python | Java | Why |
|------|--------|------|-----|
| **`user` option** | Runs the CLI as that OS user | `connect()` throws `CLIConnectionException`; the builder method is deprecated | N/A: `ProcessBuilder` cannot switch users. Failing beats silently running as the JVM's user. |
| **`extra_args` blank value** | `None` = bare flag, `""` = `--flag ""` | `null` or a blank value = bare flag | `Map.of` cannot hold `null`, so `""` was always Java's bare-flag spelling. |
| **Negative thinking budget** | Accepted | `ThinkingConfigEnabled` rejects it (0 is accepted, as in Python) | A negative budget has no meaning. |
| **Task / hook-event / mirror-error messages** | Subclasses of `SystemMessage` | Sibling records in the sealed `Message` hierarchy; `instanceof SystemMessage` is false. `type()` is `"system"`, with `subtype()` and `data()` | Records cannot extend. |
| **Message parsing, lenient side** | Raises on a missing required block field, a malformed `deferred_tool_use`, a user message without `content`, `"type": ""` | Missing block fields read `null`; a malformed deferral is dropped (missing `input` = `{}`); `content` reads `null`; `"type": ""` is skipped | A partly malformed frame keeps the stream readable instead of ending it. |
| **Message parsing, strict side** | A wrong-typed value on a required field is passed through | `MessageParseException` | The typed record cannot hold it; failing with a clear message beats a silent `null`. |
| **`errors` as a bare string** | Kept as a string | Wrapped in a one-element list | Tolerates older emitters; `errors()` is a `List`. |
| **Unrepresentable permission suggestion** | Raw strings passed through | Skipped (FINE log); the callback still runs | `PermissionUpdate` is typed. `PermissionUpdateDestination.CLI_ARG` was added so the TS SDK's `cliArg` is not skipped. |
| **`HookInput.raw()`** | The hook gets the raw dict | The typed record plus `raw()`; `raw()` is empty for an input built by hand | Typed inputs are the Java API; `raw()` reaches unmodelled keys. |
| **SDK-MCP schema map vs shorthand** | A dict is a schema only when it has a string `type` *and* `properties`; anything else is the `{name: type}` shorthand | Only a map whose values are all Java types (`Class`, `Type`, `TypeReference`) is the shorthand; any other map is published as written, with `"type": "object"` added when it has no `type`, and a warning when it has no JSON Schema keyword at all | Python's rule would rewrite valid schemas without a top-level `type` (`properties`-only, `anyOf`) and `Map.of("type", "object")` into tools taking arguments named after the schema keywords. |
| **SDK-MCP unknown method** | `-32602` (mcp library behavior) | `-32601` | `-32601` is the JSON-RPC code for an unknown method. |
| **SDK-MCP lenient JSON-RPC** | Rejects a missing `jsonrpc`, a non-integer id, `initialize` with `params: {}` | Accepts them | Harmless leniency toward the CLI. |
| **SDK-MCP protocol versions** | Echoes 2024-11-05, 2025-03-26, 2025-06-18, 2025-11-25 | Offers 2024-11-05, 2025-06-18, 2025-11-25 | 2025-03-26 requires receiving JSON-RPC batches, which this server does not implement. |
| **`@Tool` POJO parameters** | n/a (type hints) | A record gets a nested object schema; a POJO is `{type: object}`, bound by Jackson | Jackson decides a bean's properties; records are the way to get a nested schema. |
| **`simpleHash`** | Hashes code points | Hashes UTF-16 units | The CLI (JS) uses `charCodeAt`; only non-BMP characters in paths over 200 chars differ, and the prefix fallback tolerates a mismatch. |
| **Session field extraction** | Accepts only `":"` / `": "` around the colon | Any whitespace | Never produces wrong data. |
| **Fork line splitting** | `splitlines()` (also U+2028, U+0085) | `\n` / `\r` only | JSONL lines end in `\n`. |
| **Invalid UTF-8 transcript** | Raises `UnicodeDecodeError` | Treated as not found | Matches how other unreadable files are handled. |
| **Control traffic during the pre-result mirror flush** | The reader blocks on the flush before each result, so control responses and the CLI's requests wait (up to the flush bound) | The reader keeps reading; the result and later messages are held in order until the flush completes, while control frames are handled at once. Same guarantees: result after the store has the turn, mirror errors first, stdout order (0.2.7) | ✅ Java enhancement. Python's control calls can time out behind a slow store; Java's don't. A `canUseTool`/hook callback can run while earlier messages are still held. |
| **Naive timestamps in the summary fold** | Read in the host's local time | Read as UTC | Results don't depend on the machine; the CLI always writes `Z`. |
| **Non-object lines on import** | Passed to `append` | Skipped with a warning | `SessionStoreEntry` is a map. |
| **Non-object `transcript_mirror` entries** | Passed to the batcher and on to `append` | Skipped with a warning; object entries in the same frame are still mirrored | `SessionStoreEntry` is a map, so the typed `SessionStore` API cannot carry them. The CLI writes transcript lines as objects. |

---

## 8. FEATURE COMPLETENESS ANALYSIS

### ✅ Core Features: 100% Parity

- [x] One-shot queries (`query()`)
- [x] Interactive conversations (`ClaudeSDKClient`)
- [x] Multi-turn conversations
- [x] Message streaming
- [x] Partial message updates (StreamEvent)
- [x] Session management (continue, resume, fork)
- [x] Interrupt capability
- [x] Dynamic model switching
- [x] Dynamic permission mode changes
- [x] File checkpointing and rewinding
- [x] Server info retrieval

### ✅ Tool & MCP Features: 100% Parity

- [x] In-process SDK MCP servers
- [x] External MCP servers (stdio, SSE, HTTP)
- [x] Mixed SDK + external servers
- [x] Tool decorators/annotations (`@tool` / `@Tool`)
- [x] Programmatic tool creation (builders)
- [x] Reflection-based tool discovery
- [x] Tool permission callbacks
- [x] Tool input modification
- [x] Tool result types (text, error, image)
- [x] Async tool handlers

### ✅ Permission System: 100% Parity

- [x] Permission modes (default, acceptEdits, plan, bypassPermissions)
- [x] Permission callbacks (`can_use_tool` / `canUseTool`)
- [x] Permission results (allow/deny)
- [x] Tool input modification
- [x] Permission rule updates
- [x] Permission context passing
- [x] Permission suggestions from CLI

### ✅ Hook System: 100% Parity

- [x] All 10 hook events (PreToolUse, PostToolUse, PostToolUseFailure, UserPromptSubmit, Stop, SubagentStop, SubagentStart, PreCompact, Notification, PermissionRequest)
- [x] Enhanced hook input types with new fields (tool_use_id, agent_id, agent_transcript_path, agent_type, prompt_id, effort, duration_ms, last_assistant_message, background_tasks, session_crons)
- [x] Enhanced hook output types with new fields (additionalContext, updatedMCPToolOutput, sessionTitle, suppressOriginalPrompt)
- [x] Typed outputs for SessionStart, UserPromptExpansion, PostToolBatch, Stop, SubagentStop, PermissionDenied, Pre/PostModelSwitch, Elicitation, ElicitationResult, CwdChanged, FileChanged, WorktreeCreate and MessageDisplay
- [x] Hook matchers with patterns
- [x] Hook callbacks
- [x] Hook-specific outputs for all event types
- [x] Hook context passing
- [x] Multiple hooks per event
- [x] Async hook execution

### ✅ Configuration: 100% Parity

- [x] All 37+ configuration options
- [x] Thinking configuration (thinking, effort)
- [x] System prompts (string, preset, custom, file; `snapshot`)
- [x] Tool configuration (array, preset, filtering)
- [x] Model selection with fallback
- [x] Resource limits (turns, budget, buffer, thinking)
- [x] Working directory and environment
- [x] Sandbox configuration
- [x] Network isolation
- [x] Agent definitions
- [x] Plugin support
- [x] Structured output format
- [x] Beta feature flags

### ✅ Error Handling: 100% Parity

- [x] All 7 exception types
- [x] Exception hierarchy
- [x] Error metadata (exit codes, stderr, data)
- [x] Typed error results (`ResultException` payload: subtype, errors, result,
      API status, terminal reason, session id)
- [x] Exception type and payload preserved through the message-stream iterator
- [x] Connection error handling
- [x] Process error handling
- [x] JSON parsing errors
- [x] Message parsing errors

### ✅ Transport Layer: 100% Parity

- [x] Transport interface abstraction
- [x] Subprocess CLI transport
- [x] Bidirectional I/O (stdin/stdout)
- [x] JSON message parsing
- [x] Process lifecycle management
- [x] Buffer size configuration
- [x] Graceful shutdown
- [x] Error handling

---

## 9. DEPENDENCY COMPARISON

| Aspect | Python | Java |
|--------|--------|------|
| **Core dependencies** | anyio, typing_extensions, mcp | Jackson, JSpecify |
| **Test dependencies** | pytest, pytest-asyncio | JUnit 5, AssertJ, Mockito |
| **Type checking** | mypy | Java compiler + JSpecify |
| **JSON processing** | Built-in json + dataclasses | Jackson (more powerful) |
| **Async runtime** | asyncio/trio (explicit) | Virtual threads on Java 21+, platform threads on 17-20 (implicit) |
| **CLI bundling** | ✅ CLI bundled in wheel | ❌ CLI must be installed separately |

**Key Difference:** Python SDK bundles Claude Code CLI, Java requires separate installation.

---

## 10. CODE QUALITY METRICS

Measured on 2026-12-15 against Java 0.2.9 and Python commit `fbab8c5`. Line counts are raw `wc -l` totals, comments and Javadoc included; Python's bundled CLI is excluded.

| Metric | Python | Java |
|--------|--------|------|
| **Main source LOC** | ~14,900 LOC | ~34,400 LOC |
| **Test LOC** | ~32,100 LOC | ~39,800 LOC |
| **Example LOC** | ~3,400 LOC | ~6,800 LOC |
| **Source files** | 27 | 221 |
| **Type definitions** | 160 (top-level classes and aliases in `types.py`) | 180 (files under `types/`) |
| **Exception types** | 7 | 8 (adds `QueryFailedException`) |
| **Example files** | 20 | 33 |

**Note:** Java LOC is higher due to verbosity (one public type per file, records, builders, kept old constructors, longer Javadoc) but functionality is equivalent.

---

## 11. DESIGN PATTERN COMPARISON

| Pattern | Python | Java | Parity |
|---------|--------|------|--------|
| Sealed types | Union types | Sealed interfaces | ✅ Equivalent |
| Pattern matching | `isinstance()` | `switch` expressions | ✅ Equivalent |
| Data classes | `@dataclass` | `record` | ✅ Equivalent |
| Builders | Dataclass kwargs | Builder pattern | ✅ Idiomatic adaptation |
| Async operations | `async/await` | `CompletableFuture` + virtual threads (Java 21+) | ✅ Idiomatic adaptation |
| Context managers | `async with` | `try-with-resources` | ✅ Equivalent |
| Decorators | `@tool` | `@Tool` annotation | ✅ Equivalent |
| Callbacks | Async functions | Functional interfaces | ✅ Idiomatic adaptation |
| Iterators | `AsyncIterator` | `Iterator` | ✅ Idiomatic adaptation |

---

## 12. PLATFORM-SPECIFIC CONSIDERATIONS

### Python SDK Advantages
- ✅ CLI bundled (no separate installation)
- ✅ Dynamic typing (faster prototyping)
- ✅ Smaller codebase
- ✅ Multi-async runtime support (asyncio + trio)

### Java SDK Advantages
- ✅ Compile-time type safety
- ✅ Better IDE support (autocomplete, refactoring)
- ✅ Virtual threads on Java 21+ (efficient concurrency), with a Java 17 fallback
- ✅ Richer builder patterns
- ✅ Convenience helper methods
- ✅ No runtime dependencies (except CLI)

---

## 13. OVERALL PARITY ASSESSMENT

### **Feature Parity: 100%** ✅

| Category | Parity | Details |
|----------|--------|---------|
| **Core API** | 100% | ✅ All methods implemented |
| **Type System** | 100% | ✅ All types ported with Java idioms |
| **MCP Support** | 100% | ✅ Full in-process and external MCP |
| **Permission System** | 100% | ✅ All permission features |
| **Hook System** | 100% | ✅ All 10 hook events |
| **Configuration** | 100% | ✅ All 35+ options |
| **Error Handling** | 100% | ✅ All exception types |
| **Transport Layer** | 100% | ✅ Full bidirectional protocol |
| **Examples** | 100% | ✅ All feature examples included |
| **Tests** | 100% | ✅ Equivalent coverage |
| **Documentation** | 100% | ✅ Complete README and CLAUDE.md |

### **Overall Quality: Excellent** ✅

✅ **Production-ready** - All core functionality complete
✅ **Type-safe** - Leverages Java's sealed interfaces and records
✅ **Idiomatic** - Follows Java best practices
✅ **Well-tested** - Comprehensive test coverage
✅ **Well-documented** - Detailed README with usage patterns
✅ **Feature-complete** - 100% parity with Python SDK

---

## 14. COMPLETED WORK

### Initial Parity Achievement (2026-01-22)

To achieve 100% feature parity, the following examples were added to the Java SDK:

### New Examples Created

1. **ToolsConfigurationExample.java**
   - Demonstrates tools as array of specific names
   - Shows empty array to disable all tools
   - Shows tools preset for all default tools
   - Verifies tools in system message

2. **MaxBudgetExample.java**
   - Shows queries without budget limit
   - Demonstrates reasonable budget that won't be exceeded
   - Shows tight budget that will be exceeded
   - Explains budget checking behavior

3. **SettingSourcesExample.java**
   - Default behavior (no settings loaded)
   - User settings only (excludes project settings)
   - Project and user settings combined
   - Command-line interface for running specific examples

4. **StderrCallbackExample.java**
   - Basic stderr capture with callback
   - Filtering error messages
   - Advanced stderr handling with log levels
   - Debug output capture

5. **PluginsExample.java**
   - Loading local plugins
   - Verifying plugins in system message
   - Multiple plugins configuration
   - Plugin types and structure documentation

### Documentation Updates

- Updated `README.md` with all 14 examples
- Updated `CLAUDE.md` with Maven exec commands for new examples
- Created comprehensive `PYTHON_SDK_PARITY.md` documentation

### Parity Verification (2026-01-29)

Comprehensive re-analysis performed to verify parity with Python SDK v0.1.33:

**Findings:**
- ✅ Python SDK v0.1.22-0.1.25 contained only CLI version updates and minor refinements
- ✅ `tool_use_result` field (added in Python v0.1.22) already present in Java SDK
- ✅ `get_mcp_status()` method (made public in Python v0.1.23) already present in Java SDK
- ✅ No new API features, types, or configuration options were added
- ✅ All examples remain equivalent
- ✅ Test coverage remains equivalent
- ✅ **100% feature parity maintained**

**Conclusion:** Java SDK continues to maintain full feature parity with the latest Python SDK release.

---

## 15. CONCLUSION

The **Java SDK has successfully achieved and maintains 100% feature parity** with the Python SDK (v0.1.33). All core functionality, types, features, and examples are implemented and documented.

### Key Achievements

✅ **100% API surface parity** - All methods and classes
✅ **100% type system parity** - All 76+ types with Java idioms
✅ **100% MCP feature parity** - Full in-process and external MCP
✅ **100% permission/hook system parity** - All 10 hook events
✅ **100% configuration parity** - All 35+ options
✅ **100% example parity** - All features have working examples
✅ **100% test parity** - Equivalent test coverage
✅ **Idiomatic Java patterns** - Sealed interfaces, records, builders, virtual threads
✅ **Production-ready quality** - Comprehensive documentation and examples

### No Gaps Remaining

All previously identified gaps have been closed:
- ✅ Tools configuration example added
- ✅ Max budget example added
- ✅ Setting sources example added
- ✅ Stderr callback example added
- ✅ Plugins example added

**Post-Initial Analysis (v0.1.26-0.1.36):**
- ✅ All new hook events (Notification, SubagentStart, PermissionRequest) implemented in Java SDK
- ✅ All enhanced hook input/output fields implemented in Java SDK
- ✅ AssistantMessage.error field bug fix already implemented in Java SDK
- ✅ Additional examples created (AgentsExample, FilesystemAgentsExample, SystemPromptExample, IncludePartialMessagesExample)
- ✅ Agent definitions sent via initialize request (v0.1.31 fix) already in Java SDK
- ✅ MCP tool annotations (v0.1.31) already in Java SDK
- ✅ LargeAgentsExample added to demonstrate 260KB+ agents working correctly
- ✅ v0.1.32 and v0.1.33 are CLI version bumps only (no API changes)
- ✅ v0.1.34 and v0.1.35 are CLI version bumps only (no API changes)
- ✅ v0.1.36 adds ThinkingConfig types and effort option (fully implemented in Java SDK)
- ✅ Parity status verified as of 2026-02-16

### Assessment

**Status: COMPLETE & MAINTAINED** ✅

The Java SDK is a high-quality, feature-complete port that maintains full compatibility with the Python SDK's capabilities (v0.2.192) while following Java best practices and idioms. Regular verification ensures continued parity as both SDKs evolve.

---

**Initial Analysis:** 2026-01-22
**Latest Verification:** 2026-12-12
**Python SDK Version:** 0.2.192 plus #1620, #1626 and #1635, merged after the release (commit fbab8c5abe4a66b2059db7210ac15158f542d6b6)
**Java SDK Version:** 0.2.9
**Status:** ✅ 100% Feature Parity Maintained
