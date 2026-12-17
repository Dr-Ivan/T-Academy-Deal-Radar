package academy.dealradar.cli;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.support.CliRunner;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

class DealRadarCommandTest {

    @ParameterizedTest
    @CsvSource({"provider-a, 7490.00, 2", "provider-b, 7390.00, 5"})
    @DisplayName("CLI печатает лучший оффер от единственного провайдера из конфига")
    void checksProductAndPrintsBestOffer(String providerId, String price, int deliveryDays, @TempDir Path tempDir)
            throws IOException {
        var server = MockPartnerServer.start(0);
        try {
            var port = server.getAddress().getPort();
            var config =
                    Files.writeString(tempDir.resolve("deal radar.json"), """
                    {
                      "timeoutMs": 5000,
                      "retryCount": 0,
                      "currency": "RUB",
                      "providers": [
                        {"id": "%s", "url": "http://localhost:%d/%s/offers"}
                      ],
                      "products": [{"id": "headphones-x", "targetPriceMinor": 700000}]
                    }
                    """.formatted(providerId, port, providerId));

            var stdout = new StringWriter();
            var stderr = new StringWriter();
            var exitCode = new CommandLine(new DealRadarCommand())
                    .setOut(new PrintWriter(stdout))
                    .setErr(new PrintWriter(stderr))
                    .execute("--config", config.toString(), "--product", "headphones-x");

            assertThat(exitCode).isZero();
            assertThat(stderr.toString()).isEmpty();
            assertThat(stdout.toString())
                    .contains(
                            "headphones-x",
                            "Лучшее предложение: " + providerId,
                            "Цена: " + price + " RUB",
                            "Срок доставки: " + deliveryDays);
        } finally {
            server.stop(0);
            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.close();
            }
        }
    }

    @Test
    @DisplayName("CLI проверяет все товары по порядку и продолжает после отказа по одному товару")
    void checksAllProductsInConfigOrderWithPartialFailure(@TempDir Path tempDir) throws IOException {
        var server = MockPartnerServer.start(0);
        try {
            var config = Files.writeString(tempDir.resolve("all-products.json"), """
                    {
                      "timeoutMs": 5000,
                      "retryCount": 0,
                      "currency": "RUB",
                      "providers": [
                        {"id": "provider-a", "url": "http://127.0.0.1:%d/provider-a/offers"}
                      ],
                      "products": [
                        {"id": "coffee-machine", "targetPriceMinor": 3500000},
                        {"id": "unknown-product", "targetPriceMinor": 100000},
                        {"id": "headphones-x", "targetPriceMinor": 700000}
                      ]
                    }
                    """.formatted(
                            server.getAddress().getPort()));

            var result = CliRunner.run("--config", config.toString(), "--all");

            assertThat(result.exitCode()).as("%s", result).isZero();
            assertThat(result.stdout().lines().toList())
                    .containsSubsequence(
                            "Проверка товара: coffee-machine",
                            "Лучшее предложение: provider-a",
                            "Проверка товара: unknown-product",
                            "provider-a -> HTTP 404 (попыток: 1)",
                            "Проверка товара: headphones-x",
                            "Лучшее предложение: provider-a",
                            "Статус запуска: PARTIAL");
        } finally {
            server.stop(0);
            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.close();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("CLI отклоняет неположительный период динамики цен")
    void rejectsNonPositiveTrendDays(int days) {
        var stderr = new StringWriter();
        var exitCode = new CommandLine(new DealRadarCommand())
                .setErr(new PrintWriter(stderr))
                .execute("--config", "unused-config.json", "--all", "--trend-days", String.valueOf(days));

        assertThat(exitCode).isEqualTo(2);
        assertThat(stderr.toString()).contains("Параметр --trend-days должен быть положительным целым числом.");
    }
}
