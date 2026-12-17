package academy.dealradar.domain;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Currency;

public final class PriceFormatter {

    private PriceFormatter() {}

    public static String formatPrice(Money price) {
        return formatPrice(BigInteger.valueOf(price.amountMinor()), price.currency());
    }

    public static String formatPrice(BigInteger amountMinor, Currency currency) {
        var amount = new BigDecimal(amountMinor, currency.getDefaultFractionDigits());
        return amount.toPlainString() + " " + currency.getCurrencyCode();
    }
}
