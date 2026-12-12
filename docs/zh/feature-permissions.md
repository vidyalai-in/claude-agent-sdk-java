# 权限系统

针对工具使用的自定义权限控制。

> **关于本译文**：英文文档是唯一权威版本。本译文可能滞后于[英文原文](../feature-permissions.md)；若两者不一致，以英文为准。代码块保持与英文原文完全一致，未作翻译。

## 概览

权限系统控制 Claude 可以使用哪些工具，以及如何处理权限请求。

## 权限模式

```java
.permissionMode(PermissionMode.BYPASS_PERMISSIONS)
```

### 可用模式

- **DEFAULT**（CLI 的默认值）—— 标准权限行为；需要批准的工具会经过 `canUseTool` 或 `permissionPromptToolName`
- **ACCEPT_EDITS** —— 自动接受文件编辑，其他情况询问
- **PLAN** —— 规划模式；不执行任何工具
- **BYPASS_PERMISSIONS** —— 完全跳过权限检查
- **DONT_ASK** —— 不询问；拒绝所有未被 allow 规则预先批准的操作
- **AUTO** —— 由模型分类器批准或拒绝每次工具调用

## 自定义权限回调

若需要细粒度控制，请使用 `canUseTool` 回调。它对所有入口点都有效 —— 字符串提示词在内部也会通过
stdin 以流的方式发送，因此承载权限请求的控制协议在那里同样可用。它不能与
`permissionPromptToolName` 同时使用：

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

与 Python SDK 一样，SDK 不为该回调设置任何时间限制，因此它可以等待人工审批。在 0.2.6 之前，
回调在 60 秒后会被切断，任何耗时更长的审批都会失败。（SDK 自己发出的出站控制请求，例如
`setModel`，仍保留 60 秒的超时。）

如果 CLI 在回调作答之前放弃了该权限请求（它会发送一条 `control_cancel_request`，例如在轮次被中断时），
SDK 会取消回调返回的 future，中断正在等待它的线程，并且不发送任何答复。关闭客户端时，SDK 会对
每个仍在运行的回调立即做同样的处理。回调本身也可以关闭客户端（自 0.2.6 起）：CLI 仍会收到 stdin
EOF 并获得宽限期，执行关闭的线程不会被中断，而该回调自己的请求不会得到应答。

> **`canUseTool` 仅在 `"ask"` 决策时触发。** 该回调是 SDK 对交互式权限提示的替代 —— 只有当 CLI 的
> 权限规则求值为 `"ask"` 时它才会运行。对于已经被 `allowedTools`、`permissionMode`（例如
> `ACCEPT_EDITS`、`BYPASS_PERMISSIONS`）或设置中的 `permissions.allow` 规则放行的工具调用，它
> **不会**被调用 —— 那些调用根本不会走到提示环节。若要不论权限规则如何都观察或拦截**每一次**工具
> 调用，请改为通过 `hooks(...)` 注册 `PreToolUse` 钩子。

### 遮蔽警告

由于 `canUseTool` 对已被其他选项放行的调用永远不会触发，SDK 会在连接时对检测到的明显被遮蔽的回调
发出一条**提示性警告**。该检查在每次构造查询时运行一次 —— 即 `ClaudeSDKClient.connect()` 启动时，
或任意 `ClaudeSDK.query(...)` 建立时 —— 并通过 `java.util.logging` 在名为
`in.vidyalai.claude.sdk.internal.CanUseToolShadow` 的 logger 上记录一条 `WARNING`。

当 `canUseTool` 回调与以下任一项同时设置时，会被报告为被遮蔽：

- **`permissionMode(PermissionMode.BYPASS_PERMISSIONS)`** —— 在查询回调之前，每一次工具调用都会被
  自动批准（显式的拒绝规则除外）。
- **放行*整个*工具的 `allowedTools` 条目** —— 即不带限定符（`"Read"`）、限定符为空（`"Read()"`）或
  限定符为单个通配符（`"Read(*)"`）的条目。像 `"Bash(ls:*)"` 这样起收窄作用的限定符**不会**遮蔽
  回调，因为不匹配的调用仍会落到回调上。警告会逐一列出被遮蔽的工具。

`skills("all")`（通过 `Builder.skillsAll()`）也被纳入考虑：它会让传输层注入一条裸的 `Skill` 放行
规则，因此它对回调的遮蔽效果与手写的 `"Skill"` 条目完全相同。具名 skill
（`skills(List.of("reviewer"))`）注入的是 `Skill(name)` 限定符，不构成遮蔽。

