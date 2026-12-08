package academy.dealradar.domain;

import java.util.Currency;
import java.util.Objects;

/** Денежная сумма в минимальных единицах валюты. */
public record Money(long amountMinor, Currency currency) {

    public Money {
        if (amountMinor < 0) {
            throw new IllegalArgumentException("amountMinor должен быть неотрицательным");
        }
        Objects.requireNonNull(currency, "Требуется валюта");
        if (currency.getDefaultFractionDigits() < 0) {
            throw new IllegalArgumentException(
                    "Для валюты " + currency.getCurrencyCode() + " не определены минимальные единицы");
        }
    }
}
