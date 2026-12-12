# Sistema de permisos

Control de permisos a medida para el uso de herramientas.

> **Sobre esta traducción**: la documentación en inglés es la única autoritativa. Esta traducción puede estar desactualizada respecto al [original en inglés](../feature-permissions.md); si hay discrepancias, prevalece el inglés. Los bloques de código se mantienen idénticos al original y no se han traducido.

## Visión general

El sistema de permisos controla qué herramientas puede usar Claude y cómo se atienden las
peticiones de permiso.

## Modos de permiso

```java
.permissionMode(PermissionMode.BYPASS_PERMISSIONS)
```

### Modos disponibles

- **DEFAULT** (el valor por defecto del CLI): comportamiento de permisos estándar; las herramientas que necesitan aprobación pasan por `canUseTool` o `permissionPromptToolName`
- **ACCEPT_EDITS**: acepta automáticamente las ediciones de archivos y pregunta en el resto
- **PLAN**: modo de planificación; no se ejecuta ninguna herramienta
- **BYPASS_PERMISSIONS**: omite por completo las comprobaciones de permisos
- **DONT_ASK**: no pregunta; deniega todo lo que no esté aprobado de antemano por reglas allow
- **AUTO**: un clasificador basado en un modelo aprueba o deniega cada llamada a herramienta

## Callback de permisos personalizado

Para un control detallado, usa un callback `canUseTool`. Funciona con todos los puntos de entrada:
un prompt en forma de cadena se transmite internamente por stdin, así que el protocolo de control
que lleva las peticiones de permiso también está disponible allí. No se puede combinar con
`permissionPromptToolName`:

```java
.canUseTool((toolName, input, context) -> {
    // Custom logic
    if (shouldAllow(toolName, context.blockedPath())) {
        return CompletableFuture.completedFuture(
            new PermissionResultAllow()
        );
    } else {
        return CompletableFuture.completedFuture(
            new PermissionResultDeny("Access denied: " + context.blockedPath())
        );
    }
})
```

El SDK no fija ningún límite de tiempo para el callback, igual que el SDK de Python, así que puede
esperar a que una persona lo apruebe. Antes de la 0.2.6 se cortaba a los 60 segundos, lo que hacía
fallar cualquier aprobación que tardara más. (Las peticiones de control salientes del propio SDK,
como `setModel`, conservan su tiempo de espera de 60 segundos.)

Si el CLI abandona la petición de permiso antes de que responda el callback (envía un
`control_cancel_request`, por ejemplo cuando se interrumpe el turno), el SDK cancela el future que
devolvió el callback, interrumpe el hilo que lo espera y no envía ninguna respuesta. Cerrar el client
hace lo mismo, de inmediato, con todos los callbacks que sigan en curso. El callback puede cerrar él
mismo el client (desde la 0.2.6): el CLI sigue recibiendo el EOF de stdin y su periodo de gracia, el
hilo que cierra no se interrumpe y la petición de ese mismo callback queda sin respuesta.

> **`canUseTool` solo se dispara en decisiones `"ask"`.** Este callback es el sustituto en el SDK
> del prompt interactivo de permisos: solo se ejecuta cuando las reglas de permisos del CLI dan
> `"ask"`. **No** se invoca para llamadas a herramientas ya permitidas por `allowedTools`,
> `permissionMode` (por ejemplo, `ACCEPT_EDITS`, `BYPASS_PERMISSIONS`) o reglas `permissions.allow`
> en los ajustes: esas nunca llegan a un prompt. Para observar o controlar **todas** las llamadas a
> herramientas al margen de las reglas de permisos, registra en su lugar un hook `PreToolUse` con
> `hooks(...)`.

### Aviso de sombreado

