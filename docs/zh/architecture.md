# 架构概览

本文档全面介绍 Claude Agent SDK for Java 的架构、设计模式与内部结构。

> **关于本译文**：英文文档是唯一权威版本。本译文可能滞后于[英文原文](../architecture.md)；若两者不一致，以英文为准。代码块与结构图保持与英文原文完全一致，未作翻译。

## 目录
- [高层架构](#高层架构)
- [核心组件](#核心组件)
- [设计模式](#设计模式)
- [数据流](#数据流)
- [并发模型](#并发模型)
- [类型系统](#类型系统)
- [依赖](#依赖)

## 高层架构

SDK 采用分层架构，各层职责清晰分离：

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

## 核心组件

### 1. 公开 API 层

#### ClaudeSDK（facade）
- **用途**：用于简单、无状态查询的静态 facade
- **适用场景**：一次性提问、批处理、发完即走的操作
- **关键方法**：
  - `query(String prompt)` —— 使用默认值的简单查询
  - `query(String prompt, ClaudeAgentOptions options)` —— 带自定义选项的查询
  - `query(Iterator<Map> stream, ClaudeAgentOptions options)` —— 流式查询
  - `queryForText()` / `queryForResult()` —— 便捷方法
  - `createClient()` —— ClaudeSDKClient 的工厂方法
  - `createSdkMcpServer()` —— MCP 服务器的工厂方法

**设计模式**：Facade + Factory

#### ClaudeSDKClient
- **用途**：用于多轮会话的交互式、有状态客户端
- **适用场景**：聊天界面、类 REPL 的交互、长时运行的会话
- **关键方法**：
  - `connect()` —— 建立连接
  - `sendMessage()` / `query()` —— 发送消息
  - `receiveMessages()` / `receiveResponse()` —— 接收消息。启用 `waitForBackgroundAgents(true)`（自 0.2.9 起）时，`receiveResponse()` 返回一个 `UntilIdleIterator`，它会越过 `ResultMessage` 继续读取，直到 CLI 报告空闲（参见[读取到空闲为止](#读取到空闲为止waitforbackgroundagents)）
  - 控制方法：`interrupt()`、`setModel()`、`setPermissionMode()` 等
  - 在接收循环内部调用 `disconnect()` / `close()` 会无错误地结束该循环
- **线程安全**：部分线程安全，并有明确文档化的保证。`connect()`、`disconnect()` 和 `close()` 在同一把生命周期锁上串行执行（自 0.2.6 起）；在 `connect()` 期间到来的 `close()` 会使连接操作释放一切并抛出 `IllegalStateException`
- **资源管理**：实现 AutoCloseable 以便正确清理

**设计模式**：Builder + 资源管理（try-with-resources）

### 2. 配置层

#### ClaudeAgentOptions
- **用途**：使用 builder 模式的不可变配置对象
- **特性**：
  - 30 多个配置选项
  - 借助枚举与密封接口实现类型安全的 API
  - 流畅的 builder，并提供 `toBuilder()` 以便修改
- **主要配置领域**：
  - 工具：`tools()`、`allowedTools()`、`disallowedTools()`
  - 权限：`permissionMode()`、`canUseTool()`
  - 会话：`continueConversation()`、`resume()`、`forkSession()`、`sessionStore()`、`loadTimeoutMs()`
  - 限制：`maxTurns()`、`maxBudgetUsd()`、`maxThinkingTokens()`
  - 模型：`model()`、`fallbackModel()`、`betas()`
  - 环境：`cwd()`、`env()`、`cliPath()`
  - 钩子：`hooks()`
  - MCP：`mcpServers()`
  - Agent：`agents()`（通过 stdin 的 initialize 请求发送，无大小限制）
  - 系统提示词：`systemPrompt()` —— 字符串、`SystemPromptPreset`、`SystemPromptCustom` 或 `SystemPromptFile`
  - 高级：`sandbox()`（自 0.2.9 起按键合并进 `settings` 的 `sandbox` 块）、`outputFormat()`、`enableFileCheckpointing()`、`forwardSubagentText()`、`verbatimPrompts()`、`askWhenAutoModeCannotCheck()`、`waitForBackgroundAgents()`

**设计模式**：Builder + 不可变对象

### 3. 协议与控制层

#### QueryHandler
- **用途**：在 Transport 之上管理双向控制协议
- **职责**：
  - 控制请求/响应的路由
  - 钩子回调
  - 工具权限回调
  - 消息流式传输
  - 初始化握手（包含钩子、agent 定义、`excludeDynamicSections`、`systemPromptSnapshot`、技能白名单、`forwardSubagentText`，以及自 0.2.9 起仅在为 true 时发送的 `askWhenAutoModeCannotCheck`）
  - **提示词标记**：启用 `verbatimPrompts` 时，`streamInput()` 写出的每条用户消息都会带上 `client_composed: true`（由 `stampUserMessage` 完成，它复制而不修改原对象）；`ClaudeSDKClient` 也以同样方式标记自己写出的消息
  - **提示词跟踪**（自 0.2.9 起，仅在 `readUntilIdle`，即 `waitForBackgroundAgents` 下）：`trackPrompt()` 为每条用户消息赋予一个 `uuid`（在副本上进行，保留调用方已设置的非空字符串 uuid），并把它记为未应答，直到某个结果应答了它；参见[读取到空闲为止](#读取到空闲为止waitforbackgroundagents)
  - **运行结束跟踪**：依据 CLI 的 `session_state_changed` 帧、进行中任务台账以及轮次间上限来决定 stdin 何时可以关闭，并丢弃 SDK 请求的 `sdk_host_only` 状态帧，除非 `readUntilIdle` 为 `receiveResponse()` 保留它们（参见 [stdin 的生命周期](#stdin-的生命周期与一次运行的结束)）
  - **权限应答**：把 `autoModeUnchecked` 传入 `canUseTool` 的上下文（仅当请求中为 JSON `true` 时才为 true，由 `StrictBooleanDeserializer` 读取），并且自 0.2.9 起，把消息为 null、空字符串或空白的 `PermissionResultDeny` 以 `"Permission to use <tool> has been denied."` 发送，因为 CLI 可能会把该消息放进错误工具结果中，而 API 会拒绝空的错误工具结果
  - MCP 服务器的生命周期管理
  - **可操作的错误替换**：在读取流的过程中跟踪最近一次错误结果的负载；当 `ProcessException` 跟在一个
    `is_error=true` 的 result 之后时，它会被替换为携带该负载的 `ResultException`，其消息为
    `"Claude Code returned an error result: <text>"`（依次由该 result 的 `errors` 数组、`result`
    文本、非 `success` 的 `subtype`、API 错误状态构造），而不是通用的
    `"Command failed with exit code N"`。遇到任何非 result、非 `session_state_changed` 的流量时重置。
    该异常对象会随合成的 `{"type":"error"}` 帧一同传递，因此消费者迭代器会连同其类型与负载一起
    重新抛出。
- **线程安全**：借助原子操作与同步实现完全线程安全
- **关键特性**：
  - 使用 CompletableFuture 的异步控制协议
  - 请求 ID 的生成与跟踪
  - 带**背压**的有界消息队列（`maxMsgQSize`，默认 1000）：队列满时，读取线程会等待消费者，而不是丢弃消息，
    与 Python SDK 中被 await 的发送一致。在 0.2.6 之前，等待了 5 秒的消息会被丢弃。流的结束以及任何错误
    都会被记录为终止状态，因此满的队列可以推迟它们，但绝不会丢失它们，之后才创建的迭代器也仍能看到它们
  - 该上限是**软性**的：当一个出站控制请求在等待其 `control_response` 时，读取线程会越过上限继续读取，
    因为应答也来自同一个 stdout。因此，一个不在消费消息的线程所发起的控制调用，不会因为队列已满而超时。
    队列仍是单一的 FIFO，顺序不变。`MirrorErrorMessage` 报告同样可以越过上限入队
  - **中断**：在 `hasNext()` 中等待时被中断的消费者，会得到一个由 `InterruptedException` 引起的
    `ClaudeSDKException`，并恢复中断标志，而不是正常的流结束。`close()` 在执行期间会清除中断标志，并在
    返回时重新设置它，因此被中断的调用者仍能优雅地关闭
  - **在回调中关闭**：在 `canUseTool`、钩子或 SDK MCP 回调中调用 `close()`，会取消该回调所服务的请求
    （它永远不会被应答），但既不会中断执行关闭的线程，也不会等待它
  - 后台读取线程（在 Java 21+ 上为虚拟线程）
  - 用于异步回调的控制执行器
  - **超时**：*出站*控制请求（SDK 发往 CLI，例如 `interrupt`、`setModel` 或 `setPermissionMode`）保留其
    60 秒期限；`initialize` 有自己的期限，由 `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` 设置。*入站*请求
    （`canUseTool`、钩子回调、SDK MCP 调用）自 0.2.6 起在 SDK 端没有期限，与 Python SDK 一致；它们在回调
    作答、收到 `control_cancel_request` 或 `close()` 时结束。钩子 matcher 自身的 `timeout` 由 CLI 强制执行
  - **宽松的控制响应**：没有已知 `request_id` 的 `control_response` 会被忽略，`"error"` 以外的任何
    `subtype` 都算作成功，不是对象的成功响应体会被读作空，因此格式错误的帧不会再杀死读取线程
  - **会话记录镜像的等待**：每个 `result` 之前、流结束时以及关闭时的刷写都会被等待，且没有外层上限
    （在 0.2.6 之前会在 5 秒时被切断），因此当消费者看到某一轮的结果时，存储中已保存该轮，并且该轮的任何
    `MirrorErrorMessage` 都会先于其 `ResultMessage` 到达。自 0.2.7 起，读取线程不再等待 result 之前的刷写：
    result 及其后的消息被暂存在有序的分段中，每个分段在其刷写完成时释放，而控制帧照常流动。镜像错误按排空
    编号（`MirrorErrorSink`）路由到其所先于的 result 所在的分段。被暂存的消息计入队列的软上限；只要有消息被
    暂存，即使有控制请求待处理，读取线程也会在 `maxMsgQSize` 四倍处的硬性上限停下（没有暂存消息时则没有该
    上限，因为消费者可以排空队列）。流结束只会在所有暂存分段和最后一次刷写完成之后才发布。批处理器自身为每次
    刷写设定了上限；参见
    [TranscriptMirrorBatcher](#transcriptmirrorbatcher内部)

**设计模式**：异步请求/响应 + Observer（用于钩子）

#### MessageParser
- **用途**：解析来自 CLI 的 JSON 消息并转换为类型化的 Message 对象
- **特性**：
  - 基于 Jackson 的 JSON 解析
  - 支持所有消息类型（user、assistant、system、result、stream_event）
  - 内容块解析（text、thinking、tool_use、tool_result）
  - 错误处理与校验
  - 宽松的可选字段（自 0.2.6 起）：显式的 `null`、类型错误的可选字段或非字符串的 `type`，都不再使整帧失败。
    类型化字段无法容纳的线上值仍然可读（`UserMessage.toolUseResultRaw()`、`AssistantMessage.errorRaw()`、
    `TaskNotificationMessage.statusValue()`）

**设计模式**：Parser + Factory

### 4. 传输层

#### Transport 接口
- **用途**：与 Claude Code 通信的抽象 I/O 层
- **默认实现**：SubprocessCLITransport
- **自定义实现**：支持连接远程的 Claude Code
- **关键方法**：
  - `connect()` —— 建立连接
  - `write(String data)` —— 发送数据
  - `readMessages()` —— 以迭代器形式接收消息
  - `endInput()` —— 关闭输入流
  - `isReady()` —— 检查连接状态
  - `close()` —— 清理资源

**设计模式**：Strategy + Template Method

#### SubprocessCLITransport
- **用途**：使用子进程运行 Claude Code CLI 的默认传输
- **特性**：
  - 管理 CLI 子进程的生命周期
  - stdin/stdout 通信
  - 带可配置上限的缓冲读取
  - stdout 采用 NDJSON 分帧，只按 `\n` 拆分：以 `{` 开头但并非恰好一个 JSON 对象的完整行会引发
    `CLIJSONDecodeException`；其他非 JSON 行会被跳过（参见[传输层 → 行分帧](./feature-transport-layer.md#行分帧与背压026)）
  - 只有设置了 `stderrCallback` 时才为 stderr 建立管道，否则由 JVM 继承；接入管道的行按 Python SDK 的方式
    分帧，并逐行隔离异常（抛出异常的用户回调不会杀死读取循环）
  - 派生失败：只有可执行文件缺失才是 `CLINotFoundException`；其他任何失败都是 `CLIConnectionException`，
    并链接其 cause
  - 有时限的 `close()`：写锁 5 秒，stdin EOF 后等待 CLI 退出 5 秒，SIGTERM 后 5 秒，SIGKILL 后 5 秒。中断
    不会缩短任何一步：被中断的调用者仍会发送 stdin EOF 并等满宽限期，返回时中断标志会被重新设置。自 0.2.9
    起，宽限期过后仍存活的 CLI 会在 SIGTERM 之前得到一条 `WARNING`（`stoppedRunningCliWarning`）：它指明 pid 与
    宽限期，说明未完成的工作（例如回复、子 agent 或后台 shell 命令）已经丢失，并建议把 `ClaudeSDK.query()` 读到
    结束或使用 `waitForBackgroundAgents(true)`。SIGKILL 这一后备步骤以 `FINE` 级别记录
  - **参数形式**（自 0.2.9 起）：每个选项取值都以单个 `--flag=value` 参数发出（`flagWithValue`），因此以短横线开头的
    取值（系统提示词、模型名称、目录）永远不会被读作一个独立的标志；只有固定的 `stream-json` 取值保持分开。例外
    情况是刻意保持两个参数的：`--settings`（Claude Code 2.0.69 及更早版本会忽略 `--settings=<value>`；以 `-` 开头的
    取值只可能是路径，会加上 `./` 前缀）、由服务器 map 构建的 `--mcp-config` JSON，以及不以 `-` 开头的
    `String`/`Path` 形式 `mcpServers` 或 `extraArgs` 取值（`flagAndValue`；`extraArgs` 可能指定一个声明为不带取值的
    标志，而 CLI 会拒绝这类标志的 `--flag=value` 形式）。需要取值的标志收到 null 取值时（`SystemPromptCustom.prompt`、
    `SystemPromptFile.path`、插件路径），会抛出指明该标志的 `CLIConnectionException`
  - **沙箱合并**（自 0.2.9 起）：设置了 `sandbox` 时，该选项会按键合并到 `settings` 的 `sandbox` 块之上
    （`mergeSandboxSettings`），而不是替换它。嵌套对象会合并，但 `ripgrep` 和 `network.tlsTerminate` 会被整体替换；
    `filesystem.denyRead`、`filesystem.denyWrite`、`network.deniedDomains`、`credentials.files` 和
    `credentials.envVars` 会被合并（settings 中的条目在前，重复的字符串被去掉）；该选项设置的其他任何键都优先。
    `filesystem.disabled: true` 与 `settings` 中的代理端口在会抵消该选项时会被丢弃。`extraArgs` 中的 `"settings"` 会
    代替为 null 的 `settings`，此时永远不会作为第二个 `--settings` 标志发送
  - 仅在没有 `sessionStore` 时才发送 `--continue`（自 0.2.9 起）：有存储时，存储中存在的会话已经由
    [SessionResume](#sessionresume内部) 改写为 `--resume`，而没有可继续内容的存储会开始一个新会话，而不是让 CLI
    继续一份存储从未见过的本地会话记录
  - 自动清理进程
  - **JVM 关闭钩子**：一个静态的 `ConcurrentHashMap.newKeySet()` 跟踪每个被派生的 `Process`；在类初始化
    时注册的 `Runtime.addShutdownHook` 会对每个仍存活的子进程调用 `destroy()`，从而在父 JVM 先于
    `close()` 退出时不会泄漏游离的 `claude` 子进程。它对应 Python SDK 的 `atexit` 处理器。
- **实现细节**：
  - 使用 ProcessBuilder 管理子进程
  - 专用线程读取 stdout（在 Java 21+ 上为虚拟线程）
  - 使用 BufferedReader 按行解析
  - 使用 Jackson 进行 JSON 序列化/反序列化

**设计模式**：子进程管理 + 缓冲 I/O

### 5. MCP（Model Context Protocol）支持

#### SdkMcpServer
- **用途**：用于自定义工具的进程内 MCP 服务器
- **相对外部服务器的优势**：
  - 没有 IPC 开销（同一进程）
  - 部署更简单
  - 调试更容易
  - 可直接访问应用状态
- **特性**：
  - 工具注册与执行
  - 从 @Tool 注解自动生成 schema
  - 基于 CompletableFuture 的异步执行
  - 服务器信息，以及在 `2025-11-25` / `2025-06-18` / `2024-11-05` 之间进行的 `initialize` 版本协商
  - 类型化的 `@Tool` 参数 schema（`ToolSchemas`）：每种 Java 类型对应一个绑定，它同时驱动所发布的 schema
    与参数转换，因此 schema 绝不会接受方法无法接收的参数
  - 每个连接一个会话（`openSession()`）：工具与 schema 是共享的，而进行中的调用、它们的取消以及 `close()`
    则是每个客户端各自独立的
  - MCP 协议消息（`initialize`、`ping`、`tools/list`、`tools/call`）
  - 针对每个工具 `inputSchema` 的参数校验，在服务器构造时一次性编译
  - 取消：`notifications/cancelled` 会结清挂起的调用，并向处理函数发出信号
- **消息分类**：带 `id` 的 `method` 是请求，会被应答；不带 `id` 的 `method` 是通知，按 JSON-RPC 的要求
  *绝不*应答 —— 取而代之的是对外层控制请求作确认。没有 `method` 的消息是响应或垃圾，会被忽略：本服务器
  不会向 CLI 发送任何请求，因此以那种方式到来的东西都不该由它来匹配。
- **失败分类**：`tools/call` 可能遇到的一切都是*工具执行错误* —— 一个携带 `isError: true` 的结果 ——
  包括未知工具、不符合 schema 的参数以及抛出异常的处理函数。JSON-RPC 错误则专门留给*模型*既不会造成也
  永远看不到的情形：未实现的方法（`-32601`）、格式错误的 `params`（`-32602`），以及被 CLI 取消的调用
  （`-32800`）。`isError` 结果会作为模型可读并可据以纠正的工具输出送达；而 JSON-RPC 错误表示该请求
  根本无法被处理。
- **失败即关闭的校验**：每个 `inputSchema` 都会在构造时对照其自身方言的元 schema 做检查，未通过的工具
  会被记录并变为不可调用。否则校验器会接受一个格式错误的 schema 并据此做出错误的校验 ——
  `{"type": "bogus"}` 什么都匹配不上，`"properties": "a string"` 会被忽略 —— 于是处理函数会在无人
  检查过的参数上运行，或者每次调用都以错误的理由失败。

#### McpMessageHandler
- **用途**：这正是 `McpSdkServerConfig` 实际持有的接缝，使应用可以自行提供 MCP 服务 —— 资源、提示词、
  补全，或者对第三方 MCP 库的适配 —— 而不必使用 `SdkMcpServer`。
- **契约**：`handleMessage` 对请求返回 JSON-RPC 响应，对任何不期待回复的消息返回 `null`。`close()` 的
  含义是"使用你的那个连接要走了"，而不是"关停"：一个处理器可以服务多个客户端，因此它必须是幂等的，
  并且保持可用。
- **每个客户端的会话**：每个客户端在启动时对每个服务器调用一次 `openSession()`，把该服务器的消息路由到
  返回的处理器，并在关闭时关闭该处理器。默认实现返回 `this`；`SdkMcpServer` 返回一个新的会话，因此共享
  同一个服务器的并发客户端不会在 JSON-RPC id 上冲突，不会取消彼此的调用，也不会在关闭时让彼此的调用失败。

#### ToolCallContext
- **用途**：让正在运行的工具得知它的调用已被取消。
- **它为何必须存在**：`CompletableFuture.cancel(true)` 并不会中断正在运行的任务 —— 它只是完成那个
  future，而工作照旧继续。若没有显式信号，取消只会终止*等待*而不会终止*工作*，于是带副作用的工具会在
  CLI 放弃之后继续施加这些副作用。

#### SdkMcpTool
- **用途**：工具定义与执行的包装
- **创建方式**：
  - `SdkMcpTool.create()` —— 以编程方式创建
  - `@Tool` 注解 —— 声明式创建
- **特性**：
  - 输入的泛型类型参数
  - 基于 CompletableFuture 的异步执行
  - 用于输入校验的 JSON Schema
  - 自动提取参数

**设计模式**：Command + Factory + 注解处理

### 6. SessionStore 子系统

#### SessionStore（适配器协议）
- **用途**：把会话记录镜像到外部存储（S3、Postgres、Redis、自定义后端），使会话的持久性超越本地磁盘，
  并可跨主机恢复。
- **必需方法**：`append(SessionKey, List<SessionStoreEntry>)`、`load(SessionKey)`。
- **可选方法**（带 `implements*()` 能力探测）：`listSessions`、`listSessionSummaries`、`delete`、
  `listSubkeys`。
- **同步 + 异步 API**：每个方法都有 `*Async`（`CompletableFuture`）变体。拥有原生非阻塞客户端的适配器
  （AWS SDK v2 async、R2DBC、Lettuce reactive）可直接覆写 `*Async` 方法以避免线程跳转。默认执行器通过
  `SessionStoreExecutor` 配置（每个任务一个线程；在 Java 21+ 上是虚拟线程，否则是守护平台线程）。

**设计模式**：Adapter + 能力协商 + 双 API（同步/异步）

#### TranscriptMirrorBatcher（内部）
- **用途**：缓冲 CLI 在 stdout 上发出的 `transcript_mirror` 帧，并把它们刷写到
  `store.appendAsync(...)`。
- **关键行为**：
  - 立即刷写的阈值：`MAX_PENDING_ENTRIES=500`、`MAX_PENDING_BYTES=1 MiB`。
  - 在每条 `result` 消息之前以及流结束 / 关闭时显式刷写。
  - 按 `filePath` 合并帧，使每个唯一文件在每次刷写时只产生一次 `append` 调用。
  - 有界重试：`MIRROR_APPEND_MAX_ATTEMPTS=3` 次尝试，退避为 `[200ms, 800ms]`。超时不重试（进行中的
    调用仍可能落地）。
  - 严格 FIFO 的排空：每次排空都串接在之前所有排空之后，因此即时排空与显式刷写都按入队顺序追加。
  - 有时限的完成：`flush()` 和 `close()` 总会在 `flushTimeoutMs()`（追加超时 × 尝试次数 + 退避，默认
    181 000 ms）内完成；超过这个时间后，future 照样完成，排空则在后台继续进行。
  - 路径落在所配置 `projectsDir` 之外的帧会被丢弃并给出警告。
  - 失败会以 `MirrorErrorMessage` 出现在消费者的消息流中 —— 绝不阻塞会话。

**设计模式**：生产者-消费者缓冲 + 指数退避重试

#### SessionResume（内部）
- **用途**：把已存储的会话物化到临时的 `CLAUDE_CONFIG_DIR`，以便 CLI 子进程能从本地磁盘恢复。
- **流程**：
  1. 通过 `store.loadAsync()` 加载条目（对于 `continueConversation`，则选出最近修改过的非支线会话）。当存储中
     没有可恢复或可继续的内容时，不会物化任何东西；自 0.2.9 起，传输层随后会省略 `--continue`，因此
     `continueConversation` 会开始一个新会话。
  2. 把 JSONL 写入一个布局类似 `~/.claude/` 的临时目录。
  3. 复制 `.credentials.json`（其中的 `refreshToken` 会被抹去，以防从临时目录消耗令牌）与
     `.claude.json`。在 macOS 上，当 `CLAUDE_CONFIG_DIR`、`ANTHROPIC_API_KEY` 和 `CLAUDE_CODE_OAUTH_TOKEN`
     都未设置时，会改为从钥匙串读取登录信息（`security find-generic-password`），与 Python SDK 一致。早于
     `CLAUDE_SECURESTORAGE_CONFIG_DIR` 的 CLI 会回退到这份副本。
  4. 当存储实现了 `listSubkeys` 时，物化子 agent 的会话记录与 `.meta.json` 附属文件。
  5. 以 `CLAUDE_CONFIG_DIR=<temp dir>` 派生 CLI（由 `applyMaterializedOptions` 完成，它还会设置 `resume` 并清除
     `continueConversation`）。自 0.2.9 起，它还会设置 `CLAUDE_SECURESTORAGE_CONFIG_DIR`，使 CLI 在调用方的配置目录
     而不是临时目录下，于操作系统凭据存储中查找登录信息。优先级：`options.env` 中的 `CLAUDE_SECURESTORAGE_CONFIG_DIR`
     保持不变；否则使用 `options.env` 中的 `CLAUDE_CONFIG_DIR`（其值为 null 时为 `""`）；否则让继承来的
     `CLAUDE_SECURESTORAGE_CONFIG_DIR` 透传；否则使用继承来的 `CLAUDE_CONFIG_DIR`，未设置时为 `""`（默认条目）。
     `options.env` 中的变量优先于继承来的变量，因此继承来的值无法选中另一个账户的登录。
  6. 断开连接时清理，遇到 Windows 杀软/索引器的临时锁定会重试。

**设计模式**：物化视图 + 重试清理

#### SessionStoreValidation（内部）
- **用途**：在派生子进程之前做预检选项检查。对无效组合抛出 `IllegalArgumentException` 予以拒绝：
  - `continueConversation + sessionStore` 要求 `store.implementsListSessions()`。
  - `sessionStore + enableFileCheckpointing` 会被拒绝（检查点只存在于本地）。

**设计模式**：快速失败校验

#### SessionStoreConformance（公开的测试辅助）
- **位置**：`in.vidyalai.claude.sdk.testing.SessionStoreConformance`
- **用途**：面向 `SessionStore` 适配器、与测试框架无关的 14 项行为契约测试套件。它使用纯粹的
  `AssertionError`，因此在任何测试框架下都能工作（JUnit、TestNG、Spock，或普通的 `main`）。

**设计模式**：契约测试

## 设计模式

### 1. 密封接口（模式匹配）
被广泛用于类型安全的消息处理：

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

**好处**：
- 编译期的穷尽式模式匹配
- 不需要 default 分支
- 保证类型安全
- 类型层次结构清晰

### 2. Builder 模式
用于配置对象：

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

**好处**：
- 配置可读性好
- 支持可选参数
- 对象不可变
- 可链式调用的 API

### 3. Facade 模式
ClaudeSDK 提供了简化的接口：

```java
// Simple facade
List<Message> messages = ClaudeSDK.query("Hello");

// Hides complexity of:
// - Transport creation
// - QueryHandler setup
// - Message parsing
// - Resource cleanup
```

**好处**：
- 常见用例的 API 很简单
- 隐藏内部复杂性
- 单一入口

### 4. 虚拟线程（并发）
在运行时提供的前提下，利用 Project Loom 实现轻量级并发。

SDK 以 Java 17 为编译目标，那里并不存在 `Thread.ofVirtual()`，因此每个线程与执行器都通过
`internal.Threads` 创建。它会一次性地以反射解析 Java 21 的入口点，存入 `static final` 方法句柄，并在
它们不存在时回退为具名的守护平台线程：

```java
// Background reader thread
Thread reader = Threads.start("ClaudeSDK-Reader-", () -> readLoop());

// Executor for control protocol
ExecutorService executor = Threads.newSingleThreadExecutor("ClaudeSDK-Reader-");
```

两条路径上的线程名完全相同，因此无论运行时如何，线程转储读起来都是一样的。设置
`-Dclaude.sdk.virtualThreads=false` 可在任何 JDK 上强制走平台线程路径。

**在 Java 21+ 上的好处**：
- 轻量级线程（可达数千个）
- 阻塞式 I/O 不会耗尽线程池
- 异步代码更简单
- 资源利用率更好

**在 Java 17-20 上**：同样的代码运行在守护平台线程上。这些执行器保持*无界*，而不是变成固定大小的池 ——
`QueryHandler` 的控制执行器会在 SDK MCP 工具调用期间驻留一个线程，而终止它的取消操作是作为另一个任务
到来的，因此有界的池会死锁。代价是每个进行中的控制请求占用一个操作系统线程，而不是一个虚拟线程。

### 5. CompletableFuture（异步操作）
用于异步回调与控制协议：

```java
// Permission callback
CompletableFuture<PermissionResult> future =
    canUseTool.apply(toolName, input, context);

// Control protocol request/response
CompletableFuture<ControlResponse> response =
    sendControlRequest(request);
```

**好处**：
- 非阻塞操作
- 可组合的异步链
- 错误处理
- 支持超时

## 数据流

### 查询执行流程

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

### 交互式客户端流程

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

### 钩子调用流程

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

### 控制请求的失败处理

每一个入站的 `control_request` 都在各自的线程上处理，并通过 `ExecutorService.submit(...)` 提交 ——
而它返回的 `Future` 无人读取。因此从处理函数中逃逸的 `Throwable` 过去会不留痕迹地消失；又因为 CLI 会
阻塞直到收到匹配的 `control_response`，整个运行就会挂起，而两侧都没有任何诊断信息。

因此 `handleControlRequest` 捕获的是 `Throwable` 而不是 `Exception`。任何失败都会被记录（普通异常为
`WARNING`，`Error` 为 `SEVERE`），并以一个错误控制响应作答，使 CLI 不会一直等待；真正的 `Error` 随后
会被重新抛出，而不是被吞掉。对于无法恢复出 `request_id` 的请求，就只能记录日志，因为没有可作答的对象。

这并非纸上谈兵。一个陈旧的、由 IDE 编译出的、携带"unresolved compilation problem" `Error` 的类，曾让
每一个 SDK MCP 控制请求都无声地挂起，直到这里的捕获范围被放宽。

### 被取消的控制请求

CLI 可以放弃它发出的某个控制请求（例如在某一轮被中断时），方法是发送一条带有相同 `request_id` 的
`control_cancel_request`。`QueryHandler` 会把它提交的每个处理函数保存在一个以 `request_id` 为键的 map
中；处理函数完成时会移除自己的条目，因此迟到的取消、或者指向未知 id 的取消都不会产生任何效果。收到取消时，
它会：

1. 取消用户回调返回的 `CompletableFuture`（钩子、`canUseTool`，或 SDK MCP 服务器的响应），使基于它
   组合的代码可以停止。对于 SDK MCP 工具调用，`SdkMcpServer` 会对此作出反应，取消该调用的
   `ToolCallContext`，与 `notifications/cancelled` 的做法相同；
2. 中断处理线程，这样也能触达那些阻塞自身线程的回调；并且
3. 不写出任何 `control_response`：CLI 已经不再等待它。

一个请求只会以一种方式结束 —— 被作答或被取消，由一次 compare-and-set 决定。输掉竞争的处理函数会丢弃
它的响应，输掉竞争的取消则什么也不做，因此取消永远不会在响应写入 stdin 的中途打断它。这与 Python SDK
的做法一致：Python SDK 会取消处理函数的任务并跳过响应。

`close()` 会对每个仍在应答中的入站请求立即做同样的处理，不应答其中任何一个。在 0.2.6 之前，它会先等待
这些请求最多 5 秒。

### stdin 的生命周期与一次运行的结束

> **`controlExecutor` 必须保持"每任务一线程"。** SDK MCP 工具调用会驻留其控制线程直到工具作答，而终止
> 它的 `notifications/cancelled` 是作为*另一个*控制请求到来的。在任何有界池下，那个取消都会排在它本
> 想取消的那次调用后面，从而死锁。没有测试能抓到它 —— 一个大小为二的固定池能通过所有测试。

当注册了钩子、SDK MCP 服务器或 `canUseTool` 权限回调时，只要 CLI 仍可能发起回调，控制协议就需要保持 stdin 打开，因此 `QueryHandler.streamInput()` 会等到**运行结束**之后才调用 `transport.endInput()`。这三者的服务方式相同 —— CLI 写出一个 `control_request` 并阻塞，直到 SDK 把匹配的 `control_response` 写入 stdin —— 因此三者都算作双向需求（`hasBidirectionalNeeds()`）。三者都没有时，提示词一写完 stdin 就会关闭。过早关闭并非无害，而且也不能简单地把关闭推迟到 `close()`：处于 stream-json 模式的 CLI **只**在 stdin EOF 时退出，那样会让一次性的 `query()` 永远挂住。

**不写出任何提示词的流**（自 0.2.9 起）。恢复一个工具调用被钩子延迟的会话时不会发送提示词：CLI 会自行重新运行被延迟的调用，而这次重新运行需要应用的钩子、`canUseTool` 和 SDK MCP 服务器。因此，当 `streamInput()` 结束时什么都没写出，它只在 CLI 报告有一次运行正在进行时（`cliHasRunUnderWay()`）才等待：最新的 `session_state_changed` 状态为 `running` 或 `requires_action`，或者在读到任何此类帧之前，`initialize` 响应带有 `resumes_deferred_tool: true`、或其 `session_state` 为上述状态之一。此时它会设置 `waitsWithoutPrompt`，让**任何** `idle` 都能结束运行，因为不会有针对我们某个提示词的结果到来。没有报告正在进行的运行时，stdin 会像以前一样立即关闭。Python 还会自动添加 `--await-initialize`，但只针对它所捆绑的 CLI；Java SDK 不附带任何 CLI，也从不添加它，因此使用 Claude Code 2.1.261 或更高版本的调用方需通过 `extraArgs` 以 null 取值传入 `"await-initialize"`。

微妙之处在于：**一个 `result` 帧结束的是一轮，而不是整个运行**。后台子 agent 会在它之后继续运行，完成时又会唤醒父级进行一次后续轮次。那一轮中的钩子、权限与 SDK MCP 请求同样需要 stdin。过早关闭会让这些请求以 `"Stream closed"` 失败，而且 —— 更隐蔽地 —— 会跳过 `PreToolUse` 钩子，于是内置工具在没有任何回调的情况下执行，拒绝型的门控钩子也就不再门控。

`QueryHandler` 依据两个来源判断运行何时结束。

**1. CLI 的会话状态（主要来源）。** 传输层会在 CLI 进程上设置 `CLAUDE_CODE_SDK_READS_SESSION_STATE=1`（除非调用方的 `options.env` 或继承的环境中已经出现该变量，不区分大小写）。支持它的 CLI 会发送标记为 `sdk_host_only: true` 的 `system` / `session_state_changed` 帧：当有后台 agent 仍然存活、或其完成仍欠着一轮时，状态保持 `running`；在等待宿主时为 `requires_action`；不再欠任何轮次时报告 `idle`。读取器会跟踪最新状态，并在帧到达消费者之前**丢弃标记为 `sdk_host_only` 的帧**；但在 `readUntilIdle`（`waitForBackgroundAgents`）下例外，此时这些帧会留在队列中供 `receiveResponse()` 使用，只有 `receiveMessages()` 会跳过它们。未标记的帧（因调用方通过 `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS` 选择接收而发送）会以同样的方式驱动运行结束，并被透传给消费者。

**2. 任务台账（后备来源，也是一道保护）。** `QueryHandler` 维护了一份进行中任务的台账，由 `system` 任务生命周期帧填充：

```
system: task_started (task_type ∈ DEFERRING_TASK_TYPES)  ─►  add task_id
system: task_notification                                ─►  remove task_id
system: task_updated (patch.status ∈ TERMINAL_TASK_STATUSES) ─► remove task_id
```

运行结束的规则全部在同一个 `runLock` 下执行：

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

有些宿主会在 result *之前*就发送 `idle`；此时由随后的 result 结束运行。完全不发送状态的 CLI（较旧的 CLI，以及尚未支持 `CLAUDE_CODE_SDK_READS_SESSION_STATE` 的 Claude Code 2.1.283）会让状态保持 `null`，于是第一个台账为空的 result 就会结束运行 —— 即 0.2.3 之前的行为。

**运行结束上限。** CLI 自己的后台等待上限只有在 stdin 关闭之后才开始计时，所以如果 SDK 自身没有上限，永远不结束的工作就会让 `running`（以及 stdin）永远保持打开。在一个 result 之后、CLI 仍报告 `running` 时，`QueryHandler` 会在一个来自 `Threads` 的线程上启动一个休眠器；如果它醒来之前没有新的轮次开始，它就结束运行。时长取自 `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`，读取方式与 CLI 看到它的方式相同 —— 先看 `options.env`，再看进程环境 —— 其中 `0` 表示不限制，任何不是非负整数的值都回退到 CLI 的默认值 600000 ms（10 分钟），超过 `Integer.MAX_VALUE` ms（约 24.8 天）的值会被截断到该上限。该上限只计算轮次**之间**的等待：

- 主线程的 `assistant` 或 `stream_event` 帧（`parent_tool_use_id == null`）表示一轮正在进行：上限计时停止，并且即使上限已经结束了运行，运行也会重新打开。子 agent 自己的消息**不会**让它停止 —— 它们正是这个上限要约束的工作。
- 一个 result 会让它重新开始计时；在 result 之后到达的 `running` 也会。
- `requires_action` 会让它停止，直到随后的 `running` 到来。
- 上限触发时仍在执行的受跟踪 agent 不会被切断；台账清空后，上限会重新开始计时。

每个休眠器都带有一个代号（generation number），清除或重新设置上限时都会递增该代号并中断休眠器，因此迟到醒来的休眠器会自行退出。

**重新打开。** 结束运行会完成一个 `CompletableFuture`；CLI 在此之后接手的工作（例如已完成的后台任务唤醒它）会换上一个新的 future，因此尚未开始等待的等待方 —— 仍在写提示词的 `streamInput` —— 也会等待这项新工作。`streamInput` 写出的每条提示词都各自对应一次运行：写出之前，运行会被重新打开，"已收到 result"也会被重置，因此多消息提示词等待的是其*最后*一条提示词的运行，而不是第一条的。一旦 stdin 已关闭或读取器已退出，运行就是最终状态、保持结束，并且对于 CLI 收尾期间到达的帧不会再设置上限。`close()` 与读取器的 `finally` 块都会结束运行，因此等待方永远不会挂住。

这个等待没有其他超时。Java 以前还会用 `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT`（60 秒）给它封顶，这会切断任何运行超过一分钟的后台 agent；这个封顶已经移除，`CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` 现在只用于设置 `initialize` 的超时。

`DEFERRING_TASK_TYPES` 是 `{"local_agent", "local_workflow"}`。这些排除是刻意为之而非疏漏：后台 shell
（`local_bash`）与监视器在设计上会无限期运行，而 teammate 在其整个生命周期内都保持 `running`，因此它们
都不会可靠地到达终态。跟踪其中任何一个，都会*永远*扣住关闭而不是短暂推迟 —— 而且由于进程不会退出，
连读取器的 `finally` 都不会运行。任何要加入这个集合的类型，都必须是能够可靠终止的类型。

`background_tasks_changed` 帧在两个方向上都会被忽略。那份负载是实时的*后台*集合，但子 agent 是在前台
注册的，之后才转为后台，并且不会再有第二次 `task_started` —— 因此依据它来收窄，恰恰会漏掉这份台账本
想保护的那个 agent；而依据它来扩大，则可能引入一个后续任何帧都不会清除的 id。

已知限制：对于不报告会话状态的 CLI，多消息提示词迭代器中较早一条提示词的 result 仍会结束运行，即使较晚的提示词已经在 CLI 端排队，因此那个较晚轮次中的控制请求可能会发现 stdin 已关闭。单消息提示词和字符串提示词这两种常见的一次性形态完全不受影响。

### 读取到空闲为止（`waitForBackgroundAgents`）

上文的运行结束机制决定的是 *stdin* 何时关闭。`ClaudeSDKClient` 从不在提示词之间关闭 stdin，因此对客户端而言问题有所不同：`receiveResponse()` 应该在哪里停止。默认情况下它会在第一个 `ResultMessage` 处停止，这会把后台子 agent 的后续轮次留给下一次读取，或者让它因 `disconnect()` 而丢失。自 0.2.9 起，`waitForBackgroundAgents(true)` 会把这个停止点移到 CLI 报告 `idle` 的地方。

`ClaudeSDKClient.connect()` 会把该选项作为 `readUntilIdle` 传给 `QueryHandler`；`ClaudeSDK.query()` 总是传入 `false`。开启后：

- **帧。** 读取器会把 `sdk_host_only` 的 `session_state_changed` 帧保留在队列中。`receiveMessages()` 的迭代器会跳过它们（`isHostOnlyFrame`），因此它们永远不会到达应用；`receiveResponse()` 会消费它们但不产出。
- **消费者侧的状态。** `receiveFrame(deadline, stop)` 从队列中取出下一个原始帧。它在一个 `messageArrived` 条件上等待，而不是使用阻塞式的 take，因此截止时间或停止检查永远不会取走一个随后无法返回的帧。每交出一个帧，它都会更新 `consumedSessionState`，即*消费者*取到的最后一个帧所对应的状态，而不是读取器的位置（读取器会领先）。处理器关闭后它会返回 `null`，这就是在循环内调用 `disconnect()` 能无错误地结束响应的方式。
- **提示词记账。** `trackPrompt()` 为每条用户消息赋予一个 `uuid` 并把它加入 `pendingPrompts`。一个结果会移除它在 `user_message_uuids`（或 `user_message_uuid`）中指明的提示词。对于结果中不指明提示词的 CLI，由应用自己的提示词启动的每个结果（没有 `origin`，或 origin kind 为 `human`）会应答最早的那个提示词，而自上一次应答以来没有写出新提示词时到来的 `idle` 会把它们全部清除。报告某个提示词 `completed`、`cancelled` 或 `discarded` 的 `command_lifecycle` 帧，会把它标记为在下一个结果或 `idle` 时丢弃，这样被 CLI 丢弃的提示词（例如被 `UserPromptSubmit` 钩子拦截）就不会让之后的每次响应都在其第一个结果处结束。

`ClaudeSDKClient.UntilIdleIterator` 驱动这一等待。它在以下情况结束：

- 在第一个结果处，如果 CLI 根本不报告会话状态；
- 在应答了本次调用某个提示词的结果处，如果另有提示词尚未应答或已排队（`queued_turn_count > 0`）；那个提示词属于下一次调用；
- 在 CLI 空闲后，于轮次之间读到的某个结果或 `idle` 处。其他帧永远不会结束它，即使状态读作 `idle`；
- 在某个 `idle` 之后 5 秒（`idleResultGrace`），如果本次调用自己的提示词到那时还没有开始一个轮次，或者某个 `idle` 在轮次内部到来而其结果没有随后到达（某些 CLI 版本会在结果之前发送 `idle`）；
- 在 `interrupt()` 之后，于没有未完成提示词的 `idle` 处，即使没有读到任何结果；
- 在发送了后一个提示词时，前提是本次调用已经读到它自己的回答；
- 在流结束时，或客户端断开连接时；
- 当 `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`（`QueryHandler.runEndCeiling`，取值和默认值都与运行结束上限相同）在两个轮次之间耗尽时。计时在每个结果、每个 `running` 以及最后一个受跟踪的后台 agent 完成时重新开始。在一个轮次进行期间（`system`/`init` 帧，或主线程的 `assistant` 或 `stream_event` 帧会开启一个轮次）、状态为 `requires_action` 时，以及任务台账中有后台 agent 或 workflow 正在运行时，计时都处于关闭状态。

每一步都在请求下一条消息时才运行，就像 Python 生成器那样，因此循环体对某条消息所做的事情（发送另一个提示词、调用 `interrupt()`）会在迭代器判断该消息是否结束了响应之前就被看到，并且循环体花费的时间不计入截止时间。后台 shell 不在台账中，Claude Code 也不会因为它们而报告自己忙碌，因此不会等待它们。

## 并发模型

### 线程架构

SDK 采用多线程架构（在 Java 21+ 上为虚拟线程，在 17-20 上为守护平台线程）：

1. **主线程**：用户应用的线程
2. **读取线程**：从 CLI 的 stdout 读取
3. **控制执行器**：用于异步控制协议操作的线程池
4. **流式执行器**：用于流式输入消息的可选线程
5. **钩子执行器**：每个进行中的钩子或工具调用一个线程

### 线程安全

- **AtomicBoolean**：用于连接状态与关闭状态
- **volatile**：用于 QueryHandler 与 Transport 的可见性
- **同步**：用于 connect() 以避免竞态条件
- **BlockingQueue**：线程安全的有界消息队列；队列满时会阻塞生产者（背压），而不是丢弃消息
- **ConcurrentHashMap**：线程安全的控制请求跟踪

### 资源管理

所有资源都实现了 AutoCloseable：

```java
try (ClaudeSDKClient client = ClaudeSDK.createClient()) {
    // Use client
} // Automatic cleanup: QueryHandler, Transport, Executors
```

## 类型系统

### 消息类型层次结构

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

两个密封层次结构都适合穷尽式 `switch`，这意味着新增成员对调用方而言是一次刻意的源码破坏事件。
`ContentBlock` 在 0.1.20 中新增了三个成员；而 `UnknownBlock` 的存在，使得*未建模*的类型根本不再需要
SDK 的改动 —— 解析器会把它们整体保留，并针对每种类型记录一次日志，而不是抛出异常。

### 配置类型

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

### 权限类型

```
PermissionResult (sealed interface)
    ├── PermissionResultAllow (record)
    └── PermissionResultDeny (record)
            ├── message: String   (blank → "Permission to use <tool> has been denied." on the wire, since 0.2.9)
            └── interrupt: boolean

ToolPermissionContext (record)       - canUseTool's third argument
    └── autoModeUnchecked: boolean   (since 0.2.9; see askWhenAutoModeCannotCheck)
```

### 钩子类型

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

`HookSpecificOutput` 依据 `hookEventName` 进行多态序列化。对于回调目前还无法注册的事件，其对应的 record
也已定义好类型，以便与 Python 和 TypeScript SDK 保持对等。

## 依赖

### 运行时依赖

1. **Jackson**（2.21.0）
   - `jackson-databind` —— JSON 序列化/反序列化
   - `jackson-annotations` —— JSON 注解
   - 用途：解析 CLI 的 JSON 消息，序列化控制协议

2. **JSpecify**（1.0.0）
   - 可空性注解（`@Nullable`、`@NonNull`）
   - 用途：更好的空安全性与 IDE 支持

3. **networknt json-schema-validator**（2.0.4）
   - 用途：按照 MCP 规范对服务器的要求，在处理函数运行之前，针对工具声明的 `inputSchema` 校验 SDK MCP
     工具的参数
   - 刻意锁定在 2.x 线上：3.x 是针对 Jackson 3（`tools.jackson`）构建的，会在上述 Jackson 2 之外再放
     入一整套 JSON 技术栈。2.0.4 是复用我们 databind 的最新版本。
   - 它的 YAML schema 读取器被排除（工具 schema 以已解析的 map 形式到达），一个它错误地声明为
     compile 作用域的 Surefire 报告格式化器同样被排除
   - 会传递引入 `slf4j-api`（2.0.17）。SDK 通过 `java.util.logging` 记录日志，并且**不**附带任何 SLF4J
     绑定 —— 选择哪一个是应用的决定。没有 provider 的应用，会在首次构造 SDK MCP 服务器时在 stderr 上看到
     一次性的 `No SLF4J providers were found` 提示；添加任意绑定即可消除它。

### 测试依赖

1. **JUnit 5**（6.0.2）
   - 测试框架
   - 用途：单元测试与集成测试

2. **AssertJ**（3.27.7）
   - 流畅的断言库
   - 用途：可读性好的测试断言

3. **Mockito**（5.21.0）
   - 模拟框架
   - 用途：在测试中模拟依赖

### 构建依赖

1. **Maven Compiler Plugin**（3.14.1）
   - 以 Java 17 编译（`<release>17</release>`），并带 `-parameters` 标志
   - 用途：为 @Tool 注解保留参数名

2. **Flatten Maven Plugin**（1.7.3）
   - 解析 `${revision}` 属性
   - 用途：CI 友好的版本管理

3. **Templating Maven Plugin**（3.1.0）
   - 从模板生成 SdkVersion.java
   - 用途：在构建时注入版本号

## 设计原则

1. **类型安全**：充分利用 Java 的类型系统（密封接口、record、枚举）
2. **不可变性**：配置对象是不可变的
3. **线程安全**：记录并落实线程安全保证
4. **资源管理**：用 AutoCloseable 保证正确清理
5. **Builder 模式**：流畅、可读的配置方式
6. **快速失败**：尽早校验并抛出有意义的异常
7. **模式匹配**：使用现代 Java 特性写出更清晰的代码
8. **虚拟线程**：在 Java 21+ 上透明地实现轻量级并发
9. **关注点分离**：层与层之间边界清晰
10. **可扩展性**：插件系统与自定义传输

## 性能考量

1. **虚拟线程**：在 Java 21+ 上可实现数千个并发操作
2. **缓冲 I/O**：减少子进程通信的系统调用
3. **消息队列**：大小可配置，以平衡内存与吞吐量；队列满时会让 CLI 变慢，而不会丢失消息
4. **惰性初始化**：仅在需要时创建 QueryHandler
5. **资源复用**：跨操作复用 ExecutorService
6. **直接内存**：Jackson 采用高效的缓冲处理
7. **最少拷贝**：消息对象使用 record（无防御性拷贝）

## 未来的可扩展性

该架构支持未来的增强：

1. **自定义传输**：实现 Transport 接口以连接远程的 Claude Code
2. **更多消息类型**：添加到密封接口层次结构中
3. **新的钩子事件**：添加到 HookEvent 枚举中
4. **插件系统**：用 SdkPluginConfig 实现自定义扩展
5. **替代协议**：替换控制协议的实现
6. **流式改进**：增强的部分消息支持
7. **缓存**：在 SDK 与 CLI 之间加入缓存层
8. **指标**：加入遥测与性能监控
