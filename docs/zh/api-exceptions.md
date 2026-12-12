# 异常类型 API 参考

错误处理与异常层次结构。

> **关于本译文**：英文文档是唯一权威版本。本译文可能滞后于[英文原文](../api-exceptions.md)；若两者不一致，以英文为准。代码块保持与英文原文完全一致，未作翻译。

## 异常层次结构

```
ClaudeSDKException (RuntimeException)
├── CLIConnectionException
│   └── CLINotFoundException
├── ProcessException
│   └── ResultException
├── CLIJSONDecodeException
├── MessageParseException
└── QueryFailedException
```

## ClaudeSDKException

所有 SDK 错误的基类异常。

```java
public class ClaudeSDKException extends RuntimeException {
    public ClaudeSDKException(String message);
    public ClaudeSDKException(String message, Throwable cause);
}
```

当阻塞在 `hasNext()` 中的线程被中断时，`ClaudeSDKClient.receiveMessages()` 和 `receiveResponse()`
的消息迭代器会直接抛出它（cause 为 `InterruptedException`），并恢复中断标志。自 0.2.6 起；此前中断会
像流已完成一样结束流。

## CLIConnectionException

连接 Claude Code CLI 失败。

```java
public class CLIConnectionException extends ClaudeSDKException {
    public CLIConnectionException(String message);
    public CLIConnectionException(String message, Throwable cause);
}
```

