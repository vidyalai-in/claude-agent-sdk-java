# ClaudeAgentOptions API 레퍼런스

구성 옵션 빌더입니다.

> **번역 안내**: 공식 문서는 영어판뿐입니다. 이 번역은 [영어 원문](../api-claude-agent-options.md)보다 뒤처져 있을 수 있으며, 내용이 어긋날 경우 영어판이 기준입니다. 코드 블록은 영어 원문과 완전히 동일하게 유지되며 번역하지 않습니다.

## 클래스 개요

```java
public final class ClaudeAgentOptions
```

빌더 패턴을 사용하는 불변 구성 객체입니다.

## 옵션 만들기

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

## 모든 구성 옵션

CLI 플래그가 되는 옵션은 값을 플래그에 붙여 하나의 `--flag=value` 인자로 보냅니다(0.2.9부터. 이전에는 두 개의 인자였습니다). `--settings`, `--mcp-config` JSON, 일반적인 `extraArgs` 값은 두 개의 인자로 유지됩니다. 플래그에 null로 도달한 값은 그 플래그를 명시한 `CLIConnectionException`을 던집니다. [전송 계층 → `--flag=value` 형태의 옵션 값](./feature-transport-layer.md#--flagvalue-형태의-옵션-값-029)을 참고하세요.

### 도구 구성
- `tools(Object)` — 도구 목록 또는 프리셋
- `allowedTools(List<String>)` — 허용 목록
- `disallowedTools(List<String>)` — 차단 목록

### 시스템 프롬프트
- `systemPrompt(String)` — 사용자 정의 시스템 프롬프트(`--system-prompt=<text>`. 설정하지 않으면 시스템 프롬프트 없이 `--system-prompt=`를 보냅니다)
- `systemPrompt(SystemPromptPreset)` — Claude Code 프리셋. 선택적으로 `append`, `excludeDynamicSections`, `snapshot`을 함께 지정할 수 있습니다
- `systemPrompt(SystemPromptCustom)` — `snapshot`도 설정할 수 있는 사용자 정의 프롬프트. `SystemPromptCustom.of(prompt, snapshot)`. `prompt`가 null이면 `connect()`에서 `CLIConnectionException`을 던집니다
- `systemPrompt(SystemPromptFile)` — 파일에서 불러온 프롬프트(`--system-prompt-file=<path>`). `path`가 null이면 `connect()`에서 `CLIConnectionException`을 던집니다

`snapshot`(프리셋과 사용자 정의 형식에만 해당)은 세션이 첫 요청에서 기록한 프롬프트를 유지할지(`true`), 매 요청마다 다시 구성할지(`false`)를 제어합니다. `initialize` 요청에 `systemPromptSnapshot`으로 전송되며, `null`이면 생략됩니다. Claude Code 2.1.257 이상이 필요합니다. [구성 옵션 → 스냅샷](./feature-configuration-options.md#스냅샷)을 참고하세요.

### MCP 서버
- `mcpServers(Map<String, McpServerConfig>)` — 서버 구성. `--mcp-config`용으로 `{"mcpServers": {...}}` 형태로 직렬화됩니다(플래그와 그 뒤의 JSON, 두 개의 인자로 전송됩니다)
- `mcpServers(Path)` / `mcpServersPath(Path)` — MCP 구성 파일. `--mcp-config`에 그대로 전달됩니다
- `mcpServersJson(String)` — 인라인 MCP 구성 JSON. `--mcp-config`에 그대로 전달됩니다
- `strictMcpConfig(boolean)` — `true`이면 CLI는 프로젝트의 `.mcp.json`, 사용자/전역 설정, 플러그인이 제공하는 MCP 서버를 무시하고 `mcpServers(...)`로 전달된 서버만 로드합니다. `--strict-mcp-config`에 대응합니다.

### 권한
- `permissionMode(PermissionMode)` — 권한 모드
- `permissionPromptToolName(String)` — 프롬프트에 사용할 도구
- `canUseTool(CanUseTool)` — 사용자 정의 콜백. **`"ask"` 결정에서만 발동합니다** — `allowedTools`, `permissionMode`, `permissions.allow` 규칙으로 이미 허용된 도구 호출에서는 발동하지 않습니다. 결정과 무관하게 모든 호출을 통제하려면 `PreToolUse` 훅을 사용하세요. 이 콜백이 도구 전체를 허용하는 `allowedTools` 항목이나 `BYPASS_PERMISSIONS`에 의해 눈에 띄게 가려지면, SDK는 연결 시점에 참고용 `WARNING`을 기록합니다. [섀도잉 경고](feature-permissions.md#섀도잉-경고)를 참고하세요.
- `askWhenAutoModeCannotCheck(boolean)` — auto 모드의 안전성 검사를 사용할 수 없을 때(예: 이를 누락시키는 게이트웨이 뒤에 있을 때) CLI가 거부했을 도구 호출을 대신 `ToolPermissionContext.autoModeUnchecked()`가 설정된 상태로 `canUseTool`에 보냅니다. 사람이 `canUseTool`에 응답하는 경우에만 켜세요. 모든 것을 허용하는 콜백이라면 그 호출들이 아무 검사 없이 실행됩니다. 검사가 실패하거나 시간 초과된 경우와 auto 모드 거부 규칙에 걸린 경우에는 호출이 계속 거부되며, `canUseTool`이 없으면 효과가 없습니다. `initialize` 제어 요청으로 `true`일 때만 전송됩니다. Claude Code 2.1.339 이상이 필요합니다(0.2.9부터). [askWhenAutoModeCannotCheck()](./feature-configuration-options.md#askwhenautomodecannotcheck)와 [권한 → 검사할 수 없는 auto 모드 호출](./feature-permissions.md#검사할-수-없는-auto-모드-호출)을 참고하세요

### 세션
- `continueConversation(boolean)` — 마지막 세션 이어가기(`--continue`). `sessionStore`가 있으면 대신 저장소에서 곁가지가 아닌 가장 최근 세션을 재개하며, 저장소가 비어 있거나 곁가지만 담고 있으면 새 세션을 시작합니다. 저장소가 있으면 `--continue`는 절대 전송되지 않습니다(0.2.9부터). [continueConversation()](./feature-configuration-options.md#continueconversation)을 참고하세요
- `resume(String)` — 특정 세션 재개
- `forkSession(boolean)` — 재개한 세션을 포크
- `resumeSessionAt(String)` — 잘라내기 재개: 재개하는 대화를 이 트랜스크립트 항목 UUID까지만(해당 항목 포함) 불러와 그보다 이른 지점에서 분기합니다. `resume`과 함께, 보통 `forkSession`과도 함께 사용합니다. 어떤 트랜스크립트 항목 UUID든 받을 수 있습니다 — 보통은 실시간으로 관찰한 `AssistantMessage.uuid()`이거나 `ClaudeSDK.getSessionMessages(...)`에서 얻은 `SessionMessage.uuid()`입니다. `--resume-session-at=<value>`로 전달됩니다. [잘라내기 재개](./feature-session-history.md#잘라내기-재개)를 참고하세요.
- `resumeDropsTurn(String)` — `resumeSessionAt`과 함께: 이번 잘라내기로 버리려는 턴의 사용자 프롬프트 UUID입니다. 그러면 CLI는 불러오는 시점에 분기점 이후의 *모든* 항목이 그 턴에 속하는지 검증하고, 아니면 거부합니다 — 세션이 턴 도중에 흡수한 대기 중인 사용자 메시지나 작업 알림이 조용히 사라지는 일은 결코 없습니다. 거부는 메시지에 `Resume rejected by --resume-drops-turn:`가 들어 있는 예외로 나타납니다. 이는 결정론적인 결과이므로 재시도하지 말고 그냥 평범하게 재개하세요. null이 아니면 항상 전달되므로 빈 문자열도 CLI에 도달해 잘못된 형식으로 거부되며, 보호 장치가 조용히 무력화되지 않습니다. `--resume-drops-turn=<value>`로 전달됩니다.
- `sessionStore(SessionStore)` — 트랜스크립트를 외부 저장소로 미러링하고 거기서 재개합니다([Session Store](./feature-session-store.md) 참고). 설정하면 SDK가 CLI에 `--session-mirror`를 전달하고 `transcript_mirror` 프레임을 `store.appendAsync(...)`로 보냅니다. 사전 검증은 `listSessions()`를 지원하지 않는 상태의 `continueConversation + sessionStore`와 `sessionStore + enableFileCheckpointing`를 거부합니다. 각 `ResultMessage`는 저장소가 그 턴을 받은 뒤에야 전달됩니다. 0.2.7부터는 그동안 느린 저장소가 제어 호출을 더는 붙잡지 않습니다: 결과와 그 뒤의 메시지는 보류되고 리더는 계속 읽습니다. `close()`는 여전히 마지막 플러시를 기다리며, 기본적으로 최대 181초입니다.
- `sessionStoreFlush(SessionStoreFlushMode)` — 트랜스크립트 미러 항목을 `sessionStore`로 플러시하는 시점입니다. `BATCHED`(기본)는 항목을 모아 턴마다 또는 버퍼가 500개 항목 / 1 MiB를 넘을 때 한 번 플러시합니다. `EAGER`는 프레임마다 백그라운드 플러시를 예약해 거의 실시간으로 전달합니다. `sessionStore`가 설정되지 않으면 무시됩니다. [플러시 모드](./feature-session-store.md#플러시-모드-batched-대-eager)를 참고하세요.
- `loadTimeoutMs(long)` — 재개를 구체화하는 동안 `store.loadAsync()` / `listSubkeysAsync()` 호출마다 적용되는 타임아웃(밀리초, 기본 `60_000`). `0`은 즉시 타임아웃을 뜻하고, 아주 큰 값은 사실상 비활성화합니다.

### 한도
- `maxTurns(Integer)` — 최대 대화 턴 수. `0`은 설정하지 않은 것으로 취급되어 `--max-turns`를 보내지 않습니다
- `maxBudgetUsd(Double)` — 최대 비용(USD)
- `maxBufferSize(Integer)` — stdout 버퍼 최대 바이트 수
- `thinking(ThinkingConfig)` — 확장 사고 구성
- `effort(String)` — 사고 깊이 수준(`"low"`, `"medium"`, `"high"`, `"xhigh"`, `"max"`). `"xhigh"`는 Opus 4.7 전용이며 다른 모델에서는 `"high"`로 대체됩니다.
- `effort(EffortLevel)` — 위와 같지만 [`EffortLevel`](feature-configuration-options.md#effortlevel-열거형) 열거형(`LOW`, `MEDIUM`, `HIGH`, `XHIGH`, `MAX`)을 사용하는 타입 안전한 형태입니다. `null`을 넘기면 해제됩니다.
- `maxThinkingTokens(Integer)` — **더 이상 권장되지 않음**. `thinking()`을 사용하세요. 최신 모델에서는 이 값이 켜기/끄기로만 취급됩니다(0 = 비활성화, 그 밖의 값 = adaptive)
- `maxMsgQSize(Integer)` — 메시지 큐 최대 크기(기본 1000, 최소 1). 큐가 가득 차면 메시지를 소비할 때까지 리더가 멈춥니다(백프레셔). 버려지는 메시지는 없습니다. 이는 소프트 한도입니다: 나가는 제어 요청(`interrupt()`, `setModel()`, ...)이 응답을 기다리는 동안에는 응답이 도착할 수 있도록 리더가 한도를 넘어 계속 읽고, 느린 `sessionStore`가 메시지를 보류하는 동안에는 한도의 네 배인 하드 상한에서 멈추므로(0.2.7부터) 메모리 사용량이 제한됩니다

### 모델
- `model(String)` — AI 모델 이름. 빈 문자열이면 `--model`을 보내지 않습니다(`fallbackModel`, `permissionPromptToolName`, `resume`, `sessionId`, `settings`도 마찬가지입니다)
- `fallbackModel(String)` — 대체 모델
- `betas(List<SdkBeta>)` — 베타 기능

### 환경
- `cwd(Path)` — 작업 디렉터리
- `cliPath(Path)` — 사용자 지정 CLI 경로 (Windows의 `.bat`/`.cmd` 경로는 거부됩니다. 아래 참고). 지정하지 않으면 SDK가 CLI를 찾습니다. Windows에서는 `claude.exe`만 찾으며, 절대 경로인 `PATH` 항목을 먼저 살핀 뒤 `~/.local/bin/claude.exe`를 확인합니다. **0.2.9부터 호환성이 깨지는 변경:** `--flag value` 쌍을 직접 파싱하는 래퍼 스크립트는 `--flag=value`를 받아들여야 합니다. [cliPath()](./feature-configuration-options.md#clipath)를 참고하세요
- `allowUnsafeWindowsBatchCli(boolean)` — Windows 배치 스크립트 거부를 해제합니다. 아울러 `-Djdk.lang.Process.allowAmbiguousCommands=false`가 필요하며, 모든 인자에서 cmd.exe 메타문자를 거부합니다(기본 `false`). 또한 `claude.exe`가 없을 때 CLI 탐색이 `claude.cmd`/`claude.bat` 심(shim)을 반환할 수 있게 합니다
- `settings(String)` — 설정 파일 경로 또는 인라인 JSON 문자열. `--settings`에 그대로 전달되거나(두 개의 인자. `-`로 시작하는 경로는 `./<path>`로 전송됩니다), 샌드박스가 설정된 경우에는 불러온 뒤 `sandbox` 옵션을 그 `sandbox` 블록에 키 단위로 병합해 하나의 JSON 문자열로 전송합니다(0.2.9부터). 상대 경로는 `cwd`를 기준으로 해석되며, 이 병합을 위해 설정을 불러올 수 없으면 `connect()`가 `CLIConnectionException`으로 실패합니다. [settings()](./feature-configuration-options.md#settings)를 참고하세요
- `addDirs(List<Path>)` — 추가 컨텍스트 디렉터리
- `env(Map<String, String>)` — 환경 변수. 상속된 환경 위에 병합됩니다. SDK는 또한 `CLAUDE_CODE_ENTRYPOINT`(재정의 가능), `CLAUDE_AGENT_SDK_VERSION`을 설정하고, 이미 지정되어 있지 않으면 `CLAUDE_CODE_SDK_READS_SESSION_STATE=1`도 설정하며, 상속된 `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP`은 제거합니다. [env()](./feature-configuration-options.md#env)를 참고하세요
- `clientApp(String)` — 애플리케이션/라이브러리 식별자(예: `"my-app/1.0.0"`). API 요청에 `CLAUDE_AGENT_SDK_CLIENT_APP`으로 전송되며, `env`와 상속된 값보다 우선합니다. `""`이면 아무것도 보내지 않습니다. [clientApp()](./feature-configuration-options.md#clientapp)을 참고하세요
- `extraArgs(Map<String, ? extends @Nullable String>)` — 추가 CLI 플래그. 키에는 앞의 `--`를 붙이지 않으며, 값 없는 플래그는 `null` 또는 빈 값으로 지정합니다. 값은 두 개의 인자(`--key`, `value`)로 전송되며, `-`로 시작하는 값은 `--key=value`로 전송됩니다. 맵의 순회 순서대로 전달됩니다(순서가 중요하면 `LinkedHashMap`을 쓰세요). `sandbox`가 설정된 경우 `"settings"` 항목은 `settings`가 null이면 샌드박스와 병합되며, 두 번째 `--settings` 플래그로 전송되는 일은 없습니다(0.2.9부터). [extraArgs()](./feature-configuration-options.md#extraargs)를 참고하세요

### 콜백
- `stderrCallback(Consumer<String>)` — CLI stderr 한 줄마다 한 번 호출됩니다(`\n` 기준으로 나누고, 끝의 공백은 제거하며, 빈 줄은 건너뜁니다). 지정하지 않으면 CLI가 JVM의 stderr를 물려받습니다. [stderrCallback()](./feature-configuration-options.md#stderrcallback)을 참고하세요

### 훅
- `hooks(Map<HookEvent, List<HookMatcher>>)` — 훅 콜백. `HookMatcher`에는 `timeoutSeconds`와 `onFailure` 정책(`HookOnFailure.CONTINUE` 또는 `BLOCK`)을 지정할 수 있습니다. [훅 → 실패 정책(`onFailure`)](./feature-hooks.md#실패-정책onfailure)을 참고하세요
- `includeHookEvents(boolean)` — `true`이면 CLI가 훅 수명 주기 이벤트(`PreToolUse`, `PostToolUse`, `Stop` 등)를 `HookEventMessage` 객체로 메시지 스트림에 흘려보냅니다. `SessionStart`와 `Setup` 훅 이벤트는 이 설정과 상관없이 내보내집니다. `--include-hook-events`에 대응합니다. [훅 → 스트림의 훅 수명 주기 이벤트](./feature-hooks.md#스트림의-훅-수명-주기-이벤트)를 참고하세요.

### 고급
- `user(String)` — **더 이상 권장되지 않으며 지원되지 않습니다.** Java에서는 CLI를 다른 OS 사용자로 실행할 수 없으므로, 이 값이 설정되면 `connect()`가 `CLIConnectionException`을 던집니다. [user()](./feature-configuration-options.md#user)를 참고하세요
- `includePartialMessages(boolean)` — API 스트림 이벤트마다 `StreamEvent`를 하나씩 내보냅니다(`--include-partial-messages`)
- `verbatimPrompts(boolean)` — SDK가 보내는 모든 사용자 메시지에 `client_composed` 표시를 붙여, Claude Code가 작성된 그대로 전달하게 합니다. `@path` 확장도, 슬래시 명령 디스패치도 일어나지 않습니다. 켜져 있는 동안에는 메시지별 값을 덮어씁니다. Claude Code 2.1.248 이상이 필요합니다(더 오래된 CLI에서는 SDK가 경고를 남깁니다). [verbatimPrompts()](./feature-configuration-options.md#verbatimprompts)를 참고하세요
- `forwardSubagentText(boolean)` — `true`이면 서브에이전트의 텍스트 블록과 사고 블록이, 항상 전달되는 `tool_use` / `tool_result` 블록과 함께 메시지 스트림으로 전달됩니다. `initialize` 제어 요청으로 전송되며 CLI 플래그는 없습니다. [에이전트 → 서브에이전트 출력 관찰하기](./feature-agents.md#서브에이전트-출력-관찰하기)를 참고하세요.
- `waitForBackgroundAgents(boolean)` — `true`이면 `ClaudeSDKClient.receiveResponse()`가 `ResultMessage` 이후에도 메시지를 계속 내보냅니다. 백그라운드 서브에이전트가 끝났을 때 Claude가 실행하는 턴과 그 `ResultMessage` 객체도 포함되며, Claude가 유휴 상태라고 보고할 때까지 이어집니다. SDK가 시작을 확인한 백그라운드 서브에이전트나 워크플로가 실행 중인 동안에는 시간 제한이 없습니다. 턴 사이의 다른 작업 중 시간은 `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`(`env`에서, 그다음 프로세스 환경에서 읽음. 기본값 10분, `0`이면 제한 없음)가 지나면 대기를 끝냅니다. 백그라운드 셸 명령은 기다리지 않습니다. 이때 모든 프롬프트는 `uuid`와 함께 전송됩니다. Claude Code 2.1.284 이상이 필요하며, `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0`이나 `CLAUDE_CODE_SDK_READS_SESSION_STATE=0`에서는 효과가 없습니다. `ClaudeSDK.query()`는 이 옵션을 무시합니다(0.2.9부터). [waitForBackgroundAgents()](./feature-configuration-options.md#waitforbackgroundagents)와 [대화형 세션 → 백그라운드 서브에이전트 기다리기](./feature-interactive-conversations.md#백그라운드-서브에이전트-기다리기)를 참고하세요
- `agents(Map<String, AgentDefinition>)` — 사용자 정의 에이전트
- `settingSources(List<SettingSource>)` — 설정 출처(빈 목록은 `--setting-sources=`로 모든 출처를 비활성화하여 세션을 파일시스템 설정과 격리하고, 생략하면 모든 출처를 불러오는 CLI 기본값을 유지합니다)
- `skills(List<String>)` — Skills 허용 목록(`allowedTools`에 `Skill(name)`을 자동 주입하고 `settingSources`를 user/project로 기본 설정합니다). 이름은 정확히 일치해야 하며, 와일드카드·규칙 구분자·앞뒤 공백은 `connect()`에서 `IllegalArgumentException`을 던집니다
- `skillsAll()` — 발견된 모든 skill을 활성화합니다(맨 `Skill` 도구를 자동 주입)
- `sandbox(SandboxSettings)` — Bash 명령용 샌드박스: 샌드박스된 명령이 읽고, 쓰고, 접근할 수 있는 대상을 정합니다(Claude Code 자체 도구는 대신 권한 규칙을 따릅니다). `settings`의 `sandbox` 블록에 키 단위로 병합됩니다(0.2.9부터. 이전에는 블록을 대체했습니다). 옵션이 설정한 키가 우선하고, 옵션이 `null`로 둔 키는 `settings`의 값을 유지합니다. `filesystem.denyRead`, `filesystem.denyWrite`, `network.deniedDomains`, `credentials.files`, `credentials.envVars`는 합쳐지고, `ripgrep`과 `network.tlsTerminate`는 통째로 대체되며, `settings`의 `filesystem.disabled: true`와 프록시 포트는 옵션을 무효화하게 될 경우 제거됩니다. [sandbox()](./feature-configuration-options.md#sandbox)와 [settings와 병합하기](./feature-configuration-options.md#settings와-병합하기)를 참고하세요
  - `SandboxSettings` 구성 요소(JSON 키는 구성 요소 이름과 같습니다): `enabled`, `autoAllowBashIfSandboxed`, `excludedCommands`, `allowUnsandboxedCommands`, `network`(`SandboxNetworkConfig`), `ignoreViolations`(`SandboxIgnoreViolations`), `enableWeakerNestedSandbox`, 그리고 0.2.9부터 `failIfUnavailable`, `filesystem`(`SandboxFilesystemConfig`), `credentials`(`SandboxCredentialsConfig`), `enableWeakerNetworkIsolation`, `allowAppleEvents`, `ripgrep`(`SandboxRipgrepConfig`). `SandboxSettings.builder()`는 0.2.9부터 제공되며, 인자 7개짜리 생성자도 계속 동작합니다
  - `SandboxNetworkConfig`: `allowedDomains`, `deniedDomains`, `allowManagedDomainsOnly`, `allowUnixSockets`, `allowAllUnixSockets`, `allowLocalBinding`, `allowMachLookup`, `httpProxyPort`, `socksProxyPort`, 그리고 0.2.9부터 `strictAllowlist`와 `tlsTerminate`(`SandboxTlsTerminateConfig(caCertPath, caKeyPath)`). `SandboxNetworkConfig.builder()`는 0.2.9부터 제공되며, 인자 9개와 5개짜리 생성자도 계속 동작합니다
  - `SandboxFilesystemConfig`(0.2.9부터): `allowWrite`, `denyWrite`, `denyRead`, `allowRead`, `allowManagedReadPathsOnly`, `disabled`. `denyingRead(paths)` 팩토리
  - `SandboxCredentialsConfig`(0.2.9부터): `files`(`SandboxCredentialFileEntry`), `envVars`(`SandboxCredentialEnvVarEntry`), `allowPlaintextInject`, `awsPairs`(`SandboxAwsPair`), `sigv4`(`SandboxSigv4Config`). `ofFiles(...)` / `ofEnvVars(...)` 팩토리
  - `SandboxCredentialFileEntry`: `path`와 `mode`(`SandboxCredentialMode.DENY`/`MASK`)는 필수. 마스크 전용 `extract`, `onExtractNoMatch`(`SandboxExtractNoMatch.WARN`/`DENY`/`ERROR`), `decode`(`SandboxCredentialDecode.JWT`), `maskClaims`, `maskDuplicates`, `injectHosts`. `SandboxCredentialEnvVarEntry`: `name`과 `mode`는 필수이며, `maskDuplicates`를 제외한 같은 마스크 전용 필드를 가집니다
  - `SandboxAwsPair`: `accessKeyIdVar`와 `secretAccessKeyVar`는 필수, `sessionTokenVar`는 선택. `SandboxSigv4Config`: `streaming`, `presigned`, `sigv4a`, 각각 `SandboxSigv4Handling.DENY`(기본) 또는 `PASSTHROUGH`. `SandboxRipgrepConfig`: `command`는 필수, `args`
  - 필수 구성 요소를 `null`로 넘기면 레코드를 생성할 때 그 구성 요소를 명시한 `NullPointerException`을 던집니다
- `plugins(List<SdkPluginConfig>)` — 로컬 플러그인 디렉터리. `SdkPluginConfig.local(path)` → `--plugin-dir=<path>`. 다른 타입은 `connect()`에서 `IllegalArgumentException`을 던지고, 경로가 null이면 `CLIConnectionException`을 던집니다
- `outputFormat(Map<String, Object>)` — 출력 형식
- `enableFileCheckpointing(boolean)` — `rewindFiles()`를 위한 파일 체크포인트 활성화. `sessionStore`와 함께 쓸 수 없습니다

## 관련 항목
- [구성 옵션 가이드](./feature-configuration-options.md)
