package academy.dealradar.service;

import academy.dealradar.config.AppConfig;
import academy.dealradar.domain.PriceAlert;
import academy.dealradar.domain.PriceObservation;
import academy.dealradar.domain.PriceTrend;
import academy.dealradar.history.PriceHistoryStore;
import java.io.IOException;
import java.math.BigInteger;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;

/** Проверяет выбранные товары в порядке переданного списка. */
public final class CheckRunService {

    private final DealCheckService dealCheckService;
    private final PriceHistoryStore historyStore;
    private final Clock clock;

    public CheckRunService(DealCheckService dealCheckService, PriceHistoryStore historyStore, Clock clock) {
        this.dealCheckService = Objects.requireNonNull(dealCheckService);
        this.historyStore = Objects.requireNonNull(historyStore);
        this.clock = Objects.requireNonNull(clock);
    }

    public CheckRunResult check(AppConfig config, List<AppConfig.Product> products, int trendDays)
            throws IOException, InterruptedException, ExecutionException {
        if (trendDays < 0) {
            throw new IllegalArgumentException("Число суток для динамики цен должно быть неотрицательным");
        }
        var checkedAt = clock.instant();
        var results = new ArrayList<ProductCheckResult>(products.size());
        var prices = new LinkedHashMap<String, PriceObservation>();
        for (var product : products) {
            var result = dealCheckService.check(config, product.id());
            results.add(result);
            result.bestComparedOffer()
                    .ifPresent(best -> prices.put(
                            product.id(),
                            new PriceObservation(
                                    checkedAt,
                                    product.id(),
                                    best.offer().providerId(),
                                    best.currency(),
                                    best.amountMinor())));
        }

        var observations = List.copyOf(prices.values());
        var history =
                trendDays > 0 && observations.isEmpty() ? historyStore.snapshot() : historyStore.append(observations);
        var alerts = createAlerts(products, prices, history);

        var trends = List.<PriceTrend>of();
        if (trendDays > 0) {
            var combined = new ArrayList<>(history);
            combined.addAll(observations);
            trends = PriceTrend.calculate(
                    products.stream().map(AppConfig.Product::id).toList(),
                    config.currency(),
                    checkedAt.minus(trendDays, ChronoUnit.DAYS),
                    checkedAt,
                    combined);
        }
        return new CheckRunResult(checkedAt, results, alerts, trends);
    }

    private static List<PriceAlert> createAlerts(
            List<AppConfig.Product> products, Map<String, PriceObservation> prices, List<PriceObservation> history) {
        var previousPrices = new HashMap<String, BigInteger>();
        for (var entry : history) {
            var current = prices.get(entry.productId());
            if (current != null && current.currency().equals(entry.currency())) {
                previousPrices.put(entry.productId(), entry.amountMinor());
            }
        }

        var alerts = new ArrayList<PriceAlert>();
        for (var product : products) {
            var current = prices.get(product.id());
            if (current == null) {
                continue;
            }

            var target = BigInteger.valueOf(product.targetPriceMinor());
            if (current.amountMinor().compareTo(target) <= 0) {
                alerts.add(new PriceAlert(PriceAlert.Type.TARGET_PRICE_REACHED, current, target));
            }
            var previous = previousPrices.get(product.id());
            if (previous != null && current.amountMinor().compareTo(previous) < 0) {
                alerts.add(new PriceAlert(PriceAlert.Type.PRICE_DROP, current, previous));
            }
        }
        return alerts;
    }
}
