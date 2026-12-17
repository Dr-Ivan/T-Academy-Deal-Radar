package academy.dealradar.notification;

import static academy.dealradar.io.FilePaths.sameFile;

import academy.dealradar.domain.PriceAlert;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLockInterruptionException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/** Дополняет файл уведомлений записями JSONL. */
public final class FileAlertNotifier implements AlertNotifier {

    private static final ReentrantLock PROCESS_LOCK = new ReentrantLock();

    private final Path path;

    private FileAlertNotifier(Path path) {
        this.path = path;
    }

    public static FileAlertNotifier resolve(Path destination, List<Path> protectedFiles) throws IOException {
        var path = destination.toAbsolutePath().normalize();
        if (path.getFileName() == null || (Files.exists(path) && !Files.isRegularFile(path))) {
            throw new IllegalArgumentException("Для --notify-file укажите путь к файлу.");
        }
        for (var protectedFile : protectedFiles) {
            if (sameFile(path, protectedFile)) {
                throw new IllegalArgumentException("Файл уведомлений должен отличаться от конфига, истории и отчёта.");
            }
        }
        return new FileAlertNotifier(path);
    }

    @Override
    public void send(List<PriceAlert> alerts) throws IOException, InterruptedException {
        if (alerts.isEmpty()) {
            return;
        }

        var contents = StandardCharsets.UTF_8.encode(AlertJson.lines(alerts));
        PROCESS_LOCK.lockInterruptibly();
        try {
            Files.createDirectories(Objects.requireNonNull(path.getParent()));
            try (var channel = FileChannel.open(
                            path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
                    var _ = channel.lock()) {
                append(channel, contents);
            } catch (FileLockInterruptionException | ClosedByInterruptException failure) {
                var interrupted = new InterruptedException("Запись файла уведомлений прервана.");
                interrupted.initCause(failure);
                throw interrupted;
            }
        } finally {
            PROCESS_LOCK.unlock();
        }
    }

    private static void append(FileChannel channel, ByteBuffer contents) throws IOException {
        var originalSize = channel.size();
        var lastByte = ByteBuffer.allocate(1);
        channel.position(originalSize);
        try {
            if (originalSize > 0 && channel.read(lastByte, originalSize - 1) == 1 && lastByte.get(0) != '\n') {
                writeFully(channel, ByteBuffer.wrap(new byte[] {'\n'}));
            }
            writeFully(channel, contents);
        } catch (IOException failure) {
            try {
                channel.truncate(originalSize);
            } catch (IOException rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    private static void writeFully(FileChannel channel, ByteBuffer contents) throws IOException {
        while (contents.hasRemaining()) {
            channel.write(contents);
        }
    }
}
