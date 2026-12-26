package academy.dealradar.domain;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/** Динамика цены товара за заданный период. */
public record PriceTrend(
        String productId,
        Currency currency,
        Instant fromInclusive,
        Instant toInclusive,
        int observationCount,
        @Nullable Summary summary) {

    public static List<PriceTrend> calculate(
            List<String> productIds,
            Currency currency,
            Instant fromInclusive,
            Instant toInclusive,
            List<PriceObservation> observations) {
        var selectedIds = Set.copyOf(productIds);
        var byProduct = observations.stream()
                .filter(observation -> selectedIds.contains(observation.productId()))
                .filter(observation -> currency.equals(observation.currency()))
                .filter(observation -> !observation.checkedAt().isBefore(fromInclusive)
                        && !observation.checkedAt().isAfter(toInclusive))
                .collect(Collectors.groupingBy(PriceObservation::productId));

        return productIds.stream()
                .map(productId -> summarize(
                        productId, currency, fromInclusive, toInclusive, byProduct.getOrDefault(productId, List.of())))
                .toList();
    }

    public Optional<BigInteger> changeAmountMinor() {
        var prices = summary;
        if (observationCount < 2 || prices == null) {
            return Optional.empty();
        }
        return Optional.of(prices.lastAmountMinor().subtract(prices.firstAmountMinor()));
    }

    private static PriceTrend summarize(
            String productId,
            Currency currency,
            Instant fromInclusive,
            Instant toInclusive,
            List<PriceObservation> observations) {
        if (observations.isEmpty()) {
            return new PriceTrend(productId, currency, fromInclusive, toInclusive, 0, null);
        }

        var ordered = observations.stream()
                .sorted(Comparator.comparing(PriceObservation::checkedAt))
                .toList();
        var first = ordered.getFirst().amountMinor();
        var minimum = first;
        var maximum = first;
        for (var observation : ordered) {
            minimum = minimum.min(observation.amountMinor());
            maximum = maximum.max(observation.amountMinor());
        }

        var prices = new Summary(first, ordered.getLast().amountMinor(), minimum, maximum);
        return new PriceTrend(productId, currency, fromInclusive, toInclusive, ordered.size(), prices);
    }

    public record Summary(
            BigInteger firstAmountMinor,
            BigInteger lastAmountMinor,
            BigInteger minimumAmountMinor,
            BigInteger maximumAmountMinor) {}
}
