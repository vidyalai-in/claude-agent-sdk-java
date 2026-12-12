package in.vidyalai.claude.sdk.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import in.vidyalai.claude.sdk.ClaudeAgentOptions;
import in.vidyalai.claude.sdk.ClaudeSDK;
import in.vidyalai.claude.sdk.exceptions.CLIConnectionException;
import in.vidyalai.claude.sdk.transport.Transport;
import in.vidyalai.claude.sdk.types.hook.HookEvent;
import in.vidyalai.claude.sdk.types.hook.HookMatcher;
import in.vidyalai.claude.sdk.types.hook.output.HookOutput;
import in.vidyalai.claude.sdk.types.mcp.McpServerConfig;
import in.vidyalai.claude.sdk.types.message.Message;
import in.vidyalai.claude.sdk.types.message.ResultMessage;
import in.vidyalai.claude.sdk.types.permission.PermissionResultAllow;

/**
 * Keeping stdin open after an empty prompt stream while the CLI reruns a tool
 * call that a hook deferred, so that the app's hooks, {@code canUseTool} and
 * SDK MCP servers can be asked about it (Python SDK #1602,
 * {@code tests/test_resume_deferred_tool.py}).
 *
 * <p>
 * The Python cases driven through {@code ClaudeSDKClient.connect(prompt
 * stream)} are not ported: the Java client has no stream form of connect, and
 * its other prompt forms never close stdin. Python's asyncio/trio backend
 * parametrization has no Java counterpart.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
@SuppressWarnings({ "null", "unchecked" })
class ResumeDeferredToolTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String REQUEST_ID = "deferred-call";

    private static Map<String, Object> hookRequest() {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("hook_event_name", "PreToolUse");
        input.put("session_id", "session");
        input.put("transcript_path", "/tmp/t.jsonl");
        input.put("cwd", "/tmp");
        input.put("tool_name", "Write");
        input.put("tool_input", Map.of());
        input.put("tool_use_id", "toolu_deferred");
        return Map.of("subtype", "hook_callback", "callback_id", "hook_0", "input", input,
                "tool_use_id", "toolu_deferred");
    }

    private static Map<String, Object> permissionRequest() {
        return Map.of("subtype", "can_use_tool", "tool_name", "Write", "input", Map.of(),
                "tool_use_id", "toolu_deferred");
    }

    private static Map<String, Object> mcpRequest() {
        return Map.of("subtype", "mcp_message", "server_name", "tools", "message",
                Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list", "params", Map.of()));
    }

    private static Map<String, Object> result(String stopReason) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "result");
        result.put("subtype", "success");
        result.put("duration_ms", 1);
        result.put("duration_api_ms", 1);
        result.put("is_error", false);
        result.put("num_turns", 1);
        result.put("session_id", "session");
        result.put("stop_reason", stopReason);
        if ("tool_deferred".equals(stopReason)) {
            result.put("deferred_tool_use", Map.of("id", "toolu_deferred", "name", "Write", "input", Map.of()));
        }
        return result;
    }

    private static Map<String, Object> state(String state) {
        return Map.of("type", "system", "subtype", "session_state_changed", "state", state,
                "sdk_host_only", true);
    }

    /** How a scripted resume behaves; mirrors the Python fixture's keyword arguments. */
    static final class Script {
        Map<String, Object> initReply = Map.of("commands", List.of());
        Map<String, Object> request = hookRequest();
        boolean asksApp = true;
        @Nullable
        String firstState;
        @Nullable
        String idleWithoutResult;
        boolean idleBeforeRequest;
        int prompts;
        boolean endStreamAfterResult;
        boolean badPromptAfterResult;
    }

    /**
     * Plays Claude Code resuming a session with a tool call that a hook
     * deferred.
     *
     * <p>
     * After the app's prompt stream ends, it sends the request to the app and,
     * once that's answered, an "end_turn" result. If stdin was closed with no
     * prompt written, it can't reach the app, so it sends a "tool_deferred"
     * result instead. With {@code asksApp=false}, as for an app with no hooks,
     * canUseTool or SDK MCP server, it sends no request and an "end_turn"
     * result. With {@code firstState}, it reports that session state right
     * after its answer to initialize, and "idle" after its result. With
     * {@code idleWithoutResult}, it instead reports "idle" with no request and
     * no result, "before" or "after" the app's prompt stream ends. With
     * {@code idleBeforeRequest}, it reports a stray "idle" just before its
     * request. It ends once stdin is closed.
     */
    static final class ResumedCli implements Transport {

        private static final Object END = new Object();

        final Script script;
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        volatile @Nullable Boolean openWhenResultSent;
        final CountDownLatch streamDone = new CountDownLatch(1);
        final CountDownLatch resultSent = new CountDownLatch(1);
        private final CountDownLatch initAnswered = new CountDownLatch(1);
        private final CountDownLatch inputClosed = new CountDownLatch(1);
        private final CountDownLatch callAnswered = new CountDownLatch(1);
        private final AtomicBoolean prompted = new AtomicBoolean();
        private final LinkedBlockingQueue<Object> outbound = new LinkedBlockingQueue<>();
        private volatile boolean closed;

        ResumedCli(Script script) {
            this.script = script;
        }

        @Override
        public void connect() {
            Threads.start("ResumedCli-", this::play);
        }

        @Override
        public boolean isReady() {
            return !closed;
        }

        @Override
        public void write(String data) throws CLIConnectionException {
            for (String line : data.split("\n")) {
                if (line.isBlank()) {
                    continue;
                }
                Map<String, Object> frame;
                try {
                    frame = MAPPER.readValue(line, Map.class);
                } catch (Exception e) {
                    throw new CLIConnectionException("Bad frame", e);
                }
                Object type = frame.get("type");
                if ("control_request".equals(type)) {
                    Map<String, Object> request = (Map<String, Object>) frame.get("request");
                    if ("initialize".equals(request.get("subtype"))) {
                        Map<String, Object> response = new LinkedHashMap<>();
                        response.put("subtype", "success");
                        response.put("request_id", frame.get("request_id"));
                        response.put("response", script.initReply);
                        outbound.add(Map.of("type", "control_response", "response", response));
                        initAnswered.countDown();
                    }
                } else if ("control_response".equals(type)) {
                    Map<String, Object> response = (Map<String, Object>) frame.get("response");
                    if (REQUEST_ID.equals(response.get("request_id"))) {
                        assertThat(response.get("subtype")).as(response.toString()).isEqualTo("success");
                        events.add("call answered");
                        callAnswered.countDown();
                    }
                } else if ("user".equals(type)) {
                    prompted.set(true);
                }
            }
        }

        @Override
        public void endInput() {
            events.add("input closed");
            inputClosed.countDown();
        }

        @Override
        public void close() {
            closed = true;
            inputClosed.countDown();
            callAnswered.countDown();
            outbound.add(END);
        }

        /** Lets the SDK read everything sent so far. */
        void settle() {
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (!outbound.isEmpty() && (System.nanoTime() < deadline)) {
                    Thread.sleep(5);
                }
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void send(Map<String, Object> frame) {
            outbound.add(frame);
        }

        private Map<String, Object> idle() {
            events.add("idle");
            return state("idle");
        }

        private Map<String, Object> sendResult(String stopReason) {
            events.add("result " + stopReason);
            openWhenResultSent = inputClosed.getCount() > 0;
            resultSent.countDown();
            return result(stopReason);
        }

        private void play() {
            try {
                initAnswered.await();
                if (script.firstState != null) {
                    send(state(script.firstState));
                }
                if ("before".equals(script.idleWithoutResult)) {
                    send(idle());
                }
                streamDone.await();
                settle();
                if (script.idleWithoutResult != null) {
                    if ("after".equals(script.idleWithoutResult)) {
                        send(idle());
                    }
                    inputClosed.await();
                    outbound.add(END);
                    return;
                }
                if (!script.asksApp) {
                    send(sendResult("end_turn"));
                } else if ((inputClosed.getCount() == 0) && !prompted.get()) {
                    send(sendResult("tool_deferred"));
                } else {
                    if (script.idleBeforeRequest) {
                        send(idle());
                        settle();
                    }
                    send(Map.of("type", "control_request", "request_id", REQUEST_ID, "request", script.request));
                    callAnswered.await();
                    settle();
                    send(sendResult("end_turn"));
                }
                if (script.firstState != null) {
                    send(state("idle"));
                }
                inputClosed.await();
                outbound.add(END);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public Iterator<Map<String, Object>> readMessages() {
            return new Iterator<>() {
                private @Nullable Map<String, Object> pending;
                private boolean done;

                @Override
                public boolean hasNext() {
                    while ((pending == null) && !done) {
                        Object next;
                        try {
                            next = outbound.poll(20, TimeUnit.MILLISECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                        if (next == END) {
                            done = true;
                        } else if (next != null) {
                            pending = (Map<String, Object>) next;
                        }
                    }
                    return pending != null;
                }

                @Override
                public Map<String, Object> next() {
                    Map<String, Object> next = pending;
                    if (next == null) {
                        throw new NoSuchElementException();
                    }
                    pending = null;
                    return next;
                }
            };
        }
    }

    /** The app's prompt stream: {@code prompts} prompts, then the tail the script asks for. */
    private static Iterator<Map<String, Object>> promptStream(ResumedCli cli) {
        Script script = cli.script;
        return new Iterator<>() {
            private int sent;
            private boolean tailDone;
            private @Nullable Map<String, Object> pending;

            @Override
            public boolean hasNext() {
                if (pending != null) {
                    return true;
                }
                if (sent < script.prompts) {
                    sent++;
                    Map<String, Object> prompt = new LinkedHashMap<>();
                    prompt.put("type", "user");
                    prompt.put("message", Map.of("role", "user", "content", "go on"));
                    prompt.put("parent_tool_use_id", null);
                    prompt.put("session_id", "");
                    pending = prompt;
                    return true;
                }
                if (!tailDone) {
                    tailDone = true;
                    // Let the SDK read what the CLI has sent so far.
                    cli.settle();
                    if (script.endStreamAfterResult || script.badPromptAfterResult) {
                        cli.streamDone.countDown();
                        try {
                            cli.resultSent.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        cli.settle();
                    }
                    if (script.badPromptAfterResult) {
                        // Jackson cannot write a bare Object.
                        pending = Map.of("type", "user", "message", new Object());
                        return true;
                    }
                }
                cli.streamDone.countDown();
                return false;
            }

            @Override
            public Map<String, Object> next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                Map<String, Object> next = pending;
                pending = null;
                return next;
            }
        };
    }

    private static ClaudeAgentOptions.Builder hooks() {
        HookMatcher.HookCallback allow = (input, context) -> CompletableFuture.completedFuture(HookOutput.empty());
        return ClaudeAgentOptions.builder()
                .hooks(Map.of(HookEvent.PRE_TOOL_USE, List.of(new HookMatcher(List.of(allow)))));
    }

    private static List<Message> run(Script script, ClaudeAgentOptions.Builder options, ResumedCli[] cliOut) {
        ResumedCli cli = new ResumedCli(script);
        cliOut[0] = cli;
        return ClaudeSDK.query(promptStream(cli), options.resume("session").build(), cli);
    }

    private static List<String> stopReasons(List<Message> messages) {
        List<String> reasons = new ArrayList<>();
        for (Message m : messages) {
            if (m instanceof ResultMessage r) {
                reasons.add(r.stopReason());
            }
        }
        return reasons;
    }

    private static final Map<String, Object> DEFERRED = Map.of("commands", List.of(), "resumes_deferred_tool", true);
    private static final Map<String, Object> NOT_DEFERRED = Map.of("commands", List.of());
    private static final Map<String, Object> RUNNING_AT_CONNECT = Map.of("commands", List.of(),
            "session_state", "running");

    /**
     * Ways the CLI can show that it is running, or will run, the deferred
     * call: the answer to initialize, and the first session state it reports.
     */
    static Stream<Arguments> signsOfARun() {
        return Stream.of(
                Arguments.of("field", DEFERRED, null),
                // What Claude Code 2.1.337 sends.
                Arguments.of("running-at-connect", RUNNING_AT_CONNECT, "running"),
                Arguments.of("requires-action-at-connect",
                        Map.of("commands", List.of(), "session_state", "requires_action"), "requires_action"),
                Arguments.of("running-at-connect-only", RUNNING_AT_CONNECT, null),
                Arguments.of("state-message-only", NOT_DEFERRED, "running"));
    }

    static Stream<Arguments> fieldAndRunningAtConnect() {
        return signsOfARun().filter(a -> {
            Object id = a.get()[0];
            return "field".equals(id) || "running-at-connect".equals(id);
        });
    }

    @Nested
    class EmptyPromptStream {

        @ParameterizedTest(name = "{0}")
        @MethodSource("in.vidyalai.claude.sdk.internal.ResumeDeferredToolTest#signsOfARun")
        void inputStaysOpenUntilTheDeferredCallHasRun(String sign, Map<String, Object> initReply,
                @Nullable String firstState) {
            Script script = new Script();
            script.initReply = initReply;
            script.firstState = firstState;
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, hooks(), cli);

            assertThat(cli[0].events).containsExactly("call answered", "result end_turn", "input closed");
            assertThat(cli[0].openWhenResultSent).isTrue();
            assertThat(stopReasons(messages)).containsExactly("end_turn");
        }

        @ParameterizedTest
        @ValueSource(strings = { "hooks", "can_use_tool", "sdk_mcp_server" })
        void hooksCanUseToolAndSdkMcpEachKeepItOpen(String callback) {
            Script script = new Script();
            script.initReply = DEFERRED;
            ClaudeAgentOptions.Builder options;
            switch (callback) {
                case "hooks":
                    options = hooks();
                    script.request = hookRequest();
                    break;
                case "can_use_tool":
                    options = ClaudeAgentOptions.builder().canUseTool(
                            (tool, input, context) -> CompletableFuture.completedFuture(new PermissionResultAllow()));
                    script.request = permissionRequest();
                    break;
                default:
                    Map<String, McpServerConfig> servers = Map.of("tools",
                            ClaudeSDK.createSdkMcpServer("tools", List.of()));
                    options = ClaudeAgentOptions.builder().mcpServers(servers);
                    script.request = mcpRequest();
                    break;
            }
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, options, cli);

            assertThat(cli[0].events).containsExactly("call answered", "result end_turn", "input closed");
            assertThat(stopReasons(messages)).containsExactly("end_turn");
        }

        static Stream<Arguments> noSignOfARun() {
            return Stream.of(
                    Arguments.of("nothing", NOT_DEFERRED, null),
                    Arguments.of("field-false", Map.of("commands", List.of(), "resumes_deferred_tool", false), null),
                    Arguments.of("field-not-a-bool",
                            Map.of("commands", List.of(), "resumes_deferred_tool", "true"), null),
                    Arguments.of("idle-at-connect", Map.of("commands", List.of(), "session_state", "idle"), null),
                    Arguments.of("idle-message", NOT_DEFERRED, "idle"),
                    Arguments.of("unknown-state", Map.of("commands", List.of(), "session_state", "unknown"), null));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("noSignOfARun")
        void withoutASignOfARunInputClosesAtOnce(String id, Map<String, Object> initReply,
                @Nullable String firstState) {
            Script script = new Script();
            script.initReply = initReply;
            script.firstState = firstState;
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, hooks(), cli);

            assertThat(cli[0].events).containsExactly("input closed", "result tool_deferred");
            assertThat(stopReasons(messages)).containsExactly("tool_deferred");
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("in.vidyalai.claude.sdk.internal.ResumeDeferredToolTest#fieldAndRunningAtConnect")
        void withoutHooksCanUseToolOrSdkMcpInputClosesAtOnce(String sign, Map<String, Object> initReply,
                @Nullable String firstState) {
            Script script = new Script();
            script.initReply = initReply;
            script.firstState = firstState;
            script.asksApp = false;
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, ClaudeAgentOptions.builder(), cli);

            assertThat(cli[0].events).containsExactly("input closed", "result end_turn");
            assertThat(stopReasons(messages)).containsExactly("end_turn");
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("in.vidyalai.claude.sdk.internal.ResumeDeferredToolTest#fieldAndRunningAtConnect")
        void runThatEndedBeforeTheStreamDidClosesInputThen(String sign, Map<String, Object> initReply,
                @Nullable String firstState) {
            Script script = new Script();
            script.initReply = initReply;
            script.firstState = firstState;
            script.endStreamAfterResult = true;
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, hooks(), cli);

            assertThat(cli[0].events).containsExactly("call answered", "result end_turn", "input closed");
            assertThat(stopReasons(messages)).containsExactly("end_turn");
        }

        static Stream<Arguments> badPromptSigns() {
            return signsOfARun().filter(a -> {
                Object id = a.get()[0];
                return "field".equals(id) || "running-at-connect-only".equals(id) || "running-at-connect".equals(id);
            });
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("badPromptSigns")
        void promptThatCannotBeEncodedAfterTheRunClosesInput(String sign, Map<String, Object> initReply,
                @Nullable String firstState) {
            Script script = new Script();
            script.initReply = initReply;
            script.firstState = firstState;
            script.badPromptAfterResult = true;
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, hooks(), cli);

            assertThat(cli[0].events).containsExactly("call answered", "result end_turn", "input closed");
            assertThat(stopReasons(messages)).containsExactly("end_turn");
        }

        @Test
        void idleWithNoResultEndsTheWait() {
            Script script = new Script();
            script.initReply = RUNNING_AT_CONNECT;
            script.firstState = "running";
            script.idleWithoutResult = "after";
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, hooks(), cli);

            assertThat(cli[0].events).containsExactly("idle", "input closed");
            assertThat(stopReasons(messages)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = { "running-at-connect", "field" })
        void idleReadBeforeTheStreamEndedClosesInputAtOnce(String sign) {
            Script script = new Script();
            script.initReply = "field".equals(sign) ? DEFERRED : RUNNING_AT_CONNECT;
            script.firstState = "running";
            script.idleWithoutResult = "before";
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, hooks(), cli);

            assertThat(cli[0].events).containsExactly("idle", "input closed");
            assertThat(stopReasons(messages)).isEmpty();
        }
    }

    @Nested
    class PromptWritten {

        @ParameterizedTest
        @ValueSource(booleans = { true, false })
        void inputStaysOpenUntilTheResult(boolean deferredField) {
            Script script = new Script();
            script.initReply = deferredField ? DEFERRED : NOT_DEFERRED;
            script.prompts = 1;
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, hooks(), cli);

            assertThat(cli[0].events).containsExactly("call answered", "result end_turn", "input closed");
            assertThat(cli[0].openWhenResultSent).isTrue();
            assertThat(stopReasons(messages)).containsExactly("end_turn");
        }

        /**
         * A written prompt is owed a result, so an "idle" before it doesn't
         * close stdin ahead of the prompt's own requests.
         */
        @Test
        void idleBeforeTheResultDoesNotEndTheWait() {
            Script script = new Script();
            script.initReply = NOT_DEFERRED;
            script.prompts = 1;
            script.idleBeforeRequest = true;
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, hooks(), cli);

            assertThat(cli[0].events).containsExactly("idle", "call answered", "result end_turn", "input closed");
            assertThat(stopReasons(messages)).containsExactly("end_turn");
        }

        @ParameterizedTest
        @ValueSource(strings = { "none", "running" })
        void promptThatCannotBeEncodedAfterTheResultClosesInput(String firstState) {
            Script script = new Script();
            script.initReply = NOT_DEFERRED;
            script.prompts = 1;
            script.badPromptAfterResult = true;
            script.firstState = "none".equals(firstState) ? null : firstState;
            ResumedCli[] cli = new ResumedCli[1];
            List<Message> messages = run(script, hooks(), cli);

            assertThat(cli[0].events).containsExactly("call answered", "result end_turn", "input closed");
            assertThat(stopReasons(messages)).containsExactly("end_turn");
        }
    }

}
