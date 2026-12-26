package academy.dealradar.service;

import academy.dealradar.config.AppConfig;
import academy.dealradar.fx.FxRateClient;
import academy.dealradar.history.PriceHistoryStore;
import academy.dealradar.provider.ProviderHttpClient;
import academy.dealradar.provider.ProviderResponseCache;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import org.jspecify.annotations.Nullable;

/** Собирает сервис проверки и владеет его HTTP-клиентом. */
public final class CheckRunSession implements AutoCloseable {

    private static final String CACHE_DIRECTORY = ".deal-radar-cache";
    private static final Path DEFAULT_HISTORY_PATH = Path.of(".deal-radar", "history.json");

    private final HttpClient client;
    private final CheckRunService service;

    public CheckRunSession(AppConfig config, Path configPath, Path historyPath) {
        var timeout = Duration.ofMillis(config.timeoutMs());
        var historyStore = new PriceHistoryStore(historyPath);
        var cache = config.cacheTtlMs() == 0
                ? null
                : new ProviderResponseCache(
                        configPath.toAbsolutePath().resolveSibling(CACHE_DIRECTORY), config.cacheTtlMs());
        client = HttpClient.newBuilder().connectTimeout(timeout).build();
        var fx = config.fxEndpoint()
                .map(endpoint -> new FxRateClient(client, timeout, endpoint))
                .orElse(null);
        var dealCheck = new DealCheckService(new ProviderHttpClient(client, timeout), cache, fx);
        service = new CheckRunService(dealCheck, historyStore, Clock.systemUTC());
    }

    public static Path resolveHistoryPath(Path configPath, @Nullable Path requested) {
        var path = requested == null
                ? configPath.toAbsolutePath().resolveSibling(DEFAULT_HISTORY_PATH)
                : requested.toAbsolutePath();
        return path.normalize();
    }

    public CheckRunService service() {
        return service;
    }

    @Override
    public void close() {
        client.close();
    }
}
