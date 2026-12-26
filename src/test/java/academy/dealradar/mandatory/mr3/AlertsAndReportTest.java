package academy.dealradar.mandatory.mr3;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.domain.PriceObservation;
import academy.dealradar.history.PriceHistoryStore;
import academy.dealradar.support.CliRunner;
import academy.dealradar.support.MockProviderScenario;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Обязательные тесты: алерты, история цен, отчёты и коды возврата. */
@DisplayName("MR3. Алерты, история, отчёты")
class AlertsAndReportTest {

    @Test
    @DisplayName("Цена не выше целевой поднимает алерт target_price_reached")
    void targetPriceAlertIsRaised(@TempDir Path tempDir) throws IOException {
        var server = startPriceServer(new AtomicLong(700_000));
        try {
            var config = writeConfig(tempDir, server.getAddress().getPort(), 700_000);
            var result = checkProduct(config, tempDir.resolve("history.json"));

            assertThat(result.exitCode()).as("%s", result).isZero();
            assertThat(result.stdout())
                    .contains("Алерт: target_price_reached, товар headphones-x, провайдер provider-a,"
                            + " цена 7000.00 RUB, целевая цена 7000.00 RUB");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Цена ниже предыдущей поднимает алерт price_drop")
    void priceDropAlertIsRaised(@TempDir Path tempDir) throws IOException {
        var amountMinor = new AtomicLong(800_000);
        var server = startPriceServer(amountMinor);
        try {
            var config = writeConfig(tempDir, server.getAddress().getPort(), 700_000);
            var history = tempDir.resolve("history.json");
            var first = checkProduct(config, history);
            assertThat(first.exitCode()).as("%s", first).isZero();
            assertThat(first.stdout()).doesNotContain("Алерт: price_drop");

            amountMinor.set(750_000);
            var second = checkProduct(config, history);
            assertThat(second.exitCode()).as("%s", second).isZero();
            assertThat(second.stdout())
                    .contains("Алерт: price_drop, товар headphones-x, провайдер provider-a,"
                            + " цена 7500.00 RUB, предыдущая цена 8000.00 RUB");

            var repeated = checkProduct(config, history);
            assertThat(repeated.exitCode()).as("%s", repeated).isZero();
            assertThat(repeated.stdout()).doesNotContain("Алерт: price_drop");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("История цен создаётся, дополняется и отдаёт предыдущую лучшую цену")
    void priceHistoryIsPersisted(@TempDir Path tempDir) throws IOException, InterruptedException {
        var history = tempDir.resolve("history.json");
        var first = new PriceObservation(
                Instant.parse("2026-01-01T10:00:00Z"),
                "headphones-x",
                "provider-a",
                Currency.getInstance("RUB"),
                new BigInteger("9223372036854775808"));
        var second = new PriceObservation(
                first.checkedAt().plusSeconds(60),
                first.productId(),
                first.providerId(),
                first.currency(),
                first.amountMinor().subtract(BigInteger.ONE));

        assertThat(new PriceHistoryStore(history).append(List.of(first))).isEmpty();
        assertThat(history).exists();
        assertThat(new PriceHistoryStore(history).append(List.of(second))).containsExactly(first);

        var stored = new ObjectMapper().readTree(history.toFile());
        assertThat(stored.size()).isEqualTo(2);
        assertThat(stored.get(0).path("amountMinor").bigIntegerValue()).isEqualTo(first.amountMinor());
        assertThat(stored.get(1).path("amountMinor").bigIntegerValue()).isEqualTo(second.amountMinor());
    }

    @Test
    @DisplayName("JSON-отчёт содержит все обязательные поля")
    void jsonReportIsComplete(@TempDir Path tempDir) throws IOException {
        var reportPath = tempDir.resolve("reports").resolve("run.json");
        var result = MockProviderScenario.run(tempDir, "ok", "500", "ok", "--report", reportPath.toString());

        assertThat(result.exitCode()).as("%s", result).isZero();
        var report = new ObjectMapper().readTree(reportPath.toFile());
        assertThat(Instant.parse(report.path("generatedAt").asText())).isNotNull();
        assertThat(report.path("status").asText()).isEqualTo("PARTIAL");
        assertThat(report.path("products").size()).isEqualTo(1);
        assertThat(report.path("products").get(0).path("id").asText()).isEqualTo("headphones-x");

        var offers = report.path("offers");
        assertThat(offers)
                .extracting(offer -> offer.path("providerId").asText())
                .containsExactly("provider-a", "provider-c");
        var best = report.path("bestOffer").path("headphones-x");
        assertThat(best.path("offer").path("providerId").asText()).isEqualTo("provider-c");
        assertThat(best.path("offer").path("price").path("amountMinor").longValue())
                .isEqualTo(739_000);
        assertThat(best.path("amountMinor").bigIntegerValue()).isEqualTo(BigInteger.valueOf(739_000));
        assertThat(best.path("currency").asText()).isEqualTo("RUB");

        assertThat(report.path("alerts").isArray()).isTrue();
        var errors = report.path("providerErrors");
        assertThat(errors.size()).isEqualTo(1);
        assertThat(errors.get(0).path("productId").asText()).isEqualTo("headphones-x");
        assertThat(errors.get(0).path("providerId").asText()).isEqualTo("provider-b");
        assertThat(errors.get(0).path("httpStatus").intValue()).isEqualTo(500);
        assertThat(errors.get(0).path("attempts").longValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("Алерт с --notify-file: файл создан или дополнен, в нём товар, цена и провайдер")
    void notificationFileIsWritten(@TempDir Path tempDir) throws IOException {
        var amountMinor = new AtomicLong(750_000);
        var server = startPriceServer(amountMinor);
        try {
            var config = writeConfig(tempDir, server.getAddress().getPort(), 700_000);
            var history = tempDir.resolve("history.json");
            var log = tempDir.resolve("notifications").resolve("alerts.log");
            var options = new String[] {"--notify-file", log.toString()};

            var withoutAlert = checkProduct(config, history, options);
            assertThat(withoutAlert.exitCode()).as("%s", withoutAlert).isZero();
            assertThat(log).doesNotExist();

            amountMinor.set(700_000);
            var first = checkProduct(config, history, options);
            assertThat(first.exitCode()).as("%s", first).isZero();
            var initial = Files.readAllLines(log);
            assertThat(initial).hasSize(2);
            var alert = new ObjectMapper().readTree(initial.getFirst());
            assertThat(alert.path("type").asText()).isEqualTo("target_price_reached");
            assertThat(alert.path("productId").asText()).isEqualTo("headphones-x");
            assertThat(alert.path("providerId").asText()).isEqualTo("provider-a");
            assertThat(alert.path("amountMinor").bigIntegerValue()).isEqualTo(BigInteger.valueOf(700_000));
            assertThat(alert.path("currency").asText()).isEqualTo("RUB");

            var next = checkProduct(config, history, options);
            assertThat(next.exitCode()).as("%s", next).isZero();
            assertThat(Files.readAllLines(log)).hasSize(3).startsWith(initial.toArray(String[]::new));
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Коды возврата: 0 при частичной деградации, 2 при некорректном вызове")
    void exitCodesFollowTheContract(@TempDir Path tempDir) throws IOException {
        var partial = MockProviderScenario.run(tempDir, "ok", "500", "ok");
        assertThat(partial.exitCode()).as("%s", partial).isZero();

        var failed = MockProviderScenario.run(tempDir, "500", "500", "500");
        assertThat(failed.exitCode()).as("%s", failed).isEqualTo(1);

        var config = "config/config.example.json";
        assertThat(CliRunner.run("--config", config).exitCode()).isEqualTo(2);
        assertThat(CliRunner.run("--config", config, "--product", "headphones-x", "--all")
                        .exitCode())
                .isEqualTo(2);
        assertThat(CliRunner.run("--config", config, "--all=false").exitCode()).isEqualTo(2);
        var unknown = CliRunner.run("--config", config, "--product", "unknown-product");
        assertThat(unknown.exitCode()).isEqualTo(2);
        assertThat(unknown.stderr()).contains("Неизвестный товар unknown-product.");
    }

    private static HttpServer startPriceServer(AtomicLong amountMinor) throws IOException {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.ofLiteral("127.0.0.1"), 0), 0);
        server.createContext("/offers", exchange -> {
            try (exchange) {
                var body = """
                        {
                          "title": "Наушники X",
                          "price": %d,
                          "currency": "RUB",
                          "deliveryDays": 2,
                          "inStock": true,
                          "link": "https://partner-a.example/headphones-x"
                        }
                        """.formatted(amountMinor.get()).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        return server;
    }

    private static Path writeConfig(Path tempDir, int port, long targetPriceMinor) throws IOException {
        return Files.writeString(tempDir.resolve("alerts.json"), """
                {
                  "timeoutMs": 5000,
                  "retryCount": 0,
                  "currency": "RUB",
                  "providers": [{"id": "provider-a", "url": "http://127.0.0.1:%d/offers"}],
                  "products": [{"id": "headphones-x", "targetPriceMinor": %d}]
                }
                """.formatted(port, targetPriceMinor));
    }

    private static CliRunner.Result checkProduct(Path config, Path history, String... options) {
        var args = new ArrayList<>(List.of(
                "--config", config.toString(), "--product", "headphones-x", "--history-file", history.toString()));
        args.addAll(List.of(options));
        return CliRunner.run(args.toArray(String[]::new));
    }
}
