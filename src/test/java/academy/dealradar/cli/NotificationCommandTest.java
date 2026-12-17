package academy.dealradar.cli;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.support.CliRunner;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NotificationCommandTest {

    @Test
    @DisplayName("CLI доставляет алерт в оба канала и сообщает об ошибке webhook")
    void sendsFileAndWebhook(@TempDir Path tempDir) throws IOException {
        var requests = new ConcurrentLinkedQueue<Delivery>();
        var status = new AtomicInteger(204);
        var server = HttpServer.create(new InetSocketAddress(InetAddress.ofLiteral("127.0.0.1"), 0), 0);
        server.createContext("/offers", NotificationCommandTest::respondWithOffer);
        server.createContext("/webhook", exchange -> receiveWebhook(exchange, requests, status.get()));
        server.start();
        try {
            var baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            var config = writeConfig(tempDir, baseUrl);
            var log = tempDir.resolve("alerts.log");
            var report = tempDir.resolve("report.json");
            var args = new String[] {
                "--config", config.toString(),
                "--product", "headphones-x",
                "--notify-file", log.toString(),
                "--notify-webhook", baseUrl + "/webhook",
                "--report", report.toString()
            };

            var success = CliRunner.run(args);
            assertThat(success.exitCode()).as("%s", success).isZero();
            assertThat(report).isRegularFile();
            assertThat(requests).hasSize(1);
            var sent = requests.remove();
            assertThat(sent.method()).isEqualTo("POST");
            assertThat(sent.contentType()).isEqualTo("application/json");

            var mapper = new ObjectMapper();
            var alerts = mapper.readTree(sent.body()).path("alerts");
            assertThat(alerts.size()).isEqualTo(1);
            var alert = alerts.get(0);
            assertThat(alert.path("type").asText()).isEqualTo("target_price_reached");
            assertThat(alert.path("productId").asText()).isEqualTo("headphones-x");
            assertThat(alert.path("providerId").asText()).isEqualTo("provider-a");
            assertThat(alert.path("amountMinor").longValue()).isEqualTo(700_000);
            assertThat(mapper.readTree(Files.readString(log))).isEqualTo(alert);

            status.set(503);
            var failed = CliRunner.run(args);
            assertThat(failed.exitCode()).as("%s", failed).isEqualTo(1);
            assertThat(failed.stderr()).contains("--notify-webhook", "HTTP 503");
            assertThat(requests).hasSize(1);
            assertThat(Files.readAllLines(log)).hasSize(2);
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("CLI отклоняет путь конфига в качестве файла уведомлений")
    void rejectsConfigurationAsNotificationFile(@TempDir Path tempDir) throws IOException {
        var config = writeConfig(tempDir, "http://127.0.0.1:1");
        var before = Files.readString(config);
        var result = CliRunner.run(
                "--config", config.toString(), "--product", "headphones-x", "--notify-file", config.toString());

        assertThat(result.exitCode()).as("%s", result).isEqualTo(2);
        assertThat(result.stderr()).contains("Файл уведомлений должен отличаться от конфига");
        assertThat(Files.readString(config)).isEqualTo(before);
    }

    private static Path writeConfig(Path tempDir, String baseUrl) throws IOException {
        return Files.writeString(tempDir.resolve("config.json"), """
                {
                  "timeoutMs": 5000,
                  "retryCount": 0,
                  "currency": "RUB",
                  "providers": [{"id": "provider-a", "url": "%s/offers"}],
                  "products": [{"id": "headphones-x", "targetPriceMinor": 700000}]
                }
                """.formatted(baseUrl));
    }

    private static void respondWithOffer(HttpExchange exchange) throws IOException {
        try (exchange) {
            var body = """
                    {
                      "title": "Наушники X",
                      "price": 700000,
                      "currency": "RUB",
                      "deliveryDays": 2,
                      "inStock": true,
                      "link": "https://partner-a.example/headphones-x"
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private static void receiveWebhook(HttpExchange exchange, Queue<Delivery> requests, int status) throws IOException {
        try (exchange) {
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(new Delivery(
                    exchange.getRequestMethod(), exchange.getRequestHeaders().getFirst("Content-Type"), body));
            exchange.sendResponseHeaders(status, -1);
        }
    }

    private record Delivery(String method, String contentType, String body) {}
}
