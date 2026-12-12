package in.vidyalai.claude.sdk.types.config;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Network configuration for sandbox.
 *
 * <p>
 * Every component is optional; {@code null} leaves it unset. With many
 * components, {@link #builder()} reads better than the positional
 * constructor.
 *
 * @param allowedDomains          domain names that sandboxed processes can
 *                                access
 * @param deniedDomains           domains that are always blocked, even if
 *                                matched by {@code allowedDomains}
 * @param allowManagedDomainsOnly when true in managed settings, only
 *                                managed-settings {@code allowedDomains} are
 *                                respected
 * @param allowUnixSockets        Unix socket paths accessible in sandbox (e.g.
 *                                SSH agents)
 * @param allowAllUnixSockets     allow all Unix sockets (less secure)
 * @param allowLocalBinding       allow binding to localhost ports (macOS only)
 * @param allowMachLookup         macOS only: XPC/Mach service names to allow
 *                                (supports trailing wildcard)
 * @param httpProxyPort           HTTP proxy port if bringing your own proxy
 * @param socksProxyPort          SOCKS5 proxy port if bringing your own proxy
 * @param strictAllowlist         when true, hosts not in
 *                                {@code allowedDomains} are denied instead of
 *                                prompting. Applies to sandboxed commands only
 * @param tlsTerminate            experimental. Lets the sandbox's proxy see
 *                                HTTPS request bodies, using the given CA
 *                                certificate and key
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SandboxNetworkConfig(
                @JsonProperty("allowedDomains") @Nullable List<String> allowedDomains,
                @JsonProperty("deniedDomains") @Nullable List<String> deniedDomains,
                @JsonProperty("allowManagedDomainsOnly") @Nullable Boolean allowManagedDomainsOnly,
                @JsonProperty("allowUnixSockets") @Nullable List<String> allowUnixSockets,
                @JsonProperty("allowAllUnixSockets") @Nullable Boolean allowAllUnixSockets,
                @JsonProperty("allowLocalBinding") @Nullable Boolean allowLocalBinding,
                @JsonProperty("allowMachLookup") @Nullable List<String> allowMachLookup,
                @JsonProperty("httpProxyPort") @Nullable Integer httpProxyPort,
                @JsonProperty("socksProxyPort") @Nullable Integer socksProxyPort,
                @JsonProperty("strictAllowlist") @Nullable Boolean strictAllowlist,
                @JsonProperty("tlsTerminate") @Nullable SandboxTlsTerminateConfig tlsTerminate) {

    /**
     * Constructor without {@code strictAllowlist} and {@code tlsTerminate},
     * kept for existing call sites.
     */
    public SandboxNetworkConfig(
            @Nullable List<String> allowedDomains,
            @Nullable List<String> deniedDomains,
            @Nullable Boolean allowManagedDomainsOnly,
            @Nullable List<String> allowUnixSockets,
            @Nullable Boolean allowAllUnixSockets,
            @Nullable Boolean allowLocalBinding,
            @Nullable List<String> allowMachLookup,
            @Nullable Integer httpProxyPort,
            @Nullable Integer socksProxyPort) {
        this(allowedDomains, deniedDomains, allowManagedDomainsOnly, allowUnixSockets, allowAllUnixSockets,
                allowLocalBinding, allowMachLookup, httpProxyPort, socksProxyPort, null, null);
    }

    /**
     * Backwards-compatible constructor for existing call sites that don't use
     * the new domain allowlist or Mach-lookup fields.
     */
    public SandboxNetworkConfig(
            @Nullable List<String> allowUnixSockets,
            @Nullable Boolean allowAllUnixSockets,
            @Nullable Boolean allowLocalBinding,
            @Nullable Integer httpProxyPort,
            @Nullable Integer socksProxyPort) {
        this(null, null, null, allowUnixSockets, allowAllUnixSockets, allowLocalBinding,
                null, httpProxyPort, socksProxyPort, null, null);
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
     * Builder for {@link SandboxNetworkConfig}. Every component starts unset
     * ({@code null}).
     */
    public static final class Builder {

        private @Nullable List<String> allowedDomains;
        private @Nullable List<String> deniedDomains;
        private @Nullable Boolean allowManagedDomainsOnly;
        private @Nullable List<String> allowUnixSockets;
        private @Nullable Boolean allowAllUnixSockets;
        private @Nullable Boolean allowLocalBinding;
        private @Nullable List<String> allowMachLookup;
        private @Nullable Integer httpProxyPort;
        private @Nullable Integer socksProxyPort;
        private @Nullable Boolean strictAllowlist;
        private @Nullable SandboxTlsTerminateConfig tlsTerminate;

        private Builder() {
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#allowedDomains()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder allowedDomains(@Nullable List<String> v) {
            this.allowedDomains = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#deniedDomains()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder deniedDomains(@Nullable List<String> v) {
            this.deniedDomains = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#allowManagedDomainsOnly()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder allowManagedDomainsOnly(@Nullable Boolean v) {
            this.allowManagedDomainsOnly = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#allowUnixSockets()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder allowUnixSockets(@Nullable List<String> v) {
            this.allowUnixSockets = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#allowAllUnixSockets()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder allowAllUnixSockets(@Nullable Boolean v) {
            this.allowAllUnixSockets = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#allowLocalBinding()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder allowLocalBinding(@Nullable Boolean v) {
            this.allowLocalBinding = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#allowMachLookup()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder allowMachLookup(@Nullable List<String> v) {
            this.allowMachLookup = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#httpProxyPort()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder httpProxyPort(@Nullable Integer v) {
            this.httpProxyPort = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#socksProxyPort()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder socksProxyPort(@Nullable Integer v) {
            this.socksProxyPort = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#strictAllowlist()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder strictAllowlist(@Nullable Boolean v) {
            this.strictAllowlist = v;
            return this;
        }

        /**
         * Sets the component; see {@link SandboxNetworkConfig#tlsTerminate()}.
         *
         * @param v the value, or null to leave it unset
         * @return this builder
         */
        public Builder tlsTerminate(@Nullable SandboxTlsTerminateConfig v) {
            this.tlsTerminate = v;
            return this;
        }

        /**
         * Builds the network configuration.
         *
         * @return the network configuration
         */
        public SandboxNetworkConfig build() {
            return new SandboxNetworkConfig(allowedDomains, deniedDomains, allowManagedDomainsOnly,
                    allowUnixSockets, allowAllUnixSockets, allowLocalBinding, allowMachLookup,
                    httpProxyPort, socksProxyPort, strictAllowlist, tlsTerminate);
        }

    }

}
