package academy.dealradar.cli;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.ConfigLoader;
import academy.dealradar.domain.Money;
import academy.dealradar.fx.FxRateClient;
import academy.dealradar.provider.ProviderHttpClient;
import academy.dealradar.provider.ProviderResponseCache;
import academy.dealradar.service.DealCheckService;
import academy.dealradar.service.ProductCheckResult;
import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Currency;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.ExitCode;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** Выполняет одну проверку предложений по выбранному товару. */
@Command(name = "deal-radar", description = "Ищет лучшее предложение по товару.")
public final class DealRadarCommand implements Callable<Integer> {

    private static final String CACHE_DIRECTORY = ".deal-radar-cache";

    @SuppressWarnings("UnusedVariable")
    @Option(
            names = {"-h", "--help"},
            usageHelp = true,
            description = "Показать справку.")
    private boolean helpRequested;

    @Option(names = "--config", required = true, paramLabel = "<path>", description = "Путь к JSON-конфигу.")
    private @Nullable Path configPath;

    @Option(names = "--product", required = true, paramLabel = "<id>", description = "Идентификатор товара из конфига.")
    private @Nullable String productId;

    @Spec
    private @Nullable CommandSpec spec;

    @Override
    public Integer call() {
        var commandLine = Objects.requireNonNull(spec).commandLine();
        var path = Objects.requireNonNull(configPath);
        var requestedProduct = Objects.requireNonNull(productId);

        AppConfig config;
        try {
            config = ConfigLoader.load(path);
        } catch (IOException failure) {
            commandLine.getErr().printf("Ошибка чтения конфига %s. %s%n", path, failure.getMessage());
            return ExitCode.USAGE;
        }

        if (config.products().stream().noneMatch(product -> product.id().equals(requestedProduct))) {
            commandLine.getErr().printf("Неизвестный товар %s.%n", requestedProduct);
            return ExitCode.USAGE;
        }

        return checkProduct(commandLine, config, path, requestedProduct);
    }

    private static int checkProduct(CommandLine commandLine, AppConfig config, Path configPath, String productId) {
        var timeout = Duration.ofMillis(config.timeoutMs());
        var err = commandLine.getErr();
        try (var client = HttpClient.newBuilder().connectTimeout(timeout).build()) {
            var cache = config.cacheTtlMs() == 0
                    ? null
                    : new ProviderResponseCache(
                            configPath.toAbsolutePath().resolveSibling(CACHE_DIRECTORY), config.cacheTtlMs());
            var fx = config.fxEndpoint()
                    .map(endpoint -> new FxRateClient(client, timeout, endpoint))
                    .orElse(null);
            var service = new DealCheckService(new ProviderHttpClient(client, timeout), cache, fx);
            var result = service.check(config, productId);
            printResult(commandLine.getOut(), result);
            return result.successfulProviderIds().isEmpty() ? ExitCode.SOFTWARE : ExitCode.OK;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            err.printf("Проверка товара %s прервана.%n", productId);
            return ExitCode.SOFTWARE;
        } catch (ExecutionException failure) {
            err.printf("Ошибка проверки товара %s. %s%n", productId, failure.getMessage());
            return ExitCode.SOFTWARE;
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

    private static String formatPrice(Money price) {
        return formatPrice(BigInteger.valueOf(price.amountMinor()), price.currency());
    }

    private static String formatPrice(BigInteger amountMinor, Currency currency) {
        var amount = new BigDecimal(amountMinor, currency.getDefaultFractionDigits());
        return amount.toPlainString() + " " + currency.getCurrencyCode();
    }
}
