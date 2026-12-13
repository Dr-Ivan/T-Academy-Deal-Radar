package academy.dealradar.mock;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public final class MockFxServer {

    private static final int DEFAULT_PORT = 8086;
    private static final int HTTP_OK = 200;
    private static final int HTTP_METHOD_NOT_ALLOWED = 405;
    private static final String RATES = """
            {
              "rates": {
                "USD/RUB": 80,
                "RUB/USD": 0.0125,
                "EUR/RUB": 100,
                "RUB/EUR": 0.01,
                "USD/EUR": 0.8,
                "EUR/USD": 1.25
              }
            }
            """;

    private MockFxServer() {}

    public static void main(String[] args) throws IOException {
        var port = args.length == 0 ? DEFAULT_PORT : Integer.parseInt(args[0]);
        var server = start(port);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(0)));
        System.out.printf(
                "Mock FX API слушает http://127.0.0.1:%d/rates%n",
                server.getAddress().getPort());
    }

    public static HttpServer start(int port) throws IOException {
        var host = InetAddress.ofLiteral("127.0.0.1");
        var server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.createContext("/rates", MockFxServer::sendRates);
        server.start();
        return server;
    }

    private static void sendRates(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "GET");
                exchange.sendResponseHeaders(HTTP_METHOD_NOT_ALLOWED, -1);
                return;
            }

            var bytes = RATES.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(HTTP_OK, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
