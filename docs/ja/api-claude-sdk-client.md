# ClaudeSDKClient API リファレンス

双方向の会話のための対話的クライアントです。

> **この翻訳について**：正式なドキュメントは英語版のみです。この翻訳は[英語の原文](../api-claude-sdk-client.md)より古い場合があります。内容が食い違う場合は英語版が正となります。コードブロックは英語の原文と完全に同一で、翻訳していません。

## クラスの概要

```java
public class ClaudeSDKClient implements AutoCloseable
```

Claude とのステートフルで対話的な会話のためのクライアントです。

## コンストラクタ

```java
public ClaudeSDKClient()
public ClaudeSDKClient(ClaudeAgentOptions options)
public ClaudeSDKClient(ClaudeAgentOptions options, Transport transport)
```

null でない `transport` を渡すと、クライアントは CLI のサブプロセスを起動する代わりにそれを使います。
SDK はその `connect()` を呼び、プロンプトを `write()` で書き込み、フック、エージェント、その他の
initialize リクエストの設定を制御プロトコル経由で送ります。CLI フラグとなるオプション（モデル、cwd、
権限モード、ツール、その他サブプロセストランスポートがフラグに変換するもの）は独自トランスポートには
適用されず、ストアを使うセッションのレジュームも行われません。

## 接続メソッド

### connect()

```java
public void connect() throws CLIConnectionException
```

Claude Code CLI への接続を確立します。

**スレッド安全性**：スレッドセーフ、冪等。`connect()`、`disconnect()`、`close()` は
直列化されます（0.2.6 以降）：別のスレッドですでに実行中の呼び出しがあれば、それを待ちます。

**送出**：close() の後に呼ばれた場合、または接続の途中で別のスレッドから `close()` が
呼ばれた場合は `IllegalStateException`（接続処理はまず自分が用意したものをすべて解放します）

### connect(String initialMessage)

```java
public void connect(String initialMessage) throws CLIConnectionException
```

接続して初期メッセージを送信します。null でないメッセージは空文字列も含めてすべて送信されます
（0.2.6 以降、Python SDK と同様）。メッセージなしで接続するには `null` を渡すか、`connect()` を
呼んでください。

**送出**：CLI を起動できない場合（実行ファイルが見つからない場合はサブクラスの
`CLINotFoundException`）、または `user(...)` が設定されている場合は `CLIConnectionException`。
接続に失敗した場合は、再送出の前にプロセス、そのスレッド、一時的な `CLAUDE_CONFIG_DIR` を
片づけます。

### isConnected()

```java
public boolean isConnected()
```

接続済みかどうかを確認します。

**戻り値**：`boolean`

### disconnect() / close()

```java
public void disconnect()
public void close()
```

接続を閉じ、リソースを片づけます。

**スレッド安全性**：スレッドセーフ、冪等。`connect()` と直列化されます：別のスレッドが接続中
または切断中に行われた呼び出しは、その完了を待ちます。

0.2.6 以降、`canUseTool`、フック、SDK MCP ツールのコールバックの内部からでも、呼び出し元
スレッドの割り込みフラグが立っている状態でも、安全に呼び出せます。CLI にはそれでも stdin の
EOF と終了のための猶予期間が与えられ、割り込みフラグは保持されます。呼び出し元のコールバックが
処理中のリクエストには応答が返されないままになります。

