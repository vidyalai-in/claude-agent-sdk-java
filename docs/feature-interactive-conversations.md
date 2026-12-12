# Interactive Conversations

Interactive conversations enable multi-turn, stateful interactions with Claude using the `ClaudeSDKClient` class.

## Table of Contents
- [Overview](#overview)
- [When to Use ClaudeSDKClient](#when-to-use-claudesdkclient)
- [Basic Usage](#basic-usage)
- [Connection Management](#connection-management)
- [Sending Messages](#sending-messages)
- [Receiving Messages](#receiving-messages)
  - [Waiting for background sub-agents](#waiting-for-background-sub-agents)
- [Control Methods](#control-methods)
- [Session Management](#session-management)
- [Thread Safety](#thread-safety)
- [Resource Management](#resource-management)
- [Examples](#examples)
- [Best Practices](#best-practices)

## Overview

`ClaudeSDKClient` provides full control over bidirectional conversations with Claude. Unlike the simple `ClaudeSDK.query()` facade, the client:

- **Maintains State**: Conversation context preserved across messages
- **Bidirectional**: Send and receive messages at any time
- **Interactive**: Send follow-ups based on responses
- **Controllable**: Interrupt, change model, adjust permissions dynamically
- **Session-aware**: Support for resuming and forking sessions

## When to Use ClaudeSDKClient

### ✅ Perfect For

1. **Chat Interfaces**
   ```java
   try (var client = ClaudeSDK.createClient()) {
       client.connect();
       while (userInput = getUserInput()) {
           client.sendMessage(userInput);
           for (var msg : client.receiveResponse()) {
               display(msg);
           }
       }
   }
   ```

2. **REPL-like Interfaces**
   ```java
   while (true) {
       String command = console.readLine();
       client.sendMessage(command);
       processResponse(client.receiveResponse());
   }
   ```

3. **Multi-turn Conversations**
   ```java
   client.sendMessage("What is Python?");
   // ... process response
   client.sendMessage("Show me a code example");
   // ... context preserved
   ```

4. **Interactive Debugging**
   ```java
   client.sendMessage("Analyze this error");
   var response = client.receiveResponse();
   if (needsMoreInfo) {
       client.sendMessage("Here's more context...");
   }
   ```

5. **Long-running Sessions**
   ```java
   try (var client = ClaudeSDK.createClient(options)) {
       client.connect();
       // Hours-long session with state
   }
   ```

### ❌ Not Ideal For

- Simple one-off questions → Use `ClaudeSDK.query()`
- Batch processing → Use `ClaudeSDK.query()`
- Fire-and-forget scripts → Use `ClaudeSDK.query()`

## Basic Usage

### Creating and Connecting

```java
import in.vidyalai.claude.sdk.ClaudeSDK;
import in.vidyalai.claude.sdk.ClaudeSDKClient;
import in.vidyalai.claude.sdk.ClaudeAgentOptions;

// Create with default options
ClaudeSDKClient client = ClaudeSDK.createClient();

// Or with custom options
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-4-5")
    .maxTurns(20)
    .build();
ClaudeSDKClient client = ClaudeSDK.createClient(options);

// Connect (establishes subprocess)
client.connect();
```

### Simple Conversation

```java
try (var client = ClaudeSDK.createClient()) {
    client.connect();

    // First message
    client.sendMessage("What is 2 + 2?");
    for (var msg : client.receiveResponse()) {
        if (msg instanceof AssistantMessage assistant) {
            System.out.println(assistant.getTextContent());
        }
    }

    // Follow-up (context preserved)
    client.sendMessage("What about 3 + 3?");
    for (var msg : client.receiveResponse()) {
        if (msg instanceof AssistantMessage assistant) {
            System.out.println(assistant.getTextContent());
        }
    }
}
```

### Connect with Initial Message

```java
// Connect and send initial message in one call
client.connect("Hello, Claude!");

for (var msg : client.receiveResponse()) {
    // Process initial response
}
```

## Connection Management

### connect()

Establishes connection to Claude Code CLI.

```java
client.connect();  // No initial message
client.connect("Initial prompt");  // With initial message
```

**Thread Safety**: Thread-safe and idempotent. `connect()`, `disconnect()` and `close()` are serialized: each waits for one already running on another thread.

**Throws**:
- `IllegalStateException` - If called after `close()`, or if another thread calls `close()` while the connect is running (the connect releases everything it set up first)
- `CLIConnectionException` - If connection fails

### isConnected()

Check if client is connected.

```java
if (client.isConnected()) {
    client.sendMessage("Hello");
}
```

### disconnect() / close()

Close the connection and cleanup resources.

```java
client.disconnect();  // Explicit disconnect
// or
client.close();  // AutoCloseable

// Best practice: use try-with-resources
try (var client = ClaudeSDK.createClient()) {
    // Use client
}  // Automatically closed
```

**Thread Safety**: Thread-safe and idempotent. Safe to call multiple times.

It is also safe from inside a `canUseTool`, hook or SDK MCP tool callback, and from a thread whose interrupt flag is set: the CLI still gets stdin EOF and its grace period, and the flag is preserved. The request the calling callback serves is left unanswered.

It is safe from inside a `receiveResponse()` or `receiveMessages()` loop too: the loop ends without an error, with or without [`waitForBackgroundAgents`](#waiting-for-background-sub-agents), and messages it has not read yet are dropped. A loop on another thread ends the same way.

**Grace period**: once stdin is closed, Claude Code gets 5 seconds to exit on its own. If it is still running after that, for example still writing a reply or running a background sub-agent, the SDK stops it and the unfinished work is lost. Since 0.2.9 this is logged as one `WARNING` (through `java.util.logging`) that names the CLI's process id. To let background sub-agents finish before you disconnect, see [Waiting for background sub-agents](#waiting-for-background-sub-agents).

## Sending Messages

### sendMessage(String prompt)

Send a message and continue receiving.

```java
client.sendMessage("Hello, Claude!");
```

**Use when**: You want to send a message and continue listening for all events.

### sendMessage(String prompt, String sessionId)

Send a message to a specific session.

```java
client.sendMessage("Hello!", "session-1");
```

### query(String prompt)

Send a message and receive only the response (blocks until ResultMessage).

```java
List<Message> response = client.query("What is 2 + 2?");
```

**Use when**: You want a request/response pattern (send and wait for complete response).

### query(String prompt, String sessionId)

Query with specific session ID.

```java
List<Message> response = client.query("Question", "session-1");
```

### query(Iterator<Map<String, Object>> messageStream)

Send multiple messages as a stream.

```java
var messages = List.of(
    Map.of("type", "user", "session_id", "default",
           "message", Map.of("role", "user", "content", "First")),
    Map.of("type", "user", "session_id", "default",
           "message", Map.of("role", "user", "content", "Second"))
);

List<Message> responses = client.query(messages.iterator());
```

## Receiving Messages

### receiveMessages()

Returns an iterator over ALL messages (continuous stream).

```java
Iterator<Message> messages = client.receiveMessages();

while (messages.hasNext()) {
    Message msg = messages.next();
    // Process each message as it arrives

    if (shouldStop(msg)) {
        break;
    }
}
```

**Use when**:
- You want to process messages continuously
- You're handling multiple sessions
- You need to see all events including system messages

**Characteristics**:
- Iterator blocks until message available
- Returns messages until stream ends
- Multiple iterators share the same queue (messages distributed)
- Interrupting the thread blocked in `hasNext()` throws `ClaudeSDKException` (cause `InterruptedException`) with the interrupt flag restored; it is never reported as the end of the stream

### receiveResponse()

Returns an iterator that stops at the next ResultMessage.

```java
Iterable<Message> response = client.receiveResponse();

for (Message msg : response) {
    // Process messages until ResultMessage
}
// Iterator auto-closes when ResultMessage received
```

**Use when**:
- You want request/response pattern
- You're waiting for a specific query to complete
- You want automatic stopping at ResultMessage

**Characteristics**:
- Blocks until messages available
- Stops and auto-closes at ResultMessage (with `waitForBackgroundAgents(true)`, at the point Claude Code reports idle; see [below](#waiting-for-background-sub-agents))
- Returns all messages for one complete response
- An interrupt while waiting throws `ClaudeSDKException`, as with `receiveMessages()`
- `disconnect()`, from the loop body or another thread, ends it early without an error

### Waiting for background sub-agents

*Since 0.2.9.* By default `receiveResponse()` stops at the first `ResultMessage`. A sub-agent Claude started in the background can still be running at that point. When it finishes, Claude runs a turn of its own to handle its result, and that turn's messages wait for your next read. If you `disconnect()` while the sub-agent is still running, Claude Code is stopped after its grace period and the sub-agent's work is lost.

`waitForBackgroundAgents(true)` makes `receiveResponse()` keep reading past the `ResultMessage` while Claude Code reports that it is still busy, and yield the turns it runs when the background work finishes, their `ResultMessage` objects included, until Claude Code reports that it is idle:

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .waitForBackgroundAgents(true)
    .build();

try (var client = ClaudeSDK.createClient(options)) {
    client.connect();
    client.query("Launch a background agent to review the tests, then report back.");

    int results = 0;
    for (Message msg : client.receiveResponse()) {
        if (msg instanceof AssistantMessage assistant) {
            System.out.println(assistant.getTextContent());
        } else if (msg instanceof ResultMessage) {
            results++;   // one per turn: your prompt's, then each follow-up
        }
    }
    System.out.println("Turns read: " + results);
}
```

What changes with the option on:

- A response can hold several `ResultMessage` objects, and its last message is not always a `ResultMessage`. If you call `interrupt()` between turns and then read what is left, it can hold none.
- Sending another prompt after the answer to yours has arrived ends the current response; the new prompt's turns belong to the next `receiveResponse()` call.
- While a background sub-agent or workflow the SDK saw start is still running, the wait has no time limit. Anything else that keeps Claude Code busy between turns ends the wait once `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` milliseconds pass with no new turn starting. The value is read from the options' `env`, then from the process environment; it defaults to 10 minutes, and `0` means no limit. The clock stops while Claude Code waits for your `canUseTool` callback to answer a permission request.
- Every prompt the client writes is sent with a `uuid`, so results can be matched to the prompts they answer. A non-empty string `uuid` you set on a message passed to `query(Iterator)` is kept.
- `receiveMessages()` is unchanged: the session-state frames the wait relies on are never yielded there.

Limits:

- A background shell command (`Bash` with `run_in_background`) is not waited for: Claude Code does not count one as keeping it busy.
- It needs Claude Code 2.1.284 or later. With `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` or `CLAUDE_CODE_SDK_READS_SESSION_STATE=0` set, it has no effect and `receiveResponse()` stops at the first result as before.
- The option is read when the session starts (at `connect()`).
- `ClaudeSDK.query()` ignores it. With that one-shot API, reading the messages to the end is what lets background sub-agents finish.

`disconnect()` inside the loop still ends the response at once and without an error. This mirrors the Python SDK's `wait_for_background_agents`.

### Processing Messages

```java
for (Message msg : client.receiveResponse()) {
    switch (msg) {
        case UserMessage user ->
            System.out.println("User: " + user.content());

        case AssistantMessage assistant -> {
            System.out.println("Claude: " + assistant.getTextContent());

            // Process tool uses
            for (ContentBlock block : assistant.content()) {
                if (block instanceof ToolUseBlock tool) {
                    System.out.println("Tool: " + tool.name());
                }
            }
        }

        case ResultMessage result -> {
            System.out.println("Done! Cost: $" + result.totalCostUsd());
            System.out.println("Stop reason: " + result.stopReason());
        }

        case SystemMessage system ->
            System.out.println("System: " + system.subtype());

        case StreamEvent event ->
            System.out.println("Partial: " + event.event().get("delta"));
    }
}
```

## Control Methods

### interrupt()

Interrupt the current execution.

```java
// In another thread
client.interrupt();
```

**Use cases**:
- User cancels operation
- Timeout reached
- Stop expensive operation

### setModel(String model)

Change the AI model mid-conversation.

```java
client.setModel("claude-opus-4-6");
```

**Use cases**:
- Switch to more powerful model for complex tasks
- Switch to cheaper model for simple questions

### setPermissionMode(PermissionMode mode)

Change permission mode during conversation.

```java
client.setPermissionMode(PermissionMode.ACCEPT_EDITS);
```

**Available modes**:
- `DEFAULT` - Standard permission behavior (the CLI's default)
- `ACCEPT_EDITS` - Auto-accept edits, ask for others
- `PLAN` - Planning mode; no tools are executed
- `BYPASS_PERMISSIONS` - Skip all permission checks
- `DONT_ASK` - Deny anything not pre-approved by allow rules
- `AUTO` - A model classifier approves or denies each tool call

### rewindFiles(String userMessageId)

Rewind files to their state at a specific user message (requires checkpointing).

```java
// Enable checkpointing in options
var options = ClaudeAgentOptions.builder()
    .enableFileCheckpointing(true)
    .extraArgs(Map.of("replay-user-messages", ""))  // so UserMessage carries a uuid
    .build();

try (var client = ClaudeSDK.createClient(options)) {
    client.connect();

    client.sendMessage("Create file.txt");
    for (var msg : client.receiveResponse()) {
        if (msg instanceof UserMessage user) {
            String messageId = user.uuid();
            // Save ID for later
        }
    }

    // Later: rewind to that message
    client.rewindFiles(messageId);
}
```

### getMcpStatus()

Get status of MCP server connections.

```java
McpStatusResponse status = client.getMcpStatus();
for (McpServerStatus server : status.mcpServers()) {
    System.out.println(server.name() + ": " + server.status());
}
```

### getServerInfo()

Get server initialization info.

```java
Map<String, Object> info = client.getServerInfo();
System.out.println("Commands: " + info.get("commands"));
```

## Session Management

### Default Session

By default, all messages use the "default" session.

```java
client.sendMessage("Hello");  // Uses "default" session
```

### Multiple Sessions

Send messages to different sessions.

```java
// Session 1
client.sendMessage("Analyze code.java", "session-1");

// Session 2
client.sendMessage("Write tests", "session-2");

// Receive from all sessions
Iterator<Message> messages = client.receiveMessages();
while (messages.hasNext()) {
    var msg = messages.next();
    // Process messages from any session
}
```

### Resume Previous Session

```java
// First conversation
var options1 = ClaudeAgentOptions.builder()
    .build();

try (var client = ClaudeSDK.createClient(options1)) {
    client.connect("What is Java?");
    // ... conversation
}

// Later: resume with context
var options2 = ClaudeAgentOptions.builder()
    .resume("previous-session-id")
    .build();

try (var client = ClaudeSDK.createClient(options2)) {
    client.connect("Tell me more");
    // Has context from previous session
}
```

### Fork Session

Fork creates a new session from an existing one.

```java
var options = ClaudeAgentOptions.builder()
    .resume("previous-session-id")
    .forkSession(true)  // Fork instead of continue
    .build();
```

**Difference**:
- `resume(id)` - Continues the same session
- `resume(id) + forkSession(true)` - Creates new session with same context

## Thread Safety

`ClaudeSDKClient` is **partially thread-safe**:

### Thread-Safe Operations

```java
// ✅ Safe: Multiple threads can send
Thread t1 = Thread.startVirtualThread(() ->
    client.sendMessage("Query 1"));
Thread t2 = Thread.startVirtualThread(() ->
    client.sendMessage("Query 2"));

// ✅ Safe: Control methods
client.interrupt();
client.setModel("claude-sonnet-4-5");
client.setPermissionMode(PermissionMode.ACCEPT_ALL);

// ✅ Safe: connect(), disconnect() and close() are serialized
client.connect();  // Only one connection established
```

### Shared State

```java
// ⚠️ Warning: Multiple iterators share the queue
Iterator<Message> iter1 = client.receiveMessages();
Iterator<Message> iter2 = client.receiveMessages();

// Messages distributed across both iterators!
// Typically use only one iterator per client
```

### Best Practice

```java
// ✅ Good: One receive loop per client
try (var client = ClaudeSDK.createClient()) {
    client.connect();

    // Dedicated receive thread
    Thread.ofVirtual().start(() -> {
        Iterator<Message> messages = client.receiveMessages();
        while (messages.hasNext()) {
            var msg = messages.next();
            processMessage(msg);
        }
    });

    // Main thread sends
    client.sendMessage("Question 1");
    client.sendMessage("Question 2");
}
```

## Resource Management

### AutoCloseable

Always use try-with-resources:

```java
try (ClaudeSDKClient client = ClaudeSDK.createClient()) {
    client.connect();
    // Use client
}  // Automatically cleaned up
```

### Manual Cleanup

If not using try-with-resources:

```java
ClaudeSDKClient client = ClaudeSDK.createClient();
try {
    client.connect();
    // Use client
} finally {
    client.close();  // Important!
}
```

### Resources Cleaned Up

On `close()`, the client cleans up:
- QueryHandler and thread pools
- Streaming executor
- Transport and CLI subprocess
- Message queues and iterators

## Examples

### Example 1: Interactive Chat

```java
import java.util.Scanner;

public class Chat {
    public static void main(String[] args) {
        var options = ClaudeAgentOptions.builder()
            .model("claude-sonnet-4-5")
            .build();

        try (var client = ClaudeSDK.createClient(options);
             var scanner = new Scanner(System.in)) {

            client.connect();
            System.out.println("Chat started! Type 'exit' to quit.");

            while (true) {
                System.out.print("\nYou: ");
                String input = scanner.nextLine();

                if ("exit".equalsIgnoreCase(input)) {
                    break;
                }

                client.sendMessage(input);

                System.out.print("Claude: ");
                for (var msg : client.receiveResponse()) {
                    if (msg instanceof AssistantMessage assistant) {
                        System.out.print(assistant.getTextContent());
                    }
                }
                System.out.println();
            }
        }
    }
}
```

### Example 2: Interrupt Long Operation

```java
import java.util.concurrent.TimeUnit;

public class InterruptExample {
    public static void main(String[] args) {
        try (var client = ClaudeSDK.createClient()) {
            client.connect();

            // Start long operation in background
            Thread.ofVirtual().start(() -> {
                client.sendMessage("Analyze all files in this large codebase");
                for (var msg : client.receiveResponse()) {
                    System.out.println(msg);
                }
            });

            // Wait 5 seconds then interrupt
            TimeUnit.SECONDS.sleep(5);
            System.out.println("Interrupting...");
            client.interrupt();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
```

### Example 3: Dynamic Model Switching

```java
public class ModelSwitching {
    public static void main(String[] args) {
        try (var client = ClaudeSDK.createClient()) {
            client.connect();

            // Simple question with Haiku
            client.setModel("claude-haiku-4-5");
            client.sendMessage("What is 2+2?");
            processResponse(client.receiveResponse());

            // Complex question with Opus
            client.setModel("claude-opus-4-6");
            client.sendMessage("Explain quantum entanglement");
            processResponse(client.receiveResponse());

            // Back to Sonnet for balanced tasks
            client.setModel("claude-sonnet-4-5");
            client.sendMessage("Write a Java function");
            processResponse(client.receiveResponse());
        }
    }
}
```

### Example 4: Multi-session Management

```java
public class MultiSession {
    public static void main(String[] args) {
        try (var client = ClaudeSDK.createClient()) {
            client.connect();

            // Start multiple tasks in different sessions
            client.sendMessage("Review code.java for bugs", "review");
            client.sendMessage("Write tests for util.java", "testing");
            client.sendMessage("Document api.java", "docs");

            // Process responses from all sessions
            Iterator<Message> messages = client.receiveMessages();
            while (messages.hasNext()) {
                var msg = messages.next();
                switch (msg) {
                    case AssistantMessage a ->
                        System.out.println("[Session] " + a.getTextContent());
                    case ResultMessage r ->
                        System.out.println("[Done] Cost: $" + r.totalCostUsd());
                    default -> {}
                }

                // Stop when all three sessions complete
                if (allSessionsComplete()) {
                    break;
                }
            }
        }
    }
}
```

### Example 5: File Checkpointing

```java
public class Checkpointing {
    public static void main(String[] args) {
        var options = ClaudeAgentOptions.builder()
            .enableFileCheckpointing(true)
            .extraArgs(Map.of("replay-user-messages", ""))
            .build();

        try (var client = ClaudeSDK.createClient(options)) {
            client.connect();

            String checkpointId = null;

            // Create a file and save checkpoint
            client.sendMessage("Create test.txt with 'Hello'");
            for (var msg : client.receiveResponse()) {
                if (msg instanceof UserMessage user) {
                    checkpointId = user.uuid();
                }
            }

            // Modify the file
            client.sendMessage("Append 'World' to test.txt");
            for (var msg : client.receiveResponse()) {}

            // Rewind to original state
            if (checkpointId != null) {
                client.rewindFiles(checkpointId);
                System.out.println("Rewound to checkpoint");
            }
        }
    }
}
```

## Best Practices

### 1. Use Try-with-Resources

```java
// ✅ Good
try (var client = ClaudeSDK.createClient()) {
    client.connect();
}

// ❌ Bad: Resource leak
var client = ClaudeSDK.createClient();
client.connect();
// Forgot to close!
```

### 2. Handle Connection Errors

```java
// ✅ Good
try (var client = ClaudeSDK.createClient()) {
    try {
        client.connect();
    } catch (CLIConnectionException e) {
        System.err.println("Failed to connect: " + e.getMessage());
        return;
    }
    // Use client
}
```

### 3. Use receiveResponse() for Request/Response

```java
// ✅ Good: Clean request/response
client.sendMessage("Question");
for (var msg : client.receiveResponse()) {
    // Processes until ResultMessage
}

// ❌ Bad: Manual ResultMessage checking
Iterator<Message> messages = client.receiveMessages();
while (messages.hasNext()) {
    var msg = messages.next();
    if (msg instanceof ResultMessage) break;
}
```

### 4. Don't Create Multiple Receive Iterators

```java
// ✅ Good: Single iterator
Iterator<Message> messages = client.receiveMessages();

// ❌ Bad: Messages split across iterators
Iterator<Message> iter1 = client.receiveMessages();
Iterator<Message> iter2 = client.receiveMessages();
```

### 5. Set Appropriate Limits

```java
// ✅ Good: Configure limits
var options = ClaudeAgentOptions.builder()
    .maxTurns(50)  // Long conversation
    .maxBudgetUsd(5.0)
    .build();

// ❌ Bad: No limits in interactive session
var client = ClaudeSDK.createClient();  // Could be expensive!
```

### 6. Handle All Message Types

```java
// ✅ Good: Exhaustive pattern matching
for (var msg : client.receiveResponse()) {
    switch (msg) {
        case UserMessage u -> handleUser(u);
        case AssistantMessage a -> handleAssistant(a);
        case ResultMessage r -> handleResult(r);
        case SystemMessage s -> handleSystem(s);
        case StreamEvent e -> handleStream(e);
    }
}
```

### 7. Use Control Methods Appropriately

```java
// ✅ Good: Switch models based on task complexity
if (isComplexTask) {
    client.setModel("claude-opus-4-6");
}

client.sendMessage(task);

// ✅ Good: Interrupt on timeout
CompletableFuture.delayedExecutor(30, TimeUnit.SECONDS)
    .execute(() -> client.interrupt());
```

## See Also

- [Simple Queries](./feature-simple-queries.md) - For one-shot queries
- [Configuration Options](./feature-configuration-options.md) - All ClaudeAgentOptions
- [Message Types](./feature-message-types.md) - Understanding messages
- [ClaudeSDKClient API Reference](./api-claude-sdk-client.md) - Complete API docs
