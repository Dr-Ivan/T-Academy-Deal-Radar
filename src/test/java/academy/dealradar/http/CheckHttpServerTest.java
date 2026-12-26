package academy.dealradar.http;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.config.AppConfig;
import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.service.CheckRunSession;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Currency;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CheckHttpServerTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    @DisplayName("HTTP проверяет один товар и все товары, отклоняет неверный запрос и сохраняет историю")
    void checksSelectedProducts(@TempDir Path tempDir) throws IOException, InterruptedException {
        var partners = MockPartnerServer.start(0);
        var config = config(partners, "ok", "ok");
        var history = tempDir.resolve("history.json");
        try (var session = new CheckRunSession(config, tempDir.resolve("config.json"), history);
                var server = CheckHttpServer.start(0, config, session.service());
                var client = HttpClient.newHttpClient()) {
            var uri = checkUri(server);
            for (var body : List.of(
                    "{",
                    "{\"product\":\"unknown\"}",
                    "{\"product\":\"headphones-x\",\"all\":true}",
                    "{\"all\":\"true\"}",
                    "{\"all\":true,\"all\":false}",
                    "{\"all\":true} {}")) {
                var response = post(client, uri, body);
                assertThat(response.statusCode()).as("%s", body).isEqualTo(400);
                assertThat(JSON.readTree(response.body()).path("error").asText())
                        .isNotBlank();
            }

            var get = client.send(
                    HttpRequest.newBuilder(uri)
                            .timeout(Duration.ofSeconds(5))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(get.statusCode()).isEqualTo(405);
            assertThat(get.headers().firstValue("Allow")).contains("POST");
            assertThat(history).doesNotExist();

            var single = post(client, uri, "{\"product\":\"headphones-x\"}");
            assertThat(single.statusCode()).isEqualTo(200);
            assertThat(single.headers().firstValue("Content-Type")).contains("application/json; charset=utf-8");
            var report = JSON.readTree(single.body());
            assertThat(report.path("status").asText()).isEqualTo("SUCCESS");
            assertThat(report.path("products"))
                    .extracting(product -> product.path("id").asText())
                    .containsExactly("headphones-x");
            assertThat(report.path("bestOffer").path("headphones-x").isObject()).isTrue();
            assertThat(report.path("alerts")).isNotEmpty();

            var all = post(client, uri, "{\"all\":true}");
            assertThat(all.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(all.body()).path("products"))
                    .extracting(product -> product.path("id").asText())
                    .containsExactly("headphones-x", "coffee-machine");
            assertThat(JSON.readTree(history.toFile())).hasSize(3);
        } finally {
            stopPartners(partners);
        }
    }

    @ParameterizedTest
    @CsvSource({"ok, 200, PARTIAL", "500, 503, FAILED"})
    @DisplayName("HTTP возвращает отчёт с ошибками при частичной деградации и полном отказе")
    void reportsProviderFailures(String modeA, int expectedCode, String expectedStatus, @TempDir Path tempDir)
            throws IOException, InterruptedException {
        var partners = MockPartnerServer.start(0);
        var config = config(partners, modeA, "500");
        var history = tempDir.resolve("history.json");
        try (var session = new CheckRunSession(config, tempDir.resolve("config.json"), history);
                var server = CheckHttpServer.start(0, config, session.service());
                var client = HttpClient.newHttpClient()) {
            var response = post(client, checkUri(server), "{\"product\":\"headphones-x\"}");
            assertThat(response.statusCode()).isEqualTo(expectedCode);
            var report = JSON.readTree(response.body());
            assertThat(report.path("status").asText()).isEqualTo(expectedStatus);
            assertThat(report.path("providerErrors"))
                    .extracting(error -> error.path("providerId").asText())
                    .contains("provider-b");
        } finally {
            stopPartners(partners);
        }
    }

    @Test
    @DisplayName("Дедлайн отменяет долгую HTTP-проверку и освобождает слот")
    void cancelsSlowCheckOnDeadline(@TempDir Path tempDir) throws IOException, InterruptedException {
        var partners = MockPartnerServer.start(0);
        var releaseFirstRequest = new CountDownLatch(1);
        var firstRequest = new AtomicBoolean(true);
        try {
            partners.removeContext("/provider-a/offers");
            partners.createContext("/provider-a/offers", exchange -> {
                try (exchange) {
                    if (firstRequest.getAndSet(false)) {
                        releaseFirstRequest.await();
                    }
                    var body = "{}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                }
            });
            var config = config(partners, "ok", "ok");
            var history = tempDir.resolve("history.json");
            try (var session = new CheckRunSession(config, tempDir.resolve("config.json"), history);
                    var server = CheckHttpServer.start(0, config, session.service(), Duration.ofSeconds(1));
                    var client = HttpClient.newHttpClient()) {
                var uri = checkUri(server);
                assertThat(post(client, uri, "{\"all\":true}").statusCode()).isEqualTo(504);
                assertThat(firstRequest.get()).isFalse();

                var body = "{\"product\":\"headphones-x\"}";
                var next = post(client, uri, body);
                for (var attempt = 0; next.statusCode() == 503 && attempt < 20; attempt++) {
                    Thread.sleep(Duration.ofMillis(50));
                    next = post(client, uri, body);
                }
                assertThat(next.statusCode()).isEqualTo(200);
                assertThat(JSON.readTree(next.body()).path("status").asText()).isEqualTo("SUCCESS");
            }
        } finally {
            releaseFirstRequest.countDown();
            stopPartners(partners);
        }
    }

    private static AppConfig config(HttpServer server, String modeA, String modeB) {
        var url = "http://127.0.0.1:" + server.getAddress().getPort();
        return new AppConfig(
                5_000,
                0,
                Currency.getInstance("RUB"),
                List.of(
                        new AppConfig.Provider("provider-a", URI.create(url + "/provider-a/offers?mode=" + modeA)),
                        new AppConfig.Provider("provider-b", URI.create(url + "/provider-b/offers?mode=" + modeB))),
                List.of(
                        new AppConfig.Product("headphones-x", 800_000),
                        new AppConfig.Product("coffee-machine", 3_500_000)));
    }

    private static URI checkUri(CheckHttpServer server) {
        return URI.create("http://127.0.0.1:" + server.port() + "/check");
    }

    private static HttpResponse<String> post(HttpClient client, URI uri, String body)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static void stopPartners(HttpServer partners) {
        partners.stop(0);
        if (partners.getExecutor() instanceof ExecutorService executor) {
            executor.close();
        }
    }
}