組み込みのトランスポートでは、stdin が閉じられてから Claude Code に 5 秒間の終了猶予が
与えられます。その後もまだ実行中の場合（まだ応答を書き込んでいる、またはバックグラウンドの
サブエージェントやシェルコマンドで処理中）、SDK はそれを停止し、その処理は失われ、プロセス ID を
示す `WARNING` が `java.util.logging` を通じて 1 件ログに出力されます（0.2.9 以降）。
バックグラウンドのサブエージェントを先に終わらせるには、
[`waitForBackgroundAgents(true)`](#バックグラウンドのサブエージェントを待つ) を設定し、切断する前に
`receiveResponse()` を最後まで読んでください。

このスレッドでも別のスレッドでも、読み取り中の `receiveResponse()` または `receiveMessages()`
ループはエラーなしで終了するため、`waitForBackgroundAgents` の有無にかかわらず、ループ本体から
`disconnect()` を呼び出しても安全です。ループがまだ読んでいないメッセージは、CLI からの未読の
エラーも含めて破棄されます。

## メッセージの送信

### sendMessage(String prompt)

```java
public void sendMessage(String prompt)
```

メッセージを送信し、受信を続けます。

### sendMessage(String prompt, String sessionId)

```java
public void sendMessage(String prompt, String sessionId)
```

特定のセッションにメッセージを送信します。

### query(String prompt)

```java
public void query(String prompt)
```

メッセージを送信します。プロンプトが書き出された時点で戻ります —— 応答は
[`receiveResponse()`](#receiveresponse) または [`receiveMessages()`](#receivemessages) で
読み取ってください。

オプションで `verbatimPrompts(true)` を指定すると、このクライアントが書き込むすべてのプロンプト ——
`connect(String)`、`sendMessage`、両方の `query` 形式からのもの —— に `client_composed: true` が付き、
Claude Code はそれを書かれたとおりに届けます（`@path` の展開もスラッシュコマンドのディスパッチも
行いません）。ストリーミングされたメッセージには、コピーに対してスタンプが付けられます。

`query(prompt, "default")` と同等です。

### query(String prompt, String sessionId)

```java
public void query(String prompt, String sessionId)
```

特定のセッションに対してクエリを行います。

### query(Iterator&lt;Map&lt;String, Object&gt;&gt; messageStream)

```java
public void query(Iterator<Map<String, Object>> messageStream)
public void query(Iterator<Map<String, Object>> messageStream, String sessionId)
```

生のメッセージ map を送信します。文字列形式では組み立てられないフィールドがメッセージに必要なとき
—— `origin` の帰属、構造化されたコンテンツブロック、明示的な `uuid` —— には、`query(String)` では
なくこちらを使ってください：

```java
Map<String, Object> message = new HashMap<>();
message.put("type", "user");
message.put("message", Map.of("role", "user", "content", "Reply with exactly: one"));
message.put("parent_tool_use_id", null);
message.put("origin", Map.of("kind", "human"));   // attribute the turn

client.query(List.of(message).iterator());
for (Message msg : client.receiveResponse()) { /* ... */ }
```

`session_id` を省略したメッセージには `"default"` が —— 2 引数のオーバーロードでは `sessionId` が
—— 補われます。このフィールドを追加する際、呼び出し側の map は変更されずコピーされるので、不変の
map を渡しても安全です。

`query(String)` と同様、このメソッドは CLI の stdin を開いたままにするので、セッションを通じて
繰り返し呼び出せ、文字列版のオーバーロードと自由に混ぜられます。

> **v0.1.23 で変更。** このメソッドは以前、イテレータを内部のワンショットなストリーミング経路に
> 渡していました。その経路はイテレータを使い切ると stdin を閉じます。それによりセッションが終了し、
> CLI が終了して、次の `query()` や `sendMessage()` が
> `ProcessTransport is not ready for writing` で失敗していました。現在は Python SDK に合わせて
> 直接書き出します。セッションを終わらせるために古い挙動に頼っていた場合は、代わりに
> `disconnect()` を呼ぶ（または try-with-resources を使う）ようにしてください。

メッセージは呼び出しが戻る前に書き出されるため、連続した呼び出しの順序が保たれます。イテレータが
まだ値を生成している間に応答を読みたい場合は、遅延または無限のイテレータを自分のスレッドから
駆動してください。

## メッセージの受信

### receiveMessages()

```java
public Iterator<Message> receiveMessages()
```

すべてのメッセージを走査するイテレータを取得します（継続的）。

**スレッド安全性**：スレッドセーフですが、メッセージは複数のイテレータに分配されます

**戻り値**：`Iterator<Message>`

**送出**（`hasNext()` から）：待機中のスレッドが割り込まれた場合、`InterruptedException` を
原因とする `ClaudeSDKException`。割り込みフラグは復元されます（0.2.6 以降。それ以前は、割り込みが
あるとストリームが完了したかのように終了していました）

### receiveResponse()

```java
public Iterable<Message> receiveResponse()
```

次の ResultMessage までのメッセージを取得します（自動的に閉じます）。

**スレッド安全性**：スレッドセーフ

**戻り値**：`Iterable<Message>`

**送出**：`receiveMessages()` と同様、待機中のスレッドが割り込まれた場合は
`InterruptedException` を原因とする `ClaudeSDKException`。割り込みフラグは復元されます

`waitForBackgroundAgents` を使わない場合、最後のメッセージは常に `ResultMessage` です。
`disconnect()`（ループ本体から、または別のスレッドから）は、応答をエラーなしで早期に終了させます。
`ResultMessage` より前に終わることもあります。

#### バックグラウンドのサブエージェントを待つ

0.2.9 以降、`ClaudeAgentOptions.builder().waitForBackgroundAgents(true)` を指定すると、
Claude Code がまだ処理中であると報告している間（たとえば、バックグラウンドで開始した
サブエージェントが実行中であるため）、`receiveResponse()` は `ResultMessage` の後も読み続けます。
その処理が終わったときに Claude が実行するターンも、`ResultMessage` を含めて、Claude Code が
アイドル状態を報告するまで返されます。そのため 1 つの応答に複数の `ResultMessage` オブジェクトが
含まれることがあり、別のメッセージ型で終わることもあります。ターン間に `interrupt()` した後は、
1 つも含まれないこともあります。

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

待機が終わるのは次の場合です：

- 結果の後に Claude Code がアイドル状態を報告したとき
- 自分のプロンプトへの回答が届いた後に、別のプロンプトを送ったとき（そのプロンプトのターンは
  次の呼び出しが読みます）
- ストリームの終わり、またはクライアントが切断したとき
- 新しいターンが始まらないまま、ターン間で `CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS` が経過したとき。
  値はミリ秒単位で、オプションの `env`、次にプロセスの環境から読み取られます。デフォルトは
  10 分で、`0` は無制限を意味します。SDK が開始を確認したバックグラウンドのサブエージェントや
  ワークフローがまだ実行中の間は一切制限がなく、Claude が `canUseTool` コールバックを待っている間
  （セッション状態 `requires_action`）は時計が止まります。

バックグラウンドのシェルコマンド（`run_in_background` 付きの `Bash`）は待ちません：Claude Code は
それを処理中の要因として数えないためです。このオプションには Claude Code 2.1.284 以降が必要で、
`CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0` または `CLAUDE_CODE_SDK_READS_SESSION_STATE=0` が
設定されている場合は効果がありません。その場合、`receiveResponse()` は従来どおり最初の結果で
停止します。結果とプロンプトを対応づけるため、クライアントが書き込むすべてのプロンプトに `uuid` が
付きます（ストリーミングするメッセージに自分で設定した空でない文字列の `uuid` は保持されます）。
これが依存するセッション状態のフレームが `receiveMessages()` から返されることはありません。
`ClaudeSDK.query()` はこのオプションを無視します。
[バックグラウンドのサブエージェントを待つ](./feature-interactive-conversations.md#バックグラウンドのサブエージェントを待つ)を
参照してください。

## 制御メソッド

### interrupt()

```java
public void interrupt()
```

現在の実行を中断します。

**スレッド安全性**：スレッドセーフ

### setModel(String model)

```java
public void setModel(String model)
```

AI モデルを変更します。

**引数**：`model` —— モデル名またはエイリアス（例：`"claude-sonnet-5"`、`"haiku"`）。既定のモデルにするには `null`。CLI は完全なモデル ID を API に照合するため、廃止された ID は失敗します。エイリアスは現行のモデルに対応付けられます。

### setPermissionMode(PermissionMode mode)

```java
public void setPermissionMode(PermissionMode mode)
```

権限モードを変更します。

**引数**：`mode` —— 新しい権限モード

### rewindFiles(String userMessageId)

```java
public void rewindFiles(String userMessageId)
```

追跡対象のファイルを、指定したユーザーメッセージ時点の状態に巻き戻します。

ファイルの変更を追跡するための `enableFileCheckpointing(true)` と、ストリーム中の `UserMessage`
オブジェクトが巻き戻し先の `uuid` を持つようにするための
`extraArgs(Map.of("replay-user-messages", ""))` が必要です。

**引数**：`userMessageId` —— 巻き戻し先のユーザーメッセージの UUID

### getMcpStatus()

```java
public McpStatusResponse getMcpStatus()
```

MCP サーバーの接続状態を取得します。

**戻り値**：`McpStatusResponse` —— その `mcpServers()` はサーバーごとに 1 つの `McpServerStatus` を列挙します

### reconnectMcpServer(String serverName)

```java
public void reconnectMcpServer(String serverName)
```

接続に失敗した、または切断された MCP サーバーへの接続を再試行します。

### toggleMcpServer(String serverName, boolean enabled)

```java
public void toggleMcpServer(String serverName, boolean enabled)
```

MCP サーバーを有効化または無効化します。無効化するとサーバーは切断され、そのツールは利用可能な
ツールの集合から取り除かれます。有効化すると再接続され、ツールが再び利用可能になります。

### stopTask(String taskId)

```java
public void stopTask(String taskId)
```

実行中のバックグラウンドタスクを停止します。

**引数**：`taskId` —— `TaskStartedMessage` から得たタスク ID

このメソッドが戻った後、CLI はタスクの終了を、終端ステータス（停止したタスクでは `"killed"`）を持つ
`TaskUpdatedMessage` として報告します。ステータスが `"stopped"` の `TaskNotificationMessage` が続く
こともありますが、抑制される場合もあるため、どちらのメッセージであれ終端ステータスを終了とみなして
ください（`TaskUpdatedMessage.TERMINAL_TASK_STATUSES` を参照）。

### getContextUsage()

```java
public ContextUsageResponse getContextUsage()
```

現在のコンテキストウィンドウの使用状況をカテゴリ別に取得します。

CLI の `/context` コマンドが表示するのと同じデータを返します。カテゴリごとのトークン数、合計使用量、
MCP ツール・メモリファイル・エージェントの詳細な内訳が含まれます。

**戻り値**：次のフィールドを持つ `ContextUsageResponse`
- `categories` —— `ContextUsageCategory` のリスト（name、tokens、color）
- `totalTokens` —— コンテキストウィンドウ内の合計トークン数
- `maxTokens` —— 実効的なコンテキスト上限
- `percentage` —— 使用済みコンテキストの割合（0〜100）
- `model` —— モデル名
- 加えて省略可能なフィールド：`autoCompactThreshold`、`memoryFiles`、`mcpTools`、`agents` など

**送出**：接続していない場合は `CLIConnectionException`

### getServerInfo()

```java
public Map<String, Object> getServerInfo()
```

サーバーの初期化情報を取得します：利用可能なコマンド、出力スタイル、サーバーの機能。

**戻り値**：`Map<String, Object>` —— `initialize` レスポンスからの情報。レスポンスに本体がない
場合は空のマップ（0.2.6 以降。以前は `null` でした）

## スレッド安全性

- **connect()**：スレッドセーフ、`disconnect()` および `close()` と直列化
- **送信系メソッド**：スレッドセーフ
- **受信系メソッド**：スレッドセーフですが、キューを共有します
- **制御系メソッド**：スレッドセーフ
- **close()**：スレッドセーフ、冪等

## リソース管理

常に try-with-resources を使ってください：

```java
try (ClaudeSDKClient client = ClaudeSDK.createClient()) {
    // Use client
}
```

## 関連項目
- [対話的な会話のガイド](./feature-interactive-conversations.md)
