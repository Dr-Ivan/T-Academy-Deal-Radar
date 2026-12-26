package academy.dealradar.provider;

import static java.net.HttpURLConnection.HTTP_INTERNAL_ERROR;
import static java.net.HttpURLConnection.HTTP_OK;

import academy.dealradar.config.AppConfig;
import academy.dealradar.http.PendingHttpResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

/** Запрашивает JSON с предложениями по одному товару. */
public final class ProviderHttpClient {

    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int LAST_SERVER_ERROR = 599;
    private static final Duration RETRY_DELAY = Duration.ofMillis(100);

    private final HttpClient client;
    private final Duration timeout;

    private final ProviderRateLimiter rateLimiter;

    public ProviderHttpClient(HttpClient client, Duration timeout) {
        this(client, timeout, new ProviderRateLimiter());
    }

    ProviderHttpClient(HttpClient client, Duration timeout, ProviderRateLimiter rateLimiter) {
        this.client = Objects.requireNonNull(client);
        this.timeout = Objects.requireNonNull(timeout);
        this.rateLimiter = Objects.requireNonNull(rateLimiter);
        if (!timeout.isPositive()) {
            throw new IllegalArgumentException("Таймаут запроса должен быть положительным");
        }
    }

    public byte[] fetch(AppConfig.Provider provider, String productId) throws IOException, InterruptedException {
        return fetch(provider, productId, 0);
    }

    public byte[] fetch(AppConfig.Provider provider, String productId, int retryCount)
            throws IOException, InterruptedException {
        if (retryCount < 0) {
            throw new IllegalArgumentException("Число повторов должно быть неотрицательным");
        }

        var request = HttpRequest.newBuilder(productUri(provider.url(), productId))
                .header("Accept", "application/json")
                .GET()
                .build();

        for (long attempt = 1; ; attempt++) {
            var response = sendWithDeadline(provider, request);
            var statusCode = response.statusCode();
            if (statusCode == HTTP_OK) {
                return response.body();
            }
            if (attempt > retryCount || !isRetryable(statusCode)) {
                throw new HttpStatusException(provider.id(), statusCode, attempt);
            }
            Thread.sleep(RETRY_DELAY);
        }
    }

    private static boolean isRetryable(int statusCode) {
        return statusCode == HTTP_TOO_MANY_REQUESTS
                || (statusCode >= HTTP_INTERNAL_ERROR && statusCode <= LAST_SERVER_ERROR);
    }

    private static URI productUri(URI endpoint, String productId) {
        var base = endpoint.toASCIIString();
        var query = endpoint.getRawQuery();
        if (query == null) {
            base += "?";
        } else if (!query.isEmpty()) {
            base += "&";
        }

        var encodedProduct =
                URLEncoder.encode(productId, StandardCharsets.UTF_8).replace("+", "%20");
        return URI.create(base + "product=" + encodedProduct);
    }

    private HttpResponse<byte[]> sendWithDeadline(AppConfig.Provider provider, HttpRequest request)
            throws IOException, InterruptedException {
        var pending = rateLimiter.dispatch(provider, () -> PendingHttpResponse.send(client, request));
        return pending.await(timeout);
    }

    /** HTTP-ошибка с исходным кодом ответа партнёра. */
    public static final class HttpStatusException extends IOException {

        private final int statusCode;
        private final long attempts;

        private HttpStatusException(String providerId, int statusCode, long attempts) {
            super(providerId + " вернул HTTP " + statusCode);
            this.statusCode = statusCode;
            this.attempts = attempts;
        }

        public int statusCode() {
            return statusCode;
        }

        public long attempts() {
            return attempts;
        }
    }
}
