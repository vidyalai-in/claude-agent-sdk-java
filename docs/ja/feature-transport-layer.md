# トランスポート層

Claude Code との通信のための独自トランスポート実装です。

> **この翻訳について**：正式なドキュメントは英語版のみです。この翻訳は[英語の原文](../feature-transport-layer.md)より古い場合があります。内容が食い違う場合は英語版が正となります。コードブロックは英語の原文と完全に同一で、翻訳していません。

## 概要

トランスポート層は Claude Code CLI との I/O を担います。リモート接続や別の通信手段のために、独自の
トランスポートを実装できます。

## Transport インターフェース

```java
public interface Transport extends AutoCloseable {
    void connect() throws CLIConnectionException;
    void write(String data) throws CLIConnectionException;
    Iterator<Map<String, Object>> readMessages();
    void endInput();
    boolean isReady();
    void close();
}
```

## 既定の実装

### SubprocessCLITransport

既定のトランスポートは Claude Code CLI をサブプロセスとして生成します。これは options だけから
構築されます —— プロンプトとストリーミングモードは、トランスポートではなく
`ClaudeAgentOptions` とメッセージストリームが運びます：

```java
Transport transport = new SubprocessCLITransport(options);
```

**機能**：
- サブプロセスのライフサイクル管理
- stdin/stdout による通信
- バッファ付きの読み取り
- stderr コールバックのサポート
- 自動的な後片づけ
- 猶予期間を設けた穏当なシャットダウン（stdin の EOF 後、SIGTERM を送る前に、サブプロセスが
  セッションファイルをフラッシュするのを待ちます。まだ実行中の CLI を停止しなければならない場合は
  `WARNING` をログに出します。下記の**時間制限付きの `close()`** を参照）
