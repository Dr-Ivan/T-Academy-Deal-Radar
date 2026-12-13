package academy.dealradar.config;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.type.LogicalType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Читает и проверяет JSON-конфиг до запуска сетевых запросов. */
public final class ConfigLoader {

    private static final String MIN_REQUEST_INTERVAL_MS = "minRequestIntervalMs";
    private static final String CACHE_TTL_MS = "cacheTtlMs";
    private static final String FX_URL = "fxUrl";

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(
                    DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .withCoercionConfig(
                    LogicalType.Textual,
                    config -> config.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                            .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                            .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    private ConfigLoader() {}

    public static AppConfig load(Path file) throws IOException {
        try (var input = Files.newInputStream(file)) {
            if (!(MAPPER.readTree(input) instanceof ObjectNode json)) {
                throw new IOException("Конфиг должен быть JSON-объектом");
            }
            if (!json.has(CACHE_TTL_MS)) {
                json.put(CACHE_TTL_MS, 0L);
            }
            if (!json.has(FX_URL)) {
                json.put(FX_URL, "");
            }
            for (var entry : json.path("providers")) {
                if (entry instanceof ObjectNode provider && !provider.has(MIN_REQUEST_INTERVAL_MS)) {
                    provider.put(MIN_REQUEST_INTERVAL_MS, 0L);
                }
            }
            return MAPPER.treeToValue(json, AppConfig.class);
        }
    }
}
