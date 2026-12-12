package in.vidyalai.claude.sdk.internal.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import in.vidyalai.claude.sdk.ClaudeAgentOptions;
import in.vidyalai.claude.sdk.exceptions.CLIConnectionException;
import in.vidyalai.claude.sdk.types.config.SandboxAwsPair;
import in.vidyalai.claude.sdk.types.config.SandboxCredentialEnvVarEntry;
import in.vidyalai.claude.sdk.types.config.SandboxCredentialFileEntry;
import in.vidyalai.claude.sdk.types.config.SandboxCredentialMode;
import in.vidyalai.claude.sdk.types.config.SandboxCredentialsConfig;
import in.vidyalai.claude.sdk.types.config.SandboxFilesystemConfig;
import in.vidyalai.claude.sdk.types.config.SandboxIgnoreViolations;
import in.vidyalai.claude.sdk.types.config.SandboxNetworkConfig;
import in.vidyalai.claude.sdk.types.config.SandboxRipgrepConfig;
import in.vidyalai.claude.sdk.types.config.SandboxSettings;
import in.vidyalai.claude.sdk.types.config.SandboxTlsTerminateConfig;

/**
 * Combining the sandbox option with the settings option. Port of the Python
 * SDK's {@code tests/test_transport_sandbox.py}.
 */
