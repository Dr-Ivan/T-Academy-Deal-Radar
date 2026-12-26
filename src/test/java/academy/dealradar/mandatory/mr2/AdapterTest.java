package academy.dealradar.mandatory.mr2;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import academy.dealradar.provider.OfferAdapters;
import academy.dealradar.support.MockProviderScenario;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Обязательные тесты: адаптеры под три формата партнёров. */
@DisplayName("MR2. Адаптеры форматов")
class AdapterTest {

    @Test
    @DisplayName("Формат провайдера A превращается в Offer")
    void adapterAProducesOffer() throws IOException {
        var json = """
            {
              "title": "Наушники X (a)",
              "price": 749000,
              "currency": "RUB",
              "deliveryDays": 2,
              "inStock": true,
              "link": "https://partner-a.example/headphones-x"
            }
            """;

        assertThat(parse(json, "headphones-x", "provider-a"))
                .containsExactly(new Offer(
                        "headphones-x",
                        "provider-a",
                        "Наушники X (a)",
                        new Money(749_000L, Currency.getInstance("RUB")),
                        URI.create("https://partner-a.example/headphones-x"),
                        true,
                        2));
    }

    @Test
    @DisplayName("Формат провайдера B превращается в Offer")
    void adapterBProducesOffer() throws IOException {
        var json = """
            {
              "items": [
                {
                  "name": "Наушники X (b)",
                  "cost": {"amount": 739000, "currencyCode": "RUB"},
                  "shipping": {"days": 5},
                  "available": true,
                  "url": "https://partner-b.example/headphones-x"
                },
                {
                  "name": "Витринные наушники X",
                  "cost": {"amount": 8000, "currencyCode": "USD"},
                  "shipping": {"days": 1},
                  "available": false,
                  "url": "https://partner-b.example/headphones-x-display"
                }
              ]
            }
            """;

        assertThat(parse(json, "headphones-x", "provider-b"))
                .containsExactly(
                        new Offer(
                                "headphones-x",
                                "provider-b",
                                "Наушники X (b)",
                                new Money(739_000L, Currency.getInstance("RUB")),
                                URI.create("https://partner-b.example/headphones-x"),
                                true,
                                5),
                        new Offer(
                                "headphones-x",
                                "provider-b",
                                "Витринные наушники X",
                                new Money(8_000L, Currency.getInstance("USD")),
                                URI.create("https://partner-b.example/headphones-x-display"),
                                false,
                                1));
    }

    @Test
    @DisplayName("Формат провайдера C превращается в Offer")
    void adapterCProducesOffer() throws IOException {
        var json = """
            {
              "offers": [
                {
                  "caption": "Ноутбук Pro (c)",
                  "price_rub_minor": 12100000,
                  "in_stock": false,
                  "delivery_days": 1,
                  "deeplink": "https://partner-c.example/laptop-pro"
                }
              ]
            }
            """;

        assertThat(parse(json, "laptop-pro", "provider-c"))
                .containsExactly(new Offer(
                        "laptop-pro",
                        "provider-c",
                        "Ноутбук Pro (c)",
                        new Money(12_100_000L, Currency.getInstance("RUB")),
                        URI.create("https://partner-c.example/laptop-pro"),
                        false,
                        1));
    }

    @Test
    @DisplayName("Битый JSON от провайдера не роняет программу")
    void invalidJsonDoesNotCrash(@TempDir Path tempDir) throws IOException {
        var result = MockProviderScenario.run(tempDir, "ok", "invalid-json", "ok");

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout())
                .contains(
                        "provider-a -> OK",
                        "provider-c -> OK",
                        "provider-b -> Некорректный ответ",
                        "Лучшее предложение: provider-c")
                .doesNotContain("  provider-b -");
    }

    private static List<Offer> parse(String json, String productId, String providerId) throws IOException {
        return OfferAdapters.parse(json.getBytes(StandardCharsets.UTF_8), productId, providerId);
    }
}
