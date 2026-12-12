# Referência da API ClaudeSDKClient

Client interativo para conversas bidirecionais.

> **Sobre esta tradução**: a documentação em inglês é a única autoritativa. Esta tradução pode estar desatualizada em relação ao [original em inglês](../api-claude-sdk-client.md); em caso de divergência, o inglês prevalece. Os blocos de código são mantidos idênticos ao original e não foram traduzidos.

## Visão geral da classe

```java
public class ClaudeSDKClient implements AutoCloseable
```

Client para conversas com estado e interativas com o Claude.

## Construtor

```java
public ClaudeSDKClient()
public ClaudeSDKClient(ClaudeAgentOptions options)
public ClaudeSDKClient(ClaudeAgentOptions options, Transport transport)
```

Com um `transport` não nulo, o client o utiliza em vez de iniciar o subprocesso do CLI. O SDK
chama o `connect()` dele, escreve os prompts por meio de `write()` e envia hooks, agentes e as
demais configurações da requisição initialize pelo protocolo de controle. As opções que viram
flags do CLI (model, cwd, modo de permissão, ferramentas e as demais que o transporte de
subprocesso converte em flags) não são aplicadas a um transporte personalizado, e a retomada de
sessão a partir de um store é ignorada.

## Métodos de conexão

### connect()

```java
public void connect() throws CLIConnectionException
```

Estabelece a conexão com o CLI do Claude Code.

**Segurança entre threads**: thread-safe, idempotente. `connect()`, `disconnect()` e
`close()` são serializados (desde a 0.2.6): cada um espera por outro que já esteja em execução em
outra thread.

**Lança**: `IllegalStateException` se chamado depois de close(), ou se `close()`
for chamado em outra thread enquanto a conexão está em andamento (a conexão primeiro
libera tudo o que havia preparado)

### connect(String initialMessage)

```java
public void connect(String initialMessage) throws CLIConnectionException
```

Conecta e envia uma mensagem inicial. Qualquer mensagem não nula é enviada, inclusive a string
vazia (desde a 0.2.6, como no SDK Python); passe `null`, ou chame `connect()`, para conectar sem
mensagem.

**Lança**: `CLIConnectionException` se o CLI não puder ser iniciado (um executável ausente é a
subclasse `CLINotFoundException`) ou se `user(...)` estiver definido. Uma conexão que falha limpa
o processo, suas threads e qualquer `CLAUDE_CONFIG_DIR` temporário antes de relançar a exceção.

### isConnected()

```java
public boolean isConnected()
```

Verifica se está conectado.

**Retorna**: `boolean`

### disconnect() / close()

```java
public void disconnect()
public void close()
```

Fecha a conexão e libera recursos.

**Segurança entre threads**: thread-safe, idempotente. Serializado com `connect()`: uma chamada
feita enquanto outra thread conecta ou desconecta espera por ela.

Desde a 0.2.6, é seguro chamá-lo de dentro de um callback `canUseTool`, de hook ou de ferramenta
MCP do SDK, e com a flag de interrupção da thread chamadora definida. O CLI ainda recebe o EOF no
stdin e seu período de tolerância para sair, e a flag de interrupção é preservada.
A requisição que o callback chamador está atendendo fica sem resposta.

