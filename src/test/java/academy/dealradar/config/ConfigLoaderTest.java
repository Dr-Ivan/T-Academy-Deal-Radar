package academy.dealradar.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
}
