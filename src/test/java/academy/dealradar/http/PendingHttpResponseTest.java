package academy.dealradar.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PendingHttpResponseTest {

    private static final int BODY_LIMIT_BYTES = 1_048_576;

    @Test
    @DisplayName("Принимает тело на границе лимита и отклоняет превышение без Content-Length")
    void limitsChunkedBodies() throws IOException, InterruptedException {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.ofLiteral("127.0.0.1"), 0), 0);
        server.createContext("/limit", exchange -> respond(exchange, BODY_LIMIT_BYTES));
        server.createContext("/over-limit", exchange -> respond(exchange, BODY_LIMIT_BYTES + 1));
        server.start();

        var baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        var timeout = Duration.ofSeconds(5);
        try (var client = HttpClient.newHttpClient()) {
            var response = PendingHttpResponse.send(client, request(baseUrl + "/limit"))
                    .await(timeout);
            assertThat(response.headers().firstValue("Content-Length")).isEmpty();
            assertThat(response.body()).hasSize(BODY_LIMIT_BYTES);

            assertThatThrownBy(() -> PendingHttpResponse.send(client, request(baseUrl + "/over-limit"))
                            .await(timeout))
                    .isInstanceOf(IOException.class)
                    .isNotInstanceOf(HttpTimeoutException.class);
        } finally {
            server.stop(0);
        }
    }

    private static HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).GET().build();
    }

    private static void respond(HttpExchange exchange, int length) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(new byte[length]);
        }
    }
}
