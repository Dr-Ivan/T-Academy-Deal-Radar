package academy.dealradar.provider;

import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.util.Currency;
import java.util.List;

/** Преобразует ответ провайдера A в предложения Deal Radar. */
public final class ProviderAAdapter {

    private ProviderAAdapter() {}

    public static List<Offer> parse(byte[] body, String productId, String providerId) throws IOException {
        try {
            var json = ProviderJson.readObject(body);
            if (json.isEmpty()) {
                return List.of();
            }
            return List.of(readOffer(json, productId, providerId));
        } catch (IOException | IllegalArgumentException failure) {
            throw ProviderJson.invalidResponse(providerId, failure);
        }
    }

    private static Offer readOffer(JsonNode json, String productId, String providerId) throws IOException {
        var amountMinor = ProviderJson.requiredLong(json, "price");
        var deliveryDays = ProviderJson.requiredInt(json, "deliveryDays");
        var inStock = ProviderJson.requiredBoolean(json, "inStock");
        var currency = Currency.getInstance(ProviderJson.requiredText(json, "currency"));
        return new Offer(
                productId,
                providerId,
                ProviderJson.requiredText(json, "title"),
                new Money(amountMinor, currency),
                URI.create(ProviderJson.requiredText(json, "link")),
                inStock,
                deliveryDays);
    }
}
