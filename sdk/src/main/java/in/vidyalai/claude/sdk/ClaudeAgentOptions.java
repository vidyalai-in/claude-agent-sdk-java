package in.vidyalai.claude.sdk;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import in.vidyalai.claude.sdk.types.config.AgentDefinition;
import in.vidyalai.claude.sdk.types.config.EffortLevel;
import in.vidyalai.claude.sdk.types.config.SandboxSettings;
import in.vidyalai.claude.sdk.types.config.SdkBeta;
import in.vidyalai.claude.sdk.types.config.SettingSource;
import in.vidyalai.claude.sdk.types.config.SystemPromptCustom;
import in.vidyalai.claude.sdk.types.config.SystemPromptFile;
import in.vidyalai.claude.sdk.types.config.SystemPromptPreset;
import in.vidyalai.claude.sdk.types.config.TaskBudget;
import in.vidyalai.claude.sdk.types.config.ThinkingConfig;
import in.vidyalai.claude.sdk.types.config.ToolsPreset;
import in.vidyalai.claude.sdk.types.hook.HookEvent;
import in.vidyalai.claude.sdk.types.hook.HookMatcher;
import in.vidyalai.claude.sdk.types.mcp.McpServerConfig;
import in.vidyalai.claude.sdk.types.permission.PermissionMode;
import in.vidyalai.claude.sdk.types.permission.PermissionResult;
import in.vidyalai.claude.sdk.types.permission.ToolPermissionContext;
import in.vidyalai.claude.sdk.types.session.SessionStore;
import in.vidyalai.claude.sdk.types.session.SessionStoreFlushMode;

/**
 * Configuration options for Claude SDK queries and clients.
 *
 * <p>
 * Use the builder pattern to construct options:
 * 
 * <pre>{@code
 * ClaudeAgentOptions options = ClaudeAgentOptions.builder()
 *         .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
 *         .maxTurns(5)
 *         .model("claude-sonnet-5")
 *         .build();
 * }</pre>
 */
public final class ClaudeAgentOptions {

    // Tool configuration
    @Nullable
    private final Object tools; // List<String> or ToolsPreset
    private final List<String> allowedTools;
    private final List<String> disallowedTools;

    // System prompt
    @Nullable
    private final Object systemPrompt; // String, SystemPromptPreset, SystemPromptCustom or SystemPromptFile

    // MCP servers
    @Nullable
    private final Object mcpServers; // Map<String, McpServerConfig>, String, or Path

    // Permission settings
    @Nullable
    private final PermissionMode permissionMode;
    @Nullable
    private final String permissionPromptToolName;

    // Session management
    private final boolean continueConversation;
    @Nullable
    private final String resume;
    @Nullable
    private final String sessionId;
    // When true resumed sessions will fork to a new session ID rather than
    // continuing the previous session
    private final boolean forkSession;
    // When resuming, load the conversation only up to and including this
    // transcript-entry UUID
    @Nullable
    private final String resumeSessionAt;
    // UUID of the user prompt whose turn a truncating resume intends to discard
    @Nullable
    private final String resumeDropsTurn;

    // Limits
    @Nullable
    private final Integer maxTurns;
    @Nullable
    private final Double maxBudgetUsd;
    // Max bytes when buffering CLI stdout
    @Nullable
    private final Integer maxBufferSize;
    // Max tokens for thinking blocks
    // @deprecated Use {@link #thinking} instead
    @Deprecated
    @Nullable
    private final Integer maxThinkingTokens;
    // Controls extended thinking behavior. Takes precedence over
    // max_thinking_tokens.
    @Nullable
    private final ThinkingConfig thinking;
    // Effort level for thinking depth ("low", "medium", "high", "max")
    @Nullable
    private final String effort;
    // Max message queue size
    @Nullable
    private final Integer maxMsgQSize;

    // Model configuration
    @Nullable
    private final String model;
    @Nullable
    private final String fallbackModel;
    // Beta features - see https://docs.anthropic.com/en/api/beta-headers
    private final List<SdkBeta> betas;

    // Working directory and CLI
    @Nullable
    private final Path cwd;
    @Nullable
    private final Path cliPath;
    @Nullable
    private final String settings;
    private final List<Path> addDirs;

    // Environment
    private final Map<String, String> env;
    // Pass arbitrary CLI flags
    private final Map<String, @Nullable String> extraArgs;

    // Tool permission callback
    @Nullable
    private final CanUseTool canUseTool;
    // Callback for stderr output from CLI
    @Nullable
    private final Consumer<String> stderrCallback;

    // Hook configurations
    @Nullable
    private final Map<HookEvent, List<HookMatcher>> hooks;

    // User identity
    @Nullable
    private final String user;

    // App/library identifier sent to the API (CLAUDE_AGENT_SDK_CLIENT_APP)
    @Nullable
    private final String clientApp;

    // Opt-in to spawning a Windows .bat/.cmd CLI, which the SDK refuses by
    // default because cmd.exe re-parses the command line (CVE-2024-27980,
    // "BatBadBut"). Ignored on POSIX, where there is no cmd.exe hop.
    private final boolean allowUnsafeWindowsBatchCli;

    // Partial message streaming support
    private final boolean includePartialMessages;

    // Include hook lifecycle events in the message stream
    private final boolean includeHookEvents;

    // Forward subagent text/thinking blocks as messages in the stream
    private final boolean forwardSubagentText;

    // Deliver every prompt as written (client_composed): no @path expansion,
    // no slash-command dispatch
    private final boolean verbatimPrompts;

    // Send tool calls auto mode cannot check to canUseTool instead of
    // refusing them
    private final boolean askWhenAutoModeCannotCheck;

    // ClaudeSDKClient.receiveResponse() reads until the CLI reports idle
    private final boolean waitForBackgroundAgents;

    // When true, only use MCP servers passed via mcpServers, ignoring all
    // other MCP configurations the CLI would otherwise load (e.g. project
    // .mcp.json, user/global settings, plugin-provided servers). Maps to the
    // CLI's --strict-mcp-config flag.
    private final boolean strictMcpConfig;

    // Agent definitions for custom agents
    @Nullable
    private final Map<String, AgentDefinition> agents;

    // Setting sources to load (user, project, local)
    @Nullable
    private final List<SettingSource> settingSources;

    // Skills to enable for the main session. The value is sent on the
    // ``initialize`` control request so a supporting CLI can filter which
    // skills are loaded into the system prompt (older CLIs ignore the
    // field). When set, the SDK also wires up ``allowed_tools`` and
    // ``setting_sources`` automatically so callers don't have to.
    //   * ``null`` (default): no SDK auto-configuration. The CLI's own
    //     defaults still apply, so this is **not** "skills off" — to
    //     suppress every skill from the listing, use an empty list.
    //   * ``"all"``: enable every discovered skill.
    //   * ``[name, ...]``: enable only the listed skills. Names must be
    //     exact: wildcards, rule delimiters, and surrounding whitespace
    //     throw at connect().
    //
    // <p><b>Note:</b> This is a context filter, not a sandbox. Unlisted
    // skills are hidden from the model's listing and cannot be invoked
    // via the Skill tool, but their files remain on disk.
    // Stored as either a {@code List<String>} or the string {@code "all"}.
    @Nullable
    private final Object skills;

    // Sandbox configuration for bash command isolation, merged over the
    // sandbox block of settings (see Builder.sandbox).
    @Nullable
    private final SandboxSettings sandbox;

    // Plugin configurations for custom plugins
    private final List<SdkPluginConfig> plugins;

    // Output format for structured outputs (matches Messages API structure)
    // Example: {"type": "json_schema", "schema": {"type": "object", "properties":
    // {...}}}
    @Nullable
    private final Map<String, Object> outputFormat;

    // Enable file checkpointing to track file changes during the session.
    // When enabled, files can be rewound to their state at any user message
    // using `ClaudeSDKClient.rewind_files()`.
    private final boolean enableFileCheckpointing;

    // API-side task budget in tokens. When set, the model is made aware of
    // its remaining token budget so it can pace tool use and wrap up before
    // the limit.
    @Nullable
    private final TaskBudget taskBudget;

    // Mirror session transcripts to an external store. When set, every
    // transcript line written locally is also passed to
    // ``sessionStore.append()``, and ``resume`` can materialize from the
    // store when the local file is absent.
    @Nullable
    private final SessionStore sessionStore;

    // When to flush mirrored transcript entries to ``sessionStore``. Defaults
    // to BATCHED (flush once per turn or on buffer overflow); EAGER triggers a
    // background flush after every frame for near-real-time delivery. Ignored
    // when ``sessionStore`` is null.
    private final SessionStoreFlushMode sessionStoreFlush;

    // Timeout for each ``sessionStore.load()`` / ``listSubkeys()`` call
    // during resume materialization, in milliseconds. If the adapter
    // doesn't settle within this window the query fails with a clear
    // error instead of hanging the iterator forever.
    private final long loadTimeoutMs;

