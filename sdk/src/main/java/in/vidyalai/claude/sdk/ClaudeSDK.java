package in.vidyalai.claude.sdk;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;

import in.vidyalai.claude.sdk.exceptions.ClaudeSDKException;
import in.vidyalai.claude.sdk.exceptions.QueryFailedException;
import in.vidyalai.claude.sdk.internal.CanUseToolConfig;
import in.vidyalai.claude.sdk.internal.McpServers;
import in.vidyalai.claude.sdk.internal.QueryHandler;
import in.vidyalai.claude.sdk.internal.SdkVersion;
import in.vidyalai.claude.sdk.internal.SessionImport;
import in.vidyalai.claude.sdk.internal.SessionMutations;
import in.vidyalai.claude.sdk.internal.SessionStores;
import in.vidyalai.claude.sdk.internal.Sessions;
import in.vidyalai.claude.sdk.internal.Threads;
import in.vidyalai.claude.sdk.internal.TranscriptMirrorBatcher;
import in.vidyalai.claude.sdk.internal.transport.SubprocessCLITransport;
import in.vidyalai.claude.sdk.mcp.McpMessageHandler;
import in.vidyalai.claude.sdk.mcp.SdkMcpServer;
import in.vidyalai.claude.sdk.mcp.SdkMcpTool;
import in.vidyalai.claude.sdk.transport.Transport;
import in.vidyalai.claude.sdk.types.config.SystemPromptCustom;
import in.vidyalai.claude.sdk.types.config.SystemPromptPreset;
import in.vidyalai.claude.sdk.types.mcp.McpSdkServerConfig;
import in.vidyalai.claude.sdk.types.message.AssistantMessage;
import in.vidyalai.claude.sdk.types.message.ForkSessionResult;
import in.vidyalai.claude.sdk.types.message.Message;
import in.vidyalai.claude.sdk.types.message.ResultMessage;
import in.vidyalai.claude.sdk.types.message.SDKSessionInfo;
import in.vidyalai.claude.sdk.types.message.SessionMessage;
import in.vidyalai.claude.sdk.types.session.SessionStore;

/**
 * Main facade for the Claude Agent SDK.
 * Query Claude Code for one-shot or unidirectional streaming interactions.
 * 
 * This provides a way for simple, stateless queries where you don't need
 * bidirectional communication or conversation management. For interactive,
 * stateful conversations, use {@link ClaudeSDKClient} instead.
 * 
 * Key differences from ClaudeSDKClient:
 * - **Unidirectional**: Send all messages upfront, receive all responses
 * - **Stateless**: Each query is independent, no conversation state
 * - **Simple**: Fire-and-forget style, no connection management
 * - **No interrupts**: Cannot interrupt or send follow-up messages
 * 
 * When to use query():
 * - Simple one-off questions ("What is 2+2?")
 * - Batch processing of independent prompts
 * - Code generation or analysis tasks
 * - Automated scripts and CI/CD pipelines
 * - When you know all inputs upfront
 * 
 * When to use ClaudeSDKClient:
 * - Interactive conversations with follow-ups
 * - Chat applications or REPL-like interfaces
 * - When you need to send messages based on responses
 * - When you need interrupt capabilities
 * - Long-running sessions with state
 *
 * <p>
 * This class also provides static factory methods for common use cases:
 *
 * <h2>One-shot Query</h2>
 * 
 * <pre>{@code
 * var options = ClaudeAgentOptions.builder()
 *         .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
 *         .maxTurns(1)
 *         .build();
 *
 * List<Message> messages = ClaudeSDK.query("What is 2+2?", options);
 * for (Message msg : messages) {
 *     if (msg instanceof AssistantMessage assistant) {
 *         System.out.println(assistant.getTextContent());
 *     }
 * }
 * }</pre>
 *
 * <h2>Interactive Client</h2>
 * 
 * <pre>{@code
 * try (var client = ClaudeSDK.createClient(options)) {
 *     client.connect();
 *     client.sendMessage("Hello!");
 *     for (Message msg : client.receiveResponse()) {
 *         // Process messages
 *     }
 * }
 * }</pre>
 *
 * @see ClaudeSDKClient
 * @see ClaudeAgentOptions
 */
public final class ClaudeSDK {

    private ClaudeSDK() {
        // Utility class
    }

    /**
     * Executes a one-shot query and returns all messages.
     *
     * <p>
     * This is the simplest way to interact with Claude for single-turn
     * queries where you don't need interactive conversation.
     *
     * <p>
     * This method uses a unified implementation with QueryHandler,
     * ensuring consistent behavior with streaming queries and proper support
     * for hooks and SDK MCP servers.
     *
     * <pre>{@code
     * var options = ClaudeAgentOptions.builder()
     *         .permissionMode(PermissionMode.BYPASS_PERMISSIONS)
     *         .maxTurns(1)
     *         .build();
     *
     * List<Message> messages = ClaudeSDK.query("What is 2+2?", options);
     * }</pre>
     *
     * <p>
     * If the calling thread is interrupted while it waits for messages, the
     * query stops and throws a {@link QueryFailedException} carrying the
     * messages received so far (its cause is a {@code ClaudeSDKException}
     * caused by the {@link InterruptedException}), with the interrupt flag
     * restored. The CLI is still shut down gracefully first.
     *
     * @param prompt  the prompt to send
     * @param options the agent options
     * @return list of all messages received
     * @throws IllegalArgumentException if both canUseTool and
     *                                  permissionPromptToolName are set
     * @throws QueryFailedException     if the run ends in an error, or the
     *                                  calling thread is interrupted
     */
    public static List<Message> query(String prompt, ClaudeAgentOptions options) {
        return query(prompt, options, null);
    }