**原因**：
- 找不到 CLI（以子类 `CLINotFoundException` 的形式）
- 进程因可执行文件缺失以外的任何原因启动失败，例如 `EACCES`（不可执行）或 `ENOEXEC`（不是有效的二进制文件）：`"Failed to start Claude Code: ..."`，以派生时的 `IOException` 作为 cause。在 0.2.6 之前，这些情况会被报告为 `CLINotFoundException`
- 工作目录 `cwd` 不存在
- 设置了 `user(...)`：Java SDK 无法以另一个操作系统用户的身份运行 CLI（参见 [user()](./feature-configuration-options.md#user)）
- 无法序列化的 `mcpServers` map 或 `outputFormat` JSON schema（`"Failed to serialize ..."`）；在 0.2.6 之前，该标志会被丢弃并给出警告
- 连接超时
- 网络问题（远程传输）
- 为与 `sandbox` 合并而加载的 `settings` 无法加载（`"Failed to load settings: ..."`）：文件不存在或无法读取、JSON 无效，或 JSON 不是对象。自 0.2.9 起，最后一种情况会指明文件（`"Failed to load settings: <path> must contain a JSON object, got <type>"`）；而一个既无法读取、也不是有效 JSON，但包含 `{` 的值会给出 `"Failed to load settings: not valid JSON and not a readable file (...)"`，且不会引用该值。设置了沙箱时，用来代替 `settings` 的 `extraArgs` `"settings"` 条目同样适用。参见 [settings()](./feature-configuration-options.md#settings)
- 无法序列化的 `sandbox` 选项（`"Failed to serialize sandbox settings: ..."`，自 0.2.9 起）
- 以 null 到达其 CLI 标志的选项取值（自 0.2.9 起）：`"The value for --system-prompt is null. Set it to a string or path, or remove the option."`。由 `connect()` 在派生任何进程之前抛出，适用于 `prompt` 为 null 的 `SystemPromptCustom`、`path` 为 null 的 `SystemPromptFile`（`--system-prompt-file`），或 path 为 null 的本地 `SdkPluginConfig`（`--plugin-dir`）。参见[传输层 → 选项值以 `--flag=value` 形式传递](./feature-transport-layer.md#选项值以---flagvalue-形式传递029)
- 某个 `HookOnFailure.BLOCK` matcher 所在的 CLI 没有报告 `hook_on_failure_supported`，或报告了 `hooks_applied: false`。参见[钩子 → 失败策略](./feature-hooks.md#失败策略onfailure)

## CLINotFoundException

找不到 Claude Code CLI 可执行文件。

```java
public class CLINotFoundException extends CLIConnectionException {
    public CLINotFoundException();                                         // default install hint
    public CLINotFoundException(String message);
    public CLINotFoundException(String message, String cliPath);
    public CLINotFoundException(String message, String cliPath, Throwable cause);

    @Nullable public String getCliPath();   // the path that was searched
}
```

它是 `CLIConnectionException` 的子类，因此同时处理两者时请先捕获它。

如果找不到 CLI，会在构建传输时（派生任何进程之前）抛出；当派生因可执行文件不存在而失败时
（`ENOENT`；派生时的异常作为 cause），也会由 `connect()` 抛出。自 0.2.6 起它只表示这一种情况：
CLI 存在但无法运行时，改为抛出普通的 `CLIConnectionException`，因此权限问题不会再被报告为
“未安装”。在 Windows 上只会找到位于绝对路径 `PATH` 条目中的
原生 `claude.exe`，或 `~/.local/bin/claude.exe`；npm 的 `claude.cmd` 垫片只有在设置了
`allowUnsafeWindowsBatchCli(true)` 时才会被找到，异常消息中也会说明这一点。

**解决办法**：
- 安装 Claude Code CLI（在 Windows 上使用原生安装器）
- 用 `.cliPath()` 指定自定义路径

## ProcessException

CLI 进程失败或崩溃。

```java
public class ProcessException extends ClaudeSDKException {
    public ProcessException(String message);
    public ProcessException(String message, Throwable cause);
}
```

**原因**：
- CLI 崩溃
- 参数无效
- 资源耗尽

**错误结果退出后的可操作错误**：当 CLI 发出 `isError=true` 的 `ResultMessage`（例如
`error_max_turns`、`error_during_execution`，或设置了 `apiErrorStatus` 的 `success` 子类型）时，
它随后会有意以非零状态码退出。尾随的 `ProcessException` 只会携带
`"Command failed with exit code N"`，这并不可操作，因此读取器会把它替换为 `ResultException`
（见下文）。这种替换是按轮次进行的 —— 运行后期新出现的崩溃仍保留其原本的 `ProcessException` 消息。

## ResultException

CLI 报告了一个终止性错误结果并退出。它是 `ProcessException` 的子类，因此现有的
`catch (ProcessException e)` 处理逻辑仍然有效。

```java
public class ResultException extends ProcessException {
    public ResultException(String message, @Nullable Map<String, Object> data,
                           @Nullable Integer exitCode);

    @Nullable public String subtype();          // "error_max_turns", "error_during_execution",
                                                // ... or "success" for a mid-turn API failure
    public List<String> errors();               // never null; empty for API failures
    @Nullable public String result();           // result text; the "API Error: ..." prose
    @Nullable public Integer apiErrorStatus();  // HTTP status of the failing API call
    @Nullable public String terminalReason();   // e.g. "api_error", "max_turns"
    @Nullable public String sessionId();
    public Map<String, Object> data();          // raw result payload, unmodifiable
}
```

消息内容是 `"Claude Code returned an error result: <text>"` 再加上 `ProcessException` 的
`" (exit code: N)"` 后缀。`<text>` 是该 result 的 `errors` 数组以 `"; "` 连接而成，若无则依次回退到
result 文本、非 `success` 的 `subtype`，最后是 `"API error (HTTP <status>)"`。非零退出所对应的原始
`ProcessException` 就是 `getCause()`。

请根据负载而不是文本来分支处理：

```java
} catch (ResultException e) {
    if ("api_error".equals(e.terminalReason())) {
        retry();
    } else if ("error_max_turns".equals(e.subtype())) {
        // ...
    }
}
```

**它会在哪里出现：**

- 进行收集的 `ClaudeSDK.query(...)` 系列会把它包装进 `QueryFailedException`，以免失败前收到的消息
  丢失；此时 `ResultException` 就是那个异常的 `getCause()`。这是最常见的遇见方式。
- 直接出现，来自失败的控制请求 —— 最重要的是 CLI 在启动时拒绝的 `initialize`（被
  `resumeDropsTurn` 拒绝的恢复）。这发生在收集任何消息之前，因此不会被包装。
- **不会**来自 `ClaudeSDKClient.receiveResponse()`：该方法在 `ResultMessage` 处结束（与 Python SDK
  的 `receive_response()` 完全一致），因此永远观察不到 CLI 的退出。请在那里改为检查
  `ResultMessage.isError()`。`receiveMessages()` 会一直运行到流结束，确实会抛出异常，但在活跃的
  client 上 stdin 保持打开，因此会话中途的错误结果并不会结束该流。

## CLIJSONDecodeException

解析来自 CLI 的 JSON 失败。

```java
public class CLIJSONDecodeException extends ClaudeSDKException {
    public CLIJSONDecodeException(String line, Throwable cause);

    public String getLine();   // the raw line that failed to parse
}
```

**原因**：
- stdout 中某个以 `{` 开头的完整行无法解析，或在 JSON 对象之后还有内容（`{"a":1} junk`）。自 0.2.6 起，这会以本异常结束消息流（进行收集的 `ClaudeSDK.query(...)` 会把它包装进 `QueryFailedException`）；此前，一行这样的数据会悄无声息地吞掉其后的每一条消息。不以 `{` 开头的行会被跳过，不会报告
- stdout 中某行超过 `maxBufferSize`
- CLI 版本不匹配

参见[传输层 → 行分帧与背压](./feature-transport-layer.md#行分帧与背压026)。

## MessageParseException

把消息解析为类型化对象失败。

```java
public class MessageParseException extends ClaudeSDKException {
    public MessageParseException(String message, Throwable cause);
}
```

**原因**：
- 消息缺少 `type` 字段
- 缺少必需字段
- 已知消息类型的结构无效（例如 `assistant` 的 content 不是列表）

未知的消息类型会被跳过，不会报告。自 0.2.6 起，显式的 `null` 或类型错误的*可选*字段也不再引发
本异常；参见[消息类型](./feature-message-types.md)。

## QueryFailedException

一次进行收集的查询以错误结果结束，或其线程被中断。它携带着此前已经到达的消息。

```java
public class QueryFailedException extends ClaudeSDKException {
    public QueryFailedException(String message, Throwable cause, List<Message> partialMessages);

    public List<Message> partialMessages();   // never null; unmodifiable
    public ResultMessage resultMessage();     // last ResultMessage received, or null
}
```

**原因**：
- `error_max_turns` —— 达到 `maxTurns`
- `error_max_budget_usd` —— 达到 `maxBudgetUsd`
- `error_during_execution` —— 包括被 `resumeDropsTurn` 拒绝的恢复
- 调用线程在等待消息时被中断（自 0.2.6 起）。cause 是一个由 `InterruptedException` 引起的
  `ClaudeSDKException`，`resultMessage()` 通常为 `null`，中断标志会被恢复。在抛出异常之前，CLI
  仍会被优雅地关闭。

**它为什么存在**：CLI 报告这些情况的方式，是发出一个*完整*的轮次 —— 助手消息，加上携带 subtype、
费用与用量的最终 `ResultMessage` —— 然后才有意以非零状态码退出，这是为了照顾 shell 使用者。流式
API（`ClaudeSDKClient.receiveMessages()` 与 `receiveResponse()`）会在每条消息到达时就交给消费者，
只在最后才抛出，因此那里不会丢失任何东西。而进行收集的调用只能二选一：返回一个列表，或者抛出异常；
抛出本异常可以同时携带错误与消息，从而让 `ClaudeSDK.query(...)` 和流式路径一样信息完整。

只有进行收集的 `ClaudeSDK.query(...)` 系列会抛出它（包括委托给它的 `queryForText` 与
`queryForResult`）。由于它继承自 `ClaudeSDKException`，现有的 `catch (ClaudeSDKException e)` 代码
块无需改动即可继续工作。

```java
try {
    List<Message> messages = ClaudeSDK.query("Summarize the README", options);
    // ... normal path
} catch (QueryFailedException e) {
    // The turn is usually complete — inspect what actually happened.
    ResultMessage result = e.resultMessage();
    if (result != null && "error_max_budget_usd".equals(result.subtype())) {
        System.out.printf("Stopped by the budget cap after $%.4f%n", result.totalCostUsd());
    }
    for (Message msg : e.partialMessages()) {
        if (msg instanceof AssistantMessage a) {
            System.out.println(a.getTextContent());
        }
    }
}
```

当运行在产出任何内容之前就失败时（例如 CLI 根本无法启动），`partialMessages()` 为空。它不会被序列化
—— 反序列化得到的实例会报告空列表而不是 null，因为 `Message` 并未声明为 `Serializable`。

只要你设置了 `maxTurns` 或 `maxBudgetUsd`，就应当捕获它：达到你自己配置的上限是预期内的结果，
而不是崩溃。

## 错误处理示例

### 基本的 try-catch

```java
try {
    List<Message> messages = ClaudeSDK.query(prompt, options);
} catch (CLINotFoundException e) {
    System.err.println("Claude CLI not installed");
} catch (CLIConnectionException e) {
    System.err.println("Connection failed: " + e.getMessage());
} catch (ProcessException e) {
    System.err.println("CLI crashed: " + e.getMessage());
} catch (QueryFailedException e) {
    // Run stopped at a limit; the messages so far are still available.
    System.err.println("Run ended early: " + e.getMessage());
} catch (ClaudeSDKException e) {
    System.err.println("SDK error: " + e.getMessage());
}
```

顺序很重要：`QueryFailedException` 必须在 `ClaudeSDKException` 之前捕获，因为它是后者的子类。

### 配合资源管理

```java
try (ClaudeSDKClient client = ClaudeSDK.createClient()) {
    client.connect();
    // Use client
} catch (CLIConnectionException e) {
    log.error("Failed to connect", e);
    throw new ApplicationException("Service unavailable", e);
} catch (ClaudeSDKException e) {
    log.error("SDK error", e);
    throw new ApplicationException("Internal error", e);
}
```

### 重试逻辑

```java
int maxRetries = 3;
for (int i = 0; i < maxRetries; i++) {
    try {
        return ClaudeSDK.query(prompt, options);
    } catch (CLIConnectionException e) {
        if (i == maxRetries - 1) throw e;
        Thread.sleep(1000 * (i + 1));  // Exponential backoff
    }
}
```

## 另见
- [错误处理示例](../../examples/src/main/java/examples/ErrorHandling.java)
