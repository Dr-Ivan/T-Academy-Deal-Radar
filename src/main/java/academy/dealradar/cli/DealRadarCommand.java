package academy.dealradar.cli;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.ConfigLoader;
import academy.dealradar.domain.Offer;
import academy.dealradar.domain.OfferSelector;
import academy.dealradar.provider.ProviderAAdapter;
import academy.dealradar.provider.ProviderHttpClient;
import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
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

    private static final String PROVIDER_A = "provider-a";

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

        var provider = config.providers().stream()
                .filter(candidate -> candidate.id().equals(PROVIDER_A))
                .findFirst();
        if (provider.isEmpty()) {
            commandLine.getErr().printf("В конфиге требуется провайдер %s.%n", PROVIDER_A);
            return ExitCode.USAGE;
        }

        return checkProduct(commandLine, config, provider.orElseThrow(), requestedProduct);
    }

    private static int checkProduct(
            CommandLine commandLine, AppConfig config, AppConfig.Provider provider, String productId) {
        var timeout = Duration.ofMillis(config.timeoutMs());
        var err = commandLine.getErr();
        try (var client = HttpClient.newBuilder().connectTimeout(timeout).build()) {
            var body = new ProviderHttpClient(client, timeout).fetch(provider, productId);
            var offers = ProviderAAdapter.parse(body, productId, provider.id());
            var bestOffer = OfferSelector.selectBest(offers, config.currency());
            printResult(commandLine.getOut(), productId, provider.id(), bestOffer);
            return ExitCode.OK;
        } catch (HttpTimeoutException failure) {
            err.printf("Таймаут запроса к %s после %d мс.%n", provider.id(), config.timeoutMs());
            return ExitCode.SOFTWARE;
        } catch (IOException failure) {
            var detail = failure.getMessage();
            if (detail == null || detail.isBlank()) {
                detail = failure.getClass().getSimpleName();
            }
            err.printf("Ошибка проверки товара %s. %s%n", productId, detail);
            return ExitCode.SOFTWARE;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            err.printf("Запрос к %s прерван.%n", provider.id());
            return ExitCode.SOFTWARE;
        }
    }

    private static void printResult(PrintWriter out, String productId, String providerId, Optional<Offer> bestOffer) {
        if (bestOffer.isEmpty()) {
            out.printf("Подходящих предложений для %s у %s нет.%n", productId, providerId);
            return;
        }

        var offer = bestOffer.orElseThrow();
        var price = offer.price();
        var amount = BigDecimal.valueOf(price.amountMinor(), price.currency().getDefaultFractionDigits());

        out.printf(
                "Товар: %s (%s)%nЛучшее предложение: %s%nЦена: %s %s%nСрок доставки: %d дн.%nСсылка: %s%n",
                offer.title(),
                offer.productId(),
                offer.providerId(),
                amount.toPlainString(),
                price.currency().getCurrencyCode(),
                offer.deliveryDays(),
                offer.url());
    }
}
