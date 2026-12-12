# 配置选项

使用 `ClaudeAgentOptions` 配置 Claude SDK 行为的完整指南。

> **关于本译文**：英文文档是唯一权威版本。本译文可能滞后于[英文原文](../feature-configuration-options.md)；若两者不一致，以英文为准。代码块保持与英文原文完全一致，未作翻译。

## 目录
- [概览](#概览)
- [构建器模式](#构建器模式)
- [工具配置](#工具配置)
- [系统提示词](#系统提示词)
- [MCP 服务器](#mcp-服务器)
- [权限设置](#权限设置)
- [会话管理](#会话管理)
- [上限](#上限)
- [模型配置](#模型配置)
- [工作目录与 CLI](#工作目录与-cli)
- [环境变量](#环境变量)
- [回调](#回调)
- [钩子](#钩子)
- [高级功能](#高级功能)
- [完整示例](#完整示例)

## 概览

`ClaudeAgentOptions` 提供 30 多个配置项来控制 Claude SDK 的行为。它采用不可变的构建器模式，实现类型安全的配置。

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .maxTurns(10)
    .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
    .build();
```

## 构建器模式

### 创建选项

```java
// Start with builder
ClaudeAgentOptions.Builder builder = ClaudeAgentOptions.builder();

// Configure
builder.model("claude-sonnet-5")
       .maxTurns(10);

// Build immutable instance
ClaudeAgentOptions options = builder.build();
```

### 默认选项

```java
// Use defaults
ClaudeAgentOptions options = ClaudeAgentOptions.defaults();
```

### 修改已有选项

```java
// Create from existing
ClaudeAgentOptions modified = options.toBuilder()
    .maxTurns(20)
    .model("claude-opus-4-6")
    .build();
```

## 工具配置

### tools()

指定 Claude 可以使用哪些工具。

```java
// Use all available tools (default)
.tools(null)

// Specify list of tool names
.tools(List.of("Read", "Write", "Bash"))

// Use preset
.tools(new ToolsPreset("code-editing"))
```

**工具名称**：
- `Read` —— 读取文件
- `Write` —— 写入／创建文件
- `Edit` —— 编辑已有文件
- `Bash` —— 执行 bash 命令
- `Grep` —— 搜索文件内容
- `Glob` —— 按模式查找文件
- `Task` —— 启动子 agent
- `WebFetch` —— 抓取网页内容
- `WebSearch` —— 搜索网络
- MCP 工具：`mcp__<server>__<tool>`

### allowedTools()

把特定工具加入白名单。

```java
.allowedTools(List.of(
    "Read",
    "Grep",
    "Glob",
    "mcp__calc__add"
))
```

### disallowedTools()

把特定工具加入黑名单。

```java
.disallowedTools(List.of(
    "Bash",      // Block shell access
    "Write",     // Block file writing
    "WebFetch"   // Block web access
))
```

**优先级**：`disallowedTools` 优先于 `allowedTools`。

## 系统提示词

### systemPrompt()

设置自定义系统提示词来引导 Claude 的行为。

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

| 形式 | 发送给 CLI 的方式 |
|------|--------------------|
| `String` | `--system-prompt=<text>` |
| `SystemPromptCustom` | `--system-prompt=<prompt>`，外加 `initialize` 请求上的 `snapshot` |
| `SystemPromptPreset` | 设置了 `append` 时为 `--append-system-prompt=<append>`；`excludeDynamicSections` 与 `snapshot` 放在 `initialize` 请求上 |
| `SystemPromptFile` | `--system-prompt-file=<path>` |
| 未设置（`null`） | `--system-prompt=`（不使用系统提示词） |

自 0.2.9 起，提示词会作为一个参数附加到其标志上，因此以 `-` 开头的提示词不会被读作 CLI 选项（参见[传输层 →
选项值以 `--flag=value` 形式传递](./feature-transport-layer.md#选项值以---flagvalue-形式传递029)）。
`prompt` 为 null 的 `SystemPromptCustom`，或 `path` 为 null 的 `SystemPromptFile`，会使 `connect()` 以指明该标志的
`CLIConnectionException` 失败。

#### 快照（snapshot）

默认情况下，Claude Code 会在会话的第一次请求时构建系统提示词并将其记录下来，之后的每次请求（包括恢复会话之后）都复用它。因此，修改后的自定义提示词，或预设上修改后的 `append` 文本，在会话被压缩或开启新会话之前都不会生效。如果希望每次请求都重新构建提示词（例如在反复调整措辞时），请将 `snapshot` 设为 `false`：

```java
.systemPrompt(SystemPromptCustom.of("You are a release bot.", false))
.systemPrompt(SystemPromptPreset.claudeCode("Be concise.").withSnapshot(false))
```

`snapshot` 通过 `initialize` 控制请求以 `systemPromptSnapshot` 的形式发送。只要设置了就会发送（包括 `false`），为 `null` 时则省略，此时采用 CLI 的默认值：`true`；但在 bare 模式（`--bare`）下其行为相当于 `false`。只有预设形式和自定义形式才携带该字段。需要 Claude Code CLI 2.1.257 或更高版本；在 2.1.265 之前，带有 `append` 或自定义提示词的会话只有在 `snapshot` 为 `true` 时才会记录它。

## MCP 服务器

### mcpServers()

为自定义工具配置 Model Context Protocol 服务器。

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

map 在传给 `--mcp-config` 之前会被序列化为 `{"mcpServers": {...}}`；路径或 JSON 字符串则原样传递，因此 JSON 字符串必须使用同样的顶层 `mcpServers` 键。无法序列化的 map 会使 `connect()` 以 `CLIConnectionException` 失败（自 0.2.6 起；以前该标志会被丢弃并给出警告）。服务器配置中未设置的字段不会写入 JSON，而不是以 `null` 发送，因此 `new McpStdioServerConfig("node")` 或 `new McpHttpServerConfig(url)` 能按预期加载。

## 权限设置

### permissionMode()

控制工具权限的处理方式。

```java
.permissionMode(PermissionMode.BYPASS_PERMISSIONS)
```

**模式**：
- `DEFAULT`（CLI 的默认值）—— 标准权限行为
- `ACCEPT_EDITS` —— 自动接受文件编辑，其他情况询问
- `PLAN` —— 规划模式；不执行任何工具
- `BYPASS_PERMISSIONS` —— 完全跳过权限检查
- `DONT_ASK` —— 不询问；拒绝所有未被 allow 规则预先批准的操作
- `AUTO` —— 由模型分类器批准或拒绝每次工具调用

### permissionPromptToolName()

指定用于权限提示的工具（高级用法，通常自动设置）。

```java
.permissionPromptToolName("stdio")
```

## 会话管理

### continueConversation()

继续之前的会话。

```java
.continueConversation(true)  // Continue from last session
.continueConversation(false) // Start fresh (default)
```

没有 `sessionStore` 时，它会发送 `--continue`，由 CLI 继续当前工作目录下最近的本地会话。有 `sessionStore` 时，则改由
存储决定：SDK 会挑选存储中最近修改、且不是支线会话的会话并恢复它。当存储中没有可继续的内容（没有会话，或只有
支线会话）时，会开始一个新会话。自 0.2.9 起，使用存储时从不发送 `--continue`；此前 CLI 仍会收到它，并继续当前
cwd 下最新的本地会话记录，而该记录可能属于另一个存储。参见 [sessionStore()](#sessionstore)。

### resume()

按 ID 恢复特定会话。

```java
.resume("session-12345")
```

### sessionId()

为新会话指定会话 ID。

```java
.sessionId("my-custom-session-id")
```

### forkSession()

把恢复的会话分叉成新会话（保留上下文，使用新 ID）。

```java
.resume("session-12345")
.forkSession(true)
```

### sessionStore()

把会话记录镜像到外部存储（S3、Postgres、Redis 或自定义后端）。设置后，SDK 会在调用 CLI 时加上 `--session-mirror`，并把每一行记录转发给 `store.appendAsync(...)`。恢复会话时搭配 `sessionStore`，会把内容从存储物化到一个临时的 `CLAUDE_CONFIG_DIR`，让 CLI 能在本地接上这段会话。完整功能见 [Session Store 指南](./feature-session-store.md)。

```java
import in.vidyalai.claude.sdk.types.session.InMemorySessionStore;

InMemorySessionStore store = new InMemorySessionStore();

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .build();
```

**校验防护**（在启动子进程前就以 `IllegalArgumentException` 拒绝）：
- `continueConversation + sessionStore` 要求 `store.implementsListSessions()`（除非同时设置了 `resume`）。要继续的会话由存储而不是 CLI 挑选；参见 [continueConversation()](#continueconversation)。
- `sessionStore + enableFileCheckpointing` 会被拒绝 —— 检查点只支持本地磁盘。

**结果会等待存储，控制调用则不会（自 0.2.7 起）。** 每个 `ResultMessage` 及其后的每条消息都会被暂存，直到存储追加完该轮，因此你永远不会看到存储中尚未保存的结果。在此期间读取线程继续读取，因此像 `interrupt()` 这样的控制调用会立即得到应答，CLI 的 `canUseTool` 和钩子请求也会得到处理。因此，在上一个结果交付之前就开始的一轮（提前发送的流式输入提示、后台代理的后续轮次），其回调可能会在你收到它的 `tool_use` 之前运行；在 `receiveResponse()` 返回后再发送下一个提示则不受影响。`close()` 会等待最后一次刷写。每次等待都以批处理器的刷写超时为上限，默认 181 秒。参见 [Session Store 指南](./feature-session-store.md#刷写模式batched-与-eager)。

### sessionStoreFlush()

控制何时把 transcript-mirror 条目刷写到配置的 `sessionStore`。默认是 `SessionStoreFlushMode.BATCHED`（每轮或缓冲区溢出时刷写一次）。使用 `SessionStoreFlushMode.EAGER` 会在每一帧之后安排一次后台刷写，实现近乎实时的投递 —— 追加仍按入队顺序串行执行，但慢速适配器不会在两次 result 之间阻塞读取循环（在两种模式下，每个 `ResultMessage` 之前的刷写仍会等待它）。未设置 `sessionStore` 时该项被忽略。

```java
import in.vidyalai.claude.sdk.types.session.SessionStoreFlushMode;

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .sessionStoreFlush(SessionStoreFlushMode.EAGER)
    .build();
```

取舍详见[刷写模式（BATCHED 与 EAGER）](./feature-session-store.md#刷写模式batched-与-eager)。

### loadTimeoutMs()

恢复物化期间，对 `store.loadAsync()` 与 `listSubkeysAsync()` 每次调用的超时时间（毫秒）。默认为 `60_000`。如果适配器在该窗口内没有完成，查询会以清晰的错误失败，而不是让迭代器一直挂起。

```java
.loadTimeoutMs(30_000)  // 30 seconds
```

## 上限

### maxTurns()

最大会话轮数。

```java
.maxTurns(10)  // Limit to 10 turns
```

`0` 视为未设置：与 Python SDK 一样，SDK 对它不发送 `--max-turns`，因此适用 CLI 的默认值。
`model`、`fallbackModel`、`permissionPromptToolName`、`resume`、`sessionId` 和 `settings` 中的空字符串，
以及空的 `mcpServersJson` 同理：自 0.2.6 起，该标志会被省略，而不是以空值发送。

**适用场景**：
- 预算控制
- 防止会话失控
- 快速查询：`.maxTurns(1)`

### maxBudgetUsd()

以美元计的最高花费。

```java
.maxBudgetUsd(1.0)  // Limit to $1.00
```

超出预算时停止执行。

### taskBudget()

以 token 计的 API 侧任务预算。设置后，模型会知道自己剩余的 token 预算。

```java
.taskBudget(new TaskBudget(100000))  // 100K token budget
```

### maxBufferSize()

缓冲 CLI stdout 的最大字节数。

```java
.maxBufferSize(10 * 1024 * 1024)  // 10MB
```

默认值：100MB。输出很大时可以调高。

### thinking()

**新增**：以细粒度配置控制扩展思考行为。

```java
// Adaptive thinking (32K token default)
.thinking(new ThinkingConfigAdaptive())

// Fixed token budget
.thinking(new ThinkingConfigEnabled(10000))

// Disable thinking
.thinking(new ThinkingConfigDisabled())
```

**类型**：
- `ThinkingConfigAdaptive` —— 自适应思考，默认 32,000 token
- `ThinkingConfigEnabled(int budgetTokens)` —— 固定 token 预算（零或更大；`0` 以 `--max-thinking-tokens=0` 发送）
- `ThinkingConfigDisabled` —— 不使用思考 token

**注意**：本选项优先于已弃用的 `maxThinkingTokens()`。

完整指南见[扩展思考配置](./feature-thinking-config.md)。

### effort()

设置思考的深度／强度级别。有两个重载 —— 可以传入原始字符串，
也可以传入类型安全的 [`EffortLevel`](#effortlevel-枚举) 枚举。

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

**有效取值**：`"low"`、`"medium"`、`"high"`、`"xhigh"`、`"max"`

`"xhigh"` 专属于 Opus 4.7，在其他模型上会回退为 `"high"`。

与 `thinking()` 配合使用来控制推理深度。

示例见[扩展思考配置](./feature-thinking-config.md)。

### EffortLevel 枚举

位于 `in.vidyalai.claude.sdk.types.config.EffortLevel` 的公开枚举，对应 Python
的 `EffortLevel` 类型别名。之所以公开，是为了让下游的 SDK 封装可以直接引用该类型。

| 常量 | 线上取值 | 说明 |
|----------|------------|-------------|
| `EffortLevel.LOW` | `"low"` | 最少思考，响应最快 |
| `EffortLevel.MEDIUM` | `"medium"` | 适度思考 |
| `EffortLevel.HIGH` | `"high"` | 深度推理（默认） |
| `EffortLevel.XHIGH` | `"xhigh"` | 扩展推理（仅 Opus 4.7；其他模型回退为 `HIGH`） |
| `EffortLevel.MAX` | `"max"` | 最大投入 |

辅助方法：
- `EffortLevel.getValue()` 返回小写的线上取值（同时也是 `@JsonValue` 序列化器）。
- `EffortLevel.fromValue(String)` 把线上取值解析回枚举常量；遇到未知值抛出 `IllegalArgumentException`。

```java
EffortLevel level = EffortLevel.fromValue("xhigh");
String wire = level.getValue(); // "xhigh"
```

### maxThinkingTokens()

**已弃用**：请改用 `thinking()`：可设为自适应、带 token 预算的启用，或禁用。

思考块的最大 token 数。在较新的模型上，该值只被视为开/关（0 = 禁用，其他任何值 = 自适应）。

```java
.maxThinkingTokens(10000)  // Deprecated - use thinking() instead
```

### maxMsgQSize()

消息队列的最大长度。

```java
.maxMsgQSize(1000)
```

默认值：1000。队列满时，读取线程会等待，直到你的代码取走一条消息（背压，与 Python SDK 中被 await 的发送
一致），因此慢速的消费者会让 CLI 变慢，而不会丢失输出。在 0.2.6 之前，遇到队列已满持续 5 秒的消息会被
丢弃。流的结束以及任何错误总会被交付，即使是交付给之后才创建的迭代器。高吞吐场景可以调高该值。

它是一个软上限（自 0.2.6 起）。当 SDK 发出的控制请求（`interrupt()`、`setModel()`、`getMcpStatus()` 等）
在等待应答时，读取线程会越过上限继续读取，因为该应答与消息来自同一个 stdout。因此，在没有人消费队列之前
发起的控制调用，不会再因为队列已满而超时。不会丢弃任何内容，顺序也会保持。为慢速 `sessionStore` 暂存的
消息计入该上限；只要有消息被暂存，越过上限的部分就有一个 `maxMsgQSize` 四倍的硬性上限（自 0.2.7 起）：被暂存
的消息无法被你排空，因此越过该上限后，即使有控制请求待处理，读取线程也会等待，在这种极端情况下控制调用可能
超时。没有暂存消息时则没有该上限。该值必须至少为 1：`Builder.maxMsgQSize` 会以 `IllegalArgumentException`
拒绝更小的值。

## 模型配置

### model()

设置 AI 模型。

```java
.model("claude-sonnet-5")
```

**可用模型**：
- `claude-opus-4-6` —— 能力最强，价格最高
- `claude-sonnet-4-5` —— 均衡（默认）
- `claude-haiku-4-5` —— 快速、经济

### fallbackModel()

主模型不可用时的回退模型。

```java
.model("claude-opus-4-6")
.fallbackModel("claude-sonnet-4-5")
```

### betas()

启用 beta 功能。

```java
.betas(List.of(
    SdkBeta.PROMPT_CACHING,
    SdkBeta.EXTENDED_THINKING
))
```

参见 [Anthropic API Beta Headers](https://docs.anthropic.com/en/api/beta-headers)。

## 工作目录与 CLI

### cwd()

设置文件操作的工作目录。

```java
.cwd(Path.of("/path/to/project"))
```

**重要**：涉及文件操作时务必设置，以确保路径正确。

### cliPath()

Claude Code CLI 的自定义路径。

```java
.cliPath(Path.of("/custom/path/to/claude"))
```

默认：自动搜索 CLI。在 POSIX 上依次搜索 `PATH` 和几个常见的安装位置。在 Windows 上只会找到原生的
`claude.exe`，且只在绝对路径的 `PATH` 条目中查找，然后是 `~/.local/bin/claude.exe`；参见[传输层 →
Windows CLI 发现顺序](./feature-transport-layer.md#windowscli-发现顺序0121)。

**包装脚本（自 0.2.9 起的破坏性变更）：** 选项值以单个 `--flag=value` 参数到达 CLI，例如 `--model=claude-sonnet-5`，
此前则是两个参数。位于 `cliPath` 的包装脚本如果自行解析 `--flag value` 对，就必须同样接受 `--flag=value`；原样透传
`"$@"` 的包装脚本无需修改。少数标志仍保持两个参数，其中包括 `--settings` 和 `--mcp-config`；参见[传输层 →
选项值以 `--flag=value` 形式传递](./feature-transport-layer.md#选项值以---flagvalue-形式传递029)。

**Windows**：`.bat`/`.cmd` 路径（npm 的 `claude.cmd` 垫片）会被拒绝 —— 操作系统会通过 `cmd.exe` 运行它，而 `cmd.exe` 会重新解析命令行。请指向 `claude.exe`，或参见下面的 `allowUnsafeWindowsBatchCli()`。

### allowUnsafeWindowsBatchCli()

为无法迁移到原生 `claude.exe` 的部署放宽 Windows 批处理脚本的拒绝策略。默认为 `false`。

```java
.cliPath(Path.of("C:\\Users\\Administrator\\AppData\\Roaming\\npm\\claude.cmd"))
.allowUnsafeWindowsBatchCli(true)
```

这**不是**简单的绕过 —— 单纯的豁免会重新打开 `cmd.exe` 的重解析漏洞。启用后还会额外：

1. **要求 JVM 上设置 `-Djdk.lang.Process.allowAmbiguousCommands=false`**。该属性默认为 `true`，此时 JDK 在批处理启动时只对空白字符加引号；设为 `false` 会让它对 `" < > & | ^` 加引号，并拒绝包含引号的参数。如果缺少该标志，`connect()` 会抛出 `CLIConnectionException`。
2. **拒绝每个 CLI 参数中的 `& | < > ^ % ! "` 以及 CR/LF**，抛出 `IllegalArgumentException` 并指明违规的选项。`%` 和 `!` 不在 JDK 的转义集合中，而且加引号也挡不住 `%VAR%` 展开。
3. **记录一条 `WARNING`**，说明已接受的风险。

该选择开关还允许 CLI 发现在不存在 `claude.exe` 时，从某个绝对路径的 `PATH` 条目返回 npm 的 `claude.cmd`
垫片（或 `claude.bat`），这样就可以不设置 `cliPath()`。未开启时，发现过程永远不会返回垫片。

**残余风险**：cmd.exe 仍会从环境变量展开 `%VAR%`。仅在 CLI 路径和每个参数值都由管理员控制的场景下使用。在 POSIX 上会被忽略。参见[传输层 → 批处理 CLI 选择开关](./feature-transport-layer.md#windows批处理-cli-选择开关0122)。

### settings()

额外设置 JSON 文件的路径，或内联 JSON 字符串。

```java
.settings("/path/to/settings.json")
.settings("{\"permissions\": {\"allow\": [\"Read\"]}}")
```

未设置 `sandbox()` 时，该值会原样传给 `--settings`。同时设置了 `sandbox()` 时，两者会合并为一个 JSON 字符串：以 `{` 开头并以 `}` 结尾的值按 JSON 解析，其他值按文件路径读取。设置了 `cwd()` 时，相对路径会相对于它解析（与 CLI 的解析方式一致），并且会去掉 UTF-8 字节顺序标记（BOM）。随后沙箱选项会按键合并进设置的 `sandbox` 块（自 0.2.9 起；此前会替换整个块）：参见[与 settings 合并](#与-settings-合并)。这些设置会加载到 CLI 的"标志设置"（flag settings）层，它在用户可控的设置中优先级最高。

与大多数选项不同，`--settings` 及其取值仍保持两个参数，因为 Claude Code 2.0.69 及更早版本会忽略 `--settings=<value>`。以 `-` 开头的路径会以 `./<path>` 发送（自 0.2.9 起），指向同一个文件，这样 CLI 就不会把它读作选项。

设置了 `sandbox()` 且 `settings` 为 null 时，`extraArgs` 中的 `"settings"` 条目会代替它使用，并且永远不会作为第二个 `--settings` 标志发送 —— 那样会替换掉合并后的值（自 0.2.9 起）。参见 [extraArgs()](#extraargs)。

当设置无法合并时，`connect()` 会以 `CLIConnectionException("Failed to load settings: ...")` 失败，而不是只带着沙箱设置启动 CLI —— 那样会悄无声息地丢掉你的权限规则和钩子。这涵盖了以下情况：文件不存在或无法读取、路径是目录、JSON 无效（无论是内联的还是文件中的）、JSON 不是对象，以及对象之后还有多余内容。错误消息会给出 JSON 错误所在的行和列，但从不引用设置文本，因为其中可能包含机密信息：

| 问题 | 消息 |
|---------|---------|
| JSON 无效，或对象之后还有多余内容 | `Failed to load settings: not valid JSON (line L, column C)` |
| 文件无法读取 | `Failed to load settings: cannot read <path> (<exception class>)` |
| 无法作为文件读取且包含 `{`（很可能是格式错误的内联 JSON） | `Failed to load settings: not valid JSON and not a readable file (<exception class>)` |
| 文件中的 JSON 不是对象 | `Failed to load settings: <path> must contain a JSON object, got <type>` |

### addDirs()

要加入上下文的额外目录。

```java
.addDirs(List.of(
    Path.of("/path/to/lib"),
    Path.of("/path/to/docs")
))
```

## 环境变量

### env()

为 CLI 进程设置环境变量。

```java
.env(Map.of(
    "API_KEY", "secret-key",
    "DEBUG", "true",
    "NODE_ENV", "production"
))
```

该 map 会合并到父进程的环境之上：这里的条目覆盖继承来的值。`CLAUDECODE` 会从继承的变量集中去掉，`CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP` 则总是会被去掉，因为从外层 SDK 会话继承来的该变量指向的是那个会话的应用。传输层还会设置：

| 变量 | 何时设置 | 能否在此覆盖 |
|----------|------|------------------|
| `CLAUDE_CODE_ENTRYPOINT=sdk-java` | 始终 | 能 |
| `CLAUDE_AGENT_SDK_VERSION` | 始终 | 不能 |
| `CLAUDE_AGENT_SDK_CLIENT_APP` | 设置了 `clientApp(...)`（参见 [clientApp()](#clientapp)） | 不能：`clientApp()` 优先 |
| `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` | 除非此 map 或继承的环境中已经出现该变量（不区分大小写） | 能 |
| `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true` | `enableFileCheckpointing(true)` | — |
| `PWD` | 设置了 `cwd(...)` | — |
| `TRACEPARENT` / `TRACESTATE` | 存在活动的 OpenTelemetry span（参见 [Trace Context](./feature-trace-context.md)） | 能 |

这里有两个变量用于调节一次性查询为钩子和 SDK MCP 调用保持 stdin 打开的时长（参见[架构 → stdin 的生命周期](./architecture.md#stdin-的生命周期与一次运行的结束)）：`CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` 限定轮次之间的等待时间（默认 `600000`，`0` 表示不限制），`CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1` 则让你选择接收 CLI 的 `session_state_changed` 帧。

### clientApp()

你的应用或库的标识符，会随发往 API 的请求一起发送。

```java
.clientApp("my-app/1.0.0")
```

为 CLI 子进程设置 `CLAUDE_AGENT_SDK_CLIENT_APP`。它优先于 `env()` 或继承环境中该变量的值。传入 `""` 表示不发送任何标识符；`null`（默认值）则保持环境不变。该值必须是合法的 HTTP 头取值：任何高于 U+00FF 的字符都会让所有请求失败。

与 Python SDK 不同，本 SDK 从不推导默认标识符。Python 只会为其 wheel 中捆绑的 CLI 推导一个，而本 SDK 并不捆绑 CLI。

### extraArgs()

传入任意 CLI 标志。

```java
.extraArgs(Map.of(
    "replay-user-messages", "",   // flag with no value: --replay-user-messages
    "debug", "api"                // flag with a value: --debug api
))
```

键是**不带**前导 `--` 的标志名；传输层会自动加上。值为 `null` 或空白时输出一个不带值的标志。以 `-` 开头的值会以 `--flag=value` 形式发送，以免被解析成另一个独立的标志；其他值则作为两个 token 发送。这与 SDK 自身的选项不同 —— 自 0.2.9 起，后者全部以 `--flag=value` 形式发送：额外参数可能指定一个 CLI 声明为不带取值的标志，而 CLI 会拒绝这类标志的 `--flag=value` 形式。

设置了 [`sandbox()`](#sandbox) 时，`"settings"` 条目不会作为标志发送（自 0.2.9 起）。Claude Code 只读取最后一个 `--settings` 标志，因此它过去会替换掉合并后的设置与沙箱。当 `settings()` 为 null 时，该条目的取值会代替它与沙箱合并；当 `settings()` 已设置时，该条目会被忽略。

自 0.2.6 起，map 中可以包含 `null` 值（Python SDK 表示不带值标志的写法），标志会按 map 的迭代顺序传递。
`Map.of` 不能包含 null，也没有确定的顺序，因此只要其中任何一点重要，就请使用 `LinkedHashMap`：

```java
Map<String, String> flags = new LinkedHashMap<>();
flags.put("replay-user-messages", null);   // --replay-user-messages
flags.put("debug", "api");                  // --debug api, always after it
.extraArgs(flags)
```

## 回调

### canUseTool()

工具的自定义权限回调。与 `permissionPromptToolName` 互斥。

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

**签名**（`ClaudeAgentOptions.CanUseTool`）：
```java
CompletableFuture<PermissionResult> apply(String toolName, Map<String, Object> input,
        ToolPermissionContext context);
```

### askWhenAutoModeCannotCheck()

就 auto 模式无法检查的工具调用询问 `canUseTool`（自 0.2.9 起）。

```java
.permissionMode(PermissionMode.AUTO)
.canUseTool(askAPerson)
.askWhenAutoModeCannotCheck(true)
```

当 auto 模式的安全检查不可用时（例如位于会丢弃该检查的网关之后），CLI 会拒绝需要该检查的调用。开启此选项后，
它会改为把这些调用交给 `canUseTool`，并把 `ToolPermissionContext.autoModeUnchecked()` 设为 `true`。请把这样的调用
展示给人看：`decisionReason()` 中包含要展示的那句话，而由于它可能是工具自己给出的询问理由，还应说明这次调用没有
经过任何检查。一次允许只覆盖那一次调用，因此 CLI 会丢弃随之返回的任何 `updatedPermissions`。参见[权限 → 无法检查的
auto 模式调用](./feature-permissions.md#无法检查的-auto-模式调用)。

- 仅当有人实际回答 `canUseTool` 时才开启它：一个放行一切的回调会让这些调用在没有任何检查的情况下运行。
- 当检查失败或超时时，以及在 auto 模式的拒绝规则下，调用仍会被拒绝。
- 没有 `canUseTool` 时不起作用。
- 通过 `initialize` 控制请求发送（没有 CLI 标志），且仅在为 `true` 时发送。需要 Claude Code 2.1.339 或更高版本；
  较旧的版本会忽略该字段并继续拒绝这些调用。

对应 TypeScript SDK 的 `askWhenAutoModeCannotCheck` 和 Python SDK 的 `ask_when_auto_mode_cannot_check`。

### stderrCallback()

接收 CLI 的 stderr 输出。CLI 每输出一行 stderr 就调用一次。只有设置了该回调时才会为 stderr 建立管道。
未设置时，自 0.2.6 起 CLI 会继承 JVM 的 stderr（与 Python SDK 一致），因此其输出会出现在你的进程的
stderr 上。（以前 stderr 会被接入管道却从不读取，CLI 一旦写入超过管道缓冲区的内容就可能阻塞。）

行按 Python SDK 的方式分帧：只按 `\n` 拆分（进度行所用的单独 `\r` 会保留在行内），去掉行尾空白，并跳过
空行。超过 `maxBufferSize` 的行会被分段传递，没有换行符的最后一行仍然会被交付。

```java
.stderrCallback(line -> {
    System.err.println("CLI stderr: " + line);
})
```

**异常隔离**：如果你的回调抛出异常，异常会被捕获、以 `FINE` 级别记录（`java.util.logging`），stderr 读取继续进行。有 bug 的回调不再会悄悄终止读取循环，导致后续整个会话的 stderr 行全部丢失。

## 钩子

### hooks()

为生命周期事件注册钩子回调。

```java
HookMatcher.HookCallback beforeRead = (input, context) -> {
    System.out.println("About to read file");
    return CompletableFuture.completedFuture(HookOutput.empty());
};

.hooks(Map.of(
    HookEvent.PRE_TOOL_USE, List.of(new HookMatcher("Read", List.of(beforeRead)))
))
```

回调接收类型化的 `HookInput` 和一个 `HookContext`，并返回 `CompletableFuture<HookOutput>`。
输入、输出以及钩子专属输出详见[钩子](./feature-hooks.md)。

matcher 还可以设置超时和 `onFailure` 策略。使用 `HookOnFailure.BLOCK` 时，失败的回调会阻止该操作，而不是让它继续执行：

```java
new HookMatcher("Bash", List.of(guard), null, HookOnFailure.BLOCK)
```

参见[钩子 → 失败策略](./feature-hooks.md#失败策略onfailure)。

**可用事件**：
- `PRE_TOOL_USE` —— 工具执行前
- `POST_TOOL_USE` —— 工具成功后
- `POST_TOOL_USE_FAILURE` —— 工具失败后
- `USER_PROMPT_SUBMIT` —— 用户提交消息
- `STOP` —— 会话停止
- `SUBAGENT_START` —— 子 agent 启动
- `SUBAGENT_STOP` —— 子 agent 停止
- `PRE_COMPACT` —— 消息压缩前
- `NOTIFICATION` —— 通知事件
- `PERMISSION_REQUEST` —— 请求权限

## 高级功能

### user()

**已弃用，Java SDK 不支持。** Python SDK 会以这个操作系统用户的身份运行 CLI 子进程；Java 的
`ProcessBuilder` 无法切换用户。在 0.2.5 及之前的版本中，该选项会被接受并被悄悄忽略，因此 CLI 以 JVM 的
用户身份运行。自 0.2.6 起，设置该选项时 `connect()`（以及 `ClaudeSDK.query(...)`）会以
`CLIConnectionException` 失败。请从你的选项中移除它。若要以另一个用户的身份运行 CLI，请把
[`cliPath()`](#clipath) 指向一个切换用户的包装脚本（例如运行 `sudo -u <user> claude "$@"` 的脚本）。

### includePartialMessages()

启用部分消息流式传输。

```java
.includePartialMessages(true)
```

在内容生成过程中接收带增量的 `StreamEvent` 消息，每个 API 流事件对应一条。

### verbatimPrompts()

把每条提示词原样投递给 Claude。

```java
.verbatimPrompts(true)
```

Claude Code 通常会把提示词文本中的 `@/absolute/path` 展开为该文件的内容（即使文件位于工作目录之外，也无需工具调用），并把开头的 `/command` 当作斜杠命令分派。这适合用户亲手输入的文本，却不适合你的应用从别处拼装而来的文本（之前的轮次、工具结果、第三方内容）。开启此选项后，SDK 写出的每条用户消息都会被标记为 `client_composed: true`，Claude Code 会原封不动地投递它。适用范围包括 `ClaudeSDK.query` 的字符串提示词和流式提示词，以及 `ClaudeSDKClient.connect(String)`、`query(String)` 和 `query(Iterator)`。

- 标记加在副本上；你的消息 map 永远不会被修改。
- 选项开启期间，它会覆盖流式消息上已有的任何 `client_composed` 值。如需按轮次控制，请保持该选项关闭，并在单条流式消息上放置 `"client_composed": true`；SDK 会原样透传。
- 在当前的 Claude Code 版本上，原样投递的轮次还会跳过轮次开始时的附件处理：`@server:resource` 形式的 MCP 提及不会被展开，提示词发送时也不会附带通常随之附加的上下文（嵌套的 `CLAUDE.md` 与规则文件、技能与工具列表、其他每轮提醒）。这些上下文大多会改为在该轮第一次工具调用之后到达。
- 需要 Claude Code 2.1.248 或更高版本。旧版本会忽略该字段，传输层在连接时检测到旧版本会记录一条 `WARNING`。

参见 `examples/VerbatimPromptsExample.java`。

### forwardSubagentText()

把子 agent 的文本块与思考块转发到消息流中。

```java
.forwardSubagentText(true)
```

默认情况下，只有子 agent 的 `tool_use` / `tool_result` 块会到达父级流，形式是
`parentToolUseId` 为派生该子 agent 的 Agent `tool_use` 块 id 的
`AssistantMessage` / `UserMessage` 对象 —— 足以作为进度心跳，但不足以呈现子 agent 说了什么。
启用后，它的文本块与思考块也会以同样的方式到达。

该项通过 `initialize` 控制请求发送给 CLI，而不是作为命令行标志，并且只在启用时发送；
较旧的 CLI 会忽略它。参见
[Agents → 观察子 agent 的输出](./feature-agents.md#观察子-agent-的输出)。

### waitForBackgroundAgents()

让 `ClaudeSDKClient.receiveResponse()` 等待后台子 agent（自 0.2.9 起）。

```java
.waitForBackgroundAgents(true)
```

默认情况下，`receiveResponse()` 会在第一个 `ResultMessage` 处停止。此时 Claude 在后台启动的某个子 agent 可能
仍在运行。它完成后，Claude 会自行运行一个轮次来处理其结果，而该轮次的消息会等待下一次读取。如果应用在子 agent
仍在运行时调用 `disconnect()`，子 agent 会被停止，它的工作也会丢失。

开启此选项后，`receiveResponse()` 会持续产出消息（包括后续轮次的 `ResultMessage` 对象），直到 Claude 报告自己
处于空闲状态。此时一次响应可能包含多个 `ResultMessage` 对象，也可能以其他消息结束。

- 如果你在自己提示词的回答到达之后又发送了另一个提示词，等待会提前结束。
- 只要 SDK 看到其启动的某个后台子 agent 或 workflow 仍在运行，就没有时间限制。在两个轮次之间让 Claude 保持忙碌的
  其他任何情况，都会在经过 `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` 且没有新轮次开始后结束等待：单位为毫秒，先从
  `env()` 读取，再从进程环境读取，默认 10 分钟，`0` 表示不限制。在 Claude 等待你的 `canUseTool` 回调答复权限请求
  期间，计时会暂停。
- 它不会等待后台 shell 命令（带 `run_in_background` 的 `Bash`）：Claude Code 不会因为这类命令而认为自己处于忙碌状态。
- 需要 Claude Code 2.1.284 或更高版本；如果设置了 `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` 或
  `CLAUDE_CODE_SDK_READS_SESSION_STATE=0`，则不起作用，此时 `receiveResponse()` 会像以前一样在第一个结果处停止。
- 为了把结果与提示词对应起来，每个提示词都会附带 `uuid` 发送（你在流式消息上设置的非空字符串 `uuid` 会被保留）。
- `ClaudeSDK.query()` 会忽略它。该选项在会话启动时读取。

对应 Python SDK 的 `wait_for_background_agents`。参见[交互式会话 → 等待后台子
agent](./feature-interactive-conversations.md#等待后台子-agent)。

### agents()

定义自定义的 agent 配置。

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

控制加载哪些设置文件。

```java
.settingSources(List.of(
    SettingSource.USER,     // ~/.claude/
    SettingSource.PROJECT,  // .claude/ in project
    SettingSource.LOCAL     // .claude.local/
))
```

**空列表会禁用所有来源。** 传入 `List.of()` 会向 CLI 发送 `--setting-sources=`（空值），从而抑制所有文件系统设置来源。而当**完全省略**该选项时（默认行为），不会添加 `--setting-sources` 标志，CLI 会应用自己的默认值，即加载所有来源。

使用 `List.of()` 可以把会话与文件系统设置隔离开，例如当 `cwd` 可能不受信任时：项目设置可以运行钩子。如需加载 `CLAUDE.md` 文件，请包含 `SettingSource.PROJECT`。

### skills() / skillsAll()

主会话的顶层技能白名单。SDK 会自动把匹配的 `Skill(name)` 条目注入 `allowedTools`，并把 `settingSources` 默认设为 user/project，这样 CLI 无需额外配置就能发现已安装的技能。该列表也会通过 initialize 控制请求传递，以便支持该特性的 CLI 过滤加载进系统提示词的技能（较旧的 CLI 会忽略该字段）。

```java
// Enable every discovered skill
.skillsAll()

// Enable only the listed skills
.skills(List.of("commit", "review"))

// Suppress every skill from the listing
.skills(List.of())
```

三种模式：

| 构建器调用 | `allowedTools` 注入 | `settingSources` 默认值 | initialize 线上字段 |
|---|---|---|---|
| _省略_（null） | 无 | 无 | 省略 |
| `.skillsAll()` | 添加裸 `Skill` | `[user, project]` | 省略 |
| `.skills(List.of("a", "b"))` | 添加 `Skill(a)`、`Skill(b)` | `[user, project]` | `["a", "b"]` |
| `.skills(List.of())` | 无 | `[user, project]` | `[]` |

行为细节：
- **幂等注入** —— 如果 `allowedTools` 已经包含 `Skill` 或 `Skill(name)`，SDK 不会重复添加。
- **不修改原对象** —— 应用技能默认值时会构建新列表；原始的 `ClaudeAgentOptions` 不会被修改。
- **显式的 `settingSources` 优先** —— 如果你在 `.skills(...)` 之外还设置了 `.settingSources(...)`，你的值会被保留。
- **名称会被校验**（0.1.22）—— 列出的每个名称必须是技能 SKILL.md 中的 `name` / 目录名，或者 `plugin:skill`。规则分隔符（圆括号、逗号）、控制字符、通配符（`"*"`、`"pdf:*"`）、前导的 `/` 以及首尾空白，都会在 `connect()` 时抛出 `IllegalArgumentException`。**破坏性变更**：`skills(List.of("*"))` 和 `skills(List.of("plugin:*"))` 以前会构建通配符规则，现在会抛异常 —— 请改用 `.skillsAll()`。参见 [Skills → 名称校验](./feature-skills.md#名称校验0122)。
- **它是上下文过滤器，不是沙箱** —— 未列出的技能不会出现在模型的列表中，也不能通过 `Skill` 工具调用，但它们的文件仍在磁盘上；拥有 `Read`/`Bash` 的会话仍可以直接访问 `.claude/skills/**`。

### sandbox()

配置 Claude Code 运行 Bash 命令所用的沙箱。

启用后，Bash 命令会在一个沙箱中运行，沙箱限制它们可以读取、写入和访问的内容；`filesystem`、`network` 和 `credentials`
组件设定这些限制。它们只作用于沙箱内的命令。Claude Code 自己的工具（例如 `Read`、`Edit` 和 `WebFetch`）则遵循权限规则，
而 `Read` 和 `Edit` 规则也会补充到沙箱的文件系统列表中。设置沙箱还会改变 `settings()` 的传递方式；参见
[与 settings 合并](#与-settings-合并)。

```java
// Minimal: just enable sandboxing.
.sandbox(new SandboxSettings(true))
```

每个组件都是可选的：`null` 表示不设置，它也会从 JSON 中省略。组件较多时，`SandboxSettings.builder()` 和
`SandboxNetworkConfig.builder()`（自 0.2.9 起）比按位置传参的构造函数更易读：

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

0.2.9 之前按位置传参的构造函数仍然可用，并把新组件留为 `null`：`SandboxSettings` 的 7 参数构造函数（直到
`enableWeakerNestedSandbox`），以及 `SandboxNetworkConfig` 的 9 参数（直到 `socksProxyPort`）和 5 参数
`(allowUnixSockets, allowAllUnixSockets, allowLocalBinding, httpProxyPort, socksProxyPort)`
构造函数。下面所有类型都位于 `in.vidyalai.claude.sdk.types.config` 中，每个 JSON 键都是组件的名称。

#### SandboxSettings

| 组件 | 类型 | 说明 |
|-----------|------|-------------|
| `enabled` | `Boolean` | 启用 Bash 沙箱（仅限 macOS 和 Linux）。默认 `false` |
| `autoAllowBashIfSandboxed` | `Boolean` | 处于沙箱中时自动批准 Bash 命令。默认 `true` |
| `excludedCommands` | `List<String>` | 在沙箱外运行的命令，例如 `git`、`docker` |
| `allowUnsandboxedCommands` | `Boolean` | 允许命令通过 `dangerouslyDisableSandbox` 绕过沙箱。为 `false` 时，每条命令都在沙箱中运行（或位于 `excludedCommands` 中）。默认 `true` |
| `network` | `SandboxNetworkConfig` | 沙箱内命令的网络访问 |
| `ignoreViolations` | `SandboxIgnoreViolations` | 不予报告的违规（见下文） |
| `enableWeakerNestedSandbox` | `Boolean` | 面向非特权 Docker 环境的较弱沙箱（仅限 Linux）。会降低安全性。默认 `false` |
| `failIfUnavailable` | `Boolean` | 当 `enabled` 为 `true` 但沙箱无法启动时，在启动时报错退出。为 `false` 时，命令会改为在沙箱外运行并给出警告。默认 `false`。自 0.2.9 起 |
| `filesystem` | `SandboxFilesystemConfig` | 沙箱内命令的文件系统访问。自 0.2.9 起 |
| `credentials` | `SandboxCredentialsConfig` | 要对沙箱内命令隐藏的凭据文件和环境变量。自 0.2.9 起 |
| `enableWeakerNetworkIsolation` | `Boolean` | 仅限 macOS：允许访问 `trustd` 服务，某些工具需要它来通过自定义代理校验 TLS 证书。会降低安全性。默认 `false`。自 0.2.9 起 |
| `allowAppleEvents` | `Boolean` | 仅限 macOS：允许沙箱内的命令发送 Apple Events，这会让它们能在沙箱外启动其他应用程序。默认 `false`。自 0.2.9 起 |
| `ripgrep` | `SandboxRipgrepConfig` | 自定义的 ripgrep 命令。自 0.2.9 起 |

`ignoreViolations` 接受一个 `SandboxIgnoreViolations`：它是从命令模式（`"*"` 表示所有命令）到违规文本子串的映射。
当命令文本包含该模式、且违规文本包含其中某个字符串时，这条违规就不会被报告。两项检查都是普通的子串匹配，而非 glob；
该设置改变的是哪些违规会被报告，而不是沙箱会拦截什么。它会序列化为一个裸 map：

```java
SandboxIgnoreViolations.forAllCommands(List.of("/etc/hosts"))   // {"*": ["/etc/hosts"]}

SandboxIgnoreViolations.of(Map.of(
    SandboxIgnoreViolations.ALL_COMMANDS, List.of("/etc/hosts"),
    "npm test", List.of("registry.npmjs.org")))
```

0.2.4 之前已弃用的 `(file, network)` 构造器会把两个列表都放在 `"*"` 下。

#### SandboxNetworkConfig

| 组件 | 类型 | 说明 |
|-----------|------|-------------|
| `allowedDomains` | `List<String>` | 沙箱进程可以访问的域名 |
| `deniedDomains` | `List<String>` | 始终阻止的域名，即使它们与 `allowedDomains` 匹配 |
| `allowManagedDomainsOnly` | `Boolean` | 在受管设置中为 `true` 时，只尊重受管设置中的 `allowedDomains` |
| `allowUnixSockets` | `List<String>` | 沙箱内可访问的 Unix socket 路径（例如 SSH agent） |
| `allowAllUnixSockets` | `Boolean` | 允许所有 Unix socket（安全性较低） |
| `allowLocalBinding` | `Boolean` | 允许绑定 localhost 端口（仅限 macOS） |
| `allowMachLookup` | `List<String>` | 仅限 macOS：允许的 XPC/Mach 服务名；支持结尾通配符 |
| `httpProxyPort` | `Integer` | HTTP 代理端口，如果你自带代理 |
| `socksProxyPort` | `Integer` | SOCKS5 代理端口，如果你自带代理 |
| `strictAllowlist` | `Boolean` | 为 `true` 时，不在 `allowedDomains` 中的主机会被拒绝，而不是弹出询问。仅作用于沙箱内的命令。自 0.2.9 起 |
| `tlsTerminate` | `SandboxTlsTerminateConfig` | 实验性功能。使用给定的 CA 证书和密钥，让沙箱的代理能够看到 HTTPS 请求体。自 0.2.9 起 |

`SandboxTlsTerminateConfig(caCertPath, caKeyPath)` 保存 CA 证书及其私钥的路径。`new SandboxTlsTerminateConfig()`
两者都不设置，此时沙箱会为本次会话生成一个证书。

#### SandboxFilesystemConfig（自 0.2.9 起）

| 组件 | 类型 | 说明 |
|-----------|------|-------------|
| `allowWrite` | `List<String>` | 沙箱内命令可以写入的额外路径。会与 `Edit` 允许规则中的路径合并 |
| `denyWrite` | `List<String>` | 沙箱内命令不能写入的路径。会与 `Edit` 拒绝规则中的路径合并 |
| `denyRead` | `List<String>` | 沙箱内命令不能读取的路径。会与 `Read` 拒绝规则中的路径合并 |
| `allowRead` | `List<String>` | `denyRead` 中重新允许读取的路径 |
| `allowManagedReadPathsOnly` | `Boolean` | 在受管设置中为 `true` 时，只使用受管设置中的 `allowRead` 路径 |
| `disabled` | `Boolean` | 仅限 macOS 和 Linux：关闭文件系统隔离，同时保留网络隔离。这也会丢弃 `denyRead`、`credentials.files` 中的 deny 条目，以及 Claude Code 因无法遮蔽而改为拒绝的 mask 条目。默认 `false` |

`SandboxFilesystemConfig.denyingRead(paths)` 会创建一个只设置 `denyRead` 的实例。

#### SandboxCredentialsConfig（自 0.2.9 起）

| 组件 | 类型 | 说明 |
|-----------|------|-------------|
| `files` | `List<SandboxCredentialFileEntry>` | 要保护的凭据文件或目录 |
| `envVars` | `List<SandboxCredentialEnvVarEntry>` | 要保护的环境变量 |
| `allowPlaintextInject` | `Boolean` | 允许通过明文 HTTP 发送真实值。默认 `false` |
| `awsPairs` | `List<SandboxAwsPair>` | 共同构成一份 AWS 凭据的被遮蔽变量，用于标准 AWS 变量名之外的变量名 |
| `sigv4` | `SandboxSigv4Config` | 如何处理代理无法重新签名的 AWS 请求 |

`SandboxCredentialsConfig.ofFiles(files)` 和 `ofEnvVars(envVars)` 会创建只设置对应列表的实例。

凭据条目以两种 `SandboxCredentialMode` 之一受到保护：`DENY`（`"deny"`）阻止读取该文件，或清除该变量；`MASK`
（`"mask"`）向沙箱内的命令展示一个占位符，由代理在请求发出时把它替换为真实值。在 macOS 和 Windows 上，对文件而言
mask 的效果与 deny 相同。

`SandboxCredentialFileEntry`（`path` 和 `mode` 为必填项；`(path, mode)` 构造函数只设置这两项）：

| 组件 | 类型 | 说明 |
|-----------|------|-------------|
| `path` | `String` | 文件或目录的路径。必填 |
| `mode` | `SandboxCredentialMode` | `DENY` 或 `MASK`。必填 |
| `extract` | `String` | 正则表达式，其第一个分组标记出每个要遮蔽的值，而不是遮蔽整个文件。仅限 mask |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | 没有任何匹配时：`WARN`（默认）让文件保持原样可读，`DENY` 阻止读取它，`ERROR` 在沙箱设置阶段停止。仅限 mask |
| `decode` | `SandboxCredentialDecode` | `JWT` 用于遮蔽 JSON Web Token。仅限 mask |
| `maskClaims` | `List<String>` | 要遮蔽的 token claim，而不是遮蔽整个 token。需要 `decode`。仅限 mask |
| `maskDuplicates` | `Boolean` | 同时遮蔽每个值在文件其他位置出现的副本。仅限 mask |
| `injectHosts` | `List<String>` | 真实值会被发往的主机。仅限 mask |

`SandboxCredentialEnvVarEntry`（`name` 和 `mode` 为必填项；`(name, mode)` 构造函数只设置这两项）：

| 组件 | 类型 | 说明 |
|-----------|------|-------------|
| `name` | `String` | 变量名。必填 |
| `mode` | `SandboxCredentialMode` | `DENY` 清除该变量；`MASK` 展示一个占位符。必填 |
| `extract` | `String` | 正则表达式，其第一个分组标记出每个要遮蔽的值，而不是遮蔽整个取值。仅限 mask |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | 没有任何匹配时：`WARN`（默认）让变量保持未遮蔽，`DENY` 清除它，`ERROR` 在沙箱设置阶段停止。与 `decode` 一起使用时只接受 `WARN`。仅限 mask |
| `decode` | `SandboxCredentialDecode` | `JWT` 用于遮蔽 JSON Web Token。不能与 `extract` 组合使用。仅限 mask |
| `maskClaims` | `List<String>` | 要遮蔽的 token claim，而不是遮蔽整个 token。需要 `decode`。仅限 mask |
| `injectHosts` | `List<String>` | 真实值会被发往的主机。仅限 mask |

`SandboxAwsPair(accessKeyIdVar, secretAccessKeyVar, sessionTokenVar)` 指明保存 access key ID 和 secret access key
的被遮蔽变量（两者均为必填），以及可选的 session token 变量；双参数构造函数不包含 session token。

`SandboxSigv4Config(streaming, presigned, sigv4a)` 按请求类型设置代理如何处理它无法重新签名的 AWS 请求：带逐块签名的
流式上传、预签名 URL，以及 SigV4A 非对称签名。每一项都是一个 `SandboxSigv4Handling`：`DENY`（`"deny"`，默认）拒绝该
请求，`PASSTHROUGH`（`"passthrough"`）不重新签名直接转发。

```java
SandboxCredentialsConfig credentials = new SandboxCredentialsConfig(
    List.of(new SandboxCredentialFileEntry("~/.aws/credentials", SandboxCredentialMode.DENY)),
    List.of(new SandboxCredentialEnvVarEntry("GITHUB_TOKEN", SandboxCredentialMode.MASK)),
    /* allowPlaintextInject */ null,
    List.of(new SandboxAwsPair("MY_AWS_KEY_ID", "MY_AWS_SECRET")),
    new SandboxSigv4Config(SandboxSigv4Handling.PASSTHROUGH, null, null));
```

#### SandboxRipgrepConfig（自 0.2.9 起）

`SandboxRipgrepConfig(command, args)`：要运行的 ripgrep 可执行文件（必填）以及传给它的参数。`new SandboxRipgrepConfig(command)`
不传任何参数。

#### 枚举

每个枚举的 `getValue()` 返回线上取值（它同时也是 JSON 序列化器），`fromValue(String)` 用于解析取值，遇到未知取值时抛出
`IllegalArgumentException`。

| 枚举 | 常量（线上取值） |
|------|------------------------|
| `SandboxCredentialMode` | `DENY`（`"deny"`）、`MASK`（`"mask"`） |
| `SandboxExtractNoMatch` | `WARN`（`"warn"`）、`DENY`（`"deny"`）、`ERROR`（`"error"`） |
| `SandboxCredentialDecode` | `JWT`（`"jwt"`） |
| `SandboxSigv4Handling` | `DENY`（`"deny"`）、`PASSTHROUGH`（`"passthrough"`） |

为 `null` 的必填组件（凭据条目的 `path`、`name` 或 `mode`，`SandboxAwsPair` 的任一变量，`SandboxRipgrepConfig` 的
`command`）会在构造 record 时抛出指明该组件的 `NullPointerException`。

#### 与 settings 合并

沙箱以 `--settings` JSON 中的 `sandbox` 键到达 CLI。当 [`settings()`](#settings) 中也有 `sandbox` 块时，该选项会按键
合并到它之上（自 0.2.9 起；此前该选项会替换整个块，因此只在 `settings` 中设置的键，例如 `filesystem.denyRead` 或
`credentials`，会被悄无声息地丢掉）：

1. 该选项被转换为 JSON 时会省略所有 `null`，因此你留为 `null` 的组件永远不会覆盖 `settings`。
2. 该选项设置的键会替换 `settings` 中的值；它省略的键则保留 `settings` 中的值。嵌套对象（`network`、`filesystem`、
   `credentials`、`ignoreViolations` 等）以同样的方式逐键合并。
3. 有两个嵌套对象会被整体替换：`ripgrep` 和 `network.tlsTerminate`。它们各自描述一条命令或一对证书与密钥，因此把来自
   两处的各一半混合起来，会把一方的命令或证书与另一方的参数或密钥配在一起。
4. 有五个列表会被合并而不是替换：`filesystem.denyRead`、`filesystem.denyWrite`、`network.deniedDomains`、
   `credentials.files` 和 `credentials.envVars`。先是来自 `settings` 的条目，然后是该选项的条目，重复的字符串会被去掉
   （凭据对象则全部保留）。该选项设置的其他任何列表，例如 `network.allowedDomains`、`excludedCommands` 或某个
   `ignoreViolations` 条目的列表，都会替换 `settings` 中的列表，因为合并它们会允许、豁免或隐藏比该选项所选择的更多的内容。
5. 当 `settings` 中的两类值会抵消该选项时，它们会被丢弃：
   - `filesystem.disabled: true`：当该选项设置了 `filesystem` 或任何 `credentials.files` 条目、但没有设置
     `filesystem.disabled` 时。否则 Claude Code 会关闭文件系统隔离及其拒绝规则。
   - `network.httpProxyPort` 和 `network.socksProxyPort`：各自在该选项设置了 `network.allowedDomains`（即使是空列表）、
     非空的 `network.deniedDomains` 或 `network.strictAllowlist(true)`，但没有设置该端口时。否则发往 settings 自身代理的
     流量会绕过这些列表。

`settings` 中不是 JSON 对象的 `sandbox` 值视为空。`settings` 的其他键（`permissions`、`hooks` 等）会原样传递。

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

设置了 `sandbox` 且 `settings` 为 null 时，`extraArgs` 中的 `"settings"` 条目会提供要合并的设置（空白取值视为没有），
并且永远不会作为第二个 `--settings` 标志发送 —— 那样过去会替换掉合并后的值。当 `settings` 已设置时，该条目会被忽略。

### plugins()

从本地目录加载 Claude Code 插件。

```java
.plugins(List.of(
    ClaudeAgentOptions.SdkPluginConfig.local("/path/to/my-plugin")
))
```

每个 `local` 插件都会变成 `--plugin-dir=<path>`；path 为 null 时会使 `connect()` 抛出 `CLIConnectionException`（自 0.2.9 起）。其他任何 `type` 都会使 `connect()` 抛出 `IllegalArgumentException`（自 0.2.6 起；以前会被跳过）。参见[插件系统](./feature-plugin-system.md)。

### outputFormat()

结构化输出格式（Messages API 风格）。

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

schema 以 `--json-schema=<json>` 发送。无法序列化的 schema 会使 `connect()` 以 `CLIConnectionException` 失败，
而不是被丢弃。

### enableFileCheckpointing()

启用文件检查点以支持回退。

```java
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))  // so UserMessage carries a uuid
```

会在 CLI 进程上设置 `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true`，并允许使用 `ClaudeSDKClient.rewindFiles(userMessageId)`。回放用户消息才能拿到用于回退的 `uuid`。不能与 `sessionStore()` 同时使用。

## 完整示例

### 示例 1：只读的代码分析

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

### 示例 2：交互式开发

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

### 示例 3：注重预算的批处理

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

### 示例 4：带钩子的自定义工具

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

### 示例 5：恢复会话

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

### 示例 6：带权限回调的流式传输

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

## 最佳实践

### 1. 文件操作务必设置工作目录

```java
// ✅ Good
.cwd(Path.of("/project/root"))

// ❌ Bad: Undefined behavior
// No cwd set, files relative to CLI process directory
```

### 2. 选用合适的模型

```java
// ✅ Good: Match model to task
.model("claude-haiku-4-5")  // Simple tasks
.model("claude-sonnet-5") // Balanced
.model("claude-opus-4-6")   // Complex reasoning

// ❌ Bad: Always using most expensive
.model("claude-opus-4-6")  // For everything!
```

### 3. 设置预算上限

```java
// ✅ Good: Protect against unexpected costs
.maxBudgetUsd(1.0)
.maxTurns(10)

// ❌ Bad: No limits
// Could get expensive!
```

### 4. 妥善配置工具

```java
// ✅ Good: Explicit tool control
.allowedTools(List.of("Read", "Grep"))
.disallowedTools(List.of("Bash"))

// ❌ Bad: All tools allowed by default
// Potential security risk
```

### 5. 使用系统提示词

```java
// ✅ Good: Guide behavior
.systemPrompt("You are a code reviewer. Focus on security.")

// ❌ Bad: No guidance
// Claude may not understand context
```

### 6. 文件操作时启用检查点

```java
// ✅ Good: Enable for safety
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))

// Allows rewinding if mistakes: pass the uuid of a replayed UserMessage
client.rewindFiles(userMessageUuid);
```

### 7. 谨慎处理敏感数据

```java
// ✅ Good: Don't pass secrets in env
.env(Map.of("CONFIG_PATH", "/path/to/config"))

// ❌ Bad: Secrets in environment
.env(Map.of("API_KEY", "secret-123"))  // Logged!
```

## 另见

- [简单查询](./feature-simple-queries.md) —— 在查询中使用选项
- [交互式会话](./feature-interactive-conversations.md) —— 在客户端中使用选项
- [MCP 服务器](./feature-mcp-servers.md) —— 配置 MCP 服务器
- [钩子](./feature-hooks.md) —— 钩子配置
- [权限](./feature-permissions.md) —— 权限系统
