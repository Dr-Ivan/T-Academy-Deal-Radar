package academy.dealradar.domain;

import java.net.URI;
import java.util.Objects;

/** Нормализованное предложение партнёра по товару. */
public record Offer(
        String productId, String providerId, String title, Money price, URI url, boolean available, int deliveryDays) {

    public Offer {
        requireNonBlank(productId, "productId");
        requireNonBlank(providerId, "providerId");
        requireNonBlank(title, "title");
        Objects.requireNonNull(price, "Требуется цена предложения");
        Objects.requireNonNull(url, "Требуется ссылка на предложение");

        var scheme = url.getScheme();
        boolean httpScheme = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        if (!httpScheme || url.getHost() == null) {
            throw new IllegalArgumentException("url должен быть абсолютным адресом HTTP или HTTPS");
        }
        if (deliveryDays < 0) {
            throw new IllegalArgumentException("deliveryDays должен быть неотрицательным");
        }
    }

    private static void requireNonBlank(String value, String fieldName) {
        if (Objects.requireNonNull(value, fieldName).isBlank()) {
            throw new IllegalArgumentException(fieldName + " должен быть непустым");
        }
    }
}
