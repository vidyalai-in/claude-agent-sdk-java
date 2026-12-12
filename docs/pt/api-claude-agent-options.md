# Referência da API ClaudeAgentOptions

Builder das opções de configuração.

> **Sobre esta tradução**: a documentação em inglês é a única autoritativa. Esta tradução pode estar desatualizada em relação ao [original em inglês](../api-claude-agent-options.md); em caso de divergência, o inglês prevalece. Os blocos de código são mantidos idênticos ao original e não foram traduzidos.

## Visão geral da classe

```java
public final class ClaudeAgentOptions
```

Objeto de configuração imutável que usa o padrão builder.

## Criando as opções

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

## Todas as opções de configuração

As opções que se tornam flags do CLI enviam o valor anexado à flag, como um único argumento `--flag=value` (desde a 0.2.9; antes eram dois argumentos). `--settings`, o JSON de `--mcp-config` e os valores comuns de `extraArgs` continuam como dois argumentos. Um valor que chega à sua flag como null lança `CLIConnectionException` nomeando a flag. Veja [Camada de transporte → Valores de opção como `--flag=value`](./feature-transport-layer.md#valores-de-opção-como---flagvalue-029).

### Configuração de ferramentas
- `tools(Object)` — lista de ferramentas ou preset
- `allowedTools(List<String>)` — lista de permissão
- `disallowedTools(List<String>)` — lista de bloqueio

### Prompt de sistema
- `systemPrompt(String)` — prompt de sistema personalizado (`--system-prompt=<text>`; não definido envia `--system-prompt=`, sem prompt de sistema)
- `systemPrompt(SystemPromptPreset)` — preset do Claude Code, opcionalmente com `append`, `excludeDynamicSections` e `snapshot`
- `systemPrompt(SystemPromptCustom)` — prompt personalizado que também pode definir `snapshot`; `SystemPromptCustom.of(prompt, snapshot)`. Um `prompt` nulo lança `CLIConnectionException` no `connect()`
- `systemPrompt(SystemPromptFile)` — prompt carregado de um arquivo (`--system-prompt-file=<path>`). Um `path` nulo lança `CLIConnectionException` no `connect()`

`snapshot` (apenas nas formas preset e personalizada) controla se a sessão mantém o prompt que registrou em sua primeira requisição (`true`) ou o remonta a cada requisição (`false`); é enviado na requisição `initialize` como `systemPromptSnapshot` e omitido quando `null`. Requer o Claude Code 2.1.257+. Veja [Opções de configuração → Snapshot](./feature-configuration-options.md#snapshot).

### Servidores MCP
- `mcpServers(Map<String, McpServerConfig>)` — configurações de servidores, serializadas como `{"mcpServers": {...}}` para `--mcp-config` (enviadas como dois argumentos, a flag e depois o JSON)
- `mcpServers(Path)` / `mcpServersPath(Path)` — arquivo de configuração MCP, repassado como está para `--mcp-config`
- `mcpServersJson(String)` — JSON de configuração MCP inline, repassado como está para `--mcp-config`
- `strictMcpConfig(boolean)` — quando `true`, o CLI ignora o `.mcp.json` do projeto, as configurações de usuário/globais e os servidores MCP fornecidos por plugins; só são carregados os servidores passados via `mcpServers(...)`. Corresponde a `--strict-mcp-config`.

### Permissões
- `permissionMode(PermissionMode)` — modo de permissão
- `permissionPromptToolName(String)` — ferramenta usada nos prompts
- `canUseTool(CanUseTool)` — callback personalizado. **Dispara apenas em decisões `"ask"`** — não para chamadas de ferramenta já permitidas por `allowedTools`, `permissionMode` ou regras `permissions.allow`. Use um hook `PreToolUse` para controlar toda chamada, independentemente da decisão. O SDK registra um `WARNING` informativo no momento da conexão se esse callback estiver visivelmente sombreado por entradas de `allowedTools` que cobrem a ferramenta inteira ou por `BYPASS_PERMISSIONS`; veja [Aviso de sombreamento](feature-permissions.md#aviso-de-sombreamento).
- `askWhenAutoModeCannotCheck(boolean)` — quando a verificação de segurança do modo auto não está disponível (por exemplo, atrás de um gateway que a descarta), envia ao `canUseTool` as chamadas de ferramenta que o CLI recusaria, com `ToolPermissionContext.autoModeUnchecked()` definido. Ative-a apenas se uma pessoa responder ao `canUseTool`: um callback que permite tudo executaria essas chamadas sem nenhuma verificação. As chamadas continuam recusadas quando a verificação falha ou expira, e sob as regras de negação do modo auto; não tem efeito sem `canUseTool`. Enviada na requisição de controle `initialize`, apenas quando `true`. Requer o Claude Code 2.1.339+ (desde a 0.2.9). Veja [askWhenAutoModeCannotCheck()](./feature-configuration-options.md#askwhenautomodecannotcheck) e [Permissões → Chamadas do modo auto que não podem ser verificadas](./feature-permissions.md#chamadas-do-modo-auto-que-não-podem-ser-verificadas)

### Sessões
- `continueConversation(boolean)` — continuar a última sessão (`--continue`). Com um `sessionStore`, é retomada a sessão mais recente do store que não seja sidechain, e um store vazio (ou que contenha apenas sidechains) inicia uma sessão nova; `--continue` nunca é enviado com um store (desde a 0.2.9). Veja [continueConversation()](./feature-configuration-options.md#continueconversation)
- `resume(String)` — retomar uma sessão específica
- `forkSession(boolean)` — bifurcar a sessão retomada
- `resumeSessionAt(String)` — retomada com truncamento: carrega a conversa retomada apenas até este UUID de entrada da transcrição (inclusive), ramificando a partir de um ponto anterior. Use com `resume` e, normalmente, com `forkSession`. Aceita qualquer UUID de entrada da transcrição — em geral um `AssistantMessage.uuid()` observado ao vivo ou um `SessionMessage.uuid()` vindo de `ClaudeSDK.getSessionMessages(...)`. Emitido como `--resume-session-at=<value>`. Veja [Retomada com truncamento](./feature-session-history.md#retomada-com-truncamento).
- `resumeDropsTurn(String)` — junto com `resumeSessionAt`: o UUID do prompt de usuário cujo turno o truncamento pretende descartar. O CLI então valida, no carregamento, que *toda* entrada após o ponto de bifurcação pertence a esse turno e recusa caso contrário — assim, uma mensagem de usuário enfileirada ou uma notificação de tarefa que a sessão absorveu no meio do turno nunca é descartada em silêncio. A recusa aparece como uma exceção cuja mensagem contém `Resume rejected by --resume-drops-turn:`; trate-a como determinística e retome normalmente em vez de tentar de novo. É encaminhado sempre que não for nulo, então uma string vazia chega ao CLI e é rejeitada lá como malformada, em vez de desarmar a proteção silenciosamente. Emitido como `--resume-drops-turn=<value>`.
- `sessionStore(SessionStore)` — espelha transcrições para um store externo e retoma a partir dele (veja [Session Store](./feature-session-store.md)). Quando definido, o SDK passa `--session-mirror` ao CLI e roteia os quadros `transcript_mirror` para `store.appendAsync(...)`. A validação prévia rejeita `continueConversation + sessionStore` sem suporte a `listSessions()` e `sessionStore + enableFileCheckpointing`. Cada `ResultMessage` só é entregue depois que o store tem o turno. Desde a 0.2.7, um store lento não segura mais as chamadas de controle nesse meio-tempo: o resultado e o que vem depois dele ficam retidos enquanto o leitor continua lendo. O `close()` ainda espera a gravação final, por até 181 s por padrão.
- `sessionStoreFlush(SessionStoreFlushMode)` — quando as entradas do espelho de transcrição são gravadas no `sessionStore`. `BATCHED` (padrão) agrupa entradas e grava uma vez por turno ou quando o buffer passa de 500 entradas / 1 MiB; `EAGER` agenda uma gravação em segundo plano após cada quadro, para entrega quase em tempo real. Ignorado quando `sessionStore` não está definido. Veja [Modo de gravação](./feature-session-store.md#modo-de-gravação-batched-vs-eager).
- `loadTimeoutMs(long)` — tempo limite por chamada de `store.loadAsync()` / `listSubkeysAsync()` durante a materialização da retomada, em milissegundos (padrão `60_000`). O valor `0` significa tempo limite imediato; valores grandes o desativam na prática.

### Limites
- `maxTurns(Integer)` — máximo de turnos da conversa; `0` é tratado como não definido e não envia `--max-turns`
- `maxBudgetUsd(Double)` — custo máximo em USD
- `maxBufferSize(Integer)` — máximo de bytes do buffer de stdout
- `thinking(ThinkingConfig)` — configuração do raciocínio estendido
- `effort(String)` — nível de profundidade do raciocínio (`"low"`, `"medium"`, `"high"`, `"xhigh"`, `"max"`). `"xhigh"` é específico do Opus 4.7 e recai em `"high"` nos demais modelos.
- `effort(EffortLevel)` — igual ao anterior, mas com segurança de tipos usando o enum [`EffortLevel`](feature-configuration-options.md#enum-effortlevel) (`LOW`, `MEDIUM`, `HIGH`, `XHIGH`, `MAX`). Passe `null` para limpar.
- `maxThinkingTokens(Integer)` — **OBSOLETO**. Use `thinking()`. Nos modelos mais novos, o valor é tratado como liga/desliga (0 = desabilitado, qualquer outro valor = adaptativo)
- `maxMsgQSize(Integer)` — tamanho máximo da fila de mensagens (padrão 1000, no mínimo 1). Uma fila cheia segura o leitor até você consumir uma mensagem (contrapressão); nenhuma mensagem é descartada. É um limite flexível: enquanto uma requisição de controle de saída (`interrupt()`, `setModel()`, ...) espera sua resposta, o leitor continua lendo além dele para que a resposta possa chegar, e, enquanto um `sessionStore` lento retém mensagens, ele para num teto rígido de quatro vezes o limite (desde a 0.2.7), de modo que a memória fica limitada

### Modelo
- `model(String)` — nome do modelo de IA; uma string vazia não envia `--model` (assim como em `fallbackModel`, `permissionPromptToolName`, `resume`, `sessionId` e `settings`)
- `fallbackModel(String)` — modelo de fallback
- `betas(List<SdkBeta>)` — recursos beta

### Ambiente
- `cwd(Path)` — diretório de trabalho
- `cliPath(Path)` — caminho personalizado do CLI (um caminho `.bat`/`.cmd` do Windows é recusado; veja abaixo). Quando não definido, o SDK procura o CLI; no Windows ele encontra apenas `claude.exe`, nas entradas absolutas do `PATH` e depois em `~/.local/bin/claude.exe`. **Mudança incompatível desde a 0.2.9:** um script wrapper que interpreta por conta própria pares `--flag value` precisa aceitar `--flag=value`; veja [cliPath()](./feature-configuration-options.md#clipath)
- `allowUnsafeWindowsBatchCli(boolean)` — dispensa a recusa de scripts batch no Windows; também exige `-Djdk.lang.Process.allowAmbiguousCommands=false` e rejeita metacaracteres do cmd.exe em todos os argumentos (padrão `false`). Também permite que a descoberta do CLI retorne um shim `claude.cmd`/`claude.bat` quando não existe nenhum `claude.exe`
- `settings(String)` — caminho do arquivo de configurações ou string JSON inline; repassado como está para `--settings` (dois argumentos; um caminho que começa com `-` é enviado como `./<path>`) ou, quando há um sandbox definido, carregado e enviado como uma única string JSON, com a opção `sandbox` mesclada chave por chave em seu bloco `sandbox` (desde a 0.2.9). Um caminho relativo é resolvido em relação a `cwd`; configurações que não podem ser carregadas para essa mesclagem fazem `connect()` falhar com `CLIConnectionException`. Veja [settings()](./feature-configuration-options.md#settings)
- `addDirs(List<Path>)` — diretórios de contexto adicionais
- `env(Map<String, String>)` — variáveis de ambiente, mescladas sobre o ambiente herdado. O SDK também define `CLAUDE_CODE_ENTRYPOINT` (sobrescrevível), `CLAUDE_AGENT_SDK_VERSION` e `CLAUDE_CODE_SDK_READS_SESSION_STATE=1`, a menos que já estejam nomeadas, e descarta um `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP` herdado; veja [env()](./feature-configuration-options.md#env)
- `clientApp(String)` — identificador do seu app/biblioteca (por exemplo, `"my-app/1.0.0"`), enviado nas requisições à API como `CLAUDE_AGENT_SDK_CLIENT_APP`; prevalece sobre `env` e sobre o valor herdado, e `""` não envia nenhum. Veja [clientApp()](./feature-configuration-options.md#clientapp)
- `extraArgs(Map<String, ? extends @Nullable String>)` — flags extras do CLI; chaves sem o `--` inicial, valor `null` ou em branco para uma flag sem valor. Um valor é enviado como dois argumentos (`--key`, `value`), ou como `--key=value` quando começa com `-`. Passadas na ordem de iteração do mapa (use um `LinkedHashMap` quando a ordem importar). Com `sandbox` definido, uma entrada `"settings"` é mesclada com o sandbox quando `settings` é null, e nunca é enviada como uma segunda flag `--settings` (desde a 0.2.9); veja [extraArgs()](./feature-configuration-options.md#extraargs)

### Callbacks
- `stderrCallback(Consumer<String>)` — chamado uma vez por linha de stderr do CLI (dividida em `\n`, sem espaços em branco no final, linhas em branco ignoradas). Sem ele, o CLI herda o stderr da JVM; veja [stderrCallback()](./feature-configuration-options.md#stderrcallback)

### Hooks
- `hooks(Map<HookEvent, List<HookMatcher>>)` — callbacks de hook. Um `HookMatcher` pode definir `timeoutSeconds` e uma política `onFailure` (`HookOnFailure.CONTINUE` ou `BLOCK`); veja [Hooks → Política de falha](./feature-hooks.md#política-de-falha-onfailure)
- `includeHookEvents(boolean)` — quando `true`, o CLI envia os eventos de ciclo de vida dos hooks (`PreToolUse`, `PostToolUse`, `Stop`, …) para o fluxo de mensagens como objetos `HookEventMessage`. Os eventos de hook `SessionStart` e `Setup` são emitidos de qualquer forma. Corresponde a `--include-hook-events`. Veja [Hooks → Eventos de ciclo de vida no fluxo](./feature-hooks.md#eventos-de-ciclo-de-vida-dos-hooks-no-fluxo).

### Avançado
- `user(String)` — **Obsoleto, sem suporte.** `connect()` lança `CLIConnectionException` quando ele está definido, já que o Java não consegue executar o CLI como outro usuário do sistema operacional; veja [user()](./feature-configuration-options.md#user)
- `includePartialMessages(boolean)` — emite um `StreamEvent` por evento de stream da API (`--include-partial-messages`)
- `verbatimPrompts(boolean)` — marca toda mensagem de usuário que o SDK envia como `client_composed`, para que o Claude Code a entregue como foi escrita: sem expansão de `@path` nem despacho de comandos de barra. Enquanto ativada, sobrescreve qualquer valor por mensagem. Requer o Claude Code 2.1.248+ (o SDK emite um aviso com CLIs mais antigos). Veja [verbatimPrompts()](./feature-configuration-options.md#verbatimprompts)
- `forwardSubagentText(boolean)` — quando `true`, os blocos de texto e de raciocínio dos subagentes são encaminhados ao fluxo de mensagens junto com os blocos `tool_use` / `tool_result`, que são sempre encaminhados. Enviado na requisição de controle `initialize` (sem flag de CLI). Veja [Agentes → Observando a saída de um subagente](./feature-agents.md#observando-a-saída-de-um-subagente).
- `waitForBackgroundAgents(boolean)` — quando `true`, `ClaudeSDKClient.receiveResponse()` continua entregando mensagens depois de um `ResultMessage`, incluindo os turnos que o Claude executa quando um subagente em segundo plano termina e os objetos `ResultMessage` deles, até que o Claude informe que está ocioso. Sem limite de tempo enquanto um subagente ou workflow em segundo plano cujo início o SDK observou estiver em execução; outro tempo ocupado entre turnos encerra a espera após `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` (de `env`, depois do ambiente do processo; 10 minutos por padrão, `0` para nenhum limite). Não aguarda comandos de shell em segundo plano. Todo prompt passa então a ser enviado com um `uuid`. Requer o Claude Code 2.1.284+; não tem efeito com `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` ou `CLAUDE_CODE_SDK_READS_SESSION_STATE=0`. `ClaudeSDK.query()` a ignora (desde a 0.2.9). Veja [waitForBackgroundAgents()](./feature-configuration-options.md#waitforbackgroundagents) e [Conversas interativas → Aguardando subagentes em segundo plano](./feature-interactive-conversations.md#aguardando-subagentes-em-segundo-plano)
- `agents(Map<String, AgentDefinition>)` — agentes personalizados
- `settingSources(List<SettingSource>)` — fontes de configuração (uma lista vazia desativa todas as fontes via `--setting-sources=`, isolando a sessão das configurações do sistema de arquivos; omitir mantém os padrões do CLI, que carregam todas as fontes)
- `skills(List<String>)` — lista de skills permitidas (injeta automaticamente `Skill(name)` em `allowedTools` e define `settingSources` como user/project). Os nomes devem ser exatos — curingas, delimitadores de regra e espaços ao redor lançam `IllegalArgumentException` no `connect()`
- `skillsAll()` — habilita todas as skills descobertas (injeta automaticamente a ferramenta `Skill` simples)
- `sandbox(SandboxSettings)` — sandbox para comandos Bash: o que os comandos em sandbox podem ler, gravar e acessar (as ferramentas do próprio Claude Code seguem as regras de permissão). Mesclado chave por chave no bloco `sandbox` de `settings` (desde a 0.2.9; antes substituía o bloco): as chaves que a opção define prevalecem, as chaves que ela deixa `null` mantêm o valor de `settings`, `filesystem.denyRead`, `filesystem.denyWrite`, `network.deniedDomains`, `credentials.files` e `credentials.envVars` são combinados, `ripgrep` e `network.tlsTerminate` são substituídos por inteiro, e `filesystem.disabled: true` e as portas de proxy vindas de `settings` são descartados quando desfariam a opção. Veja [sandbox()](./feature-configuration-options.md#sandbox) e [Mesclagem com settings](./feature-configuration-options.md#mesclagem-com-settings)
  - Componentes de `SandboxSettings` (as chaves JSON são os nomes dos componentes): `enabled`, `autoAllowBashIfSandboxed`, `excludedCommands`, `allowUnsandboxedCommands`, `network` (`SandboxNetworkConfig`), `ignoreViolations` (`SandboxIgnoreViolations`), `enableWeakerNestedSandbox` e, desde a 0.2.9, `failIfUnavailable`, `filesystem` (`SandboxFilesystemConfig`), `credentials` (`SandboxCredentialsConfig`), `enableWeakerNetworkIsolation`, `allowAppleEvents`, `ripgrep` (`SandboxRipgrepConfig`). `SandboxSettings.builder()` desde a 0.2.9; o construtor de 7 argumentos continua funcionando
  - `SandboxNetworkConfig`: `allowedDomains`, `deniedDomains`, `allowManagedDomainsOnly`, `allowUnixSockets`, `allowAllUnixSockets`, `allowLocalBinding`, `allowMachLookup`, `httpProxyPort`, `socksProxyPort` e, desde a 0.2.9, `strictAllowlist` e `tlsTerminate` (`SandboxTlsTerminateConfig(caCertPath, caKeyPath)`). `SandboxNetworkConfig.builder()` desde a 0.2.9; os construtores de 9 e de 5 argumentos continuam funcionando
  - `SandboxFilesystemConfig` (desde a 0.2.9): `allowWrite`, `denyWrite`, `denyRead`, `allowRead`, `allowManagedReadPathsOnly`, `disabled`; factory `denyingRead(paths)`
  - `SandboxCredentialsConfig` (desde a 0.2.9): `files` (`SandboxCredentialFileEntry`), `envVars` (`SandboxCredentialEnvVarEntry`), `allowPlaintextInject`, `awsPairs` (`SandboxAwsPair`), `sigv4` (`SandboxSigv4Config`); factories `ofFiles(...)` / `ofEnvVars(...)`
  - `SandboxCredentialFileEntry`: `path` e `mode` (`SandboxCredentialMode.DENY`/`MASK`) obrigatórios; apenas para mask, `extract`, `onExtractNoMatch` (`SandboxExtractNoMatch.WARN`/`DENY`/`ERROR`), `decode` (`SandboxCredentialDecode.JWT`), `maskClaims`, `maskDuplicates`, `injectHosts`. `SandboxCredentialEnvVarEntry`: `name` e `mode` obrigatórios; os mesmos campos exclusivos de mask, exceto `maskDuplicates`
  - `SandboxAwsPair`: `accessKeyIdVar` e `secretAccessKeyVar` obrigatórios, `sessionTokenVar` opcional. `SandboxSigv4Config`: `streaming`, `presigned`, `sigv4a`, cada um `SandboxSigv4Handling.DENY` (padrão) ou `PASSTHROUGH`. `SandboxRipgrepConfig`: `command` obrigatório, `args`
  - Um componente obrigatório passado como `null` lança `NullPointerException` nomeando-o quando o record é construído
- `plugins(List<SdkPluginConfig>)` — diretórios de plugins locais, `SdkPluginConfig.local(path)` → `--plugin-dir=<path>`; qualquer outro tipo lança `IllegalArgumentException` no `connect()`, e um caminho nulo lança `CLIConnectionException`
- `outputFormat(Map<String, Object>)` — formato de saída
- `enableFileCheckpointing(boolean)` — habilita os checkpoints de arquivo para `rewindFiles()`; incompatível com `sessionStore`

## Veja também
- [Guia de opções de configuração](./feature-configuration-options.md)
