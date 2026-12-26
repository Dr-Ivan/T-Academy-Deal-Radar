package academy.dealradar.provider;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.io.IOException;

final class ProviderJson {

    private static final ObjectReader JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build()
            .readerFor(JsonNode.class);

    private ProviderJson() {}

    static JsonNode readObject(byte[] body) throws IOException {
        JsonNode json = JSON.readValue(body);
        if (json == null || !json.isObject()) {
            throw new IOException("Ожидался JSON-объект");
        }
        return json;
    }

    static ArrayNode requiredArray(JsonNode json, String field) throws IOException {
        if (json.path(field) instanceof ArrayNode array) {
            return array;
        }
        throw new IOException("Поле " + field + " должно быть массивом");
    }

    static long requiredLong(JsonNode json, String field) throws IOException {
        var value = json.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new IOException("Поле " + field + " должно быть целым числом в диапазоне long");
        }
        return value.longValue();
    }

    static int requiredInt(JsonNode json, String field) throws IOException {
        var value = json.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IOException("Поле " + field + " должно быть целым числом в диапазоне int");
        }
        return value.intValue();
    }

    static boolean requiredBoolean(JsonNode json, String field) throws IOException {
        var value = json.path(field);
        if (!value.isBoolean()) {
            throw new IOException("Поле " + field + " должно быть логическим значением");
        }
        return value.booleanValue();
    }

    static String requiredText(JsonNode json, String field) throws IOException {
        var value = json.path(field).textValue();
        if (value == null) {
            throw new IOException("Поле " + field + " должно быть строкой");
        }
        return value;
    }

    static IOException invalidResponse(String providerId, Exception failure) {
        return new IOException("Некорректный ответ " + providerId + ". " + failure.getMessage(), failure);
    }
}
