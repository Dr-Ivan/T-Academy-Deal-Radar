package academy.dealradar.domain;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Выбирает самое дешёвое доступное предложение в заданной валюте. */
public final class OfferSelector {
    private static final Comparator<ComparedOffer> BEST_OFFER_ORDER = Comparator.comparing(ComparedOffer::amountMinor)
            .thenComparingInt(candidate -> candidate.offer().deliveryDays())
            .thenComparing(candidate -> candidate.offer().providerId());

    private OfferSelector() {}

    public static Optional<Offer> selectBest(List<Offer> offers, Currency currency) {
        return selectComparable(offers, currency, ignored -> Optional.empty()).map(ComparedOffer::offer);
    }

    public static Optional<ComparedOffer> selectComparable(
            List<Offer> offers, Currency currency, Function<Money, Optional<BigInteger>> convertForeignPrice) {
        return offers.stream()
                .filter(Offer::available)
                .flatMap(offer -> {
                    var price = offer.price();
                    var amount = currency.equals(price.currency())
                            ? Optional.of(BigInteger.valueOf(price.amountMinor()))
                            : convertForeignPrice.apply(price);
                    return amount.map(minor -> new ComparedOffer(offer, minor, currency)).stream();
                })
                .min(BEST_OFFER_ORDER);
    }

    public record ComparedOffer(Offer offer, BigInteger amountMinor, Currency currency) {}
}
