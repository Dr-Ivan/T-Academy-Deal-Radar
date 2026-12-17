package academy.dealradar.service;

import academy.dealradar.domain.PriceAlert;
import academy.dealradar.domain.PriceTrend;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Результат проверки выбранных товаров. */
public record CheckRunResult(
        Instant generatedAt,
        List<ProductCheckResult> productResults,
        List<PriceAlert> alerts,
        List<PriceTrend> trends) {

    public CheckRunResult {
        Objects.requireNonNull(generatedAt);
        productResults = List.copyOf(productResults);
        alerts = List.copyOf(alerts);
        trends = List.copyOf(trends);
    }

    public Status status() {
        var statuses = productResults.stream().map(Status::forProduct).toList();
        if (statuses.stream().allMatch(status -> status == Status.FAILED)) {
            return Status.FAILED;
        }
        return statuses.stream().allMatch(status -> status == Status.SUCCESS) ? Status.SUCCESS : Status.PARTIAL;
    }

    public enum Status {
        SUCCESS,
        PARTIAL,
        FAILED;

        public static Status forProduct(ProductCheckResult product) {
            if (product.successfulProviderIds().isEmpty()) {
                return FAILED;
            }
            return product.providerErrors().isEmpty() ? SUCCESS : PARTIAL;
        }
    }
}
