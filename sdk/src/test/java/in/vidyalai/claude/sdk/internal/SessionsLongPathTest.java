package in.vidyalai.claude.sdk.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import in.vidyalai.claude.sdk.types.message.SDKSessionInfo;

/**
 * The long-path project-dir fallback, ported from the Python SDK's
 * {@code TestLongPathFallback} ({@code tests/test_sessions.py}) and
 * {@code TestDeleteSessionLongPathFallback} ({@code tests/test_session_mutations.py}).
 *
 * <p>The over-200-char prefix fallback must tolerate hash mismatches for the
 * SAME project path (older CLI Bun.hash vs SDK simpleHash) without resolving
 * a DIFFERENT project path that shares the 200-char sanitized prefix.
 *
 * <p>Points {@code user.home} at a temp dir, like the other session tests.
 * The worktree cases build real git repos (Python monkeypatches
 * {@code _get_worktree_paths}) and are skipped when git is missing.
 */
@SuppressWarnings("null")
class SessionsLongPathTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * A path whose sanitized form exceeds MAX_SANITIZED_LENGTH; subpaths of it
     * share the truncated 200-char prefix with each other.
     */
    private static final String LONG_BASE = "/" + "x".repeat(210);
    private static final String PROJECT_A = LONG_BASE + "/alpha";
    private static final String PROJECT_B = LONG_BASE + "/beta";

    @TempDir
    Path tempDir;
    private Path projects;
    private String originalHome;

    @BeforeEach
    void setUp() throws IOException {
        String configDir = System.getenv("CLAUDE_CONFIG_DIR");
        assumeTrue(configDir == null || configDir.isEmpty(), "CLAUDE_CONFIG_DIR overrides user.home");
        assumeTrue(!System.getProperty("os.name", "").toLowerCase().startsWith("windows"),
                "fixture paths are POSIX");
        Path home = tempDir.resolve("home");
        projects = home.resolve(".claude").resolve("projects");
        Files.createDirectories(projects);
        originalHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
    }

    @AfterEach
    void tearDown() {
        if (originalHome != null) {
            System.setProperty("user.home", originalHome);
        }
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private static String json(Map<String, Object> entry) {
        try {
            return MAPPER.writeValueAsString(entry);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, Object> entry(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    /**
     * Creates a project directory as the CLI would, with a foreign hash.
     * Older CLI builds hashed long paths with Bun.hash while this SDK uses
     * simpleHash, so their directory for the same path has a different suffix.
     */
    private Path makeCliProjectDir(String projectPath, String hashSuffix) throws IOException {
        String sanitized = Sessions.sanitizePath(projectPath);
        assertThat(sanitized.length()).as("fixture path must exceed MAX_SANITIZED_LENGTH").isGreaterThan(200);
        String name = sanitized.substring(0, 200) + "-" + hashSuffix;
        assertThat(name).as("fixture suffix must differ from simpleHash").isNotEqualTo(sanitized);
        return Files.createDirectories(projects.resolve(name));
    }

    /** The exact-name (SDK simpleHash) project dir. */
    private Path makeProjectDir(String projectPath) throws IOException {
        return Files.createDirectories(projects.resolve(Sessions.sanitizePath(projectPath)));
    }

    /** Creates a two-line session file; the first entry carries {@code cwd} when given. */
    private static String makeSessionFile(Path projectDir, String cwd) throws IOException {
        String sid = UUID.randomUUID().toString();
        Map<String, Object> first = entry("type", "user",
                "message", entry("role", "user", "content", "Hello Claude"));
        if (cwd != null) {
            first.put("cwd", cwd);
        }
        String second = json(entry("type", "assistant",
                "message", entry("role", "assistant", "content", "Hi there!")));
        writeLines(projectDir.resolve(sid + ".jsonl"), json(first), second);
        return sid;
    }

    private static void writeLines(Path file, String... lines) throws IOException {
        Files.writeString(file, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
    }

    private static List<String> ids(List<SDKSessionInfo> infos) {
        List<String> out = new ArrayList<>();
        for (SDKSessionInfo i : infos) {
            out.add(i.sessionId());
        }
        return out;
    }

    private static List<String> listIds(String directory) {
        return ids(Sessions.listSessions(directory, null, false));
    }

    // ---------------------------------------------------------------------
    // TestLongPathFallback
    // ---------------------------------------------------------------------

    @Test
    void hashMismatchStillResolves() throws IOException {
        // Compat: a CLI-created dir (foreign hash suffix) is still found.
        Path cliDir = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = makeSessionFile(cliDir, PROJECT_A);

        assertThat(listIds(PROJECT_A)).containsExactly(sid);
        assertThat(Sessions.getSessionInfo(sid, PROJECT_A)).isNotNull();
    }

    @Test
    void otherProjectSharingPrefixNotListed() throws IOException {
        assertThat(Sessions.sanitizePath(PROJECT_A).substring(0, 200))
                .isEqualTo(Sessions.sanitizePath(PROJECT_B).substring(0, 200));
        Path cliDir = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = makeSessionFile(cliDir, PROJECT_A);

        assertThat(listIds(PROJECT_B)).isEmpty();
        assertThat(Sessions.getSessionInfo(sid, PROJECT_B)).isNull();
    }

    @Test
    void twoLongProjectsSharingPrefixResolveSeparately() throws IOException {
        Path dirA = makeCliProjectDir(PROJECT_A, "bunaaa");
        Path dirB = makeCliProjectDir(PROJECT_B, "bunbbb");
        String sidA = makeSessionFile(dirA, PROJECT_A);
        String sidB = makeSessionFile(dirB, PROJECT_B);

        assertThat(listIds(PROJECT_A)).containsExactly(sidA);
        assertThat(listIds(PROJECT_B)).containsExactly(sidB);
    }

    @Test
    void relocatedStampOutranksStaleHeadCwd() throws IOException {
        // A transcript relocated into this project's dir (the CLI's /cd
        // handling) keeps its original cwd in the head; the appended
        // "relocated" stamp names its current home and must win.
        Path cliDir = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = UUID.randomUUID().toString();
        writeLines(cliDir.resolve(sid + ".jsonl"),
                json(entry("type", "user", "cwd", "/somewhere/else",
                        "message", entry("role", "user", "content", "hello"))),
                json(entry("type", "relocated", "relocatedCwd", PROJECT_A)));

        assertThat(listIds(PROJECT_A)).containsExactly(sid);
    }

    @Test
    void relocatedStampNestedInToolPayloadIgnored() throws IOException {
        // A tool payload shaped like a relocated entry must neither resolve
        // the nested path nor mask the genuine head cwd.
        Path cliDir = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = UUID.randomUUID().toString();
        Map<String, Object> toolUse = entry("type", "tool_use", "id", "x", "name", "mcp__foo__bar",
                "input", entry("type", "relocated", "relocatedCwd", PROJECT_B));
        writeLines(cliDir.resolve(sid + ".jsonl"),
                json(entry("type", "user", "cwd", PROJECT_A,
                        "message", entry("role", "user", "content", "hello"))),
                json(entry("type", "assistant",
                        "message", entry("role", "assistant", "content", List.of(toolUse)))));

        assertThat(listIds(PROJECT_B)).isEmpty();
        assertThat(listIds(PROJECT_A)).containsExactly(sid);
    }

    @Test
    void nestedCwdBeforeTopLevelStampIgnored() throws IOException {
        // The CLI stamps the top-level cwd after the message spread, so nested
        // objects serialize before it within the line. Only the top level counts.
        Path cliDir = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = UUID.randomUUID().toString();
        writeLines(cliDir.resolve(sid + ".jsonl"),
                json(entry("type", "user",
                        "message", entry("role", "user", "content", "run the tool"),
                        "toolUseResult", entry("cwd", PROJECT_B),
                        "cwd", PROJECT_A)));

        assertThat(listIds(PROJECT_B)).isEmpty();
        assertThat(listIds(PROJECT_A)).containsExactly(sid);
    }

    @Test
    void nestedOnlyCwdLineSkippedForLaterGenuineStamp() throws IOException {
        Path cliDir = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = UUID.randomUUID().toString();
        writeLines(cliDir.resolve(sid + ".jsonl"),
                json(entry("type", "summary", "summary", "earlier work",
                        "leafUuid", "22222222-2222-2222-2222-222222222222",
                        "toolUseResult", entry("cwd", PROJECT_B))),
                json(entry("type", "user",
                        "message", entry("role", "user", "content", "hi"),
                        "cwd", PROJECT_A)));

        assertThat(listIds(PROJECT_B)).isEmpty();
        assertThat(listIds(PROJECT_A)).containsExactly(sid);
    }

    @Test
    void exactDirResolvesWithoutCwdEvidence() throws IOException {
        // Back-compat: exact-name dirs (SDK simpleHash) need no content check.
        Path exactDir = makeProjectDir(PROJECT_A);
        String sid = makeSessionFile(exactDir, null);

        assertThat(listIds(PROJECT_A)).containsExactly(sid);
    }

    @Test
    void fallbackDirWithoutCwdEvidenceNotMatched() throws IOException {
        // A prefix-matched dir with no cwd evidence can't be told apart from
        // another project's directory, so it is not resolved.
        Path cliDir = makeCliProjectDir(PROJECT_A, "bunh4sh");
        makeSessionFile(cliDir, null);

        assertThat(listIds(PROJECT_A)).isEmpty();
    }

    @Test
    void longFirstPromptStillResolves() throws IOException {
        // The first entry with a cwd can end past the 64KB head window.
        Path cliDir = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = UUID.randomUUID().toString();
        writeLines(cliDir.resolve(sid + ".jsonl"),
                json(entry("type", "user", "uuid", UUID.randomUUID().toString(), "parentUuid", null,
                        "sessionId", sid,
                        "message", entry("role", "user", "content", "x".repeat(100_000)),
                        "cwd", PROJECT_A)));

        assertThat(Sessions.getSessionMessages(sid, PROJECT_A, null, 0)).hasSize(1);
    }

    @Test
    void unparseableSiblingDoesNotBreakLookup() throws IOException {
        // A prefix-sharing directory with lines that can't be parsed is skipped.
        Path other = makeCliProjectDir(PROJECT_B, "aaa");
        Files.writeString(other.resolve(UUID.randomUUID() + ".jsonl"),
                "{\"cwd\":" + "[".repeat(200_000) + "\n", StandardCharsets.UTF_8);
        Files.createDirectories(other.resolve("dir.jsonl"));
        Path cliDir = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = makeSessionFile(cliDir, PROJECT_A);

        assertThat(listIds(PROJECT_A)).containsExactly(sid);
    }

    // ---------------------------------------------------------------------
    // Worktree scan (real git repos)
    // ---------------------------------------------------------------------

    private static void git(Path cwd, String... args) throws IOException {
        List<String> cmd = new ArrayList<>(List.of("git", "-c", "user.email=t@example.com", "-c", "user.name=t",
                "-c", "commit.gpgsign=false"));
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(cwd.toFile()).redirectErrorStream(true);
        pb.environment().put("GIT_CONFIG_NOSYSTEM", "1");
        Process p;
        try {
            p = pb.start();
        } catch (IOException e) {
            assumeTrue(false, "git not available: " + e);
            return;
        }
        try {
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(p.waitFor(30, TimeUnit.SECONDS)).isTrue();
            if (p.exitValue() != 0) {
                throw new AssertionError("git " + String.join(" ", args) + ": " + out);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    /** A main repo plus a worktree at a long path; returns {main, worktree} real paths. */
    private String[] repoWithLongWorktree() throws IOException {
        Path repo = Files.createDirectories(tempDir.resolve("repo"));
        git(repo, "init", "-q");
        git(repo, "commit", "-q", "--allow-empty", "-m", "init");
        Path longBase = Files.createDirectories(tempDir.resolve("x".repeat(210)));
        Path wt = longBase.resolve("alpha");
        git(repo, "worktree", "add", "-q", "-b", "alpha", wt.toString());
        return new String[] { repo.toRealPath().toString(), wt.toRealPath().toString() };
    }

    @Test
    void worktreeScanVerifiesPrefixMatches() throws IOException {
        // Hash-mismatched dirs of real worktrees are found via cwd evidence;
        // prefix-sharing dirs of unrelated projects are not swept in.
        String[] paths = repoWithLongWorktree();
        String main = paths[0];
        String wtLong = paths[1];
        String otherLong = Path.of(wtLong).resolveSibling("beta").toString(); // not a worktree; same prefix

        String sidMain = makeSessionFile(makeProjectDir(main), main);
        String sidWt = makeSessionFile(makeCliProjectDir(wtLong, "bunh4sh"), wtLong);
        String sidOther = makeSessionFile(makeCliProjectDir(otherLong, "bunzzz"), otherLong);

        Set<String> found = new HashSet<>(ids(Sessions.listSessions(main, null, true)));
        assertThat(found).containsExactlyInAnyOrder(sidMain, sidWt);
        assertThat(found).doesNotContain(sidOther);
    }

    @Test
    void worktreeListingAgreesWithLookup() throws IOException {
        // Every session listed through a worktree can also be looked up.
        String[] paths = repoWithLongWorktree();
        String main = paths[0];
        String wtLong = paths[1];
        makeSessionFile(makeProjectDir(wtLong), wtLong);
        makeSessionFile(makeCliProjectDir(wtLong, "bunh4sh"), wtLong);

        List<SDKSessionInfo> sessions = Sessions.listSessions(main, null, true);
        assertThat(sessions).isNotEmpty();
        for (SDKSessionInfo s : sessions) {
            assertThat(Sessions.getSessionInfo(s.sessionId(), main)).isNotNull();
        }
    }

    // ---------------------------------------------------------------------
    // TestDeleteSessionLongPathFallback
    // ---------------------------------------------------------------------

    @Test
    void deleteDoesNotResolveOtherProjectSharingPrefix() throws IOException {
        // A wrong-directory prefix match would unlink another project's
        // session file and remove its subagent transcripts.
        Path dirA = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = makeSessionFile(dirA, PROJECT_A);
        Path fileA = dirA.resolve(sid + ".jsonl");
        Path subagents = Files.createDirectories(dirA.resolve(sid));
        Files.writeString(subagents.resolve("agent.jsonl"), "{}\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> SessionMutations.deleteSession(sid, PROJECT_B))
                .isInstanceOf(FileNotFoundException.class);

        assertThat(fileA).as("the other project's session file was deleted").exists();
        assertThat(subagents.resolve("agent.jsonl")).exists();
    }

    @Test
    void deleteOwnSessionWithHashMismatch() throws IOException {
        // Compat: deleting one's own session in a CLI-created (foreign hash) dir still works.
        Path dirA = makeCliProjectDir(PROJECT_A, "bunh4sh");
        String sid = makeSessionFile(dirA, PROJECT_A);

        SessionMutations.deleteSession(sid, PROJECT_A);
        assertThat(dirA.resolve(sid + ".jsonl")).doesNotExist();
    }
}
