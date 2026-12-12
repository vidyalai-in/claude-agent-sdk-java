package in.vidyalai.claude.sdk.types;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import in.vidyalai.claude.sdk.types.config.SandboxAwsPair;
import in.vidyalai.claude.sdk.types.config.SandboxCredentialDecode;
import in.vidyalai.claude.sdk.types.config.SandboxCredentialEnvVarEntry;
import in.vidyalai.claude.sdk.types.config.SandboxCredentialFileEntry;
import in.vidyalai.claude.sdk.types.config.SandboxCredentialMode;
import in.vidyalai.claude.sdk.types.config.SandboxCredentialsConfig;
import in.vidyalai.claude.sdk.types.config.SandboxExtractNoMatch;
import in.vidyalai.claude.sdk.types.config.SandboxFilesystemConfig;
import in.vidyalai.claude.sdk.types.config.SandboxNetworkConfig;
import in.vidyalai.claude.sdk.types.config.SandboxRipgrepConfig;
import in.vidyalai.claude.sdk.types.config.SandboxSettings;
import in.vidyalai.claude.sdk.types.config.SandboxSigv4Config;
import in.vidyalai.claude.sdk.types.config.SandboxSigv4Handling;
import in.vidyalai.claude.sdk.types.config.SandboxTlsTerminateConfig;

/**
 * The sandbox keys added in the Python SDK's "merge the sandbox option into
 * settings" (#1500): their wire names, and that the older constructors still
 * work.
 */
