package academy.dealradar.domain;

import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Optional;

/** Выбирает самое дешёвое доступное предложение в заданной валюте. */
public final class OfferSelector {

    private static final Comparator<Offer> BEST_OFFER_ORDER = Comparator.comparingLong(
                    (Offer offer) -> offer.price().amountMinor())
            .thenComparingInt(Offer::deliveryDays)
            .thenComparing(Offer::providerId);

    private OfferSelector() {}

    public static Optional<Offer> selectBest(List<Offer> offers, Currency currency) {
        return offers.stream()
                .filter(Offer::available)
                .filter(offer -> currency.equals(offer.price().currency()))
                .min(BEST_OFFER_ORDER);
    }
}
