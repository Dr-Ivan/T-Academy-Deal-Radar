package academy.dealradar.provider;

import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.net.URI;
import java.util.Currency;
import java.util.List;

/** Преобразует ответ провайдера A в предложения Deal Radar. */
public final class ProviderAAdapter {

    private static final ObjectReader JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build()
            .readerFor(JsonNode.class);

    private ProviderAAdapter() {}

    public static List<Offer> parse(byte[] body, String productId, String providerId) throws IOException {
        try {
            JsonNode json = JSON.readValue(body);
            if (json == null || !json.isObject()) {
                throw new IOException("Ожидался JSON-объект");
            }
            if (json.isEmpty()) {
                return List.of();
            }
            return List.of(readOffer(json, productId, providerId));
        } catch (IOException | IllegalArgumentException failure) {
            throw new IOException("Некорректный ответ " + providerId + ". " + failure.getMessage(), failure);
        }
    }

    private static Offer readOffer(JsonNode json, String productId, String providerId) throws IOException {
        var price = json.path("price");
        if (!price.isIntegralNumber() || !price.canConvertToLong()) {
            throw new IOException("Поле price должно быть целым числом в диапазоне long");
        }

        var deliveryDays = json.path("deliveryDays");
        if (!deliveryDays.isIntegralNumber() || !deliveryDays.canConvertToInt()) {
            throw new IOException("Поле deliveryDays должно быть целым числом в диапазоне int");
        }

        var inStock = json.path("inStock");
        if (!inStock.isBoolean()) {
            throw new IOException("Поле inStock должно быть логическим значением");
        }

        var currency = Currency.getInstance(requiredText(json, "currency"));
        return new Offer(
                productId,
                providerId,
                requiredText(json, "title"),
                new Money(price.longValue(), currency),
                URI.create(requiredText(json, "link")),
                inStock.booleanValue(),
                deliveryDays.intValue());
    }

    private static String requiredText(JsonNode json, String field) throws IOException {
        var value = json.path(field).textValue();
        if (value == null) {
            throw new IOException("Поле " + field + " должно быть строкой");
        }
        return value;
    }
}