@SuppressWarnings("null")
class SandboxTypesTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode tree(Object value) {
        return MAPPER.valueToTree(value);
    }

    private static JsonNode js(String singleQuoted) throws Exception {
        return MAPPER.readTree(singleQuoted.replace('\'', '"'));
    }

    @Test
    void everyNewKeyUsesTheCliName() throws Exception {
        SandboxSettings sandbox = SandboxSettings.builder()
                .enabled(true)
                .failIfUnavailable(true)
                .enableWeakerNetworkIsolation(false)
                .allowAppleEvents(false)
                .ripgrep(new SandboxRipgrepConfig("/usr/bin/rg", List.of("--hidden")))
                .network(SandboxNetworkConfig.builder()
                        .strictAllowlist(true)
                        .tlsTerminate(new SandboxTlsTerminateConfig("/ca.pem", "/ca.key"))
                        .build())
                .filesystem(new SandboxFilesystemConfig(List.of("/w"), List.of("/dw"), List.of("/dr"),
                        List.of("/ar"), true, false))
                .credentials(new SandboxCredentialsConfig(
                        List.of(new SandboxCredentialFileEntry("~/.netrc", SandboxCredentialMode.MASK, "token=(\\S+)",
                                SandboxExtractNoMatch.DENY, SandboxCredentialDecode.JWT, List.of("sub"), true,
                                List.of("api.example.com"))),
                        List.of(new SandboxCredentialEnvVarEntry("TOKEN", SandboxCredentialMode.MASK, null,
                                SandboxExtractNoMatch.WARN, null, null, List.of("api.example.com"))),
                        false,
                        List.of(new SandboxAwsPair("AK", "SK", "ST")),
                        new SandboxSigv4Config(SandboxSigv4Handling.PASSTHROUGH, SandboxSigv4Handling.DENY, null)))
                .build();

        assertThat(tree(sandbox)).isEqualTo(js("{'enabled': true,"
                + " 'network': {'strictAllowlist': true, 'tlsTerminate': {'caCertPath': '/ca.pem', 'caKeyPath': '/ca.key'}},"
                + " 'failIfUnavailable': true,"
                + " 'filesystem': {'allowWrite': ['/w'], 'denyWrite': ['/dw'], 'denyRead': ['/dr'], 'allowRead': ['/ar'],"
                + " 'allowManagedReadPathsOnly': true, 'disabled': false},"
                + " 'credentials': {"
                + " 'files': [{'path': '~/.netrc', 'mode': 'mask', 'extract': 'token=(\\\\S+)', 'onExtractNoMatch': 'deny',"
                + " 'decode': 'jwt', 'maskClaims': ['sub'], 'maskDuplicates': true, 'injectHosts': ['api.example.com']}],"
                + " 'envVars': [{'name': 'TOKEN', 'mode': 'mask', 'onExtractNoMatch': 'warn',"
                + " 'injectHosts': ['api.example.com']}],"
                + " 'allowPlaintextInject': false,"
                + " 'awsPairs': [{'accessKeyIdVar': 'AK', 'secretAccessKeyVar': 'SK', 'sessionTokenVar': 'ST'}],"
                + " 'sigv4': {'streaming': 'passthrough', 'presigned': 'deny'}},"
                + " 'enableWeakerNetworkIsolation': false, 'allowAppleEvents': false,"
                + " 'ripgrep': {'command': '/usr/bin/rg', 'args': ['--hidden']}}"));
    }

    @Test
    void sandboxSettingsRoundTrip() throws Exception {
        SandboxSettings sandbox = SandboxSettings.builder()
                .enabled(true)
                .filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.ssh")))
                .credentials(SandboxCredentialsConfig.ofFiles(
                        List.of(new SandboxCredentialFileEntry("~/.aws", SandboxCredentialMode.DENY))))
                .ripgrep(new SandboxRipgrepConfig("/usr/bin/rg"))
                .build();
        assertThat(MAPPER.readValue(MAPPER.writeValueAsString(sandbox), SandboxSettings.class)).isEqualTo(sandbox);
    }

    @Test
    void olderConstructorsLeaveTheNewComponentsUnset() {
        SandboxNetworkConfig network = new SandboxNetworkConfig(List.of("a.example"), null, null, null, null, null,
                null, 8080, null);
        assertThat(network.strictAllowlist()).isNull();
        assertThat(network.tlsTerminate()).isNull();
        assertThat(new SandboxNetworkConfig(List.of("/sock"), null, true, null, null))
                .isEqualTo(SandboxNetworkConfig.builder().allowUnixSockets(List.of("/sock")).allowLocalBinding(true)
                        .build());

        SandboxSettings sandbox = new SandboxSettings(true, null, List.of("git"), null, network, null, null);
        assertThat(sandbox).isEqualTo(SandboxSettings.builder().enabled(true).excludedCommands(List.of("git"))
                .network(network).build());
        assertThat(sandbox.failIfUnavailable()).isNull();
        assertThat(sandbox.filesystem()).isNull();
        assertThat(sandbox.credentials()).isNull();
        assertThat(sandbox.ripgrep()).isNull();
        assertThat(new SandboxSettings(true)).isEqualTo(SandboxSettings.builder().enabled(true).build());
        assertThat(new SandboxSettings()).isEqualTo(SandboxSettings.builder().build());
    }

    @Test
    void requiredComponentsAreChecked() {
        assertThatThrownBy(() -> new SandboxCredentialFileEntry(null, SandboxCredentialMode.DENY))
                .isInstanceOf(NullPointerException.class).hasMessage("path");
        assertThatThrownBy(() -> new SandboxCredentialEnvVarEntry("TOKEN", null))
                .isInstanceOf(NullPointerException.class).hasMessage("mode");
        assertThatThrownBy(() -> new SandboxAwsPair("AK", null))
                .isInstanceOf(NullPointerException.class).hasMessage("secretAccessKeyVar");
        assertThatThrownBy(() -> new SandboxRipgrepConfig(null))
                .isInstanceOf(NullPointerException.class).hasMessage("command");
    }

    @Test
    void enumsMapToAndFromTheirWireValues() {
        assertThat(SandboxCredentialMode.fromValue("mask")).isEqualTo(SandboxCredentialMode.MASK);
        assertThat(SandboxExtractNoMatch.fromValue("error")).isEqualTo(SandboxExtractNoMatch.ERROR);
        assertThat(SandboxCredentialDecode.fromValue("jwt")).isEqualTo(SandboxCredentialDecode.JWT);
        assertThat(SandboxSigv4Handling.fromValue("passthrough")).isEqualTo(SandboxSigv4Handling.PASSTHROUGH);
        assertThatThrownBy(() -> SandboxCredentialMode.fromValue("hide"))
                .isInstanceOf(IllegalArgumentException.class);
    }

}
