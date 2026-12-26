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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class DealRadarCommandTest {

    @Test
    @DisplayName("CLI запрашивает провайдера A из конфига и печатает лучший оффер")
    void checksProductAndPrintsBestOffer(@TempDir Path tempDir) throws IOException {
        var server = MockPartnerServer.start(0);
        try {
            var port = server.getAddress().getPort();
            var config = Files.writeString(tempDir.resolve("deal radar.json"), """
                    {
                      "timeoutMs": 5000,
                      "retryCount": 0,
                      "currency": "RUB",
                      "providers": [
                        {"id": "provider-b", "url": "http://localhost:%d/provider-b/offers"},
                        {"id": "provider-a", "url": "http://localhost:%d/provider-a/offers"}
                      ],
                      "products": [{"id": "headphones-x", "targetPriceMinor": 700000}]
                    }
                    """.formatted(port, port));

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
                            "headphones-x", "Лучшее предложение: provider-a", "Цена: 7490.00 RUB", "Срок доставки: 2");
        } finally {
            server.stop(0);
            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.close();
            }
        }
    }
}