- 既定で `CLAUDE_CODE_ENTRYPOINT=sdk-java` を設定（`ClaudeAgentOptions.env()` で上書き可能）
- 呼び出し側の `env()` または継承した環境が（大文字小文字を問わず）すでにその名前を持つ場合を除き、
  `CLAUDE_CODE_SDK_READS_SESSION_STATE=1` を設定します。これにより CLI は `sdk_host_only` の印が付いた
  `session_state_changed` フレームを報告し、`QueryHandler` はそれを読んで stdin を閉じてよいタイミングを
  判断し、利用側に届く前に破棄します。[アーキテクチャ → stdin のライフサイクル](./architecture.md#stdin-のライフサイクルと実行の終了)
  を参照してください。トランスポートが設定する変数の完全な一覧は
  [設定オプション → env()](./feature-configuration-options.md#env) にあります。
- CLI のバージョンを、最初の `system`/`init` メッセージの `claude_code_version` フィールドから、
  トランスポートごとに 1 回確認します。そのため `cliPath` が実行されるのはセッションを開始するときだけです
  （別途 `<cli> -v` で探査することはありません）。CLI がバージョンを報告しない場合はログに `WARNING` を
  出します：2.0.0 未満のバージョンと、最初期の 2.0 リリースはバージョンを送りません。また、`verbatimPrompts`
  が有効なのに CLI が 2.1.248 より古い（`client_composed` を無視する）場合や、バージョンを報告しない
  （`unknown` と表示されます）場合にも警告します。`CLAUDE_AGENT_SDK_SKIP_VERSION_CHECK` を設定すると
  この確認は無効になります。
- `sandbox` オプションを `settings` の `sandbox` ブロックへキーごとにマージし（0.2.9 以降。以前はブロックを
  置き換えていました）、その結果を 1 つの `--settings` 値として送ります。設定を読み込めない場合は、それを
  落とすのではなく `connect()` を `CLIConnectionException` で失敗させます。
  [設定オプション → sandbox()](./feature-configuration-options.md#sandbox) と
  [settings()](./feature-configuration-options.md#settings) を参照してください。

### CLI フラグの転送

`SubprocessCLITransport.buildCommand()` は `ClaudeAgentOptions` を CLI フラグへ変換します。0.2.9 以降、
オプションの値は 1 つの `--flag=value` 引数としてフラグにつなげられます。例外については
[`--flag=value` 形式のオプション値](#--flagvalue-形式のオプション値029)を参照してください。最近の
オプションに関係する主なフラグは次のとおりです：

| オプション | CLI フラグ | 備考 |
|---|---|---|
| `sessionStore(...)` | `--session-mirror` | `sessionStore != null` のときに追加されます。CLI に stdout へ `transcript_mirror` フレームを出すよう指示し、SDK がそれを取り出して設定済みの `SessionStore` へ転送します。 |
| `thinking(ThinkingConfigAdaptive(SUMMARIZED))` | `--thinking=adaptive --thinking-display=summarized` | `--thinking-display` が転送されるのは `Adaptive` と `Enabled` の設定のときだけです（しかも `display != null` のときのみ）。`Disabled` は決して出しません。 |
| `thinking(ThinkingConfigEnabled(20000, OMITTED))` | `--max-thinking-tokens=20000 --thinking-display=omitted` | `display` が設定されている場合、両方のフラグが一緒に出ます。 |
| `systemPrompt(SystemPromptCustom.of(p, …))` | `--system-prompt=<p>` | 普通の文字列と同じです。`snapshot` は代わりに `initialize` リクエストで送られます。null の `p` は `CLIConnectionException` を投げます（0.2.9 以降）。 |
| `plugins(List.of(SdkPluginConfig.local(dir)))` | `--plugin-dir=<dir>` | `local` プラグインごとに 1 つ。それ以外の種類は `IllegalArgumentException` を投げます（0.2.6 より前はスキップされていました）。null の `dir` は `CLIConnectionException` を投げます（0.2.9 以降）。 |
| `thinking(ThinkingConfigEnabled(0))` | `--max-thinking-tokens=0` | Python SDK と同様、予算 0 も受け付けて送ります。 |
| `continueConversation(true)` | `--continue` | `sessionStore` がない場合のみ（0.2.9 以降）。ストアがある場合、SDK は続行するセッションをストアから解決し、`--resume=<id>` で再開します。ストアに続行するものがない場合（セッションがない、またはサイドチェーンしかない）、セッションは新しく始まります。0.2.9 より前は CLI が `--continue` を受け取り、cwd の最新のローカルトランスクリプトを継続していたため、それはストアが一度も見ていないものである可能性がありました。 |
| `maxTurns(0)`、`model("")`、`fallbackModel("")`、`permissionPromptToolName("")`、`resume("")`、`sessionId("")`、`settings("")`、`mcpServersJson("")` | *（なし）* | Python が偽値を省略するのと同様、空文字列と `0` は省略されます（0.2.6 以降）。 |
| `mcpServers(Map)`、`outputFormat(json_schema)` | `--mcp-config <json>`、`--json-schema=<json>` | シリアライズできない値は、フラグを落とす代わりに `CLIConnectionException` で `connect()` を失敗させます。 |

**stderr のパイプ**：stderr がパイプされるのは `options.stderrCallback() != null` のときだけです。
それ以外の場合、CLI は JVM の stderr を継承します（0.2.6 以降。Python SDK の `stderr=None` と同じ
です）。以前はパイプされたまま一度も読まれなかったため、パイプのバッファ（約 64 KB）を超える stderr を
書いた CLI は次の書き込みでブロックしていました。従来の `--debug-to-stderr` 追加引数の検出は 0.1.13 で削除されました（当該 CLI フラグの非推奨化への
備え）。CLI の詳細なデバッグ出力を取得したい場合は、`extraArgs(Map.of("debug-file", "/path/to/log"))`
を渡し、そのファイルを読んでください。

**stderr コールバックの隔離**（0.1.16）：`stderrCallback.accept(line)` の呼び出しは 1 行ごとに
`try/catch(Throwable)` で包まれます。例外を投げるコールバックは捕捉されて `FINE` レベルで記録され、
読み取りループは次の行へ進みます。以前は 1 度の送出でループが抜けてしまい、そのセッションの残りの
間、後続の stderr 行がすべて黙って捨てられていました。外側ループの失敗（ストリームの予期せぬ閉鎖、
I/O エラー）も、黙って握りつぶされる代わりに `FINE` で記録されます。

**時間制限付きの `close()`**（0.2.6）：Python SDK と同様、`close()` のすべての段階に時間制限があるため、
黙ったままの CLI や、満杯の stdin パイプでブロックした書き込みによってハングすることはもうありません：

1. stdin を閉じるために書き込みロックを取得し、最大 5 秒待ちます。書き込みがまだロックを保持している
   場合は、stdin を閉じずに CLI を停止し、書き込みがロックを手放した後で別のスレッドから stdin を閉じます。
2. stdin の EOF の後、CLI がセッションファイルをフラッシュできるよう、終了を最大 5 秒待ちます。
3. CLI がまだ実行中であれば、`WARNING` を 1 件ログに出し（0.2.9 以降）、SIGTERM を送って最大 5 秒待ちます。
   警告は CLI の pid と猶予期間を示し、進行中の応答、サブエージェント、バックグラウンドのシェルコマンドなどの
   未完了の処理が失われたことを伝え、`ClaudeSDK.query()` を最後まで読むか、`waitForBackgroundAgents(true)` を
   設定して切断前に `receiveResponse()` を最後まで読むよう提案します（[対話的な会話 →
   バックグラウンドのサブエージェントを待つ](./feature-interactive-conversations.md#バックグラウンドのサブエージェントを待つ)を参照）。
   その間に CLI が終了していれば何も出力されません。
4. それでも実行中であれば SIGKILL を送り、最大 5 秒待ちます。この段階は `FINE` でログに出力されます
   （0.2.9 以降。以前は SIGTERM の段階と同様に `WARNING` でした）。
5. stderr と stdout のリーダーのエグゼキュータをシャットダウンし（2 秒、その後 1 秒で強制）、その下の
   パイプを閉じます。

段階 3 の警告は次のとおりです：

```
Claude Code (pid 12345) was still running 5 seconds after its input was closed, so the SDK stopped it. Any unfinished work was lost, such as a reply in progress, a sub-agent or a background shell command. To let background sub-agents finish, read ClaudeSDK.query() to the end, or set ClaudeAgentOptions.waitForBackgroundAgents(true) and read ClaudeSDKClient.receiveResponse() to the end before disconnecting.
```

割り込みによってこれらの待機が短くなることはありません。`close()` は実行中は割り込みフラグをクリアし、
戻るときに再び立てます。そのため、フラグが立っている呼び出し元や、途中で割り込まれた呼び出し元でも、
stdin を閉じて CLI に猶予期間を与えます。`canUseTool`、フック、SDK MCP のコールバックの内部から
呼ばれた `disconnect()`/`close()` でも同じです。そのコールバックが処理中のリクエストには応答が返されない
ままになります。0.2.6 より前は、そのような close は stdin を閉じずに CLI を kill していました。

**孤児となった子プロセスの後始末**（0.1.18）：生成された CLI プロセスはすべて静的な
`ACTIVE_CHILDREN` 集合に登録され、`close()` が走る前にプロセスが終了した場合は、JVM のシャット
ダウンフックがまだ生きているものをベストエフォートで終了させます。`close()` は終了手段を段階的に
強めていき（猶予期間 → `destroy()` / SIGTERM → `destroyForcibly()` / SIGKILL）、**もはや生きて
いないことを確認してから初めて**（`!process.isAlive()`）そのプロセスを `ACTIVE_CHILDREN` から
取り除きます。何らかの理由でこの段階的な終了を生き延びた子プロセス（競合した kill や、タイムアウト
した `waitFor` など）は追跡され続けるので、シャットダウンフックの回収処理がもう一度手を出す機会を
得られ、孤児の `claude` プロセスとして漏れ出すことがありません。

**`resume` / `sessionId` の argv フラグ注入への対策**（0.1.19）：`buildCommand()` は `resume` と
`sessionId` を、2 つに分かれたトークン（`--resume`、`<value>`）ではなく、単一の `--flag=value`
argv トークン（`--resume=<value>`、`--session-id=<value>`）として出します。CLI は `--resume` を
値が*省略可能*なものとして宣言しているため、2 トークン形式ではダッシュで始まる値がフラグに束縛
されず、独立した CLI フラグとして解釈されてしまいます。したがって、信頼できない入力を
`resume`/`sessionId` に流し込むアプリケーション（リクエストからセッション ID を読む「セッションを
再開する」エンドポイントなど）は、任意の CLI フラグを注入され得ました —— `resume("--version")` は
黙って `claude --version` を実行し、メッセージが 0 件になっていました。等号形式なら値は常にフラグに
束縛され、CLI はダッシュで始まる値を無効なセッション ID として拒否します。これは argv レベルの話で
（オプションごとに 1 引数、**シェルは一切介在しません**）、コマンド実行ではなくフラグ注入であり、
信頼できない入力をこれらのオプションへ転送しているアプリだけに影響します。`buildCommand()` の他所で
すでに使われている `--setting-sources=` のスタイルと揃っています。

0.2.9 以降、この形式はもはやこの 2 つのオプションに特有のものではありません：すべてのオプション値が
`--flag=value` として送られます。次の節を参照してください。

### `--flag=value` 形式のオプション値（0.2.9）

**破壊的変更。** 0.2.9 以降、`buildCommand()` は各オプションの値を、以前の 2 つの引数（`--flag`、`value`）
ではなく、1 つの `--flag=value` 引数としてフラグにつなげます。そうしないと、システムプロンプト、モデル名、
ディレクトリなどダッシュで始まる値が、CLI にそれ自体オプションとして読まれてしまう可能性があります。
CLI にとっては、最初の `=` より後ろはすべて値です。空であっても、ダッシュで始まっても、別のオプションの
ように見えても同じです。これは上記の 0.1.19 の `resume`/`sessionId` の強化を、Python SDK と同様に
すべてのオプションへ広げたものです（#1501）。

| オプション | 0.2.9 より前 | 0.2.9 以降 |
|---|---|---|
| `model("claude-sonnet-5")` | `--model`、`claude-sonnet-5` | `--model=claude-sonnet-5` |
| `systemPrompt("-v is verbose")` | `--system-prompt`、`-v is verbose` | `--system-prompt=-v is verbose` |
| `systemPrompt` なし | `--system-prompt`、`""` | `--system-prompt=` |
| `tools(List.of())` | `--tools`、`""` | `--tools=`（すべてのツールを無効化） |
| `addDirs(List.of(Path.of("/libs")))` | `--add-dir`、`/libs` | `--add-dir=/libs` |
| `thinking(new ThinkingConfigDisabled())` | `--thinking`、`disabled` | `--thinking=disabled` |

`--append-system-prompt`、`--system-prompt-file`、`--allowedTools`、`--disallowedTools`、`--max-turns`、
`--max-budget-usd`、`--task-budget`、`--fallback-model`、`--betas`、`--permission-prompt-tool`、
`--permission-mode`、`--resume-session-at`、`--resume-drops-turn`、`--setting-sources`、`--plugin-dir`、
`--max-thinking-tokens`、`--thinking-display`、`--effort`、`--json-schema` も同様です。値を持たない
フラグ（`--continue`、`--fork-session`、`--include-partial-messages`、`--include-hook-events`、
`--strict-mcp-config`、`--session-mirror`、`--verbose`）は変わりません。

次のものは 2 つの引数のままです：

| フラグ | 出力 | 理由 |
|---|---|---|
| `--output-format`、`--input-format` | `--output-format`、`stream-json` / `--input-format`、`stream-json` | SDK が常に送る固定の値です。 |
| `--settings`（`settings` オプション、または `sandbox` とマージした設定） | `--settings`、`<value>` | Claude Code 2.0.69 以前は `--settings=<value>` を無視します。`-` で始まる値はファイルパスでしかありえないため、`./<value>` として送られます：同じファイルで、もはやオプションとして読まれることはありません。 |
| `mcpServers(Map)` からの `--mcp-config` | `--mcp-config`、`<json>` | TypeScript SDK が送るのと同じ形です。JSON は `{` で始まるため、CLI がそれをオプションとして読むことはありません。 |
| `mcpServers(Path)` または `mcpServersJson(String)` からの `--mcp-config` | `--mcp-config`、`<value>` | マップ形式と同様ですが、`-` で始まる値（パスだけがそうなりえます）はつなげられます：`--mcp-config=<value>`。 |
| `extraArgs` のエントリ | `--<key>`、`<value>` | `extraArgs` は CLI が値なしで宣言したフラグを指すことがあり、CLI はそれらに対する `--flag=value` を拒否します。`-` で始まる値はつなげられます。[`extraArgs` の値の束縛](#extraargs-の値の束縛0121)を参照してください。 |

**null の値は例外を投げます。** フラグに null として届いた値は、何かを起動する前に、そのフラグ名を示す
`CLIConnectionException` で `connect()` を失敗させます：

```
The value for --system-prompt is null. Set it to a string or path, or remove the option.
```

これは、`prompt` が null の `SystemPromptCustom`（`--system-prompt`）、`path` が null の `SystemPromptFile`
（`--system-prompt-file`）、`path` が null のローカル `SdkPluginConfig`（`--plugin-dir`）に適用されます。
未設定のオプションがこのチェックに達することはありません：フラグを送らないか、`systemPrompt` の場合は空の
値（`--system-prompt=`）を送ります。

**`cliPath` のラッパー。** すべてのコマンドラインの形が変わります。`cliPath` に置いたラッパースクリプトが、
引数をログに出したり、フィルタしたり、書き換えたりするために `--flag value` のペアを自前で解析している場合は、
`--flag=value` も受け付ける必要があります。引数をそのまま渡すラッパー（`exec claude "$@"`）は変更不要です。

[Windows のバッチ CLI のオプトイン](#windowsバッチ-cli-のオプトイン0122)を使う場合も、問題のある値がフラグに
つなげられているとき、引数の検査は引き続きそのフラグ名を示します（`the value of --resume`）。

### 行の区切りとバックプレッシャー（0.2.6）

**stderr**：stderr は Python SDK の `_handle_stderr` と同じ方法で行に分割されます：`\n` でのみ分割する
ため、単独の `\r`（進捗表示の行）は行の中に残ります。末尾の空白は取り除かれ、空行はスキップされます。
`maxBufferSize` より長い行は、際限なくバッファリングされる代わりに分割して渡されます。改行のない最後の
行や、ストリームが失敗する前に読み取られた行の一部も、それでも届けられます。

**stdout**：stdout は NDJSON で、`\n` でのみ分割されます。完全な行ごとに：

| 行 | 結果 |
|---|---|
| 空行 | スキップ |
| `{` で始まらない（例：`[SandboxDebug] …`） | スキップし、`FINE` で記録 |
| 1 つの JSON オブジェクト | 届けられる |
| `{` で始まるがパースできない、またはオブジェクトの後に内容がある（`{"a":1} junk`） | `CLIJSONDecodeException` |
| `maxBufferSize` より長い | `CLIJSONDecodeException` |

完全な行が後続のデータで補完されることはないので、壊れた行はバッファリングを続ける対象ではなくエラーです：
Python SDK と同様、例外はメッセージストリームを終了させ、消費者のイテレータがそれを再送出します。0.2.6 より
前は、不正な行が 1 つあると、それ以降のすべてのメッセージが黙って飲み込まれていました。ストリームの終端で
切れた最後の行は、パースできれば届けられ、できなければ破棄されます。stdout が正常に終わったとき、CLI の
非ゼロの終了コードは `ProcessException` として報告されます。

**バックプレッシャー**：リーダーはメッセージを破棄する代わりにキューに空きができるのを待つため、遅い消費者は
出力を失う代わりに CLI を遅くします。1 つ上の層、`QueryHandler` のメッセージキューでも同じです
（[アーキテクチャ → QueryHandler](./architecture.md#queryhandler) を参照）。そのキューの `maxMsgQSize` は
ソフトリミットです：送信側の制御リクエストが応答を待っている間、`QueryHandler` は上限を超えて読み続ける
ため、キューに溜まったメッセージの後ろにある `control_response` も届くことができます。遅い `SessionStore` が
メッセージを保留している間は、この読み進めは上限の 4 倍のハードな上限で止まります。

### Windows：バッチスクリプト CLI の拒否（0.1.21）

Windows には shebang の仕組みがありません。CLI パスが `.bat` や `.cmd` ファイルを指している場合、
OS は生成を `cmd.exe /c` の呼び出しに書き換えて実行し、**cmd.exe は実行時にコマンドライン全体を
再解析します**。引数のクォートは cmd.exe の規則ではなく MSVCRT の argv 規則に従い、空白の周りにしか
クォートを付けません。そのため引数値の中にある cmd.exe のメタ文字（`--resume` のセッションタイトル、
`--mcp-config` の JSON、システムプロンプト）はエスケープされないまま cmd.exe に届き、CLI が起動する
前に注入されたコマンドを実行し得ます。

0.1.19 の `--flag=value` 形式はこの経路では役に立ちません。cmd.exe が文字列を再解析してしまえば、
守るべき argv の境界はもう残っていないからです。cmd.exe に対する確実なエスケープは存在しない
（`%VAR%` はダブルクォートの中でも展開されます）ため、**拒否することが唯一の堅牢な対処**です ——
Node.js がこの脆弱性クラス（CVE-2024-27980、「BatBadBut」）に対して出したのと同じ対処です。

`connect()` は、そのパスで何かを生成する前に解決済みパスを検証するので、この検査は実行ファイルへの
すべての経路をカバーします：PATH による発見と、明示的な `ClaudeAgentOptions.cliPath(...)` です。

```java
// On Windows, with cliPath pointing at npm's shim:
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .cliPath(Path.of("C:\\Users\\me\\AppData\\Roaming\\npm\\claude.cmd"))
    .build();

// throws CLIConnectionException: "Refusing to execute batch script ..."
try (var client = ClaudeSDK.createClient(options)) {
    client.connect("hello");
}
```

**対処**（いずれも cmd.exe を完全に避けます）：`irm https://claude.ai/install.ps1 | iex` で
Claude Code をネイティブにインストールするか、`cliPath` を `claude.exe` に向けてください。npm で
インストールした `claude.cmd` からの移行が本当に困難な場合は、下の[明示的なオプトイン](#windowsバッチ-cli-のオプトイン0122)を参照してください。

拡張子の照合は Win32 と同じ正規化を行い、最後の 1 つだけでなく**すべての**パス構成要素を分類します：

| 書き方 | 拒否 | 理由 |
|---|---|---|
| `C:\npm\claude.cmd` | はい | 素直なケース |
| `C:\npm\claude.CMD` | はい | 拡張子の照合は大文字小文字を区別しません |
| `C:\npm\claude.cmd ` / `claude.cmd.` | はい | Windows はパス解決時に末尾のドットと空白を落とします |
| `C:\npm\claude.cmd:stream` | はい | NTFS のストリーム指定でも基底ファイルは開かれます |
| `C:\npm\claude:evil.cmd` | はい | Win32 は構成要素全体（ストリーム指定を含む）に対する「最後のドット」走査で拡張子を見つけます |
| `C:claude.cmd` | はい | ドライブ接頭辞は同じ構成要素に含まれます |
| `.cmd` | はい | `PathFindExtension` は裸の `.cmd` を拡張子とみなします |
| `C:\claude.cmd\..\claude.exe` | はい | どの構成要素も対象です —— `.`/`..` の正規化ではごまかせません |
| `C:\bin\claude.exe` | いいえ | ネイティブの実行ファイル |
| Linux/macOS 上の `/opt/claude.cmd` | いいえ | POSIX に cmd.exe の経由はなく、`.cmd` は普通のファイル名です |

この検査は `java.nio.file.Path` ではなく、あえて素朴な文字列ロジックです。パスの解析は POSIX と
Windows で異なり、両方で同一に振る舞うのは文字列ロジックだけだからです。すべての構成要素を分類する
ことで正規化トリックのクラス全体をまとめて塞げますし、正当な用途を何も損ないません —— バッチ
ファイルのような名前のディレクトリの下に本物の `claude.exe` が置かれることはありません。

### Windows：CLI の探索順序（0.1.21）

Windows では、探索はネイティブの `claude.exe` だけを見つけます（0.2.5 以降）。拡張子なしの `claude` は
OS が直接実行できない git-bash / WSL のラッパースクリプトであり、npm の `claude.cmd` シムは `connect()`
によって拒否されるからです：

1. 各**絶対パスの** `PATH` エントリを順に調べて `claude.exe` を探します。相対パスのエントリ（`""`、`.`、
   `tools`）はスキップされます。それらは作業ディレクトリを基準に解決され、作業ディレクトリは別のローカル
   ユーザーが制御している可能性があるため、探査するとバイナリ植え込みのリスクになるからです。探査するのは
   正確な名前だけで、`PATHEXT` による解決は行いません。そのため、先の方のディレクトリにあるシムやラッパーが、
   後ろのディレクトリにある `claude.exe` を覆い隠すことはありません。
2. そうでなければ `~/.local/bin/claude.exe` にフォールバックします。POSIX 風の場所は Windows では
   あえて探査**しません**。ルート付きでドライブなしの `/usr/local/bin/claude` は現在のドライブに対して
   解決されるため、これも別のバイナリ植え込みの探査点になりますし、拡張子なしのものに一致しても実行
   できません。
3. そうでなければ、**[`allowUnsafeWindowsBatchCli(true)`](#windowsバッチ-cli-のオプトイン0122) を指定した
   場合に限り**、絶対パスの `PATH` エントリから `claude.cmd`、次に `claude.bat` を返します。これにより、
   そのリスクを受け入れた呼び出し側は自動探索を使い続けられます。Python SDK にはこのようなオプトインはなく、
   シムを返すことはありません。
4. そうでなければ、ネイティブのインストーラを案内する Windows 専用のメッセージとともに
   `CLINotFoundException` を投げます。`npm install -g @anthropic-ai/claude-code` は勧めません。
   それこそが、この SDK が拒否するシムを作り出すからであり、メッセージにもそう書かれます。

0.2.5 より前は、探索は相対パスの `PATH` エントリも検索し、オプトインなしでも最後の手段として
`claude.cmd` シムやラッパースクリプトを返していたため、`connect()` はバッチスクリプトの拒否か生成エラーで
失敗していました。そのようなマシンでは、現在はトランスポートの構築時に `CLINotFoundException` になります。
`cliPath(...)` で渡したパスはそのまま使われ、引き続き上記の拒否の対象になります。

POSIX の探索は変わりません：`PATH`、次に `~/.npm-global/bin`、`/usr/local/bin`、`~/.local/bin`、
`~/node_modules/.bin`、`~/.yarn/bin`、`~/.claude/local`。

### Windows：cmd.exe メタ文字の拒否（0.1.21）

多層防御です。バッチ生成が拒否されている以上これらの文字はすでに無害ですが、`resume` と `sessionId`
はアプリケーションが外部入力から値を取ることの最も多い箇所なので、それでも拒否します —— 将来 SDK と
CLI の間に cmd.exe の経由が再導入されたとしても、無害なままに保つためです。

Windows では、`resume` や `sessionId` に `&`、`|`、`<`、`>`、`^`、`%`、`!`、`"`、CR、LF が含まれて
いると、`buildCommand()` が `IllegalArgumentException` を投げます：

```java
// On Windows: IllegalArgumentException
ClaudeAgentOptions.builder().resume("R&D notes").build();

// Accepted — no format is imposed beyond the metacharacter check;
// resume values may be arbitrary session titles, not only UUIDs
ClaudeAgentOptions.builder().resume("Refactor the parser (part 2)").build();
```

**POSIX の挙動は変わりません** —— 守るべき cmd.exe がないので、`resume("R&D notes")` はそのまま
渡されます。

### `extraArgs` の値の束縛（0.1.21）

`buildCommand()` は、値が `-` で始まる `extraArgs` エントリを 2 つではなく単一の `--flag=value`
トークンとして出します。これは `resume`/`sessionId` の変更が塞いだのと同じ注入クラスを、残っていた
2 トークンの呼び出し箇所に適用したものです。2 トークン形式では、CLI がそのオプションを値が省略可能な
ものとして宣言している場合、ダッシュで始まる値はフラグに束縛されず、別のフラグとして解釈されます。

| `extraArgs` エントリ | 出力される argv |
|---|---|
| `Map.of("some-flag", "value")` | `--some-flag`、`value` |
| `Map.of("some-flag", "--evil")` | `--some-flag=--evil` |
| `Map.of("verbose-thing", "")` | `--verbose-thing`（裸の真偽フラグ） |
| `verbose-thing` → `null`（`HashMap` / `LinkedHashMap` 内） | `--verbose-thing`（裸の真偽フラグ、0.2.6 以降） |

エントリはマップの反復順で出力されます（0.2.6 以降）。フラグの順序が重要な場合は `LinkedHashMap` を
渡してください。

0.2.9 で SDK 自身のオプションが `--flag=value` に移行した際も（[`--flag=value` 形式のオプション値](#--flagvalue-形式のオプション値029)を
参照）、`extraArgs` の通常の値は 2 つの引数の形式のままです：追加の引数は CLI が値なしで宣言したフラグで
ある可能性があり、CLI はそれらに対する `--flag=value` を拒否するためです。

`sandbox` が設定されている場合、`"settings"` エントリがそれ自体フラグとして送られることはありません
（0.2.9 以降）。Claude Code は最後の `--settings` フラグしか読まないため、以前は 2 つ目のフラグがマージ済みの
設定とサンドボックスの値を置き換えていました。代わりに、`settings` オプションが null の場合はエントリの値が
その代わりに使われてサンドボックスとマージされ、空白の値は設定なしとみなされます。`settings` も設定されて
いる場合、エントリは破棄されます。[設定オプション → sandbox()](./feature-configuration-options.md#sandbox) を
参照してください。

### Windows：バッチ CLI のオプトイン（0.1.22）

npm でインストールした `claude.cmd` から移行できない配備 —— たとえば集中管理されたソフトウェア配布
—— のために、上記の拒否を明示的に免除できます：

```java
ClaudeAgentOptions options = ClaudeAgentOptions.builder()
    .cliPath(Path.of("C:\\Users\\Administrator\\AppData\\Roaming\\npm\\claude.cmd"))
    .allowUnsafeWindowsBatchCli(true)
    .build();
```

既定は `false` で、設定しない呼び出し側にとって拒否の挙動は何も変わりません。

#### なぜこれが単なるバイパスではないのか

もっとも素朴な実装 —— フラグが立っていたら検査を飛ばす —— は、cmd.exe の再解析の穴をそっくりそのまま
返してしまいます。肝心な部分は JDK 自身にあります：

```java
// OpenJDK, src/java.base/windows/classes/java/lang/ProcessImpl.java
final String value = System.getProperty("jdk.lang.Process.allowAmbiguousCommands", "true");
final boolean allowAmbiguousCommands = !"false".equalsIgnoreCase(value);
if (allowAmbiguousCommands) {
    cmdstr = createCommandLine(VERIFICATION_LEGACY, executablePath, cmd);  // escape set: ""
```

このプロパティの既定値は `"true"` で、エスケープ集合が**空**のレガシーモードが選ばれます —— 空白
以外は何もクォートされず、埋め込まれたクォートも受け入れられます。**素の JVM では、Java はこの脆弱性
クラスに、当時の Node.js とまったく同じだけさらされています**。この拒否は、別の生態系から借りてきた
推論にすぎないわけではありません。

このプロパティを `false` にすると、`.exe` でないターゲットでは代わりに `VERIFICATION_CMD_BAT` が
選ばれます。そのエスケープ集合は `"<>&|^` で、これらや空白を含む引数はクォートされ、埋め込まれた
クォートを持つ引数はその場で例外になります。

そこでこのオプトインはそのモードを要求し、JDK が省いている部分を補います：

1. **`-Djdk.lang.Process.allowAmbiguousCommands=false` は必須です。** プロパティが `false` 以外の
   場合、`connect()` は `CLIConnectionException` を投げます —— 真偽の判定を独自に定義するのではなく、
   JDK 自身の `!"false".equalsIgnoreCase(value)` という読み方に合わせています。メッセージには追加
   すべきフラグが示されます。
2. **すべての CLI 引数を走査**し、`& | < > ^ % ! "` と CR/LF を探して、問題のオプションを名指しする
   `IllegalArgumentException` を投げます。`%` と `!` は JDK のエスケープ集合に含まれておらず、
   クォートしても `%VAR%` の展開は*止まりません* —— クォートされていない `%FOO%` が `x&calc` に展開
   されれば再解析されます。これが引数側のベクタを塞ぎます。argv[0] の実行ファイルパスは走査しません。
   呼び出し側が与えた引数データではなく、すでに分類済みだからです。
3. **トランスポートごとに 1 度 `WARNING` を記録**し、パスと受け入れたリスクを明示します。

結果として、検査がまったくない場合よりも*狭い*攻撃面になります。

```java
// JVM started without the flag:
// CLIConnectionException: allowUnsafeWindowsBatchCli(true) was set for '...claude.cmd',
//   but jdk.lang.Process.allowAmbiguousCommands is unset (defaults to true). ...

// With the flag, but a hostile argument value:
ClaudeAgentOptions.builder()
    .cliPath(Path.of("C:\\...\\claude.cmd"))
    .allowUnsafeWindowsBatchCli(true)
    .resume("%USERPROFILE%")
    .build();
// IllegalArgumentException: Refusing to pass the value of --resume to a Windows
//   batch CLI: it contains cmd.exe metacharacters [%], which cmd.exe re-parses.
```

#### 残存リスク

cmd.exe は `%VAR%` を**環境**から展開します。argv の走査は引数側のベクタを塞ぎますが、攻撃者が JVM
から CLI へ渡される環境を制御できる場合には無力です。このオプトインは、CLI のパスとすべての引数値が
管理者の管理下にある場面でのみ使い、行き先ではなく移行の橋渡しとして扱ってください。

POSIX は全体を通して影響を受けません —— cmd.exe の経由がないため `.cmd` ファイルは普通のファイル名で
あり、拒否もオプトインの条件も当てはまりません。

[`examples/WindowsBatchCliExample.java`](../../examples/src/main/java/examples/WindowsBatchCliExample.java)
を参照してください。

### Skill 名による `--allowedTools` への注入（0.1.22）

上の強化は *argv* の境界に関するものでした —— オプションごとに 1 引数、シェルは介在しません。
これは違います。**単一の引数の値の内側**での注入です。

`applySkillsDefaults()` は各 `ClaudeAgentOptions.skills(List)` エントリを `Skill(<name>)` に整形し、
その結果を 1 本の `--allowedTools` 文字列に連結します。CLI はその文字列を、括弧の外にあるカンマと
スペースで権限ルールへ分割し直しますが、**そのトークナイザはエスケープシーケンスを一切解釈しません**
—— エスケープはルール単位の文法にしか存在せず、分割の後に適用されるからです。したがって区切り文字を
含む名前を確実に通すことはできず、どうトークン化されるかは周囲に何があるか次第です。

```java
// Before 0.1.22:  --allowedTools "Skill(x),Bash(*)"
//                                          ^^^^^^^ an extra rule, never requested
ClaudeAgentOptions.builder().skills(List.of("x),Bash(*")).build();
```

いまは整形の前に `validateSkillName()` がすべてのエントリに対して走るため、拒否は `buildCommand()`
から —— `connect()` の時点、サブプロセスが生成される前に —— 現れます。括弧、カンマ、制御文字
（C0、DEL、C1）、バイトオーダーマーク、空の名前、リテラルの `*`、ワイルドカードの接尾辞を拒否します。
さらに、死んだルールが黙って何も許可しない事態を避けるため、前後の空白、先頭の `/`、連続する
バックスラッシュ、末尾の対にならないバックスラッシュ、単独のサロゲートも拒否します。通常の名前
—— プラグイン修飾、内部の空白、単一のバックスラッシュ、非 ASCII —— は以前とまったく同じ argv を
生成します。

`rejectNonListSkills()` は値の形そのものを守ります。ビルダーの `skills(List)` / `skillsAll()` の
組み合わせによって、裸の文字列や非リストの反復可能オブジェクトはすでに到達し得ません —— Java の型
システムが、Python SDK が実行時に強制していることをここで担っています —— が、生型やリフレクション
経由の呼び出し側が、skill フィルタをまったく設定しないまま黙って進むのではなく、確実に失敗するよう
この検査は残されています。

拒否の完全な表、受理される名前の一覧、そして Python SDK との 2 つの意図的な差異（単独サロゲートか
任意のサロゲートか、ノーブレークスペースの除去）については、
[Skills → 名前の検証](./feature-skills.md#名前の検証0122)を参照してください。

## 独自のトランスポート

独自の通信手段のために `Transport` インターフェースを実装します：

```java
public class RemoteTransport implements Transport {
    private Socket socket;
    private BufferedWriter writer;
    private BufferedReader reader;
    
    @Override
    public void connect() throws CLIConnectionException {
        try {
            socket = new Socket("remote-host", 8080);
            writer = new BufferedWriter(
                new OutputStreamWriter(socket.getOutputStream())
            );
            reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream())
            );
        } catch (IOException e) {
            throw new CLIConnectionException("Connection failed", e);
        }
    }
    
    @Override
    public void write(String data) throws CLIConnectionException {
        try {
            writer.write(data);
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            throw new CLIConnectionException("Write failed", e);
        }
    }
    
    @Override
    public Iterator<Map<String, Object>> readMessages() {
        return new Iterator<>() {
            private final ObjectMapper mapper = new ObjectMapper();
            
            @Override
            public boolean hasNext() {
                return true;  // Or check connection
            }
            
            @Override
            public Map<String, Object> next() {
                try {
                    String line = reader.readLine();
                    if (line == null) {
                        throw new NoSuchElementException();
                    }
                    return mapper.readValue(line, Map.class);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        };
    }
    
    @Override
    public void endInput() {
        try {
            writer.close();
        } catch (IOException e) {
            // Log error
        }
    }
    
    @Override
    public boolean isReady() {
        return socket != null && socket.isConnected();
    }
    
    @Override
    public void close() {
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException e) {
            // Log error
        }
    }
}
```

## 独自トランスポートの使用

独自トランスポートを使う場合、SDK はその `connect()` を呼び、プロンプトを `write()` で届け、フック、
エージェント、その他の `initialize` リクエストの設定（`systemPromptSnapshot` を含む）を制御プロトコル
経由で送ります。`SubprocessCLITransport` が CLI フラグや環境変数に変換するもの —— モデル、cwd、権限
モード、ツール、`env` など —— は**一切適用されず**、ストアを使うセッションのレジュームも行われません。
`verbatimPrompts` は引き続き適用されます。SDK は `write()` を呼ぶ前にプロンプトにスタンプを付けるから
です。

```java
// Create custom transport
Transport transport = new RemoteTransport();

// Use with ClaudeSDK.query
List<Message> messages = ClaudeSDK.query(
    prompt,
    options,
    transport  // Custom transport
);

// Or with streaming query
List<Message> messages = ClaudeSDK.query(
    messageStream,
    options,
    transport
);
```

## ベストプラクティス

1. **スレッド安全性**：write() をスレッドセーフにしてください
2. **リソース管理**：close() を適切に実装してください
3. **エラー処理**：エラーでは CLIConnectionException を投げてください
4. **ブロッキング読み取り**：readMessages() はデータが届くまでブロックすべきです
5. **JSON 形式**：メッセージは 1 行 1 つの JSON オブジェクトでなければなりません

## 関連項目
- [アーキテクチャ](./architecture.md#4-トランスポート層) —— トランスポート層の設計
- トランスポートのソースコード：`sdk/src/main/java/in/vidyalai/claude/sdk/transport/`
