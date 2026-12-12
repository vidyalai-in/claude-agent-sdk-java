# Capa de transporte

Implementaciones de transporte propias para la comunicación con Claude Code.

> **Sobre esta traducción**: la documentación en inglés es la única autoritativa. Esta traducción puede estar desactualizada respecto al [original en inglés](../feature-transport-layer.md); si hay discrepancias, prevalece el inglés. Los bloques de código se mantienen idénticos al original y no se han traducido.

## Visión general

La capa de transporte gestiona la E/S con el CLI de Claude Code. Puedes implementar transportes
propios para conexiones remotas u otros medios de comunicación.

## La interfaz Transport

```java
public interface Transport extends AutoCloseable {
    void connect() throws CLIConnectionException;
    void write(String data) throws CLIConnectionException;
    Iterator<Map<String, Object>> readMessages();
    void endInput();
    boolean isReady();
    void close();
}
```

## Implementación por defecto

### SubprocessCLITransport

El transporte por defecto crea el CLI de Claude Code como subproceso. Se construye solo a partir de
las options: el prompt y el modo de streaming los llevan `ClaudeAgentOptions` y el flujo de mensajes,
no el transporte:

```java
Transport transport = new SubprocessCLITransport(options);
```

**Características**:
- Gestiona el ciclo de vida del subproceso
- Comunicación por stdin/stdout
- Lectura con búfer
- Soporte de callback de stderr
- Limpieza automática
- Apagado ordenado con periodo de gracia (espera a que el subproceso vuelque el archivo de sesión tras el EOF del stdin antes de enviar SIGTERM, y registra un `WARNING` cuando tiene que detener un CLI que sigue en ejecución; consulta **`close()` acotado** más abajo)
- Establece `CLAUDE_CODE_ENTRYPOINT=sdk-java` por defecto (se puede sobrescribir con `ClaudeAgentOptions.env()`)
- Establece `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` salvo que el `env()` del llamante o el entorno heredado ya la nombren (con cualquier combinación de mayúsculas y minúsculas), de modo que el CLI informa con marcos `session_state_changed` marcados con `sdk_host_only`; `QueryHandler` los lee para decidir cuándo puede cerrarse el stdin y los descarta antes de que lleguen al consumidor. Consulta [Arquitectura → Ciclo de vida del stdin](./architecture.md#ciclo-de-vida-del-stdin-y-el-final-de-una-ejecución). La lista completa de variables que establece el transporte está en [Opciones de configuración → env()](./feature-configuration-options.md#env).
- Comprueba la versión del CLI a partir del campo `claude_code_version` del primer mensaje `system`/`init`, una vez por transporte, de modo que `cliPath` solo se ejecuta para iniciar la sesión (no hay una sonda `<cli> -v` aparte). Registra un `WARNING` cuando el CLI no informa de ninguna versión: las versiones anteriores a la 2.0.0, y las primeras versiones 2.0, no la envían. También avisa cuando `verbatimPrompts` está activo y el CLI es anterior a la 2.1.248 (que ignora `client_composed`) o no informa de versión, lo que se muestra como `unknown`. Definir `CLAUDE_AGENT_SDK_SKIP_VERSION_CHECK` desactiva la comprobación.
- Fusiona la opción `sandbox` en el bloque `sandbox` de `settings`, clave por clave (desde la 0.2.9; antes reemplazaba el bloque), y envía el resultado como un único valor de `--settings`. Hace fallar `connect()` con `CLIConnectionException` cuando los ajustes no se pueden cargar, en lugar de descartarlos. Consulta [Opciones de configuración → sandbox()](./feature-configuration-options.md#sandbox) y [settings()](./feature-configuration-options.md#settings).

### Reenvío de flags del CLI

`SubprocessCLITransport.buildCommand()` traduce `ClaudeAgentOptions` a flags del CLI. Desde la 0.2.9,
el valor de una opción va unido a su flag como un único argumento `--flag=value`; consulta
[Valores de opción como `--flag=value`](#valores-de-opción-como---flagvalue-029) para ver las
excepciones. Flags destacadas relacionadas con las opciones recientes:

| Opción | Flag(s) del CLI | Notas |
|---|---|---|
| `sessionStore(...)` | `--session-mirror` | Se añade cuando `sessionStore != null`. Indica al CLI que emita marcos `transcript_mirror` por stdout, que el SDK separa y reenvía al `SessionStore` configurado. |
| `thinking(ThinkingConfigAdaptive(SUMMARIZED))` | `--thinking=adaptive --thinking-display=summarized` | `--thinking-display` solo se reenvía para configuraciones `Adaptive` y `Enabled` (y únicamente cuando `display != null`); `Disabled` nunca la emite. |
| `thinking(ThinkingConfigEnabled(20000, OMITTED))` | `--max-thinking-tokens=20000 --thinking-display=omitted` | Ambas flags salen juntas cuando `display` está definido. |
| `systemPrompt(SystemPromptCustom.of(p, …))` | `--system-prompt=<p>` | Igual que una cadena simple; `snapshot` viaja en la petición `initialize`. Un `p` null lanza `CLIConnectionException` (desde la 0.2.9). |
| `plugins(List.of(SdkPluginConfig.local(dir)))` | `--plugin-dir=<dir>` | Una por cada plugin `local`; cualquier otro tipo lanza `IllegalArgumentException` (antes de la 0.2.6 se omitían). Un `dir` null lanza `CLIConnectionException` (desde la 0.2.9). |
| `thinking(ThinkingConfigEnabled(0))` | `--max-thinking-tokens=0` | Un presupuesto cero se acepta y se envía, igual que en el SDK de Python. |
| `continueConversation(true)` | `--continue` | Solo sin `sessionStore` (desde la 0.2.9). Con un store, el SDK resuelve a partir del store la sesión que se continúa y la reanuda con `--resume=<id>`; cuando el store no tiene nada que continuar (ninguna sesión, o solo sidechains), la sesión empieza de cero. Antes de la 0.2.9 el CLI seguía recibiendo `--continue` y continuaba la transcripción local más reciente del cwd, que quizá el store nunca había visto. |
| `maxTurns(0)`, `model("")`, `fallbackModel("")`, `permissionPromptToolName("")`, `resume("")`, `sessionId("")`, `settings("")`, `mcpServersJson("")` | *(ninguna)* | Las cadenas vacías y el `0` se omiten, igual que Python omite los valores falsy (desde la 0.2.6). |
| `mcpServers(Map)`, `outputFormat(json_schema)` | `--mcp-config <json>`, `--json-schema=<json>` | Un valor que no se puede serializar hace fallar `connect()` con `CLIConnectionException` en lugar de descartar la flag. |

**Redirección de stderr**: el stderr solo se redirige cuando `options.stderrCallback() != null`. Si
no, el CLI hereda el stderr de la JVM (desde la 0.2.6, igual que hace el `stderr=None` del SDK de
Python); antes se redirigía y nunca se leía, y un CLI que escribía en stderr más de lo que cabe en el
búfer de una tubería (unos 64 KB) se bloqueaba en su siguiente escritura. La
antigua detección del argumento extra `--debug-to-stderr` se eliminó en 0.1.13 (preparando la
obsolescencia de esa flag del CLI). Para capturar la salida de depuración detallada del CLI, pasa
`extraArgs(Map.of("debug-file", "/path/to/log"))` y lee ese archivo.

**Aislamiento del callback de stderr** (0.1.16): cada llamada `stderrCallback.accept(line)` se envuelve
en un `try/catch(Throwable)` por línea. Un callback que lanza se captura, se registra en `FINE` y el
bucle de lectura continúa con la línea siguiente. Antes, una excepción salía del bucle y descartaba en
silencio todas las líneas de stderr posteriores durante el resto de la sesión. Los fallos del bucle
externo (flujo cerrado de forma inesperada, errores de E/S) también se registran en `FINE` en vez de
tragarse en silencio.

**`close()` acotado** (0.2.6): cada paso de `close()` tiene un límite de tiempo, igual que en el SDK de
Python, así que un CLI que se queda en silencio o una escritura bloqueada en una tubería de stdin
llena ya no pueden dejarlo colgado:

1. Toma el cerrojo de escritura para cerrar stdin, esperando hasta 5 s. Si una escritura todavía lo
   retiene, el CLI se detiene sin cerrar stdin, y stdin se cierra más tarde en otro hilo en cuanto la
   escritura lo suelta.
2. Espera hasta 5 s a que el CLI salga tras el EOF de stdin, para que pueda volcar su archivo de
   sesión.
3. Si el CLI sigue en ejecución, registra un único `WARNING` (desde la 0.2.9) y después envía SIGTERM y
   espera hasta 5 s. El aviso indica el pid del CLI y el periodo de gracia, dice que se perdió trabajo
   sin terminar, como una respuesta en curso, un subagente o un comando de shell en segundo plano, y
   sugiere leer `ClaudeSDK.query()` hasta el final, o activar `waitForBackgroundAgents(true)` y leer
   `receiveResponse()` hasta el final antes de desconectar (consulta [Conversaciones interactivas →
   Esperar a los subagentes en segundo plano](./feature-interactive-conversations.md#esperar-a-los-subagentes-en-segundo-plano)).
   No se registra nada si el CLI salió entretanto.
4. Si sigue en ejecución, SIGKILL y luego espera hasta 5 s. Este paso se registra en `FINE` (desde la
   0.2.9; antes era un `WARNING`, igual que el paso de SIGTERM).
5. Apaga los ejecutores lectores de stderr y stdout (2 s, y luego 1 s forzado) y después cierra las
   tuberías que tienen debajo.

El aviso del paso 3 dice:

```
Claude Code (pid 12345) was still running 5 seconds after its input was closed, so the SDK stopped it. Any unfinished work was lost, such as a reply in progress, a sub-agent or a background shell command. To let background sub-agents finish, read ClaudeSDK.query() to the end, or set ClaudeAgentOptions.waitForBackgroundAgents(true) and read ClaudeSDKClient.receiveResponse() to the end before disconnecting.
```

Una interrupción no acorta estas esperas. `close()` borra el indicador de interrupción mientras dura
y lo vuelve a activar al terminar, así que quien llama con el indicador activado, o es interrumpido
entretanto, sigue cerrando stdin y concede al CLI su periodo de gracia. Lo mismo vale para
`disconnect()`/`close()` llamados desde dentro de un callback `canUseTool`, de hook o MCP del SDK; la
petición que atiende ese callback queda sin respuesta. Antes de la 0.2.6, un cierre así mataba el CLI
sin cerrar stdin.

**Limpieza de hijos huérfanos** (0.1.18): cada proceso del CLI que se crea se registra en un conjunto
estático `ACTIVE_CHILDREN`, y un shutdown hook de la JVM termina, con el mejor esfuerzo, los que
sigan vivos si el proceso sale antes de que se ejecute `close()`. `close()` escala la terminación
(periodo de gracia → `destroy()` / SIGTERM → `destroyForcibly()` / SIGKILL) y solo entonces quita el
proceso de `ACTIVE_CHILDREN`, **únicamente tras confirmar que ya no está vivo**
(`!process.isAlive()`). Un hijo que de algún modo sobreviva al escalado (un kill en carrera, o un
`waitFor` que expiró) sigue, por tanto, bajo seguimiento, de modo que el recolector del shutdown hook
todavía tenga una oportunidad con él en lugar de fugarse como un proceso `claude` huérfano.

**Endurecimiento frente a la inyección de flags en argv por `resume` / `sessionId`** (0.1.19):
`buildCommand()` emite `resume` y `sessionId` como un único token argv `--flag=value`
(`--resume=<value>`, `--session-id=<value>`) en lugar de dos tokens separados (`--resume`,
`<value>`). El CLI declara `--resume` con valor *opcional*, así que en la forma de dos tokens un valor
que empieza por guion no queda ligado a la flag y se interpreta como una flag independiente. Una
aplicación que encamine entrada no confiable hacia `resume`/`sessionId` (por ejemplo, un endpoint de
«reanudar mi sesión» que lee un ID de sesión de la petición) podría así sufrir la inyección de flags
arbitrarias: `resume("--version")` ejecutaba en silencio `claude --version` y devolvía cero mensajes.
La forma con igual liga siempre el valor a la flag, y el CLI rechaza entonces un valor con guion
inicial por ser un ID de sesión no válido. Esto ocurre a nivel de argv (un argumento por opción,
**sin ningún shell de por medio**), así que es inyección de flags, no ejecución de comandos, y solo
afecta a las aplicaciones que reenvían entrada no confiable a estas opciones. Sigue el mismo estilo
`--setting-sources=` ya usado en otros puntos de `buildCommand()`.

Desde la 0.2.9 esta forma ya no es exclusiva de estas dos opciones: todos los valores de opción salen
como `--flag=value`. Consulta la sección siguiente.

### Valores de opción como `--flag=value` (0.2.9)

**Cambio incompatible.** Desde la 0.2.9, `buildCommand()` une el valor de cada opción a su flag como
un único argumento `--flag=value`, donde antes enviaba dos argumentos (`--flag`, `value`). Un valor
que empieza por guiones, como un prompt de sistema, un nombre de modelo o un directorio, podría de lo
contrario ser leído por el CLI como una opción por sí mismo. Para el CLI, todo lo que va tras el
primer `=` es el valor, aunque esté vacío, empiece por guiones o parezca otra opción. Esto extiende a
todas las opciones el endurecimiento de `resume`/`sessionId` de la 0.1.19 descrito arriba, como hace
el SDK de Python (#1501).

| Opción | Antes de la 0.2.9 | Desde la 0.2.9 |
|---|---|---|
| `model("claude-sonnet-5")` | `--model`, `claude-sonnet-5` | `--model=claude-sonnet-5` |
| `systemPrompt("-v is verbose")` | `--system-prompt`, `-v is verbose` | `--system-prompt=-v is verbose` |
| sin `systemPrompt` | `--system-prompt`, `""` | `--system-prompt=` |
| `tools(List.of())` | `--tools`, `""` | `--tools=` (desactiva todas las herramientas) |
| `addDirs(List.of(Path.of("/libs")))` | `--add-dir`, `/libs` | `--add-dir=/libs` |
| `thinking(new ThinkingConfigDisabled())` | `--thinking`, `disabled` | `--thinking=disabled` |

Lo mismo se aplica a `--append-system-prompt`, `--system-prompt-file`, `--allowedTools`,
`--disallowedTools`, `--max-turns`, `--max-budget-usd`, `--task-budget`, `--fallback-model`,
`--betas`, `--permission-prompt-tool`, `--permission-mode`, `--resume-session-at`,
`--resume-drops-turn`, `--setting-sources`, `--plugin-dir`, `--max-thinking-tokens`,
`--thinking-display`, `--effort` y `--json-schema`. Las flags sin valor (`--continue`,
`--fork-session`, `--include-partial-messages`, `--include-hook-events`, `--strict-mcp-config`,
`--session-mirror`, `--verbose`) no cambian.

Estas conservan dos argumentos:

| Flag | Se emite | Por qué |
|---|---|---|
| `--output-format`, `--input-format` | `--output-format`, `stream-json` / `--input-format`, `stream-json` | Valores fijos que el SDK envía siempre. |
| `--settings` (la opción `settings`, o los ajustes fusionados con `sandbox`) | `--settings`, `<value>` | Claude Code 2.0.69 y anteriores ignoran `--settings=<value>`. Un valor que empieza por `-` solo puede ser una ruta de archivo, así que se envía como `./<value>`: el mismo archivo, y ya no legible como una opción. |
| `--mcp-config` a partir de `mcpServers(Map)` | `--mcp-config`, `<json>` | Como lo envía el SDK de TypeScript. El JSON empieza por `{`, así que el CLI no puede leerlo como una opción. |
| `--mcp-config` a partir de `mcpServers(Path)` o `mcpServersJson(String)` | `--mcp-config`, `<value>` | Como la forma de mapa, salvo que un valor que empieza por `-` (solo puede serlo una ruta) se une: `--mcp-config=<value>`. |
| Entradas de `extraArgs` | `--<key>`, `<value>` | `extraArgs` puede nombrar una flag que el CLI declara sin valor, y el CLI rechaza `--flag=value` en esos casos. Un valor que empieza por `-` se une. Consulta [Vinculación de valores en `extraArgs`](#vinculación-de-valores-en-extraargs-0121). |

**Un valor null lanza una excepción.** Un valor que llega a su flag como null hace fallar `connect()`
con `CLIConnectionException` indicando la flag, antes de lanzar ningún proceso:

```
The value for --system-prompt is null. Set it to a string or path, or remove the option.
```

Esto se aplica a un `SystemPromptCustom` cuyo `prompt` es null (`--system-prompt`), a un
`SystemPromptFile` cuyo `path` es null (`--system-prompt-file`) y a un `SdkPluginConfig` local cuyo
`path` es null (`--plugin-dir`). Las opciones sin definir nunca llegan a esta comprobación: no envían
ninguna flag o, en el caso de `systemPrompt`, un valor vacío (`--system-prompt=`).

**Envoltorios en `cliPath`.** Todas las líneas de comandos cambian de forma. Un script envoltorio en
`cliPath` que analice por sí mismo pares `--flag value`, para registrar, filtrar o reescribir
argumentos, debe aceptar también `--flag=value`. Un envoltorio que reenvía sus argumentos sin cambios
(`exec claude "$@"`) no necesita modificarse.

Con la [habilitación del CLI en batch en Windows](#windows-habilitación-del-cli-en-batch-0122), la
revisión de argumentos sigue indicando la flag cuando el valor problemático va unido a ella
(`the value of --resume`).

### Delimitación de líneas y contrapresión (0.2.6)

**Stderr**: el stderr se divide en líneas igual que lo hace el `_handle_stderr` del SDK de Python:
solo por `\n`, de modo que un `\r` suelto (una línea de progreso) se queda dentro de la línea; se
eliminan los espacios finales y se omiten las líneas en blanco. Una línea más larga que
`maxBufferSize` se entrega en trozos en lugar de acumularse sin límite, y una última línea sin salto
de línea, o la parte de una línea leída antes de que fallara el flujo, se entrega igualmente.

**Stdout**: el stdout es NDJSON, dividido solo por `\n`. Por cada línea completa:

| Línea | Resultado |
|---|---|
| en blanco | se omite |
| no empieza por `{` (por ejemplo, `[SandboxDebug] …`) | se omite y se registra en `FINE` |
| un objeto JSON | se entrega |
| empieza por `{` pero no se puede analizar, o tiene contenido después del objeto (`{"a":1} junk`) | `CLIJSONDecodeException` |
| más larga que `maxBufferSize` | `CLIJSONDecodeException` |

Una línea completa no puede completarse con datos posteriores, así que una corrupta es un error y no
algo que seguir acumulando: la excepción termina el flujo de mensajes, igual que en el SDK de Python,
y el iterador del consumidor la relanza. Antes de la 0.2.6, una línea mal formada se tragaba en
silencio todos los mensajes que venían después. Una última línea cortada por el final del flujo se
entrega si se puede analizar y se descarta si no. Cuando el stdout termina con normalidad, un código
de salida del CLI distinto de cero se notifica como `ProcessException`.

**Contrapresión**: el lector espera a que haya sitio en su cola en lugar de descartar un mensaje, así
que un consumidor lento ralentiza al CLI en lugar de perder salida. Lo mismo ocurre una capa más
arriba, en la cola de mensajes de `QueryHandler` (consulta
[Arquitectura → QueryHandler](./architecture.md#queryhandler)). El `maxMsgQSize` de esa cola es un
límite flexible: mientras una petición de control saliente espera su respuesta, `QueryHandler` sigue
leyendo más allá de él, de modo que la `control_response` que hay detrás de los mensajes encolados
todavía puede llegar. Mientras un `SessionStore` lento retiene mensajes, esa lectura adicional se
detiene en un tope estricto de cuatro veces el límite.

### Windows: rechazo de un CLI en script batch (0.1.21)

Windows no tiene mecanismo de shebang. Cuando la ruta del CLI apunta a un archivo `.bat` o `.cmd`, el
sistema operativo lo ejecuta reescribiendo la creación del proceso como una invocación
`cmd.exe /c`, y **cmd.exe vuelve a analizar toda la línea de comandos** en tiempo de ejecución. El
entrecomillado de argumentos sigue las reglas de argv de MSVCRT —que solo añaden comillas alrededor de
los espacios— y no las de cmd.exe, así que los metacaracteres de cmd.exe dentro del valor de un
argumento (un título de sesión en `--resume`, el JSON de `--mcp-config`, un prompt de sistema) llegan a
cmd.exe sin escapar y pueden ejecutar comandos inyectados antes incluso de que arranque el CLI.

La forma `--flag=value` de 0.1.19 no sirve en esta ruta: una vez que cmd.exe vuelve a analizar la
cadena, ya no queda ninguna frontera de argv que proteger. No existe un escape fiable para cmd.exe
(`%VAR%` se expande incluso dentro de comillas dobles), así que **rechazar es la única mitigación
robusta**, la misma que adoptó Node.js para esta clase de vulnerabilidad (CVE-2024-27980,
«BatBadBut»).

`connect()` valida la ruta resuelta antes de crear ningún proceso con ella, así que la comprobación
cubre todas las vías hacia el ejecutable: el descubrimiento por PATH y un
`ClaudeAgentOptions.cliPath(...)` explícito.

```java
// On Windows, with cliPath pointing at npm's shim:
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .cliPath(Path.of("C:\\Users\\me\\AppData\\Roaming\\npm\\claude.cmd"))
    .build();

// throws CLIConnectionException: "Refusing to execute batch script ..."
try (var client = ClaudeSDK.createClient(options)) {
    client.connect("hello");
}
```

**Mitigación** (todas evitan cmd.exe por completo): instala Claude Code de forma nativa con
`irm https://claude.ai/install.ps1 | iex`, o apunta `cliPath` a un `claude.exe`. Si migrar de un
`claude.cmd` instalado con npm está realmente bloqueado, consulta [la habilitación explícita](#windows-habilitación-del-cli-en-batch-0122)
más abajo.

La comprobación de extensión normaliza igual que Win32 y clasifica **todos** los componentes de la
ruta, no solo el último:

| Escritura | Rechazada | Por qué |
|---|---|---|
| `C:\npm\claude.cmd` | sí | el caso simple |
| `C:\npm\claude.CMD` | sí | la comparación de extensión no distingue mayúsculas |
| `C:\npm\claude.cmd ` / `claude.cmd.` | sí | Windows quita puntos y espacios finales al resolver la ruta |
| `C:\npm\claude.cmd:stream` | sí | una especificación de flujo NTFS sigue abriendo su archivo base |
| `C:\npm\claude:evil.cmd` | sí | Win32 encuentra la extensión buscando el último punto en todo el componente, especificación de flujo incluida |
| `C:claude.cmd` | sí | el prefijo de unidad viaja en el mismo componente |
| `.cmd` | sí | `PathFindExtension` trata un `.cmd` suelto como extensión |
| `C:\claude.cmd\..\claude.exe` | sí | cuenta cualquier componente: la normalización de `.`/`..` no lo blanquea |
| `C:\bin\claude.exe` | no | ejecutable nativo |
| `/opt/claude.cmd` en Linux/macOS | no | en POSIX no hay salto por cmd.exe; `.cmd` es un nombre de archivo corriente |

La comprobación usa deliberadamente lógica de cadenas en vez de `java.nio.file.Path`: el análisis de
rutas difiere entre POSIX y Windows, y solo la lógica de cadenas se comporta igual en ambos.
Clasificar todos los componentes cierra de golpe toda la clase de trucos de normalización y no cuesta
nada legítimo: ningún `claude.exe` real vive bajo un directorio con nombre de archivo batch.

### Windows: orden de descubrimiento del CLI (0.1.21)

En Windows, el descubrimiento solo encuentra un `claude.exe` nativo (desde la 0.2.5). Un `claude` sin
extensión es un script envoltorio de git-bash / WSL que el sistema operativo no puede ejecutar
directamente, y `connect()` rechaza el shim `claude.cmd` de npm:

1. Busca `claude.exe` en cada entrada **absoluta** del `PATH`, por orden. Las entradas relativas
   (`""`, `.`, `tools`) se omiten: se resuelven respecto al directorio de trabajo, que otro usuario
   local puede controlar, así que sondearlas supondría un riesgo de plantado de binarios. Solo se
   sondea el nombre exacto, sin resolución por `PATHEXT`, de modo que un shim o un envoltorio en un
   directorio anterior nunca ensombrece un `claude.exe` en uno posterior.
2. Si no, recurre a `~/.local/bin/claude.exe`. Las ubicaciones con forma POSIX deliberadamente **no**
   se sondean en Windows: un `/usr/local/bin/claude` con raíz pero sin unidad se resuelve contra la
   unidad actual, lo que es otro vector de plantado de binarios, y una coincidencia sin extensión no
   es ejecutable.
3. Si no, **solo con [`allowUnsafeWindowsBatchCli(true)`](#windows-habilitación-del-cli-en-batch-0122)**,
   devuelve un `claude.cmd` y, si no, un `claude.bat`, desde una entrada absoluta del `PATH`, para que
   quienes aceptaron ese riesgo conserven el descubrimiento automático. El SDK de Python no tiene esta
   habilitación y nunca devuelve un shim.
4. Si no, lanza `CLINotFoundException` con un mensaje específico de Windows que apunta al instalador
   nativo. No recomienda `npm install -g @anthropic-ai/claude-code`, porque eso produce justamente el
   shim que este SDK rechaza, y lo indica.

Antes de la 0.2.5, el descubrimiento también buscaba en las entradas relativas del `PATH` y, sin la
habilitación, devolvía como último recurso un shim `claude.cmd` o un script envoltorio, de modo que
`connect()` fallaba con el rechazo de script batch o con un error de creación de proceso. En una
máquina así ahora se obtiene `CLINotFoundException` al construir el transporte. Una ruta pasada con
`cliPath(...)` se usa tal cual y sigue pasando por el rechazo descrito arriba.

El descubrimiento en POSIX no cambia: `PATH`, luego `~/.npm-global/bin`, `/usr/local/bin`,
`~/.local/bin`, `~/node_modules/.bin`, `~/.yarn/bin`, `~/.claude/local`.

### Windows: rechazo de metacaracteres de cmd.exe (0.1.21)

Defensa en profundidad. Con la creación por batch rechazada estos caracteres ya son inofensivos, pero
`resume` y `sessionId` son los valores que las aplicaciones toman más a menudo de entrada externa, así
que se rechazan igualmente, para mantenerlos inertes aunque algún día vuelva a introducirse un salto
por cmd.exe entre el SDK y el CLI.

En Windows, un `resume` o `sessionId` que contenga `&`, `|`, `<`, `>`, `^`, `%`, `!`, `"`, CR o LF
lanza `IllegalArgumentException` desde `buildCommand()`:

```java
// On Windows: IllegalArgumentException
ClaudeAgentOptions.builder().resume("R&D notes").build();

// Accepted — no format is imposed beyond the metacharacter check;
// resume values may be arbitrary session titles, not only UUIDs
ClaudeAgentOptions.builder().resume("Refactor the parser (part 2)").build();
```

**El comportamiento en POSIX no cambia**: allí no hay cmd.exe del que protegerse, así que
`resume("R&D notes")` se pasa tal cual.

### Vinculación de valores en `extraArgs` (0.1.21)

`buildCommand()` emite una entrada de `extraArgs` cuyo valor empieza por `-` como un único token
`--flag=value` en vez de dos. Es la misma clase de inyección que cerró el cambio de
`resume`/`sessionId`, aplicada al último punto de llamada con dos tokens: en la forma de dos tokens,
un valor que empieza por guion no queda ligado a su flag cuando el CLI declara esa opción con valor
opcional, y se interpreta como otra flag.

| Entrada de `extraArgs` | argv emitido |
|---|---|
| `Map.of("some-flag", "value")` | `--some-flag`, `value` |
| `Map.of("some-flag", "--evil")` | `--some-flag=--evil` |
| `Map.of("verbose-thing", "")` | `--verbose-thing` (flag booleana suelta) |
| `verbose-thing` → `null` (en un `HashMap` / `LinkedHashMap`) | `--verbose-thing` (flag booleana suelta, desde la 0.2.6) |

Las entradas se emiten en el orden de iteración del mapa (desde la 0.2.6), así que pasa un
`LinkedHashMap` cuando importe el orden de las flags.

Los valores de `extraArgs` conservan la forma de dos argumentos para los valores ordinarios desde la
0.2.9, cuando las opciones propias del SDK pasaron a `--flag=value` (consulta
[Valores de opción como `--flag=value`](#valores-de-opción-como---flagvalue-029)): un argumento extra
puede ser una flag que el CLI declara sin valor, y el CLI rechaza `--flag=value` en esos casos.

Con `sandbox` definido, una entrada `"settings"` nunca se envía como flag propia (desde la 0.2.9).
Claude Code solo lee la última flag `--settings`, así que una segunda reemplazaba antes el valor
fusionado de los ajustes y el sandbox. En cambio, cuando la opción `settings` es null, el valor de
la entrada ocupa su lugar y se fusiona con el sandbox; un valor en blanco cuenta como ningún
ajuste. Cuando `settings` también está definido, la entrada se descarta. Consulta
[Opciones de configuración → sandbox()](./feature-configuration-options.md#sandbox).

### Windows: habilitación del CLI en batch (0.1.22)

Para despliegues que no pueden migrar de un `claude.cmd` instalado con npm —distribución de software
gestionada de forma centralizada, por ejemplo— el rechazo anterior se puede eximir explícitamente:

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .cliPath(Path.of("C:\\Users\\Administrator\\AppData\\Roaming\\npm\\claude.cmd"))
    .allowUnsafeWindowsBatchCli(true)
    .build();
```

El valor por defecto es `false`; para quien no lo define, el rechazo no cambia en nada.

#### Por qué esto no es un simple bypass

La implementación evidente —saltarse la comprobación cuando la bandera está puesta— devolvería entero
el agujero de reinterpretación de cmd.exe. El detalle relevante está en el propio JDK:

```java
// OpenJDK, src/java.base/windows/classes/java/lang/ProcessImpl.java
final String value = System.getProperty("jdk.lang.Process.allowAmbiguousCommands", "true");
final boolean allowAmbiguousCommands = !"false".equalsIgnoreCase(value);
if (allowAmbiguousCommands) {
    cmdstr = createCommandLine(VERIFICATION_LEGACY, executablePath, cmd);  // escape set: ""
```

La propiedad vale `"true"` por defecto, lo que selecciona un modo heredado cuyo conjunto de escape
está **vacío**: no se entrecomilla nada salvo los espacios y se aceptan las comillas incrustadas. **En
una JVM de serie, Java está expuesto a esta clase de vulnerabilidad exactamente igual que lo estuvo
Node.js**; el rechazo no es solo un razonamiento heredado de otro ecosistema.

Pon la propiedad a `false` y un objetivo que no sea `.exe` seleccionará en su lugar
`VERIFICATION_CMD_BAT`, cuyo conjunto de escape es `"<>&|^`: los argumentos que contengan esos
caracteres o espacios se entrecomillan, y un argumento con una comilla incrustada lanza excepción
directamente.

Por eso la habilitación exige ese modo y añade la pieza que el JDK omite:

1. **`-Djdk.lang.Process.allowAmbiguousCommands=false` es obligatorio.** `connect()` lanza
   `CLIConnectionException` si la propiedad es cualquier cosa distinta de `false`, siguiendo la
   lectura del propio JDK, `!"false".equalsIgnoreCase(value)`, en lugar de inventarse otra noción de
   veracidad. El mensaje indica la bandera que hay que añadir.
2. **Se rastrean todos los argumentos del CLI** en busca de `& | < > ^ % ! "` y CR/LF, lanzando
   `IllegalArgumentException` con el nombre de la opción problemática. `%` y `!` no están en el
   conjunto de escape del JDK, y entrecomillar *no* detiene la expansión de `%VAR%`: un `%FOO%` sin
   comillas que se expanda a `x&calc` se vuelve a analizar. Esto cierra ese vector por el lado de los
   argumentos. La ruta del ejecutable en argv[0] no se rastrea: no son datos de argumento aportados
   por quien llama y ya se ha clasificado.
3. **Se registra un `WARNING` una vez por transporte**, indicando la ruta y el riesgo aceptado.

El resultado es una superficie de ataque *más estrecha* que la de no tener la comprobación.

```java
// JVM started without the flag:
// CLIConnectionException: allowUnsafeWindowsBatchCli(true) was set for '...claude.cmd',
//   but jdk.lang.Process.allowAmbiguousCommands is unset (defaults to true). ...

// With the flag, but a hostile argument value:
ClaudeAgentOptions.builder()
    .cliPath(Path.of("C:\\...\\claude.cmd"))
    .allowUnsafeWindowsBatchCli(true)
    .resume("%USERPROFILE%")
    .build();
// IllegalArgumentException: Refusing to pass the value of --resume to a Windows
//   batch CLI: it contains cmd.exe metacharacters [%], which cmd.exe re-parses.
```

#### Riesgo residual

cmd.exe expande `%VAR%` desde el **entorno**. El barrido de argv cierra el vector por el lado de los
argumentos; no sirve de nada si un atacante controla el entorno que la JVM pasa al CLI. Usa la
habilitación solo donde la ruta del CLI y todos los valores de los argumentos estén bajo control del
administrador, y trátala como un puente de migración, no como un destino.

POSIX no se ve afectado en ningún momento: no hay salto por cmd.exe, así que un archivo `.cmd` es un
nombre de archivo corriente y no se aplican ni el rechazo ni las condiciones de la habilitación.

Consulta [`examples/WindowsBatchCliExample.java`](../../examples/src/main/java/examples/WindowsBatchCliExample.java).

### Inyección en `--allowedTools` mediante el nombre de una skill (0.1.22)

Las entradas de endurecimiento anteriores tienen que ver con fronteras de *argv*: un argumento
por opción, sin shell de por medio. Esta es distinta: es una inyección **dentro del valor de un solo
argumento**.

`applySkillsDefaults()` formatea cada entrada de `ClaudeAgentOptions.skills(List)` como
`Skill(<name>)` y une el resultado en la única cadena `--allowedTools`. El CLI vuelve entonces a
dividir esa cadena en reglas de permisos por comas y espacios fuera de paréntesis, y **ese tokenizador
no reconoce ninguna secuencia de escape**: el escape solo existe en la gramática de cada regla, que se
aplica después de dividir. Un nombre que lleve un delimitador, por tanto, no puede transmitirse de
forma fiable; en qué se tokeniza depende de lo que lo rodee.

```java
// Before 0.1.22:  --allowedTools "Skill(x),Bash(*)"
//                                          ^^^^^^^ an extra rule, never requested
ClaudeAgentOptions.builder().skills(List.of("x),Bash(*")).build();
```

Ahora `validateSkillName()` se ejecuta sobre cada entrada antes del formateo, así que el rechazo
aflora desde `buildCommand()`, en el `connect()`, antes de crear el subproceso. Rechaza paréntesis,
comas, caracteres de control (C0, DEL, C1), marcas de orden de bytes, nombres vacíos, un `*` literal y
los sufijos comodín; y, para que una regla muerta no acabe concediendo nada en silencio, también los
espacios alrededor, un `/` inicial, las barras invertidas consecutivas, una barra invertida final sin
pareja y los sustitutos solitarios. Los nombres corrientes —con calificación de plugin, con espacios
interiores, con una sola barra invertida, no ASCII— construyen exactamente el mismo argv que antes.

`rejectNonListSkills()` protege la forma del valor en sí. El par `skills(List)` / `skillsAll()` del
builder ya hace inalcanzable una cadena suelta o un iterable que no sea lista —el sistema de tipos de
Java hace aquí lo que el SDK de Python impone en tiempo de ejecución—, pero la comprobación se
mantiene para que quien llame con tipos crudos o por reflexión falle de forma segura en lugar de
instalar en silencio ningún filtro de skills.

Tabla completa de rechazos, lista de nombres aceptados y las dos divergencias deliberadas respecto al
SDK de Python (sustitutos solitarios frente a cualesquiera, eliminación de espacios duros): consulta
[Skills → Validación de nombres](./feature-skills.md#validación-de-nombres-0122).

## Transporte propio

Implementa la interfaz `Transport` para una comunicación propia:

```java
public class RemoteTransport implements Transport {
    private Socket socket;
    private BufferedWriter writer;
    private BufferedReader reader;
    
    @Override
    public void connect() throws CLIConnectionException {
        try {
            socket = new Socket("remote-host", 8080);
            writer = new BufferedWriter(
                new OutputStreamWriter(socket.getOutputStream())
            );
            reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream())
            );
        } catch (IOException e) {
            throw new CLIConnectionException("Connection failed", e);
        }
    }
    
    @Override
    public void write(String data) throws CLIConnectionException {
        try {
            writer.write(data);
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            throw new CLIConnectionException("Write failed", e);
        }
    }
    
    @Override
    public Iterator<Map<String, Object>> readMessages() {
        return new Iterator<>() {
            private final ObjectMapper mapper = new ObjectMapper();
            
            @Override
            public boolean hasNext() {
                return true;  // Or check connection
            }
            
            @Override
            public Map<String, Object> next() {
                try {
                    String line = reader.readLine();
                    if (line == null) {
                        throw new NoSuchElementException();
                    }
                    return mapper.readValue(line, Map.class);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        };
    }
    
    @Override
    public void endInput() {
        try {
            writer.close();
        } catch (IOException e) {
            // Log error
        }
    }
    
    @Override
    public boolean isReady() {
        return socket != null && socket.isConnected();
    }
    
    @Override
    public void close() {
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException e) {
            // Log error
        }
    }
}
```

## Usar un transporte propio

Con un transporte propio, el SDK llama a su `connect()`, entrega los prompts mediante `write()` y envía
los hooks, los agentes y los demás ajustes de la petición `initialize` (incluido `systemPromptSnapshot`)
a través del protocolo de control. Todo lo que `SubprocessCLITransport` convierte en flags del CLI o
variables de entorno —modelo, cwd, modo de permisos, herramientas, `env`, etc.— **no** se aplica, y se
omite la reanudación de sesión respaldada por un store. `verbatimPrompts` sigue aplicándose, ya que el
SDK marca los prompts antes de llamar a `write()`.

```java
// Create custom transport
Transport transport = new RemoteTransport();

// Use with ClaudeSDK.query
List<Message> messages = ClaudeSDK.query(
    prompt,
    options,
    transport  // Custom transport
);

// Or with streaming query
List<Message> messages = ClaudeSDK.query(
    messageStream,
    options,
    transport
);
```

## Buenas prácticas

1. **Seguridad entre hilos**: asegúrate de que write() sea seguro entre hilos
2. **Gestión de recursos**: implementa close() correctamente
3. **Manejo de errores**: lanza CLIConnectionException ante los errores
4. **Lecturas bloqueantes**: readMessages() debe bloquear hasta que haya datos
5. **Formato JSON**: los mensajes deben ser objetos JSON, uno por línea

## Véase también
- [Arquitectura](./architecture.md#4-capa-de-transporte): el diseño de la capa de transporte
- Código fuente del transporte: `sdk/src/main/java/in/vidyalai/claude/sdk/transport/`