    private ClaudeAgentOptions(Builder builder) {
        this.tools = builder.tools;
        // Default to empty lists (matching Python SDK's field(default_factory=list))
        this.allowedTools = ((builder.allowedTools != null) ? List.copyOf(builder.allowedTools) : List.of());
        this.disallowedTools = ((builder.disallowedTools != null) ? List.copyOf(builder.disallowedTools) : List.of());
        this.systemPrompt = builder.systemPrompt;
        this.mcpServers = builder.mcpServers;
        this.permissionMode = builder.permissionMode;
        this.permissionPromptToolName = builder.permissionPromptToolName;
        this.continueConversation = builder.continueConversation;
        this.resume = builder.resume;
        this.sessionId = builder.sessionId;
        this.forkSession = builder.forkSession;
        this.resumeSessionAt = builder.resumeSessionAt;
        this.resumeDropsTurn = builder.resumeDropsTurn;
        this.maxTurns = builder.maxTurns;
        this.maxBudgetUsd = builder.maxBudgetUsd;
        this.maxBufferSize = builder.maxBufferSize;
        this.maxThinkingTokens = builder.maxThinkingTokens;
        this.thinking = builder.thinking;
        this.effort = builder.effort;
        this.maxMsgQSize = builder.maxMsgQSize;
        this.model = builder.model;
        this.fallbackModel = builder.fallbackModel;
        // Default to empty lists (matching Python SDK)
        this.betas = ((builder.betas != null) ? List.copyOf(builder.betas) : List.of());
        this.cwd = builder.cwd;
        this.cliPath = builder.cliPath;
        this.settings = builder.settings;
        // Default to empty list (matching Python SDK's field(default_factory=list))
        this.addDirs = ((builder.addDirs != null) ? List.copyOf(builder.addDirs) : List.of());
        // Default to empty maps (matching Python SDK)
        this.env = ((builder.env != null) ? Map.copyOf(builder.env) : Map.of());
        // Not Map.copyOf: a null value means a bare boolean flag, and the flags
        // reach the CLI in the order the caller put them in.
        this.extraArgs = ((builder.extraArgs != null)
                ? Collections.unmodifiableMap(new LinkedHashMap<>(builder.extraArgs))
                : Map.of());
        this.canUseTool = builder.canUseTool;
        this.stderrCallback = builder.stderrCallback;
        this.hooks = ((builder.hooks != null) ? Map.copyOf(builder.hooks) : null);
        this.user = builder.user;
        this.clientApp = builder.clientApp;
        this.allowUnsafeWindowsBatchCli = builder.allowUnsafeWindowsBatchCli;
        this.includePartialMessages = builder.includePartialMessages;
        this.includeHookEvents = builder.includeHookEvents;
        this.forwardSubagentText = builder.forwardSubagentText;
        this.verbatimPrompts = builder.verbatimPrompts;
        this.askWhenAutoModeCannotCheck = builder.askWhenAutoModeCannotCheck;
        this.waitForBackgroundAgents = builder.waitForBackgroundAgents;
        this.strictMcpConfig = builder.strictMcpConfig;
        this.agents = ((builder.agents != null) ? Map.copyOf(builder.agents) : null);
        this.settingSources = builder.settingSources;
        this.skills = builder.skills;
        this.sandbox = builder.sandbox;
        // Default to empty list (matching Python SDK)
        this.plugins = ((builder.plugins != null) ? List.copyOf(builder.plugins) : List.of());
        this.outputFormat = builder.outputFormat;
        this.enableFileCheckpointing = builder.enableFileCheckpointing;
        this.taskBudget = builder.taskBudget;
        this.sessionStore = builder.sessionStore;
        this.sessionStoreFlush = builder.sessionStoreFlush;
        this.loadTimeoutMs = builder.loadTimeoutMs;
    }

    /**
     * Creates a new builder for ClaudeAgentOptions.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Creates default options.
     */
    public static ClaudeAgentOptions defaults() {
        return new Builder().build();
    }

    /**
     * Creates a copy of these options with a modified permission prompt tool name.
     */
    public ClaudeAgentOptions withPermissionPromptToolName(String toolName) {
        return toBuilder().permissionPromptToolName(toolName).build();
    }

    /**
     * Creates a builder initialized with this options' values.
     */
    public Builder toBuilder() {
        Builder builder = new Builder();
        builder.tools = this.tools;
        builder.allowedTools = ((!this.allowedTools.isEmpty()) ? new ArrayList<>(this.allowedTools) : null);
        builder.disallowedTools = ((!this.disallowedTools.isEmpty()) ? new ArrayList<>(this.disallowedTools) : null);
        builder.systemPrompt = this.systemPrompt;
        builder.mcpServers = this.mcpServers;
        builder.permissionMode = this.permissionMode;
        builder.permissionPromptToolName = this.permissionPromptToolName;
        builder.continueConversation = this.continueConversation;
        builder.resume = this.resume;
        builder.sessionId = this.sessionId;
        builder.forkSession = this.forkSession;
        builder.resumeSessionAt = this.resumeSessionAt;
        builder.resumeDropsTurn = this.resumeDropsTurn;
        builder.maxTurns = this.maxTurns;
        builder.maxBudgetUsd = this.maxBudgetUsd;
        builder.maxBufferSize = this.maxBufferSize;
        builder.maxThinkingTokens = this.maxThinkingTokens;
        builder.thinking = this.thinking;
        builder.effort = this.effort;
        builder.maxMsgQSize = this.maxMsgQSize;
        builder.model = this.model;
        builder.fallbackModel = this.fallbackModel;
        builder.betas = ((!this.betas.isEmpty()) ? new ArrayList<>(this.betas) : null);
        builder.cwd = this.cwd;
        builder.cliPath = this.cliPath;
        builder.settings = this.settings;
        builder.addDirs = ((!this.addDirs.isEmpty()) ? new ArrayList<>(this.addDirs) : null);
        builder.env = ((!this.env.isEmpty()) ? new HashMap<>(this.env) : null);
        builder.extraArgs = ((!this.extraArgs.isEmpty()) ? new LinkedHashMap<>(this.extraArgs) : null);
        builder.canUseTool = this.canUseTool;
        builder.stderrCallback = this.stderrCallback;
        builder.hooks = ((this.hooks != null) ? new HashMap<>(this.hooks) : null);
        builder.user = this.user;
        builder.clientApp = this.clientApp;
        builder.allowUnsafeWindowsBatchCli = this.allowUnsafeWindowsBatchCli;
        builder.includePartialMessages = this.includePartialMessages;
        builder.includeHookEvents = this.includeHookEvents;
        builder.forwardSubagentText = this.forwardSubagentText;
        builder.verbatimPrompts = this.verbatimPrompts;
        builder.askWhenAutoModeCannotCheck = this.askWhenAutoModeCannotCheck;
        builder.waitForBackgroundAgents = this.waitForBackgroundAgents;
        builder.strictMcpConfig = this.strictMcpConfig;
        builder.agents = ((this.agents != null) ? new HashMap<>(this.agents) : null);
        builder.settingSources = this.settingSources;
        builder.skills = this.skills;
        builder.sandbox = this.sandbox;
        builder.plugins = ((!this.plugins.isEmpty()) ? new ArrayList<>(this.plugins) : null);
        builder.outputFormat = this.outputFormat;
        builder.enableFileCheckpointing = this.enableFileCheckpointing;
        builder.taskBudget = this.taskBudget;
        builder.sessionStore = this.sessionStore;
        builder.sessionStoreFlush = this.sessionStoreFlush;
        builder.loadTimeoutMs = this.loadTimeoutMs;
        return builder;
    }

    // Getters

    @Nullable
    public Object tools() {
        return tools;
    }

    /**
     * Returns the list of tools that are automatically allowed without
     * prompting the user.
     *
     * <p>To restrict which tools are available at all, use {@link #tools}.
     *
     * <p><b>Deprecated:</b> passing {@code "Skill"} here is deprecated. Use
     * the {@link #skills() skills} option instead, which configures everything
     * needed (including allowing the {@code Skill} tool).
     *
     * @return the allowed tools list (never null; empty when not configured)
     */
    public List<String> allowedTools() {
        return allowedTools;
    }

    public List<String> disallowedTools() {
        return disallowedTools;
    }

    @Nullable
    public Object systemPrompt() {
        return systemPrompt;
    }

    /**
     * Returns the MCP server configuration.
     *
     * @return MCP servers as Map, String, or Path, or null if not configured
     */
    @Nullable
    public Object mcpServers() {
        return mcpServers;
    }

    /**
     * Returns the permission mode for tool usage.
     *
     * @return the permission mode, or null if not set
     */
    @Nullable
    public PermissionMode permissionMode() {
        return permissionMode;
    }

    /**
     * Returns the tool name to use for permission prompts.
     *
     * @return the permission prompt tool name, or null if not set
     */
    @Nullable
    public String permissionPromptToolName() {
        return permissionPromptToolName;
    }

    public boolean continueConversation() {
        return continueConversation;
    }

    /**
     * Returns the session ID to resume.
     *
     * @return the session ID to resume, or null if not resuming
     */
    @Nullable
    public String resume() {
        return resume;
    }

    /**
     * Returns the session ID to use for a new session.
     *
     * @return the session ID, or null if not set
     */
    @Nullable
    public String sessionId() {
        return sessionId;
    }

    public boolean forkSession() {
        return forkSession;
    }

    /**
     * Returns the transcript-entry UUID to truncate a resumed conversation at.
     *
     * @return the UUID, or null when the whole conversation is loaded
     * @see Builder#resumeSessionAt(String)
     */
    @Nullable
    public String resumeSessionAt() {
        return resumeSessionAt;
    }

