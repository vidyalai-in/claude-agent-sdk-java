# ClaudeAgentOptions API 参考

配置选项构建器。

> **关于本译文**：英文文档是唯一权威版本。本译文可能滞后于[英文原文](../api-claude-agent-options.md)；若两者不一致，以英文为准。代码块保持与英文原文完全一致，未作翻译。

## 类概览

```java
public final class ClaudeAgentOptions
```

使用 builder 模式的不可变配置对象。

## 创建选项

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

## 全部配置选项

会变成 CLI 标志的选项会把取值附加在标志上，作为单个 `--flag=value` 参数发送（自 0.2.9 起；此前是两个参数）。`--settings`、`--mcp-config` 的 JSON 以及普通的 `extraArgs` 取值仍保持两个参数。以 null 到达其标志的取值会抛出指明该标志的 `CLIConnectionException`。参见[传输层 → 选项值以 `--flag=value` 形式传递](./feature-transport-layer.md#选项值以---flagvalue-形式传递029)。

### 工具配置
- `tools(Object)` —— 工具列表或预设
- `allowedTools(List<String>)` —— 白名单
- `disallowedTools(List<String>)` —— 黑名单

### 系统提示词
- `systemPrompt(String)` —— 自定义系统提示词（`--system-prompt=<text>`；未设置时发送 `--system-prompt=`，即不使用系统提示词）
- `systemPrompt(SystemPromptPreset)` —— Claude Code 预设，可选带上 `append`、`excludeDynamicSections` 与 `snapshot`
- `systemPrompt(SystemPromptCustom)` —— 还能设置 `snapshot` 的自定义提示词；`SystemPromptCustom.of(prompt, snapshot)`。`prompt` 为 null 时会在 `connect()` 时抛出 `CLIConnectionException`
- `systemPrompt(SystemPromptFile)` —— 从文件加载的提示词（`--system-prompt-file=<path>`）。`path` 为 null 时会在 `connect()` 时抛出 `CLIConnectionException`

`snapshot`（仅限预设形式和自定义形式）控制会话是保留其在第一次请求时记录的提示词（`true`），还是每次请求都重新构建（`false`）；它以 `systemPromptSnapshot` 的形式随 `initialize` 请求发送，为 `null` 时省略。需要 Claude Code 2.1.257+。参见[配置选项 → 快照](./feature-configuration-options.md#快照snapshot)。

### MCP 服务器
- `mcpServers(Map<String, McpServerConfig>)` —— 服务器配置，序列化为 `{"mcpServers": {...}}` 后传给 `--mcp-config`（作为两个参数发送：先是标志，再是 JSON）
- `mcpServers(Path)` / `mcpServersPath(Path)` —— MCP 配置文件，原样传给 `--mcp-config`
- `mcpServersJson(String)` —— 内联的 MCP 配置 JSON，原样传给 `--mcp-config`
- `strictMcpConfig(boolean)` —— 为 `true` 时，CLI 会忽略项目的 `.mcp.json`、用户/全局设置以及插件提供的 MCP 服务器 —— 只加载通过 `mcpServers(...)` 传入的服务器。对应 `--strict-mcp-config`。

### 权限
- `permissionMode(PermissionMode)` —— 权限模式
- `permissionPromptToolName(String)` —— 用于提示的工具
- `canUseTool(CanUseTool)` —— 自定义回调。**仅在 `"ask"` 决策时触发** —— 对于已经被 `allowedTools`、`permissionMode` 或 `permissions.allow` 规则放行的工具调用不会触发。若要不论决策如何都拦截每一次调用，请使用 `PreToolUse` 钩子。如果该回调明显被整工具级的 `allowedTools` 条目或 `BYPASS_PERMISSIONS` 遮蔽，SDK 会在连接时记录一条提示性的 `WARNING`；参见[遮蔽警告](feature-permissions.md#遮蔽警告)。
- `askWhenAutoModeCannotCheck(boolean)` —— 当 auto 模式的安全检查不可用时（例如位于会丢弃该检查的网关之后），把 CLI 原本会拒绝的工具调用改为交给 `canUseTool`，并设置 `ToolPermissionContext.autoModeUnchecked()`。仅当有人实际回答 `canUseTool` 时才开启它：一个放行一切的回调会让这些调用在没有任何检查的情况下运行。当检查失败或超时时，以及在 auto 模式的拒绝规则下，调用仍会被拒绝；没有 `canUseTool` 时不起作用。通过 `initialize` 控制请求发送，且仅在为 `true` 时发送。需要 Claude Code 2.1.339+（自 0.2.9 起）。参见 [askWhenAutoModeCannotCheck()](./feature-configuration-options.md#askwhenautomodecannotcheck) 和[权限 → 无法检查的 auto 模式调用](./feature-permissions.md#无法检查的-auto-模式调用)

### 会话
- `continueConversation(boolean)` —— 继续上一个会话（`--continue`）。设置了 `sessionStore` 时，会改为恢复存储中最近的非支线会话；存储为空（或只包含支线会话）时则开始一个新会话；使用存储时从不发送 `--continue`（自 0.2.9 起）。参见 [continueConversation()](./feature-configuration-options.md#continueconversation)
- `resume(String)` —— 恢复指定会话
- `forkSession(boolean)` —— 分叉所恢复的会话
- `resumeSessionAt(String)` —— 截断式恢复：所恢复的会话只加载到该会话记录条目 UUID（含）为止，从更早的时点分叉。需与 `resume` 配合使用，通常还要配合 `forkSession`。接受任意会话记录条目 UUID —— 通常是实时观察到的 `AssistantMessage.uuid()`，或来自 `ClaudeSDK.getSessionMessages(...)` 的 `SessionMessage.uuid()`。以 `--resume-session-at=<value>` 形式传出。参见[截断式恢复](./feature-session-history.md#截断式恢复)。
- `resumeDropsTurn(String)` —— 与 `resumeSessionAt` 一起使用：本次截断打算丢弃的那一轮用户提示词的 UUID。CLI 随后会在加载时校验分叉点之后的*每一个*条目都属于该轮次，否则拒绝 —— 这样一来，会话在轮次中途吸收的排队用户消息或任务通知就绝不会被悄悄丢掉。被拒绝时会抛出异常，其消息中含有 `Resume rejected by --resume-drops-turn:`；应把它视为确定性的结果，直接改为普通恢复，而不是重试。只要非 null 就会转发，因此空字符串也会抵达 CLI，并在那里作为格式错误被拒绝，而不是悄悄使该保护失效。以 `--resume-drops-turn=<value>` 形式传出。
- `sessionStore(SessionStore)` —— 将会话记录镜像到外部存储，并可从中恢复（参见 [Session Store](./feature-session-store.md)）。设置后，SDK 会向 CLI 传递 `--session-mirror`，并把 `transcript_mirror` 帧路由到 `store.appendAsync(...)`。预检校验会拒绝在不支持 `listSessions()` 的情况下使用 `continueConversation + sessionStore`，以及 `sessionStore + enableFileCheckpointing`。每个 `ResultMessage` 都只会在存储已保存该轮之后才交付。自 0.2.7 起，慢速存储在此期间不再拖住控制调用：result 及其后的消息会被暂存，而读取线程继续读取。`close()` 仍会等待最后一次刷新，默认最多 181 秒。
- `sessionStoreFlush(SessionStoreFlushMode)` —— 会话记录镜像条目何时刷写到 `sessionStore`。`BATCHED`（默认）会合并条目，并在每轮结束时、或缓冲区超过 500 条 / 1 MiB 时刷写一次；`EAGER` 会在每一帧之后调度一次后台刷写，以实现接近实时的投递。未设置 `sessionStore` 时该项被忽略。参见[刷写模式](./feature-session-store.md#刷写模式batched-与-eager)。
- `loadTimeoutMs(long)` —— 在恢复物化期间，`store.loadAsync()` / `listSubkeysAsync()` 每次调用的超时（毫秒，默认 `60_000`）。取值 `0` 表示立即超时；取很大的值相当于禁用超时。

### 限制
- `maxTurns(Integer)` —— 最大会话轮数；`0` 视为未设置，不发送 `--max-turns`
- `maxBudgetUsd(Double)` —— 最大花费（美元）
- `maxBufferSize(Integer)` —— stdout 缓冲区最大字节数
- `thinking(ThinkingConfig)` —— 扩展思考配置
- `effort(String)` —— 思考深度级别（`"low"`、`"medium"`、`"high"`、`"xhigh"`、`"max"`）。`"xhigh"` 是 Opus 4.7 专有的，在其他模型上会回退为 `"high"`。
- `effort(EffortLevel)` —— 同上，但使用 [`EffortLevel`](feature-configuration-options.md#effortlevel-枚举) 枚举（`LOW`、`MEDIUM`、`HIGH`、`XHIGH`、`MAX`）以获得类型安全。传入 `null` 可清除。
- `maxThinkingTokens(Integer)` —— **已废弃**，请改用 `thinking()`。在较新的模型上，该值只被视为开/关（0 = 禁用，其他任何值 = 自适应）
- `maxMsgQSize(Integer)` —— 消息队列最大长度（默认 1000，至少为 1）。队列满时，读取线程会暂停，直到你消费一条消息（背压）；不会丢弃任何消息。这是一个软上限：当一个出站控制请求（`interrupt()`、`setModel()` 等）在等待应答时，读取线程会越过上限继续读取，以便应答能够到达；而当慢速 `sessionStore` 暂存着消息时，读取会在上限的四倍处遇到硬性上限而停止（自 0.2.7 起），从而使内存保持有界

### 模型
- `model(String)` —— AI 模型名称；空字符串不发送 `--model`（`fallbackModel`、`permissionPromptToolName`、`resume`、`sessionId` 和 `settings` 同理）
- `fallbackModel(String)` —— 回退模型
- `betas(List<SdkBeta>)` —— Beta 功能

### 环境
- `cwd(Path)` —— 工作目录
- `cliPath(Path)` —— 自定义 CLI 路径（Windows 的 `.bat`/`.cmd` 路径会被拒绝；见下文）。未设置时，SDK 会自动搜索 CLI；在 Windows 上只会找到 `claude.exe`，先在绝对路径的 `PATH` 条目中查找，然后是 `~/.local/bin/claude.exe`。**自 0.2.9 起的破坏性变更：** 自行解析 `--flag value` 对的包装脚本必须接受 `--flag=value`；参见 [cliPath()](./feature-configuration-options.md#clipath)
- `allowUnsafeWindowsBatchCli(boolean)` —— 放弃对 Windows 批处理脚本的拒绝策略；同时还要求设置 `-Djdk.lang.Process.allowAmbiguousCommands=false`，并会拒绝任何参数中的 cmd.exe 元字符（默认 `false`）。在不存在 `claude.exe` 时，还允许 CLI 发现返回 `claude.cmd`/`claude.bat` 垫片
- `settings(String)` —— 设置文件路径或内联 JSON 字符串；原样传给 `--settings`（两个参数；以 `-` 开头的路径会以 `./<path>` 发送），或者在设置了沙箱时被加载，并把 `sandbox` 选项按键合并进其 `sandbox` 块后作为一个 JSON 字符串发送（自 0.2.9 起）。相对路径相对于 `cwd` 解析；为该合并而加载设置失败时，`connect()` 会以 `CLIConnectionException` 失败。参见 [settings()](./feature-configuration-options.md#settings)
- `addDirs(List<Path>)` —— 额外的上下文目录
- `env(Map<String, String>)` —— 环境变量，合并到继承的环境之上。SDK 还会设置 `CLAUDE_CODE_ENTRYPOINT`（可覆盖）、`CLAUDE_AGENT_SDK_VERSION`，以及 `CLAUDE_CODE_SDK_READS_SESSION_STATE=1`（除非已经出现该变量），并去掉继承来的 `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP`；参见 [env()](./feature-configuration-options.md#env)
- `clientApp(String)` —— 你的应用／库标识符（例如 `"my-app/1.0.0"`），以 `CLAUDE_AGENT_SDK_CLIENT_APP` 的形式随 API 请求发送；优先于 `env` 和继承来的值，`""` 表示不发送。参见 [clientApp()](./feature-configuration-options.md#clientapp)
- `extraArgs(Map<String, ? extends @Nullable String>)` —— 额外的 CLI 标志；键不带前导 `--`，值为 `null` 或空白时表示不带值的标志。取值以两个参数（`--key`、`value`）发送，以 `-` 开头时则以 `--key=value` 发送。按 map 的迭代顺序传递（顺序重要时请使用 `LinkedHashMap`）。设置了 `sandbox` 时，若 `settings` 为 null，`"settings"` 条目会与沙箱合并，并且永远不会作为第二个 `--settings` 标志发送（自 0.2.9 起）；参见 [extraArgs()](./feature-configuration-options.md#extraargs)

### 回调
- `stderrCallback(Consumer<String>)` —— 每读到一行 CLI stderr 调用一次（按 `\n` 拆分，去掉行尾空白，跳过空行）。未设置时，CLI 继承 JVM 的 stderr；参见 [stderrCallback()](./feature-configuration-options.md#stderrcallback)

### 钩子
- `hooks(Map<HookEvent, List<HookMatcher>>)` —— 钩子回调。`HookMatcher` 可以设置 `timeoutSeconds` 和 `onFailure` 策略（`HookOnFailure.CONTINUE` 或 `BLOCK`）；参见[钩子 → 失败策略](./feature-hooks.md#失败策略onfailure)
- `includeHookEvents(boolean)` —— 为 `true` 时，CLI 会把钩子的生命周期事件（`PreToolUse`、`PostToolUse`、`Stop` 等）作为 `HookEventMessage` 对象推送到消息流中。`SessionStart` 和 `Setup` 钩子事件无论如何都会发出。对应 `--include-hook-events`。参见[钩子 → 消息流上的钩子生命周期事件](./feature-hooks.md#消息流上的钩子生命周期事件)。

### 高级
- `user(String)` —— **已弃用，不受支持。** 设置后 `connect()` 会抛出 `CLIConnectionException`，因为 Java 无法以另一个操作系统用户的身份运行 CLI；参见 [user()](./feature-configuration-options.md#user)
- `includePartialMessages(boolean)` —— 每个 API 流事件输出一条 `StreamEvent`（`--include-partial-messages`）
- `verbatimPrompts(boolean)` —— 把 SDK 发送的每条用户消息都标记为 `client_composed`，让 Claude Code 原样投递：不做 `@path` 展开，也不分派斜杠命令。开启期间会覆盖单条消息上的取值。需要 Claude Code 2.1.248+（在更旧的 CLI 上 SDK 会发出警告）。参见 [verbatimPrompts()](./feature-configuration-options.md#verbatimprompts)
- `forwardSubagentText(boolean)` —— 为 `true` 时，子 agent 的文本块与思考块会与始终转发的 `tool_use` / `tool_result` 块一起被转发到消息流中。通过 `initialize` 控制请求发送（没有对应的 CLI 标志）。参见 [Agent → 观察子 agent 的输出](./feature-agents.md#观察子-agent-的输出)。
- `waitForBackgroundAgents(boolean)` —— 为 `true` 时，`ClaudeSDKClient.receiveResponse()` 会越过 `ResultMessage` 继续产出消息，包括 Claude 在某个后台子 agent 完成时运行的轮次及其 `ResultMessage` 对象，直到 Claude 报告自己处于空闲状态。只要 SDK 看到其启动的某个后台子 agent 或 workflow 正在运行，就没有时间限制；轮次之间的其他忙碌时间会在经过 `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`（先从 `env` 读取，再从进程环境读取；默认 10 分钟，`0` 表示不限制）后结束等待。不会等待后台 shell 命令。此时每个提示词都会附带 `uuid` 发送。需要 Claude Code 2.1.284+；设置了 `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` 或 `CLAUDE_CODE_SDK_READS_SESSION_STATE=0` 时不起作用。`ClaudeSDK.query()` 会忽略它（自 0.2.9 起）。参见 [waitForBackgroundAgents()](./feature-configuration-options.md#waitforbackgroundagents) 和[交互式会话 → 等待后台子 agent](./feature-interactive-conversations.md#等待后台子-agent)
- `agents(Map<String, AgentDefinition>)` —— 自定义 agent
- `settingSources(List<SettingSource>)` —— 设置来源（空列表会通过 `--setting-sources=` 禁用所有来源，使会话与文件系统设置隔离；不设置则保留 CLI 默认值，即加载所有来源）
- `skills(List<String>)` —— Skills 白名单（会自动向 `allowedTools` 注入 `Skill(name)`，并把 `settingSources` 默认设为 user/project）。名称必须完全精确 —— 通配符、规则分隔符以及首尾空白都会在 `connect()` 时抛出 `IllegalArgumentException`
- `skillsAll()` —— 启用所有被发现的 skill（自动注入裸的 `Skill` 工具）
- `sandbox(SandboxSettings)` —— Bash 命令的沙箱：沙箱内的命令可以读取、写入和访问哪些内容（Claude Code 自己的工具则遵循权限规则）。按键合并进 `settings` 的 `sandbox` 块（自 0.2.9 起；此前会替换整个块）：该选项设置的键优先，留为 `null` 的键保留 `settings` 中的值；`filesystem.denyRead`、`filesystem.denyWrite`、`network.deniedDomains`、`credentials.files` 和 `credentials.envVars` 会被合并；`ripgrep` 和 `network.tlsTerminate` 被整体替换；而 `settings` 中的 `filesystem.disabled: true` 与代理端口在会抵消该选项时会被丢弃。参见 [sandbox()](./feature-configuration-options.md#sandbox) 和[与 settings 合并](./feature-configuration-options.md#与-settings-合并)
  - `SandboxSettings` 组件（JSON 键即组件名）：`enabled`、`autoAllowBashIfSandboxed`、`excludedCommands`、`allowUnsandboxedCommands`、`network`（`SandboxNetworkConfig`）、`ignoreViolations`（`SandboxIgnoreViolations`）、`enableWeakerNestedSandbox`，以及自 0.2.9 起的 `failIfUnavailable`、`filesystem`（`SandboxFilesystemConfig`）、`credentials`（`SandboxCredentialsConfig`）、`enableWeakerNetworkIsolation`、`allowAppleEvents`、`ripgrep`（`SandboxRipgrepConfig`）。`SandboxSettings.builder()` 自 0.2.9 起提供；7 参数构造函数仍然可用
  - `SandboxNetworkConfig`：`allowedDomains`、`deniedDomains`、`allowManagedDomainsOnly`、`allowUnixSockets`、`allowAllUnixSockets`、`allowLocalBinding`、`allowMachLookup`、`httpProxyPort`、`socksProxyPort`，以及自 0.2.9 起的 `strictAllowlist` 和 `tlsTerminate`（`SandboxTlsTerminateConfig(caCertPath, caKeyPath)`）。`SandboxNetworkConfig.builder()` 自 0.2.9 起提供；9 参数和 5 参数构造函数仍然可用
  - `SandboxFilesystemConfig`（自 0.2.9 起）：`allowWrite`、`denyWrite`、`denyRead`、`allowRead`、`allowManagedReadPathsOnly`、`disabled`；工厂方法 `denyingRead(paths)`
  - `SandboxCredentialsConfig`（自 0.2.9 起）：`files`（`SandboxCredentialFileEntry`）、`envVars`（`SandboxCredentialEnvVarEntry`）、`allowPlaintextInject`、`awsPairs`（`SandboxAwsPair`）、`sigv4`（`SandboxSigv4Config`）；工厂方法 `ofFiles(...)` / `ofEnvVars(...)`
  - `SandboxCredentialFileEntry`：`path` 和 `mode`（`SandboxCredentialMode.DENY`/`MASK`）为必填项；仅限 mask 的 `extract`、`onExtractNoMatch`（`SandboxExtractNoMatch.WARN`/`DENY`/`ERROR`）、`decode`（`SandboxCredentialDecode.JWT`）、`maskClaims`、`maskDuplicates`、`injectHosts`。`SandboxCredentialEnvVarEntry`：`name` 和 `mode` 为必填项；仅限 mask 的字段与前者相同，但没有 `maskDuplicates`
  - `SandboxAwsPair`：`accessKeyIdVar` 和 `secretAccessKeyVar` 为必填项，`sessionTokenVar` 可选。`SandboxSigv4Config`：`streaming`、`presigned`、`sigv4a`，每一项都是 `SandboxSigv4Handling.DENY`（默认）或 `PASSTHROUGH`。`SandboxRipgrepConfig`：`command` 为必填项，另有 `args`
  - 以 `null` 传入的必填组件会在构造 record 时抛出指明该组件的 `NullPointerException`
- `plugins(List<SdkPluginConfig>)` —— 本地插件目录，`SdkPluginConfig.local(path)` → `--plugin-dir=<path>`；其他任何类型都会在 `connect()` 时抛出 `IllegalArgumentException`，path 为 null 时则抛出 `CLIConnectionException`
- `outputFormat(Map<String, Object>)` —— 输出格式
- `enableFileCheckpointing(boolean)` —— 为 `rewindFiles()` 启用文件检查点；不能与 `sessionStore` 同时使用

## 另见
- [配置选项指南](./feature-configuration-options.md)