    /**
     * Executes a one-shot query and returns all messages.
     *
     * <p>
     * If {@code transport} is non-null it is used instead of the default
     * subprocess transport: the SDK calls its {@code connect()}, delivers the
     * prompt over {@code write()}, and sends hooks, agents, and the other
     * initialize-request settings through the control protocol. Command-line
     * options in {@code options} (model, cwd, permission mode, tools, and the
     * other fields the subprocess transport turns into CLI flags) are not
     * applied to a custom transport, and store-backed session resume is
     * skipped.
     *
     * @param prompt    the prompt to send
     * @param options   the agent options
     * @param transport custom transport implementation, or null for the default
     *                  subprocess transport
     * @return list of all messages received
     * @throws IllegalArgumentException if both canUseTool and
     *                                  permissionPromptToolName are set
     */
    public static List<Message> query(String prompt, ClaudeAgentOptions options, Transport transport) {
        return queryInternal(stringPromptMessages(prompt).iterator(), options, transport, SubprocessCLITransport::new);
    }

    /**
     * The one user message a string prompt is sent as, with an explicit
     * {@code parent_tool_use_id: null} as the Python SDK sends it.
     */
    static List<Map<String, Object>> stringPromptMessages(@Nullable String prompt) {
        Map<String, Object> content = new java.util.LinkedHashMap<>();
        content.put("role", "user");
        content.put("content", (prompt == null) ? "" : prompt);
        Map<String, Object> message = new java.util.LinkedHashMap<>();
        message.put("type", "user");
        message.put("session_id", "");
        message.put("message", content);
        message.put("parent_tool_use_id", null);
        return List.of(message);
    }

    /**
     * Executes a one-shot query with default options.
     *
     * @param prompt the prompt to send
     * @return list of all messages received
     */
    public static List<Message> query(String prompt) {
        return query(prompt, ClaudeAgentOptions.defaults(), null);
    }

    /**
     * Executes a streaming query that sends multiple messages to Claude.
     *
     * <p>
     * This method allows sending a stream of messages to Claude, enabling
     * more complex interactions like multi-turn conversations in a single query.
     *
     * <p>
     * Each message in the iterator should have the structure:
     * 
     * <pre>{@code
     * {
     *     "type": "user",
     *     "session_id": "default",
     *     "message": {"role": "user", "content": "..."}
     * }
     * }</pre>
     *
     * <pre>{@code
     * var messages = List.of(
     *         Map.of("type", "user", "session_id", "default",
     *                 "message", Map.of("role", "user", "content", "First message")),
     *         Map.of("type", "user", "session_id", "default",
     *                 "message", Map.of("role", "user", "content", "Follow-up")));
     *
     * List<Message> responses = ClaudeSDK.query(messages.iterator(), options);
     * }</pre>
     *
     * @param messageStream an iterator of message dictionaries
     * @param options       the agent options
     * @return list of all messages received
     */
    public static List<Message> query(Iterator<Map<String, Object>> messageStream, ClaudeAgentOptions options) {
        return query(messageStream, options, null);
    }

    /**
     * Executes a streaming query that sends multiple messages to Claude.
     *
     * @param messageStream an iterator of message dictionaries
     * @param options       the agent options
     * @param transport     custom transport implementation
     * @return list of all messages received
     */
    public static List<Message> query(Iterator<Map<String, Object>> messageStream, ClaudeAgentOptions options,
            Transport transport) {
        return queryInternal(messageStream, options, transport, SubprocessCLITransport::new);
    }

    /**
     * A streaming query whose default transport is built by
     * {@code transportFactory}. Package-private: a test seam, so a scripted
     * transport can stand in while store-backed resume still runs.
     */
    static List<Message> queryWithTransportFactory(Iterator<Map<String, Object>> messageStream, ClaudeAgentOptions options,
            java.util.function.Function<ClaudeAgentOptions, Transport> transportFactory) {
        return queryInternal(messageStream, options, null, transportFactory);
    }