    /**
     * Returns the UUID of the user prompt whose turn a truncating resume
     * intends to discard.
     *
     * @return the prompt UUID, or null when the truncation is unvalidated
     * @see Builder#resumeDropsTurn(String)
     */
    @Nullable
    public String resumeDropsTurn() {
        return resumeDropsTurn;
    }

    /**
     * Returns the maximum number of turns (agent loops) to execute.
     *
     * @return the max turns limit, or null if not set
     */
    @Nullable
    public Integer maxTurns() {
        return maxTurns;
    }

    /**
     * Returns the maximum budget in USD for API calls.
     *
     * @return the max budget in USD, or null if not set
     */
    @Nullable
    public Double maxBudgetUsd() {
        return maxBudgetUsd;
    }

    /**
     * Returns the maximum bytes when buffering CLI stdout.
     *
     * @return the max buffer size in bytes, or null if not set
     */
    @Nullable
    public Integer maxBufferSize() {
        return maxBufferSize;
    }

    /**
     * Returns the maximum tokens for thinking blocks.
     *
     * @return the max thinking tokens, or null if not set
     * @deprecated Use {@link #thinking()} instead
     */
    @Deprecated
    @Nullable
    public Integer maxThinkingTokens() {
        return maxThinkingTokens;
    }

    /**
     * Returns the thinking configuration for extended thinking behavior.
     * This takes precedence over the deprecated maxThinkingTokens field.
     *
     * @return the thinking config, or null if not set
     */
    @Nullable
    public ThinkingConfig thinking() {
        return thinking;
    }

    /**
     * Returns the effort level for thinking depth.
     *
     * <p>Supported values (see also
     * {@link in.vidyalai.claude.sdk.types.config.EffortLevel}):
     * <ul>
     *   <li>{@code "low"} — Minimal thinking, fastest responses.</li>
     *   <li>{@code "medium"} — Moderate thinking.</li>
     *   <li>{@code "high"} — Deep reasoning (default).</li>
     *   <li>{@code "xhigh"} — Extended reasoning depth (Opus 4.7 only;
     *       falls back to {@code "high"} on other models).</li>
     *   <li>{@code "max"} — Maximum effort.</li>
     * </ul>
     *
     * @return the effort level, or null if not set
     */
    @Nullable
    public String effort() {
        return effort;
    }

    /**
     * Returns the maximum message queue size.
     *
     * @return the max message queue size, or null if not set
     */
    @Nullable
    public Integer maxMsgQSize() {
        return maxMsgQSize;
    }

    /**
     * Returns the model name to use for inference.
     *
     * @return the model name, or null if not set
     */
    @Nullable
    public String model() {
        return model;
    }

    @Nullable
    public String fallbackModel() {
        return fallbackModel;
    }

    public List<SdkBeta> betas() {
        return betas;
    }

    @Nullable
    public Path cwd() {
        return cwd;
    }

    @Nullable
    public Path cliPath() {
        return cliPath;
    }

    /**
     * Returns the settings file path or name.
     *
     * @return the settings identifier, or null if not set
     */
    @Nullable
    public String settings() {
        return settings;
    }

    public List<Path> addDirs() {
        return addDirs;
    }

    public Map<String, String> env() {
        return env;
    }

    /**
     * Returns the extra CLI flags, in the order they were given.
     *
     * <p>
     * A null or blank value is a bare boolean flag ({@code --flag}).
     *
     * @return the extra CLI flags, keyed by flag name without the leading
     *         {@code --}
     */
    public Map<String, @Nullable String> extraArgs() {
        return extraArgs;
    }

    @Nullable
    public CanUseTool canUseTool() {
        return canUseTool;
    }

    @Nullable
    public Consumer<String> stderrCallback() {
        return stderrCallback;
    }

    /**
     * Returns the hook configurations.
     *
     * <p><b>Dispatch order:</b> multiple matchers registered on the same event
     * are dispatched <b>concurrently</b> by the CLI — all hook callbacks for a
     * given event fire in parallel, not sequentially. Design each hook to be
     * independent; do not rely on one completing before another starts.
     *
     * @return map of hook events to matchers, or null if not configured
     */
    @Nullable
    public Map<HookEvent, List<HookMatcher>> hooks() {
        return hooks;
    }

    /**
     * Returns the {@code user} option.
     *
     * <p>
     * The Java SDK cannot run the CLI as another user, so
     * {@link ClaudeSDKClient#connect()} refuses options that set it. See
     * {@link Builder#user(String)}.
     *
     * @return the user, or null if unset
     */
    @Nullable
    public String user() {
        return user;
    }

    /**
     * Returns the app/library identifier.
     *
     * <p>
     * Your app/library identifier (e.g. {@code "my-app/1.0.0"}), sent on
     * requests to the API. Sets {@code CLAUDE_AGENT_SDK_CLIENT_APP} for the
     * Claude Code subprocess, and wins over a value for that variable in
     * {@link #env()} or the inherited environment. The value must be valid in
     * an HTTP header: a character above U+00FF stops every request. Pass an
     * empty string to send no identifier.
     *
     * @return the identifier, or null when unset
     */
    @Nullable
    public String clientApp() {
        return clientApp;
    }

    /**
     * Returns whether spawning a Windows {@code .bat}/{@code .cmd} CLI is
     * permitted.
     *
     * @return true if the unsafe Windows batch-CLI opt-in is enabled
     * @see Builder#allowUnsafeWindowsBatchCli(boolean)
     */
    public boolean allowUnsafeWindowsBatchCli() {
        return allowUnsafeWindowsBatchCli;
    }

    /**
     * Returns whether to include partial messages in streaming responses.
     *
     * @return true if partial messages should be included
     */
    public boolean includePartialMessages() {
        return includePartialMessages;
    }

    /**
     * Returns whether hook lifecycle events are included in the message stream.
     *
     * <p>When true, the CLI emits hook events (PreToolUse, PostToolUse, Stop,
     * etc.) as
     * {@link in.vidyalai.claude.sdk.types.message.HookEventMessage} objects in
     * the message stream. The {@code SessionStart} and {@code Setup} hook
     * events are emitted regardless of this setting. Mirrors the TypeScript
     * SDK's {@code includeHookEvents} and the Python SDK's
     * {@code include_hook_events}.
     *
     * @return true if hook events should be included
     */
    public boolean includeHookEvents() {
        return includeHookEvents;
    }

    /**
     * Returns whether subagent text and thinking blocks are forwarded as
     * messages in the stream.
     *
     * <p>By default only {@code tool_use} / {@code tool_result} blocks from
     * subagents (spawned via the Agent tool) are emitted, as
     * {@link in.vidyalai.claude.sdk.types.message.AssistantMessage} /
     * {@link in.vidyalai.claude.sdk.types.message.UserMessage} objects whose
     * {@code parentToolUseId} is the spawning Agent {@code tool_use} id —
     * enough for a progress heartbeat. When true, the subagent's text and
     * thinking blocks are forwarded the same way, so consumers can render the
     * full nested transcript. Mirrors the TypeScript SDK's
     * {@code forwardSubagentText} and the Python SDK's
     * {@code forward_subagent_text}.
     *
     * @return true if subagent text and thinking blocks should be forwarded
     */
    public boolean forwardSubagentText() {
        return forwardSubagentText;
    }

    /**
     * Returns whether every prompt is delivered to Claude as written.
     *
     * <p>When true, every user message the SDK sends (a string prompt or a
     * message from a streamed prompt, including those passed to
     * {@link ClaudeSDKClient#query}) is marked {@code client_composed}. Claude
     * Code then delivers the text exactly as given: no {@code @path}
     * file-mention expansion and no slash-command dispatch. See
     * {@link Builder#verbatimPrompts(boolean)} for the details. Mirrors the
     * Python SDK's {@code verbatim_prompts}.
     *
     * @return true if prompts are marked {@code client_composed}
     */
    public boolean verbatimPrompts() {
        return verbatimPrompts;
    }

    /**
     * Returns whether {@code canUseTool} is asked about tool calls that auto
     * mode cannot check.
     *
     * <p>Where auto mode's safety check isn't available, such as behind a
     * gateway that drops it, the CLI refuses the calls that need it. When
     * true, it sends them to {@code canUseTool} instead, with
     * {@link in.vidyalai.claude.sdk.types.permission.ToolPermissionContext#autoModeUnchecked()}
     * set.
     *
     * <p>Turn this on only if a person answers {@code canUseTool}: a callback
     * that allows everything would run those calls with no check. Calls stay
     * refused when the check fails or times out, and under auto mode deny
     * rules. Has no effect without {@code canUseTool}. Matches the TypeScript
     * SDK's {@code askWhenAutoModeCannotCheck} and the Python SDK's
     * {@code ask_when_auto_mode_cannot_check}.
     *
     * <p>Requires Claude Code 2.1.339 or later; older versions ignore the
     * field and keep refusing the calls.
     *
     * @return true if such calls go to {@code canUseTool}
     */
    public boolean askWhenAutoModeCannotCheck() {
        return askWhenAutoModeCannotCheck;
    }

