package academy.dealradar.support;

import academy.dealradar.mock.MockPartnerServer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

public final class MockProviderScenario {

    private MockProviderScenario() {}

    public static CliRunner.Result run(Path tempDir, String modeA, String modeB, String modeC, String... options)
            throws IOException {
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
            var args = new ArrayList<>(List.of("--config", config.toString(), "--product", "headphones-x"));
            args.addAll(List.of(options));
            return CliRunner.run(args.toArray(String[]::new));
        } finally {
            server.stop(0);
            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.close();
            }
        }
    }
}
