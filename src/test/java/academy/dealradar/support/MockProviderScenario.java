package academy.dealradar.support;

import academy.dealradar.mock.MockPartnerServer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;

public final class MockProviderScenario {

    private MockProviderScenario() {}

    public static CliRunner.Result run(Path tempDir, String modeA, String modeB, String modeC) throws IOException {
        var server = MockPartnerServer.start(0);
        try {
            var port = server.getAddress().getPort();
            var config = Files.writeString(
                    tempDir.resolve("deal-radar.json"), """
                    {
                      "timeoutMs": 5000,
                      "retryCount": 0,
                      "currency": "RUB",
                      "providers": [
                        {"id": "provider-a", "url": "http://127.0.0.1:%d/provider-a/offers?mode=%s"},
                        {"id": "provider-b", "url": "http://127.0.0.1:%d/provider-b/offers?mode=%s"},
                        {"id": "provider-c", "url": "http://127.0.0.1:%d/provider-c/offers?mode=%s"}
                      ],
                      "products": [{"id": "headphones-x", "targetPriceMinor": 700000}]
                    }
                    """.formatted(port, modeA, port, modeB, port, modeC));
            return CliRunner.run("--config", config.toString(), "--product", "headphones-x");
        } finally {
            server.stop(0);
            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.close();
            }
        }
    }
}