    /**
     * Returns whether {@link ClaudeSDKClient#receiveResponse()} waits for
     * background sub-agents.
     *
     * <p>By default {@code receiveResponse()} stops at the first
     * {@code ResultMessage}. A sub-agent Claude started in the background can
     * still be running then. When it finishes, Claude runs a turn of its own
     * to handle the result, and that turn's messages wait for the next read.
     * If the app calls {@code disconnect()} while the sub-agent is still
     * running, the sub-agent is stopped and its work is lost.
     *
     * <p>When true, {@code receiveResponse()} keeps yielding messages,
     * including those later turns' {@code ResultMessage} objects, until Claude
     * reports that it is idle. The wait ends early if you send another prompt
     * after the answer to yours has arrived. It has no time limit while a
     * background sub-agent or workflow that the SDK saw start is still
     * running. Anything else that keeps Claude busy between turns ends the
     * wait once {@code CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS} passes with no new
     * turn starting: milliseconds, read from {@code env} and then the process
     * environment, 10 minutes by default, {@code 0} for no limit. That clock
     * stops while Claude waits for your {@code canUseTool} callback to answer
     * a permission request.
     *
     * <p>This does not wait for a background shell command ({@code Bash} with
     * {@code run_in_background}): Claude Code does not count one as keeping it
     * busy. It needs Claude Code 2.1.284 or later, and has no effect if
     * {@code CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0} or
     * {@code CLAUDE_CODE_SDK_READS_SESSION_STATE=0} is set;
     * {@code receiveResponse()} then stops at the first result as before. To
     * match results to prompts, every prompt is sent with a {@code uuid} (a
     * non-empty string {@code uuid} you set is kept). {@link ClaudeSDK#query}
     * ignores this option. The option is read when the session starts.
     * Mirrors the Python SDK's {@code wait_for_background_agents}.
     *
     * @return true if {@code receiveResponse()} reads until Claude is idle
     */
    public boolean waitForBackgroundAgents() {
        return waitForBackgroundAgents;
    }

    /**
     * Returns whether the CLI should use only MCP servers passed via
     * {@link #mcpServers()}, ignoring all other MCP configurations.
     *
     * <p>When true, the CLI's project {@code .mcp.json}, user/global settings,
     * and plugin-provided servers are ignored — only the servers in
     * {@code mcpServers} are loaded. Maps to the CLI's
     * {@code --strict-mcp-config} flag and matches the TypeScript SDK's
     * {@code strictMcpConfig} option.
     *
     * @return true if MCP config is strict
     */
    public boolean strictMcpConfig() {
        return strictMcpConfig;
    }

    @Nullable
    public Map<String, AgentDefinition> agents() {
        return agents;
    }

    @Nullable
    public List<SettingSource> settingSources() {
        return settingSources;
    }

    /**
     * Returns the skills configuration.
     *
     * <p>The returned value is one of:
     * <ul>
     *   <li>{@code null} — no SDK auto-configuration (CLI defaults apply)</li>
     *   <li>The string {@code "all"} — every discovered skill is enabled</li>
     *   <li>A {@code List<String>} of skill names</li>
     * </ul>
     *
     * @return the skills configuration, or null if not set
     */
    @Nullable
    public Object skills() {
        return skills;
    }

    /**
     * Returns the sandbox configuration for bash command isolation.
     *
     * @return the sandbox settings, or null if not configured
     */
    @Nullable
    public SandboxSettings sandbox() {
        return sandbox;
    }

    /**
     * Returns the plugin configurations.
     *
     * @return list of plugin configs
     */
    public List<SdkPluginConfig> plugins() {
        return plugins;
    }

    /**
     * Returns the output format for structured outputs.
     *
     * @return the output format configuration, or null if not set
     */
    @Nullable
    public Map<String, Object> outputFormat() {
        return outputFormat;
    }

    public boolean enableFileCheckpointing() {
        return enableFileCheckpointing;
    }

    /**
     * Returns the task budget configuration.
     *
     * @return the task budget, or null if not set
     */
    @Nullable
    public TaskBudget taskBudget() {
        return taskBudget;
    }

    /**
     * Returns the session store configured for transcript mirroring.
     *
     * <p>When non-null, every transcript line written locally is also passed
     * to {@code sessionStore.append()}, and {@code resume} can materialize
     * from the store when the local file is absent.
     *
     * @return the session store, or null if mirroring is disabled
     */
    @Nullable
    public SessionStore sessionStore() {
        return sessionStore;
    }

    /**
     * Returns when to flush mirrored transcript entries to {@code sessionStore}.
     *
     * <p>{@link SessionStoreFlushMode#BATCHED} (default) coalesces entries and
     * flushes once per turn or when the buffer exceeds 500 entries / 1 MiB.
     * {@link SessionStoreFlushMode#EAGER} triggers a background flush after
     * every frame for near-real-time delivery (each flush still runs off the
     * read loop, so a slow adapter does not stall message streaming).
     *
     * <p>Ignored when {@link #sessionStore()} is {@code null}.
     */
    public SessionStoreFlushMode sessionStoreFlush() {
        return sessionStoreFlush;
    }

    /**
     * Returns the timeout for {@code sessionStore.load()} /
     * {@code listSubkeys()} calls during resume materialization, in
     * milliseconds. Defaults to 60000.
     */
    public long loadTimeoutMs() {
        return loadTimeoutMs;
    }

    /**
     * Functional interface for tool permission callbacks.
     *
     * <p>This callback is the SDK replacement for the interactive permission
     * prompt: it fires only when the CLI's permission rules evaluate to
     * <b>{@code "ask"}</b> for a tool call. It is <b>not</b> invoked for
     * tool calls already permitted by {@code allowedTools},
     * {@code permissionMode} (e.g. {@code ACCEPT_EDITS},
     * {@code BYPASS_PERMISSIONS}), or {@code permissions.allow} rules in
     * settings — those never reach a prompt. To observe or gate <i>every</i>
     * tool call regardless of permission rules, register a
     * {@code PreToolUse} hook via {@link Builder#hooks(Map) hooks} instead.
     *
     * <p>
     * Example usage:
     *
     * <pre>{@code
     * ClaudeAgentOptions.CanUseTool canUseTool = (toolName, input, context) -> {
     *     // context.suggestions() contains permission suggestions from CLI
     *     if (toolName.equals("Bash")) {
     *         return CompletableFuture.completedFuture(
     *                 new PermissionResultDeny("Bash not allowed", false));
     *     }
     *     return CompletableFuture.completedFuture(
     *             new PermissionResultAllow(input, null));
     * };
     * }</pre>
     */
    @FunctionalInterface
    public interface CanUseTool {

        /**
         * Called when Claude wants to use a tool and the CLI's permission
         * rules evaluate to {@code "ask"}.
         *
         * @param toolName the name of the tool
         * @param input    the tool input parameters
         * @param context  additional context including permission suggestions
         *                 from the CLI plus optional enrichment fields
         *                 ({@code blockedPath}, {@code decisionReason},
         *                 {@code title}, {@code displayName},
         *                 {@code description})
         * @return a future with the permission result
         */
        CompletableFuture<PermissionResult> apply(String toolName, Map<String, Object> input,
                ToolPermissionContext context);

    }

    /**
     * SDK plugin configuration.
     * Currently only local plugins are supported via the 'local' type.
     */
    public record SdkPluginConfig(String type, String path) {

        /**
         * Creates a local plugin config.
         *
         * @param path the file system path to the plugin
         * @return a new local plugin configuration
         */
        public static SdkPluginConfig local(String path) {
            return new SdkPluginConfig("local", path);
        }

    }

    /**
     * Builder for ClaudeAgentOptions.
     */
    public static final class Builder {

        @Nullable
        private Object tools;
        @Nullable
        private List<String> allowedTools;
        @Nullable
        private List<String> disallowedTools;
        @Nullable
        private Object systemPrompt;
        @Nullable
        private Object mcpServers;
        @Nullable
        private PermissionMode permissionMode;
        @Nullable
        private String permissionPromptToolName;
        private boolean continueConversation;
        @Nullable
        private String resume;
        @Nullable
        private String sessionId;
        private boolean forkSession;
        @Nullable
        private String resumeSessionAt;
        @Nullable
        private String resumeDropsTurn;
        @Nullable
        private Integer maxTurns;
        @Nullable
        private Double maxBudgetUsd;
        @Nullable
        private Integer maxBufferSize;
        @Nullable
        private Integer maxThinkingTokens;
        @Nullable
        private ThinkingConfig thinking;
        @Nullable
        private String effort;
        @Nullable
        private Integer maxMsgQSize;
        @Nullable
        private String model;
        @Nullable
        private String fallbackModel;
        @Nullable
        private List<SdkBeta> betas;
        @Nullable
        private Path cwd;
        @Nullable
        private Path cliPath;
        @Nullable
        private String settings;
        @Nullable
        private List<Path> addDirs;
        @Nullable
        private Map<String, String> env;
        @Nullable
        private Map<String, @Nullable String> extraArgs;
        @Nullable
        private CanUseTool canUseTool;
        @Nullable
        private Consumer<String> stderrCallback;
        @Nullable
        private Map<HookEvent, List<HookMatcher>> hooks;
        @Nullable
        private String user;
        @Nullable
        private String clientApp;
        private boolean allowUnsafeWindowsBatchCli;
        private boolean includePartialMessages;
        private boolean includeHookEvents;
        private boolean forwardSubagentText;
        private boolean verbatimPrompts;
        private boolean askWhenAutoModeCannotCheck;
        private boolean waitForBackgroundAgents;
        private boolean strictMcpConfig;
        @Nullable
        private Map<String, AgentDefinition> agents;
        @Nullable
        private List<SettingSource> settingSources;
        @Nullable
        private Object skills;
        @Nullable
        private SandboxSettings sandbox;
        @Nullable
        private List<SdkPluginConfig> plugins;
        @Nullable
        private Map<String, Object> outputFormat;
        private boolean enableFileCheckpointing;
        @Nullable
        private TaskBudget taskBudget;
        @Nullable
        private SessionStore sessionStore;
        private SessionStoreFlushMode sessionStoreFlush = SessionStoreFlushMode.BATCHED;
        private long loadTimeoutMs = 60_000L;

