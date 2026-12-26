package academy.dealradar.mandatory.mr2;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.config.AppConfig;
import academy.dealradar.domain.Offer;
import academy.dealradar.provider.ProviderHttpClient;
import academy.dealradar.service.DealCheckService;
import academy.dealradar.service.ProductCheckResult;
import academy.dealradar.service.ProductCheckResult.ProviderError;
import academy.dealradar.support.MockProviderScenario;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Currency;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Обязательные тесты: устойчивость к отказам партнёров. */
@DisplayName("MR2. Устойчивость")
class ResilienceTest {

    private static final String PRODUCT_ID = "headphones-x";
    private static final String OFFER_A_JSON = """
            {
              "title": "Наушники X (a)",
              "price": 749000,
              "currency": "RUB",
              "deliveryDays": 2,
              "inStock": true,
              "link": "https://partner-a.example/headphones-x"
            }
            """;

    @Test
    @DisplayName("Долгий ответ обрывается по timeout, остальные провайдеры обработаны")
    void slowProviderIsTimedOut() throws IOException, InterruptedException, ExecutionException {
        var firstChunkSent = new CountDownLatch(1);
        var slowRequests = new AtomicInteger();

        var result = checkProviders(
                1000,
                2,
                new TestProvider("provider-a", exchange -> respondJson(exchange, 200, OFFER_A_JSON)),
                new TestProvider("provider-b", exchange -> {
                    slowRequests.incrementAndGet();
                    respondWithSlowBody(exchange, firstChunkSent);
                }));

        assertThat(firstChunkSent.getCount()).isZero();
        assertThat(slowRequests).hasValue(1);
        assertThat(result.successfulProviderIds()).containsExactly("provider-a");
        assertThat(result.offers()).extracting(Offer::providerId).containsExactly("provider-a");
        assertThat(result.providerErrors())
                .containsExactly(new ProviderError("provider-b", null, null, "Таймаут запроса"));
    }

    @Test
    @DisplayName("Retry: первый ответ 500, второй 200 — оффер попадает в результат")
    void retryRecoversFromServerError() throws IOException, InterruptedException, ExecutionException {
        var requests = new AtomicInteger();

        var result = checkProviders(3000, 1, new TestProvider("provider-a", exchange -> {
            if (requests.incrementAndGet() == 1) {
                respondJson(exchange, 500, "{}");
            } else {
                respondJson(exchange, 200, OFFER_A_JSON);
            }
        }));

        assertThat(requests).hasValue(2);
        assertThat(result.providerErrors()).isEmpty();
        assertThat(result.offers()).extracting(Offer::providerId).containsExactly("provider-a");
        assertThat(result.bestOffer()).contains(result.offers().getFirst());
    }

    @Test
    @DisplayName("Ошибка 429 не теряется и попадает в отчёт")
    void tooManyRequestsIsReported() throws IOException, InterruptedException, ExecutionException {
        var requests = new AtomicInteger();

        var result = checkProviders(
                3000,
                2,
                new TestProvider("provider-a", exchange -> respondJson(exchange, 200, OFFER_A_JSON)),
                new TestProvider("provider-b", exchange -> {
                    requests.incrementAndGet();
                    respondJson(exchange, 429, "{}");
                }));

        assertThat(requests).hasValue(3);
        assertThat(result.successfulProviderIds()).containsExactly("provider-a");
        assertThat(result.providerErrors())
                .containsExactly(new ProviderError("provider-b", 429, 3L, "HTTP 429 (попыток: 3)"));
    }

    @Test
    @DisplayName("Деградация: A и C работают, B отвечает 500 — запуск успешен")
    void partialDegradationStillSucceeds(@TempDir Path tempDir) throws IOException {
        var result = MockProviderScenario.run(tempDir, "ok", "500", "ok");

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout())
                .contains(
                        "provider-a -> OK",
                        "provider-b -> HTTP 500",
                        "provider-c -> OK",
                        "  provider-a - Наушники X (a), 7490.00 RUB",
                        "  provider-c - Наушники X (c), 7390.00 RUB",
                        "Лучшее предложение: provider-c")
                .doesNotContain("  provider-b -");
    }

    @Test
    @DisplayName("Провайдеры опрашиваются параллельно, а не по очереди")
    void providersAreQueriedInParallel() throws IOException, InterruptedException, ExecutionException {
        var arrivals = new CountDownLatch(3);

        var result = checkProviders(
                5000,
                0,
                new TestProvider("provider-a", exchange -> respondAfterAllRequests(exchange, arrivals, "{}")),
                new TestProvider(
                        "provider-b", exchange -> respondAfterAllRequests(exchange, arrivals, "{\"items\":[]}")),
                new TestProvider(
                        "provider-c", exchange -> respondAfterAllRequests(exchange, arrivals, "{\"offers\":[]}")));

        assertThat(result.successfulProviderIds()).containsExactly("provider-a", "provider-b", "provider-c");
        assertThat(result.providerErrors()).isEmpty();
        assertThat(result.offers()).isEmpty();
    }

    private static ProductCheckResult checkProviders(long timeoutMs, int retryCount, TestProvider... testProviders)
            throws IOException, InterruptedException, ExecutionException {
        var host = InetAddress.ofLiteral("127.0.0.1");
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var server = HttpServer.create(new InetSocketAddress(host, 0), 0);
            server.setExecutor(executor);
            for (var provider : testProviders) {
                server.createContext("/" + provider.id(), provider.handler());
            }
            server.start();
            try (var client = HttpClient.newHttpClient()) {
                var baseUrl = "http://" + host.getHostAddress() + ":"
                        + server.getAddress().getPort();
                var providers = Arrays.stream(testProviders)
                        .map(provider ->
                                new AppConfig.Provider(provider.id(), URI.create(baseUrl + "/" + provider.id())))
                        .toList();
                var config = new AppConfig(
                        timeoutMs,
                        retryCount,
                        Currency.getInstance("RUB"),
                        providers,
                        List.of(new AppConfig.Product(PRODUCT_ID, 700_000L)));
                var service = new DealCheckService(new ProviderHttpClient(client, Duration.ofMillis(timeoutMs)));
                return service.check(config, PRODUCT_ID);
            } finally {
                server.stop(0);
                executor.shutdownNow();
            }
        }
    }

    private static void respondAfterAllRequests(HttpExchange exchange, CountDownLatch arrivals, String body)
            throws IOException {
        arrivals.countDown();
        try {
            if (arrivals.await(3, TimeUnit.SECONDS)) {
                respondJson(exchange, 200, body);
            } else {
                respondJson(exchange, 503, "{}");
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            exchange.close();
        }
    }

    private static void respondWithSlowBody(HttpExchange exchange, CountDownLatch firstChunkSent) throws IOException {
        try (exchange) {
            var bytes = "{\"items\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            var output = exchange.getResponseBody();
            output.write(bytes, 0, 1);
            output.flush();
            firstChunkSent.countDown();
            try {
                Thread.sleep(Duration.ofSeconds(4));
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                return;
            }
            output.write(bytes, 1, bytes.length - 1);
        }
    }

    private static void respondJson(HttpExchange exchange, int statusCode, String body) throws IOException {
        try (exchange) {
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(statusCode, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private record TestProvider(String id, HttpHandler handler) {}
}
