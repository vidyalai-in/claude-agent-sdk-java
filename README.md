# Claude Agent SDK for Java

**English** · [简体中文](docs/zh/README.md) · [日本語](docs/ja/README.md) · [한국어](docs/ko/README.md) · [Português](docs/pt/README.md) · [Español](docs/es/README.md)

Java SDK for Claude Agent. This SDK provides a comprehensive Java API for interacting with Claude Code, enabling you to build AI-powered applications with Claude's capabilities.

## Requirements

- Java 17 or newer (uses sealed interfaces and records)
  - On Java 21+ the SDK runs its background work on virtual threads; on 17-20
    it uses named daemon platform threads instead. No configuration needed.
- Maven 3.6+

**Note:** The Claude Code CLI must be installed separately:
```bash
curl -fsSL https://claude.ai/install.sh | bash
```

Or specify a custom path:
```java
ClaudeAgentOptions.builder()
    .cliPath(Path.of("/path/to/claude"))
    .build();
```

## Installation

Released to Maven Central, so no repository or authentication setup is needed.

### Maven

```xml
<dependency>
    <groupId>in.vidyalai</groupId>
    <artifactId>claude-agent-sdk-java</artifactId>
    <version>0.2.9</version>
</dependency>
```

### Gradle

```kotlin
repositories {
    mavenCentral()
}

dependencies {
    implementation("in.vidyalai:claude-agent-sdk-java:0.2.9")
}
```

### Alternative: GitHub Packages

Releases are also mirrored to GitHub Packages for consumers who already depend
on it. This route requires a GitHub personal access token even though the
artifacts are public, so prefer Maven Central unless you have a reason not to.

<details>
<summary>GitHub Packages setup</summary>

Add the repository to your `pom.xml`:

```xml
<repositories>
    <repository>
        <id>github</id>
        <url>https://maven.pkg.github.com/vidyalai-in/claude-agent-sdk-java</url>
    </repository>
</repositories>
```

Or to your `build.gradle.kts`:

```kotlin
repositories {
    maven {
        url = uri("https://maven.pkg.github.com/vidyalai-in/claude-agent-sdk-java")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("USERNAME")
            password = project.findProperty("gpr.key") as String? ?: System.getenv("TOKEN")
        }
    }
}
```

Then authenticate. For Maven, add this to your `~/.m2/settings.xml`:

```xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>YOUR_GITHUB_USERNAME</username>
      <password>YOUR_GITHUB_PERSONAL_ACCESS_TOKEN</password>
    </server>
  </servers>
</settings>
```

For Gradle, create or update `~/.gradle/gradle.properties`:

```properties
gpr.user=YOUR_GITHUB_USERNAME
gpr.key=YOUR_GITHUB_PERSONAL_ACCESS_TOKEN
```

Generate a personal access token with `read:packages` scope at: https://github.com/settings/tokens

</details>

## Quick Start

```java
import in.vidyalai.claude.sdk.ClaudeSDK;
import in.vidyalai.claude.sdk.types.Message;
import in.vidyalai.claude.sdk.types.AssistantMessage;

public class QuickStart {
    public static void main(String[] args) {
        // Simple one-shot query
        for (Message message : ClaudeSDK.query("What is 2 + 2?")) {
            if (message instanceof AssistantMessage assistant) {
                System.out.println(assistant.getTextContent());
            }
        }
    }
}
```

## Basic Usage: ClaudeSDK.query()

`ClaudeSDK.query()` is for simple, one-shot queries. It returns a `List<Message>` with all response messages.

```java
import in.vidyalai.claude.sdk.ClaudeSDK;
import in.vidyalai.claude.sdk.ClaudeAgentOptions;
import in.vidyalai.claude.sdk.types.*;

// Simple query
List<Message> messages = ClaudeSDK.query("Hello Claude");
for (Message msg : messages) {
    if (msg instanceof AssistantMessage assistant) {
        for (ContentBlock block : assistant.content()) {
            if (block instanceof TextBlock text) {
                System.out.println(text.text());
            }
        }
    }
}

// With options
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .systemPrompt("You are a helpful assistant")
    .maxTurns(1)
    .build();

List<Message> response = ClaudeSDK.query("Tell me a joke", options);
```

### Convenience Methods

```java
// Get just the text response
String text = ClaudeSDK.queryForText("What is the capital of France?");
System.out.println(text);  // "Paris"

// Get just the result message
ResultMessage result = ClaudeSDK.queryForResult("Do something", options);
System.out.println("Cost: $" + result.totalCostUsd());
```

### Using Tools

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .allowedTools(List.of("Read", "Write", "Bash"))
    .permissionMode(PermissionMode.ACCEPT_EDITS)  // Auto-accept file edits
    .build();

List<Message> messages = ClaudeSDK.query("Create a hello.py file", options);

for (Message msg : messages) {
    if (msg instanceof AssistantMessage assistant) {
        if (assistant.hasToolUse()) {
            for (ContentBlock block : assistant.content()) {
                if (block instanceof ToolUseBlock toolUse) {
                    System.out.println("Tool: " + toolUse.name());
                    System.out.println("Input: " + toolUse.input());
                }
            }
        }
    }
}
```

### Working Directory

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .cwd(Path.of("/path/to/project"))
    .build();
```

### Streaming Input (Multiple Messages)

```java
// Send multiple messages in sequence
var messages = List.of(
    Map.of("type", "user", "session_id", "default",
           "message", Map.of("role", "user", "content", "First message")),
    Map.of("type", "user", "session_id", "default",
           "message", Map.of("role", "user", "content", "Follow-up question"))
);

List<Message> responses = ClaudeSDK.query(messages.iterator(), options);
```

### System Prompt

By default, Claude Code builds the system prompt on a session's first request, records it, and reuses it on every later request, including after you resume the session. A changed custom prompt, or changed `append` text on the `claude_code` preset, then has no effect until the session is compacted or you start a new session. To rebuild the prompt on every request instead, for example while you iterate on its wording, set `snapshot` to `false` on a `SystemPromptCustom` or `SystemPromptPreset`:

