package academy.dealradar.cli;

import static academy.dealradar.domain.PriceFormatter.formatPrice;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.ConfigLoader;
import academy.dealradar.domain.PriceAlert;
import academy.dealradar.domain.PriceTrend;
import academy.dealradar.notification.AlertNotifier;
import academy.dealradar.notification.FileAlertNotifier;
import academy.dealradar.notification.WebhookAlertNotifier;
import academy.dealradar.report.ReportFile;
import academy.dealradar.service.CheckRunResult;
import academy.dealradar.service.CheckRunResult.Status;
import academy.dealradar.service.CheckRunSession;
import academy.dealradar.service.ProductCheckResult;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.ExitCode;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** Запускает проверку предложений по товарам из конфига. */
@Command(name = "deal-radar", description = "Ищет лучшее предложение по товару.")
public final class DealRadarCommand implements Callable<Integer> {

    @SuppressWarnings("UnusedVariable")
    @Option(
            names = {"-h", "--help"},
            usageHelp = true,
            description = "Показать справку.")
    private boolean helpRequested;

    @Option(names = "--config", required = true, paramLabel = "<path>", description = "Путь к JSON-конфигу.")
    private @Nullable Path configPath;

    @Option(names = "--history-file", paramLabel = "<path>", description = "Путь к файлу истории цен.")
    private @Nullable Path historyFile;

    @Option(
            names = "--trend-days",
            paramLabel = "<days>",
            description = "Показать динамику цен за указанное число суток.")
    private @Nullable Integer trendDays;

    @Option(names = "--report", paramLabel = "<path>", description = "Записать отчёт в файл .json, .md или .html.")
    private @Nullable Path reportPath;

    @Option(names = "--notify-file", paramLabel = "<path>", description = "Дополнить файл уведомлений о ценах.")
    private @Nullable Path notifyFile;

    @Option(names = "--notify-webhook", paramLabel = "<url>", description = "Отправить алерты через HTTP POST.")
    private @Nullable URI notifyWebhook;

    @ArgGroup(exclusive = true, multiplicity = "1")
    private @Nullable ProductSelection productSelection;

    @Spec
    private @Nullable CommandSpec spec;

    @Override
    public Integer call() {
        var commandLine = Objects.requireNonNull(spec).commandLine();
        var path = Objects.requireNonNull(configPath);
        var selection = Objects.requireNonNull(productSelection);
        var requestedProduct = selection.productId;

        if (!selection.all && requestedProduct == null) {
            commandLine.getErr().println("Укажите --product <id> или --all.");
            return ExitCode.USAGE;
        }

        var configuredTrendDays = trendDays;
        if (configuredTrendDays != null && configuredTrendDays <= 0) {
            commandLine.getErr().println("Параметр --trend-days должен быть положительным целым числом.");
            return ExitCode.USAGE;
        }

        AppConfig config;
        try {
            config = ConfigLoader.load(path);
        } catch (IOException failure) {
            commandLine.getErr().printf("Ошибка чтения конфига %s. %s%n", path, failure.getMessage());
            return ExitCode.USAGE;
        }

        var products = selection.all
                ? config.products()
                : config.products().stream()
                        .filter(product -> product.id().equals(requestedProduct))
                        .toList();
        if (products.isEmpty()) {
            commandLine.getErr().printf("Неизвестный товар %s.%n", requestedProduct);
            return ExitCode.USAGE;
        }

        return checkProducts(
                commandLine,
                config,
                path,
                products,
                selection.all,
                configuredTrendDays == null ? 0 : configuredTrendDays);
    }

    private int checkProducts(
            CommandLine commandLine,
            AppConfig config,
            Path configPath,
            List<AppConfig.Product> products,
            boolean allProducts,
            int trendDays) {
        var err = commandLine.getErr();
        var historyPath = CheckRunSession.resolveHistoryPath(configPath, historyFile);
        if (historyPath.getFileName() == null) {
            err.println("Для истории укажите путь к файлу.");
            return ExitCode.USAGE;
        }

        var configuredReport = reportPath;
        ReportFile report;
        Map<String, AlertNotifier> notifiers;
        try {
            report = configuredReport == null ? null : ReportFile.resolve(configuredReport, configPath, historyPath);
            notifiers = createNotifiers(configPath, historyPath, report, Duration.ofMillis(config.timeoutMs()));
        } catch (IllegalArgumentException failure) {
            err.println(failure.getMessage());
            return ExitCode.USAGE;
        } catch (IOException failure) {
            err.printf("Ошибка доступа к выходному файлу. %s%n", failure.getMessage());
            return ExitCode.SOFTWARE;
        }

        var subject =
                allProducts ? "всех товаров" : "товара " + products.getFirst().id();
        CheckRunResult result;
        try (var session = new CheckRunSession(config, configPath, historyPath)) {
            result = session.service().check(config, products, trendDays);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            err.printf("Проверка %s прервана.%n", subject);
            return ExitCode.SOFTWARE;
        } catch (ExecutionException failure) {
            err.printf("Ошибка проверки %s. %s%n", subject, failure.getMessage());
            return ExitCode.SOFTWARE;
        } catch (IOException failure) {
            err.printf("Ошибка работы с историей %s. %s%n", historyPath, failure.getMessage());
            return ExitCode.SOFTWARE;
        }
        return finishRun(commandLine, result, allProducts, report, notifiers);
    }

