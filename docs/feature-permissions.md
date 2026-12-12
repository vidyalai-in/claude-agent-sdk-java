# Permission System

Custom permission control for tool usage.

## Overview

The permission system controls which tools Claude can use and how permission requests are handled.

## Permission Modes

```java
.permissionMode(PermissionMode.BYPASS_PERMISSIONS)
```

### Available Modes

- **DEFAULT** (the CLI's default) - Standard permission behavior; tools that need approval go through `canUseTool` or `permissionPromptToolName`
- **ACCEPT_EDITS** - Auto-accept file edits, ask for others
- **PLAN** - Planning mode; no tools are executed
- **BYPASS_PERMISSIONS** - Skip permission checks entirely
- **DONT_ASK** - Don't ask; deny anything not pre-approved by allow rules
- **AUTO** - A model classifier approves or denies each tool call

## Custom Permission Callback

For fine-grained control, use a `canUseTool` callback. It works with every
entry point — a string prompt is streamed over stdin internally, so the control
protocol that carries permission requests is available there too. It cannot be
combined with `permissionPromptToolName`:

```java
.canUseTool((toolName, input, context) -> {
    // Custom logic
    if (shouldAllow(toolName, context.blockedPath())) {
        return CompletableFuture.completedFuture(
            new PermissionResultAllow()
        );
    } else {
        return CompletableFuture.completedFuture(
            new PermissionResultDeny("Access denied: " + context.blockedPath())
        );
    }
})
```

The SDK sets no time limit on the callback, as in the Python SDK, so it can
wait for a human to approve. Before 0.2.6 it was cut off after 60 seconds,
which failed any approval that took longer. (The SDK's own outbound control
requests, such as `setModel`, keep their 60-second timeout.)

If the CLI abandons the permission request before the callback answers (it
sends a `control_cancel_request`, for example when the turn is interrupted),
the SDK cancels the future the callback returned, interrupts the thread waiting
on it, and sends no answer. Closing the client does the same, at once, for
every callback still running. The callback may close the client itself (since
0.2.6): the CLI still gets stdin EOF and its grace period, the closing thread
is not interrupted, and that callback's own request is left unanswered.

> **`canUseTool` only fires for `"ask"` decisions.** This callback is the SDK replacement for the interactive permission prompt — it runs only when the CLI's permission rules evaluate to `"ask"`. It is **not** invoked for tool calls already permitted by `allowedTools`, `permissionMode` (e.g. `ACCEPT_EDITS`, `BYPASS_PERMISSIONS`), or `permissions.allow` rules in settings — those never reach a prompt. To observe or gate **every** tool call regardless of permission rules, register a `PreToolUse` hook via `hooks(...)` instead.

### Shadowing Warning

Because `canUseTool` never fires for calls already permitted by other options, the SDK emits an **advisory warning** at connection time when it detects a callback that is visibly shadowed. The check runs once per query construction — when `ClaudeSDKClient.connect()` starts, or when any `ClaudeSDK.query(...)` is set up — and logs a `WARNING` via `java.util.logging` on the logger named `in.vidyalai.claude.sdk.internal.CanUseToolShadow`.

A `canUseTool` callback is reported as shadowed when it is set alongside either of:

- **`permissionMode(PermissionMode.BYPASS_PERMISSIONS)`** — every tool call is auto-approved (except explicit deny rules) before the callback is consulted.
- **An `allowedTools` entry that allows a *whole* tool** — an entry with no specifier (`"Read"`), an empty specifier (`"Read()"`), or a lone-wildcard specifier (`"Read(*)"`). A narrowing specifier such as `"Bash(ls:*)"` does **not** shadow the callback, because non-matching invocations still fall through to it. The warning names each shadowed tool.

`skills("all")` (via `Builder.skillsAll()`) is accounted for: it makes the transport inject a bare `Skill` allow rule, so it shadows the callback exactly like a hand-written `"Skill"` entry. Named skills (`skills(List.of("reviewer"))`) inject `Skill(name)` specifiers, which do not shadow.

The warning is **advisory only — it never throws**. Shadowing can be intentional (for example, a callback used solely for tools that are *not* in `allowedTools`). To observe or gate every tool call regardless of permission rules, use a `PreToolUse` hook instead — but note that a `PreToolUse` hook returning an *allow* decision also skips `canUseTool`. Allow rules that live in settings files can shadow the callback too, but are not visible to this check.

To suppress the warning, raise the level of the `in.vidyalai.claude.sdk.internal.CanUseToolShadow` logger above `WARNING`:

```java
java.util.logging.Logger
    .getLogger("in.vidyalai.claude.sdk.internal.CanUseToolShadow")
    .setLevel(java.util.logging.Level.SEVERE);
```

### Keeping a callback deterministic

Settings-file rules are the shadowing case the advisory cannot see, and they
are the easiest one to trip over: a bare `Write(*)` under `permissions.allow`
in `~/.claude/settings.json` is enough to stop a `canUseTool` callback firing
at all, on a machine where it worked yesterday. Nothing errors — the callback
is simply never consulted, and code that counts the prompts it handled reports
zero.

Where a callback needs to fire predictably — a demo, a test, a reproducible
script — load no settings files:

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
        .canUseTool(callback)
        // Load no settings files: an allow rule in the user's or the project's
        // settings.json shadows the callback exactly like an allowedTools
        // entry does, and the advisory above cannot see those rules.
        .settingSources(List.of())
        .permissionMode(PermissionMode.DEFAULT)
        .build();
```

Note also that a tool listed in `allowedTools` never reaches a prompt, so a
callback meant to gate that tool must leave it out of the list.
`PermissionCallbacks.java` in the examples module does both.

> **Idiom note:** the Python SDK reports this condition as a `CanUseToolShadowedWarning` (a `UserWarning` subclass) and the TypeScript SDK as a `CLAUDE_SDK_CAN_USE_TOOL_SHADOWED` process warning. The Java SDK uses `java.util.logging` — its idiomatic warning channel — in place of a dedicated warning type.

## ToolPermissionContext

The CLI enriches the permission context so callbacks can render meaningful prompts without reconstructing them from the raw tool input:

```java
record ToolPermissionContext(
    @Nullable Object signal,                 // reserved for future abort signal support (always null today)
    List<PermissionUpdate> suggestions,      // permission suggestions from the CLI
    @Nullable String toolUseId,              // unique tool call ID within the assistant message
    @Nullable String agentId,                // sub-agent's ID if running inside a sub-agent
    @Nullable String blockedPath,            // file path that triggered the request (e.g. Bash hitting a denied path)
    @Nullable String decisionReason,         // why this prompt was triggered (e.g. PreToolUse hook's permissionDecisionReason)
    @Nullable String title,                  // full prompt sentence ("Claude wants to read foo.txt") — use as primary prompt text
    @Nullable String displayName,            // short noun phrase ("Read file") for buttons / compact UI
    @Nullable String description,            // human-readable subtitle for the permission UI
    boolean autoModeUnchecked                // auto mode's safety check did not run for this call (since 0.2.9)
)
```

`autoModeUnchecked` is true only when the permission request carries a JSON
`true` for `auto_mode_unchecked`. Any other value, a string `"true"` included,
reads as false, so the flag is set only when the CLI really said so. See
[Auto mode calls that cannot be checked](#auto-mode-calls-that-cannot-be-checked).

`suggestions` is read leniently: a suggestion whose type, destination, behavior or mode this SDK version does not know is skipped (logged at `FINE`) rather than failing the request, and a value that is not a list reads as empty. Before 0.2.6 one such suggestion kept the callback from being called at all.

A suggestion's `destination` is a `PermissionUpdateDestination`: `USER_SETTINGS`, `PROJECT_SETTINGS`, `LOCAL_SETTINGS`, `SESSION`, or `CLI_ARG` (`"cliArg"`, rules that came from the command line, such as `--allowedTools`). `CLI_ARG` is new in 0.2.6, so an exhaustive `switch` over the enum needs a case for it.

Backwards-compatible constructors are preserved for code written before the enrichment fields existed:

- `new ToolPermissionContext()` — empty context
- `new ToolPermissionContext(suggestions)` — suggestions only
- `new ToolPermissionContext(signal, suggestions)` — signal + suggestions
- `new ToolPermissionContext(signal, suggestions, toolUseId, agentId)` — pre-enrichment 4-arg form
- `new ToolPermissionContext(signal, suggestions, toolUseId, agentId, blockedPath, decisionReason, title, displayName, description)` — the 9-arg form from before `autoModeUnchecked`, which it sets to false

```java
.canUseTool((toolName, input, context) -> {
    // Prefer the CLI-supplied prompt text when present.
    String prompt = context.title() != null
        ? context.title()
        : "Allow " + toolName + "?";
    String why = context.decisionReason();
    if (why != null) prompt += " (" + why + ")";

    boolean ok = askUser(prompt);
    return CompletableFuture.completedFuture(
        ok ? new PermissionResultAllow()
           : new PermissionResultDeny("user declined"));
})
```

## Auto mode calls that cannot be checked

*Since 0.2.9.* Under `PermissionMode.AUTO`, a safety check decides some tool
calls. Where that check isn't available, such as behind a gateway that drops
it, Claude Code refuses the calls that need it. With
`askWhenAutoModeCannotCheck(true)`, it sends them to your `canUseTool` callback
instead, with `context.autoModeUnchecked()` set:

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
        .permissionMode(PermissionMode.AUTO)
        .askWhenAutoModeCannotCheck(true)
        .canUseTool((toolName, input, context) -> {
            String prompt = (context.title() != null) ? context.title() : ("Allow " + toolName + "?");
            if (context.autoModeUnchecked()) {
                // decisionReason holds the sentence to show; it can be the
                // tool's own reason for asking, so say that nothing checked it.
                prompt += "\nAuto mode could not check this call.";
                if (context.decisionReason() != null) {
                    prompt += "\n" + context.decisionReason();
                }
            }
            boolean ok = askUser(prompt);
            return CompletableFuture.completedFuture(
                    ok ? new PermissionResultAllow()
                       : new PermissionResultDeny("user declined"));
        })
        .build();
```

- Turn it on only if a person answers `canUseTool`. A callback that allows
  everything would run those calls with no check at all.
- An allow covers that one call: the CLI drops any `updatedPermissions`
  returned with it.
- Calls stay refused when the check fails or times out, and under auto mode
  deny rules.
- It has no effect without `canUseTool`.
- The option is sent in the `initialize` control request, and only when true.
  It needs Claude Code 2.1.339 or later; older versions ignore it and keep
  refusing the calls.

It matches the TypeScript SDK's `askWhenAutoModeCannotCheck` and the Python
SDK's `ask_when_auto_mode_cannot_check`.

## PermissionDecision (in PreToolUse hooks)

`PermissionDecision` is the value a `PreToolUse` hook returns from `PreToolUseHookSpecificOutput.permissionDecision`:

| Constant | Wire value | Effect |
|----------|------------|--------|
| `ALLOW` | `"allow"` | Tool runs without prompting. |
| `DENY` | `"deny"` | Tool is blocked. |
| `ASK` | `"ask"` | Triggers the SDK's `canUseTool` callback (or the CLI prompt). |
| `DEFER` | `"defer"` | Stops the run without executing the tool; the deferred call is surfaced on `ResultMessage.deferredToolUse`. See [Hooks → Permission Decision: `"defer"`](./feature-hooks.md#permission-decision-defer). |

## PermissionResult

```java
// Allow
new PermissionResultAllow()

// Deny with reason
new PermissionResultDeny("Reason for denial")
```

Claude Code can put a deny's message into an error tool result, and the
Messages API refuses a tool result with empty content. So since 0.2.9 a deny
whose message is blank (null, empty, or only whitespace, Unicode space
separators such as a no-break space included) is sent as `Permission to use
<tool> has been denied.`, with the tool's name filled in. This covers the
no-argument `new PermissionResultDeny()`. The record itself is not changed:
`message()` and `toMap(...)` still return the blank value; the sentence is put
in only when the answer is written to the CLI.

### Permission updates

An allow can carry permission updates, which the CLI applies along with the decision: `new PermissionResultAllow(updatedInput, updates)`. Build them with the `PermissionUpdate` factories, or pass back the CLI's own suggestions:

```java
.canUseTool((toolName, input, context) -> {
    // Accept what the CLI suggests, e.g. "always allow WebSearch".
    return CompletableFuture.completedFuture(
        new PermissionResultAllow(null, context.suggestions()));
})
```

| Factory | Arguments that must not be `null` |
|---------|-----------------------------------|
| `addRules(rules, behavior, destination)` | `rules`, `behavior` |
| `replaceRules(rules, behavior, destination)` | `rules`, `behavior` |
| `removeRules(rules, behavior, destination)` | `rules`, `behavior` |
| `setMode(mode, destination)` | `mode` |
| `addDirectories(directories, destination)` | `directories` |
| `removeDirectories(directories, destination)` | `directories` |

- A rule with no content, such as `new PermissionRuleValue("WebSearch")`, covers every use of the tool. It is sent without a `ruleContent` key.
- A `null` destination is sent as `"session"`, so the update lasts until the session ends. `LOCAL_SETTINGS`, `PROJECT_SETTINGS` and `USER_SETTINGS` keep it in that settings file; a `PROJECT_SETTINGS` rule, for example, is written to `.claude/settings.json`.
- The CLI checks every update and ignores the whole list if one of them does not fit its schema. The SDK checks first. When an update lacks a field its type needs, `PermissionUpdate.toMap()` throws `IllegalArgumentException`, and the SDK sends none of the updates and logs a WARNING that names the update (`updatedPermissions[i]`) and the missing field. The tool call is still allowed. None are sent because the update that failed may be a restriction the others were meant to come with.
- `removeRules(rules, destination)`, which takes no behavior, is deprecated for removal: its updates always fail that check. Before 0.2.8 the CLI silently ignored them, along with every update sent with them, and also ignored updates with no destination.

## Examples

### Path-based Permissions

```java
.canUseTool((toolName, input, context) -> {
    // blockedPath is set by the CLI when the request was triggered by a
    // path violation (e.g. a Bash command touching a denied directory).
    // For tools like Read / Write the path is in `input` instead.
    String path = context.blockedPath() != null
        ? context.blockedPath()
        : (String) input.get("file_path");

    // Allow read-only in /src
    if (toolName.equals("Read") && path != null && path.startsWith("/src")) {
        return CompletableFuture.completedFuture(
            new PermissionResultAllow()
        );
    }

    // Deny write to sensitive dirs
    if (toolName.equals("Write") && path != null && path.contains("/config")) {
        return CompletableFuture.completedFuture(
            new PermissionResultDeny("Cannot write to config")
        );
    }

    // Default allow
    return CompletableFuture.completedFuture(
        new PermissionResultAllow()
    );
})
```

### Time-based Permissions

```java
.canUseTool((toolName, input, context) -> {
    // Only allow during business hours
    int hour = LocalTime.now().getHour();
    if (hour < 9 || hour > 17) {
        return CompletableFuture.completedFuture(
            new PermissionResultDeny("Outside business hours")
        );
    }
    
    return CompletableFuture.completedFuture(
        new PermissionResultAllow()
    );
})
```

### User Confirmation

```java
.canUseTool((toolName, input, context) -> {
    // Prompt user for dangerous operations
    if (toolName.equals("Bash")) {
        boolean approved = promptUser("Allow bash: " + input + "?");
        if (approved) {
            return CompletableFuture.completedFuture(
                new PermissionResultAllow()
            );
        } else {
            return CompletableFuture.completedFuture(
                new PermissionResultDeny("User rejected")
            );
        }
    }
    
    return CompletableFuture.completedFuture(
        new PermissionResultAllow()
    );
})
```

## See Also
- [Configuration Options](./feature-configuration-options.md#permission-settings)
- [Permission Callbacks Example](../examples/src/main/java/examples/PermissionCallbacks.java)
