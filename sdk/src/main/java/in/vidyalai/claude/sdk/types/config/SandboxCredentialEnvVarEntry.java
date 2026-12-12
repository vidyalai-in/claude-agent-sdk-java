package in.vidyalai.claude.sdk.types.config;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * An environment variable to protect from sandboxed commands.
 *
 * @param name             variable name. Required
 * @param mode             {@link SandboxCredentialMode#DENY} unsets the
 *                         variable; {@link SandboxCredentialMode#MASK} shows
 *                         sandboxed commands a placeholder that the proxy
 *                         swaps for the real value on the way out. Required
 * @param extract          regex whose first group marks each value to mask,
 *                         instead of masking the whole value. Mask only
 * @param onExtractNoMatch what to do when nothing matches:
 *                         {@link SandboxExtractNoMatch#WARN} (default) leaves
 *                         the variable unmasked,
 *                         {@link SandboxExtractNoMatch#DENY} unsets it, and
 *                         {@link SandboxExtractNoMatch#ERROR} stops at sandbox
 *                         setup. With {@code decode}, only warn is accepted.
 *                         Mask only
 * @param decode           set to {@link SandboxCredentialDecode#JWT} to mask a
 *                         JSON Web Token. Cannot be combined with
 *                         {@code extract}. Mask only
 * @param maskClaims       token claims to mask instead of the whole token.
 *                         Requires {@code decode}. Mask only
 * @param injectHosts      hosts the real value is sent to. Mask only
 * @see SandboxCredentialsConfig#envVars()
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxCredentialEnvVarEntry(
        @JsonProperty("name") String name,
        @JsonProperty("mode") SandboxCredentialMode mode,
        @JsonProperty("extract") @Nullable String extract,
        @JsonProperty("onExtractNoMatch") @Nullable SandboxExtractNoMatch onExtractNoMatch,
        @JsonProperty("decode") @Nullable SandboxCredentialDecode decode,
        @JsonProperty("maskClaims") @Nullable List<String> maskClaims,
        @JsonProperty("injectHosts") @Nullable List<String> injectHosts) {

    /**
     * Canonical constructor; {@code name} and {@code mode} are required.
     */
    public SandboxCredentialEnvVarEntry {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(mode, "mode");
    }

    /**
     * Creates an entry with only the required name and mode.
     *
     * @param name variable name
     * @param mode how the variable is protected
     */
    public SandboxCredentialEnvVarEntry(String name, SandboxCredentialMode mode) {
        this(name, mode, null, null, null, null, null);
    }

}
