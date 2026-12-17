package academy.dealradar.history;

import academy.dealradar.domain.PriceObservation;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/** Дополняет историю цен и возвращает её состояние до записи. */
public final class PriceHistoryStore {

    private static final ReentrantLock PROCESS_LOCK = new ReentrantLock();
    private static final JsonMapper JSON = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();
    private static final ObjectReader PRICE_LIST = JSON.readerForListOf(PriceObservation.class);

    private final Path file;
    private final Path directory;
    private final Path lockFile;

    public PriceHistoryStore(Path file) {
        this.file = file.toAbsolutePath().normalize();
        directory = Objects.requireNonNull(this.file.getParent(), "Для истории нужен путь к файлу");
        lockFile = this.file.resolveSibling(this.file.getFileName() + ".lock");
    }

    public List<PriceObservation> append(List<PriceObservation> observations) throws IOException, InterruptedException {
        return observations.isEmpty() ? List.of() : readAndAppend(observations);
    }

    public List<PriceObservation> snapshot() throws IOException, InterruptedException {
        return Files.notExists(file) ? List.of() : readAndAppend(List.of());
    }

    private List<PriceObservation> readAndAppend(List<PriceObservation> observations)
            throws IOException, InterruptedException {
        PROCESS_LOCK.lockInterruptibly();
        try {
            Files.createDirectories(directory);
            try (var channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                    var _ = channel.lock()) {
                var previous = read();
                if (!observations.isEmpty()) {
                    var updated = new ArrayList<>(previous);
                    updated.addAll(observations);
                    write(updated);
                }
                return previous;
            }
        } finally {
            PROCESS_LOCK.unlock();
        }
    }

    private List<PriceObservation> read() throws IOException {
        try (var input = Files.newInputStream(file)) {
            List<PriceObservation> history = PRICE_LIST.readValue(input);
            if (history == null || history.stream().anyMatch(Objects::isNull)) {
                throw new IOException("История должна быть массивом записей о ценах");
            }
            return List.copyOf(history);
        } catch (NoSuchFileException missing) {
            return List.of();
        }
    }

    private void write(List<PriceObservation> observations) throws IOException {
        var temporary = Files.createTempFile(directory, "history-", ".tmp");
        try {
            JSON.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), observations);
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