该警告**仅供参考 —— 它绝不会抛出异常**。遮蔽有可能是有意为之（例如某个回调专门用于处理*不在*
`allowedTools` 中的工具）。若要不论权限规则如何都观察或拦截每一次工具调用，请改用 `PreToolUse`
钩子 —— 但要注意，返回*允许*决策的 `PreToolUse` 钩子同样会跳过 `canUseTool`。设置文件中的放行规则
也可能遮蔽该回调，但本检查看不到它们。

要抑制该警告，请把 `in.vidyalai.claude.sdk.internal.CanUseToolShadow` logger 的级别提高到
`WARNING` 以上：

```java
java.util.logging.Logger
    .getLogger("in.vidyalai.claude.sdk.internal.CanUseToolShadow")
    .setLevel(java.util.logging.Level.SEVERE);
```

### 让回调保持确定性

设置文件中的规则正是该提示无法察觉的那种遮蔽情形，而且最容易让人栽跟头：`~/.claude/settings.json`
的 `permissions.allow` 下只要有一条裸的 `Write(*)`，就足以让 `canUseTool` 回调完全不再触发 ——
而这台机器昨天还是好好的。不会有任何报错 —— 回调只是根本不被查询，于是统计自己处理了多少次提示的
代码会报告零。

在回调需要可预期地触发的场合 —— 演示、测试、可复现的脚本 —— 请不要加载任何设置文件：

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

另请注意，列在 `allowedTools` 中的工具永远不会走到提示环节，因此意在拦截该工具的回调必须把它从
列表中排除。examples 模块中的 `PermissionCallbacks.java` 两点都做到了。

> **惯用法说明：** Python SDK 以 `CanUseToolShadowedWarning`（`UserWarning` 的子类）报告这种情况，
> TypeScript SDK 则以 `CLAUDE_SDK_CAN_USE_TOOL_SHADOWED` 进程警告报告。Java SDK 使用
> `java.util.logging` —— 它惯用的警告通道 —— 来代替专门的警告类型。

## ToolPermissionContext

CLI 会丰富权限上下文，使回调无需从原始工具输入中重新拼凑，就能呈现有意义的提示：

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

