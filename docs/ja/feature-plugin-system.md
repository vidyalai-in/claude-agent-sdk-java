# プラグインシステム

Claude Code プラグイン —— ディレクトリにまとめられたカスタムスラッシュコマンド、エージェント、スキル、
フック —— を SDK のセッションに読み込みます。

> **この翻訳について**：正式なドキュメントは英語版のみです。この翻訳は[英語の原文](../feature-plugin-system.md)より古い場合があります。内容が食い違う場合は英語版が正となります。コードブロックは英語の原文と完全に同一で、翻訳していません。

## 概要

プラグインとは、Claude Code CLI が起動時に読み込むディレクトリです。SDK 自身はプラグインのコードを
実行しません。各プラグインのディレクトリを `--plugin-dir` で CLI に渡し、プラグインが何を提供するかは
CLI が検出します。

## SdkPluginConfig

`SdkPluginConfig` は `ClaudeAgentOptions` の中に入れ子になったレコードです：

```java
public record SdkPluginConfig(String type, String path) {
    public static SdkPluginConfig local(String path);  // type = "local"
}
```

サポートされているのは `"local"` タイプだけです。トランスポートは `local` プラグインごとに CLI コマンドへ
`--plugin-dir=<path>` を追加します（0.2.9 以降は 1 つの引数。null のパスは `CLIConnectionException` を
投げます）。0.2.6 以降、それ以外の `type` を持つ設定があると、Python SDK が
`ValueError` を送出するのと同様に、`connect()` が `IllegalArgumentException`（`Unsupported plugin type: …`）を
投げます。以前は警告付きでスキップされていました。設定は `local(...)` で作成してください。

## プラグインの設定

```java
import in.vidyalai.claude.sdk.ClaudeAgentOptions;
import in.vidyalai.claude.sdk.ClaudeAgentOptions.SdkPluginConfig;

var options = ClaudeAgentOptions.builder()
    .plugins(List.of(
        SdkPluginConfig.local("/path/to/my-plugin"),
        SdkPluginConfig.local("/path/to/another-plugin")))
    .build();
```

プラグインはリストの順序で、プラグインごとに 1 つの `--plugin-dir` として渡されます。

## プラグインの構成

リポジトリのデモプラグインが、CLI が期待する最小限の構成を示しています：

```
examples/src/main/java/examples/plugins/demo-plugin/
├── .claude-plugin/
│   └── plugin.json       # Manifest: name, description, version, author
└── commands/
    └── greet.md          # A custom /greet slash command
```

`plugin.json`：

```json
{
  "name": "demo-plugin",
  "description": "A demo plugin showing how to extend Claude Code with custom commands",
  "version": "1.0.0",
  "author": {
    "name": "Claude Code Team"
  }
}
```

プラグインはエージェント、スキル、フックも提供できます。ディレクトリ構成の全体については Claude Code の
プラグインのドキュメントを参照してください。

## プラグインが読み込まれたことの確認

CLI は、読み込んだプラグインを `init` システムメッセージで報告します。`SystemMessage.initData()` を通じて
読み取ってください。読み込みに失敗したプラグインも一覧に含まれます：

```java
for (Message msg : ClaudeSDK.query("Hello!", options)) {
    if (msg instanceof SystemMessage system && system.initData() != null) {
        SystemInitData init = system.initData();
        for (SystemInitPlugin plugin : init.plugins()) {
            System.out.println(plugin.name() + " (" + plugin.path() + ")");
        }
        if (init.pluginErrors() != null) {
            for (SystemInitPluginError error : init.pluginErrors()) {
                System.out.println("Failed: " + error.plugin() + " - " + error.type() + ": " + error.message());
            }
        }
    }
}
```

`SystemInitPlugin.version()` はプラグインのマニフェストで宣言されたバージョンで、宣言がない場合は `null` です。
まったく読み込まれなかったプラグインディレクトリについては、`SystemInitPluginError.plugin()` が `inline[0]` の
ような位置を表すタグになることがあり、`path()` はそのエントリのパスを cwd に対して解決したものです。
[メッセージ型 → init メッセージ](./feature-message-types.md#init-メッセージsysteminitdata)を参照してください。

## 関連項目
- [設定オプション](./feature-configuration-options.md#plugins) —— plugins オプション
- [Plugins のサンプル](../../examples/src/main/java/examples/PluginsExample.java)
