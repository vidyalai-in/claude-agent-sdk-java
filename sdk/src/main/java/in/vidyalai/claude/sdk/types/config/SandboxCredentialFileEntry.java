package in.vidyalai.claude.sdk.types.config;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A credential file or directory to protect from sandboxed commands.
 *
 * @param path             path to the file or directory. Required
 * @param mode             {@link SandboxCredentialMode#DENY} blocks reads;
 *                         {@link SandboxCredentialMode#MASK} shows sandboxed
 *                         commands a placeholder that the proxy swaps for the
 *                         real value on the way out. On macOS and Windows,
 *                         mask works like deny. Required
 * @param extract          regex whose first group marks each value to mask,
 *                         instead of masking the whole file. Mask only
 * @param onExtractNoMatch what to do when nothing matches:
 *                         {@link SandboxExtractNoMatch#WARN} (default) leaves
 *                         the file readable as it is,
 *                         {@link SandboxExtractNoMatch#DENY} blocks reading
 *                         it, and {@link SandboxExtractNoMatch#ERROR} stops at
 *                         sandbox setup. Mask only
 * @param decode           set to {@link SandboxCredentialDecode#JWT} to mask
 *                         JSON Web Tokens. Mask only
 * @param maskClaims       token claims to mask instead of the whole token.
 *                         Requires {@code decode}. Mask only
 * @param maskDuplicates   also mask copies of each value found elsewhere in
 *                         the file. Mask only
 * @param injectHosts      hosts the real value is sent to. Mask only
 * @see SandboxCredentialsConfig#files()
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxCredentialFileEntry(
        @JsonProperty("path") String path,
        @JsonProperty("mode") SandboxCredentialMode mode,
        @JsonProperty("extract") @Nullable String extract,
        @JsonProperty("onExtractNoMatch") @Nullable SandboxExtractNoMatch onExtractNoMatch,
        @JsonProperty("decode") @Nullable SandboxCredentialDecode decode,
        @JsonProperty("maskClaims") @Nullable List<String> maskClaims,
        @JsonProperty("maskDuplicates") @Nullable Boolean maskDuplicates,
        @JsonProperty("injectHosts") @Nullable List<String> injectHosts) {

    /**
     * Canonical constructor; {@code path} and {@code mode} are required.
     */
    public SandboxCredentialFileEntry {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(mode, "mode");
    }

    /**
     * Creates an entry with only the required path and mode.
     *
     * @param path path to the file or directory
     * @param mode how the file is protected
     */
    public SandboxCredentialFileEntry(String path, SandboxCredentialMode mode) {
        this(path, mode, null, null, null, null, null, null);
    }

}
