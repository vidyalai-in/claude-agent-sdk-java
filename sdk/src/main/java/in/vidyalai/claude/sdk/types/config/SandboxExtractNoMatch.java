package in.vidyalai.claude.sdk.types.config;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * What to do when a credential entry's {@code extract} regex matches nothing.
 * Applies to {@link SandboxCredentialMode#MASK} entries only.
 *
 * @see SandboxCredentialFileEntry#onExtractNoMatch()
 * @see SandboxCredentialEnvVarEntry#onExtractNoMatch()
 */
public enum SandboxExtractNoMatch {

    /** Leaves the file readable, or the variable unmasked, as it is (the default). Wire value {@code "warn"}. */
    WARN("warn"),

    /** Blocks reading the file, or unsets the variable. Wire value {@code "deny"}. */
    DENY("deny"),

    /** Stops at sandbox setup. Wire value {@code "error"}. */
    ERROR("error");

    private final String value;

    SandboxExtractNoMatch(String value) {
        this.value = value;
    }

    /**
     * Returns the wire value.
     *
     * @return the value the CLI's settings schema uses
     */
    @JsonValue
    public String getValue() {
        return value;
    }

    @Override
    public String toString() {
        return value;
    }

    /**
     * Returns the constant for a wire value.
     *
     * @param value the wire value
     * @return the matching constant
     * @throws IllegalArgumentException if no constant has that value
     */
    public static SandboxExtractNoMatch fromValue(String value) {
        for (SandboxExtractNoMatch v : values()) {
            if (v.value.equals(value)) {
                return v;
            }
        }
        throw new IllegalArgumentException("Unknown SandboxExtractNoMatch: " + value);
    }

}
