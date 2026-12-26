package academy.dealradar.cli;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.ConfigLoader;
import academy.dealradar.http.CheckHttpServer;
import academy.dealradar.service.CheckRunSession;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.Callable;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.ExitCode;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** Запускает локальный HTTP-сервис Deal Radar. */
@Command(
        name = "deal-radar-server",
        description = "Запускает локальную проверку через POST /check.",
        showDefaultValues = true)
public final class CheckServerCommand implements Callable<Integer> {

    private static final int MAX_PORT = 65_535;

    @SuppressWarnings("UnusedVariable")
    @Option(
            names = {"-h", "--help"},
            usageHelp = true,
            description = "Показать справку.")
    private boolean helpRequested;

    @Option(
            names = "--config",
            defaultValue = "config/config.example.json",
            paramLabel = "<path>",
            description = "Путь к JSON-конфигу.")
    private @Nullable Path configPath;

    @Option(
            names = "--port",
            defaultValue = "8087",
            paramLabel = "<port>",
            description = "Локальный порт HTTP-сервиса.")
    private int port;

    @Option(names = "--history-file", paramLabel = "<path>", description = "Путь к файлу истории цен.")
    private @Nullable Path historyFile;

    @Spec
    private @Nullable CommandSpec spec;

    public static void main(String[] args) {
        var exitCode = new CommandLine(new CheckServerCommand()).execute(args);
        if (exitCode != ExitCode.OK) {
            System.exit(exitCode);
        }
    }

    @Override
    public Integer call() {
        var commandLine = Objects.requireNonNull(spec).commandLine();
        var path = Objects.requireNonNull(configPath);
        var historyPath = CheckRunSession.resolveHistoryPath(path, historyFile);
        var err = commandLine.getErr();
        if (port < 0 || port > MAX_PORT) {
            err.println("Укажите порт от 0 до 65535.");
            return ExitCode.USAGE;
        }
        if (historyPath.getFileName() == null) {
            err.println("Для истории укажите путь к файлу.");
            return ExitCode.USAGE;
        }

        AppConfig config;
        try {
            config = ConfigLoader.load(path);
        } catch (IOException failure) {
            err.printf("Ошибка чтения конфига %s. %s%n", path, failure.getMessage());
            return ExitCode.USAGE;
        }
        return startServer(commandLine, config, path, historyPath);
    }

    private int startServer(CommandLine commandLine, AppConfig config, Path path, Path historyPath) {
        var session = new CheckRunSession(config, path, historyPath);
        CheckHttpServer server;
        try {
            server = CheckHttpServer.start(port, config, session.service());
        } catch (IOException | IllegalStateException failure) {
            session.close();
            commandLine.getErr().printf("Не удалось запустить HTTP-сервис. %s%n", failure.getMessage());
            return ExitCode.SOFTWARE;
        }

        Runtime.getRuntime()
                .addShutdownHook(
                        Thread.ofPlatform().name("deal-radar-server-shutdown").unstarted(() -> {
                            try {
                                server.close();
                            } finally {
                                session.close();
                            }
                        }));
        var out = commandLine.getOut();
        out.printf("Deal Radar слушает http://127.0.0.1:%d/check%n", server.port());
        out.flush();
        return ExitCode.OK;
    }
}