Como `canUseTool` nunca se dispara para llamadas ya permitidas por otras opciones, el SDK emite un
**aviso informativo** al conectar cuando detecta un callback visiblemente ensombrecido. La
comprobación se ejecuta una vez por construcción de consulta —cuando arranca
`ClaudeSDKClient.connect()` o cuando se prepara cualquier `ClaudeSDK.query(...)`— y registra un
`WARNING` mediante `java.util.logging` en el logger llamado
`in.vidyalai.claude.sdk.internal.CanUseToolShadow`.

Un callback `canUseTool` se reporta como ensombrecido cuando se define junto con alguno de estos:

- **`permissionMode(PermissionMode.BYPASS_PERMISSIONS)`**: toda llamada a herramienta se aprueba
  automáticamente (salvo reglas de denegación explícitas) antes de consultar el callback.
- **Una entrada de `allowedTools` que permite la herramienta *entera***: una entrada sin
  especificador (`"Read"`), con especificador vacío (`"Read()"`) o con un especificador que es solo
  un comodín (`"Read(*)"`). Un especificador restrictivo como `"Bash(ls:*)"` **no** ensombrece el
  callback, porque las invocaciones que no encajan siguen llegando hasta él. El aviso nombra cada
  herramienta ensombrecida.

`skills("all")` (mediante `Builder.skillsAll()`) se tiene en cuenta: hace que el transporte inyecte
una regla de permiso `Skill` a secas, así que ensombrece el callback igual que una entrada
`"Skill"` escrita a mano. Las skills con nombre (`skills(List.of("reviewer"))`) inyectan
especificadores `Skill(name)`, que no ensombrecen.

El aviso es **solo informativo: nunca lanza excepción**. El sombreado puede ser intencionado (por
ejemplo, un callback usado únicamente para herramientas que *no* están en `allowedTools`). Para
observar o controlar todas las llamadas a herramientas al margen de las reglas de permisos, usa un
hook `PreToolUse`, pero ten en cuenta que un hook `PreToolUse` que devuelve una decisión de
*permitir* también salta el `canUseTool`. Las reglas de permitir que viven en archivos de ajustes
también pueden ensombrecer el callback, pero esta comprobación no las ve.

Para silenciar el aviso, sube el nivel del logger
`in.vidyalai.claude.sdk.internal.CanUseToolShadow` por encima de `WARNING`:

```java
java.util.logging.Logger
    .getLogger("in.vidyalai.claude.sdk.internal.CanUseToolShadow")
    .setLevel(java.util.logging.Level.SEVERE);
```

### Mantener determinista un callback

Las reglas de los archivos de ajustes son el caso de sombreado que el aviso no puede ver, y el más
fácil de sufrir: un `Write(*)` a secas bajo `permissions.allow` en `~/.claude/settings.json` basta
para que un callback `canUseTool` deje de dispararse del todo en una máquina donde ayer funcionaba.
No falla nada: el callback simplemente nunca se consulta, y el código que cuenta los prompts que ha
atendido informa de cero.

Cuando el callback deba dispararse de forma predecible —una demostración, una prueba, un script
reproducible— no cargues ningún archivo de ajustes:

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
        .canUseTool(callback)
        // Load no settings files: an allow rule in the user's or the project's
        // settings.json shadows the callback exactly like an allowedTools
        // entry does, and the advisory above cannot see those rules.
        .settingSources(List.of())
        .permissionMode(PermissionMode.DEFAULT)
        .build();
