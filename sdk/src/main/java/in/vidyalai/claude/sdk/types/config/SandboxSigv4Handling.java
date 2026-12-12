package in.vidyalai.claude.sdk.types.config;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * How the sandbox proxy handles an AWS request it cannot re-sign.
 *
 * @see SandboxSigv4Config
 */
public enum SandboxSigv4Handling {

    /** Refuses the request (the default). Wire value {@code "deny"}. */
    DENY("deny"),

    /** Forwards the request without re-signing. Wire value {@code "passthrough"}. */
    PASSTHROUGH("passthrough");

    private final String value;

    SandboxSigv4Handling(String value) {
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
    public static SandboxSigv4Handling fromValue(String value) {
        for (SandboxSigv4Handling v : values()) {
            if (v.value.equals(value)) {
                return v;
            }
        }
        throw new IllegalArgumentException("Unknown SandboxSigv4Handling: " + value);
    }

}
