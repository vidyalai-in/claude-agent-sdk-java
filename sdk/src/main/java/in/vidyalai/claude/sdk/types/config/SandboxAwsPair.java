package in.vidyalai.claude.sdk.types.config;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Masked environment variables that together hold one AWS credential.
 *
 * @param accessKeyIdVar     variable holding the access key ID. Required
 * @param secretAccessKeyVar variable holding the secret access key. Required
 * @param sessionTokenVar    variable holding the session token, if any
 * @see SandboxCredentialsConfig#awsPairs()
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxAwsPair(
        @JsonProperty("accessKeyIdVar") String accessKeyIdVar,
        @JsonProperty("secretAccessKeyVar") String secretAccessKeyVar,
        @JsonProperty("sessionTokenVar") @Nullable String sessionTokenVar) {

    /**
     * Canonical constructor; the access key ID and secret access key
     * variables are required.
     */
    public SandboxAwsPair {
        Objects.requireNonNull(accessKeyIdVar, "accessKeyIdVar");
        Objects.requireNonNull(secretAccessKeyVar, "secretAccessKeyVar");
    }

    /**
     * Creates a pair without a session token variable.
     *
     * @param accessKeyIdVar     variable holding the access key ID
     * @param secretAccessKeyVar variable holding the secret access key
     */
    public SandboxAwsPair(String accessKeyIdVar, String secretAccessKeyVar) {
        this(accessKeyIdVar, secretAccessKeyVar, null);
    }

}
