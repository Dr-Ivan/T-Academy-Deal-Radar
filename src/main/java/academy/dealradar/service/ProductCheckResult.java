package academy.dealradar.service;

import academy.dealradar.domain.Offer;
import academy.dealradar.domain.OfferSelector;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public record ProductCheckResult(
        String productId,
        List<Offer> offers,
        Optional<OfferSelector.ComparedOffer> bestComparedOffer,
        List<String> successfulProviderIds,
        List<ProviderError> providerErrors,
        List<String> fxWarnings) {

    public ProductCheckResult {
        Objects.requireNonNull(productId);
        offers = List.copyOf(offers);
        Objects.requireNonNull(bestComparedOffer);
        successfulProviderIds = List.copyOf(successfulProviderIds);
        providerErrors = List.copyOf(providerErrors);
        fxWarnings = List.copyOf(fxWarnings);
    }

    public Optional<Offer> bestOffer() {
        return bestComparedOffer.map(OfferSelector.ComparedOffer::offer);
    }

    public record ProviderError(
            String providerId,
            @Nullable Integer httpStatus,
            @Nullable Long attempts,
            String message) {}
}
