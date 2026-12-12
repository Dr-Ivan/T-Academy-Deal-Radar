package academy.dealradar.provider;

import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;

final class ProviderCAdapter {

    private static final Currency RUB = Currency.getInstance("RUB");

    private ProviderCAdapter() {}

    static List<Offer> parse(byte[] body, String productId, String providerId) throws IOException {
        try {
            var json = ProviderJson.readObject(body);
            var items = ProviderJson.requiredArray(json, "offers");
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
        var amountMinor = ProviderJson.requiredLong(item, "price_rub_minor");
        return new Offer(
                productId,
                providerId,
                ProviderJson.requiredText(item, "caption"),
                new Money(amountMinor, RUB),
                URI.create(ProviderJson.requiredText(item, "deeplink")),
                ProviderJson.requiredBoolean(item, "in_stock"),
                ProviderJson.requiredInt(item, "delivery_days"));
    }
}
