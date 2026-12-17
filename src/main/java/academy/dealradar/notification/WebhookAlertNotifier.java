package academy.dealradar.notification;

import academy.dealradar.domain.PriceAlert;
import academy.dealradar.http.PendingHttpResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/** Отправляет алерты запуска одним HTTP POST. */
public final class WebhookAlertNotifier implements AlertNotifier {

    private static final int MAX_PORT = 65_535;
    private static final int FIRST_SUCCESS_STATUS = 200;
    private static final int LAST_SUCCESS_STATUS = 299;

    private final URI endpoint;
    private final Duration timeout;

    public WebhookAlertNotifier(URI endpoint, Duration timeout) {
        this.endpoint = Objects.requireNonNull(endpoint);
        this.timeout = Objects.requireNonNull(timeout);

        var scheme = endpoint.getScheme();
        var port = endpoint.getPort();
        var http = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        if (!http || endpoint.getHost() == null || endpoint.getRawFragment() != null || port == 0 || port > MAX_PORT) {
            throw new IllegalArgumentException(
                    "Для --notify-webhook укажите абсолютный HTTP(S) URL без фрагмента с корректным портом.");
        }
    }

    @Override
    public void send(List<PriceAlert> alerts) throws IOException, InterruptedException {
        if (alerts.isEmpty()) {
            return;
        }

        var request = HttpRequest.newBuilder(endpoint)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(AlertJson.batch(alerts)))
                .build();
        try (var client = HttpClient.newBuilder().connectTimeout(timeout).build()) {
            var response = PendingHttpResponse.send(client, request, HttpResponse.BodyHandlers.discarding())
                    .await(timeout);
            var statusCode = response.statusCode();
            if (statusCode < FIRST_SUCCESS_STATUS || statusCode > LAST_SUCCESS_STATUS) {
                throw new IOException("Webhook вернул HTTP " + statusCode);
            }
        }
    }
}
