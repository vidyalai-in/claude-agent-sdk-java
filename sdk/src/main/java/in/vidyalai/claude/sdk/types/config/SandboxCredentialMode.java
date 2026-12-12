package in.vidyalai.claude.sdk.types.config;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * How a credential in {@link SandboxCredentialsConfig} is protected from
 * sandboxed commands.
 *
 * @see SandboxCredentialFileEntry#mode()
 * @see SandboxCredentialEnvVarEntry#mode()
 */
public enum SandboxCredentialMode {

    /** Blocks reads of the file, or unsets the variable. Wire value {@code "deny"}. */
    DENY("deny"),

    /** Shows sandboxed commands a placeholder that the proxy swaps for the real value on the way out. Wire value {@code "mask"}. */
    MASK("mask");

    private final String value;

    SandboxCredentialMode(String value) {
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
    public static SandboxCredentialMode fromValue(String value) {
        for (SandboxCredentialMode v : values()) {
            if (v.value.equals(value)) {
                return v;
            }
        }
        throw new IllegalArgumentException("Unknown SandboxCredentialMode: " + value);
    }

}
