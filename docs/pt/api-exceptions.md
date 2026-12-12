# Referência da API de tipos de exceção

Tratamento de erros e hierarquia de exceções.

> **Sobre esta tradução**: a documentação em inglês é a única autoritativa. Esta tradução pode estar desatualizada em relação ao [original em inglês](../api-exceptions.md); em caso de divergência, o inglês prevalece. Os blocos de código são mantidos idênticos ao original e não foram traduzidos.

## Hierarquia de exceções

```
ClaudeSDKException (RuntimeException)
├── CLIConnectionException
│   └── CLINotFoundException
├── ProcessException
│   └── ResultException
├── CLIJSONDecodeException
├── MessageParseException
└── QueryFailedException
```

## ClaudeSDKException

Exceção base para todos os erros do SDK.

```java
public class ClaudeSDKException extends RuntimeException {
    public ClaudeSDKException(String message);
    public ClaudeSDKException(String message, Throwable cause);
}
```

Lançada como está (causa `InterruptedException`) pelos iteradores de mensagens de
`ClaudeSDKClient.receiveMessages()` e `receiveResponse()` quando a thread que espera em
`hasNext()` é interrompida. A flag de interrupção é restaurada. Desde a 0.2.6; antes, uma
interrupção encerrava o fluxo como se ele estivesse completo.

## CLIConnectionException

Falha ao conectar ao CLI do Claude Code.

```java
public class CLIConnectionException extends ClaudeSDKException {
    public CLIConnectionException(String message);
    public CLIConnectionException(String message, Throwable cause);
}
```

