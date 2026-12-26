package academy.dealradar.provider;

import static java.net.HttpURLConnection.HTTP_OK;

import academy.dealradar.config.AppConfig;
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

    private final HttpClient client;
    private final Duration timeout;

    public ProviderHttpClient(HttpClient client, Duration timeout) {
        this.client = Objects.requireNonNull(client);
        this.timeout = Objects.requireNonNull(timeout);
        if (!timeout.isPositive()) {
            throw new IllegalArgumentException("Таймаут запроса должен быть положительным");
        }
    }

    public byte[] fetch(AppConfig.Provider provider, String productId) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(productUri(provider.url(), productId))
                .header("Accept", "application/json")
                .timeout(timeout)
                .GET()
                .build();

        var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != HTTP_OK) {
            throw new HttpStatusException(provider.id(), response.statusCode());
        }
        return response.body();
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

    /** HTTP-ошибка с исходным кодом ответа партнёра. */
    public static final class HttpStatusException extends IOException {

        private final int statusCode;

        private HttpStatusException(String providerId, int statusCode) {
            super(providerId + " вернул HTTP " + statusCode);
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return statusCode;
        }
    }
}
