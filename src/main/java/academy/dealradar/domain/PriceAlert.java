package academy.dealradar.domain;

import java.math.BigInteger;
import java.util.Locale;

/** Алерт о цене и сумме, с которой её сравнили. */
public record PriceAlert(Type type, PriceObservation price, BigInteger referenceAmountMinor) {

    public enum Type {
        TARGET_PRICE_REACHED,
        PRICE_DROP;

        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
