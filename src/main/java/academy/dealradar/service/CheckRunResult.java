package academy.dealradar.service;

import java.util.List;

/** Результат проверки выбранных товаров. */
public record CheckRunResult(List<ProductCheckResult> productResults) {

    public CheckRunResult {
        productResults = List.copyOf(productResults);
    }

    public Status status() {
        var anyProviderSucceeded = productResults.stream()
                .anyMatch(result -> !result.successfulProviderIds().isEmpty());
        if (!anyProviderSucceeded) {
            return Status.FAILED;
        }
        return productResults.stream()
                        .anyMatch(result -> !result.providerErrors().isEmpty())
                ? Status.PARTIAL
                : Status.SUCCESS;
    }

    public enum Status {
        SUCCESS,
        PARTIAL,
        FAILED
    }
}
