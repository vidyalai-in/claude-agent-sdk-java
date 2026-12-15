# Visão geral da arquitetura

Este documento apresenta um panorama completo da arquitetura, dos padrões de design e da estrutura
interna do Claude Agent SDK for Java.

> **Sobre esta tradução**: a documentação em inglês é a única autoritativa. Esta tradução pode estar desatualizada em relação ao [original em inglês](../architecture.md); em caso de divergência, o inglês prevalece. Os blocos de código e os diagramas são mantidos idênticos ao original e não foram traduzidos.

## Sumário
- [Arquitetura de alto nível](#arquitetura-de-alto-nível)
- [Componentes centrais](#componentes-centrais)
- [Padrões de design](#padrões-de-design)
- [Fluxo de dados](#fluxo-de-dados)
- [Modelo de concorrência](#modelo-de-concorrência)
- [Sistema de tipos](#sistema-de-tipos)
- [Dependências](#dependências)

## Arquitetura de alto nível

O SDK segue uma arquitetura em camadas com separação clara de responsabilidades:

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

## Componentes centrais

### 1. Camada de API pública

#### ClaudeSDK (fachada)
- **Propósito**: fachada estática para consultas simples e sem estado
- **Caso de uso**: perguntas avulsas, processamento em lote, operações "dispare e esqueça"
- **Métodos principais**:
  - `query(String prompt)` — consulta simples com os padrões
  - `query(String prompt, ClaudeAgentOptions options)` — consulta com opções próprias
  - `query(Iterator<Map> stream, ClaudeAgentOptions options)` — consulta por streaming
  - `queryForText()` / `queryForResult()` — métodos de conveniência
  - `createClient()` — método de fábrica de ClaudeSDKClient
  - `createSdkMcpServer()` — fábrica de servidores MCP

**Padrão de design**: Facade + Factory

#### ClaudeSDKClient
- **Propósito**: client interativo e com estado para conversas de múltiplos turnos
- **Caso de uso**: interfaces de chat, interações estilo REPL, sessões de longa duração
- **Métodos principais**:
  - `connect()` — estabelece a conexão
  - `sendMessage()` / `query()` — envia mensagens
  - `receiveMessages()` / `receiveResponse()` — recebe mensagens. Com `waitForBackgroundAgents(true)` (desde a 0.2.9), `receiveResponse()` retorna um `UntilIdleIterator` que continua lendo depois de um `ResultMessage` até o CLI informar `idle` (veja [Lendo até ficar ocioso](#lendo-até-ficar-ocioso-waitforbackgroundagents))
  - Métodos de controle: `interrupt()`, `setModel()`, `setPermissionMode()` etc.
  - `disconnect()` / `close()` de dentro de um loop de recebimento encerram esse loop sem erro
- **Segurança entre threads**: parcialmente thread-safe, com garantias documentadas. `connect()`, `disconnect()` e `close()` são serializados por um único lock de ciclo de vida (desde a 0.2.6); um `close()` que chega durante `connect()` faz a conexão liberar tudo e lançar `IllegalStateException`
- **Gerenciamento de recursos**: implementa AutoCloseable para a limpeza correta

**Padrão de design**: Builder + gerenciamento de recursos (try-with-resources)

### 2. Camada de configuração

#### ClaudeAgentOptions
- **Propósito**: objeto de configuração imutável usando o padrão builder
- **Recursos**:
  - Mais de 30 opções de configuração
  - API com segurança de tipos usando enums e interfaces seladas
  - Builder fluente, com `toBuilder()` para modificações
- **Principais áreas de configuração**:
  - Ferramentas: `tools()`, `allowedTools()`, `disallowedTools()`
  - Permissões: `permissionMode()`, `canUseTool()`
  - Sessões: `continueConversation()`, `resume()`, `forkSession()`, `sessionStore()`, `loadTimeoutMs()`
  - Limites: `maxTurns()`, `maxBudgetUsd()`, `maxThinkingTokens()`
  - Modelo: `model()`, `fallbackModel()`, `betas()`
  - Ambiente: `cwd()`, `env()`, `cliPath()`
  - Hooks: `hooks()`
  - MCP: `mcpServers()`
  - Agentes: `agents()` (enviados pela requisição initialize via stdin, sem limite de tamanho)
  - Prompt de sistema: `systemPrompt()` — string, `SystemPromptPreset`, `SystemPromptCustom` ou `SystemPromptFile`
  - Avançado: `sandbox()` (mesclado chave por chave no bloco `sandbox` de `settings` desde a 0.2.9), `outputFormat()`, `enableFileCheckpointing()`, `forwardSubagentText()`, `verbatimPrompts()`, `askWhenAutoModeCannotCheck()`, `waitForBackgroundAgents()`

**Padrão de design**: Builder + objeto imutável

### 3. Camada de protocolo e controle

#### QueryHandler
- **Propósito**: gerencia o protocolo de controle bidirecional sobre o Transport
- **Responsabilidades**:
  - Roteamento de requisições/respostas de controle
  - Callbacks de hook
  - Callbacks de permissão de ferramentas
  - Streaming de mensagens
  - Handshake de inicialização (inclui hooks, definições de agente, `excludeDynamicSections`, `systemPromptSnapshot`, a lista de skills permitidas, `forwardSubagentText` e, desde a 0.2.9, `askWhenAutoModeCannotCheck`, enviado apenas quando true)
  - **Marcação de prompts**: com `verbatimPrompts`, toda mensagem de usuário que o `streamInput()` escreve recebe `client_composed: true` (`stampUserMessage`, que copia em vez de modificar); o `ClaudeSDKClient` marca as próprias escritas da mesma forma
  - **Acompanhamento de prompts** (desde a 0.2.9, apenas com `readUntilIdle`, ou seja, `waitForBackgroundAgents`): `trackPrompt()` dá a toda mensagem de usuário um `uuid` (mantendo um de string não vazia que quem chama tenha definido, em uma cópia) e o registra como não respondido até que um resultado o responda; veja [Lendo até ficar ocioso](#lendo-até-ficar-ocioso-waitforbackgroundagents)
  - **Acompanhamento do fim da execução**: decide quando o stdin pode ser fechado a partir dos quadros `session_state_changed` do CLI, do livro-razão de tarefas em voo e de um teto entre turnos, e descarta os quadros de estado `sdk_host_only` que o SDK solicitou, a menos que `readUntilIdle` os mantenha para `receiveResponse()` (veja [Ciclo de vida do stdin](#ciclo-de-vida-do-stdin-e-o-fim-de-uma-execução))
  - **Respostas de permissão**: passa `autoModeUnchecked` ao contexto do `canUseTool` (true apenas para um `true` JSON na requisição, lido pelo `StrictBooleanDeserializer`) e, desde a 0.2.9, envia um `PermissionResultDeny` cuja mensagem é nula, vazia ou só espaços como `"Permission to use <tool> has been denied."`, porque o CLI pode colocar a mensagem em um resultado de ferramenta de erro e a API recusa um vazio
  - Gerenciamento do ciclo de vida dos servidores MCP
  - **Substituição por um erro acionável**: acompanha a carga útil do resultado de erro mais recente
    enquanto lê o fluxo; quando um `ProcessException` vem depois de um resultado com `is_error=true`,
    ele é substituído por uma `ResultException` que carrega essa carga útil e a mensagem
    `"Claude Code returned an error result: <text>"` (montada a partir do array `errors` do resultado,
    depois do texto `result`, depois de um `subtype` diferente de `success`, depois do status de erro
    da API) em vez do genérico `"Command failed with exit code N"`. É reiniciada a qualquer tráfego
    que não seja resultado nem `session_state_changed`. O objeto de exceção viaja no quadro sintético
    `{"type":"error"}`, então o iterador do consumidor o relança com tipo e carga útil intactos.
- **Segurança entre threads**: totalmente thread-safe com operações atômicas e sincronização
- **Principais recursos**:
  - Protocolo de controle assíncrono com CompletableFuture
  - Geração e acompanhamento de IDs de requisição
  - Fila de mensagens limitada (`maxMsgQSize`, padrão 1000) com **contrapressão**: quando está cheia, o leitor espera o consumidor em vez de descartar a mensagem, como faz o envio com await do SDK Python. Antes da 0.2.6, uma mensagem que esperasse 5 segundos era descartada. O fim do fluxo e qualquer erro são registrados como estado terminal, então uma fila cheia pode atrasá-los, mas nunca perdê-los, e um iterador criado depois ainda os vê
  - O limite é **flexível**: enquanto uma requisição de controle de saída espera seu `control_response`, o leitor continua lendo além dele, já que a resposta vem pelo mesmo stdout. Uma chamada de controle feita por uma thread que não está drenando mensagens, portanto, não pode expirar atrás de uma fila cheia. A fila continua sendo uma única FIFO, então a ordem não muda. Relatórios `MirrorErrorMessage` também entram na fila além do limite
  - **Interrupções**: um consumidor interrompido enquanto espera em `hasNext()` recebe uma `ClaudeSDKException` causada pela `InterruptedException`, com a flag restaurada, e não um fim normal de fluxo. O `close()` limpa a flag enquanto roda e a define de novo ao retornar, então quem chama interrompido ainda fecha de forma ordenada
  - **Fechando a partir de um callback**: `close()` chamado de um callback `canUseTool`, de hook ou MCP do SDK cancela a requisição que esse callback atende (ela nunca é respondida), mas não interrompe nem espera pela thread que fecha
  - Thread leitora em segundo plano (virtual no Java 21+)
  - Executor de controle para callbacks assíncronos
  - **Tempos limite**: uma requisição de controle *de saída* (do SDK para o CLI, como `interrupt`, `setModel` ou `setPermissionMode`) mantém seu prazo de 60 segundos; `initialize` tem o próprio, definido por `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT`. Requisições *de entrada* (`canUseTool`, callbacks de hook, chamadas MCP do SDK) não têm prazo do lado do SDK desde a 0.2.6, como no SDK Python; elas terminam quando o callback responde, em um `control_cancel_request` ou em `close()`. O CLI aplica o `timeout` do próprio matcher de hook
  - **Respostas de controle tolerantes**: um `control_response` sem um `request_id` conhecido é ignorado, qualquer `subtype` diferente de `"error"` conta como sucesso, e um corpo de sucesso que não é um objeto é lido como vazio, de modo que um quadro malformado não consegue mais matar o leitor
  - **Esperas do espelho de transcrição**: a gravação antes de cada `result`, no fim do fluxo e ao fechar é aguardada sem teto externo (antes da 0.2.6 era cortada em 5 s), de modo que o store já guarda o turno quando o consumidor vê seu resultado, e qualquer `MirrorErrorMessage` do turno chega antes do seu `ResultMessage`. Desde a 0.2.7, o leitor não espera a gravação anterior ao resultado: o resultado e as mensagens depois dele ficam retidos em segmentos ordenados, cada um liberado quando sua gravação termina, enquanto os quadros de controle continuam fluindo. Os erros de espelhamento são roteados pelo número da drenagem (`MirrorErrorSink`) para o segmento cujo resultado eles precedem. As mensagens retidas contam para o limite flexível da fila e, enquanto houver alguma retida, o leitor para num teto rígido de quatro vezes `maxMsgQSize`, mesmo com uma requisição de controle pendente (sem nada retido não há teto, pois o consumidor pode drenar). O fim do fluxo só é publicado depois de todos os segmentos retidos e da gravação final. O próprio batcher limita cada gravação; veja [TranscriptMirrorBatcher](#transcriptmirrorbatcher-interno)

**Padrão de design**: requisição/resposta assíncrona + Observer (para hooks)

#### MessageParser
- **Propósito**: interpretar as mensagens JSON do CLI e convertê-las em objetos Message tipados
- **Recursos**:
  - Análise JSON baseada em Jackson
  - Suporte a todos os tipos de mensagem (user, assistant, system, result, stream_event)
  - Análise de blocos de conteúdo (text, thinking, tool_use, tool_result)
  - Tratamento de erros e validação
  - Campos opcionais tolerantes (desde a 0.2.6): um `null` explícito ou um campo opcional com tipo errado, ou um `type` que não é string, não faz mais o quadro falhar. Valores recebidos que os campos tipados não comportam continuam legíveis (`UserMessage.toolUseResultRaw()`, `AssistantMessage.errorRaw()`, `TaskNotificationMessage.statusValue()`)

**Padrão de design**: Parser + Factory

### 4. Camada de transporte

#### Interface Transport
- **Propósito**: camada de E/S abstrata para a comunicação com o Claude Code
- **Implementação padrão**: SubprocessCLITransport
- **Implementações próprias**: permitem conexões remotas ao Claude Code
- **Métodos principais**:
  - `connect()` — estabelece a conexão
  - `write(String data)` — envia dados
  - `readMessages()` — recebe mensagens como iterador
  - `endInput()` — fecha o fluxo de entrada
  - `isReady()` — verifica o estado da conexão
  - `close()` — libera recursos

**Padrão de design**: Strategy + Template Method

#### SubprocessCLITransport
- **Propósito**: transporte padrão que usa um subprocesso para o CLI do Claude Code
- **Recursos**:
  - Gerencia o ciclo de vida do subprocesso do CLI
  - Comunicação por stdin/stdout
  - Leitura com buffer e limites configuráveis
  - Delimitação do stdout NDJSON apenas em `\n`: uma linha completa que começa com `{` mas não é exatamente um objeto JSON lança `CLIJSONDecodeException`; as demais linhas que não são JSON são ignoradas (veja [Camada de transporte → Delimitação de linhas](./feature-transport-layer.md#delimitação-de-linhas-e-contrapressão-026))
  - O stderr só é redirecionado quando há um `stderrCallback`; caso contrário, é herdado da JVM. As linhas redirecionadas são delimitadas como o SDK Python as delimita, com isolamento de exceções por linha (um callback que lança não mata o laço de leitura)
  - Falhas ao iniciar o processo: apenas um executável ausente é `CLINotFoundException`; qualquer outra falha é `CLIConnectionException` com a causa encadeada
  - `close()` com tempo limitado: 5 s para o lock de escrita, 5 s para o CLI sair após o EOF no stdin, SIGTERM e depois 5 s, SIGKILL e depois 5 s. Uma interrupção não encurta nenhuma etapa: quem chama interrompido ainda envia o EOF no stdin e aguarda o período de tolerância, e a flag é definida de novo ao retornar. Desde a 0.2.9, um CLI ainda vivo após o período de tolerância recebe um `WARNING` antes do SIGTERM (`stoppedRunningCliWarning`): ele informa o pid e o período de tolerância, diz que trabalho não concluído, como uma resposta, um subagente ou um comando de shell em segundo plano, foi perdido, e indica ler `ClaudeSDK.query()` até o fim ou `waitForBackgroundAgents(true)`. O fallback para SIGKILL é registrado em `FINE`
  - **Forma dos argumentos** (desde a 0.2.9): todo valor de opção sai como um único argumento `--flag=value` (`flagWithValue`), de modo que um valor que começa com hífens (um prompt de sistema, um nome de modelo, um diretório) nunca é lido como uma flag própria; apenas os valores fixos `stream-json` continuam separados. As exceções são de dois argumentos de propósito: `--settings` (o Claude Code 2.0.69 e anteriores ignoram `--settings=<value>`; um valor que começa com `-` só pode ser um caminho e recebe o prefixo `./`), o JSON de `--mcp-config` montado a partir de um mapa de servidores, e um `mcpServers` `String`/`Path` ou um valor de `extraArgs` que não começa com `-` (`flagAndValue`; `extraArgs` pode nomear uma flag declarada sem valor, e o CLI rejeita `--flag=value` para essas). Um valor nulo para uma flag que precisa de um (`SystemPromptCustom.prompt`, `SystemPromptFile.path`, um caminho de plugin) lança `CLIConnectionException` nomeando a flag
  - **Mesclagem do sandbox** (desde a 0.2.9): com `sandbox` definido, a opção é mesclada chave por chave sobre o bloco `sandbox` de `settings` (`mergeSandboxSettings`), em vez de substituí-lo. Objetos aninhados são mesclados, exceto `ripgrep` e `network.tlsTerminate`, que são substituídos por inteiro; `filesystem.denyRead`, `filesystem.denyWrite`, `network.deniedDomains`, `credentials.files` e `credentials.envVars` são combinados (entradas de settings primeiro, strings repetidas descartadas); qualquer outra chave que a opção define prevalece. `filesystem.disabled: true` e as portas de proxy de `settings` são descartados quando desfariam a opção. A entrada `"settings"` de `extraArgs` substitui um `settings` nulo e, nesse caso, nunca é enviada como uma segunda flag `--settings`
  - `--continue` só é enviado sem um `sessionStore` (desde a 0.2.9): com um, uma sessão que o store tem já foi reescrita para `--resume` pelo [SessionResume](#sessionresume-interno), e um store sem nada para continuar inicia uma sessão nova, em vez de o CLI continuar uma transcrição local que o store nunca viu
  - Limpeza automática do processo
  - **Shutdown hook da JVM**: um `ConcurrentHashMap.newKeySet()` estático acompanha cada `Process`
    criado; um `Runtime.addShutdownHook` registrado na inicialização da classe chama `destroy()` em
    cada filho vivo, para que subprocessos `claude` perdidos não vazem quando a JVM pai sai antes de
    `close()`. Espelha o handler `atexit` do SDK Python.
- **Detalhes de implementação**:
  - Usa ProcessBuilder para gerenciar o subprocesso
  - Thread dedicada para ler o stdout (virtual no Java 21+)
  - BufferedReader com análise por linha
  - Jackson para serialização/desserialização JSON

**Padrão de design**: gerenciamento de subprocesso + E/S com buffer

### 5. Suporte a MCP (Model Context Protocol)

#### SdkMcpServer
- **Propósito**: servidor MCP in-process para ferramentas próprias
- **Vantagens sobre servidores externos**:
  - Sem sobrecarga de IPC (mesmo processo)
  - Implantação mais simples
  - Depuração mais fácil
  - Acesso direto ao estado da aplicação
- **Recursos**:
  - Registro e execução de ferramentas
  - Geração automática de schema a partir de anotações @Tool
  - Execução assíncrona baseada em CompletableFuture
  - Informações do servidor e negociação de versão no `initialize` entre
    `2025-11-25` / `2025-06-18` / `2024-11-05`
  - Schemas tipados de parâmetros `@Tool` (`ToolSchemas`): um único vínculo por tipo Java define tanto
    o schema publicado quanto a conversão do argumento, então um schema nunca admite argumentos que o
    método não possa receber
  - Uma sessão por conexão (`openSession()`): ferramentas e schemas são compartilhados, enquanto as
    chamadas em andamento, seu cancelamento e o `close()` são por cliente
  - Mensagens do protocolo MCP (`initialize`, `ping`, `tools/list`, `tools/call`)
  - Validação de argumentos contra o `inputSchema` de cada ferramenta, compilado uma vez quando o
    servidor é construído
  - Cancelamento: `notifications/cancelled` resolve a chamada pendente e sinaliza o handler
- **Classificação de mensagens**: um `method` com `id` é uma requisição e é respondido; um `method` sem
  `id` é uma notificação e *nunca* é respondido, como o JSON-RPC exige — em vez disso, a requisição de
  controle que a envolve é confirmada. Uma mensagem sem `method` é uma resposta, ou lixo, e é
  ignorada: este servidor não envia requisições ao CLI, então nada que chegue por esse caminho é dele
  para casar.
- **Classificação de falhas**: tudo o que um `tools/call` pode encontrar é um *erro de execução de
  ferramenta* — um resultado com `isError: true` — inclusive uma ferramenta desconhecida, um argumento
  inválido perante o schema e um handler que lançou. Um erro de JSON-RPC fica reservado ao que um
  *modelo* nunca causa e nunca vê: um método não implementado (`-32601`), `params` malformados
  (`-32602`) e uma chamada que o CLI cancelou (`-32800`). Um resultado com `isError` chega ao modelo
  como saída de ferramenta que ele pode ler e corrigir; um erro de JSON-RPC diz que a requisição não
  pôde sequer ser processada.
- **Validação que falha fechando**: cada `inputSchema` é conferido contra a meta-schema do seu próprio
  dialeto na construção, e uma ferramenta cujo schema não passe é registrada e fica impossível de
  chamar. Caso contrário, o validador aceitaria um schema malformado e validaria errado contra ele —
  `{"type": "bogus"}` não casa com nada, `"properties": "a string"` é ignorado — de modo que um
  handler rodaria com argumentos que ninguém conferiu, ou toda chamada falharia citando a coisa
  errada.

#### McpMessageHandler
- **Propósito**: é a costura que o `McpSdkServerConfig` de fato guarda, para que uma aplicação possa
  servir MCP por conta própria — recursos, prompts, completions, ou um adaptador sobre uma biblioteca
  MCP de terceiros — em vez de usar o `SdkMcpServer`.
- **Contrato**: `handleMessage` devolve a resposta JSON-RPC de uma requisição e `null` para tudo que
  não espera resposta. `close()` significa "a conexão que usava você vai embora", não "desligue": um
  handler pode servir mais de um cliente, então precisa ser idempotente e continuar utilizável.
- **Sessões por cliente**: cada cliente chama `openSession()` uma vez por servidor quando inicia,
  roteia as mensagens desse servidor para o handler devolvido e fecha esse handler quando encerra. O
  padrão devolve `this`; o `SdkMcpServer` devolve uma sessão nova, então clientes concorrentes que
  compartilham um servidor não colidem em ids de JSON-RPC, não cancelam as chamadas uns dos outros nem
  fazem as chamadas uns dos outros falharem ao fechar.

#### ToolCallContext
- **Propósito**: deixa uma ferramenta em execução perceber que sua chamada foi cancelada.
- **Por que precisa existir**: `CompletableFuture.cancel(true)` não interrompe uma tarefa em execução —
  ele completa o future e deixa o trabalho seguir. Sem um sinal explícito, cancelar interromperia a
  *espera*, mas não o *trabalho*, e uma ferramenta com efeitos colaterais continuaria a aplicá-los
  depois de o CLI ter desistido.

#### SdkMcpTool
- **Propósito**: invólucro de definição e execução de ferramenta
- **Formas de criação**:
  - `SdkMcpTool.create()` — criação programática
  - Anotação `@Tool` — criação declarativa
- **Recursos**:
  - Parâmetro de tipo genérico para a entrada
  - Execução assíncrona baseada em CompletableFuture
  - JSON Schema para validação da entrada
  - Extração automática de parâmetros

**Padrão de design**: Command + Factory + processamento de anotações

### 6. Subsistema SessionStore

#### SessionStore (protocolo do adaptador)
- **Propósito**: espelhar transcrições de sessão para armazenamento externo (S3, Postgres, Redis,
  back-ends próprios) para que as sessões durem além do disco local e possam ser retomadas em
  qualquer host.
- **Métodos obrigatórios**: `append(SessionKey, List<SessionStoreEntry>)`, `load(SessionKey)`.
- **Métodos opcionais** (com sondas de capacidade `implements*()`): `listSessions`,
  `listSessionSummaries`, `delete`, `listSubkeys`.
- **API síncrona + assíncrona**: todo método tem uma variante `*Async` (`CompletableFuture`).
  Adaptadores com clientes não bloqueantes nativos (AWS SDK v2 async, R2DBC, Lettuce reactive)
  sobrescrevem os `*Async` diretamente para evitar um salto de thread. O executor padrão é
  configurado por `SessionStoreExecutor` (uma thread por tarefa; virtual no Java 21+, threads de
  plataforma daemon caso contrário).

**Padrão de design**: Adapter + negociação de capacidades + API dupla (síncrona/assíncrona)

#### TranscriptMirrorBatcher (interno)
- **Propósito**: acumular os quadros `transcript_mirror` que o CLI emite no stdout e gravá-los em
  `store.appendAsync(...)`.
- **Comportamentos principais**:
  - Limiares de gravação imediata: `MAX_PENDING_ENTRIES=500`, `MAX_PENDING_BYTES=1 MiB`.
  - Gravação explícita antes de cada mensagem `result` e no fim do fluxo / ao fechar.
  - Agrupa quadros por `filePath`, para que cada arquivo único receba uma chamada `append` por
    gravação.
  - Retentativa limitada: `MIRROR_APPEND_MAX_ATTEMPTS=3` tentativas com recuo `[200ms, 800ms]`. Tempos
    limite não são repetidos (a chamada em voo ainda pode chegar).
  - Esvaziamentos estritamente FIFO: cada esvaziamento é encadeado atrás de todos os anteriores, então
    esvaziamentos eager e gravações explícitas fazem append na ordem de enfileiramento.
  - Conclusão limitada: `flush()` e `close()` sempre concluem dentro de `flushTimeoutMs()` (tempo limite
    do append × tentativas + recuo, 181 000 ms por padrão); passado esse tempo, o future conclui de
    qualquer forma e o esvaziamento continua em segundo plano.
  - Quadros cujo caminho cai fora do `projectsDir` configurado são descartados com um aviso.
  - Falhas aparecem como `MirrorErrorMessage` no fluxo do consumidor — nunca bloqueiam a conversa.

**Padrão de design**: buffer produtor-consumidor + retentativa com recuo exponencial

#### SessionResume (interno)
- **Propósito**: materializar uma sessão armazenada em um `CLAUDE_CONFIG_DIR` temporário para que o
  subprocesso do CLI possa retomar a partir do disco local.
- **Fluxo**:
  1. Carrega as entradas via `store.loadAsync()` (ou escolhe a sessão não lateral modificada mais
     recentemente, no caso de `continueConversation`). Quando o store não tem nada para retomar ou
     continuar, nada é materializado; desde a 0.2.9, o transporte então omite `--continue`, de modo
     que `continueConversation` inicia uma sessão nova.
  2. Escreve o JSONL num diretório temporário organizado como `~/.claude/`.
  3. Copia `.credentials.json` (com `refreshToken` removido para impedir consumo de token a partir do
     diretório temporário) e `.claude.json`. No macOS, quando nenhum `CLAUDE_CONFIG_DIR`,
     `ANTHROPIC_API_KEY` ou `CLAUDE_CODE_OAUTH_TOKEN` está definido, o login é lido do Keychain
     (`security find-generic-password`), como no SDK Python. Essa cópia é o que os CLIs anteriores a
     `CLAUDE_SECURESTORAGE_CONFIG_DIR` usam como alternativa.
  4. Materializa transcrições de subagente e arquivos laterais `.meta.json` quando o store implementa
     `listSubkeys`.
  5. Cria o CLI com `CLAUDE_CONFIG_DIR=<temp dir>` (`applyMaterializedOptions`, que também define
     `resume` e limpa `continueConversation`). Desde a 0.2.9, também define
     `CLAUDE_SECURESTORAGE_CONFIG_DIR`, para que o CLI procure seu login no armazenamento de
     credenciais do sistema operacional sob o diretório de configuração de quem chama, e não sob o
     temporário. Precedência: um `CLAUDE_SECURESTORAGE_CONFIG_DIR` em `options.env` é mantido como
     está; caso contrário, é usado um `CLAUDE_CONFIG_DIR` em `options.env` (`""` se o valor for
     nulo); caso contrário, um `CLAUDE_SECURESTORAGE_CONFIG_DIR` herdado é deixado passar; caso
     contrário, é usado o `CLAUDE_CONFIG_DIR` herdado, ou `""` (a entrada padrão) quando ele não está
     definido. Uma variável em `options.env` vence uma herdada, então um valor herdado não consegue
     selecionar o login de outra conta.
  6. Limpa ao desconectar, com nova tentativa em travas transitórias de antivírus/indexador do
     Windows.

**Padrão de design**: visão materializada + limpeza com retentativa

#### SessionStoreValidation (interno)
- **Propósito**: verificações prévias das opções antes de criar o subprocesso. Rejeita combinações
  inválidas com `IllegalArgumentException`:
  - `continueConversation + sessionStore` exige `store.implementsListSessions()`.
  - `sessionStore + enableFileCheckpointing` é rejeitado (checkpoints são só locais).

**Padrão de design**: validação que falha cedo

#### SessionStoreConformance (auxiliar público de teste)
- **Localização**: `in.vidyalai.claude.sdk.testing.SessionStoreConformance`
- **Propósito**: suíte de testes de comportamento com 14 contratos, independente de framework, para
  adaptadores `SessionStore`. Usa `AssertionError` puro, então funciona em qualquer framework de teste
  (JUnit, TestNG, Spock, `main` comum).

**Padrão de design**: teste de contrato

## Padrões de design

### 1. Interfaces seladas (casamento de padrões)
Usadas amplamente para um tratamento de mensagens com segurança de tipos:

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

**Benefícios**:
- Casamento de padrões exaustivo em tempo de compilação
- Não é preciso um caso default
- Segurança de tipos garantida
- Hierarquia de tipos clara

### 2. Padrão builder
Usado nos objetos de configuração:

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

**Benefícios**:
- Configuração legível
- Parâmetros opcionais
- Objetos imutáveis
- API encadeável

### 3. Padrão fachada
O ClaudeSDK oferece uma interface simplificada:

```java
// Simple facade
List<Message> messages = ClaudeSDK.query("Hello");

// Hides complexity of:
// - Transport creation
// - QueryHandler setup
// - Message parsing
// - Resource cleanup
```

**Benefícios**:
- API simples para os casos comuns
- Esconde a complexidade interna
- Ponto de entrada único

### 4. Threads virtuais (concorrência)
Aproveita o Project Loom para concorrência leve onde o runtime oferece isso.

O SDK compila para o Java 17, onde `Thread.ofVirtual()` não existe, então toda thread e todo executor
são criados por `internal.Threads`. Ele resolve os pontos de entrada do Java 21 por reflexão, uma
única vez, em method handles `static final`, e recai em threads de plataforma daemon nomeadas quando
eles não existem:

```java
// Background reader thread
Thread reader = Threads.start("ClaudeSDK-Reader-", () -> readLoop());

// Executor for control protocol
ExecutorService executor = Threads.newSingleThreadExecutor("ClaudeSDK-Reader-");
```

Os nomes das threads são idênticos nos dois caminhos, então os thread dumps se leem do mesmo jeito
independentemente do runtime. Defina `-Dclaude.sdk.virtualThreads=false` para forçar o caminho de
plataforma em qualquer JDK.

**Benefícios no Java 21+**:
- Threads leves (milhares são possíveis)
- E/S bloqueante sem esgotar o pool de threads
- Código assíncrono mais simples
- Melhor uso dos recursos

**No Java 17-20**: o mesmo código roda em threads de plataforma daemon. Os executores continuam
*ilimitados* em vez de virar pools fixos — o executor de controle do `QueryHandler` estaciona uma
thread durante toda a chamada de uma ferramenta MCP do SDK, e o cancelamento que a encerra chega como
uma tarefa separada, então um pool limitado entraria em deadlock. O custo é uma thread do sistema
operacional por requisição de controle em voo, em vez de uma virtual.

### 5. CompletableFuture (operações assíncronas)
Usado em callbacks assíncronos e no protocolo de controle:

```java
// Permission callback
CompletableFuture<PermissionResult> future =
    canUseTool.apply(toolName, input, context);

// Control protocol request/response
CompletableFuture<ControlResponse> response =
    sendControlRequest(request);
```

**Benefícios**:
- Operações não bloqueantes
- Cadeias assíncronas componíveis
- Tratamento de erros
- Suporte a tempo limite

## Fluxo de dados

### Fluxo de execução de uma consulta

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

### Fluxo do client interativo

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

### Fluxo de invocação de hooks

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

### Tratamento de falhas em requisições de controle

Toda `control_request` que chega é tratada na própria thread, submetida com
`ExecutorService.submit(...)` — cujo `Future` ninguém lê. Assim, um `Throwable` que escapasse do
handler desaparecia sem deixar rastro e, como o CLI bloqueia até receber a `control_response`
correspondente, a execução travava sem diagnóstico de nenhum dos lados.

Por isso o `handleControlRequest` captura `Throwable`, não `Exception`. Qualquer falha é registrada
(em `WARNING` para uma exceção comum, `SEVERE` para um `Error`) e respondida com uma resposta de
controle de erro, de modo que o CLI nunca fique esperando; um `Error` genuíno é então relançado em vez
de engolido. Uma requisição que chega sem um `request_id` recuperável só pode ser registrada, já que
não há a quem responder.

Isso não é teórico. Uma classe antiga compilada pela IDE, carregando um `Error` de "unresolved
compilation problem", fazia toda requisição de controle MCP do SDK travar em silêncio até que essa
captura fosse ampliada.

### Requisições de controle canceladas

O CLI pode abandonar uma requisição de controle que enviou, por exemplo quando um turno é
interrompido, enviando `control_cancel_request` com o mesmo `request_id`. O `QueryHandler` guarda
cada handler que submete em um mapa indexado por `request_id`; o handler remove a própria entrada
quando termina, então um cancelamento que chega atrasado, ou que cita um id desconhecido, não faz
nada. Ao receber um cancelamento, ele:

1. cancela o `CompletableFuture` que o callback do usuário retornou (hook, `canUseTool` ou a resposta
   do servidor MCP do SDK), para que o código composto sobre ele possa parar. Para uma chamada de
   ferramenta MCP do SDK, o `SdkMcpServer` reage a isso cancelando o `ToolCallContext` da chamada,
   como faz `notifications/cancelled`;
2. interrompe a thread do handler, o que também alcança um callback que bloqueia a própria thread; e
3. não escreve nenhuma `control_response`: o CLI já não está esperando por uma.

Uma requisição termina de exatamente uma forma, respondida ou cancelada, decidida por um único
compare-and-set. Um handler que perde a corrida descarta sua resposta, e um cancelamento que a perde
não faz nada, então um cancelamento nunca interrompe uma resposta no meio da escrita no stdin. Isso
corresponde ao SDK Python, que cancela a task do handler e pula a resposta.

O `close()` faz o mesmo para toda requisição de entrada ainda sendo respondida, de imediato, sem
responder a nenhuma delas. Antes da 0.2.6, ele esperava até 5 segundos por elas primeiro.

### Ciclo de vida do stdin e o fim de uma execução

> **O `controlExecutor` precisa continuar sendo uma thread por tarefa.** Uma chamada de ferramenta MCP
> do SDK estaciona sua thread de controle até a ferramenta responder, e o `notifications/cancelled`
> que a encerra chega como uma requisição de controle *separada*. Sob qualquer pool limitado, esse
> cancelamento ficaria na fila atrás justamente da chamada que ele existe para cancelar, e travaria.
> Nenhum teste pegaria isso — um pool fixo de dois passa em tudo.

Quando há hooks, servidores MCP do SDK ou um callback de permissão `canUseTool` registrados, o
protocolo de controle precisa do stdin aberto enquanto o CLI ainda puder fazer chamadas de volta,
então o `QueryHandler.streamInput()` espera **o fim da execução** antes de chamar
`transport.endInput()`. Os três são atendidos do mesmo jeito — o CLI escreve uma `control_request` e
bloqueia até o SDK escrever a `control_response` correspondente no stdin — então os três contam como
necessidades bidirecionais (`hasBidirectionalNeeds()`). Sem nenhum deles, o stdin é fechado assim que
os prompts são escritos. Fechar cedo demais não é inofensivo, e o fechamento também não pode
simplesmente ser adiado para `close()`: o CLI em modo stream-json sai **somente** com EOF no stdin,
então isso travaria um `query()` de uso único para sempre.

**Um stream que não escreve nenhum prompt** (desde a 0.2.9). Retomar uma sessão cuja chamada de
ferramenta um hook adiou não envia nenhum prompt: o CLI executa de novo a chamada adiada por conta
própria, e essa nova execução precisa dos hooks, do `canUseTool` e dos servidores MCP do SDK do app.
Assim, quando o `streamInput()` termina sem ter escrito nada, ele só espera se o CLI informar uma
execução em andamento (`cliHasRunUnderWay()`): o estado `session_state_changed` mais recente é
`running` ou `requires_action` ou, antes de qualquer quadro desse tipo ter sido lido, a resposta do
`initialize` tem `resumes_deferred_tool: true` ou um desses estados como seu `session_state`. Ele
então define `waitsWithoutPrompt`, o que permite que **qualquer** `idle` encerre a execução, já que
nenhum resultado para um prompt nosso vai chegar. Sem nenhuma execução informada, o stdin fecha
imediatamente, como antes. O Python também acrescenta `--await-initialize` automaticamente, mas
apenas para o CLI que ele empacota; o SDK Java não traz nenhum CLI e nunca o acrescenta, então quem
chama, no Claude Code 2.1.261 ou posterior, o passa como `extraArgs` `"await-initialize"` com valor
nulo.

A sutileza é que **um quadro `result` encerra um turno, não a execução**. Um subagente em segundo plano
continua rodando além dele e, quando termina, sua conclusão acorda o pai para um turno de
continuação. As requisições de hook, de permissão e de MCP do SDK desse turno também precisam do
stdin. Fechar cedo demais fazia essas requisições falharem com `"Stream closed"` e — de modo mais
silencioso — pulava hooks `PreToolUse`, então ferramentas embutidas rodavam sem nenhum callback e hooks
de bloqueio deixavam de bloquear.

O `QueryHandler` decide quando a execução acabou a partir de duas fontes.

**1. O estado da sessão informado pelo CLI (principal).** O transporte define
`CLAUDE_CODE_SDK_READS_SESSION_STATE=1` no processo do CLI (a menos que o `options.env` de quem chama
ou o ambiente herdado já a nomeie, com qualquer combinação de maiúsculas e minúsculas). Um CLI que a
respeita envia quadros `system` / `session_state_changed` marcados com `sdk_host_only: true`: ele
permanece `running` enquanto um agente em segundo plano estiver vivo ou sua conclusão ainda tiver
direito a um turno, `requires_action` enquanto espera pelo host, e informa `idle` quando nenhum turno
adicional é devido. O leitor acompanha o estado mais recente e **descarta os quadros marcados com
`sdk_host_only`** antes que cheguem ao consumidor, exceto com `readUntilIdle`
(`waitForBackgroundAgents`), em que eles permanecem na fila para `receiveResponse()` e apenas
`receiveMessages()` os ignora. Quadros não marcados — enviados porque quem chama
optou por recebê-los com `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS` — determinam o fim da execução da
mesma forma e são repassados.

**2. O livro-razão de tarefas (alternativa, e uma salvaguarda).** O `QueryHandler` mantém um
livro-razão de tarefas em voo, alimentado por quadros `system` de ciclo de vida de tarefa:

```
system: task_started (task_type ∈ DEFERRING_TASK_TYPES)  ─►  add task_id
system: task_notification                                ─►  remove task_id
system: task_updated (patch.status ∈ TERMINAL_TASK_STATUSES) ─► remove task_id
```

As regras de fim de execução, todas sob um único `runLock`:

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

Alguns hosts enviam `idle` logo *antes* do resultado; nesse caso, é o resultado que encerra a
execução. Um CLI que não envia estado algum (CLIs mais antigos, e o Claude Code 2.1.283, que ainda não
respeita `CLAUDE_CODE_SDK_READS_SESSION_STATE`) deixa o estado como `null`, de modo que o primeiro
resultado com o livro vazio encerra a execução — o comportamento anterior à 0.2.3.

**O teto de fim de execução.** O teto de espera em segundo plano do próprio CLI só começa a contar
depois que o stdin é fechado, então, sem um limite próprio, um trabalho que nunca termina manteria
`running` — e o stdin — aberto para sempre. Depois de um resultado com o CLI ainda informando
`running`, o `QueryHandler` inicia um temporizador em uma thread obtida de `Threads`; se nenhum novo
turno começar antes que ele desperte, ele encerra a execução. A duração é
`CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`, lida da forma como o CLI a verá — primeiro `options.env`,
depois o ambiente do processo —, em que `0` significa sem limite, qualquer valor que não seja um
inteiro não negativo recai no padrão do CLI de 600000 ms (10 minutos), e valores acima de
`Integer.MAX_VALUE` ms (~24,8 dias) são limitados a esse valor. O teto conta apenas a espera **entre**
turnos:

- Um quadro `assistant` ou `stream_event` da thread principal (`parent_tool_use_id == null`) indica um
  turno em andamento: o teto para, e a execução é reaberta mesmo que o teto já a tenha encerrado. As
  mensagens do próprio subagente **não** o param — elas são justamente o trabalho que ele limita.
- Um resultado o reinicia; o mesmo acontece com um `running` que chega depois de um resultado.
- `requires_action` o para até o `running` seguinte.
- Um agente rastreado que ainda esteja em voo quando o teto dispara não é interrompido; o teto
  recomeça quando o livro esvazia.

Cada temporizador carrega um número de geração, e limpar ou rearmar o teto incrementa esse número e
interrompe o temporizador, de modo que um temporizador que desperte atrasado desiste.

**Reabertura.** Encerrar a execução completa um `CompletableFuture`; um trabalho que o CLI assuma
depois disso (uma tarefa em segundo plano concluída que o desperta) coloca um novo no lugar, de modo
que quem ainda não começou a esperar — o `streamInput`, ainda escrevendo prompts — também espera pelo
novo trabalho. Cada prompt que o `streamInput` escreve tem direito a uma execução própria: antes de
escrevê-lo, a execução é reaberta e o "resultado recebido" é redefinido, então um prompt com várias
mensagens espera pela execução do seu *último* prompt, e não do primeiro. Depois que o stdin é
fechado, ou que o leitor termina, a execução é definitiva e permanece encerrada, e nenhum teto é
armado para quadros que chegam enquanto o CLI se encerra. Tanto `close()` quanto o bloco `finally` do
leitor encerram a execução, então quem espera nunca pode ficar travado.

Não há outro tempo limite para a espera. Antes, o Java também a limitava em
`CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` (60 s), o que interrompia qualquer agente em segundo plano que
rodasse por mais de um minuto; esse limite foi removido, e `CLAUDE_CODE_STREAM_CLOSE_TIMEOUT` agora só
define o tempo limite do `initialize`.

`DEFERRING_TASK_TYPES` é `{"local_agent", "local_workflow"}`. As exclusões são deliberadas, não
descuidos: shells em segundo plano (`local_bash`) e monitores rodam indefinidamente por projeto, e
teammates ficam `running` por toda a sua vida, então nenhum deles chega de forma confiável a um estado
terminal. Rastrear um deles seguraria o fechamento *para sempre* em vez de brevemente — e, sem saída do
processo, nem o `finally` do leitor rodaria. Qualquer coisa acrescentada a esse conjunto precisa ser um
tipo que termina de forma confiável.

Quadros `background_tasks_changed` são ignorados nos dois sentidos. Essa carga útil é o conjunto vivo de
tarefas *em segundo plano*, mas um subagente é registrado em primeiro plano e só depois passa para
segundo plano, sem um segundo `task_started` — então estreitar com base nela derrubaria exatamente o
agente que este livro existe para proteger, e ampliar a partir dela poderia admitir um id que nenhum
quadro posterior limpa.

Limitação conhecida: com um CLI que não informa o estado da sessão, o resultado de um prompt
anterior de um iterador de prompts com várias mensagens ainda encerra a execução mesmo quando um
prompt posterior já está enfileirado no lado do CLI, então requisições de controle desse turno
posterior podem encontrar o stdin fechado. Prompts de mensagem única e em string, os formatos comuns
de uso único, estão totalmente cobertos.

### Lendo até ficar ocioso (`waitForBackgroundAgents`)

O mecanismo de fim de execução acima decide quando o *stdin* é fechado. O `ClaudeSDKClient` nunca
fecha o stdin entre prompts, então, para o client, a pergunta é outra: onde `receiveResponse()`
deve parar. Por padrão, ele para no primeiro `ResultMessage`, o que deixa o turno de continuação de
um subagente em segundo plano para a próxima leitura, ou o perde para `disconnect()`. Desde a 0.2.9,
`waitForBackgroundAgents(true)` move essa parada para o ponto em que o CLI informa `idle`.

`ClaudeSDKClient.connect()` passa a opção ao `QueryHandler` como `readUntilIdle`; `ClaudeSDK.query()`
sempre passa `false`. Com ela ativada:

- **Quadros.** O leitor mantém os quadros `session_state_changed` `sdk_host_only` na fila. O iterador
  de `receiveMessages()` os ignora (`isHostOnlyFrame`), então eles nunca chegam ao app;
  `receiveResponse()` os consome sem entregá-los.
- **Estado do lado do consumidor.** `receiveFrame(deadline, stop)` tira o próximo quadro bruto da
  fila. Ele espera numa condição `messageArrived` em vez de um take bloqueante, de modo que um prazo
  ou uma verificação de parada nunca tira um quadro que depois não consiga devolver. Ao entregar cada
  quadro, ele atualiza `consumedSessionState`, o estado segundo o último quadro que o *consumidor*
  tirou, e não a posição do leitor, que vai à frente. Depois que o handler é fechado, ele retorna
  `null`, que é como `disconnect()` dentro do loop encerra a resposta sem erro.
- **Contabilidade de prompts.** `trackPrompt()` dá a cada mensagem de usuário um `uuid` e o adiciona
  a `pendingPrompts`. Um resultado remove os prompts que ele nomeia em `user_message_uuids` (ou
  `user_message_uuid`). Para um CLI cujos resultados não nomeiam prompts, cada resultado que um
  prompt do próprio app iniciou (sem `origin`, ou com origin do tipo `human`) responde ao mais
  antigo, e um `idle` sem nenhum prompt escrito desde a última resposta limpa todos. Um quadro
  `command_lifecycle` que informa um prompt como `completed`, `cancelled` ou `discarded` o marca para
  ser descartado no próximo resultado ou `idle`, de modo que um prompt que o CLI descartou (digamos,
  bloqueado por um hook `UserPromptSubmit`) não encerra toda resposta posterior no seu primeiro
  resultado.

O `ClaudeSDKClient.UntilIdleIterator` conduz a espera. Ela termina:

- no primeiro resultado, se o CLI não informa estado de sessão algum;
- num resultado que responde a um dos prompts desta chamada enquanto outro prompt está sem resposta
  ou enfileirado (`queued_turn_count > 0`); esse fica para a próxima chamada;
- num resultado ou num `idle` lido entre turnos, quando o CLI está ocioso. Outros quadros nunca a
  encerram, mesmo enquanto o estado indica `idle`;
- 5 segundos (`idleResultGrace`) após um `idle`, se o prompt desta própria chamada ainda não tiver
  iniciado um turno até lá, ou se um `idle` chegar dentro de um turno e o resultado dele não vier em
  seguida (algumas versões do CLI enviam `idle` logo antes do resultado);
- após `interrupt()`, num `idle` sem nenhum prompt pendente, mesmo sem nenhum resultado lido;
- quando um prompt posterior é enviado, depois que esta chamada já leu a própria resposta;
- no fim do stream, ou quando o client se desconecta;
- quando `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` (`QueryHandler.runEndCeiling`, o mesmo valor e
  padrão do teto de fim de execução) se passa entre turnos. O relógio recomeça a cada resultado, a
  cada `running` e quando o último agente em segundo plano rastreado termina. Ele fica desligado
  durante um turno (um quadro `system`/`init`, ou um quadro `assistant` ou `stream_event` da thread
  principal, abre um), enquanto o estado é `requires_action`, e enquanto um agente ou workflow em
  segundo plano do livro-razão de tarefas está em execução.

Cada passo é executado quando a próxima mensagem é pedida, como aconteceria num gerador Python, de
modo que o que o corpo do loop faz com uma mensagem (enviar outro prompt, chamar `interrupt()`) é
visto antes de o iterador decidir se aquela mensagem encerrou a resposta, e o tempo que o corpo gasta
não conta contra um prazo. Shells em segundo plano não estão no livro-razão e o Claude Code não se
informa ocupado por causa deles, então eles não são aguardados.

## Modelo de concorrência

### Arquitetura de threads

O SDK usa uma arquitetura multithread (threads virtuais no Java 21+, threads de plataforma daemon no
17-20):

1. **Thread principal**: a thread da aplicação do usuário
2. **Thread leitora**: lê o stdout do CLI
3. **Executor de controle**: pool de threads para operações assíncronas do protocolo de controle
4. **Executor de streaming**: thread opcional para transmitir mensagens de entrada
5. **Executores de hook**: uma thread por hook ou chamada de ferramenta em voo

### Segurança entre threads

- **AtomicBoolean**: usado para o estado de conexão e de fechamento
- **volatile**: usado para a visibilidade de QueryHandler e Transport
- **Sincronização**: usada em connect() para evitar condições de corrida
- **BlockingQueue**: fila de mensagens thread-safe e limitada; uma fila cheia bloqueia o produtor (contrapressão) em vez de descartar
- **ConcurrentHashMap**: acompanhamento thread-safe das requisições de controle

### Gerenciamento de recursos

Todos os recursos implementam AutoCloseable:

```java
try (ClaudeSDKClient client = ClaudeSDK.createClient()) {
    // Use client
} // Automatic cleanup: QueryHandler, Transport, Executors
```

## Sistema de tipos

### Hierarquia dos tipos de mensagem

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

As duas hierarquias seladas são amigáveis ao `switch` exaustivo, o que significa que acrescentar um
membro é um evento deliberado de quebra de compatibilidade de código-fonte para quem chama. O
`ContentBlock` ganhou três membros na 0.1.20; o `UnknownBlock` existe para que tipos *não modelados*
não exijam mais nenhuma mudança no SDK — o parser os preserva inteiros e registra uma vez por tipo em
vez de lançar.

### Tipos de configuração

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

### Tipos de permissão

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

`HookSpecificOutput` é serializado de forma polimórfica com base em `hookEventName`. Os records
de eventos para os quais um callback ainda não pode se registrar são tipados para manter paridade
com os SDKs de Python e TypeScript.

## Dependências

### Dependências de runtime

1. **Jackson** (2.21.0)
   - `jackson-databind` — serialização/desserialização JSON
   - `jackson-annotations` — anotações JSON
   - Propósito: interpretar as mensagens JSON do CLI, serializar o protocolo de controle

2. **JSpecify** (1.0.0)
   - Anotações de nulidade (`@Nullable`, `@NonNull`)
   - Propósito: melhor segurança contra nulos e suporte na IDE

3. **networknt json-schema-validator** (2.0.4)
   - Propósito: validar os argumentos das ferramentas MCP do SDK contra o `inputSchema` declarado pela
     ferramenta antes de o handler rodar, como a especificação do MCP exige dos servidores
   - Fixado deliberadamente na linha 2.x: a 3.x é construída sobre o Jackson 3 (`tools.jackson`) e
     colocaria uma segunda pilha JSON completa ao lado do Jackson 2 acima. A 2.0.4 é a versão mais
     recente que reaproveita o nosso databind.
   - O leitor de schema YAML dele é excluído (os schemas de ferramenta chegam como mapas já
     interpretados), assim como um formatador de relatório do Surefire que ele declara em escopo
     compile por engano
   - Traz `slf4j-api` (2.0.17) de forma transitiva. O SDK registra logs por `java.util.logging` e
     **não** inclui nenhum binding do SLF4J — escolher um é decisão da aplicação. Uma aplicação sem
     provedor vê um aviso único `No SLF4J providers were found` no stderr na primeira vez que constrói
     um servidor MCP do SDK; adicionar qualquer binding o remove.

### Dependências de teste

1. **JUnit 5** (6.0.2)
   - Framework de testes
   - Propósito: testes unitários e de integração

2. **AssertJ** (3.27.7)
   - Biblioteca de asserções fluentes
   - Propósito: asserções de teste legíveis

3. **Mockito** (5.21.0)
   - Framework de mocks
   - Propósito: simular dependências nos testes

### Dependências de build

1. **Maven Compiler Plugin** (3.14.1)
   - Compilação para Java 17 (`<release>17</release>`) com a flag `-parameters`
   - Propósito: preservar os nomes dos parâmetros para a anotação @Tool

2. **Flatten Maven Plugin** (1.7.3)
   - Resolve a propriedade `${revision}`
   - Propósito: versionamento amigável à CI

3. **Templating Maven Plugin** (3.1.0)
   - Gera SdkVersion.java a partir de um template
   - Propósito: injetar a versão em tempo de build

## Princípios de design

1. **Segurança de tipos**: aproveitar o sistema de tipos do Java (interfaces seladas, records, enums)
2. **Imutabilidade**: os objetos de configuração são imutáveis
3. **Segurança entre threads**: documentar e impor as garantias
4. **Gerenciamento de recursos**: AutoCloseable para a limpeza correta
5. **Padrão builder**: configuração fluente e legível
6. **Falhar cedo**: validar logo e lançar exceções significativas
7. **Casamento de padrões**: usar recursos modernos do Java para um código mais limpo
8. **Threads virtuais**: concorrência leve no Java 21+, de forma transparente
9. **Separação de responsabilidades**: fronteiras claras entre camadas
10. **Extensibilidade**: sistema de plugins e transportes próprios

## Considerações de desempenho

1. **Threads virtuais**: milhares de operações concorrentes são possíveis no Java 21+
2. **E/S com buffer**: reduz chamadas de sistema na comunicação com o subprocesso
3. **Fila de mensagens**: tamanho configurável para equilibrar memória e vazão; uma fila cheia desacelera o CLI em vez de perder mensagens
4. **Inicialização preguiçosa**: o QueryHandler é criado só quando necessário
5. **Reaproveitamento de recursos**: o ExecutorService é reutilizado entre operações
6. **Memória direta**: o Jackson faz um manejo eficiente de buffers
7. **Cópia mínima**: os objetos de mensagem são records (sem cópia defensiva)

## Extensibilidade futura

A arquitetura dá suporte a melhorias futuras:

1. **Transportes próprios**: implementar a interface Transport para um Claude Code remoto
2. **Novos tipos de mensagem**: acrescentar à hierarquia da interface selada
3. **Novos eventos de hook**: acrescentar ao enum HookEvent
4. **Sistema de plugins**: SdkPluginConfig para extensões próprias
5. **Protocolos alternativos**: substituir a implementação do protocolo de controle
6. **Melhorias de streaming**: suporte ampliado a mensagens parciais
7. **Cache**: acrescentar uma camada de cache entre o SDK e o CLI
8. **Métricas**: acrescentar telemetria e monitoramento de desempenho
