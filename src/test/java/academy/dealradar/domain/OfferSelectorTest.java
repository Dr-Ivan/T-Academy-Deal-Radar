package academy.dealradar.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OfferSelectorTest {

    @Test
    @DisplayName("Выбирает минимальную цену среди доступных предложений в нужной валюте")
    void selectsCheapestAvailableOfferInRequestedCurrency() {
        var rub = Currency.getInstance("RUB");
        var usd = Currency.getInstance("USD");
        var best = offer("provider-b", 800_000L, rub, true);
        var offers = List.of(
                offer("provider-a", 900_000L, rub, true),
                offer("provider-c", 700_000L, rub, false),
                offer("provider-d", 100_000L, usd, true),
                best);

        assertThat(OfferSelector.selectBest(offers, rub)).contains(best);
    }

    @Test
    @DisplayName("Возвращает пустой результат, если подходящих предложений нет")
    void returnsEmptyWhenNoOfferMatches() {
        var rub = Currency.getInstance("RUB");
        var usd = Currency.getInstance("USD");
        var offers = List.of(offer("provider-a", 700_000L, rub, false), offer("provider-b", 100_000L, usd, true));

        assertThat(OfferSelector.selectBest(offers, rub)).isEmpty();
        assertThat(OfferSelector.selectBest(List.of(), rub)).isEmpty();
    }

    private static Offer offer(String providerId, long amountMinor, Currency currency, boolean available) {
        return new Offer(
                "headphones-x",
                providerId,
                "Наушники X",
                new Money(amountMinor, currency),
                URI.create("https://partner.example/headphones-x"),
                available,
                2);
    }
}