        private Builder() {
        }

        /**
         * Sets the tools configuration from a list of tool names.
         *
         * @param tools list of tool names to enable
         * @return this builder
         */
        public Builder tools(List<String> tools) {
            this.tools = tools;
            return this;
        }

        /**
         * Sets the tools configuration from a preset.
         *
         * @param preset the tools preset to use
         * @return this builder
         */
        public Builder tools(ToolsPreset preset) {
            this.tools = preset;
            return this;
        }

        /**
         * Sets the list of allowed tools — tools that execute automatically
         * without asking the user for approval.
         *
         * <p><b>Deprecated:</b> passing {@code "Skill"} here is deprecated.
         * Use {@link #skills(List)} instead, which configures everything
         * needed (including allowing the {@code Skill} tool).
         *
         * @param allowedTools list of tool names to allow
         * @return this builder
         */
        public Builder allowedTools(List<String> allowedTools) {
            this.allowedTools = allowedTools;
            return this;
        }

        /**
         * Sets the list of disallowed tools.
         *
         * @param disallowedTools list of tool names to disallow
         * @return this builder
         */
        public Builder disallowedTools(List<String> disallowedTools) {
            this.disallowedTools = disallowedTools;
            return this;
        }

        /**
         * Sets the system prompt from a string.
         *
         * @param systemPrompt the system prompt text
         * @return this builder
         */
        public Builder systemPrompt(String systemPrompt) {
            this.systemPrompt = systemPrompt;
            return this;
        }

        /**
         * Sets the system prompt from a preset.
         *
         * @param preset the system prompt preset to use
         * @return this builder
         */
        public Builder systemPrompt(SystemPromptPreset preset) {
            this.systemPrompt = preset;
            return this;
        }

        /**
         * Sets the system prompt from a file path.
         *
         * @param file the system prompt file configuration
         * @return this builder
         */
        public Builder systemPrompt(SystemPromptFile file) {
            this.systemPrompt = file;
            return this;
        }

        /**
         * Sets a custom system prompt in the form that can also set
         * {@code snapshot}. Same as {@link #systemPrompt(String)} otherwise.
         *
         * @param custom the custom system prompt configuration
         * @return this builder
         */
        public Builder systemPrompt(SystemPromptCustom custom) {
            this.systemPrompt = custom;
            return this;
        }

        /**
         * Sets the MCP server configuration from a map.
         *
         * @param mcpServers map of server names to configurations
         * @return this builder
         */
        public Builder mcpServers(Map<String, McpServerConfig> mcpServers) {
            this.mcpServers = mcpServers;
            return this;
        }

        /**
         * Sets the MCP server configuration from a file path, passed as-is to
         * the {@code --mcp-config} CLI flag.
         *
         * @param path path to MCP server config file
         * @return this builder
         */
        public Builder mcpServers(Path path) {
            this.mcpServers = path;
            return this;
        }

        /**
         * Sets the MCP server configuration from a file path, passed as-is to
         * the {@code --mcp-config} CLI flag.
         *
         * @param path path to MCP server config file
         * @return this builder
         */
        public Builder mcpServersPath(Path path) {
            this.mcpServers = path;
            return this;
        }

        /**
         * Sets the MCP server configuration from an inline JSON string, passed
         * as-is to the {@code --mcp-config} CLI flag.
         *
         * @param json JSON configuration string
         * @return this builder
         */
        public Builder mcpServersJson(String json) {
            this.mcpServers = json;
            return this;
        }

        /**
         * Sets the permission mode for tool usage.
         *
         * @param permissionMode the permission mode
         * @return this builder
         */
        public Builder permissionMode(PermissionMode permissionMode) {
            this.permissionMode = permissionMode;
            return this;
        }

        /**
         * Sets the tool name to use for permission prompts.
         *
         * @param permissionPromptToolName the permission prompt tool name
         * @return this builder
         */
        public Builder permissionPromptToolName(String permissionPromptToolName) {
            this.permissionPromptToolName = permissionPromptToolName;
            return this;
        }

        /**
         * Sets whether to continue an existing conversation.
         *
         * @param continueConversation true to continue conversation
         * @return this builder
         */
        public Builder continueConversation(boolean continueConversation) {
            this.continueConversation = continueConversation;
            return this;
        }

        /**
         * Sets the session ID to resume.
         *
         * @param resume the session ID to resume
         * @return this builder
         */
        public Builder resume(String resume) {
            this.resume = resume;
            return this;
        }

        /**
         * Sets the session ID for a new session.
         *
         * @param sessionId the session ID
         * @return this builder
         */
        public Builder sessionId(String sessionId) {
            this.sessionId = sessionId;
            return this;
        }

        /**
         * Sets whether to fork the resumed session.
         *
         * @param forkSession true to fork to a new session ID
         * @return this builder
         */
        public Builder forkSession(boolean forkSession) {
            this.forkSession = forkSession;
            return this;
        }

        /**
         * When resuming, only load the conversation up to and including the
         * message with this UUID. Use with {@link #resume(String)} (and usually
         * {@link #forkSession(boolean)}) to branch from an earlier point in the
         * conversation.
         *
         * <p>
         * Accepts any transcript-entry UUID — typically an
         * {@link in.vidyalai.claude.sdk.types.message.AssistantMessage#uuid()}
         * observed live, or a
         * {@link in.vidyalai.claude.sdk.types.message.SessionMessage#uuid()}
         * from {@link ClaudeSDK#getSessionMessages(String)}. See
         * {@link #resumeDropsTurn(String)} for guidance on choosing the fork
         * point. For an offline copy truncated at a message (without resuming),
         * see {@link ClaudeSDK#forkSession(String)}.
         *
         * @param resumeSessionAt the transcript-entry UUID to truncate at
         * @return this builder
         */
        public Builder resumeSessionAt(String resumeSessionAt) {
            this.resumeSessionAt = resumeSessionAt;
            return this;
        }

        /**
         * With {@link #resumeSessionAt(String)}: the UUID of the user prompt
         * whose turn this truncating resume intends to discard.
         *
         * <p>
         * When set, the CLI validates at load time that every transcript entry
         * after the {@code resumeSessionAt} point is attributable to that turn,
         * and refuses the resume otherwise — e.g. when the discarded range
         * contains a queued user message or task notification the session
         * absorbed mid-turn that the caller had not yet observed. A refusal
         * surfaces as an exception thrown from {@link ClaudeSDK#query(String)}
         * / {@link ClaudeSDKClient} (currently a
         * {@link in.vidyalai.claude.sdk.exceptions.ProcessException}) whose
         * message contains {@code "Resume rejected by --resume-drops-turn:"} —
         * match on that text. Treat it as deterministic: clear the pending fork
         * target and resume plainly rather than retrying the same request.
         * Leave unset to keep the unvalidated truncation behavior.
         *
         * <p>
         * Rule of thumb: set {@code resumeSessionAt} to the <i>last</i>
         * transcript entry of the turn you are keeping (whatever its type), and
         * {@code resumeDropsTurn} to the prompt UUID of the turn immediately
         * after it (e.g. the next
         * {@link in.vidyalai.claude.sdk.types.message.SessionMessage} of type
         * {@code "user"} from {@link ClaudeSDK#getSessionMessages(String)}, or
         * the {@code uuid} you supplied on a streamed user message). Note that
         * with structured output ({@link #outputFormat(Map)}) or end-turn
         * MCP tools, a kept turn ends on entries <i>after</i> its last
         * assistant message, so forking at the assistant UUID is refused by
         * design.
         *
         * <p>
         * An empty string is forwarded to the CLI rather than dropped, so a
         * malformed declaration is rejected there instead of silently disarming
         * the guard the caller believes is armed.
         *
         * @param resumeDropsTurn the UUID of the discarded turn's user prompt
         * @return this builder
         */
        public Builder resumeDropsTurn(String resumeDropsTurn) {
            this.resumeDropsTurn = resumeDropsTurn;
            return this;
        }

        /**
         * Sets the maximum number of turns to execute.
         *
         * @param maxTurns the max turns limit
         * @return this builder
         */
        public Builder maxTurns(int maxTurns) {
            this.maxTurns = maxTurns;
            return this;
        }

        /**
         * Sets the maximum budget in USD.
         *
         * @param maxBudgetUsd the max budget in USD
         * @return this builder
         */
        public Builder maxBudgetUsd(double maxBudgetUsd) {
            this.maxBudgetUsd = maxBudgetUsd;
            return this;
        }

        /**
         * Sets the maximum buffer size in bytes.
         *
         * @param maxBufferSize the max buffer size
         * @return this builder
         */
        public Builder maxBufferSize(int maxBufferSize) {
            this.maxBufferSize = maxBufferSize;
            return this;
        }

