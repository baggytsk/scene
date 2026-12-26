package scene.club;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** {질문 번호: 답}. 같은 번호가 두 번 오면 뒤의 것으로 덮지 않고 400으로 돌려보낸다 */
class AnswersDeserializer extends ValueDeserializer<Map<UUID, String>> {

    @Override
    public Map<UUID, String> deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.currentToken() != JsonToken.START_OBJECT) {
            return context.reportInputMismatch(this, "answers must be an object");
        }
        Map<UUID, String> answers = new LinkedHashMap<>();
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            UUID id;
            try {
                id = UUID.fromString(parser.currentName());
            } catch (IllegalArgumentException e) {
                return context.reportInputMismatch(this, "question id must be a UUID");
            }
            JsonToken value = parser.nextToken();
            if (value != JsonToken.VALUE_STRING && value != JsonToken.VALUE_NULL) {
                return context.reportInputMismatch(this, "answer must be a string");
            }
            if (answers.containsKey(id)) {
                return context.reportInputMismatch(this, "duplicate question id");
            }
            answers.put(id, value == JsonToken.VALUE_NULL ? null : parser.getString());
        }
        return answers;
    }
}