```

Ten en cuenta también que una herramienta incluida en `allowedTools` nunca llega a un prompt, así
que un callback pensado para controlar esa herramienta debe dejarla fuera de la lista. El
`PermissionCallbacks.java` del módulo de ejemplos hace ambas cosas.

> **Nota sobre el idioma del SDK:** el SDK de Python reporta esta situación como
> `CanUseToolShadowedWarning` (una subclase de `UserWarning`) y el SDK de TypeScript como un aviso
> de proceso `CLAUDE_SDK_CAN_USE_TOOL_SHADOWED`. El SDK de Java usa `java.util.logging` —su canal
> idiomático de avisos— en lugar de un tipo de aviso específico.

## ToolPermissionContext

El CLI enriquece el contexto de permisos para que los callbacks puedan mostrar prompts con sentido
sin reconstruirlos a partir de la entrada bruta de la herramienta:

```java
record ToolPermissionContext(
    @Nullable Object signal,                 // reserved for future abort signal support (always null today)
    List<PermissionUpdate> suggestions,      // permission suggestions from the CLI
    @Nullable String toolUseId,              // unique tool call ID within the assistant message
    @Nullable String agentId,                // sub-agent's ID if running inside a sub-agent
    @Nullable String blockedPath,            // file path that triggered the request (e.g. Bash hitting a denied path)
    @Nullable String decisionReason,         // why this prompt was triggered (e.g. PreToolUse hook's permissionDecisionReason)
    @Nullable String title,                  // full prompt sentence ("Claude wants to read foo.txt") — use as primary prompt text
    @Nullable String displayName,            // short noun phrase ("Read file") for buttons / compact UI
    @Nullable String description,            // human-readable subtitle for the permission UI
    boolean autoModeUnchecked                // auto mode's safety check did not run for this call (since 0.2.9)
)
```

`autoModeUnchecked` es true solo cuando la petición de permiso lleva un `true` JSON en
`auto_mode_unchecked`. Cualquier otro valor, incluida una cadena `"true"`, se lee como false, de modo
que el indicador solo se activa cuando el CLI lo dijo de verdad. Consulta
[Llamadas del modo automático que no se pueden comprobar](#llamadas-del-modo-automático-que-no-se-pueden-comprobar).

`suggestions` se lee de forma tolerante: una sugerencia cuyo tipo, destino, comportamiento o modo no
conoce esta versión del SDK se omite (se registra en `FINE`) en lugar de hacer fallar la petición, y
un valor que no es una lista se lee como vacío. Antes de la 0.2.6, una sola sugerencia así impedía
que se llamara al callback.

El `destination` de una sugerencia es un `PermissionUpdateDestination`: `USER_SETTINGS`,
`PROJECT_SETTINGS`, `LOCAL_SETTINGS`, `SESSION` o `CLI_ARG` (`"cliArg"`, reglas que vienen de la
línea de comandos, como `--allowedTools`). `CLI_ARG` es nuevo en la 0.2.6, así que un `switch`
exhaustivo sobre el enum necesita un caso para él.

Se conservan constructores retrocompatibles para el código escrito antes de que existieran los
campos enriquecidos:

- `new ToolPermissionContext()`: contexto vacío
- `new ToolPermissionContext(suggestions)`: solo suggestions
- `new ToolPermissionContext(signal, suggestions)`: signal + suggestions
- `new ToolPermissionContext(signal, suggestions, toolUseId, agentId)`: la forma de 4 argumentos anterior al enriquecimiento
- `new ToolPermissionContext(signal, suggestions, toolUseId, agentId, blockedPath, decisionReason, title, displayName, description)`: la forma de 9 argumentos anterior a `autoModeUnchecked`, al que asigna false

```java
.canUseTool((toolName, input, context) -> {
    // Prefer the CLI-supplied prompt text when present.
    String prompt = context.title() != null
        ? context.title()
        : "Allow " + toolName + "?";
    String why = context.decisionReason();
    if (why != null) prompt += " (" + why + ")";

    boolean ok = askUser(prompt);
    return CompletableFuture.completedFuture(
        ok ? new PermissionResultAllow()
           : new PermissionResultDeny("user declined"));
})
```

## Llamadas del modo automático que no se pueden comprobar

*Desde la 0.2.9.* Con `PermissionMode.AUTO`, una comprobación de seguridad decide algunas llamadas a
herramientas. Cuando esa comprobación no está disponible, por ejemplo detrás de un gateway que la
descarta, Claude Code rechaza las llamadas que la necesitan. Con `askWhenAutoModeCannotCheck(true)`,
las envía en su lugar a tu callback `canUseTool`, con `context.autoModeUnchecked()` activado:

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
        .permissionMode(PermissionMode.AUTO)
        .askWhenAutoModeCannotCheck(true)
        .canUseTool((toolName, input, context) -> {
            String prompt = (context.title() != null) ? context.title() : ("Allow " + toolName + "?");
            if (context.autoModeUnchecked()) {
                // decisionReason holds the sentence to show; it can be the
                // tool's own reason for asking, so say that nothing checked it.
                prompt += "\nAuto mode could not check this call.";
                if (context.decisionReason() != null) {
                    prompt += "\n" + context.decisionReason();
                }
            }
            boolean ok = askUser(prompt);
            return CompletableFuture.completedFuture(
                    ok ? new PermissionResultAllow()
                       : new PermissionResultDeny("user declined"));
        })
        .build();
```

