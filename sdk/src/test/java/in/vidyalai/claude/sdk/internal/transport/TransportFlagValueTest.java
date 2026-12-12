package in.vidyalai.claude.sdk.internal.transport;

import static in.vidyalai.claude.sdk.internal.transport.CommandArgs.flagValue;
import static in.vidyalai.claude.sdk.internal.transport.CommandArgs.flagValues;
import static in.vidyalai.claude.sdk.internal.transport.CommandArgs.twoArgumentValue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import in.vidyalai.claude.sdk.ClaudeAgentOptions;
import in.vidyalai.claude.sdk.exceptions.CLIConnectionException;
import in.vidyalai.claude.sdk.types.config.SandboxSettings;
import in.vidyalai.claude.sdk.types.config.SdkBeta;
import in.vidyalai.claude.sdk.types.config.SettingSource;
import in.vidyalai.claude.sdk.types.config.SystemPromptCustom;
import in.vidyalai.claude.sdk.types.config.SystemPromptFile;
import in.vidyalai.claude.sdk.types.config.SystemPromptPreset;
import in.vidyalai.claude.sdk.types.config.TaskBudget;
import in.vidyalai.claude.sdk.types.config.ThinkingConfigEnabled;
import in.vidyalai.claude.sdk.types.config.ThinkingDisplay;
import in.vidyalai.claude.sdk.types.config.ToolsPreset;
import in.vidyalai.claude.sdk.types.mcp.McpHttpServerConfig;
import in.vidyalai.claude.sdk.types.mcp.McpServerConfig;
import in.vidyalai.claude.sdk.types.mcp.McpStdioServerConfig;
import in.vidyalai.claude.sdk.types.permission.PermissionMode;
import in.vidyalai.claude.sdk.types.session.InMemorySessionStore;

/**
 * How option values reach the CLI: as one {@code --flag=value} argument,
 * except {@code --settings}, {@code --mcp-config}, extraArgs values and the
 * fixed {@code stream-json} values. Ports the cases the Python SDK's
 * {@code tests/test_transport.py} gained in "pass option values to the CLI as
 * --flag=value" (#1501).
 */
