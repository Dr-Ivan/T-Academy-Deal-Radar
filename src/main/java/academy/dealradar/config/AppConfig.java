package academy.dealradar.config;

import java.net.URI;
import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Проверенные настройки одного запуска Deal Radar. */
public record AppConfig(
        long timeoutMs,
        int retryCount,
        Currency currency,
        List<Provider> providers,
        List<Product> products,
        long cacheTtlMs,
        URI fxUrl) {

    private static final int MAX_PORT = 65_535;
    private static final URI NO_FX = URI.create("");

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

        if (cacheTtlMs < 0) {
            throw new IllegalArgumentException("cacheTtlMs должен быть неотрицательным");
        }

        Objects.requireNonNull(fxUrl, "Требуется fxUrl");
        if (!NO_FX.equals(fxUrl)) {
            requireHttpEndpoint(fxUrl, "fxUrl");
        }

        providers = List.copyOf(providers);
        products = List.copyOf(products);
        requireUniqueIds(providers.stream().map(Provider::id).toList(), "providers");
        requireUniqueIds(products.stream().map(Product::id).toList(), "products");
    }

    public AppConfig(
            long timeoutMs,
            int retryCount,
            Currency currency,
            List<Provider> providers,
            List<Product> products,
            long cacheTtlMs) {
        this(timeoutMs, retryCount, currency, providers, products, cacheTtlMs, NO_FX);
    }

    public AppConfig(
            long timeoutMs, int retryCount, Currency currency, List<Provider> providers, List<Product> products) {
        this(timeoutMs, retryCount, currency, providers, products, 0);
    }

    public Optional<URI> fxEndpoint() {
        return NO_FX.equals(fxUrl) ? Optional.empty() : Optional.of(fxUrl);
    }

    /** Идентификатор партнёра и адрес его API. */
    public record Provider(String id, URI url, long minRequestIntervalMs) {

        public Provider {
            requireId(id);
            requireHttpEndpoint(url, "url провайдера");

            if (minRequestIntervalMs < 0) {
                throw new IllegalArgumentException("minRequestIntervalMs должен быть неотрицательным");
            }
        }

        public Provider(String id, URI url) {
            this(id, url, 0);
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

    private static void requireHttpEndpoint(URI url, String field) {
        Objects.requireNonNull(url, "Требуется " + field);
        var scheme = url.getScheme();
        boolean httpScheme = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        if (!httpScheme || url.getHost() == null || url.getRawFragment() != null) {
            throw new IllegalArgumentException(field + " должен быть абсолютным адресом HTTP или HTTPS без фрагмента");
        }

        var port = url.getPort();
        if (port == 0 || port > MAX_PORT) {
            throw new IllegalArgumentException(
                    "Недопустимый порт для " + field + ". Укажите число от 1 до " + MAX_PORT);
        }
    }
}
