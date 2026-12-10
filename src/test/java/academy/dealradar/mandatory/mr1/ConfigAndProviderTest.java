package academy.dealradar.mandatory.mr1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.ConfigLoader;
import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.provider.ProviderAAdapter;
import academy.dealradar.provider.ProviderHttpClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Currency;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Обязательные тесты: конфиг и первый провайдер. */
@DisplayName("MR1. Конфиг и один провайдер")
class ConfigAndProviderTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Пустой список товаров или провайдеров отклоняется")
    void emptyProductsOrProvidersAreRejected() throws IOException {
        assertConfigRejected(config -> config.putArray("products"), "products");
        assertConfigRejected(config -> config.putArray("providers"), "providers");
    }

    @Test
    @DisplayName("timeoutMs <= 0 и retryCount < 0 отклоняются")
    void invalidTimeoutOrRetryIsRejected() throws IOException {
        assertConfigRejected(config -> config.put("timeoutMs", 0), "timeoutMs");
        assertConfigRejected(config -> config.put("timeoutMs", -1), "timeoutMs");
        assertConfigRejected(config -> config.put("retryCount", -1), "retryCount");
    }

    @Test
    @DisplayName("Отрицательная цена и пустая валюта отклоняются")
    void invalidMoneyIsRejected() throws IOException {
        assertConfigRejected(
                config -> config.withObject("/products/0").put("targetPriceMinor", -1), "targetPriceMinor");
        assertConfigRejected(config -> config.put("currency", ""), "currency");
    }

    @Test
    @DisplayName("Запрос к одному провайдеру выполняется, ответ превращается в Offer")
    void singleProviderResponseBecomesOffer() throws IOException, InterruptedException {
        var productId = "headphones-x";
        var timeout = Duration.ofSeconds(5);
        var server = MockPartnerServer.start(0);
        try (var client = HttpClient.newBuilder().connectTimeout(timeout).build()) {
            var endpoint = URI.create("http://localhost:" + server.getAddress().getPort() + "/provider-a/offers");
            var provider = new AppConfig.Provider("provider-a", endpoint);
            var body = new ProviderHttpClient(client, timeout).fetch(provider, productId);

            var expected = new Offer(
                    productId,
                    provider.id(),
                    "Наушники X (a)",
                    new Money(749_000L, Currency.getInstance("RUB")),
                    URI.create("https://partner-a.example/headphones-x"),
                    true,
                    2);
            assertThat(ProviderAAdapter.parse(body, productId, provider.id())).containsExactly(expected);
        } finally {
            server.stop(0);
            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.close();
            }
        }
    }

    private void assertConfigRejected(Consumer<ObjectNode> change, String field) throws IOException {
        var config = JSON.createObjectNode();
        config.put("timeoutMs", 2_000);
        config.put("retryCount", 0);
        config.put("currency", "RUB");
        config.putArray("providers")
                .addObject()
                .put("id", "provider-a")
                .put("url", "http://localhost:8085/provider-a/offers");
        config.putArray("products").addObject().put("id", "headphones-x").put("targetPriceMinor", 700_000);
        change.accept(config);

        var file = tempDir.resolve("config.json");
        JSON.writeValue(file.toFile(), config);
        assertThatThrownBy(() -> ConfigLoader.load(file))
                .isInstanceOf(IOException.class)
                .hasMessageContaining(field);
    }
}