@SuppressWarnings("null")
class TransportFlagValueTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<String> command(Consumer<ClaudeAgentOptions.Builder> configure) {
        ClaudeAgentOptions.Builder builder = ClaudeAgentOptions.builder().cliPath(Path.of("/usr/bin/claude"));
        configure.accept(builder);
        return command(builder.build());
    }

    private static List<String> command(ClaudeAgentOptions options) {
        SubprocessCLITransport transport = new SubprocessCLITransport(options);
        try {
            return transport.buildCommand();
        } finally {
            transport.close();
        }
    }

    // ---- updated basic cases ------------------------------------------------

    @Test
    void defaultSystemPromptIsAnEmptyAttachedValue() {
        assertThat(flagValue(command(b -> {
        }), "--system-prompt")).isEmpty();
    }

    @Test
    void systemPromptString() {
        assertThat(flagValue(command(b -> b.systemPrompt("Be helpful")), "--system-prompt")).isEqualTo("Be helpful");
    }

    @Test
    void systemPromptPresetSendsNoPrompt() {
        List<String> cmd = command(b -> b.systemPrompt(SystemPromptPreset.claudeCode()));
        assertThat(flagValues(cmd, "--system-prompt")).isEmpty();
        assertThat(flagValues(cmd, "--append-system-prompt")).isEmpty();
    }

    @Test
    void systemPromptPresetWithAppend() {
        List<String> cmd = command(b -> b.systemPrompt(new SystemPromptPreset("claude_code", "Be concise.")));
        assertThat(flagValues(cmd, "--system-prompt")).isEmpty();
        assertThat(flagValue(cmd, "--append-system-prompt")).isEqualTo("Be concise.");
    }

    @Test
    void systemPromptFile() {
        List<String> cmd = command(b -> b.systemPrompt(new SystemPromptFile("/path/to/prompt.md")));
        assertThat(flagValues(cmd, "--system-prompt")).isEmpty();
        assertThat(flagValues(cmd, "--append-system-prompt")).isEmpty();
        assertThat(flagValue(cmd, "--system-prompt-file")).isEqualTo("/path/to/prompt.md");
    }

    @Test
    void commonOptions() {
        List<String> cmd = command(b -> b.allowedTools(List.of("Read", "Write"))
                .disallowedTools(List.of("Bash"))
                .model("claude-sonnet-4-5")
                .permissionMode(PermissionMode.ACCEPT_EDITS)
                .maxTurns(5));

        assertThat(flagValue(cmd, "--allowedTools")).isEqualTo("Read,Write");
        assertThat(flagValue(cmd, "--disallowedTools")).isEqualTo("Bash");
        assertThat(flagValue(cmd, "--model")).isEqualTo("claude-sonnet-4-5");
        assertThat(flagValue(cmd, "--permission-mode")).isEqualTo("acceptEdits");
        assertThat(flagValue(cmd, "--max-turns")).isEqualTo("5");
    }

    @Test
    void dontAskPermissionMode() {
        assertThat(flagValue(command(b -> b.permissionMode(PermissionMode.DONT_ASK)), "--permission-mode"))
                .isEqualTo("dontAsk");
    }

    @Test
    void fallbackModel() {
        List<String> cmd = command(b -> b.model("opus").fallbackModel("sonnet"));
        assertThat(flagValue(cmd, "--model")).isEqualTo("opus");
        assertThat(flagValue(cmd, "--fallback-model")).isEqualTo("sonnet");
    }

    @Test
    void taskBudget() {
        assertThat(flagValue(command(b -> b.taskBudget(new TaskBudget(100000))), "--task-budget"))
                .isEqualTo("100000");
        assertThat(flagValues(command(b -> {
        }), "--task-budget")).isEmpty();
    }

    @Test
    void addDirsOneArgumentEach() {
        List<String> cmd = command(b -> b.addDirs(List.of(Path.of("/path/to/dir1"), Path.of("/path/to/dir2"))));
        assertThat(flagValues(cmd, "--add-dir")).containsExactly("/path/to/dir1", "/path/to/dir2");
    }

    @Test
    void settingsFileAndJsonAreTwoArguments() {
        assertThat(twoArgumentValue(command(b -> b.settings("/path/to/settings.json")), "--settings"))
                .isEqualTo("/path/to/settings.json");
        String json = "{\"permissions\": {\"allow\": [\"Bash(ls:*)\"]}}";
        assertThat(twoArgumentValue(command(b -> b.settings(json)), "--settings")).isEqualTo(json);
    }

    @Test
    void mcpConfigStringAndPathAreTwoArguments() {
        assertThat(twoArgumentValue(command(b -> b.mcpServersJson("/path/to/mcp-config.json")), "--mcp-config"))
                .isEqualTo("/path/to/mcp-config.json");
        Path path = Path.of("/path/to/mcp-config.json");
        assertThat(twoArgumentValue(command(b -> b.mcpServersPath(path)), "--mcp-config"))
                .isEqualTo(path.toString());
        String json = "{\"mcpServers\": {\"server\": {\"type\": \"stdio\", \"command\": \"echo\"}}}";
        assertThat(twoArgumentValue(command(b -> b.mcpServersJson(json)), "--mcp-config")).isEqualTo(json);
    }

    @Test
    void mcpServersMapWithEnvAndHeaders() throws Exception {
        // A map config goes out as two arguments, --mcp-config and then the
        // JSON, with env and headers values only inside the JSON, even when a
        // value begins with dashes.
        Map<String, McpServerConfig> servers = new LinkedHashMap<>();
        servers.put("stdio-server", new McpStdioServerConfig("/path/to/server", List.of(),
                Map.of("SERVER_MODE", "--verbose")));
        servers.put("http-server", new McpHttpServerConfig("https://example.com/mcp",
                Map.of("X-Server-Mode", "--verbose")));
        List<String> cmd = command(b -> b.mcpServers(servers));

        String value = twoArgumentValue(cmd, "--mcp-config");
        assertThat(value).startsWith("{");
        assertThat(MAPPER.readTree(value).path("mcpServers").path("stdio-server").path("env").path("SERVER_MODE")
                .asText()).isEqualTo("--verbose");
        assertThat(cmd.stream().filter(arg -> arg.contains("SERVER_MODE"))).containsExactly(value);
        assertThat(cmd.stream().filter(arg -> arg.contains("X-Server-Mode"))).containsExactly(value);
    }

    @Test
    void toolsListEmptyListAndPreset() {
        assertThat(flagValue(command(b -> b.tools(List.of("Read", "Edit", "Bash"))), "--tools"))
                .isEqualTo("Read,Edit,Bash");
        // An empty list gives "--tools=", which disables all tools
        assertThat(flagValue(command(b -> b.tools(List.of())), "--tools")).isEmpty();
        assertThat(flagValue(command(b -> b.tools(ToolsPreset.claudeCode())), "--tools")).isEqualTo("default");
        assertThat(flagValues(command(b -> {
        }), "--tools")).isEmpty();
    }

    // ---- TestDashLeadingOptionValues ----------------------------------------

    /** Values that begin with dashes and are spelled like real CLI flags. */
    private static final List<String> DASH_LEADING_VALUES = List.of("--help", "-p", "--version", "--model=other-model");

    private record ValueOption(String flag, java.util.function.BiConsumer<ClaudeAgentOptions.Builder, String> set) {
        @Override
        public String toString() {
            return flag;
        }
    }

    /**
     * Each option whose value Java takes as free text, with the flag that must
     * carry it. Options typed as enums here (betas, permissionMode,
     * settingSources, thinking display) cannot hold such a value.
     */
    private static final List<ValueOption> VALUE_OPTIONS = List.of(
            new ValueOption("--system-prompt", (b, v) -> b.systemPrompt(v)),
            new ValueOption("--system-prompt", (b, v) -> b.systemPrompt(new SystemPromptCustom(v))),
            new ValueOption("--append-system-prompt",
                    (b, v) -> b.systemPrompt(new SystemPromptPreset("claude_code", v))),
            new ValueOption("--system-prompt-file", (b, v) -> b.systemPrompt(new SystemPromptFile(v))),
            new ValueOption("--tools", (b, v) -> b.tools(List.of(v))),
            new ValueOption("--allowedTools", (b, v) -> b.allowedTools(List.of(v))),
            new ValueOption("--disallowedTools", (b, v) -> b.disallowedTools(List.of(v))),
            new ValueOption("--model", (b, v) -> b.model(v)),
            new ValueOption("--fallback-model", (b, v) -> b.fallbackModel(v)),
            new ValueOption("--permission-prompt-tool", (b, v) -> b.permissionPromptToolName(v)),
            new ValueOption("--add-dir", (b, v) -> b.addDirs(List.of(Path.of(v)))),
            new ValueOption("--mcp-config", (b, v) -> b.mcpServersJson(v)),
            new ValueOption("--plugin-dir", (b, v) -> b.plugins(List.of(ClaudeAgentOptions.SdkPluginConfig.local(v)))),
            new ValueOption("--effort", (b, v) -> b.effort(v)),
            new ValueOption("--resume", (b, v) -> b.resume(v)),
            new ValueOption("--session-id", (b, v) -> b.sessionId(v)),
            new ValueOption("--resume-session-at", (b, v) -> b.resume("abc").resumeSessionAt(v)),
            new ValueOption("--resume-drops-turn", (b, v) -> b.resume("abc").resumeDropsTurn(v)),
            new ValueOption("--future-flag", (b, v) -> b.extraArgs(Map.of("future-flag", v))));

    static Stream<Arguments> dashLeadingCases() {
        List<Arguments> cases = new ArrayList<>();
        for (ValueOption option : VALUE_OPTIONS) {
            for (String value : DASH_LEADING_VALUES) {
                cases.add(Arguments.of(option, value));
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("dashLeadingCases")
    void dashLeadingValueIsAttachedToItsFlag(ValueOption option, String value) {
        List<String> cmd = command(b -> option.set().accept(b, value));
        assertThat(flagValue(cmd, option.flag())).isEqualTo(value);
        assertThat(cmd).doesNotContain(value);
    }

    @Test
    void everyValueIsAttachedWhenAllOptionsAreSet() {
        // With every string-valued option set to a value that begins with
        // dashes, every argument after the executable begins with "--" except
        // the two fixed stream-json format values and the --settings path,
        // which gets a "./" prefix.
        String value = "--help";
        Map<String, String> extraArgs = new LinkedHashMap<>();
        extraArgs.put("future-flag", value);
        extraArgs.put("bool-flag", null);
        List<String> cmd = command(b -> b.systemPrompt(value)
                .tools(List.of(value))
                .allowedTools(List.of(value))
                .disallowedTools(List.of(value))
                .maxTurns(3)
                .maxBudgetUsd(1.5)
                .taskBudget(new TaskBudget(1000))
                .model(value)
                .fallbackModel(value)
                .betas(List.of(SdkBeta.CONTEXT_1M))
                .permissionPromptToolName(value)
                .permissionMode(PermissionMode.DEFAULT)
                .resume(value)
                .sessionId(value)
                .settings(value)
                .addDirs(List.of(Path.of(value), Path.of(value)))
                .mcpServersJson(value)
                .resumeSessionAt(value)
                .resumeDropsTurn(value)
                .settingSources(List.of(SettingSource.USER))
                .plugins(List.of(ClaudeAgentOptions.SdkPluginConfig.local(value)))
                .extraArgs(extraArgs)
                .thinking(new ThinkingConfigEnabled(2000, ThinkingDisplay.SUMMARIZED))
                .effort(value)
                .outputFormat(Map.of("type", "json_schema", "schema", Map.of("type", "object"))));

        List<String> args = cmd.subList(1, cmd.size());
        assertThat(args).doesNotContain(value);
        assertThat(args.stream().filter(a -> !a.startsWith("--")))
                .containsExactly("stream-json", "./" + value, "stream-json");
        assertThat(args.get(args.indexOf("--output-format") + 1)).isEqualTo("stream-json");
        assertThat(args.get(args.indexOf("--input-format") + 1)).isEqualTo("stream-json");
        assertThat(twoArgumentValue(args, "--settings")).isEqualTo("./" + value);
        // Every value-taking option above was actually passed.
        assertThat(args.stream().filter(a -> a.contains("=")).map(a -> a.split("=", 2)[0]))
                .containsExactlyInAnyOrder(
                        "--system-prompt",
                        "--tools",
                        "--allowedTools",
                        "--disallowedTools",
                        "--max-turns",
                        "--max-budget-usd",
                        "--task-budget",
                        "--model",
                        "--fallback-model",
                        "--betas",
                        "--permission-prompt-tool",
                        "--permission-mode",
                        "--resume",
                        "--session-id",
                        "--add-dir",
                        "--add-dir",
                        "--mcp-config",
                        "--resume-session-at",
                        "--resume-drops-turn",
                        "--setting-sources",
                        "--plugin-dir",
                        "--future-flag",
                        "--max-thinking-tokens",
                        "--thinking-display",
                        "--effort",
                        "--json-schema");
    }

    // ---- TestValueTypes -----------------------------------------------------

    @Nested
    class ValueTypes {

        @Test
        void pathValuesGiveTheirText() {
            List<String> cmd = command(b -> b.addDirs(List.of(Path.of("some/dir")))
                    .plugins(List.of(ClaudeAgentOptions.SdkPluginConfig.local("some/plugin")))
                    .mcpServersPath(Path.of("some/mcp.json")));
            assertThat(flagValue(cmd, "--add-dir")).isEqualTo(Path.of("some/dir").toString());
            assertThat(flagValue(cmd, "--plugin-dir")).isEqualTo("some/plugin");
            assertThat(twoArgumentValue(cmd, "--mcp-config")).isEqualTo(Path.of("some/mcp.json").toString());
        }

        static Stream<Arguments> nullValues() {
            return Stream.of(
                    Arguments.of("--system-prompt", (Consumer<ClaudeAgentOptions.Builder>) b -> b
                            .systemPrompt(new SystemPromptCustom(null))),
                    Arguments.of("--system-prompt-file", (Consumer<ClaudeAgentOptions.Builder>) b -> b
                            .systemPrompt(new SystemPromptFile(null))),
                    Arguments.of("--plugin-dir", (Consumer<ClaudeAgentOptions.Builder>) b -> b
                            .plugins(List.of(ClaudeAgentOptions.SdkPluginConfig.local(null)))));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("nullValues")
        void nullAsAValueThrowsAndNamesTheFlag(String flag, Consumer<ClaudeAgentOptions.Builder> configure) {
            assertThatThrownBy(() -> command(configure))
                    .isInstanceOf(CLIConnectionException.class)
                    .hasMessageContaining(flag);
        }

        @Test
        void containerAsAValueThrowsAndNamesTheFlag() {
            // Java's option types cannot hold a container where a string goes;
            // the helper still refuses one, as the Python SDK's does.
            assertThatThrownBy(() -> SubprocessCLITransport.flagWithValue("--model", List.of("some-model")))
                    .isInstanceOf(CLIConnectionException.class)
                    .hasMessageContaining("--model");
            assertThatThrownBy(() -> SubprocessCLITransport.flagWithValue("--settings", Map.of("permissions", "x")))
                    .isInstanceOf(CLIConnectionException.class)
                    .hasMessageContaining("--settings");
        }

        @Test
        void flagAndValueSendsAContainerAsItsText() {
            assertThat(SubprocessCLITransport.flagAndValue("--future-flag", List.of("a")))
                    .containsExactly("--future-flag", "[a]");
        }

        @Test
        void optionsLeftUnsetSendNoValue() {
            Map<String, String> extraArgs = new LinkedHashMap<>();
            extraArgs.put("bool-flag", null);
            List<String> cmd = command(b -> b.extraArgs(extraArgs));
            assertThat(String.join(" ", cmd)).doesNotContain("null");
            assertThat(cmd).contains("--bool-flag");
        }
    }

    // ---- TestSettingsArgumentForm -------------------------------------------

    @Nested
    class SettingsArgumentForm {

        // --settings is always two arguments. Claude Code 2.0.69 and earlier
        // read --settings before parsing options, and only as
        // "--settings <value>"; "--settings=<value>" would be ignored there. A
        // value that begins with "-" can only be a file path, and gets a "./"
        // prefix so that it cannot be read as an option of its own.

        @ParameterizedTest
        @ValueSource(strings = {
                "{\"permissions\": {\"deny\": [\"Bash\"]}}",
                "/path/to/settings.json",
                "relative/settings.json",
        })
        void valueFollowsTheFlag(String settings) {
            assertThat(twoArgumentValue(command(b -> b.settings(settings)), "--settings")).isEqualTo(settings);
        }

        @Test
        void mergedSandboxSettingsFollowTheFlag() throws Exception {
            assertThat(MAPPER.readTree(twoArgumentValue(command(b -> b.sandbox(new SandboxSettings(true))),
                    "--settings")))
                    .isEqualTo(MAPPER.readTree("{\"sandbox\": {\"enabled\": true}}"));
        }

        @ParameterizedTest
        @ValueSource(strings = { "-settings.json", "--help", "-p", "--version", "--model=other-model" })
        void dashLeadingPathGetsADotSlashPrefix(String path) {
            List<String> cmd = command(b -> b.settings(path));
            assertThat(twoArgumentValue(cmd, "--settings")).isEqualTo("./" + path);
            assertThat(cmd).doesNotContain(path);
        }
    }

    @Test
    void ordinaryValuesAreAttachedExceptTwoArgumentOptions() throws Exception {
        // With ordinary values, the only arguments that stand on their own are
        // the two fixed stream-json format values and the values of
        // --settings, --mcp-config and extraArgs.
        String settings = "{\"permissions\": {\"deny\": [\"Bash\"]}}";
        Map<String, McpServerConfig> servers = Map.of("server", new McpStdioServerConfig("/path/to/server"));
        Map<String, String> extraArgs = new LinkedHashMap<>();
        extraArgs.put("future-flag", "plain");
        extraArgs.put("bool-flag", null);
        List<String> cmd = command(b -> b.systemPrompt("You are helpful.")
                .tools(List.of("Read", "Bash"))
                .allowedTools(List.of("Read"))
                .disallowedTools(List.of("Bash"))
                .maxTurns(3)
                .model("claude-sonnet-4-5")
                .fallbackModel("claude-haiku-4-5")
                .permissionMode(PermissionMode.DEFAULT)
                .settings(settings)
                .addDirs(List.of(Path.of("/tmp/a"), Path.of("/tmp/b")))
                .mcpServers(servers)
                .settingSources(List.of(SettingSource.USER, SettingSource.PROJECT))
                .extraArgs(extraArgs)
                .effort("high"));

        String mcpConfig = twoArgumentValue(cmd, "--mcp-config");
        assertThat(MAPPER.readTree(mcpConfig))
                .isEqualTo(MAPPER.readTree("{\"mcpServers\": {\"server\": {\"type\": \"stdio\", "
                        + "\"command\": \"/path/to/server\"}}}"));
        assertThat(cmd.subList(1, cmd.size()).stream().filter(a -> !a.startsWith("--")))
                .containsExactly("stream-json", settings, mcpConfig, "plain", "stream-json");
        assertThat(cmd.get(cmd.indexOf("--settings") + 1)).isEqualTo(settings);
        assertThat(cmd.get(cmd.indexOf("--future-flag") + 1)).isEqualTo("plain");
        assertThat(flagValue(cmd, "--model")).isEqualTo("claude-sonnet-4-5");
        assertThat(flagValues(cmd, "--add-dir")).containsExactly("/tmp/a", "/tmp/b");
        assertThat(flagValue(cmd, "--setting-sources")).isEqualTo("user,project");
    }

    // ---- extraArgs ----------------------------------------------------------

    @Test
    void awaitInitializeInExtraArgsIsABareFlag() {
        // The Python SDK adds --await-initialize itself only for its bundled
        // CLI. The Java SDK ships none, so a caller on Claude Code 2.1.261 or
        // newer passes it here.
        Map<String, String> extraArgs = new LinkedHashMap<>();
        extraArgs.put("await-initialize", null);
        List<String> cmd = command(b -> b.resume("abc").extraArgs(extraArgs));
        assertThat(cmd).containsOnlyOnce("--await-initialize");
        assertThat(cmd).noneMatch(arg -> arg.startsWith("--await-initialize="));
        int idx = cmd.indexOf("--await-initialize");
        assertThat(cmd.get(idx + 1)).startsWith("--");
    }

    @Test
    void awaitInitializeIsNeverAddedAutomatically() {
        assertThat(command(b -> b.resume("abc"))).noneMatch(arg -> arg.startsWith("--await-initialize"));
        assertThat(command(b -> b.continueConversation(true))).noneMatch(arg -> arg.startsWith("--await-initialize"));
    }

    // ---- continueConversation with a sessionStore (#1388) -------------------

    @Test
    void continueIsNotForwardedWithASessionStore() {
        // With a sessionStore, continueConversation is resolved against the
        // store before spawn (materialized into --resume). If it is still set
        // here, the store had nothing to continue, so the CLI must start fresh
        // instead of continuing a local transcript the store never saw.
        List<String> cmd = command(b -> b.sessionStore(new InMemorySessionStore()).continueConversation(true));
        assertThat(cmd).doesNotContain("--continue");
        assertThat(cmd).contains("--session-mirror");
    }

    @Test
    void continueIsForwardedWithoutASessionStore() {
        assertThat(command(b -> b.continueConversation(true))).contains("--continue");
    }

}
