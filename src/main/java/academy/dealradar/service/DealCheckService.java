package academy.dealradar.service;

import academy.dealradar.config.AppConfig;
import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import academy.dealradar.domain.OfferSelector;
import academy.dealradar.fx.FxRateClient;
import academy.dealradar.fx.FxRateClient.Rates;
import academy.dealradar.provider.OfferAdapters;
import academy.dealradar.provider.ProviderHttpClient;
import academy.dealradar.provider.ProviderHttpClient.HttpStatusException;
import academy.dealradar.provider.ProviderResponseCache;
import academy.dealradar.service.ProductCheckResult.ProviderError;
import java.io.IOException;
import java.math.BigInteger;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.Currency;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DealCheckService {

    private static final Logger LOG = LoggerFactory.getLogger(DealCheckService.class);

    private final ProviderHttpClient http;
    private final @Nullable ProviderResponseCache cache;
    private final @Nullable FxRateClient fx;

    public DealCheckService(ProviderHttpClient http) {
        this(http, null);
    }

    public DealCheckService(ProviderHttpClient http, @Nullable ProviderResponseCache cache) {
        this(http, cache, null);
    }

    public DealCheckService(ProviderHttpClient http, @Nullable ProviderResponseCache cache, @Nullable FxRateClient fx) {
        this.http = Objects.requireNonNull(http);
        this.cache = cache;
        this.fx = fx;
    }

    public ProductCheckResult check(AppConfig config, String productId)
            throws InterruptedException, ExecutionException {
        var tasks = config.providers().stream()
                .<Callable<ProviderOutcome>>map(
                        provider -> () -> checkProvider(provider, productId, config.retryCount()))
                .toList();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = executor.invokeAll(tasks);
            var offers = new ArrayList<Offer>();
            var successfulProviderIds = new ArrayList<String>();
            var providerErrors = new ArrayList<ProviderError>();

            for (var future : futures) {
                switch (future.get()) {
                    case ProviderSuccess(var providerId, var providerOffers) -> {
                        successfulProviderIds.add(providerId);
                        offers.addAll(providerOffers);
                    }
                    case ProviderFailure(var error) -> providerErrors.add(error);
                }
            }

            var currency = config.currency();
            var fxWarnings = new LinkedHashSet<String>();
            var rates = fetchRates(offers, currency, fxWarnings);
            var best = OfferSelector.selectComparable(
                    offers,
                    currency,
                    price -> rates.flatMap(availableRates -> convert(price, currency, availableRates, fxWarnings)));
            return new ProductCheckResult(
                    productId, offers, best, successfulProviderIds, providerErrors, List.copyOf(fxWarnings));
        }
    }

    private ProviderOutcome checkProvider(AppConfig.Provider provider, String productId, int retryCount)
            throws InterruptedException {
        var providerId = provider.id();
        if (!OfferAdapters.supports(providerId)) {
            return new ProviderFailure(new ProviderError(providerId, null, null, "Нет адаптера для формата ответа"));
        }

        try {
            return new ProviderSuccess(providerId, loadOffers(provider, productId, retryCount));
        } catch (HttpStatusException failure) {
            var statusCode = failure.statusCode();
            var attempts = failure.attempts();
            var message = "HTTP %d (попыток: %d)".formatted(statusCode, attempts);
            return new ProviderFailure(new ProviderError(providerId, statusCode, attempts, message));
        } catch (HttpTimeoutException failure) {
            return new ProviderFailure(new ProviderError(providerId, null, null, "Таймаут запроса"));
        } catch (IOException failure) {
            return new ProviderFailure(new ProviderError(providerId, null, null, failureMessage(failure)));
        }
    }

    private List<Offer> loadOffers(AppConfig.Provider provider, String productId, int retryCount)
            throws IOException, InterruptedException {
        if (cache != null) {
            var cached = cache.read(provider, productId);
            if (cached.isPresent()) {
                try {
                    return OfferAdapters.parse(cached.orElseThrow(), productId, provider.id());
                } catch (IOException failure) {
                    LOG.debug("Ответ из кэша {} для {} не прошёл разбор", provider.id(), productId, failure);
                }
            }
        }

        var body = http.fetch(provider, productId, retryCount);
        var offers = OfferAdapters.parse(body, productId, provider.id());
        if (cache != null) {
            cache.write(provider, productId, body);
        }
        return offers;
    }

    private Optional<Rates> fetchRates(List<Offer> offers, Currency currency, Set<String> warnings)
            throws InterruptedException {
        if (fx == null
                || offers.stream()
                        .noneMatch(offer -> offer.available()
                                && !currency.equals(offer.price().currency()))) {
            return Optional.empty();
        }

        try {
            return Optional.of(fx.fetch());
        } catch (IOException failure) {
            warnings.add("Не удалось получить курсы. " + failureMessage(failure));
            return Optional.empty();
        }
    }

    private static Optional<BigInteger> convert(Money price, Currency currency, Rates rates, Set<String> warnings) {
        var amount = rates.convertToMinor(price, currency);
        if (amount.isEmpty()) {
            warnings.add("Нет курса " + price.currency().getCurrencyCode() + "/" + currency.getCurrencyCode());
        }
        return amount;
    }

    private static String failureMessage(IOException failure) {
        var message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }

    private sealed interface ProviderOutcome permits ProviderSuccess, ProviderFailure {}

    private record ProviderSuccess(String providerId, List<Offer> offers) implements ProviderOutcome {}

    private record ProviderFailure(ProviderError error) implements ProviderOutcome {}
}
