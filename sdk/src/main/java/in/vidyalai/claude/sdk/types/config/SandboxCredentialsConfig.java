package in.vidyalai.claude.sdk.types.config;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Credentials to hide from sandboxed commands.
 *
 * <p>
 * Every component is optional; {@code null} leaves it unset.
 *
 * @param files                credential files or directories to protect
 * @param envVars              environment variables to protect
 * @param allowPlaintextInject allow the real value to be sent over plain HTTP.
 *                             Default: False
 * @param awsPairs             masked variables that form one AWS credential,
 *                             for variable names other than the standard AWS
 *                             ones
 * @param sigv4                how to handle AWS requests the proxy cannot
 *                             re-sign
 * @see SandboxSettings#credentials()
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxCredentialsConfig(
        @JsonProperty("files") @Nullable List<SandboxCredentialFileEntry> files,
        @JsonProperty("envVars") @Nullable List<SandboxCredentialEnvVarEntry> envVars,
        @JsonProperty("allowPlaintextInject") @Nullable Boolean allowPlaintextInject,
        @JsonProperty("awsPairs") @Nullable List<SandboxAwsPair> awsPairs,
        @JsonProperty("sigv4") @Nullable SandboxSigv4Config sigv4) {

    /**
     * Creates credential settings that protect only the given files.
     *
     * @param files credential files or directories to protect
     * @return the credential settings
     */
    public static SandboxCredentialsConfig ofFiles(List<SandboxCredentialFileEntry> files) {
        return new SandboxCredentialsConfig(files, null, null, null, null);
    }

    /**
     * Creates credential settings that protect only the given environment
     * variables.
     *
     * @param envVars environment variables to protect
     * @return the credential settings
     */
    public static SandboxCredentialsConfig ofEnvVars(List<SandboxCredentialEnvVarEntry> envVars) {
        return new SandboxCredentialsConfig(null, envVars, null, null, null);
    }

}
