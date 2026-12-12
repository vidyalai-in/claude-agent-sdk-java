package in.vidyalai.claude.sdk.internal;

import static in.vidyalai.claude.sdk.internal.PipeTransport.awaitUntil;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import in.vidyalai.claude.sdk.ClaudeAgentOptions;
import in.vidyalai.claude.sdk.ClaudeSDK;
import in.vidyalai.claude.sdk.ClaudeSDKClient;
import in.vidyalai.claude.sdk.internal.ForwardSubagentTextTest.RespondingTransport;
import in.vidyalai.claude.sdk.types.permission.PermissionResult;
import in.vidyalai.claude.sdk.types.permission.PermissionResultAllow;
import in.vidyalai.claude.sdk.types.permission.PermissionResultDeny;
import in.vidyalai.claude.sdk.types.permission.ToolPermissionContext;

/**
 * What the SDK sends for a {@code canUseTool} answer and on {@code initialize}.
 *
 * <ul>
 * <li>A deny with a blank message is sent with a sentence naming the tool
 * (Python SDK #1504, {@code tests/test_tool_callbacks.py}).</li>
 * <li>{@code askWhenAutoModeCannotCheck} rides on initialize, and
 * {@code auto_mode_unchecked} reaches the callback's context (Python SDK
 * #1626, {@code tests/test_query.py}, {@code tests/test_streaming_client.py},
 * {@code tests/test_tool_callbacks.py}).</li>
 * <li>{@code initialize} is the first line written to stdin for every prompt
 * form (Python SDK #1602, {@code tests/test_await_initialize.py}).</li>
 * </ul>
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
@SuppressWarnings({ "null", "unchecked" })
class PermissionAnswersAndInitializeTest {

    private static final long WAIT_SECONDS = 5;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String DEFAULT_DENY = "Permission to use DangerousTool has been denied.";

    private final List<QueryHandler> handlers = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (QueryHandler h : handlers) {
            h.close();
        }
    }

    /** Sends one can_use_tool request and returns the callback's answer as sent. */
    private Map<String, Object> answer(ClaudeAgentOptions.CanUseTool canUseTool, Map<String, Object> extraFields)
            throws Exception {
        PipeTransport transport = new PipeTransport();
        QueryHandler handler = new QueryHandler(transport, true, canUseTool,
                null, null, null, null, null, Duration.ofSeconds(10), null);
        handlers.add(handler);
        transport.connect();
        handler.start();

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("subtype", "can_use_tool");
        request.put("tool_name", "DangerousTool");
        request.put("input", Map.of("command", "rm -rf /"));
        request.put("permission_suggestions", List.of());
        request.put("tool_use_id", "toolu_01GHI789");
        request.putAll(extraFields);
        transport.push(Map.of("type", "control_request", "request_id", "test-deny-message", "request", request));

        awaitUntil("the answer", WAIT_SECONDS, () -> !transport.responsesTo("test-deny-message").isEmpty());
        List<Map<String, Object>> responses = transport.responsesTo("test-deny-message");
        assertThat(responses).hasSize(1);
        assertThat(responses.get(0)).containsEntry("subtype", "success");
        return (Map<String, Object>) responses.get(0).get("response");
    }

    private static Map<String, Object> wire(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    static Stream<Arguments> denials() {
        return Stream.of(
                Arguments.of("no-message", new PermissionResultDeny(),
                        wire("behavior", "deny", "message", DEFAULT_DENY)),
                Arguments.of("empty-message", new PermissionResultDeny(""),
                        wire("behavior", "deny", "message", DEFAULT_DENY)),
                Arguments.of("whitespace-message", new PermissionResultDeny(" \n"),
                        wire("behavior", "deny", "message", DEFAULT_DENY)),
                // Python's str.isspace() counts Unicode space separators, which
                // String.isBlank() does not.
                Arguments.of("nbsp-message", new PermissionResultDeny("  "),
                        wire("behavior", "deny", "message", DEFAULT_DENY)),
                Arguments.of("null-message", new PermissionResultDeny(null, false),
                        wire("behavior", "deny", "message", DEFAULT_DENY)),
                Arguments.of("own-message", new PermissionResultDeny("Not on this branch"),
                        wire("behavior", "deny", "message", "Not on this branch")),
                Arguments.of("interrupt-no-message", new PermissionResultDeny("", true),
                        wire("behavior", "deny", "message", DEFAULT_DENY, "interrupt", true)),
                Arguments.of("interrupt-own-message", new PermissionResultDeny("Stop here", true),
                        wire("behavior", "deny", "message", "Stop here", "interrupt", true)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("denials")
    void permissionCallbackDenyNeverSendsEmptyMessage(String id, PermissionResultDeny result,
            Map<String, Object> expected) throws Exception {
        Map<String, Object> response = answer(
                (tool, input, context) -> CompletableFuture.<PermissionResult>completedFuture(result), Map.of());

        assertThat(response).isEqualTo(expected);
    }

    @Test
    void isBlankMatchesPythonsNotOrIsspace() {
        assertThat(QueryHandler.isBlank(null)).isTrue();
        assertThat(QueryHandler.isBlank("")).isTrue();
        assertThat(QueryHandler.isBlank(" \t\n\r\u000b\u000c")).isTrue();
        assertThat(QueryHandler.isBlank("   　\u0085\u001c")).isTrue();
        assertThat(QueryHandler.isBlank(" x ")).isFalse();
        assertThat(QueryHandler.isBlank("​")).isFalse(); // zero width space: not isspace()
    }

    static Stream<Arguments> autoModeUncheckedWireFields() {
        Map<String, Object> explicitNull = new LinkedHashMap<>();
        explicitNull.put("auto_mode_unchecked", null);
        return Stream.of(
                Arguments.of(Map.of("auto_mode_unchecked", true), true),
                Arguments.of(Map.of(), false),
                Arguments.of(explicitNull, false),
                Arguments.of(Map.of("auto_mode_unchecked", "true"), false),
                Arguments.of(Map.of("auto_mode_unchecked", 1), false),
                Arguments.of(Map.of("auto_mode_unchecked", false), false));
    }

    /** auto_mode_unchecked reaches the context, and is false unless the CLI sends true. */
    @ParameterizedTest
    @MethodSource("autoModeUncheckedWireFields")
    void permissionCallbackReceivesAutoModeUnchecked(Map<String, Object> wireFields, boolean expected)
            throws Exception {
        AtomicReference<ToolPermissionContext> received = new AtomicReference<>();
        answer((tool, input, context) -> {
            received.set(context);
            return CompletableFuture.completedFuture(new PermissionResultAllow());
        }, wireFields);

        assertThat(received.get()).isNotNull();
        assertThat(received.get().autoModeUnchecked()).isEqualTo(expected);
        assertThat(received.get().toolUseId()).isEqualTo("toolu_01GHI789");
    }

    @Test
    void contextConstructorsWithoutTheFlagLeaveItOff() {
        assertThat(new ToolPermissionContext().autoModeUnchecked()).isFalse();
        assertThat(new ToolPermissionContext(null, List.of(), "t", null, null, "why", null, null, null)
                .autoModeUnchecked()).isFalse();
    }

    // ---------------------------------------------------------------------
    // Boolean initialize options
    // ---------------------------------------------------------------------

    static Stream<Arguments> booleanOptions() {
        BiConsumer<ClaudeAgentOptions.Builder, Boolean> forward = ClaudeAgentOptions.Builder::forwardSubagentText;
        BiConsumer<ClaudeAgentOptions.Builder, Boolean> ask = ClaudeAgentOptions.Builder::askWhenAutoModeCannotCheck;
        return Stream.of(
                Arguments.of("forwardSubagentText", forward, true),
                Arguments.of("forwardSubagentText", forward, false),
                Arguments.of("askWhenAutoModeCannotCheck", ask, true),
                Arguments.of("askWhenAutoModeCannotCheck", ask, false));
    }

    private static ClaudeAgentOptions optionsWith(BiConsumer<ClaudeAgentOptions.Builder, Boolean> option,
            boolean enabled) {
        ClaudeAgentOptions.Builder builder = ClaudeAgentOptions.builder();
        option.accept(builder, enabled);
        return builder.build();
    }

    private static Map<String, Object> request(String line) throws Exception {
        return (Map<String, Object>) MAPPER.readValue(line, Map.class).get("request");
    }

    /** query() sends the option in initialize, and only when it is on. */
    @ParameterizedTest(name = "{0}={2}")
    @MethodSource("booleanOptions")
    void booleanOptionReachesInitializeThroughQuery(String field,
            BiConsumer<ClaudeAgentOptions.Builder, Boolean> option, boolean enabled) throws Exception {
        RespondingTransport transport = new RespondingTransport();
        ClaudeSDK.query("Hello", optionsWith(option, enabled), transport);

        Map<String, Object> captured = request(transport.firstWrite());
        assertThat(captured).containsEntry("subtype", "initialize");
        assertThat(captured.containsKey(field)).isEqualTo(enabled);
        if (enabled) {
            assertThat(captured.get(field)).isEqualTo(Boolean.TRUE);
        }
    }

    /** The option is sent in initialize by the client; omitted by default. */
    @ParameterizedTest(name = "{0}={2}")
    @MethodSource("booleanOptions")
    void booleanOptionSentInInitializeByTheClient(String field,
            BiConsumer<ClaudeAgentOptions.Builder, Boolean> option, boolean enabled) throws Exception {
        RespondingTransport transport = new RespondingTransport();
        try (ClaudeSDKClient client = new ClaudeSDKClient(optionsWith(option, enabled), transport)) {
            client.connect();
        }

        List<Map<String, Object>> initializes = new ArrayList<>();
        for (String line : transport.allWrites()) {
            Map<String, Object> frame = MAPPER.readValue(line, Map.class);
            if ("control_request".equals(frame.get("type"))
                    && "initialize".equals(((Map<String, Object>) frame.get("request")).get("subtype"))) {
                initializes.add((Map<String, Object>) frame.get("request"));
            }
        }
        assertThat(initializes).hasSize(1);
        assertThat(initializes.get(0).containsKey(field)).isEqualTo(enabled);
        if (enabled) {
            assertThat(initializes.get(0).get(field)).isEqualTo(Boolean.TRUE);
        }
    }

    // ---------------------------------------------------------------------
    // initialize is the first stdin line
    // ---------------------------------------------------------------------

    private static Map<String, Object> userPrompt() {
        Map<String, Object> prompt = new LinkedHashMap<>();
        prompt.put("type", "user");
        prompt.put("session_id", "");
        prompt.put("message", Map.of("role", "user", "content", "hello"));
        prompt.put("parent_tool_use_id", null);
        return prompt;
    }

    /**
     * Under {@code --await-initialize} the CLI exits on any other first line.
     * Java's ClaudeSDKClient has no connect(prompt stream); its stream form is
     * connect() followed by query(Iterator).
     */
    @ParameterizedTest
    @ValueSource(strings = { "query-string", "query-stream", "client-no-prompt", "client-string",
            "client-query-string", "client-stream" })
    void initializeIsTheFirstStdinLine(String form) throws Exception {
        RespondingTransport transport = new RespondingTransport();
        switch (form) {
            case "query-string":
                ClaudeSDK.query("hello", ClaudeAgentOptions.defaults(), transport);
                break;
            case "query-stream":
                ClaudeSDK.query(List.of(userPrompt()).iterator(), ClaudeAgentOptions.defaults(), transport);
                break;
            default:
                try (ClaudeSDKClient client = new ClaudeSDKClient(ClaudeAgentOptions.defaults(), transport)) {
                    if ("client-string".equals(form)) {
                        client.connect("hello");
                    } else {
                        client.connect();
                    }
                    if ("client-query-string".equals(form)) {
                        client.query("hello");
                    } else if ("client-stream".equals(form)) {
                        client.query(List.of(userPrompt()).iterator());
                    }
                }
                break;
        }

        List<String> lines = transport.allWrites();
        assertThat(lines).isNotEmpty();
        Map<String, Object> first = MAPPER.readValue(lines.get(0), Map.class);
        assertThat(first).containsEntry("type", "control_request");
        assertThat((Map<String, Object>) first.get("request")).containsEntry("subtype", "initialize");
        if (!"client-no-prompt".equals(form)) {
            assertThat(lines).anySatisfy(line -> assertThat(line).contains("\"type\":\"user\""));
        }
    }

}
