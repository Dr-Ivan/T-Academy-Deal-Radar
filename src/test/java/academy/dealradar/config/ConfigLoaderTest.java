package academy.dealradar.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ConfigLoaderTest {

    @Test
    @DisplayName("Штатный конфиг читается с исходными настройками и целевыми ценами")
    void loadsExampleConfig() throws IOException {
        var config = ConfigLoader.load(Path.of("config", "config.example.json"));

        assertThat(config.timeoutMs()).isEqualTo(2_000);
        assertThat(config.retryCount()).isEqualTo(2);
        assertThat(config.currency().getCurrencyCode()).isEqualTo("RUB");
        assertThat(config.providers())
                .extracting(AppConfig.Provider::id)
                .containsExactly("provider-a", "provider-b", "provider-c");
        assertThat(config.products())
                .extracting(AppConfig.Product::targetPriceMinor)
                .containsExactly(700_000L, 12_000_000L, 3_500_000L);

        assertThat(config.providers())
                .extracting(AppConfig.Provider::minRequestIntervalMs)
                .containsOnly(0L);
        assertThat(config.cacheTtlMs()).isZero();
        assertThat(config.fxEndpoint()).isEmpty();
    }

    @Test
    @DisplayName("Недопустимый порт провайдера отклоняется при загрузке конфига")
    void rejectsInvalidProviderPort(@TempDir Path tempDir) throws IOException {
        var path = tempDir.resolve("config.json");
        for (int port : List.of(0, 65_536)) {
            Files.writeString(path, """
                    {
                      "timeoutMs": 2000,
                      "retryCount": 0,
                      "currency": "RUB",
                      "providers": [{"id": "provider-a", "url": "http://localhost:%d/provider-a/offers"}],
                      "products": [{"id": "headphones-x", "targetPriceMinor": 700000}]
                    }
                    """.formatted(port));
            assertThatThrownBy(() -> ConfigLoader.load(path))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("порт");
        }
    }

    @Test
    @DisplayName("Конфиг задаёт минимальный интервал запросов к провайдеру")
    void loadsProviderRequestInterval(@TempDir Path tempDir) throws IOException {
        var config = ConfigLoader.load(writeConfigWithInterval(tempDir, "500"));

        assertThat(config.providers().getFirst().minRequestIntervalMs()).isEqualTo(500);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "null", "1.5", "\"500\""})
    @DisplayName("Недопустимый интервал запросов отклоняется")
    void rejectsInvalidProviderRequestInterval(String interval, @TempDir Path tempDir) throws IOException {
        var path = writeConfigWithInterval(tempDir, interval);

        assertThatThrownBy(() -> ConfigLoader.load(path))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("minRequestIntervalMs");
    }

    private static Path writeConfigWithInterval(Path tempDir, String interval) throws IOException {
        return Files.writeString(tempDir.resolve("config.json"), """
                {
                  "timeoutMs": 2000,
                  "retryCount": 0,
                  "currency": "RUB",
                  "providers": [{
                    "id": "provider-a",
                    "url": "http://localhost:8085/provider-a/offers",
                    "minRequestIntervalMs": %s
                  }],
                  "products": [{"id": "headphones-x", "targetPriceMinor": 700000}]
                }
                """.formatted(interval));
    }
}
