# Opciones de configuración

Guía completa para configurar el comportamiento del SDK de Claude con `ClaudeAgentOptions`.

> **Sobre esta traducción**: la documentación en inglés es la única autoritativa. Esta traducción puede estar desactualizada respecto al [original en inglés](../feature-configuration-options.md); si hay discrepancias, prevalece el inglés. Los bloques de código se mantienen idénticos al original y no se traducen.

## Contenido
- [Descripción general](#descripción-general)
- [Patrón builder](#patrón-builder)
- [Configuración de herramientas](#configuración-de-herramientas)
- [Prompt de sistema](#prompt-de-sistema)
- [Servidores MCP](#servidores-mcp)
- [Ajustes de permisos](#ajustes-de-permisos)
- [Gestión de sesiones](#gestión-de-sesiones)
- [Límites](#límites)
- [Configuración del modelo](#configuración-del-modelo)
- [Directorio de trabajo y CLI](#directorio-de-trabajo-y-cli)
- [Variables de entorno](#variables-de-entorno)
- [Callbacks](#callbacks)
- [Hooks](#hooks)
- [Funciones avanzadas](#funciones-avanzadas)
- [Ejemplos completos](#ejemplos-completos)

## Descripción general

`ClaudeAgentOptions` ofrece más de 30 opciones de configuración para controlar el comportamiento del SDK de Claude. Usa un patrón builder inmutable para una configuración con seguridad de tipos.

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .maxTurns(10)
    .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
    .build();
```

## Patrón builder

### Crear las opciones

```java
// Start with builder
ClaudeAgentOptions.Builder builder = ClaudeAgentOptions.builder();

// Configure
builder.model("claude-sonnet-5")
       .maxTurns(10);

// Build immutable instance
ClaudeAgentOptions options = builder.build();
```

### Opciones predeterminadas

```java
// Use defaults
ClaudeAgentOptions options = ClaudeAgentOptions.defaults();
```

### Modificar opciones existentes

```java
// Create from existing
ClaudeAgentOptions modified = options.toBuilder()
    .maxTurns(20)
    .model("claude-opus-4-6")
    .build();
```

## Configuración de herramientas

### tools()

Indica qué herramientas puede usar Claude.

```java
// Use all available tools (default)
.tools(null)

// Specify list of tool names
.tools(List.of("Read", "Write", "Bash"))

// Use preset
.tools(new ToolsPreset("code-editing"))
```

**Nombres de herramientas**:
- `Read` — leer archivos
- `Write` — escribir/crear archivos
- `Edit` — editar archivos existentes
- `Bash` — ejecutar comandos bash
- `Grep` — buscar en el contenido de archivos
- `Glob` — encontrar archivos por patrón
- `Task` — lanzar subagentes
- `WebFetch` — obtener contenido web
- `WebSearch` — buscar en la web
- Herramientas MCP: `mcp__<server>__<tool>`

### allowedTools()

Pone herramientas concretas en la lista de permitidas.

```java
.allowedTools(List.of(
    "Read",
    "Grep",
    "Glob",
    "mcp__calc__add"
))
```

### disallowedTools()

Pone herramientas concretas en la lista de bloqueadas.

```java
.disallowedTools(List.of(
    "Bash",      // Block shell access
    "Write",     // Block file writing
    "WebFetch"   // Block web access
))
```

**Prioridad**: `disallowedTools` tiene precedencia sobre `allowedTools`.

## Prompt de sistema

### systemPrompt()

Define un prompt de sistema personalizado para guiar el comportamiento de Claude.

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

| Forma | Se envía a la CLI como |
|------|--------------------|
| `String` | `--system-prompt=<text>` |
| `SystemPromptCustom` | `--system-prompt=<prompt>`, más `snapshot` en la petición `initialize` |
| `SystemPromptPreset` | `--append-system-prompt=<append>` cuando `append` está definido; `excludeDynamicSections` y `snapshot` en la petición `initialize` |
| `SystemPromptFile` | `--system-prompt-file=<path>` |
| sin definir (`null`) | `--system-prompt=` (sin prompt de sistema) |

Desde la 0.2.9 el prompt va unido a su bandera como un único argumento, de modo que un prompt que
empieza por `-` no puede leerse como una opción de la CLI (consulta [Capa de transporte →
Valores de opción como `--flag=value`](./feature-transport-layer.md#valores-de-opción-como---flagvalue-029)).
Un `SystemPromptCustom` con un `prompt` null, o un `SystemPromptFile` con un `path` null, hace fallar
`connect()` con `CLIConnectionException` indicando la bandera.

#### Snapshot

De forma predeterminada, Claude Code construye el prompt de sistema en la primera solicitud de una
sesión, lo registra y lo reutiliza en todas las solicitudes posteriores, incluso después de reanudar
la sesión. Por eso, un prompt personalizado modificado, o un texto `append` modificado sobre el preset,
no tiene efecto hasta que la sesión se compacta o se inicia una sesión nueva. Para reconstruir el
prompt en cada solicitud, por ejemplo mientras iteras sobre su redacción, establece `snapshot` en
`false`:

```java
.systemPrompt(SystemPromptCustom.of("You are a release bot.", false))
.systemPrompt(SystemPromptPreset.claudeCode("Be concise.").withSnapshot(false))
```

`snapshot` viaja en la petición de control `initialize` como `systemPromptSnapshot`. Se envía siempre
que esté definido, incluido `false`, y se omite cuando es `null`, de modo que se aplica el valor por
defecto de la CLI: `true`, salvo en modo bare (`--bare`), donde actúa como `false`. Solo lo llevan las
formas preset y personalizada. Requiere Claude Code CLI 2.1.257 o posterior; antes de la 2.1.265, una
sesión con un prompt `append` o personalizado solo lo registraba cuando `snapshot` era `true`.

## Servidores MCP

### mcpServers()

Configura servidores Model Context Protocol para herramientas personalizadas.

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

Un mapa se serializa como `{"mcpServers": {...}}` antes de llegar a `--mcp-config`; una ruta o una
cadena JSON se pasan sin tocar, así que una cadena JSON debe usar esa misma clave de nivel superior
`mcpServers`. Un mapa que no se puede serializar hace fallar `connect()` con `CLIConnectionException`
(desde la 0.2.6; antes el flag se descartaba con un aviso). Los campos sin definir de una
configuración de servidor se omiten del JSON en lugar de enviarse como `null`, así que
`new McpStdioServerConfig("node")` o `new McpHttpServerConfig(url)` se cargan como se espera.

## Ajustes de permisos

### permissionMode()

Controla cómo se gestionan los permisos de las herramientas.

```java
.permissionMode(PermissionMode.BYPASS_PERMISSIONS)
```

**Modos**:
- `DEFAULT` (el valor por defecto de la CLI) — comportamiento de permisos estándar
- `ACCEPT_EDITS` — acepta las ediciones de archivos automáticamente, pregunta en el resto
- `PLAN` — modo de planificación; no se ejecuta ninguna herramienta
- `BYPASS_PERMISSIONS` — omite por completo las comprobaciones de permisos
- `DONT_ASK` — no pregunta; deniega todo lo que no esté aprobado de antemano por reglas allow
- `AUTO` — un clasificador basado en un modelo aprueba o deniega cada llamada a herramienta

### permissionPromptToolName()

Indica la herramienta usada para las peticiones de permiso (avanzado, normalmente se establece de forma automática).

```java
.permissionPromptToolName("stdio")
```

## Gestión de sesiones

### continueConversation()

Continúa la conversación anterior.

```java
.continueConversation(true)  // Continue from last session
.continueConversation(false) // Start fresh (default)
```

Sin `sessionStore`, esto envía `--continue` y la CLI continúa la sesión local más reciente del
directorio de trabajo. Con un `sessionStore`, decide el store: el SDK elige la sesión del store
modificada más recientemente que no sea una sidechain y la reanuda. Cuando el store no tiene nada que
continuar (ninguna sesión, o solo sidechains), se inicia una sesión nueva. Desde la 0.2.9 nunca se
envía `--continue` con un store; antes la CLI lo seguía recibiendo y continuaba la transcripción local
más reciente del cwd, que podía pertenecer a otro store. Consulta [sessionStore()](#sessionstore).

### resume()

Reanuda una sesión concreta por su ID.

```java
.resume("session-12345")
```

### sessionId()

Indica un ID de sesión para la nueva sesión.

```java
.sessionId("my-custom-session-id")
```

### forkSession()

Bifurca la sesión reanudada en una sesión nueva (mantiene el contexto, ID nuevo).

```java
.resume("session-12345")
.forkSession(true)
```

### sessionStore()

Replica las transcripciones de la sesión en un almacén externo (S3, Postgres, Redis, backend propio). Al establecerlo, el SDK añade `--session-mirror` a la invocación de la CLI y reenvía cada línea de la transcripción a `store.appendAsync(...)`. Reanudar con `sessionStore` materializa el contenido del almacén en un `CLAUDE_CONFIG_DIR` temporal para que la CLI retome la conversación localmente. Consulta la [guía del Session Store](./feature-session-store.md) para la función completa.

```java
import in.vidyalai.claude.sdk.types.session.InMemorySessionStore;

InMemorySessionStore store = new InMemorySessionStore();

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .build();
```

**Comprobaciones de validación** (rechazadas con `IllegalArgumentException` antes de lanzar el subproceso):
- `continueConversation + sessionStore` requiere `store.implementsListSessions()` (salvo que también esté definido `resume`). Es el store, no la CLI, quien elige la sesión que se continúa; consulta [continueConversation()](#continueconversation).
- `sessionStore + enableFileCheckpointing` se rechaza: los checkpoints solo existen en disco local.

**Los resultados esperan al store; las llamadas de control no (desde la 0.2.7).** Cada `ResultMessage`, y todos los mensajes posteriores, se retienen hasta que el store haya anexado el turno, así que nunca ves un resultado que el store no tenga. Mientras tanto el lector sigue leyendo, de modo que una llamada de control como `interrupt()` se responde de inmediato y se atienden las peticiones `canUseTool` y de hooks del CLI. Por eso, un turno que empieza antes de que se entregue el resultado anterior (prompts de entrada en streaming enviados por adelantado, un turno de seguimiento de un agente en segundo plano) puede ejecutar su callback antes de que recibas su `tool_use`; enviar el siguiente prompt después de que `receiveResponse()` devuelva no se ve afectado. `close()` espera al vaciado final. Cada espera está acotada por el tiempo límite de vaciado del agrupador, 181 s por defecto. Consulta la [guía del Session Store](./feature-session-store.md#modo-de-volcado-batched-frente-a-eager).

### sessionStoreFlush()

Controla cuándo se vuelcan al `sessionStore` configurado las entradas replicadas de la transcripción. El valor predeterminado es `SessionStoreFlushMode.BATCHED` (un volcado por turno o al desbordarse el búfer). Usa `SessionStoreFlushMode.EAGER` para programar un volcado en segundo plano tras cada trama y conseguir una entrega casi en tiempo real: los añadidos siguen serializados en orden de encolado, pero un adaptador lento no bloquea el bucle de lectura entre resultados (el volcado previo a cada `ResultMessage` sigue esperándolo, en ambos modos). Se ignora si `sessionStore` no está definido.

```java
import in.vidyalai.claude.sdk.types.session.SessionStoreFlushMode;

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .sessionStoreFlush(SessionStoreFlushMode.EAGER)
    .build();
```

Consulta [Modo de volcado (batched frente a eager)](./feature-session-store.md#modo-de-volcado-batched-frente-a-eager) para ver las contrapartidas.

### loadTimeoutMs()

Tiempo límite por llamada a `store.loadAsync()` y `listSubkeysAsync()` durante la materialización de la reanudación, en milisegundos. El valor predeterminado es `60_000`. Si un adaptador no responde dentro de esa ventana, la consulta falla con un error claro en lugar de dejar colgado el iterador.

```java
.loadTimeoutMs(30_000)  // 30 seconds
```

## Límites

### maxTurns()

Número máximo de turnos de la conversación.

```java
.maxTurns(10)  // Limit to 10 turns
```

`0` cuenta como no definido: igual que el SDK de Python, el SDK omite `--max-turns` en ese caso, así
que se aplica el valor por defecto del CLI. Lo mismo ocurre con una cadena vacía en `model`,
`fallbackModel`, `permissionPromptToolName`, `resume`, `sessionId` y `settings`, y con un
`mcpServersJson` vacío: desde la 0.2.6 el flag se omite en lugar de enviarse vacío.

**Casos de uso**:
- Control del presupuesto
- Evitar conversaciones descontroladas
- Consultas rápidas: `.maxTurns(1)`

### maxBudgetUsd()

Coste máximo en dólares estadounidenses.

```java
.maxBudgetUsd(1.0)  // Limit to $1.00
```

Detiene la ejecución al superar el presupuesto.

### taskBudget()

Presupuesto de tarea en tokens, del lado de la API. Al establecerlo, el modelo conoce el presupuesto de tokens que le queda.

```java
.taskBudget(new TaskBudget(100000))  // 100K token budget
```

### maxBufferSize()

Bytes máximos para almacenar en búfer la salida estándar de la CLI.

```java
.maxBufferSize(10 * 1024 * 1024)  // 10MB
```

Predeterminado: 100MB. Auméntalo si la salida es grande.

### thinking()

**NUEVO**: controla el comportamiento del razonamiento extendido con una configuración detallada.

```java
// Adaptive thinking (32K token default)
.thinking(new ThinkingConfigAdaptive())

// Fixed token budget
.thinking(new ThinkingConfigEnabled(10000))

// Disable thinking
.thinking(new ThinkingConfigDisabled())
```

**Tipos**:
- `ThinkingConfigAdaptive` — razonamiento adaptativo, 32.000 tokens por defecto
- `ThinkingConfigEnabled(int budgetTokens)` — presupuesto fijo de tokens (cero o más; `0` se envía como `--max-thinking-tokens=0`)
- `ThinkingConfigDisabled` — sin tokens de razonamiento

**Nota**: esta opción tiene precedencia sobre el obsoleto `maxThinkingTokens()`.

Consulta [Configuración del razonamiento extendido](./feature-thinking-config.md) para la guía completa.

### effort()

Establece el nivel de profundidad/intensidad del razonamiento. Hay dos sobrecargas: puedes pasar
la cadena en bruto o el enum [`EffortLevel`](#enum-effortlevel), con seguridad de tipos.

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

**Valores válidos**: `"low"`, `"medium"`, `"high"`, `"xhigh"`, `"max"`

`"xhigh"` es específico de Opus 4.7 y cae a `"high"` en otros modelos.

Funciona junto con `thinking()` para controlar la profundidad del razonamiento.

Consulta [Configuración del razonamiento extendido](./feature-thinking-config.md) para ver ejemplos.

### Enum EffortLevel

Enum público en `in.vidyalai.claude.sdk.types.config.EffortLevel`, que refleja el alias de tipo
`EffortLevel` de Python. Se expone para que los wrappers de SDK derivados puedan referenciar el
tipo directamente.

| Constante | Valor en el protocolo | Descripción |
|----------|------------|-------------|
| `EffortLevel.LOW` | `"low"` | Razonamiento mínimo, respuestas más rápidas |
| `EffortLevel.MEDIUM` | `"medium"` | Razonamiento moderado |
| `EffortLevel.HIGH` | `"high"` | Razonamiento profundo (predeterminado) |
| `EffortLevel.XHIGH` | `"xhigh"` | Razonamiento extendido (solo Opus 4.7; cae a `HIGH`) |
| `EffortLevel.MAX` | `"max"` | Máximo esfuerzo |

Utilidades:
- `EffortLevel.getValue()` devuelve el valor en minúsculas usado en el protocolo (también es el serializador `@JsonValue`).
- `EffortLevel.fromValue(String)` convierte un valor del protocolo de vuelta en una constante del enum; lanza `IllegalArgumentException` con valores desconocidos.

```java
EffortLevel level = EffortLevel.fromValue("xhigh");
String wire = level.getValue(); // "xhigh"
```

### maxThinkingTokens()

**OBSOLETO**: usa `thinking()` en su lugar: adaptativo, habilitado con un presupuesto de tokens, o
deshabilitado.

Tokens máximos para los bloques de razonamiento. En los modelos más recientes este valor se trata como
encendido/apagado (0 = deshabilitado, cualquier otro valor = adaptativo).

```java
.maxThinkingTokens(10000)  // Deprecated - use thinking() instead
```

### maxMsgQSize()

Tamaño máximo de la cola de mensajes.

```java
.maxMsgQSize(1000)
```

Valor por defecto: 1000. Cuando la cola está llena, el lector espera hasta que tu código retire un
mensaje (contrapresión, como el envío con await del SDK de Python), así que un consumidor lento
ralentiza al CLI en lugar de perder salida. Antes de la 0.2.6, un mensaje que encontraba la cola
llena durante 5 segundos se descartaba. El final del flujo y cualquier error se entregan siempre,
incluso a un iterador creado más tarde. Aumenta el tamaño en escenarios de alto rendimiento.

Es un límite flexible (desde la 0.2.6). Mientras una petición de control enviada por el SDK
(`interrupt()`, `setModel()`, `getMcpStatus()`, ...) espera su respuesta, el lector sigue leyendo más
allá del límite, porque esa respuesta llega por el mismo stdout que los mensajes. Por eso, una
llamada de control hecha antes de que nadie vacíe la cola ya no agota su tiempo de espera detrás de
una cola llena. No se descarta nada y se mantiene el orden. Los mensajes retenidos por un
`sessionStore` lento cuentan para el límite y, mientras haya alguno retenido, el desbordamiento tiene
un tope estricto de cuatro veces `maxMsgQSize` (desde la 0.2.7): los mensajes retenidos no se pueden
vaciar, así que pasado ese tope el lector espera aunque haya una petición de control pendiente, y en
ese caso extremo la llamada de control puede agotar su tiempo de espera. Sin nada retenido no hay
tope. El valor debe ser al menos 1: `Builder.maxMsgQSize` rechaza uno menor con
`IllegalArgumentException`.

## Configuración del modelo

### model()

Establece el modelo de IA.

```java
.model("claude-sonnet-5")
```

**Modelos disponibles**:
- `claude-opus-4-6` — el más capaz, caro
- `claude-sonnet-4-5` — equilibrado (predeterminado)
- `claude-haiku-4-5` — rápido y económico

### fallbackModel()

Modelo alternativo si el principal no está disponible.

```java
.model("claude-opus-4-6")
.fallbackModel("claude-sonnet-4-5")
```

### betas()

Habilita funciones beta.

```java
.betas(List.of(
    SdkBeta.PROMPT_CACHING,
    SdkBeta.EXTENDED_THINKING
))
```

Consulta [Anthropic API Beta Headers](https://docs.anthropic.com/en/api/beta-headers).

## Directorio de trabajo y CLI

### cwd()

Establece el directorio de trabajo para las operaciones de archivos.

```java
.cwd(Path.of("/path/to/project"))
```

**Importante**: defínelo siempre en operaciones de archivos para que las rutas sean correctas.

### cliPath()

Ruta personalizada a la CLI de Claude Code.

```java
.cliPath(Path.of("/custom/path/to/claude"))
```

Predeterminado: busca la CLI. En POSIX eso es el `PATH` y después algunas ubicaciones de instalación
habituales. En Windows solo se encuentra un `claude.exe` nativo, y solo en las entradas absolutas del
`PATH` y después en `~/.local/bin/claude.exe`; consulta [Capa de transporte →
Descubrimiento del CLI en Windows](./feature-transport-layer.md#windows-orden-de-descubrimiento-del-cli-0121).

**Scripts envoltorio (cambio incompatible desde la 0.2.9):** los valores de las opciones llegan a la
CLI como un único argumento `--flag=value`, por ejemplo `--model=claude-sonnet-5`, donde antes eran
dos. Un envoltorio en `cliPath` que analice por sí mismo pares `--flag value` debe aceptar también
`--flag=value`; uno que reenvía `"$@"` sin cambios no necesita modificarse. Algunas banderas conservan
dos argumentos, entre ellas `--settings` y `--mcp-config`; consulta [Capa de transporte → Valores de
opción como `--flag=value`](./feature-transport-layer.md#valores-de-opción-como---flagvalue-029).

**Windows:** se rechaza una ruta `.bat`/`.cmd` (el shim `claude.cmd` de npm): el sistema operativo la ejecutaría a través de `cmd.exe`, que vuelve a analizar la línea de comandos. Apunta a un `claude.exe` o consulta `allowUnsafeWindowsBatchCli()` más abajo.

### allowUnsafeWindowsBatchCli()

Exime del rechazo de scripts batch en Windows a despliegues que no pueden migrar a un `claude.exe` nativo. Predeterminado: `false`.

```java
.cliPath(Path.of("C:\\Users\\Administrator\\AppData\\Roaming\\npm\\claude.cmd"))
.allowUnsafeWindowsBatchCli(true)
```

Esto **no** es un simple bypass: una exención a secas devolvería íntegro el agujero de reinterpretación de `cmd.exe`. Al habilitarlo, además:

1. **Exige `-Djdk.lang.Process.allowAmbiguousCommands=false`** en la JVM. Esa propiedad vale `true` por defecto y, en ese caso, el JDK solo entrecomilla los espacios al lanzar un batch; con `false` entrecomilla `" < > & | ^` y rechaza los argumentos que contengan comillas. `connect()` lanza `CLIConnectionException` si falta la bandera.
2. **Rechaza `& | < > ^ % ! "` y CR/LF en todos los argumentos de la CLI**, lanzando `IllegalArgumentException` con el nombre de la opción problemática. `%` y `!` no están en el conjunto de escape del JDK y entrecomillar no evita la expansión de `%VAR%`.
3. **Registra un `WARNING`** que nombra el riesgo aceptado.

La habilitación también permite que el descubrimiento de la CLI devuelva el shim `claude.cmd` de npm
(o un `claude.bat`) desde una entrada absoluta del `PATH` cuando no existe ningún `claude.exe`, de modo
que `cliPath()` puede quedar sin definir. Sin ella, el descubrimiento nunca devuelve un shim.

**Riesgo residual:** cmd.exe sigue expandiendo `%VAR%` desde el entorno. Úsalo solo donde la ruta de la CLI y todos los valores de los argumentos estén bajo control del administrador. Se ignora en POSIX. Consulta [Capa de transporte → habilitación del CLI en batch](./feature-transport-layer.md#windows-habilitación-del-cli-en-batch-0122).

### settings()

Ruta a un archivo JSON de ajustes adicional, o una cadena JSON en línea.

```java
.settings("/path/to/settings.json")
.settings("{\"permissions\": {\"allow\": [\"Read\"]}}")
```

Sin `sandbox()`, el valor se pasa tal cual a `--settings`. Si también se define `sandbox()`, ambos se
fusionan en una única cadena JSON: un valor que empieza por `{` y termina en `}` se analiza como JSON,
y cualquier otro se lee como ruta de archivo. Una ruta relativa se resuelve respecto a `cwd()` cuando
está definido, igual que la resuelve la CLI, y se elimina una marca de orden de bytes UTF-8. Después,
la opción sandbox se fusiona clave por clave en el bloque `sandbox` de los ajustes (desde la 0.2.9;
antes reemplazaba el bloque): consulta [Fusión con settings](#fusión-con-settings). Se cargan en la
capa de «flag settings» de la CLI, la de mayor prioridad entre los ajustes controlados por el usuario.

A diferencia de la mayoría de las opciones, `--settings` y su valor siguen siendo dos argumentos,
porque Claude Code 2.0.69 y anteriores ignoran `--settings=<value>`. Una ruta que empieza por `-` se
envía como `./<path>` (desde la 0.2.9), el mismo archivo, para que la CLI no pueda leerla como una
opción.

Con `sandbox()` definido y `settings` en null, se usa en su lugar una entrada `"settings"` de
`extraArgs`, que nunca se envía como una segunda bandera `--settings`, lo que reemplazaría el valor
fusionado (desde la 0.2.9). Consulta [extraArgs()](#extraargs).

Cuando los ajustes no se pueden fusionar, `connect()` falla con
`CLIConnectionException("Failed to load settings: ...")` en lugar de lanzar la CLI solo con los ajustes
del sandbox, lo que descartaría en silencio tus reglas de permisos y tus hooks. Eso incluye un archivo
inexistente o ilegible, un directorio, JSON no válido (en línea o en un archivo), JSON que no es un
objeto y contenido después del objeto. El mensaje indica la línea y la columna de un error de JSON,
pero nunca cita el texto de los ajustes, que puede contener secretos:

| Problema | Mensaje |
|---------|---------|
| JSON no válido, o contenido después del objeto | `Failed to load settings: not valid JSON (line L, column C)` |
| El archivo no se puede leer | `Failed to load settings: cannot read <path> (<exception class>)` |
| No se puede leer como archivo y contiene `{` (probablemente JSON en línea mal formado) | `Failed to load settings: not valid JSON and not a readable file (<exception class>)` |
| El archivo contiene JSON que no es un objeto | `Failed to load settings: <path> must contain a JSON object, got <type>` |

### addDirs()

Directorios adicionales que añadir al contexto.

```java
.addDirs(List.of(
    Path.of("/path/to/lib"),
    Path.of("/path/to/docs")
))
```

## Variables de entorno

### env()

Establece variables de entorno para el proceso de la CLI.

```java
.env(Map.of(
    "API_KEY", "secret-key",
    "DEBUG", "true",
    "NODE_ENV", "production"
))
```

El mapa se fusiona sobre el entorno del proceso padre: sus entradas sobrescriben los valores heredados.
`CLAUDECODE` se elimina del conjunto heredado, y `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP` se elimina
siempre, ya que si se hereda de una sesión del SDK externa nombra la aplicación de esa sesión. El
transporte también establece:

| Variable | Cuándo | Sobrescribible aquí |
|----------|------|------------------|
| `CLAUDE_CODE_ENTRYPOINT=sdk-java` | siempre | sí |
| `CLAUDE_AGENT_SDK_VERSION` | siempre | no |
| `CLAUDE_AGENT_SDK_CLIENT_APP` | `clientApp(...)` está definido (consulta [clientApp()](#clientapp)) | no: `clientApp()` prevalece |
| `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` | salvo que este mapa o el entorno heredado ya la nombren (con cualquier combinación de mayúsculas y minúsculas) | sí |
| `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true` | `enableFileCheckpointing(true)` | — |
| `PWD` | `cwd(...)` está definido | — |
| `TRACEPARENT` / `TRACESTATE` | hay un span de OpenTelemetry activo (consulta [Contexto de trazas](./feature-trace-context.md)) | sí |

Dos variables ajustan cuánto tiempo mantiene abierto el stdin una consulta de un solo uso para los hooks
y las llamadas MCP del SDK (consulta [Arquitectura → Ciclo de vida del stdin](./architecture.md#ciclo-de-vida-del-stdin-y-el-final-de-una-ejecución)):
`CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` acota la espera entre turnos (por defecto `600000`, `0` para no
poner límite), y `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1` activa los marcos `session_state_changed` de
la CLI.

### clientApp()

El identificador de tu aplicación o biblioteca, que se envía en las peticiones a la API.

```java
.clientApp("my-app/1.0.0")
```

Establece `CLAUDE_AGENT_SDK_CLIENT_APP` para el subproceso de la CLI. Prevalece sobre un valor de esa
variable en `env()` o en el entorno heredado. Pasa `""` para no enviar ningún identificador; `null` (el
valor por defecto) deja el entorno como está. El valor debe ser válido en una cabecera HTTP: un
carácter por encima de U+00FF detiene todas las peticiones.

A diferencia del SDK de Python, este SDK nunca deriva un identificador por defecto. Python solo lo
deriva para la CLI incluida en su wheel, y este SDK no incluye ninguna CLI.

### extraArgs()

Pasa banderas arbitrarias a la CLI.

```java
.extraArgs(Map.of(
    "replay-user-messages", "",   // flag with no value: --replay-user-messages
    "debug", "api"                // flag with a value: --debug api
))
```

Las claves son nombres de bandera **sin** el `--` inicial; el transporte lo añade. Un valor `null` o en
blanco emite una bandera sin valor. Un valor que empieza por `-` se envía con la forma `--flag=value`
para que no pueda interpretarse como una bandera aparte; cualquier otro valor se envía como dos tokens.
Eso difiere de las opciones propias del SDK, que desde la 0.2.9 se envían todas como `--flag=value`: un
argumento extra puede nombrar una bandera que la CLI declara sin valor, y la CLI rechaza
`--flag=value` en esos casos.

Con [`sandbox()`](#sandbox) definido, una entrada `"settings"` no se envía como bandera (desde la
0.2.9). Claude Code solo lee la última bandera `--settings`, así que antes reemplazaba los ajustes y el
sandbox fusionados. Cuando `settings()` es null, el valor de la entrada se fusiona con el sandbox en su
lugar; cuando `settings()` está definido, la entrada se ignora.

Desde la 0.2.6 el mapa puede contener valores `null` (la forma en que el SDK de Python escribe una
bandera sin valor), y las banderas se pasan en el orden de iteración del mapa. `Map.of` no admite
nulls ni tiene un orden definido, así que usa un `LinkedHashMap` cuando importe cualquiera de las dos
cosas:

```java
Map<String, String> flags = new LinkedHashMap<>();
flags.put("replay-user-messages", null);   // --replay-user-messages
flags.put("debug", "api");                  // --debug api, always after it
.extraArgs(flags)
```

## Callbacks

### canUseTool()

Callback de permisos personalizado para herramientas. Mutuamente excluyente con
`permissionPromptToolName`.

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

**Firma** (`ClaudeAgentOptions.CanUseTool`):
```java
CompletableFuture<PermissionResult> apply(String toolName, Map<String, Object> input,
        ToolPermissionContext context);
```

### askWhenAutoModeCannotCheck()

Consulta a `canUseTool` sobre las llamadas a herramientas que el modo automático no puede comprobar
(desde la 0.2.9).

```java
.permissionMode(PermissionMode.AUTO)
.canUseTool(askAPerson)
.askWhenAutoModeCannotCheck(true)
```

Cuando la comprobación de seguridad del modo automático no está disponible, por ejemplo detrás de un
gateway que la descarta, la CLI rechaza las llamadas que la necesitan. Con esta opción activada, las
envía en su lugar a `canUseTool`, con `ToolPermissionContext.autoModeUnchecked()` a `true`. Muestra
esa llamada a una persona: `decisionReason()` contiene la frase que mostrar y, como puede ser el motivo
propio de la herramienta para preguntar, indica también que nada comprobó la llamada. Una
autorización cubre solo esa llamada, así que la CLI descarta cualquier `updatedPermissions` devuelto
con ella. Consulta [Permisos → Llamadas del modo automático que no se pueden comprobar](./feature-permissions.md#llamadas-del-modo-automático-que-no-se-pueden-comprobar).

- Actívala solo si una persona responde a `canUseTool`: un callback que lo permite todo ejecutaría esas
  llamadas sin ninguna comprobación.
- Las llamadas siguen rechazadas cuando la comprobación falla o agota su tiempo, y bajo las reglas de
  denegación del modo automático.
- No tiene efecto sin `canUseTool`.
- Se envía en la petición de control `initialize` (sin bandera de la CLI), y solo cuando es `true`.
  Requiere Claude Code 2.1.339 o posterior; las versiones anteriores ignoran el campo y siguen
  rechazando las llamadas.

Equivale a `askWhenAutoModeCannotCheck` del SDK de TypeScript y a `ask_when_auto_mode_cannot_check`
del SDK de Python.

### stderrCallback()

Recibe la salida de error de la CLI. Se invoca una vez por línea de stderr conforme la CLI la
emite. El stderr solo se canaliza cuando este callback está definido. Sin él, la CLI hereda el stderr
de la JVM desde la 0.2.6, igual que en el SDK de Python, así que su salida aparece en el stderr de tu
proceso. (Antes se canalizaba y nunca se leía, lo que podía bloquear la CLI en cuanto había escrito
más de lo que cabe en el búfer de una tubería.)

Las líneas se delimitan igual que en el SDK de Python: se separan solo por `\n` (un `\r` suelto, como
el que usa una línea de progreso, se queda dentro de la línea), se eliminan los espacios finales y se
omiten las líneas en blanco. Una línea más larga que `maxBufferSize` se entrega en trozos, y una
última línea sin salto de línea se entrega igualmente.

**Aislamiento de excepciones:** si tu callback lanza, la excepción se captura, se registra en
`FINE` (`java.util.logging`) y la lectura de stderr continúa. Un callback con errores ya no
puede terminar en silencio el bucle de lectura y descartar todas las líneas de stderr
posteriores durante el resto de la sesión.

```java
.stderrCallback(line -> {
    System.err.println("CLI stderr: " + line);
})
```

## Hooks

### hooks()

Registra callbacks de hook para eventos del ciclo de vida.

```java
HookMatcher.HookCallback beforeRead = (input, context) -> {
    System.out.println("About to read file");
    return CompletableFuture.completedFuture(HookOutput.empty());
};

.hooks(Map.of(
    HookEvent.PRE_TOOL_USE, List.of(new HookMatcher("Read", List.of(beforeRead)))
))
```

Un callback recibe el `HookInput` tipado y un `HookContext`, y devuelve un
`CompletableFuture<HookOutput>`. Consulta [Hooks](./feature-hooks.md) para ver las
entradas, las salidas y las salidas específicas de cada hook.

Un matcher también puede definir un timeout y una política `onFailure`. Con `HookOnFailure.BLOCK`, un
callback que falla bloquea la acción en lugar de dejar que se ejecute:

```java
new HookMatcher("Bash", List.of(guard), null, HookOnFailure.BLOCK)
```

Consulta [Hooks → Política de fallo](./feature-hooks.md#política-de-fallo-onfailure).

**Eventos disponibles**:
- `PRE_TOOL_USE` — antes de ejecutar la herramienta
- `POST_TOOL_USE` — tras el éxito de la herramienta
- `POST_TOOL_USE_FAILURE` — tras el fallo de la herramienta
- `USER_PROMPT_SUBMIT` — el usuario envía un mensaje
- `STOP` — la sesión se detiene
- `SUBAGENT_START` — el subagente arranca
- `SUBAGENT_STOP` — el subagente se detiene
- `PRE_COMPACT` — antes de la compactación de mensajes
- `NOTIFICATION` — eventos de notificación
- `PERMISSION_REQUEST` — permiso solicitado

## Funciones avanzadas

### user()

**Obsoleto, y sin soporte en el SDK de Java.** El SDK de Python ejecuta el subproceso de la CLI como
este usuario del sistema operativo; el `ProcessBuilder` de Java no puede cambiar de usuario. Hasta la
0.2.5 la opción se aceptaba y se ignoraba en silencio, así que la CLI se ejecutaba con el usuario de
la JVM. Desde la 0.2.6, `connect()` (y `ClaudeSDK.query(...)`) falla con `CLIConnectionException`
cuando está definida. Elimínala de tus opciones. Para ejecutar la CLI como otro usuario, apunta
[`cliPath()`](#clipath) a un script envoltorio que cambie de usuario (por ejemplo, uno que ejecute
`sudo -u <user> claude "$@"`).

### includePartialMessages()

Habilita el streaming de mensajes parciales.

```java
.includePartialMessages(true)
```

Recibe mensajes `StreamEvent` con deltas conforme se genera el contenido, uno por cada evento del
stream de la API.

### verbatimPrompts()

Entrega todos los prompts a Claude tal como están escritos.

```java
.verbatimPrompts(true)
```

Claude Code normalmente expande un `@/absolute/path` en el texto del prompt al contenido de ese
archivo, fuera del directorio de trabajo y sin llamada a herramienta, y despacha un `/command` inicial
como comando slash. Eso encaja con texto que ha tecleado un usuario; no encaja con texto que tu
aplicación ha montado a partir de otras fuentes (turnos anteriores, resultados de herramientas,
contenido de terceros). Con esta opción activada, todos los mensajes de usuario que escribe el SDK se
marcan con `client_composed: true`, y Claude Code los entrega exactamente como se dieron. Eso abarca
los prompts de cadena y en streaming de `ClaudeSDK.query`, y `ClaudeSDKClient.connect(String)`,
`query(String)` y `query(Iterator)`.

- La marca se pone sobre una copia; tus mapas de mensajes nunca se modifican.
- Mientras la opción está activada, sobrescribe cualquier valor `client_composed` de un mensaje en
  streaming. Para controlarlo por turno, déjala desactivada y pon `"client_composed": true` en los
  mensajes en streaming concretos; el SDK lo transmite sin tocarlo.
- En las versiones actuales de Claude Code, un turno literal también se salta la fase de adjuntos del
  inicio del turno: las menciones MCP `@server:resource` no se expanden, y el prompt se envía sin el
  contexto que normalmente se adjunta con él (archivos `CLAUDE.md` anidados y de reglas, listados de
  skills y herramientas, otros recordatorios por turno). La mayor parte de ese contexto llega, en su
  lugar, después de la primera llamada a herramienta del turno.
- Requiere Claude Code 2.1.248 o posterior. Las versiones anteriores ignoran el campo, y el transporte
  registra un `WARNING` al conectar cuando detecta una.

Consulta `examples/VerbatimPromptsExample.java`.

### forwardSubagentText()

Reenvía los bloques de texto y de razonamiento de un subagente al flujo de mensajes.

```java
.forwardSubagentText(true)
```

Por defecto, al flujo del padre solo llegan los bloques `tool_use` / `tool_result` del
subagente, como objetos `AssistantMessage` / `UserMessage` cuyo `parentToolUseId` es el id del
bloque `tool_use` del Agent que lo creó: suficiente para indicar progreso, pero no para mostrar
lo que dijo el subagente. Con esta opción, sus bloques de texto y de razonamiento llegan de la
misma forma.

Se envía a la CLI en la petición de control `initialize` en lugar de como bandera, y solo
cuando está habilitado; las CLI antiguas lo ignoran. Consulta
[Agents → Observar la salida de un subagente](./feature-agents.md#observar-la-salida-de-un-subagente).

### waitForBackgroundAgents()

Hace que `ClaudeSDKClient.receiveResponse()` espere a los subagentes en segundo plano (desde la 0.2.9).

```java
.waitForBackgroundAgents(true)
```

Por defecto, `receiveResponse()` se detiene en el primer `ResultMessage`. Un subagente que Claude lanzó
en segundo plano puede seguir en ejecución en ese momento. Cuando termina, Claude ejecuta un turno
propio para tratar el resultado, y los mensajes de ese turno esperan a la siguiente lectura. Si la
aplicación llama a `disconnect()` mientras el subagente sigue en ejecución, el subagente se detiene y
su trabajo se pierde.

Con esta opción activada, `receiveResponse()` sigue entregando mensajes, incluidos los objetos
`ResultMessage` de esos turnos posteriores, hasta que Claude informa de que está inactivo. La respuesta
puede contener entonces varios objetos `ResultMessage` y puede terminar en otro mensaje.

- La espera termina antes si envías otro prompt después de que haya llegado la respuesta al tuyo.
- No tiene límite de tiempo mientras siga en ejecución un subagente o workflow en segundo plano cuyo
  inicio vio el SDK. Cualquier otra cosa que mantenga ocupado a Claude entre turnos termina la espera
  cuando transcurre `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` sin que empiece ningún turno nuevo:
  milisegundos, leídos de `env()` y, si no, del entorno del proceso; 10 minutos por defecto, `0` para
  ningún límite. Ese reloj se detiene mientras Claude espera a que tu callback `canUseTool` responda a
  una petición de permiso.
- No espera a un comando de shell en segundo plano (`Bash` con `run_in_background`): Claude Code no
  considera que uno de ellos lo mantenga ocupado.
- Necesita Claude Code 2.1.284 o posterior, y no tiene efecto si se establece
  `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` o `CLAUDE_CODE_SDK_READS_SESSION_STATE=0`; en ese caso
  `receiveResponse()` se detiene en el primer resultado, como antes.
- Para asociar los resultados con los prompts, cada prompt se envía con un `uuid` (se conserva un
  `uuid` de cadena no vacía que definas en un mensaje enviado por streaming).
- `ClaudeSDK.query()` la ignora. La opción se lee al iniciarse la sesión.

Equivale a `wait_for_background_agents` del SDK de Python. Consulta [Conversaciones
interactivas → Esperar a los subagentes en segundo plano](./feature-interactive-conversations.md#esperar-a-los-subagentes-en-segundo-plano).

### agents()

Define configuraciones de agentes personalizados.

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

Controla qué archivos de ajustes se cargan.

```java
.settingSources(List.of(
    SettingSource.USER,     // ~/.claude/
    SettingSource.PROJECT,  // .claude/ in project
    SettingSource.LOCAL     // .claude.local/
))
```

**Una lista vacía desactiva todas las fuentes.** Pasa `List.of()` para enviar `--setting-sources=` (vacío) a la CLI, lo que suprime todas las fuentes de ajustes del sistema de archivos. Cuando la opción se **omite por completo** (lo predeterminado), no se añade ninguna bandera `--setting-sources` y la CLI aplica sus propios valores por defecto, que cargan todas las fuentes.

Usa `List.of()` para aislar una sesión de los ajustes del sistema de archivos, por ejemplo cuando `cwd` puede no ser de confianza: los ajustes del proyecto pueden ejecutar hooks. Incluye `SettingSource.PROJECT` para cargar los archivos `CLAUDE.md`.

### skills() / skillsAll()

Lista de skills permitidas en el nivel principal de la sesión. El SDK inyecta automáticamente las entradas `Skill(name)` correspondientes en `allowedTools` y fija `settingSources` en user/project por defecto, de modo que la CLI descubra las skills instaladas sin configuración adicional. La lista también se propaga mediante la petición de control initialize, para que una CLI compatible pueda filtrar qué skills se cargan en el prompt de sistema (las CLI antiguas ignoran el campo).

```java
// Enable every discovered skill
.skillsAll()

// Enable only the listed skills
.skills(List.of("commit", "review"))

// Suppress every skill from the listing
.skills(List.of())
```

Tres modos:

| Llamada del builder | Inyección en `allowedTools` | Valor por defecto de `settingSources` | Campo en initialize |
|---|---|---|---|
| _omitido_ (null) | ninguna | ninguno | omitido |
| `.skillsAll()` | añade `Skill` sin especificador | `[user, project]` | omitido |
| `.skills(List.of("a", "b"))` | añade `Skill(a)`, `Skill(b)` | `[user, project]` | `["a", "b"]` |
| `.skills(List.of())` | ninguna | `[user, project]` | `[]` |

Detalles de comportamiento:
- **Inyección idempotente** — si `allowedTools` ya contiene `Skill` o `Skill(name)`, el SDK no lo duplica.
- **No muta** — aplicar los valores por defecto de skills construye una lista nueva; el `ClaudeAgentOptions` original nunca se modifica.
- **Un `settingSources` explícito gana** — si defines `.settingSources(...)` junto a `.skills(...)`, se conserva tu valor.
- **Los nombres se validan** (0.1.22) — cada nombre de la lista debe ser el `name` del SKILL.md de la skill / el nombre del directorio, o `plugin:skill`. Los delimitadores de regla (paréntesis, comas), los caracteres de control, los comodines (`"*"`, `"pdf:*"`), una `/` inicial y los espacios alrededor lanzan `IllegalArgumentException` en `connect()`. **Cambio incompatible:** `skills(List.of("*"))` y `skills(List.of("plugin:*"))` antes construían una regla con comodín y ahora lanzan excepción; usa `.skillsAll()`. Consulta [Skills → Validación de nombres](./feature-skills.md#validación-de-nombres-0122).
- **Es un filtro de contexto, no un sandbox** — las skills no listadas quedan ocultas en el listado del modelo y no pueden invocarse con la herramienta `Skill`, pero sus archivos siguen en disco; una sesión con `Read`/`Bash` aún puede acceder directamente a `.claude/skills/**`.

### sandbox()

Configura el sandbox en el que Claude Code ejecuta los comandos Bash.

Cuando está habilitado, los comandos Bash se ejecutan en un sandbox que limita lo que pueden leer,
escribir y alcanzar; los componentes `filesystem`, `network` y `credentials` fijan esos límites. Solo
se aplican a los comandos en el sandbox. Las herramientas propias de Claude Code, como `Read`, `Edit` y
`WebFetch`, siguen en su lugar las reglas de permisos, y las reglas `Read` y `Edit` también se añaden a
las listas del sistema de archivos del sandbox. Definir un sandbox también cambia cómo se pasa
`settings()`; consulta [Fusión con settings](#fusión-con-settings).

```java
// Minimal: just enable sandboxing.
.sandbox(new SandboxSettings(true))
```

Todos los componentes son opcionales: `null` los deja sin definir y se omiten del JSON. Con muchos
componentes, `SandboxSettings.builder()` y `SandboxNetworkConfig.builder()` (desde la 0.2.9) se leen
mejor que los constructores posicionales:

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

Los constructores posicionales anteriores a la 0.2.9 siguen funcionando y dejan en `null` los
componentes nuevos: el constructor de 7 argumentos de `SandboxSettings` (hasta
`enableWeakerNestedSandbox`) y los constructores de 9 argumentos (hasta `socksProxyPort`) y de 5
argumentos `(allowUnixSockets, allowAllUnixSockets, allowLocalBinding, httpProxyPort, socksProxyPort)`
de `SandboxNetworkConfig`. Todos los tipos de abajo están en `in.vidyalai.claude.sdk.types.config`, y
cada clave JSON es el nombre del componente.

#### SandboxSettings

| Componente | Tipo | Descripción |
|-----------|------|-------------|
| `enabled` | `Boolean` | Habilita el sandbox de Bash (solo macOS y Linux). Por defecto `false` |
| `autoAllowBashIfSandboxed` | `Boolean` | Aprueba automáticamente los comandos Bash cuando están en el sandbox. Por defecto `true` |
| `excludedCommands` | `List<String>` | Comandos que se ejecutan fuera del sandbox, p. ej. `git`, `docker` |
| `allowUnsandboxedCommands` | `Boolean` | Permite que los comandos eludan el sandbox mediante `dangerouslyDisableSandbox`. Con `false`, todos los comandos se ejecutan en el sandbox (o están en `excludedCommands`). Por defecto `true` |
| `network` | `SandboxNetworkConfig` | Acceso a la red de los comandos en el sandbox |
| `ignoreViolations` | `SandboxIgnoreViolations` | Infracciones que no se notifican (véase más abajo) |
| `enableWeakerNestedSandbox` | `Boolean` | Sandbox más débil para entornos Docker sin privilegios (solo Linux). Reduce la seguridad. Por defecto `false` |
| `failIfUnavailable` | `Boolean` | Termina con un error al arrancar cuando `enabled` es `true` pero el sandbox no puede iniciarse. Con `false`, los comandos se ejecutan fuera del sandbox con un aviso. Por defecto `false`. Desde la 0.2.9 |
| `filesystem` | `SandboxFilesystemConfig` | Acceso al sistema de archivos de los comandos en el sandbox. Desde la 0.2.9 |
| `credentials` | `SandboxCredentialsConfig` | Archivos de credenciales y variables de entorno que ocultar a los comandos en el sandbox. Desde la 0.2.9 |
| `enableWeakerNetworkIsolation` | `Boolean` | Solo macOS: permite el acceso al servicio `trustd`, que algunas herramientas necesitan para comprobar certificados TLS a través de un proxy propio. Reduce la seguridad. Por defecto `false`. Desde la 0.2.9 |
| `allowAppleEvents` | `Boolean` | Solo macOS: permite que los comandos en el sandbox envíen Apple Events, lo que les deja lanzar otras aplicaciones fuera del sandbox. Por defecto `false`. Desde la 0.2.9 |
| `ripgrep` | `SandboxRipgrepConfig` | Un comando ripgrep personalizado. Desde la 0.2.9 |

`ignoreViolations` recibe un `SandboxIgnoreViolations`: un mapa de un patrón
de comando (`"*"` para todos los comandos) a subcadenas del texto de la infracción. Una
infracción no se notifica cuando el texto del comando contiene el patrón y
el texto de la infracción contiene una de las cadenas. Ambas comprobaciones son coincidencias
simples de subcadena, no globs, y el ajuste cambia qué infracciones se
notifican, no lo que bloquea el sandbox. Se serializa como el mapa sin envoltorio:

```java
SandboxIgnoreViolations.forAllCommands(List.of("/etc/hosts"))   // {"*": ["/etc/hosts"]}

SandboxIgnoreViolations.of(Map.of(
    SandboxIgnoreViolations.ALL_COMMANDS, List.of("/etc/hosts"),
    "npm test", List.of("registry.npmjs.org")))
```

El constructor obsoleto `(file, network)` anterior a 0.2.4 coloca ambas listas
bajo `"*"`.

#### SandboxNetworkConfig

| Componente | Tipo | Descripción |
|-----------|------|-------------|
| `allowedDomains` | `List<String>` | Dominios que pueden alcanzar los procesos del sandbox |
| `deniedDomains` | `List<String>` | Dominios siempre bloqueados, aunque coincidan con `allowedDomains` |
| `allowManagedDomainsOnly` | `Boolean` | Cuando vale `true` en los ajustes gestionados, solo se respetan los `allowedDomains` de esos ajustes |
| `allowUnixSockets` | `List<String>` | Rutas de sockets Unix accesibles en el sandbox (p. ej. agentes SSH) |
| `allowAllUnixSockets` | `Boolean` | Permite todos los sockets Unix (menos seguro) |
| `allowLocalBinding` | `Boolean` | Permite enlazar puertos de localhost (solo macOS) |
| `allowMachLookup` | `List<String>` | Solo macOS: nombres de servicios XPC/Mach permitidos; admite un comodín final |
| `httpProxyPort` | `Integer` | Puerto del proxy HTTP, si usas tu propio proxy |
| `socksProxyPort` | `Integer` | Puerto del proxy SOCKS5, si usas tu propio proxy |
| `strictAllowlist` | `Boolean` | Con `true`, los hosts que no están en `allowedDomains` se deniegan en lugar de preguntar. Solo se aplica a los comandos en el sandbox. Desde la 0.2.9 |
| `tlsTerminate` | `SandboxTlsTerminateConfig` | Experimental. Permite que el proxy del sandbox vea los cuerpos de las peticiones HTTPS, usando el certificado y la clave de CA indicados. Desde la 0.2.9 |

`SandboxTlsTerminateConfig(caCertPath, caKeyPath)` contiene las rutas al certificado de CA y a su clave
privada. `new SandboxTlsTerminateConfig()` omite ambas, de modo que el sandbox genera un certificado
para la sesión.

#### SandboxFilesystemConfig (desde la 0.2.9)

| Componente | Tipo | Descripción |
|-----------|------|-------------|
| `allowWrite` | `List<String>` | Rutas adicionales en las que pueden escribir los comandos en el sandbox. Se combina con las rutas de las reglas allow de `Edit` |
| `denyWrite` | `List<String>` | Rutas en las que los comandos en el sandbox no pueden escribir. Se combina con las rutas de las reglas deny de `Edit` |
| `denyRead` | `List<String>` | Rutas que los comandos en el sandbox no pueden leer. Se combina con las rutas de las reglas deny de `Read` |
| `allowRead` | `List<String>` | Rutas dentro de `denyRead` que se pueden volver a leer |
| `allowManagedReadPathsOnly` | `Boolean` | Cuando vale `true` en los ajustes gestionados, solo se usan las rutas `allowRead` de esos ajustes |
| `disabled` | `Boolean` | Solo macOS y Linux: desactiva el aislamiento del sistema de archivos y mantiene el de red. Esto también descarta `denyRead`, las entradas deny de `credentials.files` y las entradas mask que Claude Code deniega porque no puede enmascararlas. Por defecto `false` |

`SandboxFilesystemConfig.denyingRead(paths)` crea uno que solo define `denyRead`.

#### SandboxCredentialsConfig (desde la 0.2.9)

| Componente | Tipo | Descripción |
|-----------|------|-------------|
| `files` | `List<SandboxCredentialFileEntry>` | Archivos o directorios de credenciales que proteger |
| `envVars` | `List<SandboxCredentialEnvVarEntry>` | Variables de entorno que proteger |
| `allowPlaintextInject` | `Boolean` | Permite enviar el valor real por HTTP sin cifrar. Por defecto `false` |
| `awsPairs` | `List<SandboxAwsPair>` | Variables enmascaradas que forman una credencial de AWS, para nombres de variable distintos de los estándar de AWS |
| `sigv4` | `SandboxSigv4Config` | Cómo tratar las peticiones de AWS que el proxy no puede volver a firmar |

`SandboxCredentialsConfig.ofFiles(files)` y `ofEnvVars(envVars)` crean uno que solo define esa lista.

Una entrada de credencial se protege en uno de dos `SandboxCredentialMode`: `DENY` (`"deny"`) bloquea
la lectura del archivo, o elimina la variable; `MASK` (`"mask"`) muestra a los comandos en el sandbox
un marcador que el proxy sustituye por el valor real a la salida. En macOS y Windows, mask funciona
como deny para los archivos.

`SandboxCredentialFileEntry` (`path` y `mode` son obligatorios; el constructor `(path, mode)` solo
define esos dos):

| Componente | Tipo | Descripción |
|-----------|------|-------------|
| `path` | `String` | Ruta al archivo o directorio. Obligatorio |
| `mode` | `SandboxCredentialMode` | `DENY` o `MASK`. Obligatorio |
| `extract` | `String` | Expresión regular cuyo primer grupo marca cada valor que enmascarar, en lugar de enmascarar el archivo entero. Solo mask |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | Cuando nada coincide: `WARN` (por defecto) deja el archivo legible tal cual, `DENY` bloquea su lectura, `ERROR` se detiene al configurar el sandbox. Solo mask |
| `decode` | `SandboxCredentialDecode` | `JWT` para enmascarar JSON Web Tokens. Solo mask |
| `maskClaims` | `List<String>` | Claims del token que enmascarar en lugar del token entero. Requiere `decode`. Solo mask |
| `maskDuplicates` | `Boolean` | Enmascara también las copias de cada valor encontradas en otras partes del archivo. Solo mask |
| `injectHosts` | `List<String>` | Hosts a los que se envía el valor real. Solo mask |

`SandboxCredentialEnvVarEntry` (`name` y `mode` son obligatorios; el constructor `(name, mode)` solo
define esos dos):

| Componente | Tipo | Descripción |
|-----------|------|-------------|
| `name` | `String` | Nombre de la variable. Obligatorio |
| `mode` | `SandboxCredentialMode` | `DENY` elimina la variable; `MASK` muestra un marcador. Obligatorio |
| `extract` | `String` | Expresión regular cuyo primer grupo marca cada valor que enmascarar, en lugar de enmascarar el valor entero. Solo mask |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | Cuando nada coincide: `WARN` (por defecto) deja la variable sin enmascarar, `DENY` la elimina, `ERROR` se detiene al configurar el sandbox. Con `decode` solo se acepta `WARN`. Solo mask |
| `decode` | `SandboxCredentialDecode` | `JWT` para enmascarar un JSON Web Token. No se puede combinar con `extract`. Solo mask |
| `maskClaims` | `List<String>` | Claims del token que enmascarar en lugar del token entero. Requiere `decode`. Solo mask |
| `injectHosts` | `List<String>` | Hosts a los que se envía el valor real. Solo mask |

`SandboxAwsPair(accessKeyIdVar, secretAccessKeyVar, sessionTokenVar)` nombra las variables
enmascaradas que contienen el ID de la clave de acceso y la clave de acceso secreta (ambas
obligatorias) y, opcionalmente, el token de sesión; el constructor de dos argumentos omite el token de
sesión.

`SandboxSigv4Config(streaming, presigned, sigv4a)` fija cómo trata el proxy una petición de AWS que no
puede volver a firmar, por tipo: subidas en streaming con firmas por fragmento, URL prefirmadas y
firmas asimétricas SigV4A. Cada uno es un `SandboxSigv4Handling`: `DENY` (`"deny"`, el valor por
defecto) rechaza la petición y `PASSTHROUGH` (`"passthrough"`) la reenvía sin volver a firmarla.

```java
SandboxCredentialsConfig credentials = new SandboxCredentialsConfig(
    List.of(new SandboxCredentialFileEntry("~/.aws/credentials", SandboxCredentialMode.DENY)),
    List.of(new SandboxCredentialEnvVarEntry("GITHUB_TOKEN", SandboxCredentialMode.MASK)),
    /* allowPlaintextInject */ null,
    List.of(new SandboxAwsPair("MY_AWS_KEY_ID", "MY_AWS_SECRET")),
    new SandboxSigv4Config(SandboxSigv4Handling.PASSTHROUGH, null, null));
```

#### SandboxRipgrepConfig (desde la 0.2.9)

`SandboxRipgrepConfig(command, args)`: el ejecutable de ripgrep que se ejecuta (obligatorio) y los
argumentos que se le pasan. `new SandboxRipgrepConfig(command)` no pasa ninguno.

#### Enums

El `getValue()` de cada enum devuelve el valor en el protocolo (también es el serializador JSON), y
`fromValue(String)` analiza uno y lanza `IllegalArgumentException` ante un valor desconocido.

| Enum | Constantes (valor en el protocolo) |
|------|------------------------|
| `SandboxCredentialMode` | `DENY` (`"deny"`), `MASK` (`"mask"`) |
| `SandboxExtractNoMatch` | `WARN` (`"warn"`), `DENY` (`"deny"`), `ERROR` (`"error"`) |
| `SandboxCredentialDecode` | `JWT` (`"jwt"`) |
| `SandboxSigv4Handling` | `DENY` (`"deny"`), `PASSTHROUGH` (`"passthrough"`) |

Un componente obligatorio que es `null` (`path`, `name` o `mode` de una entrada de credencial,
cualquiera de las dos variables de un `SandboxAwsPair`, el `command` de un `SandboxRipgrepConfig`)
lanza `NullPointerException` indicando su nombre al construir el record.

#### Fusión con settings

El sandbox llega a la CLI dentro del JSON de `--settings`, como su clave `sandbox`. Cuando
[`settings()`](#settings) también tiene un bloque `sandbox`, la opción se fusiona sobre él clave por
clave (desde la 0.2.9; antes la opción reemplazaba el bloque entero, de modo que las claves que solo
definía `settings`, como `filesystem.denyRead` o `credentials`, se descartaban en silencio):

1. La opción se convierte en JSON omitiendo todos los `null`, de modo que un componente que dejas en
   `null` nunca sobrescribe `settings`.
2. Una clave que define la opción reemplaza el valor de `settings`; una clave que omite conserva el
   valor de `settings`. Los objetos anidados (`network`, `filesystem`, `credentials`,
   `ignoreViolations`, ...) se fusionan del mismo modo, clave por clave.
3. En cambio, dos objetos anidados se reemplazan enteros: `ripgrep` y `network.tlsTerminate`. Cada uno
   describe un comando o un par de certificado y clave, así que mezclar mitades de dos sitios
   emparejaría el comando o el certificado de un lado con los argumentos o la clave del otro.
4. Cinco listas se combinan en lugar de reemplazarse: `filesystem.denyRead`, `filesystem.denyWrite`,
   `network.deniedDomains`, `credentials.files` y `credentials.envVars`. Primero van las entradas de
   `settings` y después las de la opción, sin cadenas repetidas (los objetos de credencial se conservan
   todos). Cualquier otra lista que define la opción, como `network.allowedDomains`,
   `excludedCommands` o la lista de una entrada de `ignoreViolations`, reemplaza la de `settings`,
   porque combinarla permitiría, eximiría u ocultaría más de lo que eligió la opción.
5. Dos valores de `settings` se descartan cuando anularían la opción:
   - `filesystem.disabled: true`, cuando la opción define `filesystem` o alguna entrada de
     `credentials.files` pero no `filesystem.disabled`. De lo contrario, Claude Code desactivaría el
     aislamiento del sistema de archivos y sus denegaciones.
   - `network.httpProxyPort` y `network.socksProxyPort`, cada uno cuando la opción define
     `network.allowedDomains` (aunque sea una lista vacía), un `network.deniedDomains` no vacío o
     `network.strictAllowlist(true)`, pero no ese puerto. De lo contrario, el tráfico hacia el proxy
     propio de los ajustes se saltaría esas listas.

Un valor `sandbox` en `settings` que no es un objeto JSON cuenta como vacío. Las demás claves de
`settings` (`permissions`, `hooks`, ...) pasan sin cambios.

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

Con `sandbox` definido y `settings` en null, una entrada `"settings"` de `extraArgs` aporta los ajustes
con los que fusionar (un valor en blanco cuenta como ninguno), y nunca se envía como una segunda
bandera `--settings`, lo que antes reemplazaba el valor fusionado. Cuando `settings` está definido,
esa entrada se ignora.

### plugins()

Carga plugins de Claude Code desde directorios locales.

```java
.plugins(List.of(
    ClaudeAgentOptions.SdkPluginConfig.local("/path/to/my-plugin")
))
```

Cada plugin `local` se convierte en `--plugin-dir=<path>`; una ruta null hace que `connect()` lance `CLIConnectionException` (desde la 0.2.9). Cualquier otro `type` hace que `connect()` lance `IllegalArgumentException` (desde la 0.2.6; antes se omitía). Consulta [Sistema de plugins](./feature-plugin-system.md).

### outputFormat()

Formato de salida estructurada (estilo Messages API).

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

El esquema se envía como `--json-schema=<json>`. Uno que no se puede serializar hace fallar `connect()` con
`CLIConnectionException` en lugar de descartarse.

### enableFileCheckpointing()

Habilita los checkpoints de archivos para poder revertir.

```java
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))  // so UserMessage carries a uuid
```

Establece `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true` en el proceso de la CLI y permite usar
`ClaudeSDKClient.rewindFiles(userMessageId)`. Reproducir los mensajes de usuario es lo que te da el
`uuid` al que volver. No se puede combinar con `sessionStore()`.

## Ejemplos completos

### Ejemplo 1: análisis de código de solo lectura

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

### Ejemplo 2: desarrollo interactivo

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

### Ejemplo 3: procesamiento por lotes con presupuesto ajustado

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

### Ejemplo 4: herramientas personalizadas con hooks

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

### Ejemplo 5: reanudar sesiones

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

### Ejemplo 6: streaming con callback de permisos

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

## Buenas prácticas

### 1. Define siempre el directorio de trabajo en operaciones de archivos

```java
// ✅ Good
.cwd(Path.of("/project/root"))

// ❌ Bad: Undefined behavior
// No cwd set, files relative to CLI process directory
```

### 2. Usa modelos adecuados

```java
// ✅ Good: Match model to task
.model("claude-haiku-4-5")  // Simple tasks
.model("claude-sonnet-5") // Balanced
.model("claude-opus-4-6")   // Complex reasoning

// ❌ Bad: Always using most expensive
.model("claude-opus-4-6")  // For everything!
```

### 3. Establece límites de presupuesto

```java
// ✅ Good: Protect against unexpected costs
.maxBudgetUsd(1.0)
.maxTurns(10)

// ❌ Bad: No limits
// Could get expensive!
```

### 4. Configura las herramientas de forma adecuada

```java
// ✅ Good: Explicit tool control
.allowedTools(List.of("Read", "Grep"))
.disallowedTools(List.of("Bash"))

// ❌ Bad: All tools allowed by default
// Potential security risk
```

### 5. Usa prompts de sistema

```java
// ✅ Good: Guide behavior
.systemPrompt("You are a code reviewer. Focus on security.")

// ❌ Bad: No guidance
// Claude may not understand context
```

### 6. Habilita los checkpoints en operaciones de archivos

```java
// ✅ Good: Enable for safety
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))

// Allows rewinding if mistakes: pass the uuid of a replayed UserMessage
client.rewindFiles(userMessageUuid);
```

### 7. Trata los datos sensibles con cuidado

```java
// ✅ Good: Don't pass secrets in env
.env(Map.of("CONFIG_PATH", "/path/to/config"))

// ❌ Bad: Secrets in environment
.env(Map.of("API_KEY", "secret-123"))  // Logged!
```

## Véase también

- [Consultas simples](./feature-simple-queries.md) — usar opciones en las consultas
- [Conversaciones interactivas](./feature-interactive-conversations.md) — usar opciones con el cliente
- [Servidores MCP](./feature-mcp-servers.md) — configurar servidores MCP
- [Hooks](./feature-hooks.md) — configuración de hooks
- [Permisos](./feature-permissions.md) — el sistema de permisos
