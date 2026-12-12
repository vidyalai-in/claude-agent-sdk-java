package in.vidyalai.claude.sdk.types.config;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Filesystem access for sandboxed commands.
 *
 * <p>
 * Every component is optional; {@code null} leaves it unset.
 *
 * @param allowWrite                extra paths sandboxed commands may write.
 *                                  Combined with paths from Edit allow rules
 * @param denyWrite                 paths sandboxed commands may not write.
 *                                  Combined with paths from Edit deny rules
 * @param denyRead                  paths sandboxed commands may not read.
 *                                  Combined with paths from Read deny rules
 * @param allowRead                 paths inside {@code denyRead} that may be
 *                                  read again
 * @param allowManagedReadPathsOnly when true in managed settings, only
 *                                  managed-settings {@code allowRead} paths
 *                                  are used
 * @param disabled                  macOS and Linux only: turn off filesystem
 *                                  isolation while keeping network isolation,
 *                                  which also drops {@code denyRead},
 *                                  {@code credentials.files} deny entries, and
 *                                  mask entries that Claude Code denies
 *                                  because it can't mask them. Default: False
 * @see SandboxSettings#filesystem()
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxFilesystemConfig(
        @JsonProperty("allowWrite") @Nullable List<String> allowWrite,
        @JsonProperty("denyWrite") @Nullable List<String> denyWrite,
        @JsonProperty("denyRead") @Nullable List<String> denyRead,
        @JsonProperty("allowRead") @Nullable List<String> allowRead,
        @JsonProperty("allowManagedReadPathsOnly") @Nullable Boolean allowManagedReadPathsOnly,
        @JsonProperty("disabled") @Nullable Boolean disabled) {

    /**
     * Creates filesystem settings that only deny reads of the given paths.
     *
     * @param denyRead paths sandboxed commands may not read
     * @return the filesystem settings
     */
    public static SandboxFilesystemConfig denyingRead(List<String> denyRead) {
        return new SandboxFilesystemConfig(null, null, denyRead, null, null, null);
    }

}
