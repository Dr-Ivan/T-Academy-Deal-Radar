package academy.dealradar.report;

import static academy.dealradar.io.FilePaths.sameFile;

import academy.dealradar.service.CheckRunResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/** Проверяет назначение отчёта и записывает готовый файл. */
public final class ReportFile {

    private final Path path;
    private final OutputFormat format;

    private ReportFile(Path path, OutputFormat format) {
        this.path = path;
        this.format = format;
    }

    public static ReportFile resolve(Path requested, Path configPath, Path historyPath) throws IOException {
        var path = requested.toAbsolutePath().normalize();
        var format = OutputFormat.fromPath(path);
        if (sameFile(path, configPath) || sameFile(path, historyPath)) {
            throw new IllegalArgumentException("Путь отчёта должен отличаться от путей конфига и истории.");
        }
        return new ReportFile(path, format);
    }

    public Path path() {
        return path;
    }

    public void write(CheckRunResult result) throws IOException {
        var contents = format.createRenderer().render(result);
        var directory = Objects.requireNonNull(path.getParent());
        Files.createDirectories(directory);
        var temporary = Files.createTempFile(directory, "report-", ".tmp");
        try {
            Files.writeString(temporary, contents, StandardCharsets.UTF_8);
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