        /**
         * Sets the maximum thinking tokens.
         *
         * <p>On newer models this value is treated as on/off (0 = disabled,
         * any other value = adaptive).
         *
         * @param maxThinkingTokens the max thinking tokens
         * @return this builder
         * @deprecated Use {@link #thinking(ThinkingConfig)} instead: adaptive,
         *             enabled with a token budget, or disabled
         */
        @Deprecated
        public Builder maxThinkingTokens(int maxThinkingTokens) {
            this.maxThinkingTokens = maxThinkingTokens;
            return this;
        }

        /**
         * Sets the thinking configuration for extended thinking behavior.
         * This takes precedence over the deprecated maxThinkingTokens field.
         *
         * @param thinking the thinking configuration
         * @return this builder
         */
        public Builder thinking(ThinkingConfig thinking) {
            this.thinking = thinking;
            return this;
        }

        /**
         * Sets the effort level for thinking depth.
         *
         * @param effort the effort level ("low", "medium", "high", "xhigh", or "max").
         *               "xhigh" is Opus 4.7-specific and falls back to "high" on other models.
         * @return this builder
         */
        public Builder effort(String effort) {
            this.effort = effort;
            return this;
        }

        /**
         * Sets the effort level for thinking depth using the
         * {@link EffortLevel} enum.
         *
         * @param effort the effort level, or null to clear
         * @return this builder
         */
        public Builder effort(@Nullable EffortLevel effort) {
            this.effort = effort == null ? null : effort.getValue();
            return this;
        }

        /**
         * Sets the maximum message queue size: how many messages the SDK
         * buffers for a consumer that is not keeping up before the reader
         * stops reading from the CLI (back-pressure; nothing is dropped).
         *
         * <p>Messages held back until a {@link #sessionStore(SessionStore)}
         * has the turn (a {@code ResultMessage} and what follows it) count
         * toward the limit too, so a slow store cannot make the buffer grow
         * without bound.
         *
         * <p>This is a soft limit. While a control request the SDK sent (an
         * {@code interrupt()}, {@code setModel()}, {@code getMcpStatus()},
         * ...) waits for its response, the reader keeps reading past it, so
         * the response can arrive even if nobody drains the messages, or
         * while a slow store holds them back. While messages are held, that
         * reading on stops at a hard ceiling of four times this value (queued
         * plus held): held messages cannot be drained, so past it the reader
         * waits even while a control request is pending, so memory stays
         * bounded, and that control call may then time out. With nothing held
         * there is no ceiling. The messages stay in order either way.
         * Defaults to 1000.
         *
         * @param maxMsgQSize the max message queue size, at least 1
         * @return this builder
         * @throws IllegalArgumentException if {@code maxMsgQSize} is less than 1
         */
        public Builder maxMsgQSize(int maxMsgQSize) {
            if (maxMsgQSize < 1) {
                // Fail here, before connect() starts a CLI process.
                throw new IllegalArgumentException("maxMsgQSize must be at least 1, got " + maxMsgQSize);
            }
            this.maxMsgQSize = maxMsgQSize;
            return this;
        }

        /**
         * Sets the model name.
         *
         * @param model the model name
         * @return this builder
         */
        public Builder model(String model) {
            this.model = model;
            return this;
        }

        public Builder fallbackModel(String fallbackModel) {
            this.fallbackModel = fallbackModel;
            return this;
        }

        public Builder betas(List<SdkBeta> betas) {
            this.betas = betas;
            return this;
        }

        public Builder cwd(Path cwd) {
            this.cwd = cwd;
            return this;
        }

        public Builder cliPath(Path cliPath) {
            this.cliPath = cliPath;
            return this;
        }

        /**
         * Sets the path to an additional settings JSON file to load, or an
         * inline JSON string.
         *
         * <p>Without {@code sandbox}, the value is passed as-is to the
         * {@code --settings} CLI flag (a relative path that begins with
         * {@code -} is passed as {@code ./<path>}, the same file). When
         * {@code sandbox} is also set, the settings are merged with the sandbox
         * settings and passed as one JSON string: an inline string is parsed directly, and a path is read from
         * disk, relative to {@code cwd} when {@code cwd} is set. Settings that
         * cannot be loaded make {@code connect()} throw
         * {@link in.vidyalai.claude.sdk.exceptions.CLIConnectionException}
         * rather than launch without the caller's permission rules and hooks.
         *
         * <p>These are loaded into the "flag settings" layer, which has the
         * highest priority among user-controlled settings.
         *
         * @param settings a settings file path or an inline JSON string
         * @return this builder
         */
        public Builder settings(String settings) {
            this.settings = settings;
            return this;
        }

        /**
         * Sets the additional directories to add.
         *
         * @param addDirs list of directory paths to add
         * @return this builder
         */
        public Builder addDirs(List<Path> addDirs) {
            this.addDirs = addDirs;
            return this;
        }

        /**
         * Sets environment variables to pass to the Claude Code subprocess.
         *
         * <p>Merged over the parent process's environment: entries here
         * override inherited values, and {@code CLAUDECODE} is dropped from the
         * inherited set. The transport sets {@code CLAUDE_CODE_ENTRYPOINT}
         * (overridable here) and {@code CLAUDE_AGENT_SDK_VERSION} (not
         * overridable), plus {@code PWD} when {@code cwd} is set,
         * {@code CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING} when
         * {@code enableFileCheckpointing} is set,
         * {@code CLAUDE_CODE_SDK_READS_SESSION_STATE=1} unless this map or the
         * inherited environment already names it, and W3C trace context from an
         * active OpenTelemetry span. {@code CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP}
         * is always removed (not overridable; see {@link #clientApp(String)}).
         *
         * <p>SDK consumers can identify their app/library in the User-Agent
         * header by setting {@code CLAUDE_AGENT_SDK_CLIENT_APP} (e.g.
         * {@code "my-app/1.0.0"}). The {@link #clientApp(String)} option sets
         * this variable for you and wins over a value here.
         *
         * @param env map of environment variable names to values
         * @return this builder
         */
        public Builder env(Map<String, String> env) {
            this.env = env;
            return this;
        }

        /**
         * Sets extra CLI arguments to pass.
         *
         * <p>
         * Keys are flag names without the leading {@code --}. A null or blank
         * value passes a bare boolean flag ({@code --flag}); {@code ""} is the
         * usual spelling, since {@code Map.of} cannot hold a null. A value
         * starting with {@code -} is passed as {@code --flag=value} so it
         * cannot parse as a separate flag. Flags are passed in the map's
         * iteration order, so use a {@link LinkedHashMap} when order matters.
         *
         * @param extraArgs map of argument names to values
         * @return this builder
         */
        public Builder extraArgs(Map<String, ? extends @Nullable String> extraArgs) {
            // Copied here so the field keeps the caller's iteration order and
            // admits null values, which Map.copyOf would reject.
            this.extraArgs = ((extraArgs != null) ? new LinkedHashMap<>(extraArgs) : null);
            return this;
        }

        /**
         * Sets the tool permission callback.
         *
         * @param canUseTool the permission callback
         * @return this builder
         */
        public Builder canUseTool(CanUseTool canUseTool) {
            this.canUseTool = canUseTool;
            return this;
        }

        /**
         * Sets the stderr output callback.
         *
         * @param stderrCallback the stderr callback
         * @return this builder
         */
        public Builder stderrCallback(Consumer<String> stderrCallback) {
            this.stderrCallback = stderrCallback;
            return this;
        }

        /**
         * Sets the hook configurations.
         *
         * <p><b>Dispatch order:</b> multiple matchers registered on the same
         * event are dispatched <b>concurrently</b> by the CLI — all hook
         * callbacks for a given event fire in parallel, not sequentially.
         * Design each hook to be independent; do not rely on one completing
         * before another starts.
         *
         * @param hooks map of hook events to matchers
         * @return this builder
         */
        public Builder hooks(Map<HookEvent, List<HookMatcher>> hooks) {
            this.hooks = hooks;
            return this;
        }

        /**
         * Sets the OS user to run the CLI as.
         *
         * <p>
         * The Python SDK runs the CLI subprocess as this user. Java's
         * {@link ProcessBuilder} has no way to switch users, so the Java SDK
         * does not support this option: connecting with it set fails with a
         * {@link in.vidyalai.claude.sdk.exceptions.CLIConnectionException}
         * rather than silently running the CLI as the JVM's user. To run the
         * CLI as another user, start it through a wrapper with
         * {@link #cliPath(Path)} (for example a script that calls
         * {@code sudo -u user claude "$@"}).
         *
         * @param user the user to run the CLI as
         * @return this builder
         * @deprecated Not supported by the Java SDK; {@code connect()} rejects
         *             options that set it.
         */
        @Deprecated
        public Builder user(String user) {
            this.user = user;
            return this;
        }