Com o transporte embutido, o Claude Code tem 5 segundos para sair depois que seu stdin é
fechado. Se ainda estiver em execução depois disso (ainda escrevendo uma resposta, ou ocupado
com um subagente ou comando de shell em segundo plano), o SDK o encerra, esse trabalho é
perdido, e um `WARNING` é registrado via `java.util.logging` (desde a 0.2.9) informando o id
do processo. Para deixar os subagentes em segundo plano terminarem antes, defina
[`waitForBackgroundAgents(true)`](#aguardando-subagentes-em-segundo-plano) e leia
`receiveResponse()` até o fim antes de desconectar.

Um loop de `receiveResponse()` ou `receiveMessages()` que ainda esteja lendo, nesta thread
ou em outra, termina sem erro, então é seguro chamar `disconnect()` de dentro do corpo do loop,
com ou sem `waitForBackgroundAgents`. As mensagens que o loop ainda não leu são descartadas,
inclusive um erro do CLI ainda não lido.

## Enviando mensagens

### sendMessage(String prompt)

```java
public void sendMessage(String prompt)
```

Envia uma mensagem e continua recebendo.

### sendMessage(String prompt, String sessionId)

```java
public void sendMessage(String prompt, String sessionId)
```

Envia uma mensagem para uma sessão específica.

### query(String prompt)

```java
public void query(String prompt)
```

Envia uma mensagem. Retorna assim que o prompt é escrito — leia a resposta com
[`receiveResponse()`](#receiveresponse) ou [`receiveMessages()`](#receivemessages).

Com `verbatimPrompts(true)` nas opções, todo prompt que este client escreve — de
`connect(String)`, `sendMessage` e das duas formas de `query` — é marcado com
`client_composed: true`, para que o Claude Code o entregue como foi escrito (sem expansão de
`@path` nem despacho de comandos de barra). As mensagens enviadas por streaming são marcadas em
uma cópia.

Equivalente a `query(prompt, "default")`.

### query(String prompt, String sessionId)

```java
public void query(String prompt, String sessionId)
```

Consulta uma sessão específica.

### query(Iterator&lt;Map&lt;String, Object&gt;&gt; messageStream)

```java
public void query(Iterator<Map<String, Object>> messageStream)
public void query(Iterator<Map<String, Object>> messageStream, String sessionId)
```

Envia mapas de mensagem brutos. Prefira este em vez de `query(String)` quando a mensagem precisar de
campos que a forma em string não constrói — atribuição de `origin`, blocos de conteúdo estruturados,
um `uuid` explícito:

```java
Map<String, Object> message = new HashMap<>();
message.put("type", "user");
message.put("message", Map.of("role", "user", "content", "Reply with exactly: one"));
message.put("parent_tool_use_id", null);
message.put("origin", Map.of("kind", "human"));   // attribute the turn

client.query(List.of(message).iterator());
for (Message msg : client.receiveResponse()) { /* ... */ }
```

O `session_id` é preenchido com `"default"` — ou com `sessionId` na sobrecarga de dois argumentos —
em qualquer mensagem que o omita. Os mapas de quem chama são copiados em vez de alterados quando
esse campo é adicionado, então passar um mapa imutável é seguro.

Como `query(String)`, este método mantém o stdin do CLI aberto, de modo que pode ser chamado
repetidamente ao longo de uma sessão e misturado livremente com a sobrecarga em string.

> **Alterado na v0.1.23.** Este método antes entregava o iterador ao caminho interno de streaming de
> uso único, que fecha o stdin assim que o iterador se esgota. Isso encerrava a sessão: o CLI saía e
> o `query()` ou `sendMessage()` seguinte falhava com
> `ProcessTransport is not ready for writing`. Agora ele escreve diretamente, igual ao SDK Python.
> Quem dependia do comportamento antigo para encerrar uma sessão deve chamar `disconnect()` (ou usar
> try-with-resources).

As mensagens são escritas antes de a chamada retornar, o que mantém a ordem entre chamadas
sucessivas. Conduza um iterador preguiçoso ou ilimitado a partir da sua própria thread se precisar
ler respostas enquanto ele ainda está produzindo.

## Recebendo mensagens

### receiveMessages()

```java
public Iterator<Message> receiveMessages()
```

Obtém um iterador sobre todas as mensagens (contínuo).

**Segurança entre threads**: thread-safe, mas as mensagens são distribuídas entre vários iteradores

**Retorna**: `Iterator<Message>`

**Lança** (em `hasNext()`): `ClaudeSDKException` causada por
`InterruptedException` se a thread que espera for interrompida, com a flag de interrupção
restaurada (desde a 0.2.6; antes, uma interrupção encerrava o stream como se ele estivesse
completo)

### receiveResponse()

```java
public Iterable<Message> receiveResponse()
```

Obtém as mensagens até o próximo ResultMessage (fecha automaticamente).

**Segurança entre threads**: thread-safe

**Retorna**: `Iterable<Message>`

**Lança**: assim como `receiveMessages()`, `ClaudeSDKException` causada por
`InterruptedException` se a thread que espera for interrompida, com a flag de interrupção
restaurada

Sem `waitForBackgroundAgents`, a última mensagem é sempre um `ResultMessage`.
`disconnect()` (de dentro do corpo do loop ou de outra thread) encerra a resposta mais cedo
e sem erro, possivelmente antes de qualquer `ResultMessage`.

#### Aguardando subagentes em segundo plano

Desde a 0.2.9, com `ClaudeAgentOptions.builder().waitForBackgroundAgents(true)`,
`receiveResponse()` continua lendo depois de um `ResultMessage` enquanto o Claude Code
informa que ainda está ocupado, por exemplo porque um subagente que ele iniciou em segundo
plano está em execução. Os turnos que o Claude executa quando esse trabalho termina também
são entregues, `ResultMessage` incluído, até que o Claude Code informe que está ocioso. Uma
resposta pode então conter vários objetos `ResultMessage` e pode terminar em outro tipo de
mensagem; após um `interrupt()` entre turnos, pode não conter nenhum.

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
        .waitForBackgroundAgents(true)
        .build();

try (ClaudeSDKClient client = new ClaudeSDKClient(options)) {
    client.connect();
    client.query("Start a background agent to survey the repo, then summarize.");
    for (Message msg : client.receiveResponse()) {
        if (msg instanceof ResultMessage result) {
            System.out.println("Turn done: " + result.result());
        }
    }
}   // the background agent's follow-up turn was read before close()
```

A espera termina:

- quando o Claude Code informa que está ocioso após um resultado;
- quando você envia outro prompt depois que a resposta ao seu chegou (os turnos desse
  prompt ficam para a próxima chamada ler);
- no fim do stream, ou quando o cliente se desconecta;
- quando `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` se passa entre turnos sem que um novo
  turno comece. O valor é em milissegundos, lido do `env` das opções e depois do ambiente
  do processo; o padrão é 10 minutos e `0` significa nenhum limite. Não há limite algum
  enquanto um subagente ou workflow em segundo plano cujo início o SDK observou ainda estiver
  em execução, e o relógio fica parado enquanto o Claude espera o seu callback `canUseTool`
  (estado de sessão `requires_action`).

Ela não aguarda um comando de shell em segundo plano (`Bash` com `run_in_background`): o
Claude Code não conta um deles como algo que o mantém ocupado. A opção requer o Claude Code
2.1.284 ou posterior e não tem efeito quando `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` ou
`CLAUDE_CODE_SDK_READS_SESSION_STATE=0` está definido; `receiveResponse()` então para no
primeiro resultado, como antes. Para associar resultados a prompts, todo prompt que o cliente
escreve recebe um `uuid` (um `uuid` de string não vazia que você define em uma mensagem
enviada por streaming é mantido). Os quadros de estado de sessão dos quais ela depende nunca
são entregues por `receiveMessages()`. `ClaudeSDK.query()` ignora a opção. Veja
[Aguardando subagentes em segundo plano](./feature-interactive-conversations.md#aguardando-subagentes-em-segundo-plano).

## Métodos de controle

### interrupt()

```java
public void interrupt()
```

Interrompe a execução atual.

**Segurança entre threads**: thread-safe

### setModel(String model)

```java
public void setModel(String model)
```

Troca o modelo de IA.

**Parâmetros**: `model` — nome ou alias do modelo (por exemplo, `"claude-sonnet-5"`, `"haiku"`), ou `null` para o padrão. O CLI valida IDs completos de modelo junto à API, então um ID descontinuado falha; um alias é mapeado para um modelo atual.

### setPermissionMode(PermissionMode mode)

```java
public void setPermissionMode(PermissionMode mode)
```

Muda o modo de permissão.

**Parâmetros**: `mode` — novo modo de permissão

### rewindFiles(String userMessageId)

```java
public void rewindFiles(String userMessageId)
```

Restaura os arquivos rastreados ao estado em que estavam em uma mensagem de usuário.

Requer `enableFileCheckpointing(true)` para rastrear as alterações de arquivos, e
`extraArgs(Map.of("replay-user-messages", ""))` para que os objetos `UserMessage` do fluxo
carreguem o `uuid` para o qual reverter.

**Parâmetros**: `userMessageId` — UUID da mensagem de usuário para a qual voltar

### getMcpStatus()

```java
public McpStatusResponse getMcpStatus()
```

Obtém o status de conexão dos servidores MCP.

**Retorna**: `McpStatusResponse` — seu `mcpServers()` lista um `McpServerStatus` por servidor

### reconnectMcpServer(String serverName)

```java
public void reconnectMcpServer(String serverName)
```

Tenta novamente conectar a um servidor MCP que falhou ao conectar ou foi desconectado.

### toggleMcpServer(String serverName, boolean enabled)

```java
public void toggleMcpServer(String serverName, boolean enabled)
```

Habilita ou desabilita um servidor MCP. Desabilitar o desconecta e remove suas ferramentas do
conjunto disponível; habilitar o reconecta e torna as ferramentas disponíveis novamente.

### stopTask(String taskId)

```java
public void stopTask(String taskId)
```

Interrompe uma tarefa em segundo plano em execução.

**Parâmetros**: `taskId` — o ID da tarefa vindo de um `TaskStartedMessage`

Depois que este método retorna, o CLI informa o fim da tarefa como um `TaskUpdatedMessage`
cujo status é terminal (`"killed"` para uma tarefa interrompida). Um `TaskNotificationMessage`
com status `"stopped"` pode vir em seguida, mas às vezes é suprimido, então trate um status
terminal em qualquer uma das duas mensagens como o fim (veja
`TaskUpdatedMessage.TERMINAL_TASK_STATUSES`).

### getContextUsage()

```java
public ContextUsageResponse getContextUsage()
```

Obtém um detalhamento do uso atual da janela de contexto por categoria.

Retorna os mesmos dados mostrados pelo comando `/context` no CLI, incluindo contagem de tokens por
categoria, uso total e detalhamentos de ferramentas MCP, arquivos de memória e agentes.

**Retorna**: `ContextUsageResponse` com os campos:
- `categories` — lista de `ContextUsageCategory` (name, tokens, color)
- `totalTokens` — total de tokens na janela de contexto
- `maxTokens` — limite efetivo de contexto
- `percentage` — percentual de contexto usado (0-100)
- `model` — nome do modelo
- Além de campos opcionais: `autoCompactThreshold`, `memoryFiles`, `mcpTools`, `agents` etc.

**Lança**: `CLIConnectionException` se não estiver conectado

### getServerInfo()

```java
public Map<String, Object> getServerInfo()
```

Obtém as informações de inicialização do servidor: comandos disponíveis, estilos de saída e
capacidades do servidor.

**Retorna**: `Map<String, Object>` — as informações da resposta de `initialize`.
Um mapa vazio quando a resposta não tem corpo (desde a 0.2.6; antes era
`null`)

## Segurança entre threads

- **connect()**: thread-safe, serializado com `disconnect()` e `close()`
- **métodos de envio**: thread-safe
- **métodos de recebimento**: thread-safe, mas compartilham a fila
- **métodos de controle**: thread-safe
- **close()**: thread-safe, idempotente

## Gerenciamento de recursos

Use sempre try-with-resources:

```java
try (ClaudeSDKClient client = ClaudeSDK.createClient()) {
    // Use client
}
```

## Veja também
- [Guia de conversas interativas](./feature-interactive-conversations.md)
