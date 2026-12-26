package academy.dealradar.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProviderAAdapterTest {

    @Test
    @DisplayName("Ответ A различает пустой ответ, отсутствие цены и явный ноль")
    void distinguishesEmptyResponseFromMissingAndZeroPrice() throws IOException {
        var zeroPriceOffer = """
                {
                  "title": "Наушники X",
                  "price": 0,
                  "currency": "RUB",
                  "deliveryDays": 0,
                  "inStock": false,
                  "link": "https://partner-a.example/headphones-x"
                }
                """;

        assertThat(parse("{}")).isEmpty();
        assertThatThrownBy(() -> parse(zeroPriceOffer.replace("\"price\": 0,", "")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("price");
        assertThat(parse(zeroPriceOffer)).singleElement().satisfies(offer -> {
            assertThat(offer.price()).isEqualTo(new Money(0, Currency.getInstance("RUB")));
            assertThat(offer.available()).isFalse();
        });
    }

    private static List<Offer> parse(String json) throws IOException {
        return ProviderAAdapter.parse(json.getBytes(StandardCharsets.UTF_8), "headphones-x", "provider-a");
    }
}
