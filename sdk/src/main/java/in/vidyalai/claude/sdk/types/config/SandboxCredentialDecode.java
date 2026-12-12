package in.vidyalai.claude.sdk.types.config;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * How a masked credential value is decoded before masking.
 *
 * @see SandboxCredentialFileEntry#decode()
 * @see SandboxCredentialEnvVarEntry#decode()
 */
public enum SandboxCredentialDecode {

    /** Masks JSON Web Tokens. Wire value {@code "jwt"}. */
    JWT("jwt");

    private final String value;

    SandboxCredentialDecode(String value) {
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
    public static SandboxCredentialDecode fromValue(String value) {
        for (SandboxCredentialDecode v : values()) {
            if (v.value.equals(value)) {
                return v;
            }
        }
        throw new IllegalArgumentException("Unknown SandboxCredentialDecode: " + value);
    }

}
