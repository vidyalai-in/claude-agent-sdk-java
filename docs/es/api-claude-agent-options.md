# Referencia de la API ClaudeAgentOptions

Builder de las opciones de configuración.

> **Sobre esta traducción**: la documentación en inglés es la única autoritativa. Esta traducción puede estar desactualizada respecto al [original en inglés](../api-claude-agent-options.md); si hay discrepancias, prevalece el inglés. Los bloques de código se mantienen idénticos al original y no se han traducido.

## Visión general de la clase

```java
public final class ClaudeAgentOptions
```

Objeto de configuración inmutable que usa el patrón builder.

## Crear las opciones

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

## Todas las opciones de configuración

Las opciones que se convierten en flags del CLI envían su valor unido al flag, como un único argumento `--flag=value` (desde la 0.2.9; antes eran dos argumentos). `--settings`, el JSON de `--mcp-config` y los valores ordinarios de `extraArgs` siguen siendo dos argumentos. Un valor que llega a su flag como null lanza `CLIConnectionException` indicando el flag. Consulta [Capa de transporte → Valores de opción como `--flag=value`](./feature-transport-layer.md#valores-de-opción-como---flagvalue-029).

### Configuración de herramientas
- `tools(Object)`: lista de herramientas o preajuste
- `allowedTools(List<String>)`: lista de permitidas
- `disallowedTools(List<String>)`: lista de bloqueadas

### Prompt de sistema
- `systemPrompt(String)`: prompt de sistema personalizado (`--system-prompt=<text>`; si no se define se envía `--system-prompt=`, sin prompt de sistema)
- `systemPrompt(SystemPromptPreset)`: preset de Claude Code, opcionalmente con `append`, `excludeDynamicSections` y `snapshot`
- `systemPrompt(SystemPromptCustom)`: prompt personalizado que además puede fijar `snapshot`; `SystemPromptCustom.of(prompt, snapshot)`. Un `prompt` null lanza `CLIConnectionException` en `connect()`
- `systemPrompt(SystemPromptFile)`: prompt cargado desde un archivo (`--system-prompt-file=<path>`). Un `path` null lanza `CLIConnectionException` en `connect()`

`snapshot` (solo en las formas preset y personalizada) controla si la sesión conserva el prompt que registró en su primera solicitud (`true`) o lo reconstruye en cada solicitud (`false`); se envía en la petición `initialize` como `systemPromptSnapshot` y se omite cuando es `null`. Requiere Claude Code 2.1.257+. Consulta [Opciones de configuración → Snapshot](./feature-configuration-options.md#snapshot).

### Servidores MCP
- `mcpServers(Map<String, McpServerConfig>)`: configuraciones de servidor, serializadas como `{"mcpServers": {...}}` para `--mcp-config` (se envía como dos argumentos: el flag y después el JSON)
- `mcpServers(Path)` / `mcpServersPath(Path)`: archivo de configuración MCP, pasado tal cual a `--mcp-config`
- `mcpServersJson(String)`: JSON de configuración MCP en línea, pasado tal cual a `--mcp-config`
- `strictMcpConfig(boolean)`: cuando es `true`, el CLI ignora el `.mcp.json` del proyecto, los ajustes de usuario/globales y los servidores MCP aportados por plugins; solo se cargan los servidores pasados con `mcpServers(...)`. Corresponde a `--strict-mcp-config`.

### Permisos
- `permissionMode(PermissionMode)`: modo de permisos
- `permissionPromptToolName(String)`: herramienta usada para las peticiones
- `canUseTool(CanUseTool)`: callback personalizado. **Solo se dispara en decisiones `"ask"`**, no en llamadas a herramientas ya permitidas por `allowedTools`, `permissionMode` o reglas `permissions.allow`. Usa un hook `PreToolUse` para controlar todas las llamadas con independencia de la decisión. El SDK registra un `WARNING` informativo al conectar si este callback queda visiblemente ensombrecido por entradas de `allowedTools` que cubren la herramienta entera o por `BYPASS_PERMISSIONS`; consulta [Aviso de sombreado](feature-permissions.md#aviso-de-sombreado).
- `askWhenAutoModeCannotCheck(boolean)`: cuando la comprobación de seguridad del modo automático no está disponible (por ejemplo, detrás de un gateway que la descarta), envía a `canUseTool` las llamadas a herramientas que el CLI rechazaría, con `ToolPermissionContext.autoModeUnchecked()` activado. Actívalo solo si una persona responde a `canUseTool`: un callback que lo permite todo ejecutaría esas llamadas sin ninguna comprobación. Las llamadas siguen rechazadas cuando la comprobación falla o agota su tiempo, y bajo las reglas de denegación del modo automático; sin `canUseTool` no tiene efecto. Se envía en la petición de control `initialize`, solo cuando es `true`. Requiere Claude Code 2.1.339+ (desde la 0.2.9). Consulta [askWhenAutoModeCannotCheck()](./feature-configuration-options.md#askwhenautomodecannotcheck) y [Permisos → Llamadas del modo automático que no se pueden comprobar](./feature-permissions.md#llamadas-del-modo-automático-que-no-se-pueden-comprobar)

### Sesiones
- `continueConversation(boolean)`: continuar la última sesión (`--continue`). Con un `sessionStore`, se reanuda en su lugar la sesión más reciente del store que no sea sidechain, y un store vacío (o que solo contiene sidechains) inicia una sesión nueva; con un store nunca se envía `--continue` (desde la 0.2.9). Consulta [continueConversation()](./feature-configuration-options.md#continueconversation)
- `resume(String)`: reanudar una sesión concreta
- `forkSession(boolean)`: bifurcar la sesión reanudada
- `resumeSessionAt(String)`: reanudación con truncado: carga la conversación reanudada solo hasta este UUID de entrada de la transcripción (incluido), ramificando desde un punto anterior. Úsalo con `resume` y, normalmente, con `forkSession`. Acepta cualquier UUID de entrada de la transcripción, habitualmente un `AssistantMessage.uuid()` observado en vivo o un `SessionMessage.uuid()` obtenido de `ClaudeSDK.getSessionMessages(...)`. Se emite como `--resume-session-at=<value>`. Consulta [Reanudación con truncado](./feature-session-history.md#reanudación-con-truncado).
- `resumeDropsTurn(String)`: junto con `resumeSessionAt`, el UUID del prompt de usuario cuyo turno pretende descartar el truncado. El CLI valida entonces, al cargar, que *todas* las entradas posteriores al punto de bifurcación pertenecen a ese turno y se niega en caso contrario, de modo que un mensaje de usuario en cola o una notificación de tarea que la sesión absorbió a mitad de turno nunca se descarta en silencio. La negativa aparece como una excepción cuyo mensaje contiene `Resume rejected by --resume-drops-turn:`; trátala como determinista y reanuda de forma normal en vez de reintentar. Se reenvía siempre que no sea nulo, así que una cadena vacía llega al CLI y allí se rechaza por estar mal formada, en lugar de desactivar la protección en silencio. Se emite como `--resume-drops-turn=<value>`.
- `sessionStore(SessionStore)`: replica las transcripciones a un store externo y reanuda desde él (consulta [Session Store](./feature-session-store.md)). Cuando se define, el SDK pasa `--session-mirror` al CLI y enruta los marcos `transcript_mirror` a `store.appendAsync(...)`. La validación previa rechaza `continueConversation + sessionStore` sin soporte de `listSessions()` y `sessionStore + enableFileCheckpointing`. Cada `ResultMessage` se entrega solo cuando el store ya tiene el turno. Desde la 0.2.7, un store lento ya no retrasa mientras tanto las llamadas de control: se retienen el resultado y lo que le sigue mientras el lector sigue leyendo. `close()` sigue esperando al vaciado final, hasta 181 s por defecto.
- `sessionStoreFlush(SessionStoreFlushMode)`: cuándo se vuelcan al `sessionStore` las entradas del espejo de transcripción. `BATCHED` (por defecto) agrupa entradas y vuelca una vez por turno o cuando el búfer supera 500 entradas / 1 MiB; `EAGER` programa un volcado en segundo plano tras cada marco, para una entrega casi en tiempo real. Se ignora si `sessionStore` no está definido. Consulta [Modo de volcado](./feature-session-store.md#modo-de-volcado-batched-frente-a-eager).
- `loadTimeoutMs(long)`: tiempo de espera por llamada de `store.loadAsync()` / `listSubkeysAsync()` durante la materialización de la reanudación, en milisegundos (por defecto `60_000`). Un valor de `0` significa expiración inmediata; valores muy grandes lo desactivan en la práctica.

### Límites
- `maxTurns(Integer)`: máximo de turnos de conversación; `0` se trata como no definido y no envía `--max-turns`
- `maxBudgetUsd(Double)`: coste máximo en USD
- `maxBufferSize(Integer)`: bytes máximos del búfer de stdout
- `thinking(ThinkingConfig)`: configuración del razonamiento extendido
- `effort(String)`: nivel de profundidad del razonamiento (`"low"`, `"medium"`, `"high"`, `"xhigh"`, `"max"`). `"xhigh"` es propio de Opus 4.7 y recae en `"high"` en los demás modelos.
- `effort(EffortLevel)`: igual que el anterior, pero con seguridad de tipos usando el enum [`EffortLevel`](feature-configuration-options.md#enum-effortlevel) (`LOW`, `MEDIUM`, `HIGH`, `XHIGH`, `MAX`). Pasa `null` para limpiarlo.
- `maxThinkingTokens(Integer)`: **OBSOLETO**. Usa `thinking()`. En los modelos más recientes el valor se trata como encendido/apagado (0 = desactivado, cualquier otro = adaptativo)
- `maxMsgQSize(Integer)`: tamaño máximo de la cola de mensajes (1000 por defecto, como mínimo 1). Una cola llena frena al lector hasta que consumes un mensaje (contrapresión); no se descarta ningún mensaje. Es un límite flexible: mientras una petición de control saliente (`interrupt()`, `setModel()`, ...) espera su respuesta, el lector sigue leyendo más allá del límite para que la respuesta pueda llegar, y mientras un `sessionStore` lento retiene mensajes se detiene en un tope estricto de cuatro veces el límite (desde la 0.2.7), de modo que la memoria sigue acotada

### Modelo
- `model(String)`: nombre del modelo de IA; una cadena vacía no envía `--model` (igual que con `fallbackModel`, `permissionPromptToolName`, `resume`, `sessionId` y `settings`)
- `fallbackModel(String)`: modelo de reserva
- `betas(List<SdkBeta>)`: funciones beta

### Entorno
- `cwd(Path)`: directorio de trabajo
- `cliPath(Path)`: ruta personalizada del CLI (una ruta `.bat`/`.cmd` de Windows se rechaza; véase más abajo). Si no se define, el SDK busca el CLI; en Windows solo encuentra `claude.exe`, en las entradas absolutas del `PATH` y después en `~/.local/bin/claude.exe`. **Cambio incompatible desde la 0.2.9:** un script envoltorio que analice por sí mismo pares `--flag value` debe aceptar `--flag=value`; consulta [cliPath()](./feature-configuration-options.md#clipath)
- `allowUnsafeWindowsBatchCli(boolean)`: renuncia al rechazo de scripts batch en Windows; además exige `-Djdk.lang.Process.allowAmbiguousCommands=false` y rechaza los metacaracteres de cmd.exe en todos los argumentos (por defecto `false`). También permite que el descubrimiento del CLI devuelva un shim `claude.cmd`/`claude.bat` cuando no existe ningún `claude.exe`
- `settings(String)`: ruta del archivo de ajustes o cadena JSON en línea; se pasa tal cual a `--settings` (dos argumentos; una ruta que empieza por `-` se envía como `./<path>`) o, cuando hay un sandbox definido, se carga y se envía como una única cadena JSON con la opción `sandbox` fusionada clave por clave en su bloque `sandbox` (desde la 0.2.9). Una ruta relativa se resuelve respecto a `cwd`; si los ajustes no se pueden cargar para esa fusión, `connect()` falla con `CLIConnectionException`. Consulta [settings()](./feature-configuration-options.md#settings)
- `addDirs(List<Path>)`: directorios de contexto adicionales
- `env(Map<String, String>)`: variables de entorno, fusionadas sobre el entorno heredado. El SDK también establece `CLAUDE_CODE_ENTRYPOINT` (sobrescribible), `CLAUDE_AGENT_SDK_VERSION` y `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` salvo que ya estén nombradas, y descarta un `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP` heredado; consulta [env()](./feature-configuration-options.md#env)
- `clientApp(String)`: identificador de tu aplicación o biblioteca (por ejemplo, `"my-app/1.0.0"`), enviado en las peticiones a la API como `CLAUDE_AGENT_SDK_CLIENT_APP`; prevalece sobre `env` y sobre el valor heredado, y `""` no envía ninguno. Consulta [clientApp()](./feature-configuration-options.md#clientapp)
- `extraArgs(Map<String, ? extends @Nullable String>)`: flags adicionales del CLI; claves sin el `--` inicial, valor `null` o en blanco para un flag sin valor. Un valor se envía como dos argumentos (`--key`, `value`), o como `--key=value` cuando empieza por `-`. Se pasan en el orden de iteración del mapa (usa un `LinkedHashMap` cuando el orden importe). Con `sandbox` definido, una entrada `"settings"` se fusiona con el sandbox cuando `settings` es null, y nunca se envía como un segundo flag `--settings` (desde la 0.2.9); consulta [extraArgs()](./feature-configuration-options.md#extraargs)

### Callbacks
- `stderrCallback(Consumer<String>)`: se invoca una vez por cada línea de stderr del CLI (separadas por `\n`, sin espacios finales, omitiendo las líneas en blanco). Sin él, el CLI hereda el stderr de la JVM; consulta [stderrCallback()](./feature-configuration-options.md#stderrcallback)

### Hooks
- `hooks(Map<HookEvent, List<HookMatcher>>)`: callbacks de hook. Un `HookMatcher` puede definir `timeoutSeconds` y una política `onFailure` (`HookOnFailure.CONTINUE` o `BLOCK`); consulta [Hooks → Política de fallo](./feature-hooks.md#política-de-fallo-onfailure)
- `includeHookEvents(boolean)`: cuando es `true`, el CLI envía los eventos del ciclo de vida de los hooks (`PreToolUse`, `PostToolUse`, `Stop`, …) al flujo de mensajes como objetos `HookEventMessage`. Los eventos de hook `SessionStart` y `Setup` se emiten en cualquier caso. Corresponde a `--include-hook-events`. Consulta [Hooks → Eventos del ciclo de vida en el flujo](./feature-hooks.md#eventos-del-ciclo-de-vida-de-los-hooks-en-el-flujo).

### Avanzado
- `user(String)`: **obsoleto, sin soporte.** `connect()` lanza `CLIConnectionException` cuando está definido, ya que Java no puede ejecutar el CLI como otro usuario del sistema operativo; consulta [user()](./feature-configuration-options.md#user)
- `includePartialMessages(boolean)`: emite un `StreamEvent` por cada evento del stream de la API (`--include-partial-messages`)
- `verbatimPrompts(boolean)`: marca como `client_composed` todos los mensajes de usuario que envía el SDK, para que Claude Code los entregue tal como están escritos: sin expansión de `@path` ni despacho de comandos slash. Mientras está activo, sobrescribe cualquier valor por mensaje. Requiere Claude Code 2.1.248+ (el SDK avisa con CLI más antiguos). Consulta [verbatimPrompts()](./feature-configuration-options.md#verbatimprompts)
- `forwardSubagentText(boolean)`: cuando es `true`, los bloques de texto y de razonamiento de los subagentes se reenvían al flujo de mensajes junto con los bloques `tool_use` / `tool_result`, que siempre se reenvían. Se envía en la petición de control `initialize` (sin flag de CLI). Consulta [Agentes → Observar la salida de un subagente](./feature-agents.md#observar-la-salida-de-un-subagente).
- `waitForBackgroundAgents(boolean)`: cuando es `true`, `ClaudeSDKClient.receiveResponse()` sigue entregando mensajes más allá de un `ResultMessage`, incluidos los turnos que Claude ejecuta cuando termina un subagente en segundo plano y sus objetos `ResultMessage`, hasta que Claude informa de que está inactivo. No hay límite de tiempo mientras esté en ejecución un subagente o workflow en segundo plano cuyo inicio vio el SDK; cualquier otro tiempo ocupado entre turnos termina la espera pasado `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` (tomado de `env` y, si no, del entorno del proceso; 10 minutos por defecto, `0` para ningún límite). No espera a los comandos de shell en segundo plano. Todos los prompts se envían entonces con un `uuid`. Necesita Claude Code 2.1.284+; no tiene efecto con `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` ni con `CLAUDE_CODE_SDK_READS_SESSION_STATE=0`. `ClaudeSDK.query()` la ignora (desde la 0.2.9). Consulta [waitForBackgroundAgents()](./feature-configuration-options.md#waitforbackgroundagents) y [Conversaciones interactivas → Esperar a los subagentes en segundo plano](./feature-interactive-conversations.md#esperar-a-los-subagentes-en-segundo-plano)
- `agents(Map<String, AgentDefinition>)`: agentes personalizados
- `settingSources(List<SettingSource>)`: fuentes de configuración (una lista vacía desactiva todas las fuentes con `--setting-sources=`, lo que aísla la sesión de los ajustes del sistema de archivos; omitirlo mantiene los valores por defecto del CLI, que cargan todas las fuentes)
- `skills(List<String>)`: lista de skills permitidas (inyecta automáticamente `Skill(name)` en `allowedTools` y fija `settingSources` en user/project). Los nombres deben ser exactos: los comodines, los delimitadores de reglas y los espacios alrededor lanzan `IllegalArgumentException` en `connect()`
- `skillsAll()`: habilita todas las skills detectadas (inyecta automáticamente la herramienta `Skill` sin argumentos)
- `sandbox(SandboxSettings)`: sandbox para los comandos Bash: qué pueden leer, escribir y alcanzar los comandos en el sandbox (las herramientas propias de Claude Code siguen en su lugar las reglas de permisos). Se fusiona clave por clave en el bloque `sandbox` de `settings` (desde la 0.2.9; antes reemplazaba el bloque): las claves que define la opción prevalecen, las que deja en `null` conservan el valor de `settings`, `filesystem.denyRead`, `filesystem.denyWrite`, `network.deniedDomains`, `credentials.files` y `credentials.envVars` se combinan, `ripgrep` y `network.tlsTerminate` se reemplazan enteros, y `filesystem.disabled: true` y los puertos de proxy de `settings` se descartan cuando anularían la opción. Consulta [sandbox()](./feature-configuration-options.md#sandbox) y [Fusión con settings](./feature-configuration-options.md#fusión-con-settings)
  - Componentes de `SandboxSettings` (las claves JSON son los nombres de los componentes): `enabled`, `autoAllowBashIfSandboxed`, `excludedCommands`, `allowUnsandboxedCommands`, `network` (`SandboxNetworkConfig`), `ignoreViolations` (`SandboxIgnoreViolations`), `enableWeakerNestedSandbox` y, desde la 0.2.9, `failIfUnavailable`, `filesystem` (`SandboxFilesystemConfig`), `credentials` (`SandboxCredentialsConfig`), `enableWeakerNetworkIsolation`, `allowAppleEvents`, `ripgrep` (`SandboxRipgrepConfig`). `SandboxSettings.builder()` desde la 0.2.9; el constructor de 7 argumentos sigue funcionando
  - `SandboxNetworkConfig`: `allowedDomains`, `deniedDomains`, `allowManagedDomainsOnly`, `allowUnixSockets`, `allowAllUnixSockets`, `allowLocalBinding`, `allowMachLookup`, `httpProxyPort`, `socksProxyPort` y, desde la 0.2.9, `strictAllowlist` y `tlsTerminate` (`SandboxTlsTerminateConfig(caCertPath, caKeyPath)`). `SandboxNetworkConfig.builder()` desde la 0.2.9; los constructores de 9 y 5 argumentos siguen funcionando
  - `SandboxFilesystemConfig` (desde la 0.2.9): `allowWrite`, `denyWrite`, `denyRead`, `allowRead`, `allowManagedReadPathsOnly`, `disabled`; fábrica `denyingRead(paths)`
  - `SandboxCredentialsConfig` (desde la 0.2.9): `files` (`SandboxCredentialFileEntry`), `envVars` (`SandboxCredentialEnvVarEntry`), `allowPlaintextInject`, `awsPairs` (`SandboxAwsPair`), `sigv4` (`SandboxSigv4Config`); fábricas `ofFiles(...)` / `ofEnvVars(...)`
  - `SandboxCredentialFileEntry`: `path` y `mode` (`SandboxCredentialMode.DENY`/`MASK`) obligatorios; solo para enmascarado, `extract`, `onExtractNoMatch` (`SandboxExtractNoMatch.WARN`/`DENY`/`ERROR`), `decode` (`SandboxCredentialDecode.JWT`), `maskClaims`, `maskDuplicates`, `injectHosts`. `SandboxCredentialEnvVarEntry`: `name` y `mode` obligatorios; los mismos campos solo para enmascarado salvo `maskDuplicates`
  - `SandboxAwsPair`: `accessKeyIdVar` y `secretAccessKeyVar` obligatorios, `sessionTokenVar` opcional. `SandboxSigv4Config`: `streaming`, `presigned`, `sigv4a`, cada uno `SandboxSigv4Handling.DENY` (por defecto) o `PASSTHROUGH`. `SandboxRipgrepConfig`: `command` obligatorio, `args`
  - Un componente obligatorio pasado como `null` lanza `NullPointerException` indicando su nombre al construir el record
- `plugins(List<SdkPluginConfig>)`: directorios de plugins locales, `SdkPluginConfig.local(path)` → `--plugin-dir=<path>`; cualquier otro tipo lanza `IllegalArgumentException` en `connect()`, y una ruta null lanza `CLIConnectionException`
- `outputFormat(Map<String, Object>)`: formato de salida
- `enableFileCheckpointing(boolean)`: habilita los checkpoints de archivos para `rewindFiles()`; incompatible con `sessionStore`

## Véase también
- [Guía de opciones de configuración](./feature-configuration-options.md)
