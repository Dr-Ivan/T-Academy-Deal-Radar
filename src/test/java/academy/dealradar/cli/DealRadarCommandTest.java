package academy.dealradar.cli;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.mock.MockPartnerServer;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
}
