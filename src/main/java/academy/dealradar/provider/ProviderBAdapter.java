package academy.dealradar.provider;

import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;

final class ProviderBAdapter {

    private ProviderBAdapter() {}

    static List<Offer> parse(byte[] body, String productId, String providerId) throws IOException {
        try {
            var json = ProviderJson.readObject(body);
            var items = ProviderJson.requiredArray(json, "items");
            var offers = new ArrayList<Offer>(items.size());
            for (var item : items) {
                offers.add(readOffer(item, productId, providerId));
            }
            return List.copyOf(offers);
        } catch (IOException | IllegalArgumentException failure) {
            throw ProviderJson.invalidResponse(providerId, failure);
        }
    }

    private static Offer readOffer(JsonNode item, String productId, String providerId) throws IOException {
        var cost = item.path("cost");
        var amountMinor = ProviderJson.requiredLong(cost, "amount");
        var currency = Currency.getInstance(ProviderJson.requiredText(cost, "currencyCode"));
        return new Offer(
                productId,
                providerId,
                ProviderJson.requiredText(item, "name"),
                new Money(amountMinor, currency),
                URI.create(ProviderJson.requiredText(item, "url")),
                ProviderJson.requiredBoolean(item, "available"),
                ProviderJson.requiredInt(item.path("shipping"), "days"));
    }
}