- Actívalo solo si una persona responde a `canUseTool`. Un callback que lo permite todo ejecutaría esas
  llamadas sin ninguna comprobación.
- Una autorización cubre esa única llamada: el CLI descarta cualquier `updatedPermissions` devuelto con
  ella.
- Las llamadas siguen rechazadas cuando la comprobación falla o agota su tiempo, y bajo las reglas de
  denegación del modo automático.
- No tiene efecto sin `canUseTool`.
- La opción se envía en la petición de control `initialize`, y solo cuando es true. Necesita Claude
  Code 2.1.339 o posterior; las versiones anteriores la ignoran y siguen rechazando las llamadas.

Equivale a `askWhenAutoModeCannotCheck` del SDK de TypeScript y a `ask_when_auto_mode_cannot_check`
del SDK de Python.

## PermissionDecision (en hooks PreToolUse)

`PermissionDecision` es el valor que un hook `PreToolUse` devuelve en
`PreToolUseHookSpecificOutput.permissionDecision`:

| Constante | Valor en el protocolo | Efecto |
|----------|------------|--------|
| `ALLOW` | `"allow"` | La herramienta se ejecuta sin preguntar. |
| `DENY` | `"deny"` | La herramienta queda bloqueada. |
| `ASK` | `"ask"` | Dispara el callback `canUseTool` del SDK (o el prompt del CLI). |
| `DEFER` | `"defer"` | Detiene la ejecución sin ejecutar la herramienta; la llamada aplazada aparece en `ResultMessage.deferredToolUse`. Consulta [Hooks → Decisión de permiso `"defer"`](./feature-hooks.md#decisión-de-permiso-defer). |

## PermissionResult

```java
// Allow
new PermissionResultAllow()

// Deny with reason
new PermissionResultDeny("Reason for denial")
```

Claude Code puede poner el mensaje de una denegación en un resultado de herramienta de error, y la
Messages API rechaza un resultado de herramienta con contenido vacío. Por eso, desde la 0.2.9, una
denegación cuyo mensaje está en blanco (null, vacío o solo espacios, incluidos separadores de espacio
Unicode como el espacio de no separación) se envía como `Permission to use <tool> has been denied.`,
con el nombre de la herramienta rellenado. Esto cubre el `new PermissionResultDeny()` sin argumentos.
El record en sí no cambia: `message()` y `toMap(...)` siguen devolviendo el valor en blanco; la frase
solo se inserta cuando la respuesta se escribe al CLI.

### Actualizaciones de permisos

Una autorización puede llevar actualizaciones de permisos, que el CLI aplica junto con la decisión: `new PermissionResultAllow(updatedInput, updates)`. Constrúyelas con las factorías de `PermissionUpdate`, o devuelve las propias sugerencias del CLI:

```java
.canUseTool((toolName, input, context) -> {
    // Accept what the CLI suggests, e.g. "always allow WebSearch".
    return CompletableFuture.completedFuture(
        new PermissionResultAllow(null, context.suggestions()));
})
```

| Factoría | Argumentos que no pueden ser `null` |
|---------|-----------------------------------|
| `addRules(rules, behavior, destination)` | `rules`, `behavior` |
| `replaceRules(rules, behavior, destination)` | `rules`, `behavior` |
| `removeRules(rules, behavior, destination)` | `rules`, `behavior` |
| `setMode(mode, destination)` | `mode` |
| `addDirectories(directories, destination)` | `directories` |
| `removeDirectories(directories, destination)` | `directories` |

- Una regla sin contenido, como `new PermissionRuleValue("WebSearch")`, cubre cualquier uso de la herramienta. Se envía sin la clave `ruleContent`.
- Un destino `null` se envía como `"session"`, así que la actualización dura hasta que termina la sesión. `LOCAL_SETTINGS`, `PROJECT_SETTINGS` y `USER_SETTINGS` la guardan en ese archivo de ajustes; una regla `PROJECT_SETTINGS`, por ejemplo, se escribe en `.claude/settings.json`.
- El CLI comprueba cada actualización e ignora la lista entera si una de ellas no se ajusta a su esquema. El SDK comprueba primero. Cuando a una actualización le falta un campo que su tipo necesita, `PermissionUpdate.toMap()` lanza `IllegalArgumentException`, y el SDK no envía ninguna de las actualizaciones y registra un WARNING que nombra la actualización (`updatedPermissions[i]`) y el campo que falta. La llamada a la herramienta se sigue autorizando. No se envía ninguna porque la actualización que falló puede ser una restricción que debía acompañar a las demás.
- `removeRules(rules, destination)`, que no recibe comportamiento, está obsoleto y se eliminará: sus actualizaciones siempre fallan esa comprobación. Antes de la 0.2.8 el CLI las ignoraba en silencio, junto con todas las actualizaciones enviadas con ellas, y también ignoraba las actualizaciones sin destino.

## Ejemplos

### Permisos basados en rutas

```java
.canUseTool((toolName, input, context) -> {
    // blockedPath is set by the CLI when the request was triggered by a
    // path violation (e.g. a Bash command touching a denied directory).
    // For tools like Read / Write the path is in `input` instead.
    String path = context.blockedPath() != null
        ? context.blockedPath()
        : (String) input.get("file_path");

    // Allow read-only in /src
    if (toolName.equals("Read") && path != null && path.startsWith("/src")) {
        return CompletableFuture.completedFuture(
            new PermissionResultAllow()
        );
    }

    // Deny write to sensitive dirs
    if (toolName.equals("Write") && path != null && path.contains("/config")) {
        return CompletableFuture.completedFuture(
            new PermissionResultDeny("Cannot write to config")
        );
    }

    // Default allow
    return CompletableFuture.completedFuture(
        new PermissionResultAllow()
    );
})
```

### Permisos basados en la hora

```java
.canUseTool((toolName, input, context) -> {
    // Only allow during business hours
    int hour = LocalTime.now().getHour();
    if (hour < 9 || hour > 17) {
        return CompletableFuture.completedFuture(
            new PermissionResultDeny("Outside business hours")
        );
    }
    
    return CompletableFuture.completedFuture(
        new PermissionResultAllow()
    );
})
```

### Confirmación del usuario

```java
.canUseTool((toolName, input, context) -> {
    // Prompt user for dangerous operations
    if (toolName.equals("Bash")) {
        boolean approved = promptUser("Allow bash: " + input + "?");
        if (approved) {
            return CompletableFuture.completedFuture(
                new PermissionResultAllow()
            );
        } else {
            return CompletableFuture.completedFuture(
                new PermissionResultDeny("User rejected")
            );
        }
    }
    
    return CompletableFuture.completedFuture(
        new PermissionResultAllow()
    );
})
```

## Véase también
- [Opciones de configuración](./feature-configuration-options.md#ajustes-de-permisos)
- [Ejemplo de callbacks de permisos](../../examples/src/main/java/examples/PermissionCallbacks.java)
