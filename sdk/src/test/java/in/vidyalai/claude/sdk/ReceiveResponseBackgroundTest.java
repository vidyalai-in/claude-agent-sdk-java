package in.vidyalai.claude.sdk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import in.vidyalai.claude.sdk.exceptions.CLIConnectionException;
import in.vidyalai.claude.sdk.exceptions.ClaudeSDKException;
import in.vidyalai.claude.sdk.exceptions.ProcessException;
import in.vidyalai.claude.sdk.exceptions.ResultException;
import in.vidyalai.claude.sdk.internal.MessageParser;
import in.vidyalai.claude.sdk.internal.QueryHandler;
import in.vidyalai.claude.sdk.internal.Threads;
import in.vidyalai.claude.sdk.transport.Transport;
import in.vidyalai.claude.sdk.types.message.AssistantMessage;
import in.vidyalai.claude.sdk.types.message.Message;
import in.vidyalai.claude.sdk.types.message.ResultMessage;
import in.vidyalai.claude.sdk.types.message.SystemMessage;
import in.vidyalai.claude.sdk.types.message.TaskNotificationMessage;
import in.vidyalai.claude.sdk.types.message.TaskStartedMessage;
import in.vidyalai.claude.sdk.types.message.TextBlock;

/**
 * {@code receiveResponse()} across turns run for finished background tasks
 * (Python SDK #1620 and #1635, {@code tests/test_receive_response_background.py}).
 *
 * <p>
 * With stdin open, the CLI runs a background task's completion as a turn of
 * its own, ending in its own result. A CLI that reports session state stays
 * {@code running} while such a turn is owed and reports {@code idle} once it is
 * not. With {@link ClaudeAgentOptions#waitForBackgroundAgents()} set,
 * receiveResponse() reads up to that {@code idle}. Without state events, or
 * with the option off (the default), it stops at the first result, as before.
 *
 * <p>
 * Python's asyncio/trio backend parametrization has no Java counterpart, so
 * {@code test_works_under_trio} is not ported. A cancelled read
 * ({@code anyio.move_on_after}) is played by interrupting the reading thread.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
@SuppressWarnings({ "null", "unchecked" })
class ReceiveResponseBackgroundTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SID = "sess-1";
    private static final Map<String, Object> BG_ORIGIN = Map.of("kind", "task-notification",
            "producer", "session-task");

    // ------------------------------------------------------------------
    // Frames
    // ------------------------------------------------------------------

    private static Map<String, Object> map(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    /** {@code {**frame, key: value, ...}}. */
    private static Map<String, Object> with(Map<String, Object> frame, Object... keyValues) {
        Map<String, Object> copy = new LinkedHashMap<>(frame);
        copy.putAll(map(keyValues));
        return copy;
    }

    static Map<String, Object> init() {
        return map("type", "system", "subtype", "init", "session_id", SID, "uuid", "u");
    }

    static Map<String, Object> assistant(String text) {
        return assistant(text, null);
    }

    static Map<String, Object> assistant(String text, @Nullable String parent) {
        return map("type", "assistant",
                "message", map("content", List.of(map("type", "text", "text", text)), "model", "m"),
                "parent_tool_use_id", parent,
                "session_id", SID);
    }

    static Map<String, Object> result(String text) {
        return result(text, null);
    }

    static Map<String, Object> result(String text, @Nullable Map<String, Object> origin) {
        Map<String, Object> r = map("type", "result", "subtype", "success", "duration_ms", 1,
                "duration_api_ms", 1, "is_error", false, "num_turns", 1, "session_id", SID,
                "result", text, "total_cost_usd", 0.0);
        if (origin != null) {
            r.put("origin", origin);
        }
        return r;
    }

    static Map<String, Object> state(String value) {
        return state(value, true);
    }

    static Map<String, Object> state(String value, boolean hostOnly) {
        Map<String, Object> frame = map("type", "system", "subtype", "session_state_changed", "state", value,
                "uuid", "s", "session_id", SID);
        if (hostOnly) {
            frame.put("sdk_host_only", true);
        }
        return frame;
    }

    static Map<String, Object> taskStarted() {
        return map("type", "system", "subtype", "task_started", "task_id", "t1", "task_type", "local_agent",
                "description", "bg research", "uuid", "u1", "session_id", SID);
    }

    static Map<String, Object> taskNotification() {
        return map("type", "system", "subtype", "task_notification", "task_id", "t1", "status", "completed",
                "output_file", "/tmp/x", "summary", "done", "uuid", "u2", "session_id", SID);
    }

    /** A result naming the prompts it answers, as current CLIs send it. */
    static Function<ScriptedCLI, Map<String, Object>> echo(Map<String, Object> resultFrame, int... prompts) {
        return cli -> with(resultFrame, "user_message_uuids", cli.uuids(prompts));
    }

    /** The CLI's report that it is done with a prompt. */
    static Function<ScriptedCLI, Map<String, Object>> doneWith(int prompt, String how) {
        return cli -> map("type", "command_lifecycle", "command_uuid", cli.uuids(prompt).get(0), "state", how,
                "uuid", "c", "session_id", SID);
    }

    /** Flattens frames, lists of frames and other steps into one script. */
    static List<Object> steps(Object... parts) {
        List<Object> all = new ArrayList<>();
        for (Object part : parts) {
            if (part instanceof List<?> list) {
                all.addAll(list);
            } else {
                all.add(part);
            }
        }
        return all;
    }

    static List<Object> allBut(List<Object> frames) {
        return frames.subList(0, frames.size() - 1);
    }

    static Map<String, Object> last(List<Object> frames) {
        return (Map<String, Object>) frames.get(frames.size() - 1);
    }

    // The wire shape of the problem: turn 1 launches a background agent and
    // ends while it runs; its completion runs as a turn of its own (result
    // with a task-notification origin) before the host's second prompt is
    // answered.
    static List<Object> backgroundTurn() {
        return List.of(taskNotification(), init(), assistant("The background agent found X"),
                result("BACKGROUND_FOLLOWUP", BG_ORIGIN));
    }

    static List<Object> launchTurn() {
        return List.of(init(), assistant("Launching background agent"), taskStarted(), result("LAUNCHED"));
    }

    static List<Object> prompt2Turn() {
        return List.of(init(), assistant("Answer to prompt 2"), result("ANSWER_2"));
    }

    // ------------------------------------------------------------------
    // The scripted CLI
    // ------------------------------------------------------------------

    /**
     * Replays one script per prompt written.
     *
     * <p>
     * A script is a list of steps: a frame; a {@code Double} pauses the
     * stream that many seconds; a {@code RuntimeException} fails the stream; a
     * {@code Function} is called with the transport when the prompt is
     * written and gives the frame.
     */
    static final class ScriptedCLI implements Transport {

        private static final Object END = new Object();

        private final ArrayDeque<List<Object>> scripts = new ArrayDeque<>();
        private final LinkedBlockingQueue<Object> stdout = new LinkedBlockingQueue<>();
        final List<Map<String, Object>> prompts = Collections.synchronizedList(new ArrayList<>());
        final List<String> raw = Collections.synchronizedList(new ArrayList<>());

        @SafeVarargs
        ScriptedCLI(List<Object>... scripts) {
            this.scripts.addAll(List.of(scripts));
        }

        @Override
        public void connect() {
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void endInput() {
        }

        @Override
        public void close() {
            stdout.add(END);
        }

        /** Ends stdout, as a CLI exiting would. */
        void finish() {
            stdout.add(END);
        }

        /** Sends a step on stdout now. */
        void push(Object step) {
            stdout.add(step);
        }

        @Override
        public void write(String data) throws CLIConnectionException {
            Map<String, Object> msg;
            try {
                msg = MAPPER.readValue(data, Map.class);
            } catch (Exception e) {
                throw new CLIConnectionException("Bad frame", e);
            }
            if ("control_request".equals(msg.get("type"))) {
                stdout.add(map("type", "control_response", "response",
                        map("subtype", "success", "request_id", msg.get("request_id"), "response", Map.of())));
            } else if ("user".equals(msg.get("type"))) {
                raw.add(data);
                prompts.add(msg);
                List<Object> script;
                synchronized (scripts) {
                    script = scripts.poll();
                }
                if (script != null) {
                    for (Object step : script) {
                        stdout.add((step instanceof Function<?, ?> fn)
                                ? ((Function<ScriptedCLI, Object>) fn).apply(this)
                                : step);
                    }
                }
            }
        }

        List<String> uuids(int... indexes) {
            List<String> uuids = new ArrayList<>();
            for (int i : indexes) {
                uuids.add((String) prompts.get(i).get("uuid"));
            }
            return uuids;
        }

        @Override
        public Iterator<Map<String, Object>> readMessages() {
            return new Iterator<>() {
                private @Nullable Map<String, Object> pending;
                private boolean done;

                @Override
                public boolean hasNext() {
                    while ((pending == null) && !done) {
                        Object step;
                        try {
                            step = stdout.take();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                        if (step == END) {
                            done = true;
                        } else if (step instanceof Double seconds) {
                            try {
                                Thread.sleep((long) (seconds * 1000));
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return false;
                            }
                        } else if (step instanceof RuntimeException failure) {
                            done = true;
                            throw failure;
                        } else {
                            pending = (Map<String, Object>) step;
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

    // ------------------------------------------------------------------
    // Reading
    // ------------------------------------------------------------------

    static String describe(Message msg) {
        if (msg instanceof ResultMessage r) {
            return "result:" + r.result();
        }
        if (msg instanceof AssistantMessage a) {
            return "assistant:" + ((TextBlock) a.content().get(0)).text();
        }
        if (msg instanceof SystemMessage s) {
            if ("session_state_changed".equals(s.subtype())) {
                return "state:" + s.data().get("state");
            }
            return s.subtype();
        }
        if (msg instanceof TaskStartedMessage) {
            return "task_started";
        }
        if (msg instanceof TaskNotificationMessage) {
            return "task_notification";
        }
        return msg.getClass().getSimpleName();
    }

    static ClaudeAgentOptions optedIn() {
        return ClaudeAgentOptions.builder().waitForBackgroundAgents(true).build();
    }

    static ClaudeAgentOptions optedIn(String ceilingMs) {
        return ClaudeAgentOptions.builder().waitForBackgroundAgents(true)
                .env(Map.of("CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS", ceilingMs)).build();
    }

    static ClaudeSDKClient connect(ClaudeAgentOptions options, ScriptedCLI transport) {
        ClaudeSDKClient client = new ClaudeSDKClient(options, transport);
        client.connect();
        return client;
    }

    static QueryHandler handler(ClaudeSDKClient client) throws Exception {
        Field field = ClaudeSDKClient.class.getDeclaredField("query");
        field.setAccessible(true);
        return (QueryHandler) field.get(client);
    }

    static List<String> collect(ClaudeSDKClient client) {
        List<String> seen = new ArrayList<>();
        for (Message m : client.receiveResponse()) {
            seen.add(describe(m));
        }
        return seen;
    }

    /** Reads like a caller that stops at its first result, leaving the rest. */
    static List<String> firstResult(ClaudeSDKClient client) {
        List<String> seen = new ArrayList<>();
        for (Message m : client.receiveResponse()) {
            seen.add(describe(m));
            if (m instanceof ResultMessage) {
                break;
            }
        }
        return seen;
    }

    /** {@code receiveMessages()} for {@code millis}, as Python's {@code drain}. */
    static List<String> drain(ClaudeSDKClient client, long millis) throws Exception {
        QueryHandler q = handler(client);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        List<String> seen = new ArrayList<>();
        Map<String, Object> frame;
        while ((frame = q.receiveFrame(deadline, null)) != null) {
            if (!QueryHandler.isHostOnlyFrame(frame)) {
                Message message = MessageParser.parse(frame);
                if (message != null) {
                    seen.add(describe(message));
                }
            }
        }
        return seen;
    }

    static List<String> drain(ClaudeSDKClient client) throws Exception {
        return drain(client, 100);
    }

    /**
     * A {@code receiveResponse()} cut short after {@code millis}, as Python's
     * {@code move_on_after}: the reading thread is interrupted, which ends its
     * wait without taking a frame.
     */
    static List<String> collectFor(ClaudeSDKClient client, long millis) throws Exception {
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        Thread reader = Threads.start("collectFor-", () -> {
            try {
                for (Message m : client.receiveResponse()) {
                    seen.add(describe(m));
                }
            } catch (ClaudeSDKException e) {
                // Interrupted: the read was cut short.
            }
        });
        Thread.sleep(millis);
        reader.interrupt();
        reader.join(5000);
        assertThat(reader.isAlive()).isFalse();
        return seen;
    }

    /** Runs {@code body} on its own thread, collecting into {@code seen}. */
    static Thread consume(ClaudeSDKClient client, List<String> seen) {
        return Threads.start("consume-", () -> {
            for (Message m : client.receiveResponse()) {
                seen.add(describe(m));
            }
        });
    }

    static void awaitSeen(List<String> seen, String what) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!seen.contains(what)) {
            assertThat(System.nanoTime() < deadline).as("timed out waiting for " + what).isTrue();
            Thread.sleep(10);
        }
    }

    static List<String> results(List<String> got) {
        return got.stream().filter(m -> m.startsWith("result:")).toList();
    }

    static long millisSince(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    /** Runs {@code body} with the idle-result grace shortened. */
    static void withGrace(Duration grace, ThrowingRunnable body) throws Exception {
        Duration saved = ClaudeSDKClient.idleResultGrace;
        ClaudeSDKClient.idleResultGrace = grace;
        try {
            body.run();
        } finally {
            ClaudeSDKClient.idleResultGrace = saved;
        }
    }

    @FunctionalInterface
    interface ThrowingRunnable {
        void run() throws Exception;
    }

    // ------------------------------------------------------------------
    // Tests
    // ------------------------------------------------------------------

    @Test
    void oldCliWithoutStateEventsStopsAtFirstResult() {
        ScriptedCLI transport = new ScriptedCLI(steps(launchTurn(), backgroundTurn()), steps(prompt2Turn()));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            assertThat(collect(client)).containsExactly("init", "assistant:Launching background agent",
                    "task_started", "result:LAUNCHED");
            client.query("prompt 2");
            // Unchanged behavior: with no state to go on, the background
            // turn's result ends the next call.
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
        }
    }

    /**
     * The CLI's print host order: 'idle' follows the last result. Every frame
     * of a prompt is queued at once, so the reader is at the final 'idle'
     * before the consumer reaches the first result: the state that counts is
     * the consumer's, not the reader's.
     */
    @Test
    void waitsForIdleAfterBackgroundTurn() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn(), backgroundTurn(), state("idle")),
                steps(state("running"), prompt2Turn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            assertThat(collect(client)).containsExactly("init", "assistant:Launching background agent",
                    "task_started", "result:LAUNCHED", "task_notification", "init",
                    "assistant:The background agent found X", "result:BACKGROUND_FOLLOWUP");
            client.query("prompt 2");
            assertThat(collect(client)).containsExactly("init", "assistant:Answer to prompt 2", "result:ANSWER_2");
            assertThat(drain(client)).isEmpty();
        }
    }

    /** Hosts that flush 'idle' ahead of the result: the open turn's result ends it. */
    @Test
    void idleJustBeforeTheOwedTurnsResult() {
        List<Object> background = steps(allBut(backgroundTurn()), state("idle"), last(backgroundTurn()));
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn(), background),
                steps(state("running"), allBut(prompt2Turn()), state("idle"), last(prompt2Turn())));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.get(3)).isEqualTo("result:LAUNCHED");
            assertThat(got.get(got.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
            client.query("prompt 2");
            List<String> second = collect(client);
            assertThat(second.get(second.size() - 1)).isEqualTo("result:ANSWER_2");
        }
    }

    /**
     * Only a result or a session-state frame can end the wait on 'idle'. Here
     * the CLI flushes 'idle' ahead of the owed turn's result, and a finished
     * shell's task_notification arrives while the state still reads 'idle'.
     */
    @Test
    void aShellNotificationWhileIdleDoesNotEndTheWait() {
        Map<String, Object> shellDone = with(taskNotification(), "task_id", "shell-1", "uuid", "u3");
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), launchTurn(), taskNotification(), init(),
                state("idle"), shellDone, assistant("The background agent found X"),
                result("BACKGROUND_FOLLOWUP", BG_ORIGIN)));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.subList(got.size() - 5, got.size())).containsExactly("task_notification", "init",
                    "task_notification", "assistant:The background agent found X", "result:BACKGROUND_FOLLOWUP");
        }
    }

    /**
     * The CLI does not stay 'running' for a background shell, so the response
     * ends at 'idle'. The turn the shell's completion starts later is read by
     * the next call, which ends at the next 'idle'.
     */
    @Test
    void aShellThatFinishesAfterIdleIsLeftForTheNextRead() {
        Map<String, Object> shellDone = with(taskNotification(), "task_id", "shell-1", "uuid", "u3");
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(), result("STARTED_TESTS"),
                state("idle"), 0.05, shellDone, state("running"), init(), assistant("The tests passed"),
                result("SHELL_FOLLOWUP", BG_ORIGIN), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("run the tests in the background");
            assertThat(collect(client)).containsExactly("init", "result:STARTED_TESTS");
            assertThat(collect(client)).containsExactly("task_notification", "init", "assistant:The tests passed",
                    "result:SHELL_FOLLOWUP");
        }
    }

    @Test
    void returnsAtResultWhenAlreadyIdle() {
        // 0.5 s pause after the result: returning must not wait on it.
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), state("idle"), result("DONE"), 0.5, init()));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("hi");
            long start = System.nanoTime();
            assertThat(collect(client)).containsExactly("init", "result:DONE");
            assertThat(millisSince(start)).isLessThan(300);
        }
    }

    @Test
    void trailingIdleIsConsumedAndAStaleOneIsIgnored() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), result("ONE"), state("idle")),
                steps(state("running"), init(), result("TWO"), state("idle")),
                steps(state("running"), prompt2Turn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("one");
            assertThat(collect(client)).containsExactly("init", "result:ONE");
            client.query("two");
            // Breaking out at the result leaves this turn's 'idle' queued ...
            assertThat(firstResult(client)).containsExactly("init", "result:TWO");
            // ... and the next call must not end on it.
            client.query("prompt 2");
            assertThat(collect(client)).containsExactly("init", "assistant:Answer to prompt 2", "result:ANSWER_2");
        }
    }

    @Test
    void offByDefaultStopsAtTheFirstResult() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn(), backgroundTurn(), state("idle")));
        try (ClaudeSDKClient client = connect(ClaudeAgentOptions.defaults(), transport)) {
            client.query("start a background agent");
            assertThat(collect(client)).containsExactly("init", "assistant:Launching background agent",
                    "task_started", "result:LAUNCHED");
            // As before, the background turn is left for the next read.
            assertThat(collect(client)).containsExactly("task_notification", "init",
                    "assistant:The background agent found X", "result:BACKGROUND_FOLLOWUP");
            assertThat(drain(client)).isEmpty();
        }
    }

    /**
     * Callers who asked for session-state events themselves
     * (CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS) still get the old stop.
     */
    @Test
    void offByDefaultStopsAtTheFirstResultWithStateEventsOn() {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running", false), launchTurn(), backgroundTurn(),
                state("idle", false)));
        try (ClaudeSDKClient client = connect(ClaudeAgentOptions.defaults(), transport)) {
            client.query("start a background agent");
            assertThat(collect(client)).containsExactly("state:running", "init",
                    "assistant:Launching background agent", "task_started", "result:LAUNCHED");
        }
    }

    @Test
    void offByDefaultWritesPromptsUnchanged() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(steps(), steps());
        Map<String, Object> streamed = map("type", "user", "message", map("role", "user", "content", "x"),
                "parent_tool_use_id", null);
        try (ClaudeSDKClient client = connect(ClaudeAgentOptions.defaults(), transport)) {
            client.query("hi");
            client.query(List.of(streamed).iterator());
        }
        assertThat(transport.raw).hasSize(2);
        assertThat(MAPPER.readValue(transport.raw.get(0), Map.class)).isEqualTo(map("type", "user",
                "message", map("role", "user", "content", "hi"), "parent_tool_use_id", null,
                "session_id", "default"));
        assertThat(MAPPER.readValue(transport.raw.get(1), Map.class)).isEqualTo(map("type", "user",
                "message", map("role", "user", "content", "x"), "parent_tool_use_id", null,
                "session_id", "default"));
    }

    @Test
    void offByDefaultTheReaderDropsHostOnlyFrames() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(), result("ONE"), state("idle")));
        try (ClaudeSDKClient client = connect(ClaudeAgentOptions.defaults(), transport)) {
            client.query("one");
            Thread.sleep(200);
            // Read the stream raw, below every consumer-side filter.
            QueryHandler q = handler(client);
            List<Object> frames = new ArrayList<>();
            Map<String, Object> frame;
            while ((frame = q.receiveFrame(System.nanoTime(), null)) != null) {
                frames.add(frame.get("type"));
            }
            assertThat(frames).containsExactly("system", "result");
        }
    }

    @Test
    void stateFramesHiddenUnlessCallerOptedIn() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), result("ONE"), state("idle")),
                steps(state("running", false), init(), result("TWO"), state("idle", false)));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("one");
            assertThat(collect(client)).containsExactly("init", "result:ONE");
            // Unmarked frames (CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS set by
            // the caller) are the caller's, including the 'idle' that ends
            // the response.
            client.query("two");
            assertThat(collect(client)).containsExactly("state:running", "init", "result:TWO", "state:idle");
        }
    }

    @Test
    void receiveMessagesHidesHostOnlyFrames() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(), result("ONE"), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("one");
            assertThat(drain(client)).containsExactly("init", "result:ONE");
            // The same through the public iterator.
            transport.finish();
        }
        ScriptedCLI again = new ScriptedCLI(steps(state("running"), init(), result("ONE"), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), again)) {
            client.query("one");
            again.finish();
            List<String> seen = new ArrayList<>();
            client.receiveMessages().forEachRemaining(m -> seen.add(describe(m)));
            assertThat(seen).containsExactly("init", "result:ONE");
        }
    }

    /** The CLI reports 'idle' once its queue drains, not after every turn. */
    @Test
    void backToBackPromptsEachGetTheirOwnResponse() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), assistant("a1"), result("A")),
                steps(init(), assistant("b1"), result("B"), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            client.query("b");
            assertThat(collect(client)).containsExactly("init", "assistant:a1", "result:A");
            assertThat(collect(client)).containsExactly("init", "assistant:b1", "result:B");
        }
    }

    @Test
    void resultWithQueuedTurnsEndsTheResponse() {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(),
                with(result("A"), "queued_turn_count", 1), init(), result("B"), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            assertThat(collect(client)).containsExactly("init", "result:A");
        }
    }

    @Test
    void promptSentFromTheLoopBodyEndsTheWait() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn()),
                steps(backgroundTurn(), prompt2Turn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> first = new ArrayList<>();
            for (Message m : client.receiveResponse()) {
                first.add(describe(m));
                if (m instanceof ResultMessage) {
                    client.query("prompt 2");
                }
            }
            assertThat(first.get(first.size() - 1)).isEqualTo("result:LAUNCHED");
            assertThat(results(collect(client))).containsExactly("result:BACKGROUND_FOLLOWUP", "result:ANSWER_2");
        }
    }

    @Test
    void promptSentFromAnotherThreadWakesTheWait() throws Exception {
        // The second prompt's frames come 1 s after it is written, so only the
        // prompt being written can end the wait in time.
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn()),
                steps(1.0, prompt2Turn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> seen = Collections.synchronizedList(new ArrayList<>());
            Thread consumer = consume(client, seen);
            awaitSeen(seen, "result:LAUNCHED");
            long sent = System.nanoTime();
            client.query("prompt 2");
            consumer.join(2000);
            assertThat(consumer.isAlive()).isFalse();
            assertThat(millisSince(sent)).isLessThan(500);
            assertThat(seen.get(seen.size() - 1)).isEqualTo("result:LAUNCHED");
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:ANSWER_2");
        }
    }

    @Test
    void backgroundResultAheadOfTheCallersAnswerIsReadThrough() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn()),
                steps(allBut(backgroundTurn()), with(last(backgroundTurn()), "queued_turn_count", 1),
                        prompt2Turn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> got = firstResult(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:LAUNCHED");
            client.query("prompt 2");
            assertThat(results(collect(client))).containsExactly("result:BACKGROUND_FOLLOWUP", "result:ANSWER_2");
        }
    }

    @Test
    void idleLeftOverFromABackgroundTurnDoesNotEndTheNextCall() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), allBut(launchTurn()), echo(last(launchTurn()), 0), backgroundTurn(),
                        state("idle")),
                steps(state("running"), allBut(prompt2Turn()), echo(last(prompt2Turn()), 1), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> got = firstResult(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:LAUNCHED");
            Thread.sleep(50); // the background turn reaches the buffer
            client.query("prompt 2");
            assertThat(results(collect(client))).containsExactly("result:BACKGROUND_FOLLOWUP", "result:ANSWER_2");
        }
    }

    @Test
    void aResultNamingNoPromptAfterIdleDoesNotStallTheCall() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), echo(result("A"), 0), state("idle")),
                steps(state("idle"), result("NAMES_NO_PROMPT")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            List<String> first = collect(client);
            assertThat(first.get(first.size() - 1)).isEqualTo("result:A");
            client.query("b");
            withGrace(Duration.ofMillis(50), () -> {
                List<String> got = collect(client);
                assertThat(got.get(got.size() - 1)).isEqualTo("result:NAMES_NO_PROMPT");
            });
        }
    }

    /**
     * Two prompts answered by one turn leave the prompt count one too high.
     * Calls then stop at their own answer, and a background turn is read by
     * the next call on its way to that call's answer instead.
     */
    @Test
    void coalescedPromptsStillKeepBackgroundResultsOutOfAnswers() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), result("A+B")),
                steps(),
                steps(state("running"), launchTurn(), backgroundTurn()),
                steps(prompt2Turn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            client.query("b");
            assertThat(collect(client)).containsExactly("init", "result:A+B");
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:LAUNCHED");
            client.query("prompt 2");
            assertThat(results(collect(client))).containsExactly("result:BACKGROUND_FOLLOWUP", "result:ANSWER_2");
        }
    }

    @Test
    void idleAfterCoalescedPromptsResetsTheCount() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), result("A+B"), state("idle")),
                steps(),
                steps(state("running"), launchTurn(), backgroundTurn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            client.query("b");
            assertThat(collect(client)).containsExactly("init", "result:A+B");
            assertThat(drain(client)).isEmpty(); // takes the trailing 'idle'
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
        }
    }

    @Test
    void mergedBatchAnswersEveryPromptItLists() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init()),
                steps((Function<ScriptedCLI, Map<String, Object>>) cli -> with(result("A+B"),
                        "user_message_uuid", cli.uuids(1).get(0), "user_message_uuids", cli.uuids(0, 1)),
                        state("idle")),
                steps(state("running"), allBut(launchTurn()), echo(last(launchTurn()), 2), backgroundTurn(),
                        state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            client.query("b");
            assertThat(collect(client)).containsExactly("init", "result:A+B");
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
        }
    }

    @Test
    void promptFoldedIntoABackgroundTurnCountsAsAnswered() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn()),
                steps(allBut(backgroundTurn()),
                        (Function<ScriptedCLI, Map<String, Object>>) cli -> with(last(backgroundTurn()),
                                "user_message_uuids", cli.uuids(1)),
                        state("idle")),
                steps(state("running"), allBut(launchTurn()), echo(last(launchTurn()), 2), backgroundTurn(),
                        state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> got = firstResult(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:LAUNCHED");
            client.query("prompt 2, taken in by the background turn");
            got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
            client.query("start another background agent");
            got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
        }
    }

    @Test
    void promptsCarryAUuidAndACallersUuidIsKept() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(steps(), steps(), steps());
        Map<String, Object> mine = map("type", "user", "message", map("role", "user", "content", "x"),
                "parent_tool_use_id", null, "uuid", "mine");
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("hi");
            client.query(List.of(mine).iterator());
            assertThat(handler(client).unansweredPrompts()).isEqualTo(2);
        }
        assertThat((String) transport.prompts.get(0).get("uuid")).hasSize(36);
        assertThat(transport.prompts.get(1).get("uuid")).isEqualTo("mine");
        // The caller's map is left as it was.
        assertThat(mine).containsEntry("uuid", "mine").doesNotContainKey("session_id");
    }

    @Test
    void anEmptyUuidIsReplaced() {
        ScriptedCLI transport = new ScriptedCLI(steps());
        Map<String, Object> prompt = map("type", "user", "message", map("role", "user", "content", "x"),
                "parent_tool_use_id", null, "uuid", "");
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query(List.of(prompt).iterator());
        }
        assertThat((String) transport.prompts.get(0).get("uuid")).hasSize(36);
    }

    @Test
    void theInitialPromptOfConnectIsTracked() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(), result("HI"), state("idle")));
        try (ClaudeSDKClient client = new ClaudeSDKClient(optedIn(), transport)) {
            client.connect("hi");
            assertThat((String) transport.prompts.get(0).get("uuid")).hasSize(36);
            assertThat(collect(client)).containsExactly("init", "result:HI");
            assertThat(handler(client).unansweredPrompts()).isZero();
        }
    }

    @Test
    void promptSentEndsACallMadeOnlyToReadBackgroundResults() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn(), 0.05, backgroundTurn()),
                steps(prompt2Turn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> got = firstResult(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:LAUNCHED");
            List<String> seen = Collections.synchronizedList(new ArrayList<>());
            Thread consumer = consume(client, seen);
            awaitSeen(seen, "result:BACKGROUND_FOLLOWUP");
            client.query("prompt 2");
            consumer.join(2000);
            assertThat(consumer.isAlive()).isFalse();
            assertThat(seen.get(seen.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
            got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:ANSWER_2");
        }
    }

    /**
     * A call is cut short while it waits for a background agent. interrupt()
     * then stops the agent, and the CLI goes idle with no result to read. A
     * prompt sent at once is still answered.
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void drainingAfterAnInterruptBetweenTurnsEndsAtIdle(boolean drainFirst) throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), allBut(launchTurn()), echo(last(launchTurn()), 0)),
                steps(state("running"), allBut(prompt2Turn()), echo(last(prompt2Turn()), 1)));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            collectFor(client, 100);
            client.interrupt();
            transport.push(with(taskNotification(), "status", "stopped"));
            transport.push(state("idle"));
            if (drainFirst) {
                assertThat(collect(client)).containsExactly("task_notification");
            }
            client.query("prompt 2");
            List<String> got = firstResult(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:ANSWER_2");
        }
    }

    /**
     * An idle ahead of any result can be left over from a call that stopped
     * at its result. It ends nothing, unless interrupt() was called after
     * that.
     */
    @Test
    void anUnreadIdleDoesNotEndAReadBegunBeforeTheNextPrompt() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), echo(result("ONE"), 0), state("idle")),
                steps(state("running"), allBut(prompt2Turn()), echo(last(prompt2Turn()), 1)));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("one");
            client.interrupt();
            assertThat(firstResult(client)).containsExactly("init", "result:ONE");
            List<String> seen = Collections.synchronizedList(new ArrayList<>());
            Thread consumer = Threads.start("consume-", () -> seen.addAll(firstResult(client)));
            Thread.sleep(50);
            client.query("prompt 2");
            consumer.join(5000);
            assertThat(consumer.isAlive()).isFalse();
            assertThat(seen.get(seen.size() - 1)).isEqualTo("result:ANSWER_2");
        }
    }

    @Test
    void idleInAnOpenTurnGetsAShortGrace() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn(), taskNotification(), init(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            withGrace(Duration.ofMillis(50), () -> {
                List<String> got = collect(client);
                assertThat(got.get(got.size() - 1)).isEqualTo("init");
            });
        }
    }

    /**
     * As before this option existed, only session-state frames marked
     * sdk_host_only are kept from the caller.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void onlySessionStateFramesAreHiddenAsHostOnly(boolean opted) {
        Map<String, Object> other = map("type", "system", "subtype", "other", "sdk_host_only", true);
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), other, result("ONE"), state("idle")));
        ClaudeAgentOptions options = opted ? optedIn() : ClaudeAgentOptions.defaults();
        try (ClaudeSDKClient client = connect(options, transport)) {
            client.query("one");
            transport.finish();
            assertThat(collect(client)).containsExactly("init", "other", "result:ONE");
        }
    }

    /** With no background agent tracked, the ceiling ends the wait. */
    @Test
    void ceilingEndsTheWaitWhenIdleNeverComes() {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(), result("ONE")));
        try (ClaudeSDKClient client = connect(optedIn("50"), transport)) {
            client.query("one");
            long start = System.nanoTime();
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:ONE");
            assertThat(millisSince(start)).isBetween(40L, 1000L);
        }
    }

    @Test
    void idleInAnOpenTurnWithoutItsResultIsBounded() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn(), taskNotification(), init(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn("50"), transport)) {
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("init");
        }
    }

    @Test
    void disconnectWhileWaitingEndsTheResponse() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), launchTurn()));
        ClaudeSDKClient client = connect(optedIn(), transport);
        client.query("start a background agent");
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread consumer = Threads.start("consume-", () -> {
            try {
                for (Message m : client.receiveResponse()) {
                    seen.add(describe(m));
                }
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        awaitSeen(seen, "result:LAUNCHED");
        client.disconnect();
        consumer.join(2000);
        assertThat(consumer.isAlive()).isFalse();
        assertThat(failure.get()).isNull();
        assertThat(seen.get(seen.size() - 1)).isEqualTo("result:LAUNCHED");
    }

    /**
     * At the first result, as apps written for the default behavior may do,
     * and in the turn that handles the background agent.
     */
    @ParameterizedTest
    @ValueSource(strings = { "result:LAUNCHED", "assistant:The background agent found X" })
    void disconnectInTheLoopBodyEndsTheResponse(String stopAt) {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), launchTurn(), backgroundTurn()));
        ClaudeSDKClient client = connect(optedIn(), transport);
        client.query("start a background agent");
        List<String> seen = new ArrayList<>();
        for (Message m : client.receiveResponse()) {
            seen.add(describe(m));
            if (seen.get(seen.size() - 1).equals(stopAt)) {
                client.disconnect();
            }
        }
        assertThat(seen.get(seen.size() - 1)).isEqualTo(stopAt);
    }

    @ParameterizedTest
    @CsvSource({ "receiveResponse,false", "receiveResponse,true", "receiveMessages,false",
            "receiveMessages,true" })
    void disconnectInTheLoopBodyBeforeAnyResult(String read, boolean opted) {
        ScriptedCLI transport = new ScriptedCLI(steps(init(), assistant("one"), assistant("two")));
        ClaudeAgentOptions options = ClaudeAgentOptions.builder().waitForBackgroundAgents(opted).build();
        ClaudeSDKClient client = connect(options, transport);
        client.query("hi");
        List<String> seen = new ArrayList<>();
        Iterator<Message> messages = "receiveResponse".equals(read)
                ? client.receiveResponse().iterator()
                : client.receiveMessages();
        while (messages.hasNext()) {
            Message m = messages.next();
            seen.add(describe(m));
            if (seen.get(seen.size() - 1).equals("assistant:one")) {
                client.disconnect();
            }
        }
        // What was already buffered is dropped.
        assertThat(seen).containsExactly("init", "assistant:one");
    }

    /**
     * The reader is in its loop body, not waiting for a message, when another
     * thread disconnects.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void disconnectFromAnotherThreadEndsABusyReader(boolean opted) throws Exception {
        ScriptedCLI transport = new ScriptedCLI(steps(init(), assistant("one"), assistant("two")));
        ClaudeAgentOptions options = ClaudeAgentOptions.builder().waitForBackgroundAgents(opted).build();
        ClaudeSDKClient client = connect(options, transport);
        client.query("hi");
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch disconnected = new CountDownLatch(1);
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread consumer = Threads.start("consume-", () -> {
            try {
                for (Message m : client.receiveResponse()) {
                    seen.add(describe(m));
                    busy.countDown();
                    disconnected.await();
                }
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        assertThat(busy.await(2, TimeUnit.SECONDS)).isTrue();
        client.disconnect();
        disconnected.countDown();
        consumer.join(2000);
        assertThat(consumer.isAlive()).isFalse();
        assertThat(failure.get()).isNull();
        assertThat(seen).containsExactly("init");
    }

    @Test
    void ceilingCountsOnlyTheWaitBetweenTurns() {
        // Ceiling 100 ms. The owed turn starts after 50 ms and then runs for
        // 300 ms; the host then answers a callback for 300 ms. Neither counts.
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), launchTurn(), 0.05, taskNotification(),
                init(), 0.3, assistant("The background agent found X"), result("BACKGROUND_FOLLOWUP", BG_ORIGIN),
                state("requires_action"), 0.3, state("running"), init(), result("SECOND_FOLLOWUP", BG_ORIGIN),
                state("idle")));
        try (ClaudeSDKClient client = connect(optedIn("100"), transport)) {
            client.query("start a background agent");
            assertThat(results(collect(client))).containsExactly("result:LAUNCHED", "result:BACKGROUND_FOLLOWUP",
                    "result:SECOND_FOLLOWUP");
        }
    }

    @Test
    void ceilingZeroWaitsWithoutLimit() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn(), 0.2, backgroundTurn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn("0"), transport)) {
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
        }
    }

    @Test
    void streamEndDuringTheWaitReturnsAtOnce() {
        // 'running', a result, then stdout ends with no 'idle'. The default
        // ceiling (10 min) must play no part.
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), launchTurn()));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            transport.finish();
            long start = System.nanoTime();
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:LAUNCHED");
            assertThat(millisSince(start)).isLessThan(1000);
        }
    }

    @Test
    void cliExitAfterErrorResultDuringTheWaitRaisesResultException() {
        Map<String, Object> errorResult = with(result("API Error: overloaded"), "is_error", true);
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(), errorResult,
                new ProcessException("Command failed", 1, null)));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("hi");
            List<String> seen = new ArrayList<>();
            assertThatThrownBy(() -> {
                for (Message m : client.receiveResponse()) {
                    seen.add(describe(m));
                }
            }).isInstanceOf(ResultException.class).hasMessageContaining("overloaded");
            assertThat(seen).containsExactly("init", "result:API Error: overloaded");
        }
    }

    @Test
    void errorDuringTheWaitIsRaised() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn(), new IllegalStateException("CLI crashed")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> seen = new ArrayList<>();
            Iterator<Message> response = client.receiveResponse().iterator();
            assertThatThrownBy(() -> {
                while (response.hasNext()) {
                    seen.add(describe(response.next()));
                }
            }).isInstanceOf(IllegalStateException.class).hasMessageContaining("CLI crashed");
            assertThat(seen.get(seen.size() - 1)).isEqualTo("result:LAUNCHED");
            // A response that raised is over.
            assertThat(response.hasNext()).isFalse();
        }
    }

    /** A subagent's assistant message between turns leaves 'idle' in charge. */
    @Test
    void subagentTextDoesNotCountAsANewTurn() {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), launchTurn(),
                assistant("subagent progress", "toolu_1"), state("idle"), prompt2Turn()));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.subList(got.size() - 2, got.size())).containsExactly("result:LAUNCHED",
                    "assistant:subagent progress");
        }
    }

    @Test
    void waitsForIdleWithResultsThatNameTheirPrompts() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), allBut(launchTurn()), echo(last(launchTurn()), 0), backgroundTurn(),
                        state("idle")),
                steps(state("running"), allBut(prompt2Turn()), echo(last(prompt2Turn()), 1), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            assertThat(results(collect(client))).containsExactly("result:LAUNCHED", "result:BACKGROUND_FOLLOWUP");
            client.query("prompt 2");
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:ANSWER_2");
        }
    }

    /**
     * Prompts a and b are written together; the CLI answers a and goes idle
     * before b reaches it. Reading a's result and then that idle must not take
     * b as answered: b's own result still ends b's call (before the background
     * turn), and a prompt sent during b's wait still ends that wait.
     */
    @Test
    void aStaleIdleDoesNotCountALaterPromptAsAnswered() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), echo(result("A"), 0), state("idle")),
                steps(state("running"), allBut(launchTurn()), echo(last(launchTurn()), 1), 0.05,
                        backgroundTurn()),
                steps(allBut(prompt2Turn()), echo(last(prompt2Turn()), 2), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            client.query("start a background agent");
            assertThat(collect(client)).containsExactly("init", "result:A");
            List<String> seen = Collections.synchronizedList(new ArrayList<>());
            Thread consumer = consume(client, seen);
            awaitSeen(seen, "result:LAUNCHED");
            client.query("prompt 2");
            consumer.join(2000);
            assertThat(consumer.isAlive()).isFalse();
            assertThat(seen.get(seen.size() - 1)).isEqualTo("result:LAUNCHED");
            assertThat(results(collect(client))).containsExactly("result:BACKGROUND_FOLLOWUP", "result:ANSWER_2");
        }
    }

    @Test
    void aResultThatNamesOtherPromptsDoesNotAnswerOurs() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(),
                with(result("NOT_OURS"), "user_message_uuids", List.of("someone-else")), init(),
                echo(result("OURS"), 0), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("hi");
            assertThat(results(collect(client))).containsExactly("result:NOT_OURS", "result:OURS");
            assertThat(handler(client).unansweredPrompts()).isZero();
        }
    }

    @Test
    void aResultNamingOnePromptInUserMessageUuidAnswersIt() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running")),
                steps(init(), (Function<ScriptedCLI, Map<String, Object>>) cli -> with(result("B"),
                        "user_message_uuid", cli.uuids(1).get(0))));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            client.query("b");
            List<String> first = handler(client).unansweredPromptUuids();
            assertThat(firstResult(client)).containsExactly("init", "result:B");
            // b is taken off, not the oldest prompt.
            assertThat(handler(client).unansweredPromptUuids()).containsExactly(first.get(0));
        }
    }

    @Test
    void onceResultsListPromptsAResultListingNoneAnswersNone() throws Exception {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running")),
                steps(init(), echo(result("A"), 0), init(), result("UNLISTED")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            client.query("b");
            String bUuid = transport.uuids(1).get(0);
            assertThat(firstResult(client)).containsExactly("init", "result:A");
            assertThat(firstResult(client)).containsExactly("init", "result:UNLISTED");
            assertThat(handler(client).unansweredPromptUuids()).containsExactly(bUuid);
        }
    }

    /**
     * A UserPromptSubmit hook blocks a prompt sent during a turn. No result
     * ever names that prompt.
     */
    @Test
    void aPromptBlockedDuringATurnDoesNotStopTheWait() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init()),
                steps(doneWith(1, "completed"), launchTurn().subList(1, 3), echo(last(launchTurn()), 0),
                        doneWith(0, "completed"), backgroundTurn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("start a background agent");
            client.query("blocked");
            assertThat(results(collect(client))).containsExactly("result:LAUNCHED", "result:BACKGROUND_FOLLOWUP");
        }
    }

    @Test
    void anInterruptedTurnNamingNoPromptDoesNotStopLaterWaits() {
        List<Object> interruptedTurn = List.of(state("running"), init(),
                with(result(""), "subtype", "error_during_execution", "is_error", true));
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), init(), echo(result("A"), 0), state("idle")),
                steps(interruptedTurn, doneWith(1, "cancelled"), state("idle")),
                steps(state("running"), allBut(launchTurn()), echo(last(launchTurn()), 2), backgroundTurn(),
                        state("idle")),
                steps(interruptedTurn, doneWith(3, "cancelled"), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn(), transport)) {
            client.query("a");
            collect(client);
            client.query("to be interrupted");
            assertThat(firstResult(client)).containsExactly("init", "result:");
            client.query("start a background agent");
            assertThat(results(collect(client))).containsExactly("result:LAUNCHED", "result:BACKGROUND_FOLLOWUP");
            // Nor may the interrupted response wait for another answer.
            client.query("to be interrupted");
            long start = System.nanoTime();
            assertThat(collect(client)).containsExactly("init", "result:");
            assertThat(millisSince(start)).isLessThan(2000);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void malformedPromptListsAreIgnored(boolean opted) {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(),
                (Function<ScriptedCLI, Map<String, Object>>) cli -> {
                    Object own = transport0(cli);
                    return with(result("A"), "user_message_uuids", List.of(Map.of("x", 1), List.of(2), own, own));
                },
                state("idle")));
        ClaudeAgentOptions options = opted ? optedIn() : ClaudeAgentOptions.defaults();
        try (ClaudeSDKClient client = connect(options, transport)) {
            client.query("a");
            assertThat(collect(client)).containsExactly("init", "result:A");
        }
    }

    private static Object transport0(ScriptedCLI cli) {
        Object uuid = cli.prompts.get(0).get("uuid");
        return (uuid != null) ? uuid : "x";
    }

    /** The ceiling does not cut off a tracked background agent still running. */
    @Test
    void aBackgroundAgentStillRunningOutlastsTheCeiling() {
        ScriptedCLI transport = new ScriptedCLI(
                steps(state("running"), launchTurn(), 0.3, backgroundTurn(), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn("50"), transport)) {
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
        }
    }

    /**
     * Once the agent finishes, the turn that handles it gets the whole
     * ceiling, not what was left of the window the agent outlasted.
     */
    @Test
    void anAgentThatOutlastsTheCeilingGetsAFullCeilingAfterIt() {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), launchTurn(), 0.9, taskNotification(),
                0.3, init(), assistant("The background agent found X"), result("BACKGROUND_FOLLOWUP", BG_ORIGIN),
                state("idle")));
        try (ClaudeSDKClient client = connect(optedIn("500"), transport)) {
            client.query("start a background agent");
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("result:BACKGROUND_FOLLOWUP");
        }
    }

    /** With the agent done and no turn following, the ceiling ends the wait. */
    @Test
    void theCeilingStartsOverWhenTheLastAgentFinishes() {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), launchTurn(), 0.2, taskNotification()));
        try (ClaudeSDKClient client = connect(optedIn("100"), transport)) {
            client.query("start a background agent");
            long start = System.nanoTime();
            List<String> got = collect(client);
            assertThat(got.get(got.size() - 1)).isEqualTo("task_notification");
            assertThat(millisSince(start)).isBetween(250L, 1500L);
        }
    }

    @Test
    void theCeilingWaitsWhileAPermissionRequestIsOpen() {
        ScriptedCLI transport = new ScriptedCLI(steps(state("running"), init(), state("requires_action"),
                result("ASKED"), 0.3, state("running"), init(), result("AFTER_ANSWER", BG_ORIGIN), state("idle")));
        try (ClaudeSDKClient client = connect(optedIn("50"), transport)) {
            client.query("hi");
            assertThat(results(collect(client))).containsExactly("result:ASKED", "result:AFTER_ANSWER");
        }
    }

}
