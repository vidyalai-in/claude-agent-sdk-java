package in.vidyalai.claude.sdk.internal.transport;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

/**
 * Reads option values out of a built CLI command. Mirrors the
 * {@code flag_values}, {@code flag_value} and {@code two_argument_value}
 * helpers of the Python SDK's {@code tests/test_transport.py}.
 */
@SuppressWarnings("null")
final class CommandArgs {

    private CommandArgs() {
    }

    /**
     * The values passed for {@code flag}, each expected as one
     * {@code --flag=value} argument.
     *
     * <p>
     * Fails if the flag appears on its own, which would mean its value was
     * passed as a separate argument.
     */
    static List<String> flagValues(List<String> cmd, String flag) {
        assertThat(cmd).as("%s was passed without its value attached", flag).doesNotContain(flag);
        String prefix = flag + "=";
        return cmd.stream()
                .filter(arg -> arg.startsWith(prefix))
                .map(arg -> arg.substring(prefix.length()))
                .toList();
    }

    /** The single value passed for {@code flag} as {@code --flag=value}. */
    static String flagValue(List<String> cmd, String flag) {
        List<String> values = flagValues(cmd, flag);
        assertThat(values).as("expected one %s=..., got %s", flag, values).hasSize(1);
        return values.get(0);
    }

    /**
     * The single value passed for {@code flag} as two arguments, the flag and
     * then the value.
     */
    static String twoArgumentValue(List<String> cmd, String flag) {
        assertThat(cmd).as("%s was passed as %s=..., expected two arguments", flag, flag)
                .noneMatch(arg -> arg.startsWith(flag + "="));
        assertThat(cmd.stream().filter(flag::equals).count()).as("expected %s once", flag).isEqualTo(1);
        return cmd.get(cmd.indexOf(flag) + 1);
    }

}
