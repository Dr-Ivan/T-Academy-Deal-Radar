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
}