只有当权限请求中的 `auto_mode_unchecked` 为 JSON `true` 时，`autoModeUnchecked` 才为 true。任何其他取值（包括字符串
`"true"`）都会读作 false，因此只有在 CLI 确实这样表示时才会设置该标志。参见
[无法检查的 auto 模式调用](#无法检查的-auto-模式调用)。

`suggestions` 以宽松方式读取：若某条建议的 type、destination、behavior 或 mode 是当前 SDK 版本不认识的，会被跳过（以 `FINE` 级别记录日志），而不会使请求失败；不是列表的值会被读作空列表。在 0.2.6 之前，只要有一条这样的建议，回调就根本不会被调用。

建议的 `destination` 是一个 `PermissionUpdateDestination`：`USER_SETTINGS`、`PROJECT_SETTINGS`、`LOCAL_SETTINGS`、`SESSION` 或 `CLI_ARG`（`"cliArg"`，即来自命令行的规则，例如 `--allowedTools`）。`CLI_ARG` 是 0.2.6 新增的，因此对该枚举进行穷尽式 `switch` 时需要为它添加一个 case。

为在这些丰富字段出现之前编写的代码保留了向后兼容的构造函数：

- `new ToolPermissionContext()` —— 空上下文
- `new ToolPermissionContext(suggestions)` —— 仅 suggestions
- `new ToolPermissionContext(signal, suggestions)` —— signal + suggestions
- `new ToolPermissionContext(signal, suggestions, toolUseId, agentId)` —— 丰富字段之前的 4 参数形式
- `new ToolPermissionContext(signal, suggestions, toolUseId, agentId, blockedPath, decisionReason, title, displayName, description)` —— `autoModeUnchecked` 出现之前的 9 参数形式，它会把该字段设为 false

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

## 无法检查的 auto 模式调用

*自 0.2.9 起。* 在 `PermissionMode.AUTO` 下，部分工具调用由一项安全检查来决定。当该检查不可用时（例如位于会丢弃它的
网关之后），Claude Code 会拒绝需要该检查的调用。启用 `askWhenAutoModeCannotCheck(true)` 后，它会改为把这些调用
交给你的 `canUseTool` 回调，并设置 `context.autoModeUnchecked()`：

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

- 仅当有人实际回答 `canUseTool` 时才开启它。一个放行一切的回调会让这些调用在完全没有检查的情况下运行。
- 一次允许只覆盖那一次调用：CLI 会丢弃随之返回的任何 `updatedPermissions`。
- 当检查失败或超时时，以及在 auto 模式的拒绝规则下，调用仍会被拒绝。
- 没有 `canUseTool` 时它不起作用。
- 该选项在 `initialize` 控制请求中发送，且仅在为 true 时发送。它需要 Claude Code 2.1.339 或更高版本；较旧的版本会
  忽略它并继续拒绝这些调用。

它对应 TypeScript SDK 的 `askWhenAutoModeCannotCheck` 和 Python SDK 的 `ask_when_auto_mode_cannot_check`。

## PermissionDecision（用于 PreToolUse 钩子）

`PermissionDecision` 是 `PreToolUse` 钩子通过
`PreToolUseHookSpecificOutput.permissionDecision` 返回的取值：

| 常量 | 协议取值 | 效果 |
|----------|------------|--------|
| `ALLOW` | `"allow"` | 工具直接运行，不作提示。 |
| `DENY` | `"deny"` | 工具被阻止。 |
| `ASK` | `"ask"` | 触发 SDK 的 `canUseTool` 回调（或 CLI 的提示）。 |
| `DEFER` | `"defer"` | 停止本次运行且不执行该工具；被延迟的调用会出现在 `ResultMessage.deferredToolUse` 上。参见[钩子 → 权限决策 `"defer"`](./feature-hooks.md#权限决策-defer)。 |

## PermissionResult

```java
// Allow
new PermissionResultAllow()

// Deny with reason
new PermissionResultDeny("Reason for denial")
```

Claude Code 可能会把拒绝的消息放进一个错误工具结果中，而 Messages API 会拒绝内容为空的工具结果。因此自 0.2.9 起，
消息为空白（null、空字符串，或只含空白字符，包括不换行空格等 Unicode 空格分隔符）的拒绝会以 `Permission to use
<tool> has been denied.` 发送，并填入该工具的名称。这也涵盖无参的 `new PermissionResultDeny()`。record 本身不会被
修改：`message()` 和 `toMap(...)` 仍返回空白值；这句话只在把答复写给 CLI 时才会填入。

### 权限更新

允许决策可以携带权限更新，CLI 会连同该决策一起应用它们：`new PermissionResultAllow(updatedInput, updates)`。可以用 `PermissionUpdate` 的工厂方法构建它们，也可以把 CLI 自己给出的建议原样传回：

```java
.canUseTool((toolName, input, context) -> {
    // Accept what the CLI suggests, e.g. "always allow WebSearch".
    return CompletableFuture.completedFuture(
        new PermissionResultAllow(null, context.suggestions()));
})
```

| 工厂方法 | 不得为 `null` 的参数 |
|---------|-----------------------------------|
| `addRules(rules, behavior, destination)` | `rules`、`behavior` |
| `replaceRules(rules, behavior, destination)` | `rules`、`behavior` |
| `removeRules(rules, behavior, destination)` | `rules`、`behavior` |
| `setMode(mode, destination)` | `mode` |
| `addDirectories(directories, destination)` | `directories` |
| `removeDirectories(directories, destination)` | `directories` |

- 不带内容的规则（例如 `new PermissionRuleValue("WebSearch")`）涵盖该工具的所有使用。发送时不带 `ruleContent` 键。
- destination 为 `null` 时会作为 `"session"` 发送，因此该更新一直持续到会话结束。`LOCAL_SETTINGS`、`PROJECT_SETTINGS` 和 `USER_SETTINGS` 会把它保存在对应的设置文件中；例如，`PROJECT_SETTINGS` 规则会写入 `.claude/settings.json`。
- CLI 会检查每一条更新，只要其中一条不符合它的 schema，就会忽略整个列表。SDK 会先行检查。当某条更新缺少其类型所需的字段时，`PermissionUpdate.toMap()` 会抛出 `IllegalArgumentException`，SDK 便一条更新都不发送，并记录一条 WARNING，指明是哪条更新（`updatedPermissions[i]`）以及缺失的字段。该工具调用仍会被允许。之所以一条都不发送，是因为失败的那条更新可能是一项限制，而其他更新本应与它一同生效。
- 不接受 behavior 参数的 `removeRules(rules, destination)` 已被弃用并将被移除：它产生的更新总是无法通过上述检查。在 0.2.8 之前，CLI 会静默忽略这些更新以及与它们一同发送的所有更新，同时也会忽略没有 destination 的更新。

## 示例

### 基于路径的权限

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

### 基于时间的权限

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

### 用户确认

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

## 另见
- [配置选项](./feature-configuration-options.md#权限设置)
- [权限回调示例](../../examples/src/main/java/examples/PermissionCallbacks.java)