@SuppressWarnings("null")
class TransportSandboxMergeTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path CLI = Path.of("/usr/bin/claude");

    private static List<String> command(Consumer<ClaudeAgentOptions.Builder> configure) {
        ClaudeAgentOptions.Builder builder = ClaudeAgentOptions.builder().cliPath(CLI);
        configure.accept(builder);
        SubprocessCLITransport transport = new SubprocessCLITransport(builder.build());
        try {
            return transport.buildCommand();
        } finally {
            transport.close();
        }
    }

    private static Map<String, Object> parse(String json) {
        try {
            return MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String json(@Nullable Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** Builds the command for these options and returns the parsed --settings value. */
    private static Map<String, Object> settingsArg(Consumer<ClaudeAgentOptions.Builder> configure) {
        List<String> cmd = command(configure);
        return parse(cmd.get(cmd.indexOf("--settings") + 1));
    }

    /** The sandbox block sent when both settings and sandbox are set. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> mergedSandbox(@Nullable Object inline, SandboxSettings option) {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("sandbox", inline);
        return (Map<String, Object>) settingsArg(b -> b.settings(json(settings)).sandbox(option)).get("sandbox");
    }

    /** Parses a JSON literal written with single quotes, for readable expectations. */
    private static Object js(String singleQuoted) {
        try {
            return MAPPER.readValue(singleQuoted.replace('\'', '"'), Object.class);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static SandboxNetworkConfig.Builder network() {
        return SandboxNetworkConfig.builder();
    }

    private static SandboxFilesystemConfig filesystem(@Nullable List<String> allowWrite,
            @Nullable List<String> denyWrite, @Nullable List<String> denyRead, @Nullable List<String> allowRead,
            @Nullable Boolean disabled) {
        return new SandboxFilesystemConfig(allowWrite, denyWrite, denyRead, allowRead, null, disabled);
    }

    private static SandboxCredentialFileEntry denyFile(String path) {
        return new SandboxCredentialFileEntry(path, SandboxCredentialMode.DENY);
    }

    @Nested
    class SandboxMerge {

        @Test
        void keysOnlyInSettingsAreKept() {
            Map<String, Object> result = mergedSandbox(
                    js("{'enabled': true, 'excludedCommands': ['docker'], 'network': {'allowLocalBinding': true},"
                            + " 'filesystem': {'allowWrite': ['/tmp/out']}}"),
                    SandboxSettings.builder().network(network().allowedDomains(List.of("example.com")).build())
                            .build());
            assertThat(result).isEqualTo(js("{'enabled': true, 'excludedCommands': ['docker'],"
                    + " 'network': {'allowLocalBinding': true, 'allowedDomains': ['example.com']},"
                    + " 'filesystem': {'allowWrite': ['/tmp/out']}}"));
        }

        @Test
        void allowUnsandboxedCommandsFalseFromSettingsIsKept() {
            Map<String, Object> result = mergedSandbox(
                    js("{'enabled': true, 'allowUnsandboxedCommands': false}"), new SandboxSettings(true));
            assertThat(result.get("allowUnsandboxedCommands")).isEqualTo(false);
        }

        @Test
        void otherSettingsAreKept() {
            Map<String, Object> parsed = settingsArg(b -> b
                    .settings(json(js("{'permissions': {'deny': ['Bash(rm:*)']}, 'sandbox': {'enabled': false}}")))
                    .sandbox(new SandboxSettings(true)));
            assertThat(parsed).isEqualTo(js("{'permissions': {'deny': ['Bash(rm:*)']}, 'sandbox': {'enabled': true}}"));
        }

        @Test
        void optionValueReplacesSettingsValue() {
            Map<String, Object> result = mergedSandbox(
                    js("{'enabled': false, 'excludedCommands': ['docker', 'git'],"
                            + " 'network': {'allowedDomains': ['a.example'], 'allowLocalBinding': true},"
                            + " 'filesystem': {'allowWrite': ['/a'], 'allowRead': ['/b']},"
                            + " 'ignoreViolations': {'*': ['/x']}}"),
                    SandboxSettings.builder()
                            .enabled(true)
                            .excludedCommands(List.of("git"))
                            .network(network().allowedDomains(List.of("b.example")).allowLocalBinding(false).build())
                            .filesystem(filesystem(List.of("/c"), null, null, List.of(), null))
                            .ignoreViolations(SandboxIgnoreViolations.of(Map.of("npm", List.of("/y"))))
                            .build());
            assertThat(result.get("enabled")).isEqualTo(true);
            assertThat(result.get("excludedCommands")).isEqualTo(List.of("git"));
            assertThat(result.get("network"))
                    .isEqualTo(js("{'allowedDomains': ['b.example'], 'allowLocalBinding': false}"));
            assertThat(result.get("filesystem")).isEqualTo(js("{'allowWrite': ['/c'], 'allowRead': []}"));
            assertThat(result.get("ignoreViolations")).isEqualTo(js("{'*': ['/x'], 'npm': ['/y']}"));
        }

        @Test
        void optionListForAnIgnoreViolationsCommandReplacesSettingsList() {
            Map<String, List<String>> patterns = new LinkedHashMap<>();
            patterns.put("npm", List.of("/y"));
            patterns.put("git", List.of("/z"));
            Map<String, Object> result = mergedSandbox(
                    js("{'ignoreViolations': {'*': ['/x'], 'npm': ['/old', '/y']}}"),
                    SandboxSettings.builder().ignoreViolations(SandboxIgnoreViolations.of(patterns)).build());
            assertThat(result.get("ignoreViolations")).isEqualTo(js("{'*': ['/x'], 'npm': ['/y'], 'git': ['/z']}"));
        }

        @Test
        void nullInOptionKeepsSettingsValue() {
            SandboxSettings option = SandboxSettings.builder()
                    .enabled(null)
                    .network(network().allowedDomains(null).allowLocalBinding(true).build())
                    .build();
            Map<String, Object> result = mergedSandbox(
                    js("{'enabled': true, 'network': {'allowedDomains': ['a.example']}}"), option);
            assertThat(result).isEqualTo(
                    js("{'enabled': true, 'network': {'allowedDomains': ['a.example'], 'allowLocalBinding': true}}"));
        }

        @SuppressWarnings("unchecked")
        @Test
        void nullWithoutASettingsValueIsLeftOut() {
            SandboxSettings option = SandboxSettings.builder()
                    .enabled(true)
                    .network(network().allowedDomains(null).allowLocalBinding(true).build())
                    .ripgrep(new SandboxRipgrepConfig("/usr/bin/rg", null))
                    .credentials(SandboxCredentialsConfig.ofFiles(List.of(new SandboxCredentialFileEntry(
                            "~/.netrc", SandboxCredentialMode.DENY, null, null, null, null, null, null))))
                    .excludedCommands(Arrays.asList("docker", null))
                    .build();
            assertThat(settingsArg(b -> b.sandbox(option)).get("sandbox")).isEqualTo(js(
                    "{'enabled': true, 'excludedCommands': ['docker'], 'network': {'allowLocalBinding': true},"
                            + " 'ripgrep': {'command': '/usr/bin/rg'},"
                            + " 'credentials': {'files': [{'path': '~/.netrc', 'mode': 'deny'}]}}"));
            Map<String, Object> result = mergedSandbox(
                    js("{'credentials': {'files': [{'path': '~/.a', 'mode': 'deny'}]}}"), option);
            assertThat(result.get("credentials")).isEqualTo(js(
                    "{'files': [{'path': '~/.a', 'mode': 'deny'}, {'path': '~/.netrc', 'mode': 'deny'}]}"));
        }

        @Test
        void restrictionListsAreCombined() {
            Map<String, Object> result = mergedSandbox(
                    js("{'filesystem': {'denyRead': ['~/.ssh', '~/.aws'], 'denyWrite': ['/etc']},"
                            + " 'network': {'deniedDomains': ['bad.example', 'old.example']},"
                            + " 'credentials': {'files': [{'path': '~/.netrc', 'mode': 'deny'}],"
                            + " 'envVars': [{'name': 'TOKEN', 'mode': 'deny'}]}}"),
                    SandboxSettings.builder()
                            .filesystem(filesystem(null, List.of("/usr"), List.of("~/.aws", "~/.gnupg"), null, null))
                            .network(network().deniedDomains(List.of("bad.example", "worse.example")).build())
                            .credentials(new SandboxCredentialsConfig(
                                    List.of(denyFile("~/.netrc")),
                                    List.of(new SandboxCredentialEnvVarEntry("KEY", SandboxCredentialMode.DENY)),
                                    null, null, null))
                            .build());
            assertThat(result.get("filesystem"))
                    .isEqualTo(js("{'denyRead': ['~/.ssh', '~/.aws', '~/.gnupg'], 'denyWrite': ['/etc', '/usr']}"));
            assertThat(result.get("network"))
                    .isEqualTo(js("{'deniedDomains': ['bad.example', 'old.example', 'worse.example']}"));
            assertThat(result.get("credentials")).isEqualTo(js(
                    "{'files': [{'path': '~/.netrc', 'mode': 'deny'}, {'path': '~/.netrc', 'mode': 'deny'}],"
                            + " 'envVars': [{'name': 'TOKEN', 'mode': 'deny'}, {'name': 'KEY', 'mode': 'deny'}]}"));
        }

        @SuppressWarnings("unchecked")
        @Test
        void awsPairsAreReplacedNotCombined() {
            Map<String, Object> result = mergedSandbox(
                    js("{'credentials': {'awsPairs': [{'accessKeyIdVar': 'A', 'secretAccessKeyVar': 'SA'}]}}"),
                    SandboxSettings.builder()
                            .credentials(new SandboxCredentialsConfig(null, null, null,
                                    List.of(new SandboxAwsPair("B", "SB")), null))
                            .build());
            assertThat(((Map<String, Object>) result.get("credentials")).get("awsPairs"))
                    .isEqualTo(js("[{'accessKeyIdVar': 'B', 'secretAccessKeyVar': 'SB'}]"));
        }

        @Test
        void restrictionListReplacesASettingsValueThatIsNotAList() {
            Map<String, Object> result = mergedSandbox(js("{'filesystem': {'denyRead': '~/.ssh'}}"),
                    SandboxSettings.builder().filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.aws")))
                            .build());
            assertThat(result.get("filesystem")).isEqualTo(js("{'denyRead': ['~/.aws']}"));
        }

        @SuppressWarnings("unchecked")
        @Test
        void ripgrepAndTlsTerminateAreReplacedWhole() {
            Map<String, Object> result = mergedSandbox(
                    js("{'ripgrep': {'command': '/opt/rg', 'args': ['--hidden']},"
                            + " 'network': {'tlsTerminate': {'caCertPath': '/a.pem', 'caKeyPath': '/a.key'}}}"),
                    SandboxSettings.builder()
                            .ripgrep(new SandboxRipgrepConfig("/usr/bin/rg"))
                            .network(network().tlsTerminate(new SandboxTlsTerminateConfig("/b.pem", null)).build())
                            .build());
            assertThat(result.get("ripgrep")).isEqualTo(js("{'command': '/usr/bin/rg'}"));
            assertThat(((Map<String, Object>) result.get("network")).get("tlsTerminate"))
                    .isEqualTo(js("{'caCertPath': '/b.pem'}"));
        }

        static Stream<Arguments> notAnObject() {
            return Stream.of(Arguments.of((Object) null), Arguments.of("on"), Arguments.of(List.of("enabled")),
                    Arguments.of(1));
        }

        @ParameterizedTest
        @MethodSource("notAnObject")
        void settingsSandboxThatIsNotAnObjectIsIgnored(@Nullable Object inline) {
            assertThat(mergedSandbox(inline, new SandboxSettings(true))).isEqualTo(js("{'enabled': true}"));
        }

        @Test
        void callerOptionIsNotChanged() {
            List<String> denyRead = new ArrayList<>(List.of("~/.aws"));
            List<String> allowedDomains = new ArrayList<>(List.of("example.com"));
            List<SandboxCredentialFileEntry> files = new ArrayList<>(List.of(denyFile("~/.netrc")));
            List<String> ripgrepArgs = new ArrayList<>(List.of("--hidden"));
            SandboxSettings option = SandboxSettings.builder()
                    .enabled(true)
                    .filesystem(SandboxFilesystemConfig.denyingRead(denyRead))
                    .network(network().allowedDomains(allowedDomains).build())
                    .credentials(SandboxCredentialsConfig.ofFiles(files))
                    .ripgrep(new SandboxRipgrepConfig("/usr/bin/rg", ripgrepArgs))
                    .build();
            SandboxSettings before = SandboxSettings.builder()
                    .enabled(true)
                    .filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.aws")))
                    .network(network().allowedDomains(List.of("example.com")).build())
                    .credentials(SandboxCredentialsConfig.ofFiles(List.of(denyFile("~/.netrc"))))
                    .ripgrep(new SandboxRipgrepConfig("/usr/bin/rg", List.of("--hidden")))
                    .build();
            String settings = json(js("{'sandbox': {'filesystem': {'denyRead': ['~/.ssh'], 'disabled': true},"
                    + " 'network': {'httpProxyPort': 8080},"
                    + " 'credentials': {'files': [{'path': '~/.a', 'mode': 'deny'}]}}}"));
            SubprocessCLITransport transport = new SubprocessCLITransport(ClaudeAgentOptions.builder()
                    .cliPath(CLI).settings(settings).sandbox(option).build());
            try {
                transport.buildCommand();
                transport.buildCommand();
            } finally {
                transport.close();
            }
            assertThat(option).isEqualTo(before);
        }

        @ParameterizedTest
        @ValueSource(strings = { "NONE", "{}", "{\"sandbox\": {}}" })
        void optionCopiedWholeIsNotChanged(String settings) {
            SandboxSettings option = SandboxSettings.builder()
                    .network(network().allowedDomains(List.of("example.com")).httpProxyPort(null)
                            .socksProxyPort(null).build())
                    .filesystem(filesystem(null, null, List.of("~/.ssh"), null, null))
                    .credentials(SandboxCredentialsConfig.ofFiles(List.of(denyFile("~/.netrc"))))
                    .build();
            SandboxSettings before = SandboxSettings.builder()
                    .network(network().allowedDomains(List.of("example.com")).build())
                    .filesystem(filesystem(null, null, List.of("~/.ssh"), null, null))
                    .credentials(SandboxCredentialsConfig.ofFiles(List.of(denyFile("~/.netrc"))))
                    .build();
            Map<String, Object> parsed = settingsArg(b -> {
                if (!"NONE".equals(settings)) {
                    b.settings(settings);
                }
                b.sandbox(option);
            });
            assertThat(option).isEqualTo(before);
            assertThat(parsed.get("sandbox")).isEqualTo(js("{'network': {'allowedDomains': ['example.com']},"
                    + " 'filesystem': {'denyRead': ['~/.ssh']},"
                    + " 'credentials': {'files': [{'path': '~/.netrc', 'mode': 'deny'}]}}"));
        }

        @Test
        void sandboxOnlyIsUnchanged() {
            assertThat(settingsArg(b -> b.sandbox(new SandboxSettings(true))))
                    .isEqualTo(js("{'sandbox': {'enabled': true}}"));
        }

        @Test
        void failIfUnavailableIsNotAdded() {
            assertThat(mergedSandbox(js("{'network': {}}"), new SandboxSettings(true)))
                    .doesNotContainKey("failIfUnavailable");
        }
    }

    @Nested
    class SandboxFilesystemDisabled {

        static Stream<SandboxSettings> configuresFilesystem() {
            return Stream.of(
                    SandboxSettings.builder().filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.ssh")))
                            .build(),
                    SandboxSettings.builder().filesystem(filesystem(null, null, null, null, null)).build(),
                    SandboxSettings.builder().credentials(SandboxCredentialsConfig.ofFiles(
                            List.of(denyFile("~/.netrc")))).build(),
                    SandboxSettings.builder().credentials(SandboxCredentialsConfig.ofFiles(
                            List.of(new SandboxCredentialFileEntry("~/.aws", SandboxCredentialMode.MASK)))).build());
        }

        @SuppressWarnings("unchecked")
        @ParameterizedTest
        @MethodSource("configuresFilesystem")
        void settingsDisabledIsDroppedWhenOptionConfiguresFilesystem(SandboxSettings option) {
            Map<String, Object> result = mergedSandbox(
                    js("{'filesystem': {'disabled': true, 'allowWrite': ['/tmp']}}"), option);
            Map<String, Object> fs = (Map<String, Object>) result.get("filesystem");
            assertThat(fs).doesNotContainKey("disabled");
            assertThat(fs.get("allowWrite")).isEqualTo(List.of("/tmp"));
        }

        static Stream<SandboxSettings> leavesFilesystemAlone() {
            return Stream.of(
                    new SandboxSettings(true),
                    SandboxSettings.builder().network(network().allowedDomains(List.of("example.com")).build())
                            .build(),
                    SandboxSettings.builder().credentials(SandboxCredentialsConfig.ofFiles(List.of())).build(),
                    SandboxSettings.builder().credentials(SandboxCredentialsConfig.ofEnvVars(
                            List.of(new SandboxCredentialEnvVarEntry("TOKEN", SandboxCredentialMode.DENY))))
                            .build());
        }

        @ParameterizedTest
        @MethodSource("leavesFilesystemAlone")
        void settingsDisabledIsKeptWhenOptionLeavesFilesystemAlone(SandboxSettings option) {
            Map<String, Object> result = mergedSandbox(js("{'filesystem': {'disabled': true}}"), option);
            assertThat(result.get("filesystem")).isEqualTo(js("{'disabled': true}"));
        }

        @Test
        void settingsDisabledIsKeptWhenOptionFilesystemIsNull() {
            Map<String, Object> result = mergedSandbox(js("{'filesystem': {'disabled': true}}"),
                    SandboxSettings.builder().filesystem(null).build());
            assertThat(result.get("filesystem")).isEqualTo(js("{'disabled': true}"));
        }

        @ParameterizedTest
        @ValueSource(booleans = { true, false })
        void optionDisabledWins(boolean value) {
            Map<String, Object> result = mergedSandbox(js("{'filesystem': {'disabled': true}}"),
                    SandboxSettings.builder().filesystem(filesystem(null, null, List.of("~/.ssh"), null, value))
                            .build());
            assertThat(result.get("filesystem")).isEqualTo(Map.of("disabled", value, "denyRead", List.of("~/.ssh")));
        }

        @Test
        void onlyTheBooleanTrueIsDropped() {
            Map<String, Object> result = mergedSandbox(js("{'filesystem': {'disabled': 1}}"),
                    SandboxSettings.builder().filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.ssh")))
                            .build());
            assertThat(result.get("filesystem")).isEqualTo(js("{'disabled': 1, 'denyRead': ['~/.ssh']}"));
        }
    }

    @Nested
    class SandboxProxyPorts {

        private static final String INLINE = "{'network': {'httpProxyPort': 8080, 'socksProxyPort': 1080}}";

        static Stream<SandboxNetworkConfig> limitsDomains() {
            return Stream.of(
                    network().allowedDomains(List.of("example.com")).build(),
                    network().deniedDomains(List.of("bad.example")).build(),
                    network().strictAllowlist(true).build(),
                    network().allowedDomains(List.of()).build(),
                    network().allowedDomains(List.of()).strictAllowlist(true).build());
        }

        @SuppressWarnings("unchecked")
        @ParameterizedTest
        @MethodSource("limitsDomains")
        void settingsPortsAreDroppedWhenOptionLimitsDomains(SandboxNetworkConfig network) {
            Map<String, Object> result = mergedSandbox(js(INLINE),
                    SandboxSettings.builder().network(network).build());
            assertThat((Map<String, Object>) result.get("network"))
                    .doesNotContainKeys("httpProxyPort", "socksProxyPort");
        }

        static Stream<SandboxNetworkConfig> leavesDomainsAlone() {
            return Stream.of(
                    network().allowLocalBinding(true).build(),
                    network().strictAllowlist(false).build(),
                    network().deniedDomains(List.of()).build(),
                    network().allowedDomains(null).build(),
                    network().allowedDomains(null).deniedDomains(null).build());
        }

        @SuppressWarnings("unchecked")
        @ParameterizedTest
        @MethodSource("leavesDomainsAlone")
        void settingsPortsAreKeptOtherwise(SandboxNetworkConfig network) {
            Map<String, Object> result = mergedSandbox(js(INLINE),
                    SandboxSettings.builder().network(network).build());
            Map<String, Object> merged = (Map<String, Object>) result.get("network");
            assertThat(merged.get("httpProxyPort")).isEqualTo(8080);
            assertThat(merged.get("socksProxyPort")).isEqualTo(1080);
        }

        @Test
        void portsSetByOptionAreKept() {
            Map<String, Object> result = mergedSandbox(js(INLINE), SandboxSettings.builder()
                    .network(network().allowedDomains(List.of("example.com")).httpProxyPort(9090).build()).build());
            assertThat(result.get("network"))
                    .isEqualTo(js("{'allowedDomains': ['example.com'], 'httpProxyPort': 9090}"));
            result = mergedSandbox(js(INLINE), SandboxSettings.builder()
                    .network(network().deniedDomains(List.of("bad.example")).socksProxyPort(9091).build()).build());
            assertThat(result.get("network"))
                    .isEqualTo(js("{'deniedDomains': ['bad.example'], 'socksProxyPort': 9091}"));
        }

        @SuppressWarnings("unchecked")
        @Test
        void optionWithoutNetworkKeepsPorts() {
            Map<String, Object> result = mergedSandbox(js(INLINE), new SandboxSettings(true));
            assertThat(result.get("network")).isEqualTo(((Map<String, Object>) js(INLINE)).get("network"));
        }
    }

    @Nested
    class SettingsFileWithSandbox {

        @TempDir
        Path tmp;

        private void writeSettings(Path path, Object content) throws IOException {
            Files.writeString(path, json(content), StandardCharsets.UTF_8);
        }

        @Test
        void fileContentsAreMerged() throws IOException {
            Path settingsFile = tmp.resolve("settings.json");
            writeSettings(settingsFile, js("{'permissions': {'deny': ['Read(//etc/**)']},"
                    + " 'sandbox': {'filesystem': {'denyRead': ['~/.ssh'], 'disabled': true},"
                    + " 'network': {'httpProxyPort': 8080}}}"));
            Map<String, Object> parsed = settingsArg(b -> b.settings(settingsFile.toString())
                    .sandbox(SandboxSettings.builder()
                            .enabled(true)
                            .filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.aws")))
                            .network(network().allowedDomains(List.of("example.com")).build())
                            .build()));
            assertThat(parsed).isEqualTo(js("{'permissions': {'deny': ['Read(//etc/**)']},"
                    + " 'sandbox': {'enabled': true, 'filesystem': {'denyRead': ['~/.ssh', '~/.aws']},"
                    + " 'network': {'allowedDomains': ['example.com']}}}"));
        }

        @SuppressWarnings("unchecked")
        @Test
        void allowUnsandboxedCommandsFalseFromFileIsKept() throws IOException {
            Path settingsFile = tmp.resolve("settings.json");
            writeSettings(settingsFile, js("{'sandbox': {'enabled': true, 'allowUnsandboxedCommands': false}}"));
            Map<String, Object> parsed = settingsArg(b -> b.settings(settingsFile.toString())
                    .sandbox(new SandboxSettings(true)));
            assertThat(((Map<String, Object>) parsed.get("sandbox")).get("allowUnsandboxedCommands"))
                    .isEqualTo(false);
        }

        @Test
        void fileWithoutASandboxBlockGetsTheOption() throws IOException {
            Path settingsFile = tmp.resolve("settings.json");
            writeSettings(settingsFile, js("{'permissions': {'deny': ['Bash']}}"));
            Map<String, Object> parsed = settingsArg(b -> b.settings(settingsFile.toString())
                    .sandbox(new SandboxSettings(true)));
            assertThat(parsed).isEqualTo(js("{'permissions': {'deny': ['Bash']}, 'sandbox': {'enabled': true}}"));
        }

        @ParameterizedTest
        @ValueSource(strings = { "[1, 2]", "\"text\"", "1", "null" })
        void fileThatIsNotAnObjectThrows(String content) throws IOException {
            Path settingsFile = tmp.resolve("settings.json");
            Files.writeString(settingsFile, content, StandardCharsets.UTF_8);
            assertThatThrownBy(() -> settingsArg(b -> b.settings(settingsFile.toString())
                    .sandbox(new SandboxSettings(true))))
                    .isInstanceOf(CLIConnectionException.class)
                    .hasMessageContaining("must contain a JSON object");
        }
    }

    @Nested
    class SettingsInExtraArgs {

        @TempDir
        Path tmp;

        @Test
        void sandboxIsMergedIntoExtraArgsSettings() {
            List<String> cmd = command(b -> b
                    .extraArgs(Map.of("settings", "{\"model\": \"a\", \"sandbox\": {\"enabled\": false}}"))
                    .sandbox(new SandboxSettings(true)));
            assertThat(cmd).containsOnlyOnce("--settings");
            assertThat(cmd).noneMatch(arg -> arg.startsWith("--settings="));
            assertThat(parse(cmd.get(cmd.indexOf("--settings") + 1)))
                    .isEqualTo(js("{'model': 'a', 'sandbox': {'enabled': true}}"));
        }

        @Test
        void extraArgsSettingsFileIsMerged() throws IOException {
            Path settingsFile = tmp.resolve("settings.json");
            Files.writeString(settingsFile, "{\"model\": \"a\"}", StandardCharsets.UTF_8);
            List<String> cmd = command(b -> b.extraArgs(Map.of("settings", settingsFile.toString()))
                    .sandbox(new SandboxSettings(true)));
            assertThat(cmd).containsOnlyOnce("--settings");
            assertThat(parse(cmd.get(cmd.indexOf("--settings") + 1)))
                    .isEqualTo(js("{'model': 'a', 'sandbox': {'enabled': true}}"));
        }

        @Test
        void settingsOptionTakesPrecedenceOverExtraArgs() {
            Map<String, String> extraArgs = new LinkedHashMap<>();
            extraArgs.put("settings", "{\"model\": \"b\"}");
            extraArgs.put("debug-to-stderr", null);
            List<String> cmd = command(b -> b.settings("{\"model\": \"a\"}").extraArgs(extraArgs)
                    .sandbox(new SandboxSettings(true)));
            assertThat(cmd).containsOnlyOnce("--settings");
            assertThat(parse(cmd.get(cmd.indexOf("--settings") + 1)))
                    .isEqualTo(js("{'model': 'a', 'sandbox': {'enabled': true}}"));
            assertThat(cmd).contains("--debug-to-stderr");
        }

        @Test
        void relativeExtraArgsPathIsReadFromCwd() throws IOException {
            Files.writeString(tmp.resolve("settings.json"), "{\"model\": \"a\"}", StandardCharsets.UTF_8);
            List<String> cmd = command(b -> b.extraArgs(Map.of("settings", "settings.json"))
                    .sandbox(new SandboxSettings(true)).cwd(tmp));
            assertThat(parse(cmd.get(cmd.indexOf("--settings") + 1)))
                    .isEqualTo(js("{'model': 'a', 'sandbox': {'enabled': true}}"));
        }

        @Test
        void extraArgsSettingsThatCannotBeLoadedThrow() {
            assertThatThrownBy(() -> command(b -> b
                    .extraArgs(Map.of("settings", tmp.resolve("missing.json").toString()))
                    .sandbox(new SandboxSettings(true))))
                    .isInstanceOf(CLIConnectionException.class)
                    .hasMessageContaining("Failed to load settings");
        }

        @ParameterizedTest
        @ValueSource(strings = { "NULL", "" })
        void valuelessExtraArgsSettingsIsNotSent(String value) {
            Map<String, String> extraArgs = new LinkedHashMap<>();
            // null is the Python SDK's spelling of a bare flag; blank is the Java one
            extraArgs.put("settings", "NULL".equals(value) ? null : value);
            List<String> cmd = command(b -> b.extraArgs(extraArgs).sandbox(new SandboxSettings(true)));
            assertThat(cmd).containsOnlyOnce("--settings");
            assertThat(parse(cmd.get(cmd.indexOf("--settings") + 1))).isEqualTo(js("{'sandbox': {'enabled': true}}"));
        }

        @Test
        void extraArgsSettingsWithoutSandboxIsUnchanged() {
            List<String> cmd = command(b -> b.settings("{\"model\": \"a\"}")
                    .extraArgs(Map.of("settings", "{\"model\": \"b\"}")));
            List<String> values = new ArrayList<>();
            for (int i = 0; i < cmd.size(); i++) {
                if ("--settings".equals(cmd.get(i))) {
                    values.add(cmd.get(i + 1));
                }
            }
            assertThat(values).containsExactly("{\"model\": \"a\"}", "{\"model\": \"b\"}");
        }
    }

}
