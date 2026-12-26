package academy.dealradar.service;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.config.AppConfig;
import academy.dealradar.domain.PriceObservation;
import academy.dealradar.domain.PriceTrend;
import academy.dealradar.history.PriceHistoryStore;
import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.provider.ProviderHttpClient;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PriceTrendTest {

    @Test
    @DisplayName("Динамика учитывает границы периода, валюту и цену текущего запуска")
    void calculatesTrendsFromHistory(@TempDir Path tempDir)
            throws IOException, InterruptedException, ExecutionException {
        var checkedAt = Instant.parse("2026-03-08T10:00:00Z");
        var from = Instant.parse("2026-03-01T10:00:00Z");
        var clock = Clock.fixed(checkedAt, ZoneOffset.UTC);
        var rub = Currency.getInstance("RUB");
        var usd = Currency.getInstance("USD");
        var historyPath = tempDir.resolve("history.json");
        var store = new PriceHistoryStore(historyPath);
        store.append(List.of(
                observation(checkedAt.minusSeconds(1), rub, 3_400_000),
                observation(from.minusNanos(1), rub, 1_000),
                observation(checkedAt.plusNanos(1), rub, 9_000_000),
                observation(from, usd, 1),
                observation(from, rub, 3_650_000),
                observation(checkedAt, rub, 3_550_000)));

        var products = List.of(
                new AppConfig.Product("coffee-machine", 0),
                new AppConfig.Product("unknown-product", 0),
                new AppConfig.Product("headphones-x", 0));

        var server = MockPartnerServer.start(0);
        try (var client = HttpClient.newHttpClient()) {
            var url = "http://127.0.0.1:" + server.getAddress().getPort() + "/provider-a/offers";
            var config = new AppConfig(
                    5000, 0, rub, List.of(new AppConfig.Provider("provider-a", URI.create(url))), products);
            var deal = new DealCheckService(new ProviderHttpClient(client, Duration.ofSeconds(5)));
            var service = new CheckRunService(deal, store, clock);
            var result = service.check(config, products, 7);

            assertThat(result.trends())
                    .extracting(PriceTrend::productId)
                    .containsExactly("coffee-machine", "unknown-product", "headphones-x");
            var coffee = result.trends().getFirst();
            assertThat(coffee)
                    .isEqualTo(new PriceTrend(
                            "coffee-machine",
                            rub,
                            from,
                            checkedAt,
                            4,
                            new PriceTrend.Summary(
                                    BigInteger.valueOf(3_650_000),
                                    BigInteger.valueOf(3_490_000),
                                    BigInteger.valueOf(3_400_000),
                                    BigInteger.valueOf(3_650_000))));
            assertThat(coffee.changeAmountMinor()).contains(BigInteger.valueOf(-160_000));

            var unknown = result.trends().get(1);
            assertThat(unknown.observationCount()).isZero();
            assertThat(unknown.summary()).isNull();
            var headphones = result.trends().getLast();
            assertThat(headphones.observationCount()).isOne();
            assertThat(headphones.changeAmountMinor()).isEmpty();

            var savedHistory = Files.readString(historyPath);
            var failingConfig = new AppConfig(
                    5000,
                    0,
                    rub,
                    List.of(new AppConfig.Provider("provider-a", URI.create(url + "?mode=500"))),
                    products);
            var failed = service.check(failingConfig, List.of(products.getFirst()), 7);
            assertThat(failed.status()).isEqualTo(CheckRunResult.Status.FAILED);
            assertThat(failed.trends()).containsExactly(coffee);
            assertThat(Files.readString(historyPath)).isEqualTo(savedHistory);
        } finally {
            server.stop(0);
            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.close();
            }
        }
    }

    private static PriceObservation observation(Instant checkedAt, Currency currency, long amountMinor) {
        return new PriceObservation(
                checkedAt, "coffee-machine", "provider-a", currency, BigInteger.valueOf(amountMinor));
    }
}
