package academy.dealradar.history;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.domain.PriceObservation;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PriceHistoryStoreTest {

    private static final int OBSERVATION_LIMIT = 1_000;
    private static final Instant START = Instant.parse("2026-03-01T10:00:00Z");
    private static final Currency RUB = Currency.getInstance("RUB");
    private static final Currency USD = Currency.getInstance("USD");

    @Test
    @DisplayName("При записи хранит последние наблюдения отдельно по товару и валюте")
    void retainsRecentObservationsPerProductAndCurrency(@TempDir Path tempDir)
            throws IOException, InterruptedException {
        var store = new PriceHistoryStore(tempDir.resolve("history.json"));
        var olderUsd = observation("headphones-x", USD, 0);
        var olderCoffee = observation("coffee-machine", RUB, 0);
        var rubPrices = IntStream.range(0, OBSERVATION_LIMIT)
                .mapToObj(index -> observation("headphones-x", RUB, index))
                .toList();
        var initial = new ArrayList<>(List.of(olderUsd, olderCoffee));
        initial.addAll(rubPrices);
        store.append(initial);

        var next = observation("headphones-x", RUB, OBSERVATION_LIMIT);
        assertThat(store.append(List.of(next))).containsExactlyElementsOf(initial);

        var expected = new ArrayList<>(List.of(olderUsd, olderCoffee));
        expected.addAll(rubPrices.subList(1, rubPrices.size()));
        expected.add(next);
        assertThat(store.snapshot()).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("Два экземпляра хранилища дополняют один файл без потери записей")
    void coordinatesConcurrentAppendsToSameFile(@TempDir Path tempDir)
            throws IOException, InterruptedException, ExecutionException, TimeoutException {
        var firstStore = new PriceHistoryStore(tempDir.resolve("history.json"));
        var secondStore = new PriceHistoryStore(tempDir.resolve(".").resolve("history.json"));
        var first = observation("headphones-x", RUB, 0);
        var second = observation("headphones-x", RUB, 1);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var firstWrite = executor.submit(() -> firstStore.append(List.of(first)));
            var secondWrite = executor.submit(() -> secondStore.append(List.of(second)));
            assertThat(firstWrite.get(5, TimeUnit.SECONDS).size()
                            + secondWrite.get(5, TimeUnit.SECONDS).size())
                    .isEqualTo(1);
        }

        assertThat(firstStore.snapshot()).containsExactlyInAnyOrder(first, second);
    }

    private static PriceObservation observation(String productId, Currency currency, int index) {
        return new PriceObservation(
                START.plusSeconds(index), productId, "provider-a", currency, BigInteger.valueOf(700_000L + index));
    }
}
