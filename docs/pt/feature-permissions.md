# Sistema de permissões

Controle de permissões sob medida para o uso de ferramentas.

> **Sobre esta tradução**: a documentação em inglês é a única autoritativa. Esta tradução pode estar desatualizada em relação ao [original em inglês](../feature-permissions.md); em caso de divergência, o inglês prevalece. Os blocos de código são mantidos idênticos ao original e não foram traduzidos.

## Visão geral

O sistema de permissões controla quais ferramentas o Claude pode usar e como os pedidos de
permissão são tratados.

## Modos de permissão

```java
.permissionMode(PermissionMode.BYPASS_PERMISSIONS)
```

### Modos disponíveis

- **DEFAULT** (o padrão do CLI) — comportamento de permissão padrão; ferramentas que precisam de aprovação passam por `canUseTool` ou `permissionPromptToolName`
- **ACCEPT_EDITS** — aceita automaticamente edições de arquivo e pergunta nos demais casos
- **PLAN** — modo de planejamento; nenhuma ferramenta é executada
- **BYPASS_PERMISSIONS** — pula completamente as verificações de permissão
- **DONT_ASK** — não pergunta; nega tudo o que não estiver pré-aprovado por regras de permissão (allow)
- **AUTO** — um classificador baseado em modelo aprova ou nega cada chamada de ferramenta

## Callback de permissão personalizado

Para um controle mais fino, use um callback `canUseTool`. Ele funciona com todos os pontos de
entrada — um prompt em string é transmitido internamente pelo stdin, então o protocolo de controle
que carrega os pedidos de permissão também está disponível ali. Não pode ser combinado com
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

O SDK não impõe limite de tempo ao callback, como no SDK Python, então ele pode esperar a
aprovação de uma pessoa. Antes da 0.2.6 ele era interrompido após 60 segundos, o que fazia falhar
qualquer aprovação mais demorada. (As requisições de controle de saída do próprio SDK, como
`setModel`, mantêm o tempo limite de 60 segundos.)

Se o CLI abandonar a requisição de permissão antes que o callback responda (ele envia um
`control_cancel_request`, por exemplo quando o turno é interrompido), o SDK cancela o future que o
callback devolveu, interrompe a thread que o aguarda e não envia resposta. Fechar o cliente faz o
mesmo, de imediato, para todo callback ainda em execução. O próprio callback pode fechar o cliente
(desde a 0.2.6): o CLI ainda recebe o EOF no stdin e seu período de tolerância, a thread que fecha
não é interrompida e a requisição desse callback fica sem resposta.

> **`canUseTool` só dispara em decisões `"ask"`.** Esse callback é o substituto, no SDK, do prompt
> interativo de permissão — ele roda apenas quando as regras de permissão do CLI resultam em
> `"ask"`. Ele **não** é invocado para chamadas de ferramenta já permitidas por `allowedTools`,
> `permissionMode` (por exemplo, `ACCEPT_EDITS`, `BYPASS_PERMISSIONS`) ou regras `permissions.allow`
> nas configurações — essas nunca chegam a um prompt. Para observar ou controlar **toda** chamada de
> ferramenta, independentemente das regras de permissão, registre um hook `PreToolUse` via
> `hooks(...)`.

### Aviso de sombreamento

Como `canUseTool` nunca dispara para chamadas já permitidas por outras opções, o SDK emite um
**aviso informativo** no momento da conexão quando detecta um callback visivelmente sombreado. A
verificação roda uma vez por construção de consulta — quando `ClaudeSDKClient.connect()` começa, ou
quando qualquer `ClaudeSDK.query(...)` é preparado — e registra um `WARNING` via
`java.util.logging` no logger chamado `in.vidyalai.claude.sdk.internal.CanUseToolShadow`.

Um callback `canUseTool` é reportado como sombreado quando é definido junto com um destes:

- **`permissionMode(PermissionMode.BYPASS_PERMISSIONS)`** — toda chamada de ferramenta é aprovada
  automaticamente (exceto por regras de negação explícitas) antes de o callback ser consultado.
- **Uma entrada de `allowedTools` que permite a ferramenta *inteira*** — uma entrada sem
  especificador (`"Read"`), com especificador vazio (`"Read()"`) ou com especificador só de curinga
  (`"Read(*)"`). Um especificador restritivo como `"Bash(ls:*)"` **não** sombreia o callback, porque
  invocações que não casam ainda chegam até ele. O aviso nomeia cada ferramenta sombreada.

`skills("all")` (via `Builder.skillsAll()`) é levado em conta: faz o transporte injetar uma regra de
permissão `Skill` simples, então sombreia o callback exatamente como uma entrada `"Skill"` escrita à
mão. Skills nomeadas (`skills(List.of("reviewer"))`) injetam especificadores `Skill(name)`, que não
sombreiam.

