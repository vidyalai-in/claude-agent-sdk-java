package in.vidyalai.claude.sdk.types.config;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * How to handle AWS requests the proxy cannot re-sign.
 *
 * <p>
 * {@link SandboxSigv4Handling#DENY} refuses the request;
 * {@link SandboxSigv4Handling#PASSTHROUGH} forwards it without re-signing.
 *
 * @param streaming streaming uploads with per-chunk signatures. Default: deny
 * @param presigned presigned URLs. Default: deny
 * @param sigv4a    SigV4A asymmetric signatures. Default: deny
 * @see SandboxCredentialsConfig#sigv4()
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxSigv4Config(
        @JsonProperty("streaming") @Nullable SandboxSigv4Handling streaming,
        @JsonProperty("presigned") @Nullable SandboxSigv4Handling presigned,
        @JsonProperty("sigv4a") @Nullable SandboxSigv4Handling sigv4a) {
}
