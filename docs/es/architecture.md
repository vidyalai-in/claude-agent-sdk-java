# Visión general de la arquitectura

Este documento ofrece un panorama completo de la arquitectura, los patrones de diseño y la estructura
interna del Claude Agent SDK for Java.

> **Sobre esta traducción**: la documentación en inglés es la única autoritativa. Esta traducción puede estar desactualizada respecto al [original en inglés](../architecture.md); si hay discrepancias, prevalece el inglés. Los bloques de código y los diagramas se mantienen idénticos al original y no se han traducido.

## Índice
- [Arquitectura de alto nivel](#arquitectura-de-alto-nivel)
- [Componentes principales](#componentes-principales)
- [Patrones de diseño](#patrones-de-diseño)
- [Flujo de datos](#flujo-de-datos)
- [Modelo de concurrencia](#modelo-de-concurrencia)
- [Sistema de tipos](#sistema-de-tipos)
- [Dependencias](#dependencias)

## Arquitectura de alto nivel

El SDK sigue una arquitectura por capas con una separación clara de responsabilidades:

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

## Componentes principales

### 1. Capa de API pública

#### ClaudeSDK (fachada)
- **Propósito**: fachada estática para consultas sencillas y sin estado
- **Caso de uso**: preguntas puntuales, procesamiento por lotes, operaciones de «dispara y olvida»
- **Métodos clave**:
  - `query(String prompt)`: consulta sencilla con los valores por defecto
  - `query(String prompt, ClaudeAgentOptions options)`: consulta con opciones propias
  - `query(Iterator<Map> stream, ClaudeAgentOptions options)`: consulta por streaming
  - `queryForText()` / `queryForResult()`: métodos de conveniencia
  - `createClient()`: método de fábrica de ClaudeSDKClient
  - `createSdkMcpServer()`: fábrica de servidores MCP

**Patrón de diseño**: Facade + Factory

#### ClaudeSDKClient
- **Propósito**: client interactivo y con estado para conversaciones de varios turnos
- **Caso de uso**: interfaces de chat, interacciones tipo REPL, sesiones de larga duración
- **Métodos clave**:
  - `connect()`: establece la conexión
  - `sendMessage()` / `query()`: envía mensajes
  - `receiveMessages()` / `receiveResponse()`: recibe mensajes. Con `waitForBackgroundAgents(true)` (desde la 0.2.9), `receiveResponse()` devuelve un `UntilIdleIterator` que lee más allá de un `ResultMessage` hasta que el CLI informa `idle` (consulta [Leer hasta la inactividad](#leer-hasta-la-inactividad-waitforbackgroundagents))
  - Métodos de control: `interrupt()`, `setModel()`, `setPermissionMode()`, etc.
  - `disconnect()` / `close()` desde dentro de un bucle de recepción terminan ese bucle sin error
- **Seguridad entre hilos**: parcialmente segura, con garantías documentadas. `connect()`, `disconnect()` y `close()` se serializan con un único cerrojo de ciclo de vida (desde la 0.2.6); un `close()` que llega durante `connect()` hace que la conexión lo libere todo y lance `IllegalStateException`
- **Gestión de recursos**: implementa AutoCloseable para una limpieza correcta

**Patrón de diseño**: Builder + gestión de recursos (try-with-resources)

### 2. Capa de configuración

#### ClaudeAgentOptions
- **Propósito**: objeto de configuración inmutable que usa el patrón builder
- **Características**:
  - Más de 30 opciones de configuración
  - API con seguridad de tipos gracias a enums e interfaces selladas
  - Builder fluido, con `toBuilder()` para modificar
- **Áreas principales de configuración**:
  - Herramientas: `tools()`, `allowedTools()`, `disallowedTools()`
  - Permisos: `permissionMode()`, `canUseTool()`
  - Sesiones: `continueConversation()`, `resume()`, `forkSession()`, `sessionStore()`, `loadTimeoutMs()`
  - Límites: `maxTurns()`, `maxBudgetUsd()`, `maxThinkingTokens()`
  - Modelo: `model()`, `fallbackModel()`, `betas()`
  - Entorno: `cwd()`, `env()`, `cliPath()`
  - Hooks: `hooks()`
  - MCP: `mcpServers()`
  - Agentes: `agents()` (se envían en la petición initialize por stdin, sin límite de tamaño)
  - Prompt de sistema: `systemPrompt()`: cadena, `SystemPromptPreset`, `SystemPromptCustom` o `SystemPromptFile`
  - Avanzado: `sandbox()` (fusionado clave por clave en el bloque `sandbox` de `settings` desde la 0.2.9), `outputFormat()`, `enableFileCheckpointing()`, `forwardSubagentText()`, `verbatimPrompts()`, `askWhenAutoModeCannotCheck()`, `waitForBackgroundAgents()`

**Patrón de diseño**: Builder + objeto inmutable

### 3. Capa de protocolo y control

#### QueryHandler
- **Propósito**: gestiona el protocolo de control bidireccional sobre el Transport
- **Responsabilidades**:
  - Enrutado de peticiones y respuestas de control
  - Callbacks de hook
  - Callbacks de permisos de herramientas
  - Streaming de mensajes
  - Handshake de inicialización (incluye hooks, definiciones de agente, `excludeDynamicSections`, `systemPromptSnapshot`, la lista de skills permitidas, `forwardSubagentText` y, desde la 0.2.9, `askWhenAutoModeCannotCheck`, que solo se envía cuando es true)
  - **Marcado de prompts**: con `verbatimPrompts`, todos los mensajes de usuario que escribe `streamInput()` reciben `client_composed: true` (`stampUserMessage`, que copia en lugar de mutar); `ClaudeSDKClient` marca sus propias escrituras del mismo modo
  - **Seguimiento de prompts** (desde la 0.2.9, solo con `readUntilIdle`, es decir, `waitForBackgroundAgents`): `trackPrompt()` da a cada mensaje de usuario un `uuid` (conserva, sobre una copia, uno de cadena no vacía que haya fijado quien llama) y lo registra como sin responder hasta que un resultado lo responde; consulta [Leer hasta la inactividad](#leer-hasta-la-inactividad-waitforbackgroundagents)
  - **Seguimiento del final de la ejecución**: decide cuándo puede cerrarse el stdin a partir de los marcos `session_state_changed` del CLI, el libro de tareas en vuelo y un límite entre turnos, y descarta los marcos de estado `sdk_host_only` que pidió el SDK, salvo que `readUntilIdle` los conserve para `receiveResponse()` (consulta [Ciclo de vida del stdin](#ciclo-de-vida-del-stdin-y-el-final-de-una-ejecución))
  - **Respuestas de permiso**: pasa `autoModeUnchecked` al contexto de `canUseTool` (true solo ante un `true` JSON en la petición, leído por `StrictBooleanDeserializer`) y, desde la 0.2.9, envía un `PermissionResultDeny` cuyo mensaje es null, vacío o solo espacios como `"Permission to use <tool> has been denied."`, porque el CLI puede poner el mensaje en un resultado de herramienta de error y la API rechaza uno vacío
  - Gestión del ciclo de vida de los servidores MCP
  - **Sustitución por un error accionable**: sigue la carga útil del resultado de error más reciente
    mientras lee el flujo; cuando una `ProcessException` viene después de un resultado con
    `is_error=true`, se sustituye por una `ResultException` que lleva esa carga útil y el mensaje
    `"Claude Code returned an error result: <text>"` (construido a partir del array `errors` del
    resultado, luego del texto `result`, luego de un `subtype` distinto de `success`, y por último del
    estado de error de la API) en lugar del genérico `"Command failed with exit code N"`. Se reinicia
    ante cualquier tráfico que no sea un resultado ni `session_state_changed`. El objeto de excepción
    viaja en el marco sintético `{"type":"error"}`, así que el iterador del consumidor lo relanza con
    su tipo y su carga útil intactos.
- **Seguridad entre hilos**: totalmente segura, con operaciones atómicas y sincronización
- **Características clave**:
  - Protocolo de control asíncrono con CompletableFuture
  - Generación y seguimiento de IDs de petición
  - Cola de mensajes acotada (`maxMsgQSize`, 1000 por defecto) con **contrapresión**: cuando está
    llena, el lector espera al consumidor en lugar de descartar el mensaje, igual que el envío con
    await del SDK de Python. Antes de la 0.2.6, un mensaje que esperaba 5 segundos se descartaba. El
    final del flujo y cualquier error se registran como estado terminal, así que una cola llena puede
    retrasarlos pero nunca perderlos, y un iterador creado después los sigue viendo
  - El límite es **flexible**: mientras una petición de control saliente espera su
    `control_response`, el lector sigue leyendo más allá del límite, ya que la respuesta llega por el
    mismo stdout. Por eso, una llamada de control hecha desde un hilo que no está consumiendo mensajes
    no puede agotar su tiempo de espera detrás de una cola llena. La cola sigue siendo un único FIFO,
    así que el orden no cambia. Los avisos `MirrorErrorMessage` también se encolan por encima del
    límite
  - **Interrupciones**: un consumidor interrumpido mientras espera en `hasNext()` recibe una
    `ClaudeSDKException` causada por la `InterruptedException`, con el indicador restablecido, y no un
    final normal del flujo. `close()` borra el indicador mientras dura y lo vuelve a activar al
    terminar, así que quien llama estando interrumpido sigue cerrando de forma ordenada
  - **Cerrar desde un callback**: un `close()` llamado desde un callback `canUseTool`, de hook o MCP
    del SDK cancela la petición que atiende ese callback (nunca se responde), pero ni interrumpe ni
    espera al hilo que cierra
  - Hilo lector en segundo plano (virtual en Java 21+)
  - Ejecutor de control para los callbacks asíncronos
  - **Tiempos de espera**: una petición de control *saliente* (del SDK al CLI, como `interrupt`,
    `setModel` o `setPermissionMode`) conserva su plazo de 60 segundos; `initialize` tiene el suyo
    propio, fijado por `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT`. Las peticiones *entrantes* (`canUseTool`,
    callbacks de hook, llamadas MCP del SDK) no tienen plazo en el lado del SDK desde la 0.2.6, igual
    que en el SDK de Python; terminan cuando responde el callback, ante un `control_cancel_request` o
    con `close()`. El CLI aplica el `timeout` propio de cada matcher de hook
  - **Respuestas de control tolerantes**: se ignora una `control_response` sin un `request_id`
    conocido, cualquier `subtype` distinto de `"error"` cuenta como éxito y un cuerpo de éxito que no
    es un objeto se lee como vacío, de modo que un marco mal formado ya no puede matar al lector
  - **Esperas del espejo de transcripciones**: el vaciado previo a cada `result`, al final del flujo y
    al cerrar se espera sin límite externo (antes de la 0.2.6 se cortaba a los 5 s), así que el store
    ya tiene el turno cuando el consumidor ve su resultado, y cualquier `MirrorErrorMessage` del turno
    llega antes de su `ResultMessage`. Desde la 0.2.7, el lector no espera al vaciado previo al
    resultado: el resultado y los mensajes que le siguen se retienen en segmentos ordenados, cada uno
    liberado cuando termina su vaciado, mientras los marcos de control siguen fluyendo. Los errores del
    espejo se enrutan por número de drenaje (`MirrorErrorSink`) al segmento cuyo resultado preceden.
    Los mensajes retenidos cuentan para el límite flexible de la cola y, mientras haya alguno retenido,
    el lector se detiene en un tope estricto de cuatro veces `maxMsgQSize` aunque haya una petición de
    control pendiente (sin nada retenido no hay tope, ya que el consumidor puede vaciar la cola). El
    final del flujo se publica solo después de todos los segmentos retenidos y del vaciado final. El
    propio agrupador acota cada vaciado; consulta [TranscriptMirrorBatcher](#transcriptmirrorbatcher-interno)

**Patrón de diseño**: petición/respuesta asíncrona + Observer (para los hooks)

#### MessageParser
- **Propósito**: analizar los mensajes JSON del CLI y convertirlos en objetos Message tipados
- **Características**:
  - Análisis JSON basado en Jackson
  - Soporte de todos los tipos de mensaje (user, assistant, system, result, stream_event)
  - Análisis de bloques de contenido (text, thinking, tool_use, tool_result)
  - Manejo de errores y validación
  - Campos opcionales tolerantes (desde la 0.2.6): un `null` explícito o un campo opcional de tipo
    incorrecto, o un `type` que no es una cadena, ya no hacen fallar el marco. Los valores recibidos
    que los campos tipados no pueden contener siguen siendo legibles
    (`UserMessage.toolUseResultRaw()`, `AssistantMessage.errorRaw()`,
    `TaskNotificationMessage.statusValue()`)

**Patrón de diseño**: Parser + Factory

### 4. Capa de transporte

#### Interfaz Transport
- **Propósito**: capa de E/S abstracta para comunicarse con Claude Code
- **Implementación por defecto**: SubprocessCLITransport
- **Implementaciones propias**: permiten conexiones remotas a Claude Code
- **Métodos clave**:
  - `connect()`: establece la conexión
  - `write(String data)`: envía datos
  - `readMessages()`: recibe mensajes como iterador
  - `endInput()`: cierra el flujo de entrada
  - `isReady()`: comprueba el estado de la conexión
  - `close()`: libera recursos

**Patrón de diseño**: Strategy + Template Method

#### SubprocessCLITransport
- **Propósito**: transporte por defecto que usa un subproceso para el CLI de Claude Code
- **Características**:
  - Gestiona el ciclo de vida del subproceso del CLI
  - Comunicación por stdin/stdout
  - Lectura con búfer y límites configurables
  - Delimitación NDJSON del stdout solo por `\n`: una línea completa que empieza por `{` pero no es
    exactamente un objeto JSON lanza `CLIJSONDecodeException`; las demás líneas que no son JSON se
    omiten (consulta [Capa de transporte → Delimitación de líneas](./feature-transport-layer.md#delimitación-de-líneas-y-contrapresión-026))
  - El stderr solo se canaliza cuando hay un `stderrCallback`; si no, lo hereda la JVM. Las líneas
    canalizadas se delimitan igual que en el SDK de Python, con aislamiento de excepciones por línea
    (un callback de usuario que lanza no mata el bucle de lectura)
  - Fallos al lanzar el proceso: solo un ejecutable ausente es `CLINotFoundException`; cualquier otro
    fallo es `CLIConnectionException` con la causa encadenada
  - `close()` acotado: 5 s para el cerrojo de escritura, 5 s para que el CLI salga tras el EOF de
    stdin, SIGTERM y luego 5 s, SIGKILL y luego 5 s. Una interrupción no acorta ningún paso: quien
    llama estando interrumpido sigue enviando el EOF de stdin y espera todo el periodo de gracia, y el
    indicador se vuelve a activar al terminar. Desde la 0.2.9, un CLI que sigue vivo pasado el
    periodo de gracia recibe un único `WARNING` antes del SIGTERM (`stoppedRunningCliWarning`): indica
    el pid y el periodo de gracia, dice que se perdió trabajo sin terminar, como una respuesta, un
    subagente o un comando de shell en segundo plano, y recomienda leer `ClaudeSDK.query()` hasta el
    final o usar `waitForBackgroundAgents(true)`. El recurso al SIGKILL se registra con nivel `FINE`
  - **Forma de los argumentos** (desde la 0.2.9): cada valor de opción sale como un único argumento
    `--flag=value` (`flagWithValue`), de modo que un valor que empieza por guiones (un prompt de
    sistema, un nombre de modelo, un directorio) nunca se lee como un flag por sí mismo; solo los
    valores fijos `stream-json` siguen separados. Las excepciones son de dos argumentos a propósito:
    `--settings` (Claude Code 2.0.69 y anteriores ignoran `--settings=<value>`; un valor que empieza
    por `-` solo puede ser una ruta y recibe un prefijo `./`), el JSON de `--mcp-config` construido a
    partir de un mapa de servidores, y un `mcpServers` de tipo `String`/`Path` o un valor de
    `extraArgs` que no empieza por `-` (`flagAndValue`; `extraArgs` puede nombrar un flag declarado sin
    valor, y el CLI rechaza `--flag=value` en esos casos). Un valor null para un flag que lo necesita
    (`SystemPromptCustom.prompt`, `SystemPromptFile.path`, la ruta de un plugin) lanza
    `CLIConnectionException` indicando el flag
  - **Fusión del sandbox** (desde la 0.2.9): con `sandbox` definido, la opción se fusiona clave por
    clave sobre el bloque `sandbox` de `settings` (`mergeSandboxSettings`) en lugar de reemplazarlo.
    Los objetos anidados se fusionan, salvo `ripgrep` y `network.tlsTerminate`, que se reemplazan
    enteros; `filesystem.denyRead`, `filesystem.denyWrite`, `network.deniedDomains`,
    `credentials.files` y `credentials.envVars` se combinan (primero las entradas de settings, sin
    cadenas repetidas); cualquier otra clave que define la opción prevalece. `filesystem.disabled: true`
    y los puertos de proxy de `settings` se descartan cuando anularían la opción. La entrada
    `"settings"` de `extraArgs` sustituye a un `settings` null y entonces nunca se envía como un segundo
    flag `--settings`
  - `--continue` solo se envía sin `sessionStore` (desde la 0.2.9): con uno, una sesión que el store
    tiene ya se reescribió a `--resume` en [SessionResume](#sessionresume-interno), y un store sin nada
    que continuar inicia una sesión nueva en lugar de que el CLI continúe una transcripción local que el
    store nunca vio
  - Limpieza automática del proceso
  - **Shutdown hook de la JVM**: un `ConcurrentHashMap.newKeySet()` estático registra cada `Process`
    creado; un `Runtime.addShutdownHook` registrado al inicializar la clase llama a `destroy()` en cada
    hijo vivo, para que no se filtren subprocesos `claude` sueltos cuando la JVM padre sale antes de
    `close()`. Refleja el manejador `atexit` del SDK de Python.
- **Detalles de implementación**:
  - Usa ProcessBuilder para gestionar el subproceso
  - Hilo dedicado para leer el stdout (virtual en Java 21+)
  - BufferedReader con análisis por líneas
  - Jackson para serializar/deserializar JSON

**Patrón de diseño**: gestión de subprocesos + E/S con búfer

### 5. Soporte de MCP (Model Context Protocol)

#### SdkMcpServer
- **Propósito**: servidor MCP in-process para herramientas propias
- **Ventajas frente a servidores externos**:
  - Sin sobrecarga de IPC (mismo proceso)
  - Despliegue más sencillo
  - Depuración más fácil
  - Acceso directo al estado de la aplicación
- **Características**:
  - Registro y ejecución de herramientas
  - Generación automática de esquemas a partir de anotaciones @Tool
  - Ejecución asíncrona basada en CompletableFuture
  - Información del servidor y negociación de versión en el `initialize` entre `2025-11-25` /
    `2025-06-18` / `2024-11-05`
  - Esquemas tipados de los parámetros de `@Tool` (`ToolSchemas`): una única correspondencia por tipo
    Java determina tanto el esquema publicado como la conversión del argumento, así que un esquema
    nunca admite argumentos que el método no pueda recibir
  - Una sesión por conexión (`openSession()`): las herramientas y los esquemas se comparten, mientras
    que las llamadas en curso, su cancelación y `close()` son propios de cada client
  - Mensajes del protocolo MCP (`initialize`, `ping`, `tools/list`, `tools/call`)
  - Validación de argumentos contra el `inputSchema` de cada herramienta, compilado una vez al
    construir el servidor
  - Cancelación: `notifications/cancelled` resuelve la llamada pendiente y avisa al handler
- **Clasificación de mensajes**: un `method` con `id` es una petición y se responde; un `method` sin
  `id` es una notificación y *nunca* se responde, como exige JSON-RPC: en su lugar se confirma la
  petición de control que la envuelve. Un mensaje sin `method` es una respuesta, o basura, y se ignora:
  este servidor no envía peticiones al CLI, así que nada que llegue por esa vía le corresponde
  emparejar.
- **Clasificación de fallos**: todo con lo que un `tools/call` se puede topar es un *error de ejecución
  de herramienta*, es decir, un resultado con `isError: true`, incluidos una herramienta desconocida,
  un argumento que no cumple el esquema y un handler que lanzó. Un error de JSON-RPC se reserva para lo
  que un *modelo* nunca provoca y nunca ve: un método no implementado (`-32601`), unos `params` mal
  formados (`-32602`) y una llamada que el CLI canceló (`-32800`). Un resultado con `isError` llega al
  modelo como salida de herramienta que puede leer y corregir; un error de JSON-RPC dice que la
  petición no se pudo procesar en absoluto.
- **Validación que falla cerrando**: cada `inputSchema` se comprueba, al construir, contra la
  meta-schema de su propio dialecto, y una herramienta cuyo esquema no pase se registra y se vuelve no
  invocable. De lo contrario, el validador aceptaría un esquema mal formado y validaría mal contra él
  —`{"type": "bogus"}` no encaja con nada, `"properties": "a string"` se ignora—, de modo que un
  handler se ejecutaría con argumentos que nadie comprobó, o toda llamada fallaría citando lo que no
  es.

#### McpMessageHandler
- **Propósito**: es la costura que `McpSdkServerConfig` guarda en realidad, para que una aplicación
  pueda servir MCP por su cuenta —recursos, prompts, completions, o un adaptador sobre una biblioteca
  MCP de terceros— en lugar de usar `SdkMcpServer`.
- **Contrato**: `handleMessage` devuelve la respuesta JSON-RPC de una petición y `null` para todo lo
  que no espera respuesta. `close()` significa «la conexión que te usaba se va», no «apágate»: un
  handler puede servir a más de un cliente, así que debe ser idempotente y seguir siendo utilizable.
- **Sesiones por client**: cada client llama a `openSession()` una vez por servidor al arrancar,
  enruta los mensajes de ese servidor al handler devuelto y cierra ese handler al terminar. La
  implementación por defecto devuelve `this`; `SdkMcpServer` devuelve una sesión nueva, de modo que
  varios clients concurrentes que comparten un servidor no pueden chocar en los ids JSON-RPC,
  cancelar las llamadas de los demás ni hacer fallar las llamadas de los demás al cerrar.

#### ToolCallContext
- **Propósito**: permite que una herramienta en ejecución vea que su llamada se canceló.
- **Por qué debe existir**: `CompletableFuture.cancel(true)` no interrumpe una tarea en curso: completa
  el future y deja el trabajo andando. Sin una señal explícita, cancelar detendría la *espera* pero no
  el *trabajo*, y una herramienta con efectos secundarios seguiría aplicándolos después de que el CLI
  se diera por vencido.

#### SdkMcpTool
- **Propósito**: envoltorio de definición y ejecución de herramientas
- **Formas de creación**:
  - `SdkMcpTool.create()`: creación por código
  - Anotación `@Tool`: creación declarativa
- **Características**:
  - Parámetro de tipo genérico para la entrada
  - Ejecución asíncrona basada en CompletableFuture
  - JSON Schema para validar la entrada
  - Extracción automática de parámetros

**Patrón de diseño**: Command + Factory + procesamiento de anotaciones

### 6. Subsistema SessionStore

#### SessionStore (protocolo del adaptador)
- **Propósito**: replicar las transcripciones de sesión a almacenamiento externo (S3, Postgres, Redis,
  back-ends propios) para que las sesiones perduren más allá del disco local y se puedan reanudar entre
  hosts.
- **Métodos obligatorios**: `append(SessionKey, List<SessionStoreEntry>)`, `load(SessionKey)`.
- **Métodos opcionales** (con sondas de capacidad `implements*()`): `listSessions`,
  `listSessionSummaries`, `delete`, `listSubkeys`.
- **API síncrona + asíncrona**: cada método tiene una variante `*Async` (`CompletableFuture`). Los
  adaptadores con clientes no bloqueantes nativos (AWS SDK v2 async, R2DBC, Lettuce reactive)
  sobrescriben los `*Async` directamente para evitar un salto de hilo. El ejecutor por defecto se
  configura con `SessionStoreExecutor` (un hilo por tarea; virtual en Java 21+, hilos de plataforma
  daemon en el resto).

**Patrón de diseño**: Adapter + negociación de capacidades + API doble (síncrona/asíncrona)

#### TranscriptMirrorBatcher (interno)
- **Propósito**: almacenar los marcos `transcript_mirror` que el CLI emite por stdout y volcarlos a
  `store.appendAsync(...)`.
- **Comportamientos clave**:
  - Umbrales de volcado inmediato: `MAX_PENDING_ENTRIES=500`, `MAX_PENDING_BYTES=1 MiB`.
  - Volcado explícito antes de cada mensaje `result` y al final del flujo o al cerrar.
  - Agrupa marcos por `filePath`, de modo que cada archivo único reciba una llamada `append` por
    volcado.
  - Reintentos acotados: `MIRROR_APPEND_MAX_ATTEMPTS=3` intentos con espera `[200ms, 800ms]`. Los
    tiempos de espera no se reintentan (la llamada en vuelo todavía puede llegar).
  - Vaciados estrictamente FIFO: cada vaciado se encadena detrás de todos los anteriores, así que los
    vaciados eager y los explícitos anexan en el orden en que se encolaron.
  - Finalización acotada: `flush()` y `close()` siempre terminan dentro de `flushTimeoutMs()` (tiempo
    de espera del anexado × intentos + esperas, 181 000 ms por defecto); pasado ese plazo, el future
    se completa igualmente y el vaciado continúa en segundo plano.
  - Los marcos cuya ruta cae fuera del `projectsDir` configurado se descartan con un aviso.
  - Los fallos aparecen como `MirrorErrorMessage` en el flujo del consumidor: nunca bloquean la
    conversación.

**Patrón de diseño**: búfer productor-consumidor + reintento con espera exponencial

#### SessionResume (interno)
- **Propósito**: materializar una sesión almacenada en un `CLAUDE_CONFIG_DIR` temporal para que el
  subproceso del CLI pueda reanudar desde el disco local.
- **Flujo**:
  1. Carga las entradas con `store.loadAsync()` (o elige la sesión no lateral modificada más
     recientemente en el caso de `continueConversation`). Cuando el store no tiene nada que reanudar
     ni continuar, no se materializa nada; desde la 0.2.9 el transporte omite entonces `--continue`,
     de modo que `continueConversation` inicia una sesión nueva.
  2. Escribe el JSONL en un directorio temporal dispuesto como `~/.claude/`.
  3. Copia `.credentials.json` (con `refreshToken` eliminado para impedir el consumo de tokens desde el
     directorio temporal) y `.claude.json`. En macOS, cuando no está definido ningún
     `CLAUDE_CONFIG_DIR`, `ANTHROPIC_API_KEY` ni `CLAUDE_CODE_OAUTH_TOKEN`, el inicio de sesión se lee
     del Llavero de macOS en su lugar (`security find-generic-password`), igual que en el SDK de
     Python. Esta copia es a lo que recurren los CLI anteriores a `CLAUDE_SECURESTORAGE_CONFIG_DIR`.
  4. Materializa las transcripciones de subagente y los adjuntos `.meta.json` cuando el store
     implementa `listSubkeys`.
  5. Lanza el CLI con `CLAUDE_CONFIG_DIR=<temp dir>` (`applyMaterializedOptions`, que también fija
     `resume` y limpia `continueConversation`). Desde la 0.2.9 también establece
     `CLAUDE_SECURESTORAGE_CONFIG_DIR`, para que el CLI busque su inicio de sesión en el almacén de
     credenciales del sistema operativo bajo el directorio de configuración de quien llama y no bajo el
     temporal. Precedencia: un `CLAUDE_SECURESTORAGE_CONFIG_DIR` en `options.env` se deja tal cual; si
     no, se usa un `CLAUDE_CONFIG_DIR` de `options.env` (`""` si su valor es null); si no, se deja pasar
     un `CLAUDE_SECURESTORAGE_CONFIG_DIR` heredado; si no, se usa el `CLAUDE_CONFIG_DIR` heredado, o
     `""` (la entrada por defecto) cuando no está definido. Una variable en `options.env` prevalece
     sobre una heredada, así que un valor heredado no puede seleccionar el inicio de sesión de otra
     cuenta.
  6. Limpia al desconectar, con reintentos ante bloqueos transitorios del antivirus o el indexador de
     Windows.

**Patrón de diseño**: vista materializada + limpieza con reintentos

#### SessionStoreValidation (interno)
- **Propósito**: comprobaciones previas de las opciones antes de crear el subproceso. Rechaza las
  combinaciones no válidas con `IllegalArgumentException`:
  - `continueConversation + sessionStore` requiere `store.implementsListSessions()`.
  - `sessionStore + enableFileCheckpointing` se rechaza (los checkpoints son solo locales).

**Patrón de diseño**: validación que falla pronto

#### SessionStoreConformance (auxiliar público de pruebas)
- **Ubicación**: `in.vidyalai.claude.sdk.testing.SessionStoreConformance`
- **Propósito**: conjunto de pruebas de comportamiento con 14 contratos, independiente del framework,
  para adaptadores `SessionStore`. Usa `AssertionError` a secas, así que funciona con cualquier
  framework de pruebas (JUnit, TestNG, Spock, un `main` normal).

**Patrón de diseño**: pruebas de contrato

## Patrones de diseño

### 1. Interfaces selladas (coincidencia de patrones)
Se usan ampliamente para un manejo de mensajes con seguridad de tipos:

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

**Ventajas**:
- Coincidencia de patrones exhaustiva en tiempo de compilación
- No hace falta un caso default
- Seguridad de tipos garantizada
- Jerarquía de tipos clara

### 2. Patrón builder
Se usa en los objetos de configuración:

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

**Ventajas**:
- Configuración legible
- Parámetros opcionales
- Objetos inmutables
- API encadenable

### 3. Patrón fachada
ClaudeSDK ofrece una interfaz simplificada:

```java
// Simple facade
List<Message> messages = ClaudeSDK.query("Hello");

// Hides complexity of:
// - Transport creation
// - QueryHandler setup
// - Message parsing
// - Resource cleanup
```

**Ventajas**:
- API sencilla para los casos comunes
- Oculta la complejidad interna
- Un único punto de entrada

### 4. Hilos virtuales (concurrencia)
Aprovecha Project Loom para lograr concurrencia ligera allí donde el runtime la ofrece.

El SDK compila contra Java 17, donde `Thread.ofVirtual()` no existe, así que todos los hilos y
ejecutores se crean a través de `internal.Threads`. Este resuelve por reflexión, una sola vez, los
puntos de entrada de Java 21 en method handles `static final`, y recae en hilos de plataforma daemon
con nombre cuando no están:

```java
// Background reader thread
Thread reader = Threads.start("ClaudeSDK-Reader-", () -> readLoop());

// Executor for control protocol
ExecutorService executor = Threads.newSingleThreadExecutor("ClaudeSDK-Reader-");
```

Los nombres de los hilos son idénticos en ambas rutas, así que los volcados de hilos se leen igual sea
cual sea el runtime. Pon `-Dclaude.sdk.virtualThreads=false` para forzar la ruta de plataforma en
cualquier JDK.

**Ventajas en Java 21+**:
- Hilos ligeros (miles son posibles)
- E/S bloqueante sin agotar el pool de hilos
- Código asíncrono más sencillo
- Mejor aprovechamiento de recursos

**En Java 17-20**: el mismo código corre sobre hilos de plataforma daemon. Los ejecutores siguen siendo
*sin límite* en vez de convertirse en pools fijos: el ejecutor de control de `QueryHandler` deja
aparcado un hilo durante toda la llamada a una herramienta MCP del SDK, y la cancelación que la termina
llega como una tarea aparte, así que un pool acotado entraría en interbloqueo. El coste es un hilo del
sistema operativo por petición de control en vuelo, en lugar de uno virtual.

### 5. CompletableFuture (operaciones asíncronas)
Se usa en los callbacks asíncronos y en el protocolo de control:

```java
// Permission callback
CompletableFuture<PermissionResult> future =
    canUseTool.apply(toolName, input, context);

// Control protocol request/response
CompletableFuture<ControlResponse> response =
    sendControlRequest(request);
```

**Ventajas**:
- Operaciones no bloqueantes
- Cadenas asíncronas componibles
- Manejo de errores
- Soporte de tiempos de espera

## Flujo de datos

### Flujo de ejecución de una consulta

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

### Flujo del client interactivo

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

### Flujo de invocación de hooks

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

### Manejo de fallos en las peticiones de control

Cada `control_request` entrante se atiende en su propio hilo, enviado con
`ExecutorService.submit(...)`, cuyo `Future` no lee nadie. Así que un `Throwable` que se escapara del
handler desaparecía sin dejar rastro y, como el CLI se bloquea hasta recibir la `control_response`
correspondiente, la ejecución se quedaba colgada sin diagnóstico por ninguno de los dos lados.

Por eso `handleControlRequest` captura `Throwable`, no `Exception`. Cualquier fallo se registra (en
`WARNING` si es una excepción corriente, `SEVERE` si es un `Error`) y se responde con una respuesta de
control de error, de modo que el CLI nunca se quede esperando; un `Error` genuino se vuelve a lanzar en
lugar de tragarse. Una petición que llega sin un `request_id` recuperable solo se puede registrar, ya
que no hay a quién responder.

Esto no es teórico. Una clase antigua compilada por el IDE que llevaba un `Error` de «unresolved
compilation problem» hacía que toda petición de control MCP del SDK se colgara en silencio hasta que se
amplió esta captura.

### Peticiones de control canceladas

El CLI puede abandonar una petición de control que envió, por ejemplo cuando se interrumpe un turno,
enviando `control_cancel_request` con el mismo `request_id`. `QueryHandler` guarda cada handler que
envía en un mapa indexado por `request_id`; el handler elimina su propia entrada al terminar, así que
una cancelación que llega tarde, o que nombra un id desconocido, no hace nada. Ante una cancelación:

1. cancela el `CompletableFuture` que devolvió el callback del usuario (hook, `canUseTool` o la
   respuesta del servidor MCP del SDK), para que el código compuesto sobre él pueda detenerse. En una
   llamada a una herramienta MCP del SDK, `SdkMcpServer` reacciona cancelando el `ToolCallContext` de
   la llamada, igual que con `notifications/cancelled`;
2. interrumpe el hilo del handler, lo que también alcanza a un callback que bloquea su propio hilo; y
3. no escribe ninguna `control_response`: el CLI ya no la está esperando.

Una petición termina exactamente de una forma, respondida o cancelada, y lo decide una única
operación compare-and-set. Un handler que pierde la carrera descarta su respuesta, y una cancelación
que la pierde no hace nada, así que una cancelación nunca interrumpe una respuesta a medio escribir en
el stdin. Esto coincide con el SDK de Python, que cancela la tarea del handler y omite la respuesta.

`close()` hace lo mismo, de una vez, con todas las peticiones entrantes que siguen respondiéndose, sin
responder a ninguna. Antes de la 0.2.6 primero las esperaba hasta 5 segundos.

### Ciclo de vida del stdin y el final de una ejecución

> **El `controlExecutor` debe seguir siendo un hilo por tarea.** Una llamada a una herramienta MCP del
> SDK aparca su hilo de control hasta que la herramienta responde, y el `notifications/cancelled` que
> la termina llega como una petición de control *aparte*. Bajo cualquier pool acotado, esa cancelación
> se pondría en cola detrás justamente de la llamada que existe para cancelar, y se produciría un
> interbloqueo. Ninguna prueba lo detectaría: un pool fijo de dos pasa todo.

Cuando hay hooks, servidores MCP del SDK o un callback de permisos `canUseTool` registrados, el
protocolo de control necesita el stdin abierto mientras el CLI todavía pueda devolver llamadas, así que
`QueryHandler.streamInput()` espera **al final de la ejecución** antes de llamar a
`transport.endInput()`. Los tres se atienden igual —el CLI escribe una `control_request` y se bloquea
hasta que el SDK escribe la `control_response` correspondiente en el stdin—, así que los tres cuentan
como necesidades bidireccionales (`hasBidirectionalNeeds()`). Sin ninguno de ellos, el stdin se cierra
en cuanto se escriben los prompts. Cerrar demasiado pronto no es inocuo, y el cierre tampoco se puede
diferir sin más a `close()`: el CLI en modo stream-json sale **solo** con EOF en el stdin, así que eso
dejaría colgado para siempre un `query()` de un solo uso.

**Un flujo que no escribe ningún prompt** (desde la 0.2.9). Reanudar una sesión cuya llamada a
herramienta aplazó un hook no envía ningún prompt: el CLI vuelve a ejecutar por sí solo la llamada
aplazada, y esa nueva ejecución necesita los hooks, `canUseTool` y los servidores MCP del SDK de la
aplicación. Por eso, cuando `streamInput()` termina sin haber escrito nada, solo espera si el CLI
informa de una ejecución en curso (`cliHasRunUnderWay()`): el último estado de `session_state_changed`
es `running` o `requires_action` o, antes de haber leído ningún marco de ese tipo, la respuesta a
`initialize` tiene `resumes_deferred_tool: true` o uno de esos estados como `session_state`. Entonces
activa `waitsWithoutPrompt`, que permite que **cualquier** `idle` termine la ejecución, ya que no
llegará ningún resultado para un prompt nuestro. Si no se informa de ninguna ejecución, el stdin se
cierra de inmediato, como antes. Python además añade `--await-initialize` automáticamente, pero solo
para su CLI empaquetado; el SDK de Java no incluye ningún CLI y nunca lo añade, así que quien use Claude
Code 2.1.261 o posterior lo pasa como `extraArgs` `"await-initialize"` con valor null.

La sutileza está en que **un marco `result` termina un turno, no la ejecución**. Un subagente en
segundo plano sigue corriendo más allá de él y, cuando termina, su finalización despierta al padre para
un turno de seguimiento. Las peticiones de hooks, de permisos y de MCP del SDK de ese turno también
necesitan el stdin. Cerrar demasiado pronto hacía que esas peticiones fallaran con `"Stream closed"` y
—de forma más silenciosa— se saltaba los hooks `PreToolUse`, así que las herramientas integradas se
ejecutaban sin callback y los hooks de denegación dejaban de hacer de barrera.

`QueryHandler` decide cuándo ha terminado la ejecución a partir de dos fuentes.

**1. El estado de la sesión del CLI (principal).** El transporte establece
`CLAUDE_CODE_SDK_READS_SESSION_STATE=1` en el proceso del CLI (salvo que el `options.env` del llamante o
el entorno heredado ya la nombren, con cualquier combinación de mayúsculas y minúsculas). Un CLI que la
respeta envía marcos `system` / `session_state_changed` marcados con `sdk_host_only: true`: permanece en
`running` mientras hay un agente en segundo plano vivo o su finalización aún tiene pendiente un turno,
en `requires_action` mientras espera al host, e informa `idle` cuando ya no se debe ningún turno más. El
lector sigue el estado más reciente y **descarta los marcos marcados con `sdk_host_only`** antes de que
lleguen al consumidor, salvo con `readUntilIdle` (`waitForBackgroundAgents`), en cuyo caso permanecen en
la cola para `receiveResponse()` y solo `receiveMessages()` los omite. Los marcos sin marcar —enviados porque el llamante lo pidió con
`CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS`— determinan el final de la ejecución de la misma forma y se
transmiten.

**2. El libro de tareas (alternativa y salvaguarda).** `QueryHandler` mantiene un libro de tareas en
vuelo, alimentado por marcos `system` de ciclo de vida de tarea:

```
system: task_started (task_type ∈ DEFERRING_TASK_TYPES)  ─►  add task_id
system: task_notification                                ─►  remove task_id
system: task_updated (patch.status ∈ TERMINAL_TASK_STATUSES) ─► remove task_id
```

Las reglas de fin de ejecución, todas bajo un único `runLock`:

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

Algunos hosts envían `idle` justo *antes* del resultado; entonces es el resultado el que termina la
ejecución. Un CLI que no envía ningún estado (CLI más antiguos, y Claude Code 2.1.283, que todavía no
respeta `CLAUDE_CODE_SDK_READS_SESSION_STATE`) deja el estado en `null`, así que el primer resultado con
el libro vacío termina la ejecución: el comportamiento anterior a la 0.2.3.

**El límite de fin de ejecución.** El propio límite de espera en segundo plano del CLI solo empieza a
contar cuando el stdin está cerrado, así que, sin un límite propio, un trabajo que nunca termina
mantendría `running` —y el stdin— abiertos para siempre. Tras un resultado con el CLI todavía informando
`running`, `QueryHandler` arranca un temporizador en un hilo de `Threads`; si no empieza ningún turno
nuevo antes de que despierte, termina la ejecución. La duración es
`CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`, leída tal como la verá el CLI —primero `options.env`, luego el
entorno del proceso—, donde `0` significa sin límite, cualquier valor que no sea un entero no negativo
recae en el valor por defecto del CLI de 600000 ms (10 minutos), y los valores por encima de
`Integer.MAX_VALUE` ms (~24,8 días) se recortan a ese máximo. El límite solo cuenta la espera **entre**
turnos:

- Un marco `assistant` o `stream_event` del hilo principal (`parent_tool_use_id == null`) indica que hay
  un turno en marcha: el límite se detiene, y la ejecución se reabre aunque el límite ya la hubiera
  terminado. Los mensajes propios de un subagente **no** lo detienen: son precisamente el trabajo que
  acota.
- Un resultado lo reinicia; también lo reinicia un `running` que llega después de un resultado.
- `requires_action` lo detiene hasta el `running` siguiente.
- Un agente rastreado que sigue en vuelo cuando el límite salta no se corta; el límite vuelve a empezar
  cuando el libro se vacía.

Cada temporizador lleva un número de generación, y limpiar o volver a armar el límite lo incrementa e
interrumpe el temporizador, de modo que un temporizador que despierta tarde se retira.

**Reapertura.** Terminar la ejecución completa un `CompletableFuture`; el trabajo que el CLI emprende
después (una tarea en segundo plano terminada que lo despierta) lo sustituye por uno nuevo, de modo que
quien todavía no ha empezado a esperar —`streamInput`, aún escribiendo prompts— también espera al
trabajo nuevo. Cada prompt que escribe `streamInput` tiene derecho a su propia ejecución: antes de
escribirlo, la ejecución se reabre y se reinicia el indicador de «resultado recibido», de modo que un
prompt de varios mensajes espera a la ejecución de su *último* prompt y no a la del primero. Una vez
cerrado el stdin, o cuando el lector ha salido, la ejecución es definitiva y permanece terminada, y no
se arma ningún límite para los marcos que llegan mientras el CLI se detiene. Tanto `close()` como el
bloque `finally` del lector terminan la ejecución, así que quien espera nunca puede quedarse colgado.

No hay ningún otro tiempo de espera sobre esta espera. Antes, Java también la limitaba con
`CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` (60 s), lo que cortaba cualquier agente en segundo plano que durara
más de un minuto; ese límite ha desaparecido, y `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` ahora solo fija el
tiempo de espera de `initialize`.

`DEFERRING_TASK_TYPES` es `{"local_agent", "local_workflow"}`. Las exclusiones son deliberadas, no
descuidos: los shells en segundo plano (`local_bash`) y los monitores corren indefinidamente por
diseño, y los teammates siguen en `running` toda su vida, así que ninguno alcanza de forma fiable un
estado terminal. Rastrear uno retendría el cierre *para siempre* en vez de brevemente, y, al no haber
salida del proceso, ni siquiera se ejecutaría el `finally` del lector. Todo lo que se añada a este
conjunto debe ser un tipo que termine de forma fiable.

Los marcos `background_tasks_changed` se ignoran en ambos sentidos. Esa carga útil es el conjunto vivo
de tareas *en segundo plano*, pero un subagente se registra en primer plano y solo después pasa a
segundo plano sin un segundo `task_started`, así que estrechar a partir de ella descartaría justo al
agente que este libro existe para proteger, y ampliar a partir de ella podría admitir un id que ningún
marco posterior limpia.

Limitación conocida: con un CLI que no informa del estado de la sesión, el resultado de un prompt
anterior de un iterador de prompts de varios mensajes sigue terminando la ejecución aunque ya haya un
prompt posterior en cola en el lado del CLI, así que las peticiones de control de ese turno posterior
pueden encontrarse el stdin cerrado. Los prompts de un solo mensaje y los de cadena, las formas
habituales de un solo uso, están totalmente cubiertos.

### Leer hasta la inactividad (`waitForBackgroundAgents`)

La maquinaria de fin de ejecución descrita arriba decide cuándo se cierra el *stdin*. `ClaudeSDKClient`
nunca cierra el stdin entre prompts, así que para el client la pregunta es otra: dónde debe detenerse
`receiveResponse()`. Por defecto se detiene en el primer `ResultMessage`, lo que deja el turno de
seguimiento de un subagente en segundo plano para la siguiente lectura, o lo pierde con
`disconnect()`. Desde la 0.2.9, `waitForBackgroundAgents(true)` traslada esa parada al punto en que el
CLI informa `idle`.

`ClaudeSDKClient.connect()` pasa la opción a `QueryHandler` como `readUntilIdle`; `ClaudeSDK.query()`
siempre pasa `false`. Con ella activada:

- **Marcos.** El lector conserva en la cola los marcos `session_state_changed` con `sdk_host_only`. El
  iterador de `receiveMessages()` los omite (`isHostOnlyFrame`), así que nunca llegan a la aplicación;
  `receiveResponse()` los consume sin entregarlos.
- **Estado del lado del consumidor.** `receiveFrame(deadline, stop)` toma de la cola el siguiente marco
  en bruto. Espera sobre una condición `messageArrived` en lugar de una toma bloqueante, de modo que un
  plazo o una comprobación de parada nunca toman un marco que luego no puedan devolver. Al entregar cada
  marco actualiza `consumedSessionState`, el estado según el último marco que tomó el *consumidor*, no
  la posición del lector, que va por delante. Una vez cerrado el handler devuelve `null`, que es como
  `disconnect()` dentro del bucle termina la respuesta sin error.
- **Contabilidad de prompts.** `trackPrompt()` da a cada mensaje de usuario un `uuid` y lo añade a
  `pendingPrompts`. Un resultado elimina los prompts que nombra en `user_message_uuids` (o
  `user_message_uuid`). Con un CLI cuyos resultados no nombran ningún prompt, cada resultado que inició
  el propio prompt de la aplicación (sin `origin`, o con origen de tipo `human`) responde al más
  antiguo, y un `idle` sin ningún prompt escrito desde la última respuesta los limpia todos. Un marco
  `command_lifecycle` que informa de un prompt `completed`, `cancelled` o `discarded` lo marca para
  descartarlo en el siguiente resultado o `idle`, de modo que un prompt que el CLI descartó (por
  ejemplo, bloqueado por un hook `UserPromptSubmit`) no termina cada respuesta posterior en su primer
  resultado.

`ClaudeSDKClient.UntilIdleIterator` dirige la espera. Termina:

- en el primer resultado, si el CLI no informa de ningún estado de sesión;
- en un resultado que responde a uno de los prompts de esta llamada mientras otro prompt sigue sin
  respuesta o en cola (`queued_turn_count > 0`); ese otro es de la siguiente llamada;
- en un resultado o un `idle` leído entre turnos, una vez que el CLI está inactivo. Los demás marcos
  nunca la terminan, aunque el estado indique `idle`;
- 5 segundos (`idleResultGrace`) después de un `idle`, si el propio prompt de esta llamada no ha
  iniciado un turno para entonces, o si llega un `idle` dentro de un turno y no le sigue su resultado
  (algunas versiones del CLI envían `idle` justo antes del resultado);
- tras `interrupt()`, en un `idle` sin ningún prompt pendiente, aunque no se haya leído ningún
  resultado;
- cuando se envía un prompt posterior, una vez que esta llamada ha leído su propia respuesta;
- al final del flujo, o cuando el client se desconecta;
- cuando transcurre `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` (`QueryHandler.runEndCeiling`, el mismo valor
  y valor por defecto que el límite de fin de ejecución) entre turnos. El reloj se reinicia en cada
  resultado, en cada `running` y cuando termina el último agente en segundo plano rastreado. Está
  parado durante un turno (un marco `system`/`init`, o un marco `assistant` o `stream_event` del hilo
  principal, abre uno), mientras el estado es `requires_action` y mientras está en ejecución un agente
  o workflow en segundo plano del libro de tareas.

Cada paso se ejecuta cuando se pide el siguiente mensaje, como lo haría un generador de Python, de modo
que lo que hace el cuerpo del bucle con un mensaje (enviar otro prompt, llamar a `interrupt()`) se ve
antes de que el iterador decida si ese mensaje terminó la respuesta, y el tiempo que pasa el cuerpo no
cuenta contra ningún plazo. Los shells en segundo plano no están en el libro de tareas y Claude Code no
se declara ocupado por ellos, así que no se espera a ellos.

## Modelo de concurrencia

### Arquitectura de hilos

El SDK usa una arquitectura multihilo (hilos virtuales en Java 21+, hilos de plataforma daemon en
17-20):

1. **Hilo principal**: el hilo de la aplicación del usuario
2. **Hilo lector**: lee del stdout del CLI
3. **Ejecutor de control**: pool de hilos para las operaciones asíncronas del protocolo de control
4. **Ejecutor de streaming**: hilo opcional para transmitir mensajes de entrada
5. **Ejecutores de hook**: un hilo por hook o llamada a herramienta en vuelo

### Seguridad entre hilos

- **AtomicBoolean**: se usa para el estado de conexión y de cierre
- **volatile**: se usa para la visibilidad de QueryHandler y Transport
- **Sincronización**: se usa en connect() para evitar condiciones de carrera
- **BlockingQueue**: cola de mensajes acotada y segura entre hilos; una cola llena bloquea al productor (contrapresión) en lugar de descartar
- **ConcurrentHashMap**: seguimiento seguro de las peticiones de control

### Gestión de recursos

Todos los recursos implementan AutoCloseable:

```java
try (ClaudeSDKClient client = ClaudeSDK.createClient()) {
    // Use client
} // Automatic cleanup: QueryHandler, Transport, Executors
```

## Sistema de tipos

### Jerarquía de tipos de mensaje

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

Ambas jerarquías selladas se llevan bien con el `switch` exhaustivo, lo que significa que añadir un
miembro es una ruptura de compatibilidad de código fuente deliberada para quien llama. `ContentBlock`
ganó tres miembros en la 0.1.20; `UnknownBlock` existe para que los tipos *no modelados* ya no
requieran ningún cambio en el SDK: el analizador los conserva enteros y registra una vez por tipo en
lugar de lanzar.

### Tipos de configuración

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

### Tipos de permisos

```
PermissionResult (sealed interface)
    ├── PermissionResultAllow (record)
    └── PermissionResultDeny (record)
            ├── message: String   (blank → "Permission to use <tool> has been denied." on the wire, since 0.2.9)
            └── interrupt: boolean

ToolPermissionContext (record)       - canUseTool's third argument
    └── autoModeUnchecked: boolean   (since 0.2.9; see askWhenAutoModeCannotCheck)
```

### Tipos de hook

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

`HookSpecificOutput` se serializa de forma polimórfica según `hookEventName`. Los records
de eventos para los que un callback todavía no puede registrarse están tipados por paridad con los
SDK de Python y TypeScript.

## Dependencias

### Dependencias de ejecución

1. **Jackson** (2.21.0)
   - `jackson-databind`: serialización/deserialización JSON
   - `jackson-annotations`: anotaciones JSON
   - Propósito: analizar los mensajes JSON del CLI, serializar el protocolo de control

2. **JSpecify** (1.0.0)
   - Anotaciones de nulidad (`@Nullable`, `@NonNull`)
   - Propósito: mejor seguridad frente a nulos y soporte del IDE

3. **networknt json-schema-validator** (2.0.4)
   - Propósito: validar los argumentos de las herramientas MCP del SDK contra el `inputSchema`
     declarado por la herramienta antes de que se ejecute el handler, como la especificación de MCP
     exige a los servidores
   - Fijado a la línea 2.x de forma deliberada: la 3.x está construida sobre Jackson 3
     (`tools.jackson`) y pondría una segunda pila JSON completa junto al Jackson 2 anterior. La 2.0.4
     es la versión más reciente que reutiliza nuestro databind.
   - Su lector de esquemas YAML queda excluido (los esquemas de herramienta llegan como mapas ya
     analizados), igual que un formateador de informes de Surefire que declara en ámbito compile por
     error
   - Arrastra `slf4j-api` (2.0.17) de forma transitiva. El SDK registra por `java.util.logging` y
     **no** incluye ningún binding de SLF4J: elegir uno es decisión de la aplicación. Una aplicación
     sin proveedor ve un aviso único `No SLF4J providers were found` en stderr la primera vez que
     construye un servidor MCP del SDK; añadir cualquier binding lo elimina.

### Dependencias de pruebas

1. **JUnit 5** (6.0.2)
   - Framework de pruebas
   - Propósito: pruebas unitarias y de integración

2. **AssertJ** (3.27.7)
   - Biblioteca de aserciones fluidas
   - Propósito: aserciones de prueba legibles

3. **Mockito** (5.21.0)
   - Framework de mocks
   - Propósito: simular dependencias en las pruebas

### Dependencias de compilación

1. **Maven Compiler Plugin** (3.14.1)
   - Compilación para Java 17 (`<release>17</release>`) con la bandera `-parameters`
   - Propósito: conservar los nombres de los parámetros para la anotación @Tool

2. **Flatten Maven Plugin** (1.7.3)
   - Resuelve la propiedad `${revision}`
   - Propósito: versionado amigable con la CI

3. **Templating Maven Plugin** (3.1.0)
   - Genera SdkVersion.java a partir de una plantilla
   - Propósito: inyectar la versión en tiempo de compilación

## Principios de diseño

1. **Seguridad de tipos**: aprovechar el sistema de tipos de Java (interfaces selladas, records, enums)
2. **Inmutabilidad**: los objetos de configuración son inmutables
3. **Seguridad entre hilos**: documentar y hacer cumplir las garantías
4. **Gestión de recursos**: AutoCloseable para una limpieza correcta
5. **Patrón builder**: configuración fluida y legible
6. **Fallar pronto**: validar temprano y lanzar excepciones con sentido
7. **Coincidencia de patrones**: usar características modernas de Java para un código más limpio
8. **Hilos virtuales**: concurrencia ligera en Java 21+, de forma transparente
9. **Separación de responsabilidades**: fronteras claras entre capas
10. **Extensibilidad**: sistema de plugins y transportes propios

## Consideraciones de rendimiento

1. **Hilos virtuales**: miles de operaciones concurrentes son posibles en Java 21+
2. **E/S con búfer**: reduce las llamadas al sistema en la comunicación con el subproceso
3. **Cola de mensajes**: tamaño configurable para equilibrar memoria y rendimiento; una cola llena ralentiza al CLI en lugar de perder mensajes
4. **Inicialización perezosa**: el QueryHandler se crea solo cuando hace falta
5. **Reutilización de recursos**: el ExecutorService se reutiliza entre operaciones
6. **Memoria directa**: Jackson hace un manejo eficiente de búferes
7. **Copia mínima**: los objetos de mensaje son records (sin copia defensiva)

## Extensibilidad futura

La arquitectura admite mejoras futuras:

1. **Transportes propios**: implementar la interfaz Transport para un Claude Code remoto
2. **Más tipos de mensaje**: añadir a la jerarquía de la interfaz sellada
3. **Nuevos eventos de hook**: añadir al enum HookEvent
4. **Sistema de plugins**: SdkPluginConfig para extensiones propias
5. **Protocolos alternativos**: sustituir la implementación del protocolo de control
6. **Mejoras de streaming**: soporte ampliado de mensajes parciales
7. **Caché**: añadir una capa de caché entre el SDK y el CLI
8. **Métricas**: añadir telemetría y monitorización de rendimiento
