package in.vidyalai.claude.sdk.types.config;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * TLS termination settings for the sandbox's network proxy.
 *
 * @param caCertPath path to the CA certificate. Omit both paths to have the
 *                   sandbox generate a certificate for the session
 * @param caKeyPath  path to the CA private key
 * @see SandboxNetworkConfig#tlsTerminate()
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxTlsTerminateConfig(
        @JsonProperty("caCertPath") @Nullable String caCertPath,
        @JsonProperty("caKeyPath") @Nullable String caKeyPath) {

    /**
     * Creates TLS termination settings with neither path, so the sandbox
     * generates a certificate for the session.
     */
    public SandboxTlsTerminateConfig() {
        this(null, null);
    }

}
