package academy.dealradar.domain;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;

/** Цена победившего предложения в валюте сравнения. */
public record PriceObservation(
        Instant checkedAt, String productId, String providerId, Currency currency, BigInteger amountMinor) {

    public PriceObservation {
        Objects.requireNonNull(checkedAt);
        if (Objects.requireNonNull(productId).isBlank()
                || Objects.requireNonNull(providerId).isBlank()) {
            throw new IllegalArgumentException("Для записи цены нужны товар и провайдер");
        }
        if (Objects.requireNonNull(currency).getDefaultFractionDigits() < 0
                || Objects.requireNonNull(amountMinor).signum() < 0) {
            throw new IllegalArgumentException("Некорректная цена в истории");
        }
    }
}
