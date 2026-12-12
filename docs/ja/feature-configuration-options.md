# 設定オプション

`ClaudeAgentOptions` で Claude SDK の動作を設定するための完全ガイド。

> **この翻訳について**：正式なドキュメントは英語版のみです。この翻訳は[英語の原文](../feature-configuration-options.md)より古い場合があります。内容が食い違う場合は英語版が優先されます。コードブロックは英語版と同一のまま、翻訳していません。

## 目次
- [概要](#概要)
- [ビルダーパターン](#ビルダーパターン)
- [ツールの設定](#ツールの設定)
- [システムプロンプト](#システムプロンプト)
- [MCP サーバー](#mcp-サーバー)
- [権限の設定](#権限の設定)
- [セッション管理](#セッション管理)
- [上限](#上限)
- [モデルの設定](#モデルの設定)
- [作業ディレクトリと CLI](#作業ディレクトリと-cli)
- [環境変数](#環境変数)
- [コールバック](#コールバック)
- [フック](#フック)
- [高度な機能](#高度な機能)
- [完全な例](#完全な例)

## 概要

`ClaudeAgentOptions` は Claude SDK の動作を制御する 30 以上の設定項目を提供します。型安全な設定のために、イミュータブルなビルダーパターンを採用しています。

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .model("claude-sonnet-5")
    .maxTurns(10)
    .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
    .build();
```

## ビルダーパターン

### オプションの作成

```java
// Start with builder
ClaudeAgentOptions.Builder builder = ClaudeAgentOptions.builder();

// Configure
builder.model("claude-sonnet-5")
       .maxTurns(10);

// Build immutable instance
ClaudeAgentOptions options = builder.build();
```

### デフォルトのオプション

```java
// Use defaults
ClaudeAgentOptions options = ClaudeAgentOptions.defaults();
```

### 既存のオプションを変更する

```java
// Create from existing
ClaudeAgentOptions modified = options.toBuilder()
    .maxTurns(20)
    .model("claude-opus-4-6")
    .build();
```

## ツールの設定

### tools()

Claude が使えるツールを指定します。

```java
// Use all available tools (default)
.tools(null)

// Specify list of tool names
.tools(List.of("Read", "Write", "Bash"))

// Use preset
.tools(new ToolsPreset("code-editing"))
```

**ツール名**：
- `Read` — ファイルの読み取り
- `Write` — ファイルの書き込み／作成
- `Edit` — 既存ファイルの編集
- `Bash` — bash コマンドの実行
- `Grep` — ファイル内容の検索
- `Glob` — パターンによるファイル検索
- `Task` — サブエージェントの起動
- `WebFetch` — Web コンテンツの取得
- `WebSearch` — Web 検索
- MCP ツール：`mcp__<server>__<tool>`

### allowedTools()

特定のツールをホワイトリストに登録します。

```java
.allowedTools(List.of(
    "Read",
    "Grep",
    "Glob",
    "mcp__calc__add"
))
```

### disallowedTools()

特定のツールをブラックリストに登録します。

```java
.disallowedTools(List.of(
    "Bash",      // Block shell access
    "Write",     // Block file writing
    "WebFetch"   // Block web access
))
```

**優先順位**：`disallowedTools` が `allowedTools` より優先されます。

## システムプロンプト

### systemPrompt()

Claude の振る舞いを導くカスタムシステムプロンプトを設定します。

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

| 形式 | CLI への送られ方 |
|------|--------------------|
| `String` | `--system-prompt=<text>` |
| `SystemPromptCustom` | `--system-prompt=<prompt>`、加えて `initialize` リクエストで `snapshot` |
| `SystemPromptPreset` | `append` が設定されていれば `--append-system-prompt=<append>`。`excludeDynamicSections` と `snapshot` は `initialize` リクエストで |
| `SystemPromptFile` | `--system-prompt-file=<path>` |
| 未設定（`null`） | `--system-prompt=`（システムプロンプトなし） |

0.2.9 以降、プロンプトは 1 つの引数としてフラグにつなげて渡されるため、`-` で始まるプロンプトが CLI の
オプションとして読まれることはありません（[トランスポート層 →
`--flag=value` 形式のオプション値](./feature-transport-layer.md#--flagvalue-形式のオプション値029)を参照）。
`prompt` が null の `SystemPromptCustom`、または `path` が null の `SystemPromptFile` は、そのフラグ名を
示す `CLIConnectionException` で `connect()` を失敗させます。

#### スナップショット

既定では、Claude Code はセッションの最初のリクエストでシステムプロンプトを構築して記録し、
以降のすべてのリクエストで（セッションを再開した後も含めて）それを再利用します。そのため、
カスタムプロンプトやプリセットの `append` テキストを変更しても、セッションがコンパクトされるか
新しいセッションを開始するまで効果がありません。文言を試行錯誤しているときなど、リクエストごとに
プロンプトを再構築したい場合は、`snapshot` を `false` に設定します：

```java
.systemPrompt(SystemPromptCustom.of("You are a release bot.", false))
.systemPrompt(SystemPromptPreset.claudeCode("Be concise.").withSnapshot(false))
```

`snapshot` は `initialize` 制御リクエストに `systemPromptSnapshot` として載ります。`false` を含め、
設定されていれば常に送られ、`null` の場合は省略されるので CLI の既定値が適用されます。既定値は `true`
ですが、ベアモード（`--bare`）では `false` として振る舞います。これを持てるのはプリセット形式と
カスタム形式だけです。Claude Code CLI 2.1.257 以降が必要です。2.1.265 より前では、`append` または
カスタムプロンプトを持つセッションは、`snapshot` が `true` のときにのみそれを記録していました。

## MCP サーバー

### mcpServers()

カスタムツール用に Model Context Protocol サーバーを設定します。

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

Map は `--mcp-config` に渡される前に `{"mcpServers": {...}}` としてシリアライズされます。パスや JSON
文字列はそのまま渡されるので、JSON 文字列でも同じトップレベルの `mcpServers` キーを使う必要があります。
シリアライズできない Map は `CLIConnectionException` で `connect()` を失敗させます（0.2.6 以降。以前は警告を
出してフラグを落としていました）。サーバー設定の未設定のフィールドは `null` として送られるのではなく JSON から
省かれるので、`new McpStdioServerConfig("node")` や `new McpHttpServerConfig(url)` は期待どおりに読み込まれます。

## 権限の設定

### permissionMode()

ツールの権限をどう扱うかを制御します。

```java
.permissionMode(PermissionMode.BYPASS_PERMISSIONS)
```

**モード**：
- `DEFAULT`（CLI のデフォルト）— 標準の権限動作
- `ACCEPT_EDITS` — ファイル編集は自動許可、それ以外は確認
- `PLAN` — 計画モード。ツールは実行されない
- `BYPASS_PERMISSIONS` — 権限チェックを完全にスキップ
- `DONT_ASK` — 確認しない。許可ルールで事前承認されていないものはすべて拒否
- `AUTO` — モデルの分類器が各ツール呼び出しを承認または拒否

### permissionPromptToolName()

権限プロンプト用のツールを指定します（上級者向け。通常は自動設定）。

```java
.permissionPromptToolName("stdio")
```

## セッション管理

### continueConversation()

前回の会話を継続します。

```java
.continueConversation(true)  // Continue from last session
.continueConversation(false) // Start fresh (default)
```

`sessionStore` がない場合、これは `--continue` を送り、CLI は作業ディレクトリの最新のローカルセッションを
継続します。`sessionStore` がある場合は、代わりにストアが決めます：SDK はストアの中で、サイドチェーンでは
ない最も新しく更新されたセッションを選び、それを再開します。ストアに続行するものがない場合（セッションが
ない、またはサイドチェーンしかない）、新しいセッションが始まります。0.2.9 以降、ストア使用時に
`--continue` が送られることはありません。以前は CLI がそれを受け取り、cwd の最新のローカルトランスクリプト
を継続していたため、それが別のストアのものである可能性がありました。[sessionStore()](#sessionstore) を
参照してください。

### resume()

ID を指定して特定のセッションを再開します。

```java
.resume("session-12345")
```

### sessionId()

新しいセッションのセッション ID を指定します。

```java
.sessionId("my-custom-session-id")
```

### forkSession()

再開したセッションを新しいセッションにフォークします（コンテキストを保持し、ID は新規）。

```java
.resume("session-12345")
.forkSession(true)
```

### sessionStore()

セッションのトランスクリプトを外部ストア（S3、Postgres、Redis、独自バックエンド）にミラーします。設定すると、SDK は CLI 起動時に `--session-mirror` を追加し、すべてのトランスクリプト行を `store.appendAsync(...)` に転送します。再開時に `sessionStore` を併用すると、ストアから一時的な `CLAUDE_CONFIG_DIR` に内容を展開し、CLI がローカルで会話を引き継げるようにします。機能の全容は [Session Store ガイド](./feature-session-store.md) を参照してください。

```java
import in.vidyalai.claude.sdk.types.session.InMemorySessionStore;

InMemorySessionStore store = new InMemorySessionStore();

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .build();
```

**バリデーションガード**（サブプロセス起動前に `IllegalArgumentException` で拒否）：
- `continueConversation + sessionStore` には `store.implementsListSessions()` が必要です（`resume` も設定されている場合を除く）。続行するセッションを選ぶのは CLI ではなくストアです。[continueConversation()](#continueconversation) を参照してください。
- `sessionStore + enableFileCheckpointing` は拒否されます — チェックポイントはローカルディスク専用です。

**result はストアを待ちますが、制御呼び出しは待ちません（0.2.7 以降）。** 各 `ResultMessage` とそれ以降のすべてのメッセージは、ストアがそのターンを追記し終えるまで保留されるため、ストアにない result を目にすることはありません。その間もリーダーは読み続けるため、`interrupt()` のような制御呼び出しにはすぐに応答があり、CLI からの `canUseTool` やフックのリクエストも処理されます。そのため、前の result が届けられる前に始まったターン（先に送られたストリーミング入力のプロンプト、バックグラウンドエージェントの後続ターン）では、その `tool_use` を受け取る前にコールバックが実行されることがあります。`receiveResponse()` が戻った後に次のプロンプトを送る場合は影響を受けません。`close()` は最後のフラッシュを待ちます。それぞれの待機はバッチャーのフラッシュタイムアウト（既定では 181 秒）で上限が決まっています。[Session Store ガイド](./feature-session-store.md#フラッシュモードbatched-と-eager)を参照してください。

### sessionStoreFlush()

設定した `sessionStore` にトランスクリプトミラーのエントリをいつフラッシュするかを制御します。デフォルトは `SessionStoreFlushMode.BATCHED`（ターンごと、またはバッファ溢れ時に 1 回フラッシュ）。`SessionStoreFlushMode.EAGER` を使うと、フレームごとにバックグラウンドのフラッシュをスケジュールし、ほぼリアルタイムで送信します — 追加はエンキュー順に直列化されたままですが、遅いアダプターが result と result の間で読み取りループを止めることはありません（各 `ResultMessage` の前のフラッシュは、どちらのモードでもそれを待ちます）。`sessionStore` が未設定の場合は無視されます。

```java
import in.vidyalai.claude.sdk.types.session.SessionStoreFlushMode;

ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .sessionStore(store)
    .sessionStoreFlush(SessionStoreFlushMode.EAGER)
    .build();
```

トレードオフは[フラッシュモード（BATCHED と EAGER）](./feature-session-store.md#フラッシュモードbatched-と-eager)を参照してください。

### loadTimeoutMs()

再開時の展開処理における `store.loadAsync()` と `listSubkeysAsync()` の呼び出しごとのタイムアウト（ミリ秒）。デフォルトは `60_000`。アダプターがこの時間内に完了しない場合、イテレーターがハングするのではなく、明確なエラーでクエリが失敗します。

```java
.loadTimeoutMs(30_000)  // 30 seconds
```

## 上限

### maxTurns()

会話の最大ターン数。

```java
.maxTurns(10)  // Limit to 10 turns
```

`0` は未設定として扱われます：Python SDK と同様に、SDK はその場合 `--max-turns` を省略するので、CLI の既定値が適用されます。
`model`、`fallbackModel`、`permissionPromptToolName`、`resume`、`sessionId`、`settings` の空文字列や、
空の `mcpServersJson` も同様です：0.2.6 以降、フラグは空のまま送られるのではなく省略されます。

**ユースケース**：
- 予算の管理
- 会話の暴走防止
- 短いクエリ：`.maxTurns(1)`

### maxBudgetUsd()

米ドルでの最大コスト。

```java
.maxBudgetUsd(1.0)  // Limit to $1.00
```

予算を超えると実行を停止します。

### taskBudget()

トークン単位の API 側タスク予算。設定すると、モデルは残りのトークン予算を認識します。

```java
.taskBudget(new TaskBudget(100000))  // 100K token budget
```

### maxBufferSize()

CLI の stdout をバッファリングする最大バイト数。

```java
.maxBufferSize(10 * 1024 * 1024)  // 10MB
```

デフォルト：100MB。出力が大きい場合は増やしてください。

### thinking()

**新機能**：拡張思考の挙動をきめ細かく設定します。

```java
// Adaptive thinking (32K token default)
.thinking(new ThinkingConfigAdaptive())

// Fixed token budget
.thinking(new ThinkingConfigEnabled(10000))

// Disable thinking
.thinking(new ThinkingConfigDisabled())
```

**型**：
- `ThinkingConfigAdaptive` — 適応的思考、デフォルト 32,000 トークン
- `ThinkingConfigEnabled(int budgetTokens)` — 固定トークン予算（0 以上。`0` は `--max-thinking-tokens=0` として送られます）
- `ThinkingConfigDisabled` — 思考トークンなし

**注意**：このオプションは非推奨の `maxThinkingTokens()` より優先されます。

完全なガイドは[拡張思考の設定](./feature-thinking-config.md)を参照してください。

### effort()

思考の深さ／強度のレベルを設定します。オーバーロードが 2 つあり、生の文字列か、
型安全な [`EffortLevel`](#effortlevel-列挙型) 列挙型のどちらかを渡せます。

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

**有効な値**：`"low"`、`"medium"`、`"high"`、`"xhigh"`、`"max"`

`"xhigh"` は Opus 4.7 専用で、他のモデルでは `"high"` にフォールバックします。

`thinking()` と組み合わせて推論の深さを制御します。

例は[拡張思考の設定](./feature-thinking-config.md)を参照してください。

### EffortLevel 列挙型

`in.vidyalai.claude.sdk.types.config.EffortLevel` にある公開列挙型で、Python の
`EffortLevel` 型エイリアスに対応します。下流の SDK ラッパーがこの型を直接
参照できるよう公開されています。

| 定数 | ワイヤ値 | 説明 |
|----------|------------|-------------|
| `EffortLevel.LOW` | `"low"` | 最小限の思考、最速の応答 |
| `EffortLevel.MEDIUM` | `"medium"` | 中程度の思考 |
| `EffortLevel.HIGH` | `"high"` | 深い推論（デフォルト） |
| `EffortLevel.XHIGH` | `"xhigh"` | 拡張推論（Opus 4.7 のみ。他では `HIGH` にフォールバック） |
| `EffortLevel.MAX` | `"max"` | 最大の労力 |

ヘルパー：
- `EffortLevel.getValue()` は小文字のワイヤ値を返します（`@JsonValue` のシリアライザーでもあります）。
- `EffortLevel.fromValue(String)` はワイヤ値を列挙定数に戻します。未知の値には `IllegalArgumentException` をスローします。

```java
EffortLevel level = EffortLevel.fromValue("xhigh");
String wire = level.getValue(); // "xhigh"
```

### maxThinkingTokens()

**非推奨**：代わりに `thinking()` を使ってください（適応型、トークン予算付きで有効化、または無効化）。

思考ブロックの最大トークン数。新しいモデルでは、この値はオン／オフとして扱われます（0 = 無効、
それ以外の値 = 適応型）。

```java
.maxThinkingTokens(10000)  // Deprecated - use thinking() instead
```

### maxMsgQSize()

メッセージキューの最大サイズ。

```java
.maxMsgQSize(1000)
```

既定値：1000。キューが満杯になると、リーダーはコードがメッセージを取り出すまで待ちます（Python SDK の await
される送信と同様のバックプレッシャー）。そのため、遅い消費者は出力を失う代わりに CLI を遅くします。0.2.6 より
前は、5 秒間満杯のキューに出会ったメッセージは破棄されていました。ストリームの終端とエラーは、後から作られた
イテレータに対しても必ず届けられます。高スループットのシナリオではサイズを増やしてください。

これはソフトリミットです（0.2.6 以降）。SDK が送った制御リクエスト（`interrupt()`、`setModel()`、
`getMcpStatus()` など）が応答を待っている間、その応答はメッセージと同じ stdout で届くため、リーダーは上限を
超えて読み続けます。したがって、誰もキューを取り出す前に行われた制御呼び出しが、満杯のキューの後ろでタイム
アウトすることはもうありません。何も破棄されず、順序も保たれます。遅い `sessionStore` のために保留された
メッセージは上限に数えられ、保留中のものがある間、超過分には `maxMsgQSize` の 4 倍というハードな上限があります
（0.2.7 以降）：保留中のメッセージは取り出せないため、それを超えると制御リクエストが保留中であってもリーダーは
待ち、その極端な場合には制御呼び出しがタイムアウトすることがあります。何も保留していなければ上限はありません。
値は 1 以上でなければなりません：`Builder.maxMsgQSize` はそれより小さい値を `IllegalArgumentException` で
拒否します。

## モデルの設定

### model()

AI モデルを設定します。

```java
.model("claude-sonnet-5")
```

**利用可能なモデル**：
- `claude-opus-4-6` — 最も高性能、高価
- `claude-sonnet-4-5` — バランス型（デフォルト）
- `claude-haiku-4-5` — 高速、低コスト

### fallbackModel()

主モデルが利用できない場合のフォールバック。

```java
.model("claude-opus-4-6")
.fallbackModel("claude-sonnet-4-5")
```

### betas()

ベータ機能を有効にします。

```java
.betas(List.of(
    SdkBeta.PROMPT_CACHING,
    SdkBeta.EXTENDED_THINKING
))
```

[Anthropic API Beta Headers](https://docs.anthropic.com/en/api/beta-headers) を参照してください。

## 作業ディレクトリと CLI

### cwd()

ファイル操作の作業ディレクトリを設定します。

```java
.cwd(Path.of("/path/to/project"))
```

**重要**：パスを正しく解決するため、ファイル操作では必ず設定してください。

### cliPath()

Claude Code CLI へのカスタムパス。

```java
.cliPath(Path.of("/custom/path/to/claude"))
```

デフォルト：CLI を探索します。POSIX では `PATH`、続いていくつかの一般的なインストール先を探します。
Windows ではネイティブの `claude.exe` だけが、しかも絶対パスの `PATH` エントリ、続いて
`~/.local/bin/claude.exe` からのみ見つかります。[トランスポート層 →
Windows の CLI 探索](./feature-transport-layer.md#windowscli-の探索順序0121)を参照してください。

**ラッパースクリプト（0.2.9 以降の破壊的変更）：** オプション値は、以前の 2 つの引数ではなく、
1 つの `--flag=value` 引数（たとえば `--model=claude-sonnet-5`）として CLI に届きます。`cliPath` に
置いたラッパーが `--flag value` のペアを自前で解析する場合は、`--flag=value` も受け付ける必要があります。
`"$@"` をそのまま渡すラッパーは変更不要です。`--settings` や `--mcp-config` など、いくつかのフラグは
2 つの引数のままです。[トランスポート層 →
`--flag=value` 形式のオプション値](./feature-transport-layer.md#--flagvalue-形式のオプション値029)を参照してください。

**Windows**：`.bat`/`.cmd` のパス（npm の `claude.cmd` シム）は拒否されます — OS がそれを `cmd.exe` 経由で実行し、`cmd.exe` がコマンドラインを再解析するためです。`claude.exe` を指すか、下記の `allowUnsafeWindowsBatchCli()` を参照してください。

### allowUnsafeWindowsBatchCli()

ネイティブの `claude.exe` に移行できない環境向けに、Windows のバッチスクリプト拒否を免除します。デフォルトは `false`。

```java
.cliPath(Path.of("C:\\Users\\Administrator\\AppData\\Roaming\\npm\\claude.cmd"))
.allowUnsafeWindowsBatchCli(true)
```

これは単純なバイパスでは**ありません** — 素の免除では `cmd.exe` の再解析の穴がそのまま戻ってしまいます。有効にすると、さらに次のことを行います。

1. **JVM に `-Djdk.lang.Process.allowAmbiguousCommands=false` を要求します**。このプロパティのデフォルトは `true` で、その場合 JDK はバッチ起動時に空白の周りしかクォートしません。`false` にすると `" < > & | ^` をクォートし、引用符を含む引数を拒否します。フラグが無い場合、`connect()` は `CLIConnectionException` をスローします。
2. **すべての CLI 引数で `& | < > ^ % ! "` と CR/LF を拒否し**、問題のあるオプション名を示す `IllegalArgumentException` をスローします。`%` と `!` は JDK のエスケープ対象に含まれておらず、クォートしても `%VAR%` の展開は止まりません。
3. **受け入れたリスクを示す `WARNING` をログに出します**。

このオプトインにより、`claude.exe` が存在しない場合に、CLI の探索が絶対パスの `PATH` エントリから npm の
`claude.cmd` シム（または `claude.bat`）を返せるようにもなるため、`cliPath()` を未設定のままにできます。
オプトインしない場合、探索がシムを返すことはありません。

**残存リスク**：cmd.exe は依然として環境から `%VAR%` を展開します。CLI のパスとすべての引数値が管理者の管理下にある場合にのみ使用してください。POSIX では無視されます。[トランスポート層 → バッチ CLI のオプトイン](./feature-transport-layer.md#windowsバッチ-cli-のオプトイン0122)を参照してください。

### settings()

追加の設定 JSON ファイルへのパス、またはインラインの JSON 文字列。

```java
.settings("/path/to/settings.json")
.settings("{\"permissions\": {\"allow\": [\"Read\"]}}")
```

`sandbox()` が無い場合、値はそのまま `--settings` に渡されます。`sandbox()` も設定されている場合は、
両者が 1 つの JSON 文字列にマージされます。`{` で始まり `}` で終わる値は JSON として解析され、それ以外は
ファイルパスとして読み込まれます。相対パスは、`cwd()` が設定されていれば CLI と同様にそれを基準に解決され、
UTF-8 のバイトオーダーマークは取り除かれます。その後、サンドボックスのオプションが設定の `sandbox`
ブロックへキーごとにマージされます（0.2.9 以降。以前はブロックを置き換えていました）。
[settings とのマージ](#settings-とのマージ)を参照してください。これらは CLI の「フラグ設定」レイヤーに
読み込まれ、ユーザーが制御する設定の中で最も優先度が高くなります。

ほとんどのオプションと異なり、`--settings` とその値は 2 つの引数のままです。Claude Code 2.0.69 以前は
`--settings=<value>` を無視するためです。`-` で始まるパスは、CLI がオプションとして読まないよう、
同じファイルを指す `./<path>` として送られます（0.2.9 以降）。

`sandbox()` が設定され `settings` が null のままの場合、`extraArgs` の `"settings"` エントリが代わりに
使われ、2 つ目の `--settings` フラグとして送られることはありません。送られるとマージ済みの値を
置き換えてしまうためです（0.2.9 以降）。[extraArgs()](#extraargs) を参照してください。

設定をマージできない場合、`connect()` はサンドボックスの設定だけで CLI を起動するのではなく、
`CLIConnectionException("Failed to load settings: ...")` で失敗します。サンドボックスの設定だけで起動すると、
権限ルールやフックが黙って失われてしまうからです。対象となるのは、ファイルが存在しないか読めない場合、
ディレクトリの場合、（インラインまたはファイル内の）JSON が不正な場合、オブジェクトではない JSON の場合、
オブジェクトの後に内容が続く場合です。メッセージには JSON エラーの行と列が示されますが、秘密情報を含み
うる設定のテキストそのものは決して引用されません：

| 問題 | メッセージ |
|---------|---------|
| JSON が不正、またはオブジェクトの後に内容が続く | `Failed to load settings: not valid JSON (line L, column C)` |
| ファイルを読み取れない | `Failed to load settings: cannot read <path> (<exception class>)` |
| ファイルとして読み取れず、`{` を含む（不正な形式のインライン JSON である可能性が高い） | `Failed to load settings: not valid JSON and not a readable file (<exception class>)` |
| ファイルの JSON がオブジェクトではない | `Failed to load settings: <path> must contain a JSON object, got <type>` |

### addDirs()

コンテキストに追加するディレクトリ。

```java
.addDirs(List.of(
    Path.of("/path/to/lib"),
    Path.of("/path/to/docs")
))
```

## 環境変数

### env()

CLI プロセスの環境変数を設定します。

```java
.env(Map.of(
    "API_KEY", "secret-key",
    "DEBUG", "true",
    "NODE_ENV", "production"
))
```

この Map は親プロセスの環境の上にマージされます。ここでのエントリは継承した値を上書きします。継承した
集合からは `CLAUDECODE` が取り除かれ、`CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP` は常に取り除かれます。外側の
SDK セッションから継承したものは、そのセッションのアプリを指しているからです。トランスポートは次の変数も
設定します：

| 変数 | 設定される条件 | ここで上書き可能か |
|----------|------|------------------|
| `CLAUDE_CODE_ENTRYPOINT=sdk-java` | 常に | 可 |
| `CLAUDE_AGENT_SDK_VERSION` | 常に | 不可 |
| `CLAUDE_AGENT_SDK_CLIENT_APP` | `clientApp(...)` が設定されている（[clientApp()](#clientapp) を参照） | 不可：`clientApp()` が優先 |
| `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` | この Map または継承した環境がすでにその名前を持つ場合（大文字小文字を問わず）を除く | 可 |
| `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true` | `enableFileCheckpointing(true)` | — |
| `PWD` | `cwd(...)` が設定されている | — |
| `TRACEPARENT` / `TRACESTATE` | OpenTelemetry のスパンがアクティブ（[トレースコンテキスト](./feature-trace-context.md)を参照） | 可 |

ここで設定できる 2 つの変数で、単発のクエリがフックと SDK MCP 呼び出しのために stdin を開いておく時間を
調整できます（[アーキテクチャ → stdin のライフサイクル](./architecture.md#stdin-のライフサイクルと実行の終了)を参照）。
`CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` はターン間の待ち時間の上限です（既定 `600000`、`0` で無制限）。
`CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1` を設定すると、CLI の `session_state_changed` フレームを
受け取るようにオプトインできます。

### clientApp()

API へのリクエストで送られる、あなたのアプリまたはライブラリの識別子。

```java
.clientApp("my-app/1.0.0")
```

CLI のサブプロセスに `CLAUDE_AGENT_SDK_CLIENT_APP` を設定します。`env()` や継承した環境にあるこの変数の値
より優先されます。`""` を渡すと識別子を送りません。`null`（デフォルト）は環境をそのままにします。値は
HTTP ヘッダーとして有効でなければなりません：U+00FF を超える文字があると、すべてのリクエストが止まります。

Python SDK と異なり、この SDK がデフォルトの識別子を導出することはありません。Python が識別子を導出する
のは wheel に同梱された CLI の場合だけで、この SDK は CLI を同梱していません。

### extraArgs()

任意の CLI フラグを渡します。

```java
.extraArgs(Map.of(
    "replay-user-messages", "",   // flag with no value: --replay-user-messages
    "debug", "api"                // flag with a value: --debug api
))
```

キーは先頭の `--` を**付けない**フラグ名で、`--` はトランスポートが付け加えます。`null` または空白の
値は値なしのフラグを出力します。`-` で始まる値は、別のフラグとして解釈されないよう `--flag=value` の
形で送られます。それ以外の値は 2 つのトークンとして送られます。これは、0.2.9 以降すべて `--flag=value`
として送られる SDK 自身のオプションとは異なります：追加の引数は CLI が値なしで宣言したフラグを指す
ことがあり、CLI はそれらに対する `--flag=value` を拒否するためです。

[`sandbox()`](#sandbox) が設定されている場合、`"settings"` エントリはフラグとして送られません
（0.2.9 以降）。Claude Code は最後の `--settings` フラグしか読まないため、以前はそれがマージ済みの設定と
サンドボックスを置き換えていました。`settings()` が null の場合、エントリの値がその代わりにサンドボックスと
マージされます。`settings()` が設定されている場合、エントリは無視されます。

0.2.6 以降、マップは `null` 値（Python SDK における値なしのフラグの書き方）を保持でき、フラグはマップの反復順で
渡されます。`Map.of` は null を保持できず、順序も定義されていないので、どちらかが重要な場合は `LinkedHashMap`
を使ってください：

```java
Map<String, String> flags = new LinkedHashMap<>();
flags.put("replay-user-messages", null);   // --replay-user-messages
flags.put("debug", "api");                  // --debug api, always after it
.extraArgs(flags)
```

## コールバック

### canUseTool()

ツール用のカスタム権限コールバック。`permissionPromptToolName` とは排他です。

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

**シグネチャ**（`ClaudeAgentOptions.CanUseTool`）：
```java
CompletableFuture<PermissionResult> apply(String toolName, Map<String, Object> input,
        ToolPermissionContext context);
```

### askWhenAutoModeCannotCheck()

auto モードがチェックできないツール呼び出しについて `canUseTool` に問い合わせます（0.2.9 以降）。

```java
.permissionMode(PermissionMode.AUTO)
.canUseTool(askAPerson)
.askWhenAutoModeCannotCheck(true)
```

auto モードの安全性チェックが利用できない場合（たとえば、それを取り除くゲートウェイの背後）、CLI は
そのチェックを必要とする呼び出しを拒否します。このオプションを有効にすると、代わりにそれらを
`canUseTool` に送り、`ToolPermissionContext.autoModeUnchecked()` を `true` に設定します。そのような
呼び出しは人間に提示してください：`decisionReason()` には表示すべき文があり、それはツール自身が確認を
求める理由であることもあるため、何もその呼び出しをチェックしていないことも伝えてください。許可は
その呼び出しだけに適用されるため、CLI は一緒に返された `updatedPermissions` を破棄します。
[権限 → チェックできない auto モードの呼び出し](./feature-permissions.md#チェックできない-auto-モードの呼び出し)を参照してください。

- `canUseTool` に人間が応答する場合にのみ有効にしてください：すべてを許可するコールバックでは、
  それらの呼び出しがチェックなしで実行されてしまいます。
- チェックが失敗またはタイムアウトした場合や、auto モードの拒否ルールに該当する場合、呼び出しは
  拒否されたままです。
- `canUseTool` がなければ効果はありません。
- `initialize` 制御リクエストで送られ（CLI フラグはありません）、`true` の場合にのみ送られます。
  Claude Code 2.1.339 以降が必要です。それより古いバージョンはこのフィールドを無視し、呼び出しを
  拒否し続けます。

TypeScript SDK の `askWhenAutoModeCannotCheck` および Python SDK の
`ask_when_auto_mode_cannot_check` に対応します。

### stderrCallback()

CLI の stderr 出力を受け取ります。CLI が出力するたびに stderr 1 行ごとに呼ばれます。stderr がパイプされるのは
このコールバックを設定したときだけです。設定しない場合、0.2.6 以降は Python SDK と同様に CLI が JVM の stderr を
継承するので、その出力はプロセスの stderr に現れます。（以前はパイプされたまま一度も読まれなかったため、パイプの
バッファを超えて書き込んだ CLI がブロックすることがありました。）

行は Python SDK と同じ方法で区切られます：`\n` でのみ分割し（進捗表示の行が使う単独の `\r` は行の中に残ります）、
末尾の空白を取り除き、空行はスキップします。`maxBufferSize` より長い行は分割して渡され、改行のない最後の行も
それでも届けられます。

```java
.stderrCallback(line -> {
    System.err.println("CLI stderr: " + line);
})
```

**例外の隔離**：コールバックが例外をスローしても、その例外は捕捉され、`FINE` レベルでログに記録され（`java.util.logging`）、stderr の読み取りは続きます。バグのあるコールバックが読み取りループを黙って終了させ、以降のセッション中すべての stderr 行を落とすことはもうありません。

## フック

### hooks()

ライフサイクルイベントにフックコールバックを登録します。

```java
HookMatcher.HookCallback beforeRead = (input, context) -> {
    System.out.println("About to read file");
    return CompletableFuture.completedFuture(HookOutput.empty());
};

.hooks(Map.of(
    HookEvent.PRE_TOOL_USE, List.of(new HookMatcher("Read", List.of(beforeRead)))
))
```

コールバックは型付きの `HookInput` と `HookContext` を受け取り、`CompletableFuture<HookOutput>` を返します。
入力、出力、フック固有の出力については[フック](./feature-hooks.md)を参照してください。

マッチャーにはタイムアウトと `onFailure` ポリシーも設定できます。`HookOnFailure.BLOCK` を指定すると、
失敗したコールバックはアクションを実行させずにブロックします：

```java
new HookMatcher("Bash", List.of(guard), null, HookOnFailure.BLOCK)
```

[フック → 失敗ポリシー](./feature-hooks.md#失敗ポリシーonfailure)を参照してください。

**利用可能なイベント**：
- `PRE_TOOL_USE` — ツール実行前
- `POST_TOOL_USE` — ツール成功後
- `POST_TOOL_USE_FAILURE` — ツール失敗後
- `USER_PROMPT_SUBMIT` — ユーザーがメッセージを送信
- `STOP` — セッションの停止
- `SUBAGENT_START` — サブエージェントの開始
- `SUBAGENT_STOP` — サブエージェントの停止
- `PRE_COMPACT` — メッセージ圧縮の前
- `NOTIFICATION` — 通知イベント
- `PERMISSION_REQUEST` — 権限の要求

## 高度な機能

### user()

**非推奨で、Java SDK ではサポートされていません。** Python SDK は CLI のサブプロセスをこの OS ユーザーとして
実行しますが、Java の `ProcessBuilder` はユーザーを切り替えられません。0.2.5 までは、このオプションは受け付け
られたうえで黙って無視され、CLI は JVM のユーザーとして実行されていました。0.2.6 以降、これが設定されていると
`connect()`（および `ClaudeSDK.query(...)`）は `CLIConnectionException` で失敗します。オプションから取り除いて
ください。CLI を別のユーザーとして実行するには、ユーザーを切り替えるラッパースクリプト（たとえば
`sudo -u <user> claude "$@"` を実行するもの）を [`cliPath()`](#clipath) に指定してください。

### includePartialMessages()

部分メッセージのストリーミングを有効にします。

```java
.includePartialMessages(true)
```

コンテンツの生成に伴い、差分を含む `StreamEvent` メッセージを、API のストリームイベントごとに 1 つ
受け取ります。

### verbatimPrompts()

すべてのプロンプトを書かれたとおりに Claude へ届けます。

```java
.verbatimPrompts(true)
```

Claude Code は通常、プロンプトテキスト中の `@/absolute/path` を、作業ディレクトリの外であっても
ツール呼び出しなしでそのファイルの内容に展開し、先頭の `/command` をスラッシュコマンドとして
ディスパッチします。これはユーザーが入力したテキストには適していますが、アプリケーションが他の場所
（以前のターン、ツールの結果、サードパーティのコンテンツ）から組み立てたテキストには適していません。
このオプションを有効にすると、SDK が書き込むすべてのユーザーメッセージに `client_composed: true` が
付き、Claude Code はそれを与えられたとおりに届けます。対象は `ClaudeSDK.query` の文字列プロンプトと
ストリーミングプロンプト、および `ClaudeSDKClient.connect(String)`、`query(String)`、
`query(Iterator)` です。

- スタンプはコピーに付けられ、あなたのメッセージの Map が変更されることはありません。
- このオプションが有効な間は、ストリーミングされたメッセージ上の `client_composed` の値をすべて
  上書きします。ターンごとに制御したい場合は、このオプションを無効のままにして、個々のストリーミング
  メッセージに `"client_composed": true` を付けてください。SDK はそれをそのまま通します。
- 現行の Claude Code では、verbatim のターンはターン開始時の添付処理もスキップします。
  `@server:resource` の MCP メンションは展開されず、プロンプトは通常それに添えて付けられる
  コンテキスト（入れ子の `CLAUDE.md` やルールファイル、skill とツールの一覧、その他のターンごとの
  リマインダー）なしで送られます。そのコンテキストの大部分は、代わりにそのターンの最初のツール呼び出しの
  後に届きます。
- Claude Code 2.1.248 以降が必要です。古いバージョンはこのフィールドを無視し、トランスポートはそれを
  検出すると接続時に `WARNING` をログに出します。

`examples/VerbatimPromptsExample.java` を参照してください。

### forwardSubagentText()

サブエージェントのテキストブロックと思考ブロックをメッセージストリームに転送します。

```java
.forwardSubagentText(true)
```

デフォルトでは、親のストリームに届くのはサブエージェントの `tool_use` / `tool_result`
ブロックだけで、`parentToolUseId` がそのサブエージェントを生成した Agent の `tool_use`
ブロックの id である `AssistantMessage` / `UserMessage` オブジェクトとして届きます。
進捗のハートビートには十分ですが、サブエージェントが何を言ったかを表示するには足りません。
これを有効にすると、テキストブロックと思考ブロックも同じ形で届きます。

これはフラグではなく `initialize` 制御リクエストで CLI に送られ、有効なときだけ送信されます。
古い CLI は無視します。
[Agents → サブエージェントの出力の観測](./feature-agents.md#サブエージェントの出力の観測)を参照してください。

### waitForBackgroundAgents()

`ClaudeSDKClient.receiveResponse()` がバックグラウンドのサブエージェントを待つようにします（0.2.9 以降）。

```java
.waitForBackgroundAgents(true)
```

デフォルトでは、`receiveResponse()` は最初の `ResultMessage` で止まります。その時点で、Claude が
バックグラウンドで開始したサブエージェントがまだ実行中であることがあります。それが終わると、Claude は
その結果を処理するために独自のターンを実行し、そのターンのメッセージは次の読み取りを待ちます。
サブエージェントがまだ実行中のときにアプリが `disconnect()` を呼び出すと、サブエージェントは停止され、
その処理は失われます。

このオプションを有効にすると、`receiveResponse()` は Claude がアイドル状態を報告するまで、後続の
ターンの `ResultMessage` オブジェクトを含めてメッセージを返し続けます。そのため応答には複数の
`ResultMessage` オブジェクトが含まれることがあり、別のメッセージで終わることもあります。

- 自分のプロンプトへの回答が届いた後に別のプロンプトを送ると、待機は早めに終わります。
- SDK が開始を確認したバックグラウンドのサブエージェントやワークフローがまだ実行中の間は、時間制限は
  ありません。それ以外にターン間で Claude を処理中にしているものは、新しいターンが始まらないまま
  `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` が経過すると待機を終わらせます：ミリ秒単位で、`env()`、
  次にプロセスの環境から読み取られ、デフォルトは 10 分、`0` で無制限です。Claude が権限リクエストへの
  `canUseTool` コールバックの応答を待っている間、その時計は止まります。
- バックグラウンドのシェルコマンド（`run_in_background` 付きの `Bash`）は待ちません：Claude Code は
  それを処理中の要因として数えないためです。
- Claude Code 2.1.284 以降が必要で、`CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` または
  `CLAUDE_CODE_SDK_READS_SESSION_STATE=0` が設定されている場合は効果がありません。その場合、
  `receiveResponse()` は従来どおり最初の結果で止まります。
- 結果とプロンプトを対応づけるため、すべてのプロンプトが `uuid` 付きで送られます（ストリーミングする
  メッセージに自分で設定した空でない文字列の `uuid` は保持されます）。
- `ClaudeSDK.query()` はこのオプションを無視します。このオプションはセッションの開始時に読み取られます。

Python SDK の `wait_for_background_agents` に対応します。[対話的な会話 →
バックグラウンドのサブエージェントを待つ](./feature-interactive-conversations.md#バックグラウンドのサブエージェントを待つ)を
参照してください。

### agents()

カスタムエージェントの設定を定義します。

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

読み込む設定ファイルを制御します。

```java
.settingSources(List.of(
    SettingSource.USER,     // ~/.claude/
    SettingSource.PROJECT,  // .claude/ in project
    SettingSource.LOCAL     // .claude.local/
))
```

**空のリストはすべてのソースを無効にします。** `List.of()` を渡すと CLI に `--setting-sources=`（空）が送られ、ファイルシステム上のあらゆる設定ソースが抑制されます。オプションを**完全に省略**した場合（デフォルト）は `--setting-sources` フラグ自体が付かず、CLI が独自のデフォルトを適用し、すべてのソースが読み込まれます。

ファイルシステム上の設定からセッションを隔離するには `List.of()` を使ってください。たとえば `cwd` が信頼できない可能性がある場合です：プロジェクトの設定はフックを実行できます。`CLAUDE.md` ファイルを読み込むには `SettingSource.PROJECT` を含めてください。

### skills() / skillsAll()

メインセッション用のトップレベルなスキル許可リスト。SDK は一致する `Skill(name)` エントリを `allowedTools` に自動注入し、`settingSources` を user/project にデフォルト設定するため、CLI は追加の配線なしでインストール済みスキルを検出できます。このリストは initialize 制御リクエストでも伝えられ、対応する CLI はシステムプロンプトに読み込むスキルを絞り込めます（古い CLI はこのフィールドを無視します）。

```java
// Enable every discovered skill
.skillsAll()

// Enable only the listed skills
.skills(List.of("commit", "review"))

// Suppress every skill from the listing
.skills(List.of())
```

3 つのモード：

| ビルダー呼び出し | `allowedTools` への注入 | `settingSources` のデフォルト | initialize のワイヤフィールド |
|---|---|---|---|
| _省略_（null） | なし | なし | 省略 |
| `.skillsAll()` | 素の `Skill` を追加 | `[user, project]` | 省略 |
| `.skills(List.of("a", "b"))` | `Skill(a)`、`Skill(b)` を追加 | `[user, project]` | `["a", "b"]` |
| `.skills(List.of())` | なし | `[user, project]` | `[]` |

挙動の詳細：
- **冪等な注入** — `allowedTools` にすでに `Skill` や `Skill(name)` があれば、SDK は重複させません。
- **非破壊的** — スキルのデフォルト適用は新しいリストを構築します。元の `ClaudeAgentOptions` は変更されません。
- **明示的な `settingSources` が優先** — `.skills(...)` と併せて `.settingSources(...)` を設定した場合、その値が保持されます。
- **名前は検証されます**（0.1.22）— 列挙する各名前は、スキルの SKILL.md の `name` かディレクトリ名、または `plugin:skill` である必要があります。ルールの区切り文字（丸括弧、カンマ）、制御文字、ワイルドカード（`"*"`、`"pdf:*"`）、先頭の `/`、前後の空白は `connect()` で `IllegalArgumentException` をスローします。**破壊的変更**：`skills(List.of("*"))` と `skills(List.of("plugin:*"))` は以前はワイルドカードルールを構築していましたが、現在はスローします — `.skillsAll()` を使ってください。[Skills → 名前の検証](./feature-skills.md#名前の検証0122)を参照してください。
- **サンドボックスではなくコンテキストフィルター** — 列挙されていないスキルはモデルの一覧から隠され、`Skill` ツールからは呼び出せませんが、ファイルはディスク上に残ります。`Read`/`Bash` を持つセッションは `.claude/skills/**` に直接アクセスできます。

### sandbox()

Claude Code が Bash コマンドを実行するサンドボックスを設定します。

有効にすると、Bash コマンドは読み取り、書き込み、到達できる範囲を制限したサンドボックス内で実行されます。
その制限を設定するのが `filesystem`、`network`、`credentials` の各コンポーネントです。これらが適用される
のはサンドボックス化されたコマンドだけです。`Read`、`Edit`、`WebFetch` といった Claude Code 自身のツールは
代わりに権限ルールに従い、`Read` と `Edit` のルールはサンドボックスのファイルシステムのリストにも追加
されます。サンドボックスを設定すると `settings()` の渡し方も変わります。
[settings とのマージ](#settings-とのマージ)を参照してください。

```java
// Minimal: just enable sandboxing.
.sandbox(new SandboxSettings(true))
```

すべてのコンポーネントは省略可能です：`null` は未設定を意味し、JSON から除外されます。コンポーネントが
多い場合は、位置引数のコンストラクターよりも `SandboxSettings.builder()` と
`SandboxNetworkConfig.builder()`（0.2.9 以降）のほうが読みやすくなります：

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

0.2.9 より前の位置引数のコンストラクターも引き続き動作し、新しいコンポーネントは `null` のままになります：
`SandboxSettings` の 7 引数のコンストラクター（`enableWeakerNestedSandbox` まで）と、`SandboxNetworkConfig`
の 9 引数（`socksProxyPort` まで）および 5 引数
`(allowUnixSockets, allowAllUnixSockets, allowLocalBinding, httpProxyPort, socksProxyPort)`
のコンストラクターです。以下の型はすべて `in.vidyalai.claude.sdk.types.config` にあり、JSON のキーは
すべてコンポーネント名です。

#### SandboxSettings

| コンポーネント | 型 | 説明 |
|-----------|------|-------------|
| `enabled` | `Boolean` | Bash のサンドボックス化を有効にする（macOS と Linux のみ）。デフォルト `false` |
| `autoAllowBashIfSandboxed` | `Boolean` | サンドボックス化されている場合に Bash コマンドを自動承認する。デフォルト `true` |
| `excludedCommands` | `List<String>` | サンドボックスの外で実行されるコマンド。例：`git`、`docker` |
| `allowUnsandboxedCommands` | `Boolean` | `dangerouslyDisableSandbox` によってコマンドがサンドボックスを迂回することを許可する。`false` の場合、すべてのコマンドがサンドボックス内で実行される（または `excludedCommands` に含まれる）。デフォルト `true` |
| `network` | `SandboxNetworkConfig` | サンドボックス化されたコマンドのネットワークアクセス |
| `ignoreViolations` | `SandboxIgnoreViolations` | 報告しない違反（下記参照） |
| `enableWeakerNestedSandbox` | `Boolean` | 非特権の Docker 環境向けの弱いサンドボックス（Linux のみ）。セキュリティが低下する。デフォルト `false` |
| `failIfUnavailable` | `Boolean` | `enabled` が `true` なのにサンドボックスを開始できない場合、起動時にエラーで終了する。`false` の場合は、代わりに警告を出してコマンドをサンドボックスなしで実行する。デフォルト `false`。0.2.9 以降 |
| `filesystem` | `SandboxFilesystemConfig` | サンドボックス化されたコマンドのファイルシステムアクセス。0.2.9 以降 |
| `credentials` | `SandboxCredentialsConfig` | サンドボックス化されたコマンドから隠す認証情報ファイルと環境変数。0.2.9 以降 |
| `enableWeakerNetworkIsolation` | `Boolean` | macOS のみ：`trustd` サービスへのアクセスを許可する。一部のツールは独自のプロキシ経由で TLS 証明書を確認するためにこれを必要とする。セキュリティが低下する。デフォルト `false`。0.2.9 以降 |
| `allowAppleEvents` | `Boolean` | macOS のみ：サンドボックス化されたコマンドが Apple Events を送信することを許可する。これによりサンドボックスの外で他のアプリケーションを起動できるようになる。デフォルト `false`。0.2.9 以降 |
| `ripgrep` | `SandboxRipgrepConfig` | 独自の ripgrep コマンド。0.2.9 以降 |

`ignoreViolations` は `SandboxIgnoreViolations` を受け取ります。これはコマンドパターン（すべてのコマンドには `"*"`）から
違反テキストの部分文字列へのマップです。コマンドのテキストがパターンを含み、かつ違反のテキストがいずれかの文字列を
含むとき、その違反は報告されません。どちらの判定も glob ではなく単純な部分文字列一致であり、この設定が変えるのは
報告される違反であって、サンドボックスがブロックする対象ではありません。シリアライズ結果はマップそのものです：

```java
SandboxIgnoreViolations.forAllCommands(List.of("/etc/hosts"))   // {"*": ["/etc/hosts"]}

SandboxIgnoreViolations.of(Map.of(
    SandboxIgnoreViolations.ALL_COMMANDS, List.of("/etc/hosts"),
    "npm test", List.of("registry.npmjs.org")))
```

0.2.4 より前の非推奨の `(file, network)` コンストラクターは、両方のリストを `"*"` の下に置きます。

#### SandboxNetworkConfig

| コンポーネント | 型 | 説明 |
|-----------|------|-------------|
| `allowedDomains` | `List<String>` | サンドボックス内のプロセスが到達できるドメイン |
| `deniedDomains` | `List<String>` | `allowedDomains` に一致しても常にブロックされるドメイン |
| `allowManagedDomainsOnly` | `Boolean` | 管理設定で `true` のとき、管理設定の `allowedDomains` のみが有効になる |
| `allowUnixSockets` | `List<String>` | サンドボックス内でアクセスできる Unix ソケットのパス（例：SSH エージェント） |
| `allowAllUnixSockets` | `Boolean` | すべての Unix ソケットを許可する（安全性が低い） |
| `allowLocalBinding` | `Boolean` | localhost のポートへのバインドを許可する（macOS のみ） |
| `allowMachLookup` | `List<String>` | macOS のみ：許可する XPC/Mach サービス名。末尾のワイルドカードに対応 |
| `httpProxyPort` | `Integer` | 独自のプロキシを使う場合の HTTP プロキシのポート |
| `socksProxyPort` | `Integer` | 独自のプロキシを使う場合の SOCKS5 プロキシのポート |
| `strictAllowlist` | `Boolean` | `true` の場合、`allowedDomains` にないホストは確認を求めずに拒否される。サンドボックス化されたコマンドにのみ適用される。0.2.9 以降 |
| `tlsTerminate` | `SandboxTlsTerminateConfig` | 実験的。指定した CA 証明書と鍵を使って、サンドボックスのプロキシが HTTPS リクエストの本文を見られるようにする。0.2.9 以降 |

`SandboxTlsTerminateConfig(caCertPath, caKeyPath)` は CA 証明書とその秘密鍵のパスを保持します。
`new SandboxTlsTerminateConfig()` は両方を省くため、サンドボックスがセッション用の証明書を生成します。

#### SandboxFilesystemConfig（0.2.9 以降）

| コンポーネント | 型 | 説明 |
|-----------|------|-------------|
| `allowWrite` | `List<String>` | サンドボックス化されたコマンドが書き込める追加のパス。`Edit` の許可ルールのパスと結合される |
| `denyWrite` | `List<String>` | サンドボックス化されたコマンドが書き込めないパス。`Edit` の拒否ルールのパスと結合される |
| `denyRead` | `List<String>` | サンドボックス化されたコマンドが読み取れないパス。`Read` の拒否ルールのパスと結合される |
| `allowRead` | `List<String>` | `denyRead` の内側で再び読み取れるようにするパス |
| `allowManagedReadPathsOnly` | `Boolean` | 管理設定で `true` のとき、管理設定の `allowRead` のパスのみが使われる |
| `disabled` | `Boolean` | macOS と Linux のみ：ネットワークの分離は維持したまま、ファイルシステムの分離をオフにする。これにより `denyRead`、`credentials.files` の deny エントリ、そして Claude Code がマスクできないために拒否している mask エントリも外れる。デフォルト `false` |

`SandboxFilesystemConfig.denyingRead(paths)` は `denyRead` だけを設定したものを作成します。

#### SandboxCredentialsConfig（0.2.9 以降）

| コンポーネント | 型 | 説明 |
|-----------|------|-------------|
| `files` | `List<SandboxCredentialFileEntry>` | 保護する認証情報のファイルまたはディレクトリ |
| `envVars` | `List<SandboxCredentialEnvVarEntry>` | 保護する環境変数 |
| `allowPlaintextInject` | `Boolean` | 本物の値を平文の HTTP で送ることを許可する。デフォルト `false` |
| `awsPairs` | `List<SandboxAwsPair>` | 標準の AWS の変数名以外を使う場合に、1 つの AWS 認証情報を構成するマスク対象の変数 |
| `sigv4` | `SandboxSigv4Config` | プロキシが再署名できない AWS リクエストの扱い |

`SandboxCredentialsConfig.ofFiles(files)` と `ofEnvVars(envVars)` は、そのリストだけを設定したものを
作成します。

認証情報のエントリは、2 つの `SandboxCredentialMode` のいずれかで保護されます：`DENY`（`"deny"`）は
ファイルの読み取りをブロックするか、変数を未設定にします。`MASK`（`"mask"`）はサンドボックス化された
コマンドにプレースホルダーを見せ、外へ出る際にプロキシがそれを本物の値に置き換えます。macOS と Windows
では、ファイルに対する mask は deny と同じように動作します。

`SandboxCredentialFileEntry`（`path` と `mode` は必須。`(path, mode)` コンストラクターはそれらだけを
設定します）：

| コンポーネント | 型 | 説明 |
|-----------|------|-------------|
| `path` | `String` | ファイルまたはディレクトリのパス。必須 |
| `mode` | `SandboxCredentialMode` | `DENY` または `MASK`。必須 |
| `extract` | `String` | ファイル全体をマスクする代わりに、最初のグループがマスク対象の各値を示す正規表現。mask のみ |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | 何も一致しないとき：`WARN`（デフォルト）はファイルをそのまま読み取れる状態にし、`DENY` は読み取りをブロックし、`ERROR` はサンドボックスのセットアップで停止する。mask のみ |
| `decode` | `SandboxCredentialDecode` | JSON Web Token をマスクするには `JWT`。mask のみ |
| `maskClaims` | `List<String>` | トークン全体の代わりにマスクするトークンのクレーム。`decode` が必要。mask のみ |
| `maskDuplicates` | `Boolean` | ファイル内の別の場所にある各値のコピーもマスクする。mask のみ |
| `injectHosts` | `List<String>` | 本物の値を送るホスト。mask のみ |

`SandboxCredentialEnvVarEntry`（`name` と `mode` は必須。`(name, mode)` コンストラクターはそれらだけを
設定します）：

| コンポーネント | 型 | 説明 |
|-----------|------|-------------|
| `name` | `String` | 変数名。必須 |
| `mode` | `SandboxCredentialMode` | `DENY` は変数を未設定にし、`MASK` はプレースホルダーを見せる。必須 |
| `extract` | `String` | 値全体をマスクする代わりに、最初のグループがマスク対象の各値を示す正規表現。mask のみ |
| `onExtractNoMatch` | `SandboxExtractNoMatch` | 何も一致しないとき：`WARN`（デフォルト）は変数をマスクせずに残し、`DENY` は未設定にし、`ERROR` はサンドボックスのセットアップで停止する。`decode` と併用する場合は `WARN` のみ受け付ける。mask のみ |
| `decode` | `SandboxCredentialDecode` | JSON Web Token をマスクするには `JWT`。`extract` とは併用できない。mask のみ |
| `maskClaims` | `List<String>` | トークン全体の代わりにマスクするトークンのクレーム。`decode` が必要。mask のみ |
| `injectHosts` | `List<String>` | 本物の値を送るホスト。mask のみ |

`SandboxAwsPair(accessKeyIdVar, secretAccessKeyVar, sessionTokenVar)` は、アクセスキー ID とシークレット
アクセスキーを保持するマスク対象の変数（どちらも必須）と、任意でセッショントークンの変数を指定します。
2 引数のコンストラクターはセッショントークンを省きます。

`SandboxSigv4Config(streaming, presigned, sigv4a)` は、プロキシが再署名できない AWS リクエストの扱いを
種類ごとに設定します：チャンクごとの署名を持つストリーミングアップロード、署名付き URL、SigV4A の非対称
署名です。それぞれが `SandboxSigv4Handling` で、`DENY`（`"deny"`、デフォルト）はリクエストを拒否し、
`PASSTHROUGH`（`"passthrough"`）は再署名せずに転送します。

```java
SandboxCredentialsConfig credentials = new SandboxCredentialsConfig(
    List.of(new SandboxCredentialFileEntry("~/.aws/credentials", SandboxCredentialMode.DENY)),
    List.of(new SandboxCredentialEnvVarEntry("GITHUB_TOKEN", SandboxCredentialMode.MASK)),
    /* allowPlaintextInject */ null,
    List.of(new SandboxAwsPair("MY_AWS_KEY_ID", "MY_AWS_SECRET")),
    new SandboxSigv4Config(SandboxSigv4Handling.PASSTHROUGH, null, null));
```

#### SandboxRipgrepConfig（0.2.9 以降）

`SandboxRipgrepConfig(command, args)`：実行する ripgrep の実行ファイル（必須）と、それに渡す引数です。
`new SandboxRipgrepConfig(command)` は引数を渡しません。

#### 列挙型

各列挙型の `getValue()` はワイヤー上の値を返し（JSON のシリアライザでもあります）、`fromValue(String)` は
値を解析し、未知の値に対しては `IllegalArgumentException` を投げます。

| 列挙型 | 定数（ワイヤー上の値） |
|------|------------------------|
| `SandboxCredentialMode` | `DENY`（`"deny"`）、`MASK`（`"mask"`） |
| `SandboxExtractNoMatch` | `WARN`（`"warn"`）、`DENY`（`"deny"`）、`ERROR`（`"error"`） |
| `SandboxCredentialDecode` | `JWT`（`"jwt"`） |
| `SandboxSigv4Handling` | `DENY`（`"deny"`）、`PASSTHROUGH`（`"passthrough"`） |

`null` の必須コンポーネント（認証情報エントリの `path`、`name`、`mode`、`SandboxAwsPair` のいずれかの
変数、`SandboxRipgrepConfig` の `command`）は、レコードの構築時にそのコンポーネント名を示す
`NullPointerException` を投げます。

#### settings とのマージ

サンドボックスは `--settings` の JSON の中で、その `sandbox` キーとして CLI に届きます。
[`settings()`](#settings) にも `sandbox` ブロックがある場合、オプションはその上にキーごとにマージされます
（0.2.9 以降。以前はオプションがブロック全体を置き換えていたため、`filesystem.denyRead` や `credentials`
など `settings` だけが設定していたキーが黙って失われていました）：

1. オプションは、すべての `null` を除いた JSON に変換されるため、`null` のままにしたコンポーネントが
   `settings` を上書きすることはありません。
2. オプションが設定したキーは `settings` の値を置き換え、省いたキーは `settings` の値を保持します。
   ネストしたオブジェクト（`network`、`filesystem`、`credentials`、`ignoreViolations` など）も同じように
   キーごとにマージされます。
3. 2 つのネストしたオブジェクトは、代わりに丸ごと置き換えられます：`ripgrep` と `network.tlsTerminate`
   です。どちらも 1 つのコマンド、または 1 組の証明書と鍵を表すため、2 か所から半分ずつ混ぜると、一方の
   コマンドや証明書がもう一方の引数や鍵と組み合わされてしまいます。
4. 5 つのリストは置き換えではなく結合されます：`filesystem.denyRead`、`filesystem.denyWrite`、
   `network.deniedDomains`、`credentials.files`、`credentials.envVars` です。`settings` のエントリが先、
   続いてオプションのエントリが並び、重複する文字列は除かれます（認証情報のオブジェクトはすべて保持
   されます）。`network.allowedDomains`、`excludedCommands`、`ignoreViolations` のエントリのリストなど、
   オプションが設定するそれ以外のリストは `settings` のものを置き換えます。結合すると、オプションが
   選んだ以上のものを許可、免除、または隠すことになるためです。
5. `settings` の 2 つの値は、オプションを打ち消す場合に取り除かれます：
   - `filesystem.disabled: true`。オプションが `filesystem` または何らかの `credentials.files` エントリを
     設定し、`filesystem.disabled` は設定していない場合です。そうしないと、Claude Code はファイル
     システムの分離とその拒否を無効にしてしまいます。
   - `network.httpProxyPort` と `network.socksProxyPort`。それぞれ、オプションが
     `network.allowedDomains`（空のリストでも）、空でない `network.deniedDomains`、または
     `network.strictAllowlist(true)` を設定し、そのポートは設定していない場合です。そうしないと、
     settings 独自のプロキシへの通信がそれらのリストを素通りしてしまいます。

`settings` 内の `sandbox` の値が JSON オブジェクトでない場合は、空として扱われます。`settings` の
その他のキー（`permissions`、`hooks` など）は変更されずにそのまま渡されます。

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

`sandbox` が設定され `settings` が null の場合、`extraArgs` の `"settings"` エントリがマージ対象の設定を
提供し（空白の値はなしとみなされます）、2 つ目の `--settings` フラグとして送られることはありません。
以前はそれがマージ済みの値を置き換えていました。`settings` が設定されている場合、そのエントリは無視
されます。

### plugins()

ローカルディレクトリから Claude Code プラグインを読み込みます。

```java
.plugins(List.of(
    ClaudeAgentOptions.SdkPluginConfig.local("/path/to/my-plugin")
))
```

各 `local` プラグインは `--plugin-dir=<path>` になります。null のパスは `connect()` に `CLIConnectionException` を投げさせます（0.2.9 以降）。それ以外の `type` は `connect()` に `IllegalArgumentException` を投げさせます（0.2.6 以降。以前はスキップされていました）。[プラグインシステム](./feature-plugin-system.md)を参照してください。

### outputFormat()

構造化出力のフォーマット（Messages API スタイル）。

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

スキーマは `--json-schema=<json>` として送られます。シリアライズできないスキーマは、破棄されるのではなく
`CLIConnectionException` で `connect()` を失敗させます。

### enableFileCheckpointing()

巻き戻し用のファイルチェックポイントを有効にします。

```java
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))  // so UserMessage carries a uuid
```

CLI プロセスに `CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=true` を設定し、
`ClaudeSDKClient.rewindFiles(userMessageId)` を使えるようにします。巻き戻し先の `uuid` は、ユーザー
メッセージをリプレイすることで得られます。`sessionStore()` とは併用できません。

## 完全な例

### 例 1：読み取り専用のコード分析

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

### 例 2：対話的な開発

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

### 例 3：予算を意識したバッチ処理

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

### 例 4：フック付きのカスタムツール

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

### 例 5：セッションの再開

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

### 例 6：権限コールバック付きのストリーミング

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

## ベストプラクティス

### 1. ファイル操作では必ず作業ディレクトリを設定する

```java
// ✅ Good
.cwd(Path.of("/project/root"))

// ❌ Bad: Undefined behavior
// No cwd set, files relative to CLI process directory
```

### 2. 適切なモデルを使う

```java
// ✅ Good: Match model to task
.model("claude-haiku-4-5")  // Simple tasks
.model("claude-sonnet-5") // Balanced
.model("claude-opus-4-6")   // Complex reasoning

// ❌ Bad: Always using most expensive
.model("claude-opus-4-6")  // For everything!
```

### 3. 予算の上限を設定する

```java
// ✅ Good: Protect against unexpected costs
.maxBudgetUsd(1.0)
.maxTurns(10)

// ❌ Bad: No limits
// Could get expensive!
```

### 4. ツールを適切に設定する

```java
// ✅ Good: Explicit tool control
.allowedTools(List.of("Read", "Grep"))
.disallowedTools(List.of("Bash"))

// ❌ Bad: All tools allowed by default
// Potential security risk
```

### 5. システムプロンプトを使う

```java
// ✅ Good: Guide behavior
.systemPrompt("You are a code reviewer. Focus on security.")

// ❌ Bad: No guidance
// Claude may not understand context
```

### 6. ファイル操作ではチェックポイントを有効にする

```java
// ✅ Good: Enable for safety
.enableFileCheckpointing(true)
.extraArgs(Map.of("replay-user-messages", ""))

// Allows rewinding if mistakes: pass the uuid of a replayed UserMessage
client.rewindFiles(userMessageUuid);
```

### 7. 機密データは慎重に扱う

```java
// ✅ Good: Don't pass secrets in env
.env(Map.of("CONFIG_PATH", "/path/to/config"))

// ❌ Bad: Secrets in environment
.env(Map.of("API_KEY", "secret-123"))  // Logged!
```

## 関連ドキュメント

- [単純なクエリ](./feature-simple-queries.md) — クエリでのオプションの使い方
- [対話型の会話](./feature-interactive-conversations.md) — クライアントでのオプションの使い方
- [MCP サーバー](./feature-mcp-servers.md) — MCP サーバーの設定
- [フック](./feature-hooks.md) — フックの設定
- [権限](./feature-permissions.md) — 権限システム