        /**
         * Sets the app/library identifier sent on requests to the API.
         *
         * <p>
         * Your app/library identifier (e.g. {@code "my-app/1.0.0"}), sent on
         * requests to the API. Sets {@code CLAUDE_AGENT_SDK_CLIENT_APP} for the
         * Claude Code subprocess, and wins over a value for that variable in
         * {@link #env(Map)} or the inherited environment. The value must be valid in
         * an HTTP header: a character above U+00FF stops every request. Pass an
         * empty string to send no identifier.
         *
         * <p>
         * Unlike the Python SDK, this SDK never derives a default identifier:
         * Python names the installed distribution behind {@code python -m}, and
         * only for the CLI bundled in its wheel, which this SDK does not ship.
         * {@code CLAUDE_AGENT_SDK_DERIVED_CLIENT_APP} inherited from an outer
         * SDK session is always dropped, since it names that session's app.
         *
         * @param clientApp the identifier (e.g. {@code "my-app/1.0.0"}), an
         *                  empty string to send none, or null to leave the
         *                  environment as it is
         * @return this builder
         */
        public Builder clientApp(@Nullable String clientApp) {
            this.clientApp = clientApp;
            return this;
        }

        /**
         * Permits spawning a Windows {@code .bat}/{@code .cmd} CLI, which the
         * SDK refuses by default. <b>This weakens a security control — read
         * this entire note before enabling it.</b>
         *
         * <p>
         * Windows has no shebang mechanism, so the OS runs a batch script by
         * rewriting the spawn into {@code cmd.exe /c}, and cmd.exe re-parses
         * the whole command line. On a stock JVM that re-parse is unguarded:
         * {@code jdk.lang.Process.allowAmbiguousCommands} defaults to
         * {@code true}, which puts {@code ProcessImpl} in a legacy mode that
         * quotes nothing but whitespace. Metacharacters inside an argument
         * value then reach cmd.exe verbatim and can execute injected commands
         * before the CLI starts — the "BatBadBut" class (CVE-2024-27980).
         *
         * <p>
         * Because a bare opt-in would restore that hole, enabling this does
         * not simply skip the check. At {@code connect()} the SDK also:
         *
         * <ol>
         * <li><b>Requires {@code -Djdk.lang.Process.allowAmbiguousCommands=false}.</b>
         * That switch makes the JDK apply its {@code VERIFICATION_CMD_BAT}
         * rules to a batch target: arguments containing
         * {@code " < > & | ^} or whitespace are quoted, and an argument with
         * an embedded quote is rejected outright. Without the switch,
         * {@code connect()} throws rather than spawning unprotected.</li>
         * <li><b>Rejects cmd.exe metacharacters in every CLI argument.</b> The
         * JDK's rules omit {@code %} and {@code !}, and quoting does not stop
         * {@code %VAR%} expansion, so the SDK sweeps the whole argv for
         * {@code & | < > ^ % ! "} and CR/LF.</li>
         * <li>Logs a {@code WARNING} naming the accepted risk.</li>
         * </ol>
         *
         * <p>
         * <b>Residual risk this cannot remove:</b> cmd.exe expands
         * {@code %VAR%} from the environment. The argv sweep closes the
         * argument-side vector; it cannot help if an attacker controls the
         * environment the JVM passes to the CLI.
         *
         * <p>
         * Prefer a native {@code claude.exe}
         * ({@code irm https://claude.ai/install.ps1 | iex}). Use this only
         * when the CLI path and every argument value are administrator
         * controlled, and the risk has been reviewed and accepted. Ignored on
         * POSIX, where there is no cmd.exe hop.
         *
         * <p>
         * The opt-in also affects discovery when {@code cliPath} is unset: with
         * no {@code claude.exe} on {@code PATH} or in
         * {@code ~/.local/bin}, the SDK falls back to a {@code claude.cmd}, then
         * {@code claude.bat}, found in an absolute {@code PATH} entry. Without
         * the opt-in only {@code claude.exe} is ever found.
         *
         * @param allowUnsafeWindowsBatchCli true to permit a {@code .bat}/
         *                                   {@code .cmd} CLI on Windows
         * @return this builder
         */
        public Builder allowUnsafeWindowsBatchCli(boolean allowUnsafeWindowsBatchCli) {
            this.allowUnsafeWindowsBatchCli = allowUnsafeWindowsBatchCli;
            return this;
        }

        /**
         * Sets whether to include partial messages in streaming.
         *
         * <p>When true, {@link in.vidyalai.claude.sdk.types.message.StreamEvent}
         * messages are emitted during streaming, one per API stream event.
         *
         * @param includePartialMessages true to include partial messages
         * @return this builder
         */
        public Builder includePartialMessages(boolean includePartialMessages) {
            this.includePartialMessages = includePartialMessages;
            return this;
        }

        /**
         * Sets whether to include hook lifecycle events in the message stream.
         *
         * <p>When true, the CLI emits hook events (PreToolUse, PostToolUse,
         * Stop, etc.) as
         * {@link in.vidyalai.claude.sdk.types.message.HookEventMessage} objects
         * alongside regular messages. The {@code SessionStart} and
         * {@code Setup} hook events are emitted regardless of this setting.
         *
         * @param includeHookEvents true to include hook events
         * @return this builder
         */
        public Builder includeHookEvents(boolean includeHookEvents) {
            this.includeHookEvents = includeHookEvents;
            return this;
        }

        /**
         * Sets whether subagent text and thinking blocks are forwarded as
         * messages in the stream.
         *
         * <p>By default only {@code tool_use} / {@code tool_result} blocks
         * from subagents are emitted — enough for a progress heartbeat. When
         * true, the subagent's text and thinking blocks are forwarded the same
         * way, so consumers can render the full nested transcript.
         *
         * <p>Sent to the CLI in the {@code initialize} control request; older
         * CLIs ignore unknown initialize fields.
         *
         * @param forwardSubagentText true to forward subagent text and
         *                            thinking blocks
         * @return this builder
         */
        public Builder forwardSubagentText(boolean forwardSubagentText) {
            this.forwardSubagentText = forwardSubagentText;
            return this;
        }

        /**
         * Sets whether every prompt is delivered to Claude as written.
         *
         * <p>When true, every user message the SDK sends (a string prompt or a
         * message from a streamed prompt, including those passed to
         * {@link ClaudeSDKClient#query}) is marked {@code client_composed}.
         * Claude Code then delivers the text exactly as given: no
         * {@code @path} file-mention expansion and no slash-command dispatch.
         * Use this when the prompt text is assembled from content the end user
         * did not type (prior turns, tool results, third-party text), so an
         * {@code @/absolute/path} inside it cannot make Claude Code read a
         * local file.
         *
         * <p>While this option is on there is no per-message opt-out: any
         * {@code client_composed} value on a streamed message is overwritten.
         * For per-turn control, leave the option off and set
         * {@code "client_composed": true} on individual streamed messages
         * instead.
         *
         * <p>On current Claude Code versions a turn delivered this way also
         * skips the turn-start attachment pass as a whole: {@code @server:resource}
         * MCP mentions are not expanded either, and the prompt is sent without
         * the context Claude Code normally attaches alongside it (nested
         * {@code CLAUDE.md} and rules files, skill and tool listings, and other
         * per-turn reminders). The pass Claude Code runs between tool calls is
         * unaffected, so most of that context arrives after the turn's first
         * tool call rather than with the prompt.
         *
         * <p>Requires Claude Code 2.1.248 or later; older versions ignore the
         * field, so prompts are still expanded there. The SDK logs a warning
         * when it connects to an older CLI with this option on. The option is
         * read when the session starts.
         *
         * @param verbatimPrompts true to mark every prompt {@code client_composed}
         * @return this builder
         */
        public Builder verbatimPrompts(boolean verbatimPrompts) {
            this.verbatimPrompts = verbatimPrompts;
            return this;
        }

        /**
         * Sets whether {@code canUseTool} is asked about tool calls that auto
         * mode cannot check.
         *
         * <p>Where auto mode's safety check isn't available, such as behind a
         * gateway that drops it, the CLI refuses the calls that need it. When
         * true, it sends them to {@code canUseTool} instead, with
         * {@link in.vidyalai.claude.sdk.types.permission.ToolPermissionContext#autoModeUnchecked()}
         * set.
         *
         * <p>Turn this on only if a person answers {@code canUseTool}: a callback
         * that allows everything would run those calls with no check. Calls stay
         * refused when the check fails or times out, and under auto mode deny
         * rules. Has no effect without {@code canUseTool}. Matches the TypeScript
         * SDK's {@code askWhenAutoModeCannotCheck} and the Python SDK's
         * {@code ask_when_auto_mode_cannot_check}.
         *
         * <p>Requires Claude Code 2.1.339 or later; older versions ignore the
         * field and keep refusing the calls.
         *
         * <p>Sent to the CLI in the {@code initialize} control request, and
         * only when true.
         *
         * @param askWhenAutoModeCannotCheck true to send such calls to
         *                                   {@code canUseTool}
         * @return this builder
         */
        public Builder askWhenAutoModeCannotCheck(boolean askWhenAutoModeCannotCheck) {
            this.askWhenAutoModeCannotCheck = askWhenAutoModeCannotCheck;
            return this;
        }