O aviso é **apenas informativo — nunca lança exceção**. O sombreamento pode ser intencional (por
exemplo, um callback usado exclusivamente para ferramentas que *não* estão em `allowedTools`). Para
observar ou controlar toda chamada de ferramenta independentemente das regras de permissão, use um
hook `PreToolUse` — mas note que um hook `PreToolUse` que retorna uma decisão de *permitir* também
pula o `canUseTool`. Regras de permissão que vivem em arquivos de configuração também podem
sombrear o callback, mas não são visíveis para essa verificação.

Para silenciar o aviso, eleve o nível do logger
`in.vidyalai.claude.sdk.internal.CanUseToolShadow` acima de `WARNING`:

```java
java.util.logging.Logger
    .getLogger("in.vidyalai.claude.sdk.internal.CanUseToolShadow")
    .setLevel(java.util.logging.Level.SEVERE);
```

### Mantendo um callback determinístico

As regras de arquivos de configuração são o caso de sombreamento que o aviso não enxerga, e o mais
fácil de esbarrar: um `Write(*)` puro sob `permissions.allow` em `~/.claude/settings.json` já basta
para o callback `canUseTool` parar de disparar por completo, numa máquina onde ontem funcionava.
Nada dá erro — o callback simplesmente nunca é consultado, e um código que conta os prompts que
tratou reporta zero.

Onde um callback precisa disparar de forma previsível — uma demonstração, um teste, um script
reproduzível — não carregue arquivo de configuração algum:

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

Note também que uma ferramenta listada em `allowedTools` nunca chega a um prompt, então um callback
destinado a controlar essa ferramenta precisa deixá-la fora da lista. O `PermissionCallbacks.java`
no módulo de exemplos faz as duas coisas.

> **Nota de idiomática:** o SDK Python reporta essa condição como `CanUseToolShadowedWarning` (uma
> subclasse de `UserWarning`) e o SDK TypeScript como um aviso de processo
> `CLAUDE_SDK_CAN_USE_TOOL_SHADOWED`. O SDK Java usa `java.util.logging` — seu canal idiomático de
> avisos — no lugar de um tipo de aviso dedicado.

## ToolPermissionContext

O CLI enriquece o contexto de permissão para que os callbacks possam montar prompts significativos
sem reconstruí-los a partir da entrada bruta da ferramenta:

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

