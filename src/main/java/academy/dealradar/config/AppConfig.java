package academy.dealradar.config;

import java.net.URI;
import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Проверенные настройки одного запуска Deal Radar. */
public record AppConfig(
        long timeoutMs, int retryCount, Currency currency, List<Provider> providers, List<Product> products) {

    public AppConfig {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("timeoutMs должен быть положительным");
        }
        if (retryCount < 0) {
            throw new IllegalArgumentException("retryCount должен быть неотрицательным");
        }
        Objects.requireNonNull(currency, "Требуется currency");
        if (currency.getDefaultFractionDigits() < 0) {
            throw new IllegalArgumentException("Для currency должны быть определены минимальные единицы");
        }

        providers = List.copyOf(providers);
        products = List.copyOf(products);
        requireUniqueIds(providers.stream().map(Provider::id).toList(), "providers");
        requireUniqueIds(products.stream().map(Product::id).toList(), "products");
    }

    /** Идентификатор партнёра и адрес его API. */
    public record Provider(String id, URI url) {

        private static final int MAX_PORT = 65_535;

        public Provider {
            requireId(id);
            Objects.requireNonNull(url, "Требуется url провайдера");

            var scheme = url.getScheme();
            boolean httpScheme = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
            if (!httpScheme || url.getHost() == null || url.getRawFragment() != null) {
                throw new IllegalArgumentException(
                        "url провайдера должен быть абсолютным адресом HTTP или HTTPS без фрагмента");
            }

            var port = url.getPort();
            if (port == 0 || port > MAX_PORT) {
                throw new IllegalArgumentException("Недопустимый порт провайдера. Укажите число от 1 до " + MAX_PORT);
            }
        }
    }

    /** Идентификатор товара и целевая цена в минимальных единицах валюты конфига. */
    public record Product(String id, long targetPriceMinor) {

        public Product {
            requireId(id);
            if (targetPriceMinor < 0) {
                throw new IllegalArgumentException("targetPriceMinor должен быть неотрицательным");
            }
        }
    }

    private static void requireId(String id) {
        if (Objects.requireNonNull(id, "Требуется id").isBlank()) {
            throw new IllegalArgumentException("id должен быть непустым");
        }
    }

    private static void requireUniqueIds(List<String> ids, String field) {
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("Список " + field + " должен быть непустым");
        }
        var seen = new HashSet<String>();
        for (var id : ids) {
            if (!seen.add(id)) {
                throw new IllegalArgumentException("В " + field + " повторяется id " + id);
            }
        }
    }
}
