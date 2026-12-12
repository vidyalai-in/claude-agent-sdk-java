package in.vidyalai.claude.sdk;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import in.vidyalai.claude.sdk.internal.PipeTransport;
import in.vidyalai.claude.sdk.internal.transport.SubprocessCLITransport;
import in.vidyalai.claude.sdk.types.session.InMemorySessionStore;
import in.vidyalai.claude.sdk.types.session.SessionKey;
import in.vidyalai.claude.sdk.types.session.SessionStoreEntry;

/**
 * {@code continueConversation} with a session store that holds nothing to
 * continue starts a fresh session through {@link ClaudeSDKClient#connect()}.
 * It must not fall back to {@code --continue}, which would pick up a local
 * transcript the store never had.
 *
 * <p>
 * Ports {@code TestClientIntegration::test_connect_continue_with_nothing_in_store_starts_fresh}
 * from the Python SDK's {@code tests/test_session_resume.py} (#1388). The
 * transport-level half is {@code TransportFlagValueTest#continueIsNotForwardedWithASessionStore}.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
@SuppressWarnings("null")
class ContinueWithEmptyStoreTest {

    @TempDir
    Path cwd;

    @ParameterizedTest
    @ValueSource(strings = { "empty", "only_sidechains" })
    void connectContinueWithNothingInStoreStartsFresh(String contents) throws Exception {
        InMemorySessionStore store = new InMemorySessionStore();
        if (contents.equals("only_sidechains")) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("type", "user");
            entry.put("isSidechain", true);
            store.append(new SessionKey(ClaudeSDK.projectKeyForDirectory(cwd), UUID.randomUUID().toString(), null),
                    List.of(SessionStoreEntry.of(entry)));
        }

        AtomicReference<ClaudeAgentOptions> captured = new AtomicReference<>();
        PipeTransport transport = new PipeTransport();
        ClaudeAgentOptions options = ClaudeAgentOptions.builder()
                .cwd(cwd)
                .sessionStore(store)
                .continueConversation(true)
                .cliPath(Path.of("/usr/bin/claude"))
                .build();
        ClaudeSDKClient client = ClaudeSDKClient.withTransportFactory(options, effective -> {
            captured.set(effective);
            return transport;
        });

        client.connect();
        client.disconnect();

        assertThat(captured.get()).as("the client built its transport").isNotNull();
        List<String> cmd = buildCommand(captured.get());
        assertThat(cmd).doesNotContain("--continue");
        assertThat(cmd).noneMatch(arg -> arg.startsWith("--resume"));
    }

    /** {@code SubprocessCLITransport.buildCommand()} is package-private. */
    @SuppressWarnings("unchecked")
    private static List<String> buildCommand(ClaudeAgentOptions options) throws Exception {
        SubprocessCLITransport transport = new SubprocessCLITransport(options);
        try {
            Method build = SubprocessCLITransport.class.getDeclaredMethod("buildCommand");
            build.setAccessible(true);
            return (List<String>) build.invoke(transport);
        } finally {
            transport.close();
        }
    }

}
