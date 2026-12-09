package academy.dealradar.domain;

import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Optional;

/** Выбирает самое дешёвое доступное предложение в заданной валюте. */
public final class OfferSelector {

    private OfferSelector() {}

    public static Optional<Offer> selectBest(List<Offer> offers, Currency currency) {
        return offers.stream()
                .filter(Offer::available)
                .filter(offer -> currency.equals(offer.price().currency()))
                .min(Comparator.comparingLong(offer -> offer.price().amountMinor()));
    }
}
