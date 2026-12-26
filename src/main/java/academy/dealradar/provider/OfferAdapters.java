package academy.dealradar.provider;

import academy.dealradar.domain.Offer;
import java.io.IOException;
import java.util.List;
import java.util.Map;

public final class OfferAdapters {

    private static final Map<String, OfferAdapter> BY_PROVIDER_ID = Map.of(
            "provider-a", ProviderAAdapter::parse,
            "provider-b", ProviderBAdapter::parse,
            "provider-c", ProviderCAdapter::parse);

    private OfferAdapters() {}

    public static boolean supports(String providerId) {
        return BY_PROVIDER_ID.containsKey(providerId);
    }

    public static List<Offer> parse(byte[] body, String productId, String providerId) throws IOException {
        var adapter = BY_PROVIDER_ID.get(providerId);
        if (adapter == null) {
            throw new IllegalArgumentException("Для провайдера " + providerId + " нет адаптера");
        }
        return adapter.parse(body, productId, providerId);
    }
}
