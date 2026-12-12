package in.vidyalai.claude.sdk.types.control.request;

import java.io.IOException;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

/**
 * Reads a JSON boolean, and nothing else, as a {@link Boolean}.
 *
 * <p>
 * Jackson's default would coerce a string {@code "true"} or a number to a
 * boolean. A flag the CLI sets only as a JSON {@code true} must not be turned
 * on by anything else, as in the Python SDK's {@code value is True}: any
 * other value reads as {@code null} rather than failing the request.
 */
final class StrictBooleanDeserializer extends StdDeserializer<Boolean> {

    private static final long serialVersionUID = 1L;

    StrictBooleanDeserializer() {
        super(Boolean.class);
    }

    @Override
    public Boolean deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        JsonToken token = parser.currentToken();
        if (token == JsonToken.VALUE_TRUE) {
            return Boolean.TRUE;
        }
        if (token == JsonToken.VALUE_FALSE) {
            return Boolean.FALSE;
        }
        parser.skipChildren();
        return null;
    }

}