    private Map<String, AlertNotifier> createNotifiers(
            Path configPath, Path historyPath, @Nullable ReportFile report, Duration timeout) throws IOException {
        var notifiers = new LinkedHashMap<String, AlertNotifier>();
        var destination = notifyFile;
        if (destination != null) {
            var protectedFiles = new ArrayList<>(List.of(configPath, historyPath));
            if (report != null) {
                protectedFiles.add(report.path());
            }
            notifiers.put("--notify-file", FileAlertNotifier.resolve(destination, protectedFiles));
        }
        var endpoint = notifyWebhook;
        if (endpoint != null) {
            notifiers.put("--notify-webhook", new WebhookAlertNotifier(endpoint, timeout));
        }
        return notifiers;
    }

    private static int finishRun(
            CommandLine commandLine,
            CheckRunResult result,
            boolean allProducts,
            @Nullable ReportFile report,
            Map<String, AlertNotifier> notifiers) {
        var out = commandLine.getOut();
        var status = result.status();
        for (var productResult : result.productResults()) {
            if (allProducts) {
                out.printf("Проверка товара: %s%n", productResult.productId());
            }
            printResult(out, productResult);
        }
        printAlerts(out, result.alerts());
        printTrends(out, result.trends());
        if (allProducts) {
            out.printf("Статус запуска: %s%n", status);
        }

        var reportWritten = true;
        if (report != null) {
            try {
                report.write(result);
            } catch (IOException failure) {
                commandLine.getErr().printf("Ошибка записи отчёта %s. %s%n", report.path(), failure.getMessage());
                reportWritten = false;
            }
        }
        var delivered = deliverAlerts(commandLine.getErr(), result.alerts(), notifiers);
        return status == Status.FAILED || !reportWritten || !delivered ? ExitCode.SOFTWARE : ExitCode.OK;
    }

    private static boolean deliverAlerts(
            PrintWriter err, List<PriceAlert> alerts, Map<String, AlertNotifier> notifiers) {
        var delivered = true;
        for (var entry : notifiers.entrySet()) {
            try {
                entry.getValue().send(alerts);
            } catch (IOException failure) {
                err.printf(
                        "Ошибка уведомления %s. %s%n",
                        entry.getKey(),
                        Objects.toString(
                                failure.getMessage(), failure.getClass().getSimpleName()));
                delivered = false;
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                err.printf("Уведомление %s прервано.%n", entry.getKey());
                return false;
            }
        }
        return delivered;
    }

    private static void printAlerts(PrintWriter out, List<PriceAlert> alerts) {
        for (var alert : alerts) {
            var price = alert.price();
            var reference = alert.type() == PriceAlert.Type.PRICE_DROP ? "предыдущая цена" : "целевая цена";
            out.printf(
                    "Алерт: %s, товар %s, провайдер %s, цена %s, %s %s%n",
                    alert.type().code(),
                    price.productId(),
                    price.providerId(),
                    formatPrice(price.amountMinor(), price.currency()),
                    reference,
                    formatPrice(alert.referenceAmountMinor(), price.currency()));
        }
    }

    private static void printResult(PrintWriter out, ProductCheckResult result) {
        for (var providerId : result.successfulProviderIds()) {
            out.printf("%s -> OK%n", providerId);
        }
        for (var error : result.providerErrors()) {
            out.printf("%s -> %s%n", error.providerId(), error.message());
        }
        for (var warning : result.fxWarnings()) {
            out.printf("FX: %s%n", warning);
        }

        if (!result.offers().isEmpty()) {
            out.println("Предложения:");
            for (var offer : result.offers()) {
                out.printf(
                        "  %s - %s, %s, доставка %d дн., %s%n",
                        offer.providerId(),
                        offer.title(),
                        formatPrice(offer.price()),
                        offer.deliveryDays(),
                        offer.available() ? "в наличии" : "нет в наличии");
            }
        }

        if (result.bestComparedOffer().isEmpty()) {
            out.printf("Подходящих предложений для %s нет.%n", result.productId());
            return;
        }

        var best = result.bestComparedOffer().orElseThrow();
        var offer = best.offer();
        out.printf(
                "Товар: %s (%s)%nЛучшее предложение: %s%nЦена: %s%nСрок доставки: %d дн.%nСсылка: %s%n",
                offer.title(),
                offer.productId(),
                offer.providerId(),
                formatPrice(offer.price()),
                offer.deliveryDays(),
                offer.url());
        if (!offer.price().currency().equals(best.currency())) {
            out.printf("Цена для сравнения: %s%n", formatPrice(best.amountMinor(), best.currency()));
        }
    }

    private static void printTrends(PrintWriter out, List<PriceTrend> trends) {
        for (var trend : trends) {
            var currency = trend.currency();
            out.printf(
                    "Динамика для %s (%s), наблюдений: %d%n",
                    trend.productId(), currency.getCurrencyCode(), trend.observationCount());
            out.printf("  Период с %s по %s%n", trend.fromInclusive(), trend.toInclusive());

            var prices = trend.summary();
            if (prices == null) {
                continue;
            }
            out.printf(
                    "  Первая: %s, последняя: %s, минимум: %s, максимум: %s%n",
                    formatPrice(prices.firstAmountMinor(), currency),
                    formatPrice(prices.lastAmountMinor(), currency),
                    formatPrice(prices.minimumAmountMinor(), currency),
                    formatPrice(prices.maximumAmountMinor(), currency));
            var change = trend.changeAmountMinor()
                    .map(amount -> formatPrice(amount, currency))
                    .orElse("нужно минимум два наблюдения");
            out.printf("  Изменение: %s%n", change);
        }
    }

    private static final class ProductSelection {

        @Option(
                names = "--product",
                required = true,
                paramLabel = "<id>",
                description = "Идентификатор товара из конфига.")
        private @Nullable String productId;

        @Option(names = "--all", required = true, description = "Проверить все товары из конфига.")
        private boolean all;
    }
}
