package in.vidyalai.claude.sdk.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.fasterxml.jackson.core.JsonProcessingException;

/**
 * The {@link QueryHandler} pieces behind
 * {@code ClaudeAgentOptions.waitForBackgroundAgents} (Python SDK #1620,
 * {@code tests/test_receive_response_background.py}): prompt tracking,
 * {@code receiveFrame} with a deadline or a stop check, and the run-end
 * ceiling as a duration.
 *
 * <p>
 * Python's {@code tests/test_message_send_stream.py} tests the anyio send-stream
 * wrapper that wakes a waiting reader; Java has no such wrapper (the queue's
 * lock condition does that job), so those cases are covered here by the
 * wake-up and no-frame-lost tests instead.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
@SuppressWarnings("null")
class QueryHandlerReadUntilIdleTest {

    private final List<QueryHandler> handlers = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (QueryHandler h : handlers) {
            h.close();
        }
    }

    private QueryHandler handler(PipeTransport transport, boolean readUntilIdle) {
        QueryHandler handler = new QueryHandler(transport, true, null, null, null, null, null, null, null,
                false, false, false, QueryHandler.DEFAULT_RUN_END_CEILING_MS, readUntilIdle,
                Duration.ofSeconds(10), null);
        handlers.add(handler);
        transport.connect();
        handler.start();
        return handler;
    }

    private static Map<String, Object> init() {
        return Map.of("type", "system", "subtype", "init", "session_id", "s", "uuid", "u");
    }

    @Test
    void onlyUserMessagesCountAsPrompts() throws Exception {
        QueryHandler q = handler(new PipeTransport(), true);
        Map<String, Object> other = Map.of("type", "keep_alive");
        assertThat(q.trackPrompt(other)).isSameAs(other);
        assertThat(q.unansweredPrompts()).isZero();
    }

    @Test
    void withoutReadUntilIdlePromptsAreLeftUnchanged() throws Exception {
        QueryHandler q = handler(new PipeTransport(), false);
        Map<String, Object> prompt = Map.of("type", "user", "message", Map.of("role", "user", "content", "x"));
        assertThat(q.trackPrompt(prompt)).isSameAs(prompt);
        assertThat(q.unansweredPrompts()).isZero();
        assertThat(q.promptsWritten()).isZero();
    }

    @Test
    void aPromptThatCannotBeWrittenIsNotCounted() {
        QueryHandler q = handler(new PipeTransport(), true);
        Map<String, Object> unwritable = Map.of("type", "user",
                "message", Map.of("role", "user", "content", new Object()));
        assertThatThrownBy(() -> q.trackPrompt(unwritable)).isInstanceOf(JsonProcessingException.class);
        assertThat(q.unansweredPrompts()).isZero();
        assertThat(q.promptsWritten()).isZero();
    }

    @Test
    void receiveFrameWithDeadlineWakesForEachFrame() throws Exception {
        PipeTransport transport = new PipeTransport();
        QueryHandler q = handler(transport, false);
        AtomicReference<@Nullable Map<String, Object>> got = new AtomicReference<>();
        Thread consumer = Threads.start("consume-",
                () -> got.set(q.receiveFrame(System.nanoTime() + TimeUnit.SECONDS.toNanos(5), null)));
        Thread.sleep(50);
        long sent = System.nanoTime();
        transport.push(init());
        consumer.join(1000);
        assertThat(consumer.isAlive()).isFalse();
        assertThat(got.get()).isEqualTo(init());
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - sent)).isLessThan(1000);
    }

    /** Like a parked read, it takes close() as the end. */
    @Test
    void receiveFrameWithDeadlineEndsWhenClosedWhileParked() throws Exception {
        QueryHandler q = handler(new PipeTransport(), false);
        CompletableFuture<@Nullable Map<String, Object>> got = new CompletableFuture<>();
        Threads.start("consume-", () -> got.complete(q.receiveFrame(System.nanoTime() + TimeUnit.SECONDS.toNanos(5),
                null)));
        Thread.sleep(50);
        q.close();
        assertThat(got.get(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void aStopCheckEndsTheWaitWhenAPromptIsTracked() throws Exception {
        QueryHandler q = handler(new PipeTransport(), true);
        CompletableFuture<@Nullable Map<String, Object>> got = new CompletableFuture<>();
        long start = System.nanoTime();
        Threads.start("consume-", () -> got.complete(q.receiveFrame(null, () -> q.unansweredPrompts() > 0)));
        Thread.sleep(50);
        q.trackPrompt(new HashMap<>(Map.of("type", "user", "message", Map.of("role", "user", "content", "x"))));
        assertThat(got.get(1, TimeUnit.SECONDS)).isNull();
        // Woken by the prompt, not by the backstop's polling alone.
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(1000);
    }

    /** A frame already buffered is returned even past the deadline. */
    @Test
    void aBufferedFrameIsReturnedPastTheDeadline() throws Exception {
        PipeTransport transport = new PipeTransport();
        QueryHandler q = handler(transport, false);
        transport.push(init());
        PipeTransport.awaitUntil("the frame to be read", 5, () -> transport.taken() == 1);
        Thread.sleep(50);
        assertThat(q.receiveFrame(System.nanoTime() - TimeUnit.SECONDS.toNanos(1), null)).isEqualTo(init());
        assertThat(q.receiveFrame(System.nanoTime(), null)).isNull();
    }

    /** A deadline that passes takes nothing: the next read gets the frame. */
    @Test
    void noFrameIsLostAtTheDeadline() throws Exception {
        PipeTransport transport = new PipeTransport();
        QueryHandler q = handler(transport, false);
        for (int i = 0; i < 50; i++) {
            Map<String, Object> frame = Map.of("type", "system", "subtype", "init", "session_id", "s",
                    "uuid", "u" + i);
            Threads.start("push-", () -> transport.push(frame));
            Map<String, Object> got = q.receiveFrame(System.nanoTime() + TimeUnit.MICROSECONDS.toNanos(200), null);
            if (got == null) {
                got = q.receiveFrame(System.nanoTime() + TimeUnit.SECONDS.toNanos(5), null);
            }
            assertThat(got).isEqualTo(frame);
        }
    }

    @ParameterizedTest
    @CsvSource(value = { "NULL,600000", "1500,1500", "0,NULL", "-5,600000", "soon,600000" }, nullValues = "NULL")
    void runEndCeiling(@Nullable String value, @Nullable Long expectedMillis) {
        Map<String, String> env = (value == null) ? Map.of()
                : Map.of("CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS", value);
        Duration ceiling = QueryHandler.runEndCeiling(env, Map.of());
        if (expectedMillis == null) {
            assertThat(ceiling).isNull();
        } else {
            assertThat(ceiling).isEqualTo(Duration.ofMillis(expectedMillis));
        }
    }

    @Test
    void runEndCeilingIsCapped() {
        assertThat(QueryHandler.runEndCeiling(Map.of("CLAUDE_CODE_PRINT_BG_WAIT_CEILING_MS", "99999999999999"),
                Map.of())).isEqualTo(Duration.ofMillis(Integer.MAX_VALUE));
    }

    @Test
    void framePredicates() {
        Map<String, Object> hostOnly = Map.of("type", "system", "subtype", "session_state_changed",
                "state", "idle", "sdk_host_only", true);
        assertThat(QueryHandler.isSessionStateFrame(hostOnly)).isTrue();
        assertThat(QueryHandler.isHostOnlyFrame(hostOnly)).isTrue();
        assertThat(QueryHandler.isHostOnlyFrame(Map.of("type", "system", "subtype", "other",
                "sdk_host_only", true))).isFalse();
        assertThat(QueryHandler.startsMainTurn(init())).isTrue();
        Map<String, Object> subagent = new HashMap<>(Map.of("type", "assistant"));
        subagent.put("parent_tool_use_id", "toolu_1");
        assertThat(QueryHandler.startsMainTurn(subagent)).isFalse();
        assertThat(QueryHandler.startsMainTurn(Map.of("type", "stream_event"))).isTrue();
        assertThat(QueryHandler.isPromptedResult(Map.of("type", "result"))).isTrue();
        assertThat(QueryHandler.isPromptedResult(Map.of("origin", Map.of("kind", "human")))).isTrue();
        assertThat(QueryHandler.isPromptedResult(Map.of("origin", Map.of("kind", "task-notification")))).isFalse();
        assertThat(QueryHandler.queuedTurnCount(Map.of("queued_turn_count", 2))).isEqualTo(2);
        assertThat(QueryHandler.queuedTurnCount(Map.of("queued_turn_count", "2"))).isZero();
        assertThat(QueryHandler.queuedTurnCount(Map.of())).isZero();
    }

}
