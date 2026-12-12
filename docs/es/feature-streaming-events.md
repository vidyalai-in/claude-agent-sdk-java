# Eventos de streaming

Actualizaciones parciales de mensaje en tiempo real durante las respuestas de Claude.

> **Sobre esta traducción**: la documentación en inglés es la única autoritativa. Esta traducción puede estar desactualizada respecto al [original en inglés](../feature-streaming-events.md); si hay discrepancias, prevalece el inglés. Los bloques de código se mantienen idénticos al original y no se han traducido.

## Visión general

Los eventos de stream entregan actualizaciones incrementales mientras Claude genera las
respuestas, lo que permite refrescar la interfaz en tiempo real e indicar el progreso.

## Habilitar el streaming

```java
var options = ClaudeAgentOptions.builder()
    .includePartialMessages(true)
    .build();
```

## El tipo StreamEvent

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

## Tipos de evento

### Eventos de contenido
- `"content_block_start"`: comienza un nuevo bloque de contenido
- `"content_block_delta"`: actualización incremental del contenido
- `"content_block_stop"`: bloque de contenido completado

### Eventos de mensaje
- `"message_start"`: comienza la generación del mensaje
- `"message_delta"`: actualización de los metadatos del mensaje
- `"message_stop"`: generación del mensaje completada

### Razonamiento en streaming

El razonamiento llega como eventos `content_block_delta` cuyo `delta` es de tipo `thinking_delta`. Desde el CLI 2.1.287, el texto del razonamiento se omite salvo que lo pidas: los eventos `thinking_delta` siguen llegando, pero con el texto vacío. Pide razonamiento resumido mediante la opción `thinking`. Los modelos actuales razonan de forma adaptativa, y un presupuesto fijo (`ThinkingConfigEnabled`) puede no producir ningún razonamiento, así que `IncludePartialMessagesExample` usa razonamiento adaptativo (desde la 0.2.9) y deja que el modelo decida si razona:

```java
var options = ClaudeAgentOptions.builder()
    .includePartialMessages(true)
    .model("claude-sonnet-5-5")
    .thinking(new ThinkingConfigAdaptive(ThinkingDisplay.SUMMARIZED))
    .build();
```

## Procesar eventos de stream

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

## Ejemplo completo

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

## Integración con la interfaz

### Ejemplo con Swing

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

### Ejemplo con JavaFX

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

## Véase también
- [Opciones de configuración](./feature-configuration-options.md#funciones-avanzadas): includePartialMessages
- [Tipos de mensaje](./feature-message-types.md#streamevent): detalles de StreamEvent
- [Ejemplo de eventos de streaming](../../examples/src/main/java/examples/StreamingEvents.java)
- [Ejemplo de mensajes parciales](../../examples/src/main/java/examples/IncludePartialMessagesExample.java): mensajes parciales con razonamiento adaptativo resumido