```java
var options = ClaudeAgentOptions.builder()
    .systemPrompt(SystemPromptCustom.of("You are a release bot.", false))
    // or: .systemPrompt(SystemPromptPreset.claudeCode("Be concise.").withSnapshot(false))
    .build();
```

Requires Claude Code CLI 2.1.257 or later. Before 2.1.265, a session with an `append` or custom prompt recorded it only when `snapshot` was `true`. See [Modifying system prompts](https://code.claude.com/docs/en/agent-sdk/modifying-system-prompts#change-the-prompt-of-an-existing-session) for details.

## ClaudeSDKClient

`ClaudeSDKClient` supports bidirectional, interactive conversations with Claude Code. Unlike `query()`, it enables **multi-turn conversations**, **custom tools**, **hooks**, and **real-time interaction**.

### Basic Usage

```java
import in.vidyalai.claude.sdk.ClaudeSDKClient;
import in.vidyalai.claude.sdk.ClaudeAgentOptions;
import in.vidyalai.claude.sdk.types.*;

// Using try-with-resources (recommended)
try (var client = ClaudeSDK.createClient()) {
    client.connect("Hello, Claude!");

    for (Message msg : client.receiveResponse()) {
        if (msg instanceof AssistantMessage assistant) {
            System.out.println(assistant.getTextContent());
        }
    }
}

// Multi-turn conversation
try (var client = ClaudeSDK.createClient()) {
    // First turn
    client.connect("What is machine learning?");
    for (Message msg : client.receiveResponse()) {
        System.out.println(msg);
    }

    // Follow-up
    client.sendMessage("Can you give me an example?");
    for (Message msg : client.receiveResponse()) {
        System.out.println(msg);
    }
}
```

### Manual Connection Management

```java
ClaudeSDKClient client = new ClaudeSDKClient();
try {
    client.connect("Start a conversation");

    // Receive messages
    for (Message msg : client.receiveResponse()) {
        process(msg);
    }

    // Send follow-up
    client.sendMessage("Continue...");
    for (Message msg : client.receiveResponse()) {
        process(msg);
    }
} finally {
    client.disconnect();
}
```

### Waiting for Background Sub-agents

By default `receiveResponse()` stops at the first `ResultMessage`, even if Claude started a sub-agent in the background that is still running. Turn on `waitForBackgroundAgents` to keep reading through the turns Claude runs when that work finishes, until Claude reports it is idle:

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .waitForBackgroundAgents(true)
    .build();

try (var client = ClaudeSDK.createClient(options)) {
    client.connect("Research these three topics in parallel background agents");
    for (Message msg : client.receiveResponse()) {   // may yield several ResultMessages
        System.out.println(msg);
    }
}
```

The wait has no time limit while a background sub-agent the SDK saw start is still running; otherwise it ends once `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` (10 minutes by default, `0` for none) passes between turns. Background shell commands are not waited for. It needs Claude Code 2.1.284 or later, and `ClaudeSDK.query()` ignores it. Calling `disconnect()` while the CLI is still busy stops it after 5 seconds and logs a warning.

### Interrupt Execution

```java
try (var client = ClaudeSDK.createClient()) {
    client.connect("Do a long task");

    // In another thread or after some condition
    client.interrupt();  // Sends interrupt signal
}
```

### Dynamic Model Switching

```java
try (var client = ClaudeSDK.createClient()) {
    client.connect("Start with default model");

    // Switch to a different model mid-conversation
    client.setModel("claude-sonnet-5");

    client.sendMessage("Continue with new model");
}
```

### Permission Mode Changes

```java
try (var client = ClaudeSDK.createClient()) {
    client.connect("Start in default mode");

    // Change permission mode during conversation
    client.setPermissionMode(PermissionMode.BYPASS_PERMISSIONS);

    client.sendMessage("Now run dangerous commands");
}
```

### MCP Server Status

```java
try (var client = ClaudeSDK.createClient(options)) {
    client.connect();

    // Query MCP server connection status
    Map<String, Object> status = client.getMcpStatus();
    List<?> servers = (List<?>) status.get("mcpServers");

    for (Object server : servers) {
        Map<?, ?> serverInfo = (Map<?, ?>) server;
        System.out.println("Server: " + serverInfo.get("name") +
                          " Status: " + serverInfo.get("status"));
    }
}
```

### SDK Utilities

```java
// Get SDK version
String version = ClaudeSDK.getVersion();
System.out.println("Claude SDK Version: " + version);

// Check if client is connected
try (var client = ClaudeSDK.createClient()) {
    System.out.println("Connected: " + client.isConnected());  // false

    client.connect();
    System.out.println("Connected: " + client.isConnected());  // true
}
```

## Custom Tools (SDK MCP Servers)

Create in-process MCP servers that run directly within your Java application.

### Using @Tool Annotation

```java
import in.vidyalai.claude.sdk.mcp.Tool;
import in.vidyalai.claude.sdk.mcp.ToolResult;

public class MyTools {

    @Tool(name = "greet", description = "Greet a user by name")
    public CompletableFuture<ToolResult> greet(Map<String, Object> args) {
        String name = (String) args.get("name");
        return CompletableFuture.completedFuture(
            ToolResult.text("Hello, " + name + "!")
        );
    }

    @Tool(name = "calculate", description = "Perform a calculation")
    public CompletableFuture<ToolResult> calculate(Map<String, Object> args) {
        int a = ((Number) args.get("a")).intValue();
        int b = ((Number) args.get("b")).intValue();
        String op = (String) args.get("operation");

        int result = switch (op) {
            case "add" -> a + b;
            case "subtract" -> a - b;
            case "multiply" -> a * b;
            case "divide" -> a / b;
            default -> throw new IllegalArgumentException("Unknown operation: " + op);
        };

        return CompletableFuture.completedFuture(
            ToolResult.text(String.valueOf(result))
        );
    }
}

// Create SDK MCP server from annotated methods
McpSdkServerConfig serverConfig = ClaudeSDK.createSdkMcpServer(
    "my-tools",
    new MyTools()
);

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .mcpServers(Map.of("tools", serverConfig))
    .allowedTools(List.of("mcp__tools__greet", "mcp__tools__calculate"))
    .build();

try (var client = ClaudeSDK.createClient(options)) {
    client.connect("Greet Alice and calculate 5 + 3");
    for (Message msg : client.receiveResponse()) {
        System.out.println(msg);
    }
}
```

### Typed Parameters

`@Tool` methods can take typed parameters instead of a `Map`: the SDK publishes
a matching JSON Schema (lists and arrays, enums, `Optional`, records, `UUID`,
`java.time` types and more) and converts each argument to the parameter's type.
`@ToolParam` adds a description, names a parameter for code compiled without
`-parameters`, or makes it optional:

```java
import in.vidyalai.claude.sdk.mcp.ToolParam;

public class PaintTools {

    public enum Color { WHITE, CREAM, SAGE, NAVY }

    @Tool(name = "paint_walls", description = "Order paint for some walls of a room")
    public ToolResult paintWalls(
            @ToolParam(description = "Names of the walls to paint") List<String> walls,
            @ToolParam(description = "Paint color") Color color,
            @ToolParam(description = "Coats of paint (default 2)") Optional<Integer> coats) {
        return ToolResult.text("Ordered paint for " + walls + " in " + color
                + ", " + coats.orElse(2) + " coats.");
    }
}
```

See [docs/feature-mcp-servers.md](docs/feature-mcp-servers.md#1-typed-parameters-recommended)
for the full type mapping.

### Using SdkMcpTool Directly

```java
import in.vidyalai.claude.sdk.mcp.*;

// Create tools programmatically
SdkMcpTool<Map<String, Object>> greetTool = SdkMcpTool.create(
    "greet",
    "Greet a user",
    Map.of(
        "type", "object",
        "properties", Map.of(
            "name", Map.of("type", "string", "description", "Name to greet")
        ),
        "required", List.of("name")
    ),
    args -> {
        String name = (String) args.get("name");
        return CompletableFuture.completedFuture(
            ToolResult.text("Hello, " + name + "!")
        );
    }
);

// Create server
SdkMcpServer server = SdkMcpServer.create("my-server", "1.0.0", List.of(greetTool));
McpSdkServerConfig config = server.toConfig();

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .mcpServers(Map.of("my-server", config))
    .allowedTools(List.of("mcp__my-server__greet"))
    .build();
```

### Tool Result Types

```java
// Text result
ToolResult.text("Operation completed successfully")

// Error result
ToolResult.error("File not found: /path/to/file")

// Image result (base64 encoded)
ToolResult.image(base64Data, "image/png")

// Structured data, serialized into a text block
ToolResult.json(Map.of("status", "ok", "rows", 42))

// Several blocks, including a link the CLI renders as text
ToolResult.builder()
    .addText("Summary:")
    .addResourceLink("Full report", "file:///tmp/report.md", "Every row")
    .build()
```

### Cancelling a Long-Running Tool

The CLI gives up on a tool that outruns its MCP timeout and sends
`notifications/cancelled`. The call is answered without waiting, but the
handler keeps running unless it looks — a `CompletableFuture` cannot be
interrupted from outside. Take a `ToolCallContext` alongside the arguments to
see it:

```java
SdkMcpTool<Map<String, Object>> crawl = SdkMcpTool.create(
    "crawl", "Fetch every page under a URL", schema,
    (args, context) -> CompletableFuture.supplyAsync(() -> {
        List<String> pages = new ArrayList<>();
        for (String url : urlsFrom(args)) {
            if (context.isCancelled()) {
                break;                       // nobody is waiting any more
            }
            pages.add(fetch(url));
        }
        return ToolResult.text(String.join("\n", pages));
    }));
```

Handlers that take only their arguments are unaffected. `context.onCancel(...)`
covers work that cannot poll, such as a blocking read.

### Bringing Your Own MCP Server

`McpSdkServerConfig` holds an `McpMessageHandler`, so an application that needs
parts of MCP the built-in server does not serve — resources, prompts,
completions — can implement the interface itself and register it the same way.
See [docs/feature-mcp-servers.md](docs/feature-mcp-servers.md#custom-mcp-handlers).

One `SdkMcpServer` can be shared by several clients at once: each client opens
its own session of it (`openSession()`), so their calls, cancellations and
shutdowns never mix.

### Benefits Over External MCP Servers

- **No subprocess management** - Runs in the same JVM as your application
- **Better performance** - No IPC overhead for tool calls
- **Simpler deployment** - Single Java process instead of multiple
- **Easier debugging** - All code runs in the same process
- **Type safety** - Direct Java method calls

## Hooks

Hooks are callbacks that Claude Code invokes at specific points in the agent loop. They enable deterministic processing and automated feedback.

### Hook Events

| Event | Description |
|-------|-------------|
| `PreToolUse` | Before a tool is executed |
| `PostToolUse` | After a tool succeeds |
| `PostToolUseFailure` | After a tool fails |
| `UserPromptSubmit` | When user submits a prompt |
| `Stop` | When session stops |
| `SubagentStart` | When a subagent starts |
| `SubagentStop` | When a subagent stops |
| `PreCompact` | Before context compaction |
| `Notification` | On a notification |
| `PermissionRequest` | When a permission is requested |

### Example: Blocking Dangerous Commands

```java
import in.vidyalai.claude.sdk.types.hook.HookEvent;
import in.vidyalai.claude.sdk.types.hook.HookMatcher;
import in.vidyalai.claude.sdk.types.hook.input.PreToolUseHookInput;
import in.vidyalai.claude.sdk.types.hook.output.HookOutput;
import in.vidyalai.claude.sdk.types.hook.output.PreToolUseHookSpecificOutput;
import in.vidyalai.claude.sdk.types.message.Message;
import in.vidyalai.claude.sdk.types.permission.PermissionDecision;
import java.util.concurrent.CompletableFuture;

HookMatcher.HookCallback checkBashCommand = (input, context) -> {
    if (input instanceof PreToolUseHookInput preToolUse) {
        if ("Bash".equals(preToolUse.toolName())) {
            String command = (String) preToolUse.toolInput().get("command");

            // Block dangerous patterns
            List<String> blockedPatterns = List.of("rm -rf", "sudo", "chmod 777");
            for (String pattern : blockedPatterns) {
                if (command.contains(pattern)) {
                    return CompletableFuture.completedFuture(
                        HookOutput.builder()
                            .hookSpecificOutput(new PreToolUseHookSpecificOutput(
                                PermissionDecision.DENY,
                                "Command contains blocked pattern: " + pattern,
                                null,   // updatedInput
                                null))  // additionalContext
                            .build()
                    );
                }
            }
        }
    }
    return CompletableFuture.completedFuture(HookOutput.empty());
};

HookMatcher bashMatcher = new HookMatcher("Bash", List.of(checkBashCommand));

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .allowedTools(List.of("Bash"))
    .hooks(Map.of(HookEvent.PRE_TOOL_USE, List.of(bashMatcher)))
    .build();

try (var client = ClaudeSDK.createClient(options)) {
    // This will be blocked
    client.connect("Run: rm -rf /");
    for (Message msg : client.receiveResponse()) {
        System.out.println(msg);
    }
}
```

By default a hook that fails (throws, or completes exceptionally) counts as no
decision, so the command would run. For a guard that must not fail open, give
the matcher the `HookOnFailure.BLOCK` policy:

```java
HookMatcher bashMatcher = new HookMatcher("Bash", List.of(checkBashCommand), null, HookOnFailure.BLOCK);
```

`connect()` then throws `CLIConnectionException` if the CLI is too old to honor
the policy. See [Hooks → Failure policy](docs/feature-hooks.md#failure-policy-onfailure).

### Example: Logging All Tool Uses

```java
HookMatcher.HookCallback logToolUse = (input, context) -> {
    if (input instanceof PostToolUseHookInput postToolUse) {
        System.out.printf("Tool '%s' completed with response: %s%n",
            postToolUse.toolName(),
            postToolUse.toolResponse());
    }
    return CompletableFuture.completedFuture(HookOutput.empty());
};

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .hooks(Map.of(
        HookEvent.POST_TOOL_USE, List.of(new HookMatcher("*", List.of(logToolUse)))
    ))
    .build();
```

## Permission Callbacks

Control tool execution with custom permission logic.

```java
import in.vidyalai.claude.sdk.types.*;
import java.util.concurrent.CompletableFuture;

ClaudeAgentOptions.CanUseTool permissionCallback = (toolName, input, context) -> {
    // Check tool name
    if ("Bash".equals(toolName)) {
        String command = (String) input.get("command");

        // Allow safe commands
        if (command.startsWith("ls") || command.startsWith("cat") || command.startsWith("echo")) {
            return CompletableFuture.completedFuture(new PermissionResultAllow());
        }

        // Deny dangerous commands
        return CompletableFuture.completedFuture(
            new PermissionResultDeny("Bash command not allowed: " + command, false)
        );
    }

    // Allow all other tools
    return CompletableFuture.completedFuture(new PermissionResultAllow());
};

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .canUseTool(permissionCallback)
    .allowedTools(List.of("Bash", "Read", "Write"))
    .build();
```

Where auto mode's safety check isn't available (for example behind a gateway that drops it), the CLI refuses the calls that need it. With `askWhenAutoModeCannotCheck(true)` it sends them to `canUseTool` instead, with `context.autoModeUnchecked()` set. Turn this on only if a person answers the callback. A `PermissionResultDeny` with a blank message is sent as `Permission to use <tool> has been denied.`, because the API rejects an empty error tool result.

### Modifying Tool Input

```java
ClaudeAgentOptions.CanUseTool sanitizeInput = (toolName, input, context) -> {
    if ("Bash".equals(toolName)) {
        // Modify the input
        Map<String, Object> modifiedInput = new HashMap<>(input);
        modifiedInput.put("timeout", 30);  // Add timeout

        return CompletableFuture.completedFuture(
            new PermissionResultAllow(modifiedInput, null)
        );
    }
    return CompletableFuture.completedFuture(new PermissionResultAllow());
};
```

### Permission Updates

```java
ClaudeAgentOptions.CanUseTool upgradePermissions = (toolName, input, context) -> {
    // Grant bypass permissions for this session
    List<PermissionUpdate> updates = List.of(
        PermissionUpdate.setMode(
            PermissionMode.BYPASS_PERMISSIONS,
            PermissionUpdateDestination.SESSION
        )
    );

    return CompletableFuture.completedFuture(
        new PermissionResultAllow(null, updates)
    );
};
```

## Configuration Options

### ClaudeAgentOptions

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    // Model configuration
    .model("claude-sonnet-4-5")
    .fallbackModel("claude-haiku-3-5")

    // Thinking configuration (new in v0.1.36 - takes precedence over maxThinkingTokens)
    .thinking(new ThinkingConfigEnabled(10_000))  // Enable with 10k token budget
    // Or: .thinking(new ThinkingConfigAdaptive())  // Adaptive (32k default)
    // Or: .thinking(new ThinkingConfigDisabled())  // Disable thinking
    .effort("medium")  // Thinking depth: "low", "medium", "high", "max"

    // Legacy thinking config (deprecated - use .thinking() instead)
    .maxThinkingTokens(8000)

    // Tool configuration
    .tools(List.of("Bash", "Read", "Write", "Edit"))
    .allowedTools(List.of("Read"))
    .disallowedTools(List.of("Execute"))

    // Permission configuration
    .permissionMode(PermissionMode.ACCEPT_EDITS)
    .canUseTool(permissionCallback)

    // System prompt
    .systemPrompt("You are a helpful coding assistant")
    // Or use preset
    .systemPrompt(SystemPromptPreset.claudeCode("Be concise."))

    // Session configuration
    .continueConversation(true)
    .resume("session-id")
    .forkSession(false)
    // Truncating resume: branch from an earlier transcript entry, and let the
    // CLI refuse the fork if anything other than the named turn would be lost
    .resumeSessionAt("transcript-entry-uuid")
    .resumeDropsTurn("discarded-prompt-uuid")

    // Limits
    .maxTurns(10)
    .maxBudgetUsd(1.0)

    // Working directory
    .cwd(Path.of("/path/to/project"))
    .addDirs(List.of(Path.of("/other/path")))

    // MCP servers
    .mcpServers(Map.of("server", serverConfig))

    // Hooks
    .hooks(Map.of(HookEvent.PRE_TOOL_USE, List.of(matcher)))

    // Sandbox
    .sandbox(new SandboxSettings(true))

    // Environment
    .env(Map.of("MY_VAR", "value"))

    // Beta features
    .betas(List.of("context-1m-2025-08-07"))

    // Streaming
    .includePartialMessages(true)

    // File checkpointing
    .enableFileCheckpointing(true)

    // Output format (structured output)
    .outputFormat(Map.of(
        "type", "json_schema",
        "schema", schemaMap
    ))

    .build();
```

### Permission Modes

```java
PermissionMode.DEFAULT           // CLI prompts for dangerous tools
PermissionMode.ACCEPT_EDITS      // Auto-accept file edits
PermissionMode.PLAN              // Show plans before execution
PermissionMode.BYPASS_PERMISSIONS // Allow all tools (use with caution)
```

### Thinking Configuration

Control extended thinking behavior with `ThinkingConfig` types (added in v0.1.36):

```java
import in.vidyalai.claude.sdk.types.config.*;

// Adaptive thinking - uses 32,000 token budget by default
ThinkingConfig adaptive = new ThinkingConfigAdaptive();

// Enabled thinking - specify exact token budget
ThinkingConfig enabled = new ThinkingConfigEnabled(10_000);

// Disabled thinking - no extended thinking
ThinkingConfig disabled = new ThinkingConfigDisabled();

// Use with ClaudeAgentOptions
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .thinking(enabled)
    .effort("medium")  // Control thinking depth: "low", "medium", "high", "max"
    .build();
```

**Note:** The `thinking` field takes precedence over the deprecated `maxThinkingTokens` field.

### MCP Server Configurations

```java
// Stdio server (subprocess)
StdioMcpServerConfig stdio = new StdioMcpServerConfig(
    "node",
    List.of("server.js", "--port", "3000"),
    Map.of("NODE_ENV", "production")
);

// SSE server
SseMcpServerConfig sse = new SseMcpServerConfig(
    "https://api.example.com/sse",
    Map.of("Authorization", "Bearer token")
);

// HTTP server
HttpMcpServerConfig http = new HttpMcpServerConfig(
    "https://api.example.com/mcp",
    Map.of("X-API-Key", "key123")
);

// SDK server (in-process)
McpSdkServerConfig sdk = ClaudeSDK.createSdkMcpServer("name", toolInstance);

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .mcpServers(Map.of(
        "stdio-server", stdio,
        "sse-server", sse,
        "http-server", http,
        "sdk-server", sdk
    ))
    .build();
```

### Sandbox Configuration

```java
SandboxSettings sandbox = new SandboxSettings(
    true,   // enabled
    true,   // autoAllowBashIfSandboxed
    List.of("git", "docker"),  // excludedCommands
    null,   // allowUnsandboxedCommands (CLI default)
    new SandboxNetworkConfig(
        List.of("/tmp/ssh-agent.sock"),  // allowUnixSockets
        false,  // allowAllUnixSockets
        true,   // allowLocalBinding
        8080,   // httpProxyPort
        8081    // socksProxyPort
    ),
    // Violations to leave unreported: command pattern ("*" = every command)
    // -> substrings of the violation text. Affects reporting, not blocking.
    SandboxIgnoreViolations.of(Map.of(
        "*", List.of("/etc/hosts"),
        "npm test", List.of("registry.npmjs.org")
    )),
    false   // enableWeakerNestedSandbox
);

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sandbox(sandbox)
    .build();
```

`SandboxSettings.builder()` also sets what sandboxed commands may read and write (`filesystem`), which credential files and environment variables they can't see (`credentials`), `failIfUnavailable`, and a custom `ripgrep` command:

```java
SandboxSettings sandbox = SandboxSettings.builder()
    .enabled(true)
    .filesystem(new SandboxFilesystemConfig(
        null, null, List.of("~/.ssh"), null, null, null))  // denyRead
    .build();
```

When `settings` also has a `sandbox` block, the `sandbox` option is merged into it key by key rather than replacing it. `filesystem.denyRead`, `filesystem.denyWrite`, `network.deniedDomains`, `credentials.files` and `credentials.envVars` are combined; other keys set in the option win. See `ClaudeAgentOptions.Builder.sandbox` for the full rules.

## Message Types

The SDK uses sealed interfaces for type-safe message handling with pattern matching.

```java
import in.vidyalai.claude.sdk.types.*;

for (Message msg : messages) {
    switch (msg) {
        case UserMessage user -> {
            System.out.println("User: " + user.contentAsString());
        }
        case AssistantMessage assistant -> {
            System.out.println("Assistant: " + assistant.getTextContent());
            if (assistant.hasToolUse()) {
                System.out.println("(used tools)");
            }
        }
        case SystemMessage system -> {
            System.out.println("System: " + system.subtype());
            // Typed view of the session metadata; null unless subtype is "init"
            SystemInitData init = system.initData();
            if (init != null) {
                System.out.println("Model: " + init.model() + " (CLI " + init.claudeCodeVersion() + ")");
            }
        }
        case ResultMessage result -> {
            System.out.println("Result: " + result.subtype());
            System.out.println("Cost: $" + result.totalCostUsd());
            System.out.println("Turns: " + result.numTurns());
        }
        case StreamEvent event -> {
            System.out.println("Stream event: " + event.eventType());
        }
        case ConversationResetMessage reset -> {
            // /clear (or another transcript-discarding flow) replaced the
            // conversation; the CLI's running totals restart from zero.
            System.out.println("Conversation reset: " + reset.newConversationId());
        }
    }
}
```

`Message` is a sealed interface, so an exhaustive `switch` with no `default`
stops compiling when a new message type is added. Add a `default ->` branch if
you would rather absorb future additions silently.

### Message Origin

In streaming-input mode one connection interleaves the turns you send with turns
the session injects on its own — background-task notifications, fired
scheduled-task prompts, MCP channel messages, messages relayed from peer
sessions. `origin()` on `UserMessage` and `ResultMessage` tells them apart:

```java
MessageOrigin origin = result.origin();
if (origin == null || origin.isHuman()) {
    // a turn this application submitted
} else if (origin.kind() == MessageOriginKind.TASK_NOTIFICATION) {
    // follow-up turn driven by a background task
}
```

`origin()` is null when the CLI did not attribute the message. Prompts sent
through `query()` arrive that way unless you stamp `"origin": {"kind": "human"}`
on the streamed message map yourself — only the `human` kind is honored from an
SDK host. A kind newer than this SDK models leaves `kind()` null with the wire
string still readable from `kindValue()`, and never counts as human.

`origin()` says what started a turn, not whether it answers your prompt: a
prompt sent while an injected turn runs can be answered inside that turn. To
find the result for a prompt, send it with a fresh top-level `uuid` and look for
that uuid in `result.userMessageUuid()` or `result.userMessageUuids()`. See
[Message Types → Matching a result to your prompt](docs/feature-message-types.md#matching-a-result-to-your-prompt).

### Content Blocks

```java
for (ContentBlock block : assistant.content()) {
    switch (block) {
        case TextBlock text -> System.out.println(text.text());
        case ThinkingBlock thinking -> System.out.println("Thinking: " + thinking.thinking());
        case ToolUseBlock toolUse -> {
            System.out.println("Tool: " + toolUse.name());
            System.out.println("Input: " + toolUse.input());
        }
        case ToolResultBlock result -> {
            System.out.println("Result: " + result.content());
            if (result.isError()) {
                System.out.println("(error)");
            }
        }
    }
}
```

## Error Handling

```java
import in.vidyalai.claude.sdk.exceptions.*;

try {
    List<Message> messages = ClaudeSDK.query("Hello");
} catch (CLINotFoundException e) {
    System.err.println("Claude Code CLI not found. Install with:");
    System.err.println("  curl -fsSL https://claude.ai/install.sh | bash");
} catch (CLIConnectionException e) {
    System.err.println("Failed to connect to CLI: " + e.getMessage());
} catch (ResultException e) {
    // A control request failed on a terminal error result — in practice an
    // `initialize` the CLI refused during startup (e.g. a resume rejected by
    // resumeDropsTurn). An error result *during* the run arrives as a
    // QueryFailedException instead; see below.
    System.err.println("Startup failed: " + e.subtype() + " / " + e.terminalReason());
} catch (ProcessException e) {
    System.err.println("Process failed with exit code: " + e.getExitCode());
    System.err.println("Stderr: " + e.getStderr());
} catch (CLIJSONDecodeException e) {
    System.err.println("Failed to parse JSON response: " + e.getMessage());
    System.err.println("Raw line: " + e.getLine());
} catch (MessageParseException e) {
    System.err.println("Failed to parse message: " + e.getMessage());
    System.err.println("Data: " + e.getData());
} catch (QueryFailedException e) {
    // The run ended in an error result (max turns, max budget, an API
    // failure). The messages that arrived before it are still available...
    System.err.println("Run ended early: " + e.getMessage());
    ResultMessage result = e.resultMessage();
    if (result != null) {
        System.err.println("Stopped by: " + result.subtype());
        System.err.println("Spent: $" + result.totalCostUsd());
    }
    // ...and the typed payload is on the cause.
    if (e.getCause() instanceof ResultException cause) {
        System.err.println("Why: " + cause.terminalReason()
                + " (HTTP " + cause.apiErrorStatus() + ")");
    }
} catch (ClaudeSDKException e) {
    System.err.println("SDK error: " + e.getMessage());
}
```

### Exception Hierarchy

```
ClaudeSDKException (base)
├── CLIConnectionException
│   └── CLINotFoundException
├── ProcessException
│   └── ResultException
├── CLIJSONDecodeException
├── MessageParseException
└── QueryFailedException
```

`ResultException` is raised when the CLI ends a failed run by emitting a
`result` message with `is_error: true` and then exiting non-zero. It replaces
the bare "exit code 1" `ProcessException` for that case and carries the
result's payload — `subtype()`, `errors()`, `result()`, `apiErrorStatus()`,
`terminalReason()`, `sessionId()` and the raw `data()` — so callers can branch
on *why* the run failed. Note that a run ending on an API failure arrives as
`subtype() == "success"` with `terminalReason() == "api_error"` and the prose
in `result()`. Existing `catch (ProcessException e)` handlers keep working.

Usually you meet it as `QueryFailedException.getCause()`, not on its own: the
collecting `query(...)` wraps it so the messages already received are not lost.
It is thrown directly only by a failed control request, such as an `initialize`
the CLI refuses at startup. `ClaudeSDKClient.receiveResponse()` does not throw
it at all — that iterator stops at the `ResultMessage`, so check
`ResultMessage.isError()` there instead.

`QueryFailedException` is specific to the collecting `ClaudeSDK.query(...)`
family. The CLI reports conditions like `error_max_turns` and
`error_max_budget_usd` by emitting a complete turn — including a final
`ResultMessage` carrying the subtype and cost — and *then* exiting non-zero.
A streaming consumer (`ClaudeSDKClient.receiveMessages()` /
`receiveResponse()`) sees every one of those messages before the raise; a
collecting call has to either return a list or throw, so it throws this and
hands the collected messages back via `partialMessages()` and the
`resultMessage()` convenience accessor; its `getCause()` is the
`ResultException` described above. Catch it whenever you set `maxTurns`
or `maxBudgetUsd`: reaching a cap you configured is an expected outcome, not
a crash. Since 0.2.6 it is also thrown, with the messages received so far and
the interrupt flag restored, when the thread running `ClaudeSDK.query(...)` is
interrupted; a streaming iterator throws `ClaudeSDKException` in that case.

## Streaming Events

Enable partial message streaming for real-time updates.

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .includePartialMessages(true)
    .build();

try (var client = ClaudeSDK.createClient(options)) {
    client.connect("Write a long story");

    Iterator<Message> messages = client.receiveMessages();
    while (messages.hasNext()) {
        Message msg = messages.next();
        if (msg instanceof StreamEvent event) {
            // Process streaming delta
            System.out.print(event.event().get("delta"));
        } else if (msg instanceof AssistantMessage assistant) {
            // Complete message
            System.out.println("\n--- Complete ---");
            System.out.println(assistant.getTextContent());
        } else if (msg instanceof ResultMessage result) {
            break;  // Done
        }
    }
}
```

## File Checkpointing

Track file changes and rewind to previous states.

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .enableFileCheckpointing(true)
    .build();

try (var client = ClaudeSDK.createClient(options)) {
    client.connect("Modify some files");

    String checkpointId = null;
    for (Message msg : client.receiveResponse()) {
        if (msg instanceof UserMessage user && user.uuid() != null) {
            checkpointId = user.uuid();  // Save checkpoint
        }
    }

    // Later, rewind to checkpoint
    if (checkpointId != null) {
        client.rewindFiles(checkpointId);
    }
}
```

## Custom Agents

Define custom agents with specific capabilities.

```java
AgentDefinition codeReviewer = new AgentDefinition(
    "Code Review Agent",
    "You are an expert code reviewer. Focus on security, performance, and best practices.",
    List.of("Read", "Grep", "Glob"),
    "sonnet"
);

AgentDefinition testWriter = new AgentDefinition(
    "Test Writer Agent",
    "You write comprehensive unit tests.",
    List.of("Read", "Write", "Bash"),
    "sonnet"
);

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .agents(Map.of(
        "code-reviewer", codeReviewer,
        "test-writer", testWriter
    ))
    .build();
```

## Examples

See the `examples/` module for complete working examples:

- `QuickStart.java` - Basic usage
- `MultiTurnConversation.java` - Interactive conversations
- `ToolUsage.java` - Using built-in tools
- `McpServer.java` - Creating custom MCP tools
- `AutoSchemaGeneration.java` - Automatic schema generation for tools
- `Hooks.java` - Hook callbacks (including new hook events: Notification, SubagentStart, PermissionRequest)
- `PermissionCallbacks.java` - Custom permission logic
- `StreamingEvents.java` - Real-time streaming
- `StructuredOutputExample.java` - Structured output with JSON Schema validation (simple, nested, enum, with tools)
- `DynamicControlExample.java` - Dynamic control features (setPermissionMode, setModel, interrupt)
- `ErrorHandling.java` - Exception handling
- `AdvancedFeatures.java` - Checkpointing, sandbox, structured output
- `ToolsConfigurationExample.java` - Tools configuration (array, preset, empty)
- `MaxBudgetExample.java` - Budget limiting and cost control
- `SettingSourcesExample.java` - Settings sources (user, project, local)
- `StderrCallbackExample.java` - Capturing CLI stderr output
- `PluginsExample.java` - Plugin system usage
- `AgentsExample.java` - Programmatic subagent definitions
- `FilesystemAgentsExample.java` - Filesystem-based agent configuration
- `LargeAgentsExample.java` - Large agent definitions (260KB+) via initialize request
- `SystemPromptExample.java` - Custom system prompt usage
- `IncludePartialMessagesExample.java` - Streaming with partial message updates
- `MessageOriginExample.java` - Message provenance, matching a result to its prompt by uuid, and conversation resets
- `ParallelToolSessionReadsExample.java` - Reading back a turn with parallel tool calls, checked against the live CLI

### Running Examples

The examples module is a separate Maven module that depends on the SDK. Building from the repository root satisfies that dependency from the reactor; building `examples/` on its own resolves it from Maven Central, which requires no repository or authentication setup.

#### Option 1: Run Examples from Root Directory (Recommended)

Build all modules and run an example:

```bash
# Build all modules (SDK + examples)
mvn clean package -DskipTests

# Run an example using Maven exec plugin
mvn exec:java -Dexec.mainClass="examples.QuickStart" -pl examples

# Run different examples
mvn exec:java -Dexec.mainClass="examples.MultiTurnConversation" -pl examples
mvn exec:java -Dexec.mainClass="examples.McpServer" -pl examples
```

#### Option 2: Run Examples from Examples Directory

```bash
# Navigate to examples directory
cd examples

# Build examples (resolves the published SDK from Maven Central)
mvn clean package -DskipTests

# Run an example using Maven exec plugin
mvn exec:java -Dexec.mainClass="examples.QuickStart"

# Or use java -cp
java -cp target/classes:target/dependency/* examples.QuickStart
```

#### Option 3: Run Examples with Local Development SDK

To test examples against your local development version of the SDK (not the published version):

1. Install the SDK locally:
   ```bash
   cd sdk
   mvn clean install -DskipTests
   cd ..
   ```

2. Update `examples/pom.xml` to use the SNAPSHOT version:
   ```xml
   <dependency>
       <groupId>in.vidyalai</groupId>
       <artifactId>claude-agent-sdk-java</artifactId>
       <version>0.1.1-SNAPSHOT</version>
   </dependency>
   ```

3. Run examples as described in Option 1 or 2.

**Note:** You can also pin the examples module to a released SDK version by setting the dependency's `<version>` in `examples/pom.xml` to that release (e.g. `0.2.9`). It resolves from Maven Central, so no repository or authentication setup is needed.

## Thread Safety

- `ClaudeSDKClient` is **not thread-safe**. Use one client per thread or synchronize access.
- `ClaudeSDK.query()` methods create new connections and are safe to call from multiple threads.
- Callbacks (hooks, permissions) may be called from different threads; ensure your callback implementations are thread-safe.

## Concurrency Model: Python vs Java

The Java SDK uses a fundamentally different concurrency model than the Python SDK. Understanding these differences helps when porting code or comparing examples.

### Python SDK: Async/Await Model

The Python SDK uses Python's `async`/`await` syntax with asyncio or trio:

```python
# Python SDK - async/await with asyncio
async def example():
    async with ClaudeSDKClient() as client:
        await client.connect("Hello")
        async for message in client.receive_response():
            print(message)

# Python SDK - streaming with async iterables
async def message_stream():
    yield {"type": "user", "message": {"role": "user", "content": "Hi"}}
    yield {"type": "user", "message": {"role": "user", "content": "Bye"}}

await client.connect(message_stream())
```

**Key Python Features:**
- `async`/`await` keywords for non-blocking operations
- `async for` for iterating over async iterables
- `async with` for async context managers
- Async iterables/generators (`async def` with `yield`)
- Libraries: asyncio, trio

### Java SDK: Synchronous + CompletableFuture Model

The Java SDK uses synchronous APIs with CompletableFuture for asynchronous operations:

```java
// Java SDK - synchronous with try-with-resources
try (var client = ClaudeSDK.createClient()) {
    client.connect("Hello");
    for (Message message : client.receiveResponse()) {
        System.out.println(message);
    }
}

// Java SDK - streaming with Iterator
List<Map<String, Object>> messages = List.of(
    Map.of("type", "user", "message", Map.of("role", "user", "content", "Hi")),
    Map.of("type", "user", "message", Map.of("role", "user", "content", "Bye"))
);
client.query(messages.iterator());
```

**Key Java Features:**
- **Synchronous iterators** (`Iterator<Message>`) instead of async iterables
- **Try-with-resources** (`try (...)`) instead of async context managers
- **CompletableFuture** for async callbacks (hooks, permissions)
- **Virtual threads** for efficient blocking I/O when running on Java 21+, with a platform-thread fallback on 17-20
- **ExecutorService** for background task management

### Why Python Async Examples Don't Directly Translate

Some Python SDK examples don't have direct Java equivalents because they demonstrate async-specific patterns:

| Python Example | Why Not in Java | Java Equivalent |
|----------------|-----------------|-----------------|
| `streaming_mode_ipython.py` | IPython-specific async REPL integration | Use Java REPL (jshell) with synchronous APIs |
| `streaming_mode_trio.py` | Trio-specific concurrency library | Use standard Java concurrency (ExecutorService, virtual threads) |
| `test_connect_with_async_iterable` | Async generator pattern | `client.query(Iterator<Map>)` with regular Iterator |
| `test_concurrent_send_receive` | Async concurrent operations | Use `Thread.startVirtualThread()` or ExecutorService |

### Concurrent Operations in Java

For operations that need true concurrency in Java:

```java
// Concurrent send and receive using virtual threads
try (var client = ClaudeSDK.createClient()) {
    client.connect();

    // Receive in background thread
    Thread receiveThread = Thread.startVirtualThread(() -> {
        Iterator<Message> messages = client.receiveMessages();
        while (messages.hasNext()) {
            Message msg = messages.next();
            if (msg instanceof ResultMessage) break;
            System.out.println("Received: " + msg);
        }
    });

    // Send from main thread
    client.sendMessage("First message");
    Thread.sleep(1000);
    client.sendMessage("Second message");

    receiveThread.join();
}
```

### Performance Considerations

- **Python**: Async I/O is efficient for I/O-bound operations but requires explicit `await` points
- **Java**: Virtual threads (Project Loom) make blocking I/O as efficient as async without syntax changes
- **Java**: Synchronous APIs are simpler to use and debug than async code
- **Python**: Trio provides structured concurrency; Java achieves similar with try-with-resources and ExecutorService

### Migration Guide: Python to Java

| Python Pattern | Java Equivalent |
|----------------|-----------------|
| `async with client:` | `try (var client = ...) {` |
| `await client.connect()` | `client.connect()` (synchronous) |
| `async for msg in client.receive():` | `for (Message msg : client.receiveResponse())` |
| `await asyncio.sleep(1)` | `Thread.sleep(1000)` |
| `asyncio.create_task()` | `Thread.startVirtualThread(() -> ...)` |
| `async def generator():` + `yield` | `Iterator<T>` implementation |
| `CompletableFuture.completed()` | `CompletableFuture.completedFuture()` |

**Bottom Line:** The Java SDK prioritizes simplicity and uses synchronous APIs with virtual threads for efficient concurrency, while the Python SDK uses async/await for non-blocking operations. Both achieve similar functionality with their respective language idioms.

## Best Practices

1. **Always close clients** - Use try-with-resources or call `disconnect()` in a finally block.
2. **Handle errors gracefully** - Catch specific exceptions for better error messages.
3. **Set appropriate timeouts** - Use `maxTurns` and `maxBudgetUsd` to limit execution.
4. **Use permission callbacks for security** - Don't rely solely on `permissionMode`.
5. **Prefer SDK MCP servers** - They're faster and easier to debug than external processes.

## Documentation

- **[Python SDK Feature Parity Analysis](docs/PYTHON_SDK_PARITY.md)** - Comprehensive comparison between Python and Java SDKs, including feature parity status, type system comparison, examples coverage, and implementation details.

## License

[MIT](LICENSE) 