`autoModeUnchecked` só é true quando a requisição de permissão traz um `true` JSON em
`auto_mode_unchecked`. Qualquer outro valor, inclusive a string `"true"`, é lido como false, de
modo que a flag só é definida quando o CLI realmente a informou. Veja
[Chamadas do modo auto que não podem ser verificadas](#chamadas-do-modo-auto-que-não-podem-ser-verificadas).

`suggestions` é lido de forma tolerante: uma sugestão cujo tipo, destino, comportamento ou modo esta versão do SDK não conhece é ignorada (registrada no nível `FINE`) em vez de fazer a requisição falhar, e um valor que não é uma lista é lido como vazio. Antes da 0.2.6, uma única sugestão desse tipo impedia que o callback fosse chamado.

O `destination` de uma sugestão é um `PermissionUpdateDestination`: `USER_SETTINGS`, `PROJECT_SETTINGS`, `LOCAL_SETTINGS`, `SESSION` ou `CLI_ARG` (`"cliArg"`, regras vindas da linha de comando, como `--allowedTools`). `CLI_ARG` é novo na 0.2.6, então um `switch` exaustivo sobre o enum precisa de um case para ele.

Construtores compatíveis com versões anteriores são preservados para código escrito antes de os
campos enriquecidos existirem:

- `new ToolPermissionContext()` — contexto vazio
- `new ToolPermissionContext(suggestions)` — apenas suggestions
- `new ToolPermissionContext(signal, suggestions)` — signal + suggestions
- `new ToolPermissionContext(signal, suggestions, toolUseId, agentId)` — a forma de 4 argumentos anterior ao enriquecimento
- `new ToolPermissionContext(signal, suggestions, toolUseId, agentId, blockedPath, decisionReason, title, displayName, description)` — a forma de 9 argumentos anterior a `autoModeUnchecked`, que ela define como false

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

## Chamadas do modo auto que não podem ser verificadas

*Desde a 0.2.9.* Sob `PermissionMode.AUTO`, uma verificação de segurança decide algumas chamadas
de ferramenta. Quando essa verificação não está disponível, como atrás de um gateway que a
descarta, o Claude Code recusa as chamadas que dependem dela. Com
`askWhenAutoModeCannotCheck(true)`, ele as envia ao seu callback `canUseTool`, com
`context.autoModeUnchecked()` definido:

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

- Ative-a apenas se uma pessoa responder ao `canUseTool`. Um callback que permite tudo executaria
  essas chamadas sem nenhuma verificação.
- Uma permissão cobre apenas aquela chamada: o CLI descarta qualquer `updatedPermissions`
  retornado com ela.
- As chamadas continuam recusadas quando a verificação falha ou expira, e sob as regras de negação
  do modo auto.
- Não tem efeito sem `canUseTool`.
- A opção é enviada na requisição de controle `initialize`, e apenas quando true. Requer o Claude
  Code 2.1.339 ou posterior; versões mais antigas a ignoram e continuam recusando as chamadas.

Corresponde ao `askWhenAutoModeCannotCheck` do SDK TypeScript e ao
`ask_when_auto_mode_cannot_check` do SDK Python.

## PermissionDecision (em hooks PreToolUse)

`PermissionDecision` é o valor que um hook `PreToolUse` retorna em
`PreToolUseHookSpecificOutput.permissionDecision`:

| Constante | Valor no protocolo | Efeito |
|----------|------------|--------|
| `ALLOW` | `"allow"` | A ferramenta roda sem perguntar. |
| `DENY` | `"deny"` | A ferramenta é bloqueada. |
| `ASK` | `"ask"` | Dispara o callback `canUseTool` do SDK (ou o prompt do CLI). |
| `DEFER` | `"defer"` | Interrompe a execução sem rodar a ferramenta; a chamada adiada aparece em `ResultMessage.deferredToolUse`. Veja [Hooks → Decisão de permissão `"defer"`](./feature-hooks.md#decisão-de-permissão-defer). |

## PermissionResult

```java
// Allow
new PermissionResultAllow()

// Deny with reason
new PermissionResultDeny("Reason for denial")
```

O Claude Code pode colocar a mensagem de uma negação em um resultado de ferramenta de erro, e a
Messages API recusa um resultado de ferramenta com conteúdo vazio. Por isso, desde a 0.2.9, uma
negação cuja mensagem está em branco (null, vazia ou só com espaços, incluindo separadores de
espaço Unicode como o espaço não separável) é enviada como
`Permission to use <tool> has been denied.`, com o nome da ferramenta preenchido. Isso cobre o `new PermissionResultDeny()` sem
argumentos. O record em si não é alterado: `message()` e `toMap(...)` continuam retornando o valor
em branco; a frase só é inserida quando a resposta é escrita para o CLI.

### Atualizações de permissão

Uma resposta allow pode levar atualizações de permissão, que o CLI aplica junto com a decisão: `new PermissionResultAllow(updatedInput, updates)`. Monte-as com os métodos de fábrica de `PermissionUpdate` ou devolva as próprias sugestões do CLI:

```java
.canUseTool((toolName, input, context) -> {
    // Accept what the CLI suggests, e.g. "always allow WebSearch".
    return CompletableFuture.completedFuture(
        new PermissionResultAllow(null, context.suggestions()));
})
```

| Método de fábrica | Argumentos que não podem ser `null` |
|---------|-----------------------------------|
| `addRules(rules, behavior, destination)` | `rules`, `behavior` |
| `replaceRules(rules, behavior, destination)` | `rules`, `behavior` |
| `removeRules(rules, behavior, destination)` | `rules`, `behavior` |
| `setMode(mode, destination)` | `mode` |
| `addDirectories(directories, destination)` | `directories` |
| `removeDirectories(directories, destination)` | `directories` |

- Uma regra sem conteúdo, como `new PermissionRuleValue("WebSearch")`, cobre todo uso da ferramenta. Ela é enviada sem a chave `ruleContent`.
- Um destino `null` é enviado como `"session"`, então a atualização dura até o fim da sessão. `LOCAL_SETTINGS`, `PROJECT_SETTINGS` e `USER_SETTINGS` a guardam no arquivo de configuração correspondente; uma regra `PROJECT_SETTINGS`, por exemplo, é gravada em `.claude/settings.json`.
- O CLI verifica cada atualização e ignora a lista inteira se uma delas não se encaixar no seu schema. O SDK verifica antes. Quando falta a uma atualização um campo que o seu tipo exige, `PermissionUpdate.toMap()` lança `IllegalArgumentException`, e o SDK não envia nenhuma das atualizações e registra um `WARNING` que nomeia a atualização (`updatedPermissions[i]`) e o campo ausente. A chamada de ferramenta continua permitida. Nenhuma é enviada porque a atualização que falhou pode ser uma restrição que deveria acompanhar as outras.
- `removeRules(rules, destination)`, que não recebe comportamento, está obsoleto e será removido: as suas atualizações sempre falham nessa verificação. Antes da 0.2.8, o CLI as ignorava silenciosamente, junto com todas as atualizações enviadas com elas, e também ignorava atualizações sem destino.

## Exemplos

### Permissões baseadas em caminho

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

### Permissões baseadas em horário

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

### Confirmação do usuário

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

## Veja também
- [Opções de configuração](./feature-configuration-options.md#configurações-de-permissão)
- [Exemplo de callbacks de permissão](../../examples/src/main/java/examples/PermissionCallbacks.java)