**Causas**:
- CLI não encontrado (como a subclasse `CLINotFoundException`)
- O processo não iniciou por qualquer motivo que não seja um executável ausente, por exemplo `EACCES` (não executável) ou `ENOEXEC` (binário inválido): `"Failed to start Claude Code: ..."`, com a `IOException` da inicialização como causa. Antes da 0.2.6, esses casos eram reportados como `CLINotFoundException`
- O diretório de trabalho `cwd` não existe
- `user(...)` está definido: o SDK Java não consegue executar o CLI como outro usuário do sistema operacional (veja [user()](./feature-configuration-options.md#user))
- Um mapa `mcpServers` ou um JSON schema de `outputFormat` que não pode ser serializado (`"Failed to serialize ..."`); antes da 0.2.6, a flag era descartada com um aviso
- Tempo limite de conexão
- Problemas de rede (transporte remoto)
- `settings` que não podem ser carregadas para a mesclagem com `sandbox` (`"Failed to load settings: ..."`): um arquivo ausente ou ilegível, JSON inválido ou um JSON que não é um objeto. Desde a 0.2.9, o último caso nomeia o arquivo (`"Failed to load settings: <path> must contain a JSON object, got <type>"`), e um valor que não é legível nem JSON válido, mas contém `{`, gera `"Failed to load settings: not valid JSON and not a readable file (...)"`, sem citá-lo. O mesmo vale para uma entrada `"settings"` de `extraArgs` usada no lugar de `settings` quando há um sandbox definido. Veja [settings()](./feature-configuration-options.md#settings)
- Uma opção `sandbox` que não pode ser serializada (`"Failed to serialize sandbox settings: ..."`, desde a 0.2.9)
- Um valor de opção que chega à sua flag do CLI como null (desde a 0.2.9): `"The value for --system-prompt is null. Set it to a string or path, or remove the option."`. Lançada por `connect()` antes de qualquer processo ser iniciado, para um `SystemPromptCustom` com `prompt` nulo, um `SystemPromptFile` com `path` nulo (`--system-prompt-file`) ou um `SdkPluginConfig` local com caminho nulo (`--plugin-dir`). Veja [Camada de transporte → Valores de opção como `--flag=value`](./feature-transport-layer.md#valores-de-opção-como---flagvalue-029)
- Um matcher `HookOnFailure.BLOCK` em um CLI que não informa `hook_on_failure_supported`, ou que informa `hooks_applied: false`. Veja [Hooks → Política de falha](./feature-hooks.md#política-de-falha-onfailure)

## CLINotFoundException

Executável do CLI do Claude Code não encontrado.

```java
public class CLINotFoundException extends CLIConnectionException {
    public CLINotFoundException();                                         // default install hint
    public CLINotFoundException(String message);
    public CLINotFoundException(String message, String cliPath);
    public CLINotFoundException(String message, String cliPath, Throwable cause);

    @Nullable public String getCliPath();   // the path that was searched
}
```

É uma subclasse de `CLIConnectionException`, então capture-a primeiro quando tratar as duas.

Lançada quando o transporte é construído, antes de qualquer processo ser iniciado, se nenhum
CLI for encontrado, e por `connect()` quando a inicialização falha porque o executável não existe
(`ENOENT`; a exceção da inicialização é a causa). Desde a 0.2.6, ela significa apenas isso: um CLI
que existe mas não pode ser executado lança uma `CLIConnectionException` comum, então um problema
de permissões não é mais reportado como "não instalado". No Windows, só são encontrados um `claude.exe` nativo em uma entrada
absoluta do `PATH` ou `~/.local/bin/claude.exe`; o shim `claude.cmd` do npm só é encontrado com
`allowUnsafeWindowsBatchCli(true)`, e a mensagem diz isso.

**Solução**:
- Instale o CLI do Claude Code (no Windows, com o instalador nativo)
- Informe um caminho personalizado com `.cliPath()`

## ProcessException

O processo do CLI falhou ou travou.

```java
public class ProcessException extends ClaudeSDKException {
    public ProcessException(String message);
    public ProcessException(String message, Throwable cause);
}
```

**Causas**:
- O CLI travou
- Argumentos inválidos
- Esgotamento de recursos

**Erro acionável após saídas por resultado de erro**: quando o CLI emite um `ResultMessage` com
`isError=true` (por exemplo `error_max_turns`, `error_during_execution` ou um subtipo `success` com
`apiErrorStatus` definido), ele sai com código diferente de zero de propósito. A `ProcessException`
que viria em seguida carregaria apenas `"Command failed with exit code N"`, o que não ajuda em nada,
então o leitor a substitui por uma `ResultException` (veja abaixo). A troca vale por turno — uma
falha nova mais adiante na execução mantém a mensagem original de `ProcessException`.

## ResultException

O CLI reportou um resultado de erro terminal e saiu. É uma subclasse de `ProcessException`, então
handlers `catch (ProcessException e)` existentes continuam funcionando.

```java
public class ResultException extends ProcessException {
    public ResultException(String message, @Nullable Map<String, Object> data,
                           @Nullable Integer exitCode);

    @Nullable public String subtype();          // "error_max_turns", "error_during_execution",
                                                // ... or "success" for a mid-turn API failure
    public List<String> errors();               // never null; empty for API failures
    @Nullable public String result();           // result text; the "API Error: ..." prose
    @Nullable public Integer apiErrorStatus();  // HTTP status of the failing API call
    @Nullable public String terminalReason();   // e.g. "api_error", "max_turns"
    @Nullable public String sessionId();
    public Map<String, Object> data();          // raw result payload, unmodifiable
}
```

A mensagem é `"Claude Code returned an error result: <text>"` mais o sufixo `" (exit code: N)"` de
`ProcessException`. `<text>` é o array `errors` do resultado unido por `"; "`, com fallback para o
texto do resultado, depois para um `subtype` diferente de `success` e, por fim, para
`"API error (HTTP <status>)"`. A `ProcessException` original da saída não zero é o `getCause()`.

Ramifique pelo payload, não pelo texto:

```java
} catch (ResultException e) {
    if ("api_error".equals(e.terminalReason())) {
        retry();
    } else if ("error_max_turns".equals(e.subtype())) {
        // ...
    }
}
```

**Onde ela aparece:**

- A família `ClaudeSDK.query(...)` que coleta mensagens a envolve numa `QueryFailedException`, para
  que as mensagens recebidas antes da falha não se percam; a `ResultException` é o `getCause()`
  dessa exceção. É assim que normalmente você a encontra.
- Diretamente, a partir de uma requisição de controle que falhou — mais importante, um `initialize`
  que o CLI recusa na inicialização (uma retomada rejeitada por `resumeDropsTurn`). Isso acontece
  antes de qualquer mensagem ser coletada, então não é envolvida.
- **Não** a partir de `ClaudeSDKClient.receiveResponse()`: esse método termina no `ResultMessage`
  (exatamente como o `receive_response()` do SDK Python) e por isso nunca observa a saída do CLI.
  Verifique `ResultMessage.isError()` ali. O `receiveMessages()` vai até o fim do fluxo e de fato
  lança, mas num client ativo o stdin continua aberto, então um resultado de erro no meio da sessão
  não encerra o fluxo.

## CLIJSONDecodeException

Falha ao interpretar o JSON vindo do CLI.

```java
public class CLIJSONDecodeException extends ClaudeSDKException {
    public CLIJSONDecodeException(String line, Throwable cause);

    public String getLine();   // the raw line that failed to parse
}
```

**Causas**:
- Uma linha completa de stdout que começa com `{` mas não pode ser interpretada, ou que tem conteúdo depois do objeto JSON (`{"a":1} junk`). Desde a 0.2.6, isso encerra o fluxo de mensagens com esta exceção (o `ClaudeSDK.query(...)` que coleta a envolve em uma `QueryFailedException`); antes, uma linha assim engolia em silêncio todas as mensagens seguintes. Linhas que não começam com `{` são ignoradas, não reportadas
- Uma linha de stdout mais longa que `maxBufferSize`
- Incompatibilidade de versão do CLI

Veja [Camada de transporte → Delimitação de linhas e contrapressão](./feature-transport-layer.md#delimitação-de-linhas-e-contrapressão-026).

## MessageParseException

Falha ao converter a mensagem em um objeto tipado.

```java
public class MessageParseException extends ClaudeSDKException {
    public MessageParseException(String message, Throwable cause);
}
```

**Causas**:
- Uma mensagem sem o campo `type`
- Campos obrigatórios ausentes
- Um tipo de mensagem conhecido com estrutura inválida (por exemplo, conteúdo de `assistant` que não é uma lista)

Um tipo de mensagem desconhecido é ignorado, não reportado. Desde a 0.2.6, um `null` explícito ou
um campo *opcional* com tipo errado também deixa de lançar esta exceção; veja
[Tipos de mensagem](./feature-message-types.md).

## QueryFailedException

Uma consulta que coleta mensagens terminou em um resultado de erro, ou sua thread foi
interrompida. Carrega as mensagens que já haviam chegado.

```java
public class QueryFailedException extends ClaudeSDKException {
    public QueryFailedException(String message, Throwable cause, List<Message> partialMessages);

    public List<Message> partialMessages();   // never null; unmodifiable
    public ResultMessage resultMessage();     // last ResultMessage received, or null
}
```

**Causas**:
- `error_max_turns` — `maxTurns` atingido
- `error_max_budget_usd` — `maxBudgetUsd` atingido
- `error_during_execution` — inclusive uma retomada recusada por `resumeDropsTurn`
- A thread chamadora foi interrompida enquanto esperava mensagens (desde a 0.2.6).
  A causa é uma `ClaudeSDKException` causada pela `InterruptedException`,
  `resultMessage()` normalmente é `null` e a flag de interrupção é restaurada. O
  CLI ainda é encerrado de forma ordenada antes de a exceção ser lançada.

**Por que ela existe**: o CLI reporta essas condições emitindo um turno *completo* — mensagens do
assistente mais um `ResultMessage` final com o subtipo, o custo e o uso — e só então saindo com
código diferente de zero, de propósito, para quem o usa no shell. As APIs de streaming
(`ClaudeSDKClient.receiveMessages()` e `receiveResponse()`) entregam cada uma dessas mensagens ao
consumidor conforme chegam e só lançam no final, de modo que ali nada se perde. Uma chamada que
coleta precisa ou retornar uma lista ou lançar; lançar esta exceção carrega tanto o erro quanto as
mensagens, então `ClaudeSDK.query(...)` é tão informativo quanto o caminho de streaming.

Lançada apenas pela família `ClaudeSDK.query(...)` que coleta mensagens (incluindo `queryForText` e
`queryForResult`, que delegam a ela). Como estende `ClaudeSDKException`, blocos
`catch (ClaudeSDKException e)` existentes continuam funcionando sem mudanças.

```java
try {
    List<Message> messages = ClaudeSDK.query("Summarize the README", options);
    // ... normal path
} catch (QueryFailedException e) {
    // The turn is usually complete — inspect what actually happened.
    ResultMessage result = e.resultMessage();
    if (result != null && "error_max_budget_usd".equals(result.subtype())) {
        System.out.printf("Stopped by the budget cap after $%.4f%n", result.totalCostUsd());
    }
    for (Message msg : e.partialMessages()) {
        if (msg instanceof AssistantMessage a) {
            System.out.println(a.getTextContent());
        }
    }
}
```

`partialMessages()` fica vazio quando a execução falhou antes de produzir qualquer coisa (um CLI que
não conseguiu iniciar, por exemplo). Ele não é serializado — uma instância desserializada reporta
uma lista vazia em vez de null, porque `Message` não é declarado `Serializable`.

Capture esta exceção sempre que definir `maxTurns` ou `maxBudgetUsd`: atingir um limite que você
mesmo configurou é um desfecho esperado, não uma falha.

## Exemplos de tratamento de erros

### try-catch básico

```java
try {
    List<Message> messages = ClaudeSDK.query(prompt, options);
} catch (CLINotFoundException e) {
    System.err.println("Claude CLI not installed");
} catch (CLIConnectionException e) {
    System.err.println("Connection failed: " + e.getMessage());
} catch (ProcessException e) {
    System.err.println("CLI crashed: " + e.getMessage());
} catch (QueryFailedException e) {
    // Run stopped at a limit; the messages so far are still available.
    System.err.println("Run ended early: " + e.getMessage());
} catch (ClaudeSDKException e) {
    System.err.println("SDK error: " + e.getMessage());
}
```

A ordem importa: `QueryFailedException` precisa ser capturada antes de `ClaudeSDKException`, já que
é uma subclasse.

### Com gerenciamento de recursos

```java
try (ClaudeSDKClient client = ClaudeSDK.createClient()) {
    client.connect();
    // Use client
} catch (CLIConnectionException e) {
    log.error("Failed to connect", e);
    throw new ApplicationException("Service unavailable", e);
} catch (ClaudeSDKException e) {
    log.error("SDK error", e);
    throw new ApplicationException("Internal error", e);
}
```

### Lógica de retentativa

```java
int maxRetries = 3;
for (int i = 0; i < maxRetries; i++) {
    try {
        return ClaudeSDK.query(prompt, options);
    } catch (CLIConnectionException e) {
        if (i == maxRetries - 1) throw e;
        Thread.sleep(1000 * (i + 1));  // Exponential backoff
    }
}
```

## Veja também
- [Exemplo de tratamento de erros](../../examples/src/main/java/examples/ErrorHandling.java)