    private static List<Message> queryInternal(Iterator<Map<String, Object>> messageStream, ClaudeAgentOptions options,
            @Nullable Transport customTransport, java.util.function.Function<ClaudeAgentOptions, Transport> transportFactory) {
        // Validate and configure options
        ClaudeAgentOptions effectiveOptions = CanUseToolConfig.configureCanUseTool(options);

        // Fail fast on invalid sessionStore option combinations.
        in.vidyalai.claude.sdk.internal.SessionStoreValidation.validate(effectiveOptions);

        // Materialize a SessionStore-backed resume so the subprocess can resume
        // from the temp CLAUDE_CONFIG_DIR. Skipped when a custom transport was
        // supplied (the materialized options would never reach the transport).
        in.vidyalai.claude.sdk.internal.SessionResume.MaterializedResume materialized = null;
        if (customTransport == null) {
            try {
                materialized = in.vidyalai.claude.sdk.internal.SessionResume.materializeResumeSession(effectiveOptions);
            } catch (java.io.IOException e) {
                throw new RuntimeException(
                        "Failed to materialize session from session store: " + e.getMessage(), e);
            }
            if (materialized != null) {
                effectiveOptions = in.vidyalai.claude.sdk.internal.SessionResume.applyMaterializedOptions(
                        effectiveOptions, materialized);
            }
        }

        List<Message> messages = new ArrayList<>();
        Transport transport = customTransport;
        QueryHandler queryHandler = null;
        ExecutorService streamingExecutor = null;
        try {
            // Built inside the try, so a failure to build it (a missing CLI
            // throws CLINotFoundException here) still removes the temp
            // CLAUDE_CONFIG_DIR below.
            if (transport == null) {
                transport = transportFactory.apply(effectiveOptions);
            }
            transport.connect();

            // Calculate initialize timeout
            long timeoutMs = Long.parseLong(System.getenv().getOrDefault("CLAUDE_CODE_STREAM_CLOSE_TIMEOUT", "60000"));
            Duration initializeTimeout = Duration.ofMillis(Math.max(timeoutMs, 60000));

            // Extract SDK MCP servers
            Map<String, McpMessageHandler> sdkMcpServers = McpServers.extract(effectiveOptions);

            // Extract exclude_dynamic_sections from preset system prompt
            Boolean excludeDynamicSections = extractExcludeDynamicSections(effectiveOptions);

            // Create QueryHandler for bidirectional control protocol
            @SuppressWarnings("resource")
            QueryHandler qh = new QueryHandler(
                    transport,
                    true,
                    effectiveOptions.canUseTool(),
                    effectiveOptions.hooks(),
                    sdkMcpServers,
                    effectiveOptions.agents(), // Agents sent via initialize request (no CLI flag)
                    excludeDynamicSections,
                    extractSystemPromptSnapshot(effectiveOptions),
                    effectiveOptions.skills(),
                    effectiveOptions.forwardSubagentText(),
                    effectiveOptions.askWhenAutoModeCannotCheck(),
                    effectiveOptions.verbatimPrompts(),
                    QueryHandler.runEndCeilingMs(effectiveOptions.env()),
                    false, // query() ignores waitForBackgroundAgents
                    initializeTimeout,
                    effectiveOptions.maxMsgQSize());

            // Wire SessionStore mirror batcher BEFORE starting the read loop
            // so we don't miss any transcript_mirror frames the CLI emits
            // immediately on init.
            if (effectiveOptions.sessionStore() != null) {
                final QueryHandler finalQh = qh;
                in.vidyalai.claude.sdk.internal.TranscriptMirrorBatcher batcher =
                        in.vidyalai.claude.sdk.internal.SessionResume.buildMirrorBatcher(
                                effectiveOptions.sessionStore(),
                                materialized,
                                effectiveOptions.env(),
                                finalQh::reportMirrorError,
                                effectiveOptions.sessionStoreFlush());
                qh.setTranscriptMirrorBatcher(batcher);
            }

            // Start reader thread and initialize
            queryHandler = qh;
            queryHandler.start();
            queryHandler.initialize();

            // Create executor service for streaming input with named virtual threads
            streamingExecutor = Threads.newSingleThreadExecutor("ClaudeSDK-Streaming-");

            // Stream input messages in background
            streamingExecutor.submit(() -> qh.streamInput(messageStream));

            // Collect all response messages.
            //
            // A run that ends in an error result (error_max_turns,
            // error_max_budget_usd, a refused resume, ...) delivers its
            // messages first and only then raises, so the collected list is
            // usually a complete turn. Rethrowing bare would discard it and
            // leave the caller with only an error string, where a streaming
            // consumer — or Python's generator — would have seen every message
            // before the raise. Carry them on the exception instead.
            Iterator<Message> responseIterator = queryHandler.receiveMessages();
            try {
                while (responseIterator.hasNext()) {
                    messages.add(responseIterator.next());
                }
            } catch (QueryFailedException e) {
                throw e;
            } catch (ClaudeSDKException e) {
                throw new QueryFailedException(e.getMessage(), e, messages);
            }
        } finally {
            // Shutdown streaming executor
            if (streamingExecutor != null) {
                streamingExecutor.shutdown();
                try {
                    if (!streamingExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                        streamingExecutor.shutdownNow();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    streamingExecutor.shutdownNow();
                }
            }

            // Close QueryHandler (which closes the transport); a transport
            // that failed before the handler took it over is closed here.
            if (queryHandler != null) {
                queryHandler.close();
            } else if (transport != null) {
                try {
                    transport.close();
                } catch (RuntimeException e) {
                    // Already failing; the original error is the one to report.
                }
            }

            // Clean up materialized resume temp dir AFTER the subprocess and
            // reader have finished so we don't pull the rug out from under them.
            if (materialized != null) {
                materialized.cleanup();
            }
        }

        return messages;
    }

    /**
     * Executes a streaming query with default options.
     *
     * @param messageStream an iterator of message dictionaries
     * @return list of all messages received
     */
    public static List<Message> query(Iterator<Map<String, Object>> messageStream) {
        return query(messageStream, ClaudeAgentOptions.defaults(), null);
    }

    /**
     * Extracts exclude_dynamic_sections from a preset system prompt.
     */
    @Nullable
    private static Boolean extractExcludeDynamicSections(ClaudeAgentOptions options) {
        Object systemPrompt = options.systemPrompt();
        if (systemPrompt instanceof SystemPromptPreset preset) {
            return preset.excludeDynamicSections();
        }
        return null;
    }

    /**
     * Extracts {@code snapshot} from a preset or custom system prompt for the
     * initialize request (older CLIs ignore unknown initialize fields).
     *
     * @return the boolean value if set, or null
     */
    @Nullable
    private static Boolean extractSystemPromptSnapshot(ClaudeAgentOptions options) {
        Object systemPrompt = options.systemPrompt();
        if (systemPrompt instanceof SystemPromptPreset preset) {
            return preset.snapshot();
        }
        if (systemPrompt instanceof SystemPromptCustom custom) {
            return custom.snapshot();
        }
        return null;
    }

    /**
     * Executes a query and returns just the text content from assistant messages.
     *
     * <p>
     * This is a convenience method for simple use cases where you only need
     * the text response.
     *
     * @param prompt  the prompt to send
     * @param options the agent options
     * @return the combined text content from all assistant messages
     */
    public static String queryForText(String prompt, ClaudeAgentOptions options) {
        List<Message> messages = query(prompt, options);
        StringBuilder result = new StringBuilder();

        for (Message msg : messages) {
            if (msg instanceof AssistantMessage assistant) {
                String text = assistant.getTextContent();
                if (!text.isEmpty()) {
                    if (!result.isEmpty()) {
                        result.append("\n");
                    }
                    result.append(text);
                }
            }
        }

        return result.toString();
    }

    /**
     * Executes a query and returns the result message.
     *
     * @param prompt  the prompt to send
     * @param options the agent options
     * @return the result message, or null if not found
     */
    public static ResultMessage queryForResult(String prompt, ClaudeAgentOptions options) {
        List<Message> messages = query(prompt, options);

        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i) instanceof ResultMessage result) {
                return result;
            }
        }

        return null;
    }

    /**
     * Creates a new interactive client with the specified options.
     *
     * <p>
     * Remember to close the client when done:
     * 
     * <pre>{@code
     * try (var client = ClaudeSDK.createClient(options)) {
     *     client.connect();
     *     // Use client...
     * }
     * }</pre>
     *
     * @param options the agent options
     * @return a new client instance
     */
    public static ClaudeSDKClient createClient(ClaudeAgentOptions options) {
        return new ClaudeSDKClient(options);
    }

    /**
     * Creates a new interactive client with default options.
     *
     * @return a new client instance
     */
    public static ClaudeSDKClient createClient() {
        return new ClaudeSDKClient();
    }

    /**
     * Creates an in-process MCP server with the specified tools.
     *
     * <p>
     * Unlike external MCP servers that run as separate processes, SDK MCP servers
     * run directly in your application's process. This provides:
     * <ul>
     * <li>Better performance (no IPC overhead)</li>
     * <li>Simpler deployment (single process)</li>
     * <li>Easier debugging (same process)</li>
     * <li>Direct access to your application's state</li>
     * </ul>
     *
     * <pre>{@code
     * SdkMcpTool<Map<String, Object>> greet = SdkMcpTool.create(
     *         "greet", "Greet a user",
     *         Map.of("type", "object", "properties", Map.of("name", Map.of("type", "string"))),
     *         args -> CompletableFuture.completedFuture(ToolResult.text("Hello, " + args.get("name") + "!")));
     *
     * McpSdkServerConfig server = ClaudeSDK.createSdkMcpServer("myserver", List.of(greet));
     *
     * var options = ClaudeAgentOptions.builder()
     *         .mcpServers(Map.of("myserver", server))
     *         .build();
     * }</pre>
     *
     * @param name  unique identifier for the server
     * @param tools list of tools to register
     * @return an McpSdkServerConfig for use with ClaudeAgentOptions
     */
    public static McpSdkServerConfig createSdkMcpServer(String name, List<SdkMcpTool<?>> tools) {
        return createSdkMcpServer(name, "1.0.0", tools);
    }

    /**
     * Creates an in-process MCP server with the specified tools and version.
     *
     * @param name    unique identifier for the server
     * @param version server version string
     * @param tools   list of tools to register
     * @return an McpSdkServerConfig for use with ClaudeAgentOptions
     */
    public static McpSdkServerConfig createSdkMcpServer(String name, String version, List<SdkMcpTool<?>> tools) {
        SdkMcpServer server = SdkMcpServer.create(name, version, tools);
        return server.toConfig();
    }

    /**
     * Creates an in-process MCP server from methods annotated with {@code @Tool}.
     *
     * <pre>{@code
     * public class MyTools {
     *     @Tool(name = "greet", description = "Greet a user")
     *     public ToolResult greet(Map<String, Object> args) {
     *         return ToolResult.text("Hello, " + args.get("name") + "!");
     *     }
     * }
     *
     * MyTools tools = new MyTools();
     * McpSdkServerConfig server = ClaudeSDK.createSdkMcpServer("myserver", tools);
     * }</pre>
     *
     * @param name     unique identifier for the server
     * @param instance object containing @Tool annotated methods
     * @return an McpSdkServerConfig for use with ClaudeAgentOptions
     */
    public static McpSdkServerConfig createSdkMcpServer(String name, Object instance) {
        SdkMcpServer server = SdkMcpServer.fromAnnotatedMethods(name, instance);
        return server.toConfig();
    }

    /**
     * Lists all sessions across all projects, sorted by most-recently-modified
     * first.
     *
     * <p>
     * Reads session metadata from {@code ~/.claude/projects/} without fully
     * parsing JSONL files — only the first and last 64 KB are read per file.
     *
     * @return session list sorted by last-modified descending
     */
    public static List<SDKSessionInfo> listSessions() {
        return Sessions.listSessions(null, null, false);
    }

    /**
     * Lists sessions for a specific project directory and its git worktrees.
     *
     * <p>
     * The directory is canonicalized (symlinks resolved, NFC-normalized)
     * before it is matched against the project directories. When it is inside
     * a git repository with more than one worktree, sessions from every
     * worktree are included, as with
     * {@code listSessions(directory, null, true)}. Pass {@code false} for
     * {@code includeWorktrees} to read only this directory's sessions.
     *
     * @param directory the project working directory to filter by
     * @return session list sorted by last-modified descending
     */
    public static List<SDKSessionInfo> listSessions(Path directory) {
        return Sessions.listSessions(directory.toString(), null, true);
    }

    /**
     * Lists sessions with full control over filtering and limits.
     *
     * @param directory        project working directory to filter by (null = all
     *                         projects)
     * @param limit            maximum sessions to return (null = no limit)
     * @param includeWorktrees whether to include git worktree directories
     * @return session list sorted by last-modified descending
     */
    public static List<SDKSessionInfo> listSessions(
            Path directory, Integer limit, boolean includeWorktrees) {
        return Sessions.listSessions(
                directory != null ? directory.toString() : null,
                limit,
                includeWorktrees);
    }

    /**
     * Lists sessions with full control over filtering, limits, and pagination.
     *
     * <p>
     * Use {@code limit} and {@code offset} for pagination:
     *
     * <pre>{@code
     * List<SDKSessionInfo> page1 = ClaudeSDK.listSessions(dir, 50, 0, true);
     * List<SDKSessionInfo> page2 = ClaudeSDK.listSessions(dir, 50, 50, true);
     * }</pre>
     *
     * @param directory        project working directory to filter by (null = all
     *                         projects)
     * @param limit            maximum sessions to return (null = no limit)
     * @param offset           number of sessions to skip from the start of the
     *                         sorted result set (for pagination)
     * @param includeWorktrees whether to include git worktree directories
     * @return session list sorted by last-modified descending
     */
    public static List<SDKSessionInfo> listSessions(
            Path directory, Integer limit, int offset, boolean includeWorktrees) {
        return Sessions.listSessions(
                directory != null ? directory.toString() : null,
                limit,
                offset,
                includeWorktrees);
    }

    /**
     * Reads metadata for a single session by ID.
     *
     * <p>
     * Searches all project directories under {@code ~/.claude/projects/}.
     * No O(n) directory scan per project — reads only the target session file.
     *
     * @param sessionId UUID of the session to look up
     * @return {@code SDKSessionInfo} for the session, or null if not found
     */
    @Nullable
    public static SDKSessionInfo getSessionInfo(String sessionId) {
        return Sessions.getSessionInfo(sessionId, null);
    }

    /**
     * Reads metadata for a single session by ID within a specific project.
     *
     * @param sessionId UUID of the session to look up
     * @param directory project working directory to search in
     * @return {@code SDKSessionInfo} for the session, or null if not found
     */
    @Nullable
    public static SDKSessionInfo getSessionInfo(String sessionId, Path directory) {
        return Sessions.getSessionInfo(
                sessionId, directory != null ? directory.toString() : null);
    }

    /**
     * Returns the full conversation messages for a session.
     *
     * <p>
     * Searches all project directories under {@code ~/.claude/projects/}.
     *
     * @param sessionId UUID of the session
     * @return ordered list of visible conversation messages
     */
    public static List<SessionMessage> getSessionMessages(String sessionId) {
        return Sessions.getSessionMessages(sessionId, null, null, 0);
    }

    /**
     * Returns the conversation messages for a session in a specific project.
     *
     * @param sessionId UUID of the session
     * @param directory project working directory to search in
     * @return ordered list of visible conversation messages
     */
    public static List<SessionMessage> getSessionMessages(String sessionId, Path directory) {
        return Sessions.getSessionMessages(
                sessionId, directory != null ? directory.toString() : null, null, 0);
    }

    /**
     * Returns conversation messages with full control over filtering.
     *
     * @param sessionId UUID of the session
     * @param directory project working directory to search in (null = all projects)
     * @param limit     maximum messages to return (null = no limit)
     * @param offset    number of messages to skip from the start
     * @return ordered list of visible conversation messages
     */
    public static List<SessionMessage> getSessionMessages(
            String sessionId, Path directory, Integer limit, int offset) {
        return Sessions.getSessionMessages(
                sessionId,
                directory != null ? directory.toString() : null,
                limit,
                offset);
    }

    /**
     * Lists subagent IDs for a given session by scanning the session's
     * subagents directory under {@code ~/.claude/projects/}.
     *
     * @param sessionId UUID of the parent session
     * @return list of subagent IDs; empty when the session is not found or
     *         has no subagents
     */
    public static List<String> listSubagents(String sessionId) {
        return Sessions.listSubagents(sessionId, null);
    }

    /**
     * Lists subagent IDs for a given session in a specific project directory.
     *
     * @param sessionId UUID of the parent session
     * @param directory project working directory to find the session in
     * @return list of subagent IDs; empty when the session is not found or
     *         has no subagents
     */
    public static List<String> listSubagents(String sessionId, Path directory) {
        return Sessions.listSubagents(
                sessionId, directory != null ? directory.toString() : null);
    }

    /**
     * Reads a subagent's conversation messages from its JSONL transcript
     * file.
     *
     * @param sessionId UUID of the parent session
     * @param agentId   ID of the subagent (as returned by
     *                  {@link #listSubagents(String)})
     * @return ordered list of subagent user/assistant messages; empty when
     *         the session or subagent is not found
     */
    public static List<SessionMessage> getSubagentMessages(String sessionId, String agentId) {
        return Sessions.getSubagentMessages(sessionId, agentId, null, null, 0);
    }

    /**
     * Reads a subagent's conversation messages within a specific project.
     *
     * @param sessionId UUID of the parent session
     * @param agentId   ID of the subagent
     * @param directory project working directory to find the session in
     * @return ordered list of subagent user/assistant messages
     */
    public static List<SessionMessage> getSubagentMessages(
            String sessionId, String agentId, Path directory) {
        return Sessions.getSubagentMessages(
                sessionId, agentId,
                directory != null ? directory.toString() : null,
                null, 0);
    }

    /**
     * Reads subagent messages with full control over filtering and pagination.
     *
     * @param sessionId UUID of the parent session
     * @param agentId   ID of the subagent
     * @param directory project working directory to find the session in (null = all projects)
     * @param limit     maximum messages to return (null = no limit)
     * @param offset    number of messages to skip from the start
     * @return ordered list of subagent user/assistant messages
     */
    public static List<SessionMessage> getSubagentMessages(
            String sessionId,
            String agentId,
            @Nullable Path directory,
            @Nullable Integer limit,
            int offset) {
        return Sessions.getSubagentMessages(
                sessionId, agentId,
                directory != null ? directory.toString() : null,
                limit, offset);
    }

    /**
     * Rename a session by appending a custom-title entry to its JSONL file.
     *
     * <p>
     * {@code listSessions} reads the LAST custom-title from the file tail, so
     * repeated calls are safe — the most recent wins.
     *
     * @param sessionId the UUID of the session to rename
     * @param title     new session title. Leading/trailing whitespace is stripped.
     *                  Must be non-empty after stripping.
     * @throws IllegalArgumentException      if {@code sessionId} is not a valid
     *                                       UUID or
     *                                       title is empty.
     * @throws java.io.FileNotFoundException if the session file cannot be found.
     * @throws java.io.IOException           if the write fails.
     */
    public static void renameSession(String sessionId, String title) throws java.io.IOException {
        SessionMutations.renameSession(sessionId, title, null);
    }

    /**
     * Rename a session within a specific project directory.
     *
     * @param sessionId the UUID of the session to rename
     * @param title     new session title. Must be non-empty after stripping.
     * @param directory project directory path (same semantics as
     *                  {@link #listSessions(Path)})
     * @throws IllegalArgumentException      if {@code sessionId} is invalid or
     *                                       title is empty.
     * @throws java.io.FileNotFoundException if the session file cannot be found.
     * @throws java.io.IOException           if the write fails.
     */
    public static void renameSession(String sessionId, String title, Path directory) throws java.io.IOException {
        SessionMutations.renameSession(sessionId, title, directory != null ? directory.toString() : null);
    }

    /**
     * Tag a session. Pass {@code null} to clear the tag.
     *
     * <p>
     * Tags are Unicode-sanitized before storing for CLI filter compatibility.
     * Passing {@code null} clears the tag.
     *
     * @param sessionId the UUID of the session to tag
     * @param tag       tag string, or {@code null} to clear. Must be non-empty
     *                  after
     *                  sanitization (unless {@code null}).
     * @throws IllegalArgumentException      if {@code sessionId} is invalid or tag
     *                                       is
     *                                       empty after sanitization.
     * @throws java.io.FileNotFoundException if the session file cannot be found.
     * @throws java.io.IOException           if the write fails.
     */
    public static void tagSession(String sessionId, @Nullable String tag) throws java.io.IOException {
        SessionMutations.tagSession(sessionId, tag, null);
    }

    /**
     * Tag a session within a specific project directory. Pass {@code null} to
     * clear.
     *
     * @param sessionId the UUID of the session to tag
     * @param tag       tag string, or {@code null} to clear
     * @param directory project directory path
     * @throws IllegalArgumentException      if {@code sessionId} is invalid or tag
     *                                       is empty.
     * @throws java.io.FileNotFoundException if the session file cannot be found.
     * @throws java.io.IOException           if the write fails.
     */
    public static void tagSession(String sessionId, @Nullable String tag, Path directory) throws java.io.IOException {
        SessionMutations.tagSession(sessionId, tag, directory != null ? directory.toString() : null);
    }

    /**
     * Delete a session by removing its JSONL file.
     *
     * <p>
     * This is a hard delete — the file is removed permanently. For soft-delete
     * semantics, use {@code tagSession(id, "__hidden")} and filter on listing
     * instead.
     *
     * @param sessionId the UUID of the session to delete
     * @throws IllegalArgumentException      if {@code sessionId} is not a valid
     *                                       UUID.
     * @throws java.io.FileNotFoundException if the session file cannot be found.
     * @throws java.io.IOException           if the delete fails.
     */
    public static void deleteSession(String sessionId) throws java.io.IOException {
        SessionMutations.deleteSession(sessionId, null);
    }

    /**
     * Delete a session within a specific project directory.
     *
     * @param sessionId the UUID of the session to delete
     * @param directory project directory path
     * @throws IllegalArgumentException      if {@code sessionId} is not a valid
     *                                       UUID.
     * @throws java.io.FileNotFoundException if the session file cannot be found.
     * @throws java.io.IOException           if the delete fails.
     */
    public static void deleteSession(String sessionId, Path directory) throws java.io.IOException {
        SessionMutations.deleteSession(sessionId, directory != null ? directory.toString() : null);
    }

    /**
     * Fork a session into a new branch with fresh UUIDs.
     *
     * <p>
     * Copies transcript messages from the source session into a new session
     * file, remapping every message UUID and preserving the {@code parentUuid}
     * chain. Forked sessions start without undo history.
     *
     * @param sessionId the UUID of the source session to fork
     * @return {@link ForkSessionResult} with the new session's UUID
     * @throws IllegalArgumentException      if {@code sessionId} is not a valid
     *                                       UUID.
     * @throws java.io.FileNotFoundException if the source session cannot be
     *                                       found.
     * @throws java.io.IOException           if the read or write fails.
     */
    public static ForkSessionResult forkSession(String sessionId) throws java.io.IOException {
        return SessionMutations.forkSession(sessionId, null, null, null);
    }

    /**
     * Fork a session within a specific project directory.
     *
     * @param sessionId the UUID of the source session to fork
     * @param directory project directory path
     * @return {@link ForkSessionResult} with the new session's UUID
     * @throws IllegalArgumentException      if {@code sessionId} is not a valid
     *                                       UUID.
     * @throws java.io.FileNotFoundException if the source session cannot be
     *                                       found.
     * @throws java.io.IOException           if the read or write fails.
     */
    public static ForkSessionResult forkSession(String sessionId, Path directory) throws java.io.IOException {
        return SessionMutations.forkSession(sessionId, directory != null ? directory.toString() : null, null, null);
    }

    /**
     * Fork a session with full control over branching and titling.
     *
     * <pre>{@code
     * // Fork from a specific point in the conversation
     * ForkSessionResult result = ClaudeSDK.forkSession(
     *         sessionId,
     *         directory,
     *         upToMessageId,    // null for full copy
     *         "My Fork Title"); // null for auto-derived title
     * }</pre>
     *
     * @param sessionId     the UUID of the source session to fork
     * @param directory     project directory path (null = search all projects)
     * @param upToMessageId slice transcript up to this message UUID (inclusive),
     *                      or null to copy the full transcript
     * @param title         custom title for the fork, or null to auto-derive
     *                      from the original title + " (fork)"
     * @return {@link ForkSessionResult} with the new session's UUID
     * @throws IllegalArgumentException      if {@code sessionId} or
     *                                       {@code upToMessageId} is not a
     *                                       valid UUID.
     * @throws java.io.FileNotFoundException if the source session cannot be
     *                                       found.
     * @throws java.io.IOException           if the read or write fails.
     */
    public static ForkSessionResult forkSession(String sessionId, @Nullable Path directory,
            @Nullable String upToMessageId, @Nullable String title) throws java.io.IOException {
        return SessionMutations.forkSession(sessionId,
                directory != null ? directory.toString() : null,
                upToMessageId, title);
    }

    // -------------------------------------------------------------------------
    // SessionStore-backed APIs
    // -------------------------------------------------------------------------

    /**
     * Compute the {@link SessionStore} {@code projectKey} for a directory.
     *
     * <p>Defaults to the current working directory. Uses the same realpath +
     * NFC normalization + djb2-hashed sanitization the CLI uses for project
     * directory names, so keys match between local-disk transcripts and
     * store-mirrored transcripts.
     */
    public static String projectKeyForDirectory(@Nullable Path directory) {
        return SessionStores.projectKeyForDirectory(
                directory != null ? directory.toString() : null);
    }

    /**
     * List sessions from a {@link SessionStore} (synchronous).
     *
     * @param sessionStore the store to read from. Must implement at least one
     *                     of {@code listSessionSummaries()} or {@code listSessions()}.
     * @param directory    project directory used to compute the {@code projectKey}.
     *                     When null, defaults to the current working directory.
     * @param limit        maximum number of sessions to return (null = no limit)
     * @param offset       number of sessions to skip from the start of the
     *                     sorted result set
     * @return list of {@link SDKSessionInfo} sorted by {@code lastModified}
     *         descending
     */
    public static List<SDKSessionInfo> listSessionsFromStore(
            SessionStore sessionStore, @Nullable Path directory,
            @Nullable Integer limit, int offset) {
        return SessionStores.listSessionsFromStore(sessionStore,
                directory != null ? directory.toString() : null, limit, offset);
    }

    /**
     * Read metadata for a single session from a {@link SessionStore}.
     */
    @Nullable
    public static SDKSessionInfo getSessionInfoFromStore(
            SessionStore sessionStore, String sessionId, @Nullable Path directory) {
        return SessionStores.getSessionInfoFromStore(sessionStore, sessionId,
                directory != null ? directory.toString() : null);
    }

    /**
     * Read a session's conversation messages from a {@link SessionStore}.
     */
    public static List<SessionMessage> getSessionMessagesFromStore(
            SessionStore sessionStore, String sessionId, @Nullable Path directory,
            @Nullable Integer limit, int offset) {
        return SessionStores.getSessionMessagesFromStore(sessionStore, sessionId,
                directory != null ? directory.toString() : null, limit, offset);
    }

    /**
     * List subagent IDs for a session from a {@link SessionStore}.
     */
    public static List<String> listSubagentsFromStore(
            SessionStore sessionStore, String sessionId, @Nullable Path directory) {
        return SessionStores.listSubagentsFromStore(sessionStore, sessionId,
                directory != null ? directory.toString() : null);
    }

    /**
     * Read a subagent's conversation messages from a {@link SessionStore}.
     */
    public static List<SessionMessage> getSubagentMessagesFromStore(
            SessionStore sessionStore, String sessionId, String agentId,
            @Nullable Path directory, @Nullable Integer limit, int offset) {
        return SessionStores.getSubagentMessagesFromStore(sessionStore, sessionId,
                agentId, directory != null ? directory.toString() : null, limit, offset);
    }

    /**
     * Rename a session by appending a custom-title entry to a {@link SessionStore}.
     */
    public static void renameSessionViaStore(
            SessionStore sessionStore, String sessionId, String title,
            @Nullable Path directory) {
        SessionStores.renameSessionViaStore(sessionStore, sessionId, title,
                directory != null ? directory.toString() : null);
    }

    /**
     * Tag a session by appending a tag entry to a {@link SessionStore}. Pass
     * {@code null} for {@code tag} to clear the tag.
     */
    public static void tagSessionViaStore(
            SessionStore sessionStore, String sessionId, @Nullable String tag,
            @Nullable Path directory) {
        SessionStores.tagSessionViaStore(sessionStore, sessionId, tag,
                directory != null ? directory.toString() : null);
    }

    /**
     * Delete a session from a {@link SessionStore}. If the store does not
     * implement {@code delete()}, deletion is a no-op (appropriate for
     * WORM/append-only backends).
     */
    public static void deleteSessionViaStore(
            SessionStore sessionStore, String sessionId, @Nullable Path directory) {
        SessionStores.deleteSessionViaStore(sessionStore, sessionId,
                directory != null ? directory.toString() : null);
    }

    /**
     * Fork a session via a {@link SessionStore}.
     */
    public static ForkSessionResult forkSessionViaStore(
            SessionStore sessionStore, String sessionId, @Nullable Path directory,
            @Nullable String upToMessageId, @Nullable String title) throws java.io.IOException {
        return SessionStores.forkSessionViaStore(sessionStore, sessionId,
                directory != null ? directory.toString() : null,
                upToMessageId, title);
    }

    /**
     * Replay a local session transcript into a {@link SessionStore} (synchronous).
     *
     * <p>Streams the on-disk JSONL line-by-line and calls {@code store.append}
     * in batches. Useful for migrating existing local sessions to a remote
     * store, or for catching a store up after a {@code MirrorErrorMessage}
     * indicated a live-mirror gap.
     *
     * @param sessionId         UUID of the session to import
     * @param sessionStore      destination store
     * @param directory         project directory, or {@code null} to search all projects
     * @param includeSubagents  if {@code true}, also import subagent transcripts
     * @param batchSize         entries per {@code append()} call (default
     *                          {@link TranscriptMirrorBatcher#MAX_PENDING_ENTRIES})
     */
    public static void importSessionToStore(
            String sessionId, SessionStore sessionStore, @Nullable Path directory,
            boolean includeSubagents, int batchSize) throws java.io.IOException {
        SessionImport.importSessionToStore(sessionId, sessionStore,
                directory != null ? directory.toString() : null,
                includeSubagents, batchSize);
    }

    /**
     * Convenience overload — include subagents, default batch size.
     */
    public static void importSessionToStore(
            String sessionId, SessionStore sessionStore, @Nullable Path directory)
            throws java.io.IOException {
        SessionImport.importSessionToStore(sessionId, sessionStore,
                directory != null ? directory.toString() : null);
    }

    /**
     * Returns the SDK version.
     *
     * @return the version string
     */
    public static String getVersion() {
        return SdkVersion.VERSION;
    }

}
