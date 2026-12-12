# Streaming Events

Real-time partial message updates during Claude responses.

## Overview

Stream events provide incremental updates as Claude generates responses, enabling real-time UI updates and progress indication.

## Enabling Streaming

```java
var options = ClaudeAgentOptions.builder()
    .includePartialMessages(true)
    .build();
```

## StreamEvent Type

```java
record StreamEvent(
    String uuid,
    String sessionId,
    Map<String, Object> event,                 // the raw Anthropic API stream event
    @Nullable String parentToolUseId,
    @Nullable String userMessageUuid,
    @Nullable List<String> userMessageUuids
) implements Message {
    String eventType();  // event.get("type"), e.g. "content_block_delta"
}
```

## Event Types

### Content Events
- `"content_block_start"` - New content block begins
- `"content_block_delta"` - Incremental content update
- `"content_block_stop"` - Content block complete

### Message Events
- `"message_start"` - Message generation begins
- `"message_delta"` - Message metadata update
- `"message_stop"` - Message generation complete

### Streaming thinking

Thinking arrives as `content_block_delta` events whose `delta` has type `thinking_delta`. Since CLI 2.1.287 the thinking text is left out unless you ask for it: the `thinking_delta` events still arrive, but with empty text. Ask for summarized thinking through the `thinking` option. Current models think adaptively, and a fixed budget (`ThinkingConfigEnabled`) can give no thinking at all, so `IncludePartialMessagesExample` uses adaptive thinking (since 0.2.9) and lets the model decide whether to think:

```java
var options = ClaudeAgentOptions.builder()
    .includePartialMessages(true)
    .model("claude-sonnet-5-5")
    .thinking(new ThinkingConfigAdaptive(ThinkingDisplay.SUMMARIZED))
    .build();
```

## Processing Stream Events

```java
Iterator<Message> messages = client.receiveMessages();
while (messages.hasNext()) {
    Message msg = messages.next();
    switch (msg) {
        case StreamEvent event -> {
            switch (event.eventType()) {
                case "content_block_delta" -> {
                    Map<String, Object> delta = (Map) event.event().get("delta");
                    String text = (String) delta.get("text");
                    if (text != null) {
                        System.out.print(text);  // Print as it arrives
                    }
                }
                
                case "content_block_start" -> 
                    System.out.println("\n[New block]");
                    
                case "message_stop" ->
                    System.out.println("\n[Complete]");
            }
        }
        
        case AssistantMessage assistant ->
            // Full message also received
            System.out.println("\nFull: " + assistant.getTextContent());
            
        default -> {}
    }
}
```

## Complete Example

```java
public class StreamingExample {
    public static void main(String[] args) {
        var options = ClaudeAgentOptions.builder()
            .includePartialMessages(true)
            .model("claude-sonnet-5-5")
            .build();

        try (var client = ClaudeSDK.createClient(options)) {
            client.connect();
            client.sendMessage("Explain quantum computing");

            StringBuilder current = new StringBuilder();

            Iterator<Message> messages = client.receiveMessages();
            while (messages.hasNext()) {
                Message msg = messages.next();
                switch (msg) {
                    case StreamEvent event -> {
                        if ("content_block_delta".equals(event.eventType())) {
                            Map<String, Object> delta = (Map) event.event().get("delta");
                            String text = (String) delta.get("text");
                            if (text != null) {
                                current.append(text);
                                System.out.print(text);
                                System.out.flush();
                            }
                        }
                    }
                    
                    case ResultMessage result -> {
                        System.out.println("\n\nComplete!");
                        System.out.println("Usage: " + result.usage());
                        return;  // Done
                    }
                    
                    default -> {}
                }
            }
        }
    }
}
```

## UI Integration

### Swing Example

```java
JTextArea textArea = new JTextArea();

Iterator<Message> messages = client.receiveMessages();
while (messages.hasNext()) {
    Message msg = messages.next();
    if (msg instanceof StreamEvent event &&
        "content_block_delta".equals(event.eventType())) {
        
        Map<String, Object> delta = (Map) event.event().get("delta");
        String text = (String) delta.get("text");
        
        if (text != null) {
            SwingUtilities.invokeLater(() ->
                textArea.append(text)
            );
        }
    }
}
```

### JavaFX Example

```java
TextArea textArea = new TextArea();

Iterator<Message> messages = client.receiveMessages();
while (messages.hasNext()) {
    Message msg = messages.next();
    if (msg instanceof StreamEvent event &&
        "content_block_delta".equals(event.eventType())) {
        
        Map<String, Object> delta = (Map) event.event().get("delta");
        String text = (String) delta.get("text");
        
        if (text != null) {
            Platform.runLater(() ->
                textArea.appendText(text)
            );
        }
    }
}
```

## See Also
- [Configuration Options](./feature-configuration-options.md#advanced-features) - includePartialMessages
- [Message Types](./feature-message-types.md#streamevent) - StreamEvent details
- [Streaming Events Example](../examples/src/main/java/examples/StreamingEvents.java)
- [Partial Messages Example](../examples/src/main/java/examples/IncludePartialMessagesExample.java) - partial messages with summarized adaptive thinking
