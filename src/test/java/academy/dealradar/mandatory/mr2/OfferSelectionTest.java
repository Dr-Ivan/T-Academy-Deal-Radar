package academy.dealradar.mandatory.mr2;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import academy.dealradar.domain.OfferSelector;
import java.net.URI;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Обязательные тесты: выбор лучшего предложения. */
@DisplayName("MR2. Выбор лучшего предложения")
class OfferSelectionTest {

    private static final Currency RUB = Currency.getInstance("RUB");

    @Test
    @DisplayName("Выбирается минимальная цена")
    void cheapestOfferWins() {
        var faster = offer("provider-a", 749_000L, true, 2);
        var cheapest = offer("provider-b", 739_000L, true, 5);

        assertThat(OfferSelector.selectBest(List.of(faster, cheapest), RUB)).contains(cheapest);
    }

    @Test
    @DisplayName("При равной цене выигрывает меньший срок доставки")
    void deliveryBreaksPriceTie() {
        var slower = offer("provider-b", 739_000L, true, 5);
        var faster = offer("provider-c", 739_000L, true, 3);

        assertThat(OfferSelector.selectBest(List.of(slower, faster), RUB)).contains(faster);
    }

    @Test
    @DisplayName("При полном равенстве выигрывает лексикографически меньший providerId")
    void providerIdBreaksFullTie() {
        var firstById = offer("provider-a", 739_000L, true, 3);
        var secondById = offer("provider-b", 739_000L, true, 3);

        assertThat(OfferSelector.selectBest(List.of(secondById, firstById), RUB))
                .contains(firstById);
    }

    @Test
    @DisplayName("Недоступные офферы не участвуют в выборе")
    void unavailableOffersAreIgnored() {
        var unavailable = offer("provider-c", 729_000L, false, 1);
        var available = offer("provider-b", 739_000L, true, 5);

        assertThat(OfferSelector.selectBest(List.of(unavailable, available), RUB))
                .contains(available);
    }

    private static Offer offer(String providerId, long amountMinor, boolean available, int deliveryDays) {
        return new Offer(
                "headphones-x",
                providerId,
                "Наушники X",
                new Money(amountMinor, RUB),
                URI.create("https://" + providerId + ".example/headphones-x"),
                available,
                deliveryDays);
    }
}
