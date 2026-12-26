package academy.dealradar.provider;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.config.AppConfig;
import academy.dealradar.service.DealCheckService;
import academy.dealradar.service.ProductCheckResult;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProviderResponseCacheTest {

    private static final String PRODUCT_ID = "headphones-x";
    private static final long TTL_MS = 1_000;
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    @DisplayName("Кэш читает свежую запись для того же провайдера, URL и товара")
    void readsFreshEntryForSameKey(@TempDir Path directory) {
        var url = URI.create("https://partner-a.example/offers?region=moscow");
        var provider = new AppConfig.Provider("provider-a", url);
        var body = "{}".getBytes(StandardCharsets.UTF_8);
        cacheAt(directory, 0).write(provider, PRODUCT_ID, body);

        var freshCache = cacheAt(directory, TTL_MS - 1);
        assertThat(freshCache.read(provider, PRODUCT_ID).orElseThrow()).isEqualTo(body);
        assertThat(cacheAt(directory, TTL_MS).read(provider, PRODUCT_ID)).isEmpty();
        assertThat(cacheAt(directory, -1).read(provider, PRODUCT_ID)).isEmpty();
        assertThat(freshCache.read(provider, "laptop-pro")).isEmpty();
        assertThat(freshCache.read(new AppConfig.Provider("provider-b", url), PRODUCT_ID))
                .isEmpty();
        var otherUrl = URI.create("https://partner-a.example/offers?region=kazan");
        assertThat(freshCache.read(new AppConfig.Provider("provider-a", otherUrl), PRODUCT_ID))
                .isEmpty();
    }

    @Test
    @DisplayName("Кэш пропускает повреждённую запись и заменяет её при новой записи")
    void replacesCorruptedEntry(@TempDir Path directory) throws IOException {
        var provider = new AppConfig.Provider("provider-a", URI.create("https://partner-a.example/offers"));
        var cache = cacheAt(directory, 0);
        var body = "{\"price\":1}".getBytes(StandardCharsets.UTF_8);
        cache.write(provider, PRODUCT_ID, body);
        Path entry;
        try (var files = Files.list(directory)) {
            entry = files.findFirst().orElseThrow();
        }
        var damaged = Files.readAllBytes(entry);
        damaged[damaged.length - 2] = '2';
        Files.write(entry, damaged);

        assertThat(cache.read(provider, PRODUCT_ID)).isEmpty();

        cache.write(provider, PRODUCT_ID, body);
        assertThat(cache.read(provider, PRODUCT_ID).orElseThrow()).isEqualTo(body);
    }

    @Test
    @DisplayName("Сервис сохраняет валидный ответ и запрашивает провайдера после истечения TTL")
    void cachesOnlyValidResponsesAndRefetchesAfterExpiry(@TempDir Path tempDir)
            throws IOException, InterruptedException, ExecutionException {
        var directory = tempDir.resolve("cache");
        var requests = new AtomicInteger();
        var host = InetAddress.ofLiteral("127.0.0.1");
        try (var executor = Executors.newVirtualThreadPerTaskExecutor();
                var client = HttpClient.newHttpClient()) {
            var server = HttpServer.create(new InetSocketAddress(host, 0), 0);
            server.setExecutor(executor);
            server.createContext("/offers", exchange -> {
                try (exchange) {
                    var json = requests.incrementAndGet() == 1 ? "{" : """
                            {
                              "title": "Наушники X",
                              "price": 749000,
                              "currency": "RUB",
                              "deliveryDays": 2,
                              "inStock": true,
                              "link": "https://partner-a.example/headphones-x"
                            }
                            """;
                    var bytes = json.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            });
            server.start();
            try {
                var endpoint = URI.create("http://" + host.getHostAddress() + ":"
                        + server.getAddress().getPort() + "/offers");
                var provider = new AppConfig.Provider("provider-a", endpoint);
                var config = new AppConfig(
                        3000,
                        0,
                        Currency.getInstance("RUB"),
                        List.of(provider),
                        List.of(new AppConfig.Product(PRODUCT_ID, 700_000L)),
                        TTL_MS);
                var http = new ProviderHttpClient(client, Duration.ofMillis(config.timeoutMs()));

                assertThat(check(http, config, directory, 0).providerErrors()).hasSize(1);
                assertThat(directory).doesNotExist();
                var fetched = check(http, config, directory, 10);
                assertThat(fetched.bestOffer()).isPresent();
                assertThat(requests).hasValue(2);

                var cached = check(http, config, directory, 10 + TTL_MS - 1);
                assertThat(cached).isEqualTo(fetched);
                assertThat(requests).hasValue(2);

                assertThat(check(http, config, directory, 10 + TTL_MS)).isEqualTo(fetched);
                assertThat(requests).hasValue(3);
            } finally {
                server.stop(0);
            }
        }
    }

    private static ProviderResponseCache cacheAt(Path directory, long elapsedMs) {
        return new ProviderResponseCache(directory, TTL_MS, Clock.fixed(START.plusMillis(elapsedMs), ZoneOffset.UTC));
    }

    private static ProductCheckResult check(ProviderHttpClient http, AppConfig config, Path directory, long elapsedMs)
            throws InterruptedException, ExecutionException {
        return new DealCheckService(http, cacheAt(directory, elapsedMs)).check(config, PRODUCT_ID);
    }
}
