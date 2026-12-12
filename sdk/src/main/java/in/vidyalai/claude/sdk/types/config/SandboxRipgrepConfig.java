package in.vidyalai.claude.sdk.types.config;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A custom ripgrep command.
 *
 * @param command the ripgrep executable to run. Required
 * @param args    arguments to pass to it
 * @see SandboxSettings#ripgrep()
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxRipgrepConfig(
        @JsonProperty("command") String command,
        @JsonProperty("args") @Nullable List<String> args) {

    /**
     * Canonical constructor; {@code command} is required.
     */
    public SandboxRipgrepConfig {
        Objects.requireNonNull(command, "command");
    }

    /**
     * Creates a ripgrep command without arguments.
     *
     * @param command the ripgrep executable to run
     */
    public SandboxRipgrepConfig(String command) {
        this(command, null);
    }

}
