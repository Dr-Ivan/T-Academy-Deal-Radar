package academy.dealradar.fx;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.domain.Money;
import academy.dealradar.mock.MockFxServer;
import academy.dealradar.support.CliRunner;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Currency;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FxRateClientTest {

    @Test
    @DisplayName("FX округляет один раз по HALF_EVEN и сохраняет точность больших сумм")
    void convertsToTargetMinorUnits() throws IOException, InterruptedException {
        var fxMock = MockFxServer.start(0);
        try (var client = HttpClient.newHttpClient()) {
            var endpoint = URI.create(baseUrl(fxMock) + "/rates");
            var rates = new FxRateClient(client, Duration.ofSeconds(3), endpoint).fetch();
            var rub = Currency.getInstance("RUB");
            var usd = Currency.getInstance("USD");

            assertThat(rates.convertToMinor(new Money(40, rub), usd)).contains(BigInteger.ZERO);
            assertThat(rates.convertToMinor(new Money(120, rub), usd)).contains(BigInteger.TWO);
            assertThat(rates.convertToMinor(new Money(Long.MAX_VALUE, usd), rub))
                    .contains(BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(80)));
        } finally {
            fxMock.stop(0);
        }
    }

    @Test
    @DisplayName("CLI сравнивает валюты через FX и при отказе использует цены в валюте конфига")
    void comparesMixedOffersAndHandlesFxFailure(@TempDir Path tempDir) throws IOException {
        var partners = HttpServer.create(new InetSocketAddress(InetAddress.ofLiteral("127.0.0.1"), 0), 0);
        partners.createContext("/a", exchange -> respond(exchange, """
                {
                  "title": "Наушники A",
                  "price": 749000,
                  "currency": "RUB",
                  "deliveryDays": 2,
                  "inStock": true,
                  "link": "https://partner-a.example/headphones-x"
                }
                """));
        partners.createContext("/b", exchange -> respond(exchange, """
                {
                  "items": [
                    {"name":"Наушники B","cost":{"amount":8000,"currencyCode":"USD"},
                     "shipping":{"days":5},"available":true,"url":"https://partner-b.example/headphones-x"},
                    {"name":"Наушники B JPY","cost":{"amount":1,"currencyCode":"JPY"},
                     "shipping":{"days":1},"available":true,"url":"https://partner-b.example/headphones-x-jpy"}
                  ]
                }
                """));
        partners.start();
        try {
            var fxMock = MockFxServer.start(0);
            try {
                var path = writeConfig(tempDir, baseUrl(partners), baseUrl(fxMock) + "/rates");
                var result = CliRunner.run("--config", path.toString(), "--product", "headphones-x");

                assertThat(result.exitCode()).isZero();
                assertThat(result.stdout())
                        .contains(
                                "Лучшее предложение: provider-b",
                                "Цена: 80.00 USD",
                                "Цена для сравнения: 6400.00 RUB",
                                "FX: Нет курса JPY/RUB");
            } finally {
                fxMock.stop(0);
            }

            var path = writeConfig(tempDir, baseUrl(partners), baseUrl(partners) + "/missing-rates");
            var result = CliRunner.run("--config", path.toString(), "--product", "headphones-x");

            assertThat(result.exitCode()).isZero();
            assertThat(result.stdout())
                    .contains("provider-b -> OK", "FX: Не удалось получить курсы", "Лучшее предложение: provider-a");
        } finally {
            partners.stop(0);
        }
    }

    private static Path writeConfig(Path tempDir, String partnerUrl, String fxUrl) throws IOException {
        return Files.writeString(tempDir.resolve("config.json"), """
                {
                  "timeoutMs": 3000,
                  "retryCount": 0,
                  "currency": "RUB",
                  "fxUrl": "%s",
                  "providers": [
                    {"id":"provider-a","url":"%s/a"},
                    {"id":"provider-b","url":"%s/b"}
                  ],
                  "products":[{"id":"headphones-x","targetPriceMinor":700000}]
                }
                """.formatted(fxUrl, partnerUrl, partnerUrl));
    }

    private static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void respond(HttpExchange exchange, String json) throws IOException {
        try (exchange) {
            var bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
