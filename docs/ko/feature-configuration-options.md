# 설정 옵션

`ClaudeAgentOptions`로 Claude SDK의 동작을 설정하는 방법에 대한 완전한 안내서입니다.

> **번역 안내**: 공식 문서는 영어판뿐입니다. 이 번역은 [영어 원문](../feature-configuration-options.md)보다 오래되었을 수 있으며, 내용이 다를 경우 영어판이 우선합니다. 코드 블록은 영어 원문과 동일하게 유지하며 번역하지 않습니다.

## 목차
- [개요](#개요)
- [빌더 패턴](#빌더-패턴)
- [도구 설정](#도구-설정)
- [시스템 프롬프트](#시스템-프롬프트)
- [MCP 서버](#mcp-서버)
- [권한 설정](#권한-설정)
- [세션 관리](#세션-관리)
- [한도](#한도)
- [모델 설정](#모델-설정)
- [작업 디렉터리와 CLI](#작업-디렉터리와-cli)
- [환경 변수](#환경-변수)
- [콜백](#콜백)
- [훅](#훅)
- [고급 기능](#고급-기능)
- [전체 예제](#전체-예제)

## 개요

`ClaudeAgentOptions`는 Claude SDK의 동작을 제어하는 30개 이상의 설정 옵션을 제공합니다. 타입 안전한 설정을 위해 불변 빌더 패턴을 사용합니다.

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .maxTurns(10)
    .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
    .build();
```

## 빌더 패턴

### 옵션 만들기

```java
// Start with builder
ClaudeAgentOptions.Builder builder = ClaudeAgentOptions.builder();

// Configure
builder.model("claude-sonnet-5")
       .maxTurns(10);

// Build immutable instance
ClaudeAgentOptions options = builder.build();
```

### 기본 옵션

```java
// Use defaults
ClaudeAgentOptions options = ClaudeAgentOptions.defaults();
```

### 기존 옵션 수정하기

```java
// Create from existing
ClaudeAgentOptions modified = options.toBuilder()
    .maxTurns(20)
    .model("claude-opus-4-6")
    .build();
```

## 도구 설정

### tools()

Claude가 사용할 수 있는 도구를 지정합니다.

```java
// Use all available tools (default)
.tools(null)

// Specify list of tool names
.tools(List.of("Read", "Write", "Bash"))

// Use preset
.tools(new ToolsPreset("code-editing"))
```

**도구 이름**:
- `Read` — 파일 읽기
- `Write` — 파일 쓰기/생성
- `Edit` — 기존 파일 편집
- `Bash` — bash 명령 실행
- `Grep` — 파일 내용 검색
- `Glob` — 패턴으로 파일 찾기
- `Task` — 서브에이전트 생성
- `WebFetch` — 웹 콘텐츠 가져오기
- `WebSearch` — 웹 검색
- MCP 도구: `mcp__<server>__<tool>`

### allowedTools()

특정 도구를 허용 목록에 넣습니다.

```java
.allowedTools(List.of(
    "Read",
    "Grep",
    "Glob",
    "mcp__calc__add"
))
```

### disallowedTools()

특정 도구를 차단 목록에 넣습니다.

```java
.disallowedTools(List.of(
    "Bash",      // Block shell access
    "Write",     // Block file writing
    "WebFetch"   // Block web access
))
```

**우선순위**: `disallowedTools`가 `allowedTools`보다 우선합니다.

## 시스템 프롬프트

### systemPrompt()

Claude의 동작을 안내하는 사용자 정의 시스템 프롬프트를 설정합니다.

```java
// String prompt
.systemPrompt("You are a code reviewer. Focus on security and performance.")

// Multi-line prompt
.systemPrompt("""
    You are a helpful coding assistant.
    - Be concise
    - Provide working code examples
    - Explain your reasoning
    """)

// Use Claude Code preset
.systemPrompt(SystemPromptPreset.claudeCode())

// Use Claude Code preset with additional instructions
.systemPrompt(SystemPromptPreset.claudeCode("Always respond in JSON format."))

// Use Claude Code preset with exclude_dynamic_sections for cross-user caching
.systemPrompt(SystemPromptPreset.claudeCode("Custom instructions", true))

// Custom prompt in the form that can also set snapshot (see below)
.systemPrompt(SystemPromptCustom.of("You are a release bot.", false))

// Use prompt from file
.systemPrompt(new SystemPromptFile("/path/to/prompt.md"))
```

| 형식 | CLI에 전달되는 방식 |
|------|--------------------|
| `String` | `--system-prompt=<text>` |
| `SystemPromptCustom` | `--system-prompt=<prompt>`, 그리고 `initialize` 요청의 `snapshot` |
| `SystemPromptPreset` | `append`가 설정되면 `--append-system-prompt=<append>`, `initialize` 요청의 `excludeDynamicSections`와 `snapshot` |
| `SystemPromptFile` | `--system-prompt-file=<path>` |
| 설정 안 함(`null`) | `--system-prompt=` (시스템 프롬프트 없음) |

0.2.9부터 프롬프트는 하나의 인자로 플래그에 붙으므로, `-`로 시작하는 프롬프트가 CLI 옵션으로 읽히는 일이
없습니다([전송 계층 → `--flag=value` 형태의 옵션 값](./feature-transport-layer.md#--flagvalue-형태의-옵션-값-029) 참고).
`prompt`가 null인 `SystemPromptCustom`이나 `path`가 null인 `SystemPromptFile`은 그 플래그를 명시한
`CLIConnectionException`으로 `connect()`를 실패시킵니다.

#### 스냅샷

기본적으로 Claude Code는 세션의 첫 요청에서 시스템 프롬프트를 구성해 기록해 두고, 세션을
재개한 뒤를 포함해 이후의 모든 요청에서 이를 재사용합니다. 따라서 사용자 정의 프롬프트를
바꾸거나 프리셋의 `append` 텍스트를 바꾸더라도, 세션이 압축(compact)되거나 새 세션을 시작하기
전까지는 효과가 없습니다. 예를 들어 프롬프트 문구를 반복해서 다듬는 중이라서 매 요청마다
프롬프트를 다시 구성하고 싶다면 `snapshot`을 `false`로 설정하세요:

```java
.systemPrompt(SystemPromptCustom.of("You are a release bot.", false))
.systemPrompt(SystemPromptPreset.claudeCode("Be concise.").withSnapshot(false))
```

`snapshot`은 `initialize` 제어 요청에 `systemPromptSnapshot`으로 실려 전달됩니다.
`false`를 포함해 설정되어 있으면 항상 전송되고, `null`이면 생략되어 CLI의 기본값이 적용됩니다:
기본값은 `true`이지만, bare 모드(`--bare`)에서는 `false`처럼 동작합니다. 프리셋과 사용자 정의
형식만 이 값을 가질 수 있습니다. Claude Code CLI 2.1.257 이상이 필요하며, 2.1.265 이전에는
`append` 또는 사용자 정의 프롬프트를 쓰는 세션이 `snapshot`이 `true`일 때만 프롬프트를
기록했습니다.

## MCP 서버

### mcpServers()

사용자 정의 도구를 위한 Model Context Protocol 서버를 설정합니다.

```java
// SDK MCP server (in-process)
McpSdkServerConfig sdkServer = ClaudeSDK.createSdkMcpServer(
    "my-tools",
    new MyTools()
);

.mcpServers(Map.of("tools", sdkServer))

// External stdio server
McpStdioServerConfig externalServer = new McpStdioServerConfig(
    "node",
    List.of("server.js"),
    Map.of("NODE_ENV", "production")
);

.mcpServers(Map.of(
    "sdk", sdkServer,
    "external", externalServer
))

// From file path (passed as-is to --mcp-config; Java does not expand "~")
.mcpServers(Path.of(System.getProperty("user.home"), ".claude", "mcp_servers.json"))

// From an inline JSON string (also passed as-is to --mcp-config)
.mcpServersJson("""
    {"mcpServers": {
        "server1": {"type": "stdio", "command": "node", "args": ["server.js"]}
    }}
    """)
```

Map은 `--mcp-config`에 도달하기 전에 `{"mcpServers": {...}}` 형태로 직렬화됩니다. 경로나
JSON 문자열은 손대지 않고 그대로 전달되므로, JSON 문자열도 같은 최상위 `mcpServers` 키를
사용해야 합니다. 직렬화할 수 없는 Map은 `connect()`를 `CLIConnectionException`으로 실패시킵니다(0.2.6부터.
이전에는 경고와 함께 플래그가 빠졌습니다). 서버 구성에서 설정하지 않은 필드는 `null`로 보내지 않고 JSON에서
빠지므로, `new McpStdioServerConfig("node")`나 `new McpHttpServerConfig(url)`도 기대한 대로 로드됩니다.

## 권한 설정

### permissionMode()

도구 권한을 어떻게 처리할지 제어합니다.

```java
.permissionMode(PermissionMode.BYPASS_PERMISSIONS)
```

**모드**:
- `DEFAULT`(CLI의 기본값) — 표준 권한 동작
- `ACCEPT_EDITS` — 파일 편집은 자동 승인, 나머지는 확인
- `PLAN` — 계획 모드. 도구를 실행하지 않음
- `BYPASS_PERMISSIONS` — 권한 검사를 완전히 건너뜀
- `DONT_ASK` — 묻지 않음. 허용 규칙으로 미리 승인되지 않은 것은 모두 거부
- `AUTO` — 모델 분류기가 도구 호출마다 승인 또는 거부

### permissionPromptToolName()

권한 확인에 사용할 도구를 지정합니다(고급 기능, 보통 자동으로 설정됩니다).

```java
.permissionPromptToolName("stdio")
```

## 세션 관리

### continueConversation()

이전 대화를 이어갑니다.

```java
.continueConversation(true)  // Continue from last session
.continueConversation(false) // Start fresh (default)
```

`sessionStore`가 없으면 `--continue`를 보내고, CLI가 작업 디렉터리의 가장 최근 로컬 세션을 이어갑니다.
`sessionStore`가 있으면 대신 저장소가 정합니다. SDK는 저장소에서 곁가지가 아닌 가장 최근에 수정된 세션을 골라
재개합니다. 저장소에 이어갈 것이 없으면(세션이 없거나 곁가지만 있으면) 새 세션이 시작됩니다. 0.2.9부터
저장소가 있으면 `--continue`는 절대 전송되지 않습니다. 이전에는 CLI가 여전히 이를 받아 cwd의 가장 최근 로컬
트랜스크립트를 이어갔는데, 그것은 다른 저장소에 속한 것일 수 있었습니다. [sessionStore()](#sessionstore)를
참고하세요.

### resume()

ID로 특정 세션을 재개합니다.

```java
.resume("session-12345")
```

### sessionId()

새 세션에 사용할 세션 ID를 지정합니다.

```java
.sessionId("my-custom-session-id")
```

### forkSession()

재개한 세션을 새 세션으로 포크합니다(컨텍스트는 유지, ID는 새로 발급).

```java
.resume("session-12345")
.forkSession(true)
```

### sessionStore()

세션 트랜스크립트를 외부 저장소(S3, Postgres, Redis, 직접 만든 백엔드)에 미러링합니다. 설정하면 SDK는 CLI 호출에 `--session-mirror`를 추가하고 모든 트랜스크립트 줄을 `store.appendAsync(...)`로 전달합니다. 재개 시 `sessionStore`를 함께 쓰면 저장소의 내용을 임시 `CLAUDE_CONFIG_DIR`로 구체화하여 CLI가 로컬에서 대화를 이어받을 수 있게 합니다. 전체 기능은 [Session Store 안내서](./feature-session-store.md)를 참고하세요.

```java
import in.vidyalai.claude.sdk.types.session.InMemorySessionStore;

InMemorySessionStore store = new InMemorySessionStore();

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .build();
```

**검증 가드**(서브프로세스를 띄우기 전에 `IllegalArgumentException`으로 거부):
- `continueConversation + sessionStore`에는 `store.implementsListSessions()`가 필요합니다(`resume`도 설정한 경우는 제외). 이어갈 세션은 CLI가 아니라 저장소가 고릅니다. [continueConversation()](#continueconversation)을 참고하세요.
- `sessionStore + enableFileCheckpointing`은 거부됩니다 — 체크포인트는 로컬 디스크 전용입니다.

**결과는 저장소를 기다리지만 제어 호출은 기다리지 않습니다(0.2.7부터).** 각 `ResultMessage`와 그 뒤의 모든 메시지는 저장소가 그 턴을 추가할 때까지 보류되므로, 저장소에 없는 결과를 보게 되는 일은 없습니다. 그동안에도 리더는 계속 읽으므로 `interrupt()` 같은 제어 호출은 즉시 응답을 받고, CLI의 `canUseTool` 및 훅 요청도 처리됩니다. 따라서 이전 결과가 전달되기 전에 시작된 턴(미리 보낸 스트리밍 입력 프롬프트, 백그라운드 에이전트의 후속 턴)은 그 턴의 `tool_use`를 받기 전에 콜백이 실행될 수 있습니다. `receiveResponse()`가 반환된 뒤에 다음 프롬프트를 보내는 경우에는 영향이 없습니다. `close()`는 마지막 플러시를 기다립니다. 각 대기는 배처의 플러시 타임아웃(기본 181초)으로 제한됩니다. [Session Store 가이드](./feature-session-store.md#플러시-모드-batched-대-eager)를 참고하세요.

### sessionStoreFlush()

트랜스크립트 미러 항목을 설정된 `sessionStore`로 언제 내보낼지 제어합니다. 기본값은 `SessionStoreFlushMode.BATCHED`(턴마다 또는 버퍼가 넘칠 때 한 번 플러시)입니다. `SessionStoreFlushMode.EAGER`를 쓰면 프레임마다 백그라운드 플러시를 예약해 거의 실시간으로 전달합니다 — 추가 작업은 큐에 넣은 순서대로 직렬화되지만, 느린 어댑터가 결과 사이에 읽기 루프를 막지는 않습니다(각 `ResultMessage` 전의 플러시는 두 모드 모두에서 여전히 어댑터를 기다립니다). `sessionStore`가 설정되지 않았다면 무시됩니다.

```java
import in.vidyalai.claude.sdk.types.session.SessionStoreFlushMode;

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .sessionStoreFlush(SessionStoreFlushMode.EAGER)
    .build();
```

장단점은 [플러시 모드 (BATCHED 대 EAGER)](./feature-session-store.md#플러시-모드-batched-대-eager)를 참고하세요.

### loadTimeoutMs()

재개 구체화 과정에서 `store.loadAsync()`와 `listSubkeysAsync()` 호출마다 적용되는 타임아웃(밀리초)입니다. 기본값은 `60_000`. 어댑터가 이 시간 안에 끝나지 않으면 이터레이터가 멈춰 있는 대신 명확한 오류로 쿼리가 실패합니다.

```java
.loadTimeoutMs(30_000)  // 30 seconds
```

## 한도

### maxTurns()

대화의 최대 턴 수입니다.

```java
.maxTurns(10)  // Limit to 10 turns
```

`0`은 설정하지 않은 것으로 간주됩니다: Python SDK처럼 SDK가 `--max-turns`를 생략하므로 CLI의 기본값이 적용됩니다.
`model`, `fallbackModel`, `permissionPromptToolName`, `resume`, `sessionId`, `settings`의 빈 문자열과 빈
`mcpServersJson`도 마찬가지입니다: 0.2.6부터는 플래그를 빈 값으로 보내지 않고 생략합니다.

**사용 사례**:
- 예산 관리
- 대화가 통제를 벗어나는 것 방지
- 짧은 쿼리: `.maxTurns(1)`

### maxBudgetUsd()

미국 달러 기준 최대 비용입니다.

```java
.maxBudgetUsd(1.0)  // Limit to $1.00
```

예산을 넘기면 실행을 중단합니다.

### taskBudget()

토큰 단위의 API 측 작업 예산입니다. 설정하면 모델이 남은 토큰 예산을 인식합니다.

```java
.taskBudget(new TaskBudget(100000))  // 100K token budget
```

### maxBufferSize()

CLI의 stdout을 버퍼링할 최대 바이트 수입니다.

```java
.maxBufferSize(10 * 1024 * 1024)  // 10MB
```

기본값: 100MB. 출력이 클 때는 늘리세요.

### thinking()

**신규**: 확장 사고 동작을 세밀하게 설정합니다.

```java
// Adaptive thinking (32K token default)
.thinking(new ThinkingConfigAdaptive())

// Fixed token budget
.thinking(new ThinkingConfigEnabled(10000))

// Disable thinking
.thinking(new ThinkingConfigDisabled())
```

**타입**:
- `ThinkingConfigAdaptive` — 적응형 사고, 기본 32,000 토큰
- `ThinkingConfigEnabled(int budgetTokens)` — 고정 토큰 예산(0 이상. `0`은 `--max-thinking-tokens=0`으로 전송됩니다)
- `ThinkingConfigDisabled` — 사고 토큰 없음

**참고**: 이 옵션은 더 이상 권장하지 않는 `maxThinkingTokens()`보다 우선합니다.

전체 안내는 [확장 사고 설정](./feature-thinking-config.md)을 참고하세요.

### effort()

사고의 깊이/강도를 설정합니다. 오버로드가 두 개이며, 원시 문자열이나
타입 안전한 [`EffortLevel`](#effortlevel-열거형) 열거형 중 하나를 넘길 수 있습니다.

```java
// String overload
.effort("low")     // Minimal thinking, fastest responses
.effort("medium")  // Moderate thinking
.effort("high")    // Deep reasoning (default)
.effort("xhigh")   // Extended depth (Opus 4.7 only; falls back to "high")
.effort("max")     // Maximum reasoning

// Enum overload (recommended for type safety)
.effort(EffortLevel.HIGH)
.effort(EffortLevel.XHIGH)
.effort((EffortLevel) null)  // clear
```

**유효한 값**: `"low"`, `"medium"`, `"high"`, `"xhigh"`, `"max"`

`"xhigh"`는 Opus 4.7 전용이며 다른 모델에서는 `"high"`로 대체됩니다.

추론 깊이를 제어하려면 `thinking()`과 함께 사용합니다.

예제는 [확장 사고 설정](./feature-thinking-config.md)을 참고하세요.

### EffortLevel 열거형

`in.vidyalai.claude.sdk.types.config.EffortLevel`에 있는 공개 열거형으로, Python의
`EffortLevel` 타입 별칭에 대응합니다. 하위 SDK 래퍼가 이 타입을 직접 참조할 수 있도록
공개되어 있습니다.

| 상수 | 전송 값 | 설명 |
|----------|------------|-------------|
| `EffortLevel.LOW` | `"low"` | 최소한의 사고, 가장 빠른 응답 |
| `EffortLevel.MEDIUM` | `"medium"` | 적당한 사고 |
| `EffortLevel.HIGH` | `"high"` | 깊은 추론(기본값) |
| `EffortLevel.XHIGH` | `"xhigh"` | 확장 추론(Opus 4.7 전용, 그 외에는 `HIGH`로 대체) |
| `EffortLevel.MAX` | `"max"` | 최대한의 노력 |

도우미:
- `EffortLevel.getValue()`는 소문자 전송 값을 반환합니다(`@JsonValue` 직렬화기이기도 합니다).
- `EffortLevel.fromValue(String)`은 전송 값을 열거형 상수로 되돌립니다. 알 수 없는 값에는 `IllegalArgumentException`을 던집니다.

```java
EffortLevel level = EffortLevel.fromValue("xhigh");
String wire = level.getValue(); // "xhigh"
```

### maxThinkingTokens()

**더 이상 권장하지 않음**: 대신 `thinking()`을 사용하세요. adaptive, 토큰 예산을 지정한 활성화,
비활성화 중에서 고를 수 있습니다.

사고 블록의 최대 토큰 수입니다. 최신 모델에서는 이 값이 켜기/끄기로만 취급됩니다(0 = 비활성화,
그 밖의 값 = adaptive).

```java
.maxThinkingTokens(10000)  // Deprecated - use thinking() instead
```

### maxMsgQSize()

메시지 큐의 최대 크기입니다.

```java
.maxMsgQSize(1000)
```

기본값: 1000. 큐가 가득 차면 리더는 코드가 메시지를 가져갈 때까지 기다리므로(Python SDK의 await되는 send와 같은
백프레셔), 느린 소비자는 출력을 잃는 대신 CLI의 속도를 늦춥니다. 0.2.6 이전에는 큐가 5초 동안 가득 차 있으면 메시지가
버려졌습니다. 스트림의 끝과 모든 오류는 나중에 만든 이터레이터에도 항상 전달됩니다. 처리량이 많은 상황에서는
크기를 늘리세요.

이는 소프트 한도입니다(0.2.6부터). SDK가 보낸 제어 요청(`interrupt()`, `setModel()`, `getMcpStatus()`, ...)이 응답을
기다리는 동안에는 응답이 메시지와 같은 stdout으로 도착하므로 리더가 한도를 넘어 계속 읽습니다. 따라서 아무도 큐를
비우기 전에 한 제어 호출도 더는 가득 찬 큐 뒤에서 타임아웃되지 않습니다. 버려지는 것은 없고 순서도 유지됩니다.
느린 `sessionStore`를 위해 보류된 메시지도 한도에 포함되며, 보류된 메시지가 있는 동안에는 초과분에 `maxMsgQSize`의
네 배인 하드 상한이 있습니다(0.2.7부터): 보류된 메시지는 비울 수 없으므로, 상한을 넘으면 제어 요청이 대기 중이어도
리더가 기다리며, 이런 극단적인 경우에는 제어 호출이 타임아웃될 수 있습니다. 보류된 것이 없으면 상한도 없습니다.
값은 1 이상이어야 합니다: 더 작은 값은 `Builder.maxMsgQSize`가 `IllegalArgumentException`으로 거부합니다.

## 모델 설정

### model()

AI 모델을 설정합니다.

```java
.model("claude-sonnet-5")
```

**사용 가능한 모델**:
- `claude-opus-4-6` — 가장 뛰어나지만 비쌈
- `claude-sonnet-4-5` — 균형(기본값)
- `claude-haiku-4-5` — 빠르고 경제적

### fallbackModel()

기본 모델을 쓸 수 없을 때의 대체 모델입니다.

```java
.model("claude-opus-4-6")
.fallbackModel("claude-sonnet-4-5")
```

### betas()

베타 기능을 켭니다.

```java
.betas(List.of(
    SdkBeta.PROMPT_CACHING,
    SdkBeta.EXTENDED_THINKING
))
```

[Anthropic API Beta Headers](https://docs.anthropic.com/en/api/beta-headers)를 참고하세요.

## 작업 디렉터리와 CLI

### cwd()

파일 작업의 작업 디렉터리를 설정합니다.

```java
.cwd(Path.of("/path/to/project"))
```

**중요**: 경로가 올바르게 해석되도록 파일 작업에는 항상 설정하세요.

### cliPath()

Claude Code CLI의 사용자 지정 경로입니다.

```java
.cliPath(Path.of("/custom/path/to/claude"))
```

기본값: CLI를 탐색합니다. POSIX에서는 `PATH`를 먼저 보고, 이어서 흔히 쓰이는 설치 위치 몇 곳을 확인합니다.
Windows에서는 네이티브 `claude.exe`만 찾으며, 그것도 절대 경로인 `PATH` 항목에서만 찾은 뒤
`~/.local/bin/claude.exe`를 확인합니다. [전송 계층 → Windows CLI 탐색](./feature-transport-layer.md#windows-cli-탐색-순서-0121)을
참고하세요.

**래퍼 스크립트(0.2.9부터 호환성이 깨지는 변경):** 옵션 값은 이전처럼 두 개의 인자가 아니라 하나의
`--flag=value` 인자로 CLI에 도달합니다(예: `--model=claude-sonnet-5`). `--flag value` 쌍을 직접 파싱하는
`cliPath`의 래퍼는 `--flag=value`도 받아들여야 하며, `"$@"`를 그대로 넘기는 래퍼는 바꿀 필요가 없습니다.
`--settings`와 `--mcp-config`를 비롯한 몇몇 플래그는 두 개의 인자를 유지합니다. [전송 계층 → `--flag=value`
형태의 옵션 값](./feature-transport-layer.md#--flagvalue-형태의-옵션-값-029)을 참고하세요.

**Windows**: `.bat`/`.cmd` 경로(npm의 `claude.cmd` 심)는 거부됩니다 — OS가 이를 `cmd.exe`로 실행하고, `cmd.exe`가 명령줄을 다시 파싱하기 때문입니다. `claude.exe`를 가리키거나 아래의 `allowUnsafeWindowsBatchCli()`를 참고하세요.

### allowUnsafeWindowsBatchCli()

네이티브 `claude.exe`로 옮기기 어려운 배포 환경을 위해 Windows 배치 스크립트 거부를 면제합니다. 기본값은 `false`입니다.

```java
.cliPath(Path.of("C:\\Users\\Administrator\\AppData\\Roaming\\npm\\claude.cmd"))
.allowUnsafeWindowsBatchCli(true)
```

이것은 단순한 우회가 **아닙니다** — 아무 조건 없는 면제라면 `cmd.exe` 재파싱 구멍이 그대로 되살아납니다. 이 옵션을 켜면 추가로 다음이 적용됩니다.

1. **JVM에 `-Djdk.lang.Process.allowAmbiguousCommands=false`가 필요합니다.** 이 속성의 기본값은 `true`이며, 그 상태에서는 JDK가 배치 실행 시 공백 주위만 따옴표로 감쌉니다. `false`로 두면 `" < > & | ^`를 따옴표로 감싸고 따옴표가 포함된 인자를 거부합니다. 이 플래그가 없으면 `connect()`가 `CLIConnectionException`을 던집니다.
2. **모든 CLI 인자에서 `& | < > ^ % ! "`와 CR/LF를 거부**하고, 문제가 된 옵션을 알려 주는 `IllegalArgumentException`을 던집니다. `%`와 `!`는 JDK의 이스케이프 대상에 없고, 따옴표로 감싸도 `%VAR%` 확장을 막지 못합니다.
3. **감수한 위험을 알리는 `WARNING`을 기록**합니다.

이 옵트인을 켜면 `claude.exe`가 없을 때 CLI 탐색이 절대 경로인 `PATH` 항목에서 npm의 `claude.cmd` 심
(또는 `claude.bat`)을 반환할 수도 있으므로, `cliPath()`를 지정하지 않아도 됩니다. 옵트인하지 않으면 탐색은
결코 심을 반환하지 않습니다.

**남는 위험**: cmd.exe는 여전히 환경에서 `%VAR%`를 확장합니다. CLI 경로와 모든 인자 값이 관리자 통제 아래에 있는 곳에서만 사용하세요. POSIX에서는 무시됩니다. [전송 계층 → 배치 CLI 옵트인](./feature-transport-layer.md#windows-배치-cli-옵트인-0122)을 참고하세요.

### settings()

추가 설정 JSON 파일의 경로, 또는 인라인 JSON 문자열입니다.

```java
.settings("/path/to/settings.json")
.settings("{\"permissions\": {\"allow\": [\"Read\"]}}")
```

`sandbox()`가 없으면 값은 `--settings`에 그대로 전달됩니다. `sandbox()`도 설정되어 있으면 두 값이
하나의 JSON 문자열로 병합됩니다: `{`로 시작하고 `}`로 끝나는 값은 JSON으로 파싱되고, 그 밖의 값은
파일 경로로 읽힙니다. 상대 경로는 `cwd()`가 설정되어 있으면 CLI와 마찬가지로 그 디렉터리를 기준으로
해석되며, UTF-8 바이트 순서 표시(BOM)는 제거됩니다. 그런 다음 샌드박스 옵션이 설정의 `sandbox` 블록에 키
단위로 병합됩니다(0.2.9부터. 이전에는 블록을 대체했습니다). [settings와 병합하기](#settings와-병합하기)를
참고하세요. 이 설정은 CLI의 "플래그 설정(flag settings)" 계층으로 로드되며, 사용자가 제어하는 설정 중
우선순위가 가장 높습니다.

대부분의 옵션과 달리 `--settings`와 그 값은 두 개의 인자로 유지됩니다. Claude Code 2.0.69 이하는
`--settings=<value>`를 무시하기 때문입니다. `-`로 시작하는 경로는 같은 파일을 가리키는 `./<path>`로
전송되므로(0.2.9부터) CLI가 그것을 옵션으로 읽을 수 없습니다.

`sandbox()`가 설정되어 있고 `settings`가 null이면, `extraArgs`의 `"settings"` 항목이 그 자리에 쓰이며, 병합된
값을 대체하게 될 두 번째 `--settings` 플래그로 전송되는 일은 없습니다(0.2.9부터).
[extraArgs()](#extraargs)를 참고하세요.

설정을 병합할 수 없으면 `connect()`는 샌드박스 설정만으로 CLI를 실행하는 대신
`CLIConnectionException("Failed to load settings: ...")`으로 실패합니다. 샌드박스 설정만으로 실행하면
권한 규칙과 훅이 소리 없이 빠지기 때문입니다. 파일이 없거나 읽을 수 없는 경우, 디렉터리인 경우, (인라인이든
파일이든) JSON이 잘못된 경우, JSON이 객체가 아닌 경우, 객체 뒤에 내용이 더 있는 경우가 모두 해당합니다.
메시지에는 JSON 오류의 줄과 열이 담기지만, 비밀 정보가 들어 있을 수 있는 설정 텍스트는 결코 인용하지
않습니다:

| 문제 | 메시지 |
|---------|---------|
| 잘못된 JSON, 또는 객체 뒤에 내용이 더 있음 | `Failed to load settings: not valid JSON (line L, column C)` |
| 파일을 읽을 수 없음 | `Failed to load settings: cannot read <path> (<exception class>)` |
| 파일로 읽을 수 없고 `{`를 포함함(잘못된 인라인 JSON일 가능성) | `Failed to load settings: not valid JSON and not a readable file (<exception class>)` |
| 파일이 객체가 아닌 JSON을 담고 있음 | `Failed to load settings: <path> must contain a JSON object, got <type>` |

### addDirs()

컨텍스트에 추가할 디렉터리입니다.

```java
.addDirs(List.of(
    Path.of("/path/to/lib"),
    Path.of("/path/to/docs")
))
```

## 환경 변수

### env()

CLI 프로세스의 환경 변수를 설정합니다.

```java
.env(Map.of(
    "API_KEY", "secret-key",
    "DEBUG", "true",
    "NODE_ENV", "production"
))
```

이 Map은 부모 프로세스의 환경 위에 병합됩니다: 여기 지정한 항목이 상속된 값을 재정의합니다. 상속된
집합에서 `CLAUDECODE`는 제거되고, `CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP`은 항상 제거됩니다. 바깥쪽 SDK
세션에서 상속된 값은 그 세션의 애플리케이션을 가리키기 때문입니다. 전송 계층은 다음 변수도 설정합니다:

| 변수 | 설정 시점 | 여기서 재정의 가능 |
|----------|------|------------------|
| `CLAUDE_CODE_ENTRYPOINT=sdk-java` | 항상 | 예 |
| `CLAUDE_AGENT_SDK_VERSION` | 항상 | 아니요 |
| `CLAUDE_AGENT_SDK_CLIENT_APP` | `clientApp(...)`이 설정된 경우([clientApp()](#clientapp) 참고) | 아니요: `clientApp()`이 우선 |
| `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` | 이 Map이나 상속된 환경에 (대소문자와 무관하게) 이미 이름이 있지 않은 경우 | 예 |
| `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true` | `enableFileCheckpointing(true)` | — |
| `PWD` | `cwd(...)`가 설정된 경우 | — |
| `TRACEPARENT` / `TRACESTATE` | OpenTelemetry 스팬이 활성화된 경우([트레이스 컨텍스트](./feature-trace-context.md) 참고) | 예 |

여기서 설정하는 두 변수는 일회성 질의가 훅과 SDK MCP 호출을 위해 stdin을 얼마나 오래 열어 두는지를
조정합니다([아키텍처 → stdin 수명 주기](./architecture.md#stdin-수명-주기와-실행의-끝) 참고):
`CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`는 턴 사이의 대기 시간 상한을 정하고(기본값 `600000`,
`0`이면 제한 없음), `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1`은 CLI의 `session_state_changed`
프레임을 받도록 옵트인합니다.

### clientApp()

API 요청에 전송되는 애플리케이션 또는 라이브러리 식별자입니다.

```java
.clientApp("my-app/1.0.0")
```

CLI 하위 프로세스에 `CLAUDE_AGENT_SDK_CLIENT_APP`을 설정합니다. `env()`나 상속된 환경에 있는 같은 변수의
값보다 우선합니다. 식별자를 보내지 않으려면 `""`를 넘기세요. `null`(기본값)은 환경을 그대로 둡니다. 값은
HTTP 헤더에서 유효해야 합니다. U+00FF보다 큰 문자가 있으면 모든 요청이 멈춥니다.

Python SDK와 달리 이 SDK는 기본 식별자를 결코 유도하지 않습니다. Python은 휠에 번들된 CLI에 대해서만
식별자를 유도하는데, 이 SDK는 번들 CLI를 제공하지 않습니다.

### extraArgs()

임의의 CLI 플래그를 전달합니다.

```java
.extraArgs(Map.of(
    "replay-user-messages", "",   // flag with no value: --replay-user-messages
    "debug", "api"                // flag with a value: --debug api
))
```

키는 앞의 `--`를 **뺀** 플래그 이름이며, `--`는 전송 계층이 붙입니다. 값이 `null`이거나 비어
있으면 값 없는 플래그로 내보냅니다. `-`로 시작하는 값은 별도의 플래그로 파싱되지 않도록
`--flag=value` 형태로 보내고, 그 밖의 값은 두 개의 토큰으로 보냅니다. 이는 0.2.9부터 모두 `--flag=value`로
전송되는 SDK 자체 옵션과 다릅니다. 추가 인자는 CLI가 값 없이 선언한 플래그를 가리킬 수 있고, CLI는 그런
플래그에 대한 `--flag=value`를 거부하기 때문입니다.

[`sandbox()`](#sandbox)가 설정되어 있으면 `"settings"` 항목은 플래그로 전송되지 않습니다(0.2.9부터). Claude
Code는 마지막 `--settings` 플래그만 읽으므로, 이전에는 그것이 병합된 설정과 샌드박스를 대체했습니다.
`settings()`가 null이면 그 항목의 값이 그 자리에서 샌드박스와 병합되고, `settings()`가 설정되어 있으면 그
항목은 무시됩니다.

0.2.6부터 맵에 `null` 값(Python SDK에서 값 없는 플래그를 표기하는 방식)을 넣을 수 있으며, 플래그는 맵의 순회
순서대로 전달됩니다. `Map.of`는 null을 담을 수 없고 순서가 정해져 있지 않으므로, 둘 중 하나라도 중요하면
`LinkedHashMap`을 쓰세요:

```java
Map<String, String> flags = new LinkedHashMap<>();
flags.put("replay-user-messages", null);   // --replay-user-messages
flags.put("debug", "api");                  // --debug api, always after it
.extraArgs(flags)
```

## 콜백

### canUseTool()

도구에 대한 사용자 정의 권한 콜백입니다. `permissionPromptToolName`과 함께 쓸 수 없습니다.

```java
.canUseTool((toolName, input, context) -> {
    // Check permission
    if (isAllowed(toolName)) {
        return CompletableFuture.completedFuture(
            new PermissionResultAllow()
        );
    } else {
        return CompletableFuture.completedFuture(
            new PermissionResultDeny("Tool not allowed")
        );
    }
})
```

**시그니처**(`ClaudeAgentOptions.CanUseTool`):
```java
CompletableFuture<PermissionResult> apply(String toolName, Map<String, Object> input,
        ToolPermissionContext context);
```

### askWhenAutoModeCannotCheck()

auto 모드가 검사할 수 없는 도구 호출에 대해 `canUseTool`에 묻습니다(0.2.9부터).

```java
.permissionMode(PermissionMode.AUTO)
.canUseTool(askAPerson)
.askWhenAutoModeCannotCheck(true)
```

auto 모드의 안전성 검사를 사용할 수 없는 경우(예: 이를 누락시키는 게이트웨이 뒤에 있을 때) CLI는 그 검사가
필요한 호출을 거부합니다. 이 옵션을 켜면 대신 그 호출을 `ToolPermissionContext.autoModeUnchecked()`가 `true`로
설정된 상태로 `canUseTool`에 보냅니다. 그런 호출은 사람에게 보여 주세요. `decisionReason()`에 보여 줄 문장이
담겨 있는데, 그것은 도구 자신이 묻는 이유일 수 있으므로 아무것도 그 호출을 검사하지 않았다는 사실도 함께
알리세요. 허용은 그 호출에만 적용되므로, CLI는 함께 반환된 `updatedPermissions`를 버립니다.
[권한 → 검사할 수 없는 auto 모드 호출](./feature-permissions.md#검사할-수-없는-auto-모드-호출)을 참고하세요.

- 사람이 `canUseTool`에 응답하는 경우에만 켜세요. 모든 것을 허용하는 콜백이라면 그 호출들이 아무 검사 없이
  실행됩니다.
- 검사가 실패하거나 시간 초과된 경우와 auto 모드 거부 규칙에 걸린 경우에는 호출이 계속 거부됩니다.
- `canUseTool`이 없으면 효과가 없습니다.
- `initialize` 제어 요청으로(CLI 플래그 없음) `true`일 때만 전송됩니다. Claude Code 2.1.339 이상이 필요하며,
  이전 버전은 이 필드를 무시하고 계속 호출을 거부합니다.

TypeScript SDK의 `askWhenAutoModeCannotCheck`, Python SDK의 `ask_when_auto_mode_cannot_check`에 대응합니다.

### stderrCallback()

CLI의 stderr 출력을 받습니다. CLI가 내보내는 stderr 한 줄마다 한 번씩 호출됩니다. stderr는 이 콜백을 설정했을 때만
파이프됩니다. 콜백이 없으면 0.2.6부터 Python SDK와 마찬가지로 CLI가 JVM의 stderr를 물려받으므로, 그 출력이 여러분
프로세스의 stderr에 나타납니다. (이전에는 파이프되었지만 읽히지 않아서, 파이프 버퍼보다 많이 쓰고 나면 CLI가 블로킹될
수 있었습니다.)

줄은 Python SDK와 같은 방식으로 구분됩니다: `\n`에서만 나누고(진행률 줄이 쓰는 단독 `\r`은 줄 안에 남습니다), 끝의
공백은 제거하며, 빈 줄은 건너뜁니다. `maxBufferSize`보다 긴 줄은 여러 조각으로 나누어 전달되고, 줄바꿈 없는 마지막
줄도 여전히 전달됩니다.

```java
.stderrCallback(line -> {
    System.err.println("CLI stderr: " + line);
})
```

**예외 격리**: 콜백이 예외를 던지더라도 예외는 잡혀서 `FINE` 수준으로 기록되고(`java.util.logging`), stderr 읽기는 계속됩니다. 버그가 있는 콜백이 조용히 읽기 루프를 끝내고 이후 세션 내내 stderr 줄을 전부 잃게 만드는 일은 더 이상 없습니다.

## 훅

### hooks()

수명 주기 이벤트에 훅 콜백을 등록합니다.

```java
HookMatcher.HookCallback beforeRead = (input, context) -> {
    System.out.println("About to read file");
    return CompletableFuture.completedFuture(HookOutput.empty());
};

.hooks(Map.of(
    HookEvent.PRE_TOOL_USE, List.of(new HookMatcher("Read", List.of(beforeRead)))
))
```

콜백은 타입 지정된 `HookInput`과 `HookContext`를 받아 `CompletableFuture<HookOutput>`을 반환합니다. 입력,
출력, 훅별 출력은 [훅](./feature-hooks.md)을 참고하세요.

matcher에는 타임아웃과 `onFailure` 정책도 지정할 수 있습니다. `HookOnFailure.BLOCK`이면 실패한 콜백이
동작을 실행시키는 대신 차단합니다:

```java
new HookMatcher("Bash", List.of(guard), null, HookOnFailure.BLOCK)
```

[훅 → 실패 정책(`onFailure`)](./feature-hooks.md#실패-정책onfailure)을 참고하세요.

**사용 가능한 이벤트**:
- `PRE_TOOL_USE` — 도구 실행 전
- `POST_TOOL_USE` — 도구 성공 후
- `POST_TOOL_USE_FAILURE` — 도구 실패 후
- `USER_PROMPT_SUBMIT` — 사용자가 메시지를 보냄
- `STOP` — 세션 중지
- `SUBAGENT_START` — 서브에이전트 시작
- `SUBAGENT_STOP` — 서브에이전트 중지
- `PRE_COMPACT` — 메시지 압축 전
- `NOTIFICATION` — 알림 이벤트
- `PERMISSION_REQUEST` — 권한 요청

## 고급 기능

### user()

**더 이상 권장되지 않으며, Java SDK에서는 지원되지 않습니다.** Python SDK는 CLI 서브프로세스를 이 OS
사용자로 실행하지만, Java의 `ProcessBuilder`는 사용자를 바꿀 수 없습니다. 0.2.5까지는 이 옵션을 받아들이고 조용히
무시했으므로 CLI가 JVM의 사용자로 실행되었습니다. 0.2.6부터는 이 값이 설정되면 `connect()`(와
`ClaudeSDK.query(...)`)가 `CLIConnectionException`으로 실패합니다. 옵션에서 제거하세요. CLI를 다른 사용자로
실행하려면 [`cliPath()`](#clipath)가 사용자를 바꾸는 래퍼 스크립트(예: `sudo -u <user> claude "$@"`를 실행하는
스크립트)를 가리키게 하세요.

### includePartialMessages()

부분 메시지 스트리밍을 켭니다.

```java
.includePartialMessages(true)
```

콘텐츠가 생성되는 동안 델타가 담긴 `StreamEvent` 메시지를 API 스트림 이벤트마다 하나씩 받습니다.

### verbatimPrompts()

모든 프롬프트를 작성된 그대로 Claude에 전달합니다.

```java
.verbatimPrompts(true)
```

Claude Code는 보통 프롬프트 텍스트 안의 `@/absolute/path`를 그 파일의 내용으로 확장하며, 이는 작업
디렉터리 바깥이라도 도구 호출 없이 일어납니다. 또한 맨 앞의 `/command`는 슬래시 명령으로
디스패치합니다. 사용자가 직접 입력한 텍스트에는 알맞은 동작이지만, 애플리케이션이 다른 곳(이전 턴,
도구 결과, 서드파티 콘텐츠)에서 조립한 텍스트에는 맞지 않습니다. 이 옵션을 켜면 SDK가 쓰는 모든
사용자 메시지에 `client_composed: true` 표시가 붙고, Claude Code는 이를 주어진 그대로 전달합니다.
`ClaudeSDK.query`의 문자열 프롬프트와 스트리밍 프롬프트, 그리고 `ClaudeSDKClient.connect(String)`,
`query(String)`, `query(Iterator)`가 모두 해당됩니다.

- 표시는 사본에 붙습니다. 여러분의 메시지 Map은 절대 수정되지 않습니다.
- 옵션이 켜져 있는 동안에는 스트리밍 메시지의 `client_composed` 값을 모두 덮어씁니다. 턴 단위로
  제어하려면 옵션을 끈 채로 개별 스트리밍 메시지에 `"client_composed": true`를 넣으세요. SDK는
  이를 손대지 않고 그대로 전달합니다.
- 현재 Claude Code 버전에서는 verbatim 턴이 턴 시작 시의 첨부 단계도 건너뜁니다:
  `@server:resource` MCP 멘션은 확장되지 않고, 보통 함께 첨부되는 컨텍스트(중첩된 `CLAUDE.md`와
  규칙 파일, 스킬 및 도구 목록, 그 밖의 턴별 알림) 없이 프롬프트가 전송됩니다. 그 컨텍스트의 대부분은
  대신 턴의 첫 도구 호출 이후에 도착합니다.
- Claude Code 2.1.248 이상이 필요합니다. 더 오래된 버전은 이 필드를 무시하며, 전송 계층은 연결 시점에
  그런 버전을 감지하면 `WARNING`을 기록합니다.

`examples/VerbatimPromptsExample.java`를 참고하세요.

### forwardSubagentText()

서브에이전트의 텍스트 블록과 사고 블록을 메시지 스트림으로 전달합니다.

```java
.forwardSubagentText(true)
```

기본적으로는 서브에이전트의 `tool_use` / `tool_result` 블록만 상위 스트림에 도달하며,
`parentToolUseId`가 그 서브에이전트를 만든 Agent `tool_use` 블록의 id인
`AssistantMessage` / `UserMessage` 객체 형태로 전달됩니다. 진행 상황을 알리기에는 충분하지만
서브에이전트가 무슨 말을 했는지 보여주기에는 부족합니다. 이 옵션을 켜면 텍스트와 사고 블록도
같은 방식으로 도착합니다.

플래그가 아니라 `initialize` 제어 요청으로 CLI에 전달되며, 켜져 있을 때만 보냅니다.
오래된 CLI는 무시합니다.
[Agents → 서브에이전트 출력 관찰하기](./feature-agents.md#서브에이전트-출력-관찰하기)를 참고하세요.

### waitForBackgroundAgents()

`ClaudeSDKClient.receiveResponse()`가 백그라운드 서브에이전트를 기다리게 합니다(0.2.9부터).

```java
.waitForBackgroundAgents(true)
```

기본적으로 `receiveResponse()`는 첫 번째 `ResultMessage`에서 멈춥니다. Claude가 백그라운드에서 시작한
서브에이전트는 그때도 아직 실행 중일 수 있습니다. 서브에이전트가 끝나면 Claude는 그 결과를 처리하기 위해 자체
턴을 실행하고, 그 턴의 메시지는 다음 읽기를 기다립니다. 서브에이전트가 아직 실행 중일 때 앱이 `disconnect()`를
호출하면 서브에이전트는 중지되고 그 작업은 사라집니다.

이 옵션을 켜면 `receiveResponse()`는 그 이후 턴들의 `ResultMessage` 객체를 포함해, Claude가 유휴 상태라고
보고할 때까지 메시지를 계속 반환합니다. 그러면 응답에 `ResultMessage` 객체가 여러 개 담길 수 있고, 다른
메시지로 끝날 수도 있습니다.

- 내 프롬프트에 대한 응답이 도착한 뒤 다른 프롬프트를 보내면 대기가 일찍 끝납니다.
- SDK가 시작을 확인한 백그라운드 서브에이전트나 워크플로가 아직 실행 중인 동안에는 시간 제한이 없습니다. 그
  밖에 턴 사이에 Claude를 바쁘게 하는 것은 새 턴이 시작되지 않은 채 `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS`가
  지나면 대기를 끝냅니다. 값은 밀리초이며 `env()`에서, 그다음 프로세스 환경에서 읽습니다. 기본값은 10분이고
  `0`이면 제한이 없습니다. Claude가 권한 요청에 대한 `canUseTool` 콜백의 응답을 기다리는 동안에는 그 시계가
  멈춥니다.
- 백그라운드 셸 명령(`run_in_background`를 쓴 `Bash`)은 기다리지 않습니다. Claude Code는 그것을 작업 중인
  상태로 치지 않습니다.
- Claude Code 2.1.284 이상이 필요하며, `CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0`이나
  `CLAUDE_CODE_SDK_READS_SESSION_STATE=0`이 설정되어 있으면 효과가 없습니다. 그 경우 `receiveResponse()`는
  이전처럼 첫 번째 결과에서 멈춥니다.
- 결과를 프롬프트와 대응시키기 위해 모든 프롬프트는 `uuid`와 함께 전송됩니다(스트리밍 메시지에 직접 설정한
  비어 있지 않은 문자열 `uuid`는 유지됩니다).
- `ClaudeSDK.query()`는 이 옵션을 무시합니다. 옵션은 세션이 시작될 때 읽힙니다.

Python SDK의 `wait_for_background_agents`를 따른 것입니다. [대화형 세션 → 백그라운드 서브에이전트
기다리기](./feature-interactive-conversations.md#백그라운드-서브에이전트-기다리기)를 참고하세요.

### agents()

사용자 정의 에이전트 구성을 정의합니다.

```java
.agents(Map.of(
    "my-agent", new AgentDefinition(
        "Custom agent",
        "claude-sonnet-4-5",
        List.of("Read", "Write"),
        "You are a specialized agent"
    )
))
```

### settingSources()

어떤 설정 파일을 읽을지 제어합니다.

```java
.settingSources(List.of(
    SettingSource.USER,     // ~/.claude/
    SettingSource.PROJECT,  // .claude/ in project
    SettingSource.LOCAL     // .claude.local/
))
```

**빈 목록은 모든 소스를 끕니다.** `List.of()`를 넘기면 CLI에 `--setting-sources=`(빈 값)가 전달되어 파일 시스템의 모든 설정 소스가 억제됩니다. 옵션을 **완전히 생략하면**(기본값) `--setting-sources` 플래그 자체가 붙지 않고 CLI가 모든 소스를 불러오는 자체 기본값을 적용합니다.

세션을 파일 시스템 설정과 격리하려면 `List.of()`를 쓰세요. 예를 들어 `cwd`를 신뢰할 수 없을 때가 그렇습니다. 프로젝트 설정은 훅을 실행할 수 있기 때문입니다. `CLAUDE.md` 파일을 불러오려면 `SettingSource.PROJECT`를 포함하세요.

### skills() / skillsAll()

메인 세션을 위한 최상위 스킬 허용 목록입니다. SDK는 해당하는 `Skill(name)` 항목을 `allowedTools`에 자동으로 주입하고 `settingSources`를 user/project로 기본 설정하므로, CLI가 별도 설정 없이 설치된 스킬을 찾아냅니다. 이 목록은 initialize 제어 요청으로도 전달되어, 이를 지원하는 CLI가 시스템 프롬프트에 어떤 스킬을 올릴지 걸러낼 수 있습니다(오래된 CLI는 이 필드를 무시합니다).

```java
// Enable every discovered skill
.skillsAll()

// Enable only the listed skills
.skills(List.of("commit", "review"))

// Suppress every skill from the listing
.skills(List.of())
```

세 가지 모드:

| 빌더 호출 | `allowedTools` 주입 | `settingSources` 기본값 | initialize 전송 필드 |
|---|---|---|---|
| _생략_(null) | 없음 | 없음 | 생략 |
| `.skillsAll()` | 맨 `Skill` 추가 | `[user, project]` | 생략 |
| `.skills(List.of("a", "b"))` | `Skill(a)`, `Skill(b)` 추가 | `[user, project]` | `["a", "b"]` |
| `.skills(List.of())` | 없음 | `[user, project]` | `[]` |

동작 세부 사항:
- **멱등한 주입** — `allowedTools`에 이미 `Skill`이나 `Skill(name)`이 있으면 SDK는 중복해서 넣지 않습니다.
- **원본을 바꾸지 않음** — 스킬 기본값을 적용할 때 새 목록을 만듭니다. 원래의 `ClaudeAgentOptions`는 수정되지 않습니다.
- **명시적 `settingSources`가 우선** — `.skills(...)`와 함께 `.settingSources(...)`를 설정했다면 그 값이 유지됩니다.
- **이름을 검증합니다**(0.1.22) — 나열한 이름은 스킬 SKILL.md의 `name`이나 디렉터리 이름, 또는 `plugin:skill`이어야 합니다. 규칙 구분자(괄호, 쉼표), 제어 문자, 와일드카드(`"*"`, `"pdf:*"`), 앞의 `/`, 앞뒤 공백은 `connect()`에서 `IllegalArgumentException`을 발생시킵니다. **호환성 깨짐**: `skills(List.of("*"))`와 `skills(List.of("plugin:*"))`은 예전에는 와일드카드 규칙을 만들었지만 이제 예외를 던집니다 — `.skillsAll()`을 사용하세요. [Skills → 이름 검증](./feature-skills.md#이름-검증-0122)을 참고하세요.
- **샌드박스가 아니라 컨텍스트 필터** — 나열되지 않은 스킬은 모델의 목록에서 숨겨지고 `Skill` 도구로 호출할 수 없지만, 파일은 디스크에 그대로 있습니다. `Read`/`Bash`가 있는 세션은 `.claude/skills/**`에 직접 접근할 수 있습니다.

### sandbox()

Claude Code가 Bash 명령을 실행하는 샌드박스를 설정합니다.

활성화하면 Bash 명령은 읽고, 쓰고, 접근할 수 있는 대상을 제한하는 샌드박스 안에서 실행되며, `filesystem`,
`network`, `credentials` 구성 요소가 그 제한을 정합니다. 이 제한은 샌드박스된 명령에만 적용됩니다. `Read`,
`Edit`, `WebFetch` 같은 Claude Code 자체 도구는 대신 권한 규칙을 따르며, `Read`와 `Edit` 규칙은 샌드박스의
파일 시스템 목록에도 추가됩니다. 샌드박스를 설정하면 `settings()`가 전달되는 방식도 달라집니다.
[settings와 병합하기](#settings와-병합하기)를 참고하세요.

```java
// Minimal: just enable sandboxing.
.sandbox(new SandboxSettings(true))
```

모든 구성 요소는 선택 사항입니다. `null`이면 설정하지 않은 것이며 JSON에서도 빠집니다. 구성 요소가 많을 때는
위치 기반 생성자보다 `SandboxSettings.builder()`와 `SandboxNetworkConfig.builder()`(0.2.9부터)가 더 읽기
좋습니다:

```java
SandboxSettings sandbox = SandboxSettings.builder()
    .enabled(true)
    .autoAllowBashIfSandboxed(true)
    .excludedCommands(List.of("git"))
    .failIfUnavailable(true)
    .network(SandboxNetworkConfig.builder()
        .allowedDomains(List.of("api.example.com", "*.npmjs.org"))
        .deniedDomains(List.of("malicious.example.com"))
        .allowUnixSockets(List.of("/var/run/docker.sock"))
        .allowLocalBinding(true)
        .build())
    .filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.ssh")))
    .credentials(SandboxCredentialsConfig.ofEnvVars(List.of(
        new SandboxCredentialEnvVarEntry("GITHUB_TOKEN", SandboxCredentialMode.MASK))))
    .build();

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sandbox(sandbox)
    .build();
```

0.2.9 이전의 위치 기반 생성자도 계속 동작하며 새 구성 요소는 `null`로 둡니다. `SandboxSettings`의 인자 7개짜리
생성자(`enableWeakerNestedSandbox`까지), 그리고 `SandboxNetworkConfig`의 인자 9개짜리(`socksProxyPort`까지)와
인자 5개짜리
`(allowUnixSockets, allowAllUnixSockets, allowLocalBinding, httpProxyPort, socksProxyPort)`
생성자가 해당합니다. 아래의 모든 타입은 `in.vidyalai.claude.sdk.types.config`에 있으며, 모든 JSON 키는 구성
요소의 이름과 같습니다.

#### SandboxSettings

| 구성 요소 | 타입 | 설명 |
|-----------|------|-------------|
| `enabled` | `Boolean` | Bash 샌드박싱 활성화(macOS와 Linux 전용). 기본값 `false` |
| `autoAllowBashIfSandboxed` | `Boolean` | 샌드박스 안에서는 Bash 명령을 자동 승인. 기본값 `true` |
| `excludedCommands` | `List<String>` | 샌드박스 밖에서 실행되는 명령. 예: `git`, `docker` |
| `allowUnsandboxedCommands` | `Boolean` | `dangerouslyDisableSandbox`로 명령이 샌드박스를 우회하도록 허용. `false`이면 모든 명령이 샌드박스 안에서 실행됩니다(또는 `excludedCommands`에 있어야 함). 기본값 `true` |
| `network` | `SandboxNetworkConfig` | 샌드박스된 명령의 네트워크 접근 |
| `ignoreViolations` | `SandboxIgnoreViolations` | 보고하지 않을 위반(아래 참고) |
| `enableWeakerNestedSandbox` | `Boolean` | 권한 없는 Docker 환경을 위한 약한 샌드박스(Linux 전용). 보안을 낮춥니다. 기본값 `false` |
| `failIfUnavailable` | `Boolean` | `enabled`가 `true`인데 샌드박스를 시작할 수 없으면 시작 시 오류로 종료. `false`이면 대신 경고와 함께 샌드박스 없이 명령을 실행합니다. 기본값 `false`. 0.2.9부터 |
| `filesystem` | `SandboxFilesystemConfig` | 샌드박스된 명령의 파일 시스템 접근. 0.2.9부터 |
| `credentials` | `SandboxCredentialsConfig` | 샌드박스된 명령에게 숨길 자격 증명 파일과 환경 변수. 0.2.9부터 |
| `enableWeakerNetworkIsolation` | `Boolean` | macOS 전용: 일부 도구가 사용자 정의 프록시를 통해 TLS 인증서를 확인할 때 필요한 `trustd` 서비스 접근 허용. 보안을 낮춥니다. 기본값 `false`. 0.2.9부터 |
| `allowAppleEvents` | `Boolean` | macOS 전용: 샌드박스된 명령이 Apple Events를 보내도록 허용. 이를 통해 샌드박스 밖의 다른 애플리케이션을 실행할 수 있습니다. 기본값 `false`. 0.2.9부터 |
| `ripgrep` | `SandboxRipgrepConfig` | 사용자 정의 ripgrep 명령. 0.2.9부터 |

`ignoreViolations`는 `SandboxIgnoreViolations`를 받습니다: 명령 패턴(모든 명령은 `"*"`)에서 위반 텍스트의
부분 문자열로 가는 Map입니다. 명령의 텍스트가 패턴을 포함하고 위반의 텍스트가 그 문자열 중 하나를 포함하면
해당 위반은 보고되지 않습니다. 두 검사 모두 glob이 아닌 단순 부분 문자열 일치이며, 이 설정은 샌드박스가
무엇을 차단하는지가 아니라 어떤 위반이 보고되는지를 바꿉니다. 직렬화하면 Map 그대로가 됩니다:

```java
SandboxIgnoreViolations.forAllCommands(List.of("/etc/hosts"))   // {"*": ["/etc/hosts"]}

SandboxIgnoreViolations.of(Map.of(
    SandboxIgnoreViolations.ALL_COMMANDS, List.of("/etc/hosts"),
    "npm test", List.of("registry.npmjs.org")))
```

0.2.4 이전의 deprecated된 `(file, network)` 생성자는 두 목록을 모두 `"*"` 아래에 넣습니다.

#### SandboxNetworkConfig

| 구성 요소 | 타입 | 설명 |
|-----------|------|-------------|
| `allowedDomains` | `List<String>` | 샌드박스 프로세스가 접근할 수 있는 도메인 |
| `deniedDomains` | `List<String>` | `allowedDomains`에 일치하더라도 항상 차단되는 도메인 |
| `allowManagedDomainsOnly` | `Boolean` | 관리 설정에서 `true`이면 관리 설정의 `allowedDomains`만 적용 |
| `allowUnixSockets` | `List<String>` | 샌드박스 안에서 접근할 수 있는 Unix 소켓 경로(예: SSH 에이전트) |
| `allowAllUnixSockets` | `Boolean` | 모든 Unix 소켓 허용(덜 안전함) |
| `allowLocalBinding` | `Boolean` | localhost 포트에 바인딩 허용(macOS 전용) |
| `allowMachLookup` | `List<String>` | macOS 전용: 허용할 XPC/Mach 서비스 이름. 끝에 오는 와일드카드 지원 |
| `httpProxyPort` | `Integer` | 직접 프록시를 쓰는 경우 HTTP 프록시 포트 |
| `socksProxyPort` | `Integer` | 직접 프록시를 쓰는 경우 SOCKS5 프록시 포트 |
| `strictAllowlist` | `Boolean` | `true`이면 `allowedDomains`에 없는 호스트를 묻지 않고 거부. 샌드박스된 명령에만 적용. 0.2.9부터 |
| `tlsTerminate` | `SandboxTlsTerminateConfig` | 실험적 기능. 주어진 CA 인증서와 키를 사용해 샌드박스의 프록시가 HTTPS 요청 본문을 볼 수 있게 함. 0.2.9부터 |

`SandboxTlsTerminateConfig(caCertPath, caKeyPath)`는 CA 인증서와 그 개인 키의 경로를 담습니다.
`new SandboxTlsTerminateConfig()`는 둘 다 생략하므로, 샌드박스가 세션용 인증서를 생성합니다.

#### SandboxFilesystemConfig (0.2.9부터)

| 구성 요소 | 타입 | 설명 |
|-----------|------|-------------|
| `allowWrite` | `List<String>` | 샌드박스된 명령이 추가로 쓸 수 있는 경로. `Edit` 허용 규칙의 경로와 합쳐짐 |
| `denyWrite` | `List<String>` | 샌드박스된 명령이 쓸 수 없는 경로. `Edit` 거부 규칙의 경로와 합쳐짐 |
| `denyRead` | `List<String>` | 샌드박스된 명령이 읽을 수 없는 경로. `Read` 거부 규칙의 경로와 합쳐짐 |
| `allowRead` | `List<String>` | `denyRead` 안에서 다시 읽을 수 있게 할 경로 |
| `allowManagedReadPathsOnly` | `Boolean` | 관리 설정에서 `true`이면 관리 설정의 `allowRead` 경로만 사용 |
| `disabled` | `Boolean` | macOS와 Linux 전용: 네트워크 격리는 유지하면서 파일 시스템 격리를 끔. 이렇게 하면 `denyRead`, `credentials.files`의 거부 항목, 그리고 Claude Code가 마스킹할 수 없어서 거부하는 마스크 항목도 빠집니다. 기본값 `false` |

`SandboxFilesystemConfig.denyingRead(paths)`는 `denyRead`만 설정한 인스턴스를 만듭니다.

#### SandboxCredentialsConfig (0.2.9부터)

| 구성 요소 | 타입 | 설명 |
|-----------|------|-------------|
| `files` | `List<SandboxCredentialFileEntry>` | 보호할 자격 증명 파일이나 디렉터리 |
| `envVars` | `List<SandboxCredentialEnvVarEntry>` | 보호할 환경 변수 |
| `allowPlaintextInject` | `Boolean` | 실제 값을 평문 HTTP로 보내는 것을 허용. 기본값 `false` |
| `awsPairs` | `List<SandboxAwsPair>` | 표준 AWS 변수 이름이 아닌 경우, 하나의 AWS 자격 증명을 이루는 마스킹된 변수들 |
| `sigv4` | `SandboxSigv4Config` | 프록시가 다시 서명할 수 없는 AWS 요청의 처리 방식 |

`SandboxCredentialsConfig.ofFiles(files)`와 `ofEnvVars(envVars)`는 해당 목록만 설정한 인스턴스를 만듭니다.

자격 증명 항목은 두 가지 `SandboxCredentialMode` 중 하나로 보호됩니다. `DENY`(`"deny"`)는 파일 읽기를 막거나
변수를 해제하고, `MASK`(`"mask"`)는 샌드박스된 명령에게 자리 표시자를 보여 주며, 프록시가 나가는 길에 그것을
실제 값으로 바꿉니다. macOS와 Windows에서는 파일에 대해 mask가 deny처럼 동작합니다.

`SandboxCredentialFileEntry`(`path`와 `mode`는 필수이며, `(path, mode)` 생성자는 이 둘만 설정합니다):

| 구성 요소 | 타입 | 설명 |
|-----------|------|-------------|
| `path` | `String` | 파일이나 디렉터리 경로. 필수 |
| `mode` | `SandboxCredentialMode` | `DENY` 또는 `MASK`. 필수 |
| `extract` | `String` | 파일 전체를 마스킹하는 대신, 첫 번째 그룹이 마스킹할 각 값을 표시하는 정규식. 마스크 전용 |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | 아무것도 일치하지 않을 때: `WARN`(기본)은 파일을 그대로 읽을 수 있게 두고, `DENY`는 읽기를 막으며, `ERROR`는 샌드박스 설정 단계에서 중단합니다. 마스크 전용 |
| `decode` | `SandboxCredentialDecode` | JSON Web Token을 마스킹하려면 `JWT`. 마스크 전용 |
| `maskClaims` | `List<String>` | 토큰 전체 대신 마스킹할 토큰 클레임. `decode`가 필요. 마스크 전용 |
| `maskDuplicates` | `Boolean` | 파일의 다른 곳에서 발견된 각 값의 사본도 마스킹. 마스크 전용 |
| `injectHosts` | `List<String>` | 실제 값을 보낼 호스트. 마스크 전용 |

`SandboxCredentialEnvVarEntry`(`name`과 `mode`는 필수이며, `(name, mode)` 생성자는 이 둘만 설정합니다):

| 구성 요소 | 타입 | 설명 |
|-----------|------|-------------|
| `name` | `String` | 변수 이름. 필수 |
| `mode` | `SandboxCredentialMode` | `DENY`는 변수를 해제하고, `MASK`는 자리 표시자를 보여 줌. 필수 |
| `extract` | `String` | 값 전체를 마스킹하는 대신, 첫 번째 그룹이 마스킹할 각 값을 표시하는 정규식. 마스크 전용 |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | 아무것도 일치하지 않을 때: `WARN`(기본)은 변수를 마스킹하지 않은 채 두고, `DENY`는 해제하며, `ERROR`는 샌드박스 설정 단계에서 중단합니다. `decode`와 함께면 `WARN`만 허용. 마스크 전용 |
| `decode` | `SandboxCredentialDecode` | JSON Web Token을 마스킹하려면 `JWT`. `extract`와 함께 쓸 수 없음. 마스크 전용 |
| `maskClaims` | `List<String>` | 토큰 전체 대신 마스킹할 토큰 클레임. `decode`가 필요. 마스크 전용 |
| `injectHosts` | `List<String>` | 실제 값을 보낼 호스트. 마스크 전용 |

`SandboxAwsPair(accessKeyIdVar, secretAccessKeyVar, sessionTokenVar)`는 액세스 키 ID와 비밀 액세스 키를 담은
마스킹된 변수(둘 다 필수)와, 선택적으로 세션 토큰을 담은 변수의 이름을 지정합니다. 인자 두 개짜리 생성자는 세션
토큰을 생략합니다.

`SandboxSigv4Config(streaming, presigned, sigv4a)`는 프록시가 다시 서명할 수 없는 AWS 요청을 종류별로 어떻게
처리할지 정합니다. 종류는 청크별 서명을 쓰는 스트리밍 업로드, 미리 서명된(presigned) URL, SigV4A 비대칭
서명입니다. 각각은 `SandboxSigv4Handling`이며, `DENY`(`"deny"`, 기본값)는 요청을 거부하고
`PASSTHROUGH`(`"passthrough"`)는 다시 서명하지 않고 전달합니다.

```java
SandboxCredentialsConfig credentials = new SandboxCredentialsConfig(
    List.of(new SandboxCredentialFileEntry("~/.aws/credentials", SandboxCredentialMode.DENY)),
    List.of(new SandboxCredentialEnvVarEntry("GITHUB_TOKEN", SandboxCredentialMode.MASK)),
    /* allowPlaintextInject */ null,
    List.of(new SandboxAwsPair("MY_AWS_KEY_ID", "MY_AWS_SECRET")),
    new SandboxSigv4Config(SandboxSigv4Handling.PASSTHROUGH, null, null));
```

#### SandboxRipgrepConfig (0.2.9부터)

`SandboxRipgrepConfig(command, args)`: 실행할 ripgrep 실행 파일(필수)과 그것에 넘길 인자입니다.
`new SandboxRipgrepConfig(command)`는 인자를 넘기지 않습니다.

#### 열거형

각 열거형의 `getValue()`는 와이어 값을 반환하며(JSON 직렬화기이기도 합니다), `fromValue(String)`는 값을
파싱하고 알 수 없는 값에는 `IllegalArgumentException`을 던집니다.

| 열거형 | 상수(와이어 값) |
|------|------------------------|
| `SandboxCredentialMode` | `DENY` (`"deny"`), `MASK` (`"mask"`) |
| `SandboxExtractNoMatch` | `WARN` (`"warn"`), `DENY` (`"deny"`), `ERROR` (`"error"`) |
| `SandboxCredentialDecode` | `JWT` (`"jwt"`) |
| `SandboxSigv4Handling` | `DENY` (`"deny"`), `PASSTHROUGH` (`"passthrough"`) |

필수 구성 요소(자격 증명 항목의 `path`, `name`, `mode`, `SandboxAwsPair`의 두 변수, `SandboxRipgrepConfig`의
`command`)가 `null`이면 레코드를 생성할 때 그 구성 요소를 명시한 `NullPointerException`을 던집니다.

#### settings와 병합하기

샌드박스는 `--settings` JSON 안의 `sandbox` 키로 CLI에 도달합니다. [`settings()`](#settings)에도 `sandbox`
블록이 있으면 옵션은 그 위에 키 단위로 병합됩니다(0.2.9부터. 이전에는 옵션이 블록 전체를 대체했기 때문에
`filesystem.denyRead`나 `credentials`처럼 `settings`에만 설정된 키는 소리 없이 빠졌습니다):

1. 옵션은 모든 `null`을 뺀 JSON으로 바뀌므로, `null`로 둔 구성 요소가 `settings`를 덮어쓰는 일은 없습니다.
2. 옵션이 설정한 키는 `settings`의 값을 대체하고, 옵션이 생략한 키는 `settings`의 값을 유지합니다. 중첩
   객체(`network`, `filesystem`, `credentials`, `ignoreViolations`, ...)도 같은 방식으로 키 단위로 병합됩니다.
3. 다만 두 중첩 객체는 통째로 대체됩니다: `ripgrep`과 `network.tlsTerminate`. 각각 하나의 명령이나 하나의
   인증서·키 쌍을 나타내므로, 두 곳의 절반씩을 섞으면 한쪽의 명령이나 인증서가 다른 쪽의 인자나 키와 짝지어질
   것이기 때문입니다.
4. 다섯 개의 목록은 대체되지 않고 합쳐집니다: `filesystem.denyRead`, `filesystem.denyWrite`,
   `network.deniedDomains`, `credentials.files`, `credentials.envVars`. `settings`의 항목이 먼저 오고 옵션의
   항목이 뒤따르며, 중복된 문자열은 제거됩니다(자격 증명 객체는 모두 유지됩니다). `network.allowedDomains`,
   `excludedCommands`, `ignoreViolations` 항목의 목록처럼 옵션이 설정한 그 밖의 모든 목록은 `settings`의 목록을
   대체합니다. 합치면 옵션이 선택한 것보다 더 많은 것을 허용하거나, 면제하거나, 숨기게 되기 때문입니다.
5. `settings`의 두 값은 옵션을 무효화하게 될 경우 제거됩니다:
   - `filesystem.disabled: true`: 옵션이 `filesystem`이나 `credentials.files` 항목을 설정했지만
     `filesystem.disabled`는 설정하지 않은 경우. 그렇지 않으면 Claude Code가 파일 시스템 격리와 그 거부 규칙을
     꺼 버립니다.
   - `network.httpProxyPort`와 `network.socksProxyPort`: 각각, 옵션이 `network.allowedDomains`(빈 목록 포함),
     비어 있지 않은 `network.deniedDomains`, 또는 `network.strictAllowlist(true)`를 설정했지만 그 포트는
     설정하지 않은 경우. 그렇지 않으면 settings 자체 프록시로 가는 트래픽이 그 목록들을 건너뛰게 됩니다.

`settings`의 `sandbox` 값이 JSON 객체가 아니면 빈 것으로 취급합니다. `settings`의 다른 키(`permissions`,
`hooks`, ...)는 그대로 전달됩니다.

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .settings("""
        {"permissions": {"allow": ["Read"]},
         "sandbox": {"filesystem": {"denyRead": ["~/.aws"], "disabled": true},
                     "network": {"allowedDomains": ["a.example.com"], "httpProxyPort": 8080}}}
        """)
    .sandbox(SandboxSettings.builder()
        .enabled(true)
        .network(SandboxNetworkConfig.builder()
            .allowedDomains(List.of("b.example.com"))
            .build())
        .filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.ssh")))
        .build())
    .build();

// --settings {"permissions":{"allow":["Read"]},
//             "sandbox":{"filesystem":{"denyRead":["~/.aws","~/.ssh"]},
//                        "network":{"allowedDomains":["b.example.com"]},
//                        "enabled":true}}
```

`sandbox`가 설정되어 있고 `settings`가 null이면, `extraArgs`의 `"settings"` 항목이 병합할 설정을 제공하며(빈
값은 없음으로 취급), 병합된 값을 대체하곤 했던 두 번째 `--settings` 플래그로 전송되는 일은 없습니다.
`settings`가 설정되어 있으면 그 항목은 무시됩니다.

### plugins()

로컬 디렉터리에서 Claude Code 플러그인을 로드합니다.

```java
.plugins(List.of(
    ClaudeAgentOptions.SdkPluginConfig.local("/path/to/my-plugin")
))
```

각 `local` 플러그인은 `--plugin-dir=<path>`가 되며, 경로가 null이면 `connect()`가 `CLIConnectionException`을 던집니다(0.2.9부터). 다른 `type`이면 `connect()`가 `IllegalArgumentException`을 던집니다(0.2.6부터. 이전에는 건너뛰었습니다). [플러그인 시스템](./feature-plugin-system.md)을 참고하세요.

### outputFormat()

구조화된 출력 형식(Messages API 스타일)입니다.

```java
.outputFormat(Map.of(
    "type", "json_schema",
    "schema", Map.of(
        "type", "object",
        "properties", Map.of(
            "name", Map.of("type", "string"),
            "age", Map.of("type", "integer")
        ),
        "required", List.of("name")
    )
))
```

스키마는 `--json-schema=<json>`으로 전송됩니다. 직렬화할 수 없는 스키마는 빠지는 대신 `connect()`를
`CLIConnectionException`으로 실패시킵니다.

### enableFileCheckpointing()

되돌리기를 위한 파일 체크포인트를 켭니다.

```java
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))  // so UserMessage carries a uuid
```

CLI 프로세스에 `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true`를 설정하고
`ClaudeSDKClient.rewindFiles(userMessageId)`를 쓸 수 있게 합니다. 되돌릴 대상인 `uuid`는 사용자
메시지 재생(replay)을 통해 얻습니다. `sessionStore()`와 함께 쓸 수 없습니다.

## 전체 예제

### 예제 1: 읽기 전용 코드 분석

```java
var options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .cwd(Path.of("/path/to/codebase"))
    .allowedTools(List.of("Read", "Grep", "Glob"))
    .disallowedTools(List.of("Write", "Edit", "Bash"))
    .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
    .maxTurns(10)
    .maxBudgetUsd(0.50)
    .systemPrompt("You are a code analyzer. Only read and analyze code.")
    .build();
```

### 예제 2: 대화형 개발

```java
var calcServer = ClaudeSDK.createSdkMcpServer("calc", new Calculator());

var options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .cwd(Path.of("/project"))
    .allowedTools(List.of(
        "Read", "Write", "Edit", "Grep", "Glob",
        "mcp__calc__add", "mcp__calc__multiply"
    ))
    .mcpServers(Map.of("calc", calcServer))
    .permissionMode(PermissionMode.ACCEPT_EDITS)
    .maxTurns(50)
    .enableFileCheckpointing(true)
    .systemPrompt("""
        You are a development assistant.
        - Write clean, tested code
        - Follow project conventions
        - Ask before major changes
        """)
    .build();
```

### 예제 3: 예산을 고려한 일괄 처리

```java
var options = ClaudeAgentOptions.builder()
    .model("claude-haiku-4-5")  // Cheapest model
    .maxTurns(1)                // Single turn only
    .maxBudgetUsd(0.10)         // 10 cent limit
    .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
    .systemPrompt("Be extremely concise.")
    .build();

for (String item : batchItems) {
    String result = ClaudeSDK.queryForText(item, options);
    processResult(result);
}
```

### 예제 4: 훅이 달린 사용자 정의 도구

```java
var tools = new MyCustomTools();
var server = ClaudeSDK.createSdkMcpServer("tools", tools);

var options = ClaudeAgentOptions.builder()
    .mcpServers(Map.of("tools", server))
    .allowedTools(List.of("mcp__tools__process"))
    .hooks(Map.of(
        HookEvent.PRE_TOOL_USE, List.of(
            new HookMatcher("mcp__tools__process", List.of((input, context) -> {
                if (input instanceof PreToolUseHookInput pre) {
                    log("Processing: " + pre.toolInput());
                }
                return CompletableFuture.completedFuture(HookOutput.empty());
            }))
        ),
        HookEvent.POST_TOOL_USE, List.of(
            new HookMatcher("mcp__tools__process", List.of((input, context) -> {
                log("Completed processing");
                return CompletableFuture.completedFuture(HookOutput.empty());
            }))
        )
    ))
    .build();
```

### 예제 5: 세션 재개

```java
// First session
var options1 = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .build();

try (var client = ClaudeSDK.createClient(options1)) {
    client.connect("What is Java?");
    // ... conversation
    // Note session ID from messages
}

// Resume later with context
var options2 = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .resume("previous-session-id")
    .build();

try (var client = ClaudeSDK.createClient(options2)) {
    client.connect("Tell me more about lambdas");
    // Has context from previous session
}
```

### 예제 6: 권한 콜백과 함께 스트리밍하기

```java
var options = ClaudeAgentOptions.builder()
    .canUseTool((toolName, input, context) -> {
        // Custom permission logic
        boolean allowed = checkPermission(toolName, context.path());

        if (allowed) {
            return CompletableFuture.completedFuture(
                new PermissionResultAllow()
            );
        } else {
            return CompletableFuture.completedFuture(
                new PermissionResultDeny("Access denied to " + context.path())
            );
        }
    })
    .build();

// Must use streaming mode
var messages = List.of(
    Map.of("type", "user", "session_id", "default",
           "message", Map.of("role", "user", "content", "Read sensitive.txt"))
);

List<Message> responses = ClaudeSDK.query(messages.iterator(), options);
```

## 모범 사례

### 1. 파일 작업에는 항상 작업 디렉터리를 설정하세요

```java
// ✅ Good
.cwd(Path.of("/project/root"))

// ❌ Bad: Undefined behavior
// No cwd set, files relative to CLI process directory
```

### 2. 알맞은 모델을 쓰세요

```java
// ✅ Good: Match model to task
.model("claude-haiku-4-5")  // Simple tasks
.model("claude-sonnet-5") // Balanced
.model("claude-opus-4-6")   // Complex reasoning

// ❌ Bad: Always using most expensive
.model("claude-opus-4-6")  // For everything!
```

### 3. 예산 한도를 설정하세요

```java
// ✅ Good: Protect against unexpected costs
.maxBudgetUsd(1.0)
.maxTurns(10)

// ❌ Bad: No limits
// Could get expensive!
```

### 4. 도구를 적절히 설정하세요

```java
// ✅ Good: Explicit tool control
.allowedTools(List.of("Read", "Grep"))
.disallowedTools(List.of("Bash"))

// ❌ Bad: All tools allowed by default
// Potential security risk
```

### 5. 시스템 프롬프트를 사용하세요

```java
// ✅ Good: Guide behavior
.systemPrompt("You are a code reviewer. Focus on security.")

// ❌ Bad: No guidance
// Claude may not understand context
```

### 6. 파일 작업에는 체크포인트를 켜세요

```java
// ✅ Good: Enable for safety
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))

// Allows rewinding if mistakes: pass the uuid of a replayed UserMessage
client.rewindFiles(userMessageUuid);
```

### 7. 민감한 데이터를 조심해서 다루세요

```java
// ✅ Good: Don't pass secrets in env
.env(Map.of("CONFIG_PATH", "/path/to/config"))

// ❌ Bad: Secrets in environment
.env(Map.of("API_KEY", "secret-123"))  // Logged!
```

## 함께 보기

- [간단한 쿼리](./feature-simple-queries.md) — 쿼리에서 옵션 사용하기
- [대화형 세션](./feature-interactive-conversations.md) — 클라이언트에서 옵션 사용하기
- [MCP 서버](./feature-mcp-servers.md) — MCP 서버 설정
- [훅](./feature-hooks.md) — 훅 설정
- [권한](./feature-permissions.md) — 권한 시스템
