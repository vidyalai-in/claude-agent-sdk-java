package in.vidyalai.claude.sdk.types.config;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Sandbox settings configuration.
 *
 * <p>
 * This controls the sandbox Claude Code runs Bash commands in: whether it is
 * on, and what sandboxed commands may read, write and reach. These settings
 * apply to sandboxed commands only. Claude Code's own tools, such as Read,
 * Edit and WebFetch, follow permission rules, and Read and Edit rules also add
 * to the sandbox's filesystem lists.
 *
 * <p>
 * When {@code ClaudeAgentOptions.settings} also has a {@code sandbox} block,
 * the two are combined; see
 * {@code ClaudeAgentOptions.Builder.sandbox(SandboxSettings)}.
 *
 * <p>
 * Every component is optional; {@code null} leaves it unset. With many
 * components, {@link #builder()} reads better than the positional
 * constructor:
 *
 * <pre>{@code
 * SandboxSettings sandbox = SandboxSettings.builder()
 *         .enabled(true)
 *         .autoAllowBashIfSandboxed(true)
 *         .network(SandboxNetworkConfig.builder()
 *                 .allowUnixSockets(List.of("/var/run/docker.sock"))
 *                 .allowLocalBinding(true)
 *                 .build())
 *         .filesystem(SandboxFilesystemConfig.denyingRead(List.of("~/.ssh")))
 *         .build();
 * }</pre>
 *
 * @param enabled                      enable bash sandboxing (macOS/Linux
 *                                     only). Default: False
 * @param autoAllowBashIfSandboxed     auto-approve bash commands when
 *                                     sandboxed. Default: True
 * @param excludedCommands             commands that should run outside the
 *                                     sandbox (e.g., ["git", "docker"])
 * @param allowUnsandboxedCommands     allow commands to bypass sandbox via
 *                                     dangerouslyDisableSandbox. When False,
 *                                     all commands must run sandboxed (or be
 *                                     in excludedCommands). Default: True
 * @param network                      network configuration for sandbox
 * @param ignoreViolations             violations to leave unreported, as a
 *                                     map of command pattern ({@code "*"} for
 *                                     every command) to substrings of the
 *                                     violation text. See
 *                                     {@link SandboxIgnoreViolations}
 * @param enableWeakerNestedSandbox    enable weaker sandbox for unprivileged
 *                                     Docker environments (Linux only).
 *                                     Reduces security. Default: False
 * @param failIfUnavailable            exit with an error at startup when
 *                                     {@code enabled} is true but the sandbox
 *                                     cannot start. When False, commands run
 *                                     unsandboxed with a warning instead.
 *                                     Default: False
 * @param filesystem                   filesystem access for sandboxed
 *                                     commands
 * @param credentials                  credential files and environment
 *                                     variables to hide from sandboxed
 *                                     commands
 * @param enableWeakerNetworkIsolation macOS only: allow access to the trustd
 *                                     service, which some tools need to check
 *                                     TLS certificates through a custom proxy.
 *                                     Reduces security. Default: False
 * @param allowAppleEvents             macOS only: allow sandboxed commands to
 *                                     send Apple Events, which lets them
 *                                     launch other applications outside the
 *                                     sandbox. Default: False
 * @param ripgrep                      a custom ripgrep command
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxSettings(
        @JsonProperty("enabled") @Nullable Boolean enabled,
        @JsonProperty("autoAllowBashIfSandboxed") @Nullable Boolean autoAllowBashIfSandboxed,
        @JsonProperty("excludedCommands") @Nullable List<String> excludedCommands,
        @JsonProperty("allowUnsandboxedCommands") @Nullable Boolean allowUnsandboxedCommands,
        @JsonProperty("network") @Nullable SandboxNetworkConfig network,
        @JsonProperty("ignoreViolations") @Nullable SandboxIgnoreViolations ignoreViolations,
        @JsonProperty("enableWeakerNestedSandbox") @Nullable Boolean enableWeakerNestedSandbox,
        @JsonProperty("failIfUnavailable") @Nullable Boolean failIfUnavailable,
        @JsonProperty("filesystem") @Nullable SandboxFilesystemConfig filesystem,
        @JsonProperty("credentials") @Nullable SandboxCredentialsConfig credentials,
        @JsonProperty("enableWeakerNetworkIsolation") @Nullable Boolean enableWeakerNetworkIsolation,
        @JsonProperty("allowAppleEvents") @Nullable Boolean allowAppleEvents,
        @JsonProperty("ripgrep") @Nullable SandboxRipgrepConfig ripgrep) {

    /**
     * Constructor with the components that predate {@code failIfUnavailable},
     * {@code filesystem}, {@code credentials},
     * {@code enableWeakerNetworkIsolation}, {@code allowAppleEvents} and
     * {@code ripgrep}, kept for existing call sites. Those are left unset.
     */
    public SandboxSettings(
            @Nullable Boolean enabled,
            @Nullable Boolean autoAllowBashIfSandboxed,
            @Nullable List<String> excludedCommands,
            @Nullable Boolean allowUnsandboxedCommands,
            @Nullable SandboxNetworkConfig network,
            @Nullable SandboxIgnoreViolations ignoreViolations,
            @Nullable Boolean enableWeakerNestedSandbox) {
        this(enabled, autoAllowBashIfSandboxed, excludedCommands, allowUnsandboxedCommands, network,
                ignoreViolations, enableWeakerNestedSandbox, null, null, null, null, null, null);
    }

    /**
     * Creates sandbox settings with just enabled flag.
     * All other fields are left as null to match Python SDK's TypedDict behavior.
     */
    public SandboxSettings(boolean enabled) {
        this(enabled, null, null, null, null, null, null);
    }

    /**
     * Creates default sandbox settings (all fields null).
     * To enable sandboxing, use {@code new SandboxSettings(true)}.
     */
    public SandboxSettings() {
        this(null, null, null, null, null, null, null);
    }

    /**
     * Returns a builder with every component unset.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Builder for {@link SandboxSettings}. Every component starts unset
     * ({@code null}).
     */
    public static final class Builder {

        private @Nullable Boolean enabled;
        private @Nullable Boolean autoAllowBashIfSandboxed;
        private @Nullable List<String> excludedCommands;
        private @Nullable Boolean allowUnsandboxedCommands;
        private @Nullable SandboxNetworkConfig network;
        private @Nullable SandboxIgnoreViolations ignoreViolations;
        private @Nullable Boolean enableWeakerNestedSandbox;
        private @Nullable Boolean failIfUnavailable;
        private @Nullable SandboxFilesystemConfig filesystem;
        private @Nullable SandboxCredentialsConfig credentials;
        private @Nullable Boolean enableWeakerNetworkIsolation;
        private @Nullable Boolean allowAppleEvents;
        private @Nullable SandboxRipgrepConfig ripgrep;

        private Builder() {
        }

        /**
         * Sets the component; see {@link SandboxSettings#enabled()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder enabled(@Nullable Boolean v) {
            this.enabled = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#autoAllowBashIfSandboxed()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder autoAllowBashIfSandboxed(@Nullable Boolean v) {
            this.autoAllowBashIfSandboxed = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#excludedCommands()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder excludedCommands(@Nullable List<String> v) {
            this.excludedCommands = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#allowUnsandboxedCommands()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder allowUnsandboxedCommands(@Nullable Boolean v) {
            this.allowUnsandboxedCommands = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#network()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder network(@Nullable SandboxNetworkConfig v) {
            this.network = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#ignoreViolations()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder ignoreViolations(@Nullable SandboxIgnoreViolations v) {
            this.ignoreViolations = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#enableWeakerNestedSandbox()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder enableWeakerNestedSandbox(@Nullable Boolean v) {
            this.enableWeakerNestedSandbox = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#failIfUnavailable()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder failIfUnavailable(@Nullable Boolean v) {
            this.failIfUnavailable = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#filesystem()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder filesystem(@Nullable SandboxFilesystemConfig v) {
            this.filesystem = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#credentials()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder credentials(@Nullable SandboxCredentialsConfig v) {
            this.credentials = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#enableWeakerNetworkIsolation()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder enableWeakerNetworkIsolation(@Nullable Boolean v) {
            this.enableWeakerNetworkIsolation = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#allowAppleEvents()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder allowAppleEvents(@Nullable Boolean v) {
            this.allowAppleEvents = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxSettings#ripgrep()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder ripgrep(@Nullable SandboxRipgrepConfig v) {
            this.ripgrep = v;
            return this;
        }

        /**
         * Builds the sandbox settings.
         *
         * @return the sandbox settings
         */
        public SandboxSettings build() {
            return new SandboxSettings(enabled, autoAllowBashIfSandboxed, excludedCommands,
                    allowUnsandboxedCommands, network, ignoreViolations, enableWeakerNestedSandbox,
                    failIfUnavailable, filesystem, credentials, enableWeakerNetworkIsolation,
                    allowAppleEvents, ripgrep);
        }

    }

}