        /**
         * Makes {@link ClaudeSDKClient#receiveResponse()} wait for background
         * sub-agents.
         *
         * <p>By default {@code receiveResponse()} stops at the first
         * {@code ResultMessage}. A sub-agent Claude started in the background can
         * still be running then. When it finishes, Claude runs a turn of its own
         * to handle the result, and that turn's messages wait for the next read.
         * If the app calls {@code disconnect()} while the sub-agent is still
         * running, the sub-agent is stopped and its work is lost.
         *
         * <p>When true, {@code receiveResponse()} keeps yielding messages,
         * including those later turns' {@code ResultMessage} objects, until Claude
         * reports that it is idle. The wait ends early if you send another prompt
         * after the answer to yours has arrived. It has no time limit while a
         * background sub-agent or workflow that the SDK saw start is still
         * running. Anything else that keeps Claude busy between turns ends the
         * wait once {@code CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS} passes with no new
         * turn starting: milliseconds, read from {@code env} and then the process
         * environment, 10 minutes by default, {@code 0} for no limit. That clock
         * stops while Claude waits for your {@code canUseTool} callback to answer
         * a permission request.
         *
         * <p>This does not wait for a background shell command ({@code Bash} with
         * {@code run_in_background}): Claude Code does not count one as keeping it
         * busy. It needs Claude Code 2.1.284 or later, and has no effect if
         * {@code CLAUDE_CODE_BG_TASKS_REPORT_RUNNING=0} or
         * {@code CLAUDE_CODE_SDK_READS_SESSION_STATE=0} is set;
         * {@code receiveResponse()} then stops at the first result as before. To
         * match results to prompts, every prompt is sent with a {@code uuid} (a
         * non-empty string {@code uuid} you set is kept). {@link ClaudeSDK#query}
         * ignores this option. The option is read when the session starts.
         * Mirrors the Python SDK's {@code wait_for_background_agents}.
         *
         * @param waitForBackgroundAgents true to read until Claude is idle
         * @return this builder
         */
        public Builder waitForBackgroundAgents(boolean waitForBackgroundAgents) {
            this.waitForBackgroundAgents = waitForBackgroundAgents;
            return this;
        }

        /**
         * Sets whether the CLI should use only MCP servers passed via
         * {@link #mcpServers(Map)}, ignoring project, user, and global MCP
         * configurations.
         *
         * @param strictMcpConfig true to enable strict MCP configuration
         * @return this builder
         */
        public Builder strictMcpConfig(boolean strictMcpConfig) {
            this.strictMcpConfig = strictMcpConfig;
            return this;
        }

        /**
         * Sets the agent definitions.
         *
         * @param agents map of agent names to definitions
         * @return this builder
         */
        public Builder agents(Map<String, AgentDefinition> agents) {
            this.agents = agents;
            return this;
        }

        /**
         * Sets the setting sources to load.
         *
         * <p>When null, all sources are loaded (matches CLI defaults). Pass an
         * empty list to disable filesystem settings (SDK isolation mode), for
         * example when {@code cwd} may be untrusted: project settings can run
         * hooks. Must include {@link SettingSource#PROJECT} to load CLAUDE.md
         * files.
         *
         * @param settingSources list of setting sources
         * @return this builder
         */
        public Builder settingSources(List<SettingSource> settingSources) {
            this.settingSources = settingSources;
            return this;
        }

        /**
         * Sets the skills allowlist for the main session. Pass an empty list to
         * suppress every skill from the listing, or use {@link #skillsAll()} to
         * enable every discovered skill.
         *
         * <p>When set, the SDK auto-injects {@code Skill(name)} entries into
         * {@code allowedTools} and defaults {@code settingSources} to user/project
         * so the CLI discovers installed skills without extra wiring.
         *
         * <p>Names match the skill's SKILL.md {@code name} / directory name, or
         * {@code plugin:skill} for plugin-qualified skills, and must be exact:
         * wildcards ({@code "*"}, {@code "pdf:*"}), rule delimiters, a leading
         * {@code /}, and surrounding whitespace all throw
         * {@link IllegalArgumentException} when the session connects.
         *
         * @param skills list of skill names (empty list disables all skills)
         * @return this builder
         */
        public Builder skills(List<String> skills) {
            this.skills = skills;
            return this;
        }

        /**
         * Enables every discovered skill (equivalent to Python SDK's
         * {@code skills="all"}).
         *
         * @return this builder
         */
        public Builder skillsAll() {
            this.skills = "all";
            return this;
        }

        /**
         * Sets the sandbox configuration.
         *
         * <p>When enabled, Bash commands run in a sandbox that limits what
         * they can read, write and reach; the {@code filesystem},
         * {@code network} and {@code credentials} components set those limits.
         * Claude Code's own tools, such as Read, Edit and WebFetch, follow
         * permission rules instead. See {@link SandboxSettings}.
         *
         * <p>When {@code settings} also has a {@code sandbox} block, this
         * option is merged over it key by key: a component set here replaces
         * the value from {@code settings}, and components left null keep it.
         * The lists {@code filesystem.denyRead}, {@code filesystem.denyWrite},
         * {@code network.deniedDomains}, {@code credentials.files} and
         * {@code credentials.envVars} are combined instead, and
         * {@code ripgrep} and {@code network.tlsTerminate} are replaced whole.
         * Some values from {@code settings} are dropped when this option would
         * otherwise lose its effect: {@code filesystem.disabled: true}, when
         * this option sets {@code filesystem} or any {@code credentials.files}
         * entry but not {@code filesystem.disabled}; and
         * {@code network.httpProxyPort} or {@code network.socksProxyPort}, when
         * this option sets {@code network.allowedDomains} (even an empty list),
         * a non-empty {@code network.deniedDomains} or
         * {@code network.strictAllowlist(true)}, but not that port.
         *
         * <p>With this option set, {@code extraArgs.get("settings")} is used in
         * place of {@code settings} when {@code settings} is unset, and is never
         * sent as a second {@code --settings} flag, which would replace the
         * merged value.
         *
         * @param sandbox the sandbox settings
         * @return this builder
         */
        public Builder sandbox(SandboxSettings sandbox) {
            this.sandbox = sandbox;
            return this;
        }

        /**
         * Sets the plugin configurations.
         *
         * @param plugins list of plugin configs
         * @return this builder
         */
        public Builder plugins(List<SdkPluginConfig> plugins) {
            this.plugins = plugins;
            return this;
        }

        /**
         * Sets the output format for structured outputs.
         *
         * @param outputFormat the output format configuration
         * @return this builder
         */
        public Builder outputFormat(Map<String, Object> outputFormat) {
            this.outputFormat = outputFormat;
            return this;
        }

        public Builder enableFileCheckpointing(boolean enableFileCheckpointing) {
            this.enableFileCheckpointing = enableFileCheckpointing;
            return this;
        }

        /**
         * Sets the task budget configuration.
         *
         * @param taskBudget the task budget
         * @return this builder
         */
        public Builder taskBudget(TaskBudget taskBudget) {
            this.taskBudget = taskBudget;
            return this;
        }

        /**
         * Sets the session store for transcript mirroring.
         *
         * <p>When set, every transcript line written locally is also passed
         * to {@code sessionStore.append()}, and {@code resume} can
         * materialize from the store when the local file is absent.
         *
         * <p>A slow store delays each {@code ResultMessage}, not the rest of
         * the session: the result is delivered only once the pending entries
         * of its turn have been appended (or the append failed and was
         * reported as a {@code MirrorErrorMessage}, which arrives first), a
         * wait bounded by three times the per-append timeout plus backoff,
         * 181 s by default. Messages that follow the result are held behind
         * it, in order. Meanwhile the SDK keeps reading from the CLI, so a
         * control call such as {@code interrupt()}, {@code setModel()} or
         * {@code getMcpStatus()} is answered promptly, and permission, hook
         * and SDK MCP requests are served. A {@code canUseTool} or hook
         * callback for the next turn can therefore run while this turn's
         * {@code ResultMessage}, and the next turn's own {@code tool_use}
         * message, are still held: before the consumer has seen the messages
         * that led to it. Held messages count toward
         * {@link #maxMsgQSize(int)}, so a hung store stops the reading at
         * that limit (at four times it while a control call waits for its
         * response) instead of buffering without bound. {@code close()}
         * waits up to the same bound for the final flush, and drops what is
         * still held.
         *
         * @param sessionStore the session store, or {@code null} to disable mirroring
         * @return this builder
         */
        public Builder sessionStore(@Nullable SessionStore sessionStore) {
            this.sessionStore = sessionStore;
            return this;
        }

        /**
         * Sets when transcript-mirror entries are flushed to
         * {@code sessionStore}.
         *
         * <p>{@link SessionStoreFlushMode#BATCHED} (default) coalesces entries
         * and flushes once per turn or on buffer overflow.
         * {@link SessionStoreFlushMode#EAGER} schedules a background flush
         * after every frame for near-real-time delivery. Ignored when
         * {@link #sessionStore} is unset.
         *
         * @param sessionStoreFlush the flush mode (must not be null)
         * @return this builder
         */
        public Builder sessionStoreFlush(SessionStoreFlushMode sessionStoreFlush) {
            if (sessionStoreFlush == null) {
                throw new IllegalArgumentException("sessionStoreFlush must not be null");
            }
            this.sessionStoreFlush = sessionStoreFlush;
            return this;
        }

        /**
         * Sets the timeout for {@code sessionStore.load()} /
         * {@code listSubkeys()} calls during resume materialization.
         *
         * @param loadTimeoutMs timeout in milliseconds (default 60000)
         * @return this builder
         */
        public Builder loadTimeoutMs(long loadTimeoutMs) {
            this.loadTimeoutMs = loadTimeoutMs;
            return this;
        }

        public ClaudeAgentOptions build() {
            return new ClaudeAgentOptions(this);
        }

    }

}
