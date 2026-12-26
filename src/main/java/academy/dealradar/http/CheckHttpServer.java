package academy.dealradar.http;

import static java.net.HttpURLConnection.HTTP_BAD_METHOD;
import static java.net.HttpURLConnection.HTTP_BAD_REQUEST;
import static java.net.HttpURLConnection.HTTP_GATEWAY_TIMEOUT;
import static java.net.HttpURLConnection.HTTP_INTERNAL_ERROR;
import static java.net.HttpURLConnection.HTTP_NOT_FOUND;
import static java.net.HttpURLConnection.HTTP_OK;
import static java.net.HttpURLConnection.HTTP_UNAVAILABLE;

import academy.dealradar.config.AppConfig;
import academy.dealradar.report.OutputFormat;
import academy.dealradar.report.ReportRenderer;
import academy.dealradar.service.CheckRunResult.Status;
import academy.dealradar.service.CheckRunService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Принимает локальные запросы на проверку и возвращает JSON-отчёт. */
public final class CheckHttpServer implements AutoCloseable {

    private static final Duration DEFAULT_CHECK_TIMEOUT = Duration.ofSeconds(10);
    private static final Logger LOG = LoggerFactory.getLogger(CheckHttpServer.class);
    private static final String CHECK_PATH = "/check";
    private static final String INVALID_SELECTION = "Передайте непустое поле product или поле all со значением true.";
    private static final int MAX_REQUEST_BYTES = 65_536;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final AppConfig config;
    private final CheckRunService service;
    private final HttpServer server;
    private final ExecutorService executor;
    private final Duration checkTimeout;
    private final ReportRenderer renderer = OutputFormat.JSON.createRenderer();
    private final Semaphore runningCheck = new Semaphore(1);

    private CheckHttpServer(
            AppConfig config,
            CheckRunService service,
            HttpServer server,
            ExecutorService executor,
            Duration checkTimeout) {
        this.config = config;
        this.service = service;
        this.server = server;
        this.executor = executor;
        this.checkTimeout = checkTimeout;
    }

    public static CheckHttpServer start(int port, AppConfig config, CheckRunService service) throws IOException {
        return start(port, config, service, DEFAULT_CHECK_TIMEOUT);
    }

    static CheckHttpServer start(int port, AppConfig config, CheckRunService service, Duration checkTimeout)
            throws IOException {
        if (!checkTimeout.isPositive()) {
            throw new IllegalArgumentException("Общий таймаут проверки должен быть положительным.");
        }

        var address = new InetSocketAddress(InetAddress.ofLiteral("127.0.0.1"), port);
        var server = HttpServer.create(address, 0);
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        var running = new CheckHttpServer(config, service, server, executor, checkTimeout);
        var started = false;
        try {
            server.setExecutor(executor);
            server.createContext("/", running::handle);
            server.start();
            started = true;
            return running;
        } finally {
            if (!started) {
                running.close();
            }
        }
    }

    public int port() {
        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
        executor.close();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!CHECK_PATH.equals(exchange.getRequestURI().getPath())) {
                writeResponse(exchange, error(HTTP_NOT_FOUND, "Доступен адрес /check."));
                return;
            }
            if (!"POST".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "POST");
                writeResponse(exchange, error(HTTP_BAD_METHOD, "Для /check используйте POST."));
                return;
            }

            List<AppConfig.Product> products;
            try {
                products = selectedProducts(exchange);
            } catch (IllegalArgumentException failure) {
                writeResponse(
                        exchange, error(HTTP_BAD_REQUEST, Objects.toString(failure.getMessage(), INVALID_SELECTION)));
                return;
            }
            writeResponse(exchange, check(products));
        }
    }

    private List<AppConfig.Product> selectedProducts(HttpExchange exchange) throws IOException {
        var body = exchange.getRequestBody().readNBytes(MAX_REQUEST_BYTES + 1);
        if (body.length > MAX_REQUEST_BYTES) {
            throw new IllegalArgumentException("Тело запроса должно занимать не более 64 КиБ.");
        }
        JsonNode json;
        try {
            json = JSON.readTree(body);
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Тело запроса должно быть JSON-объектом.", failure);
        }
        if (json == null || !json.isObject() || json.size() != 1) {
            throw new IllegalArgumentException(INVALID_SELECTION);
        }
        if (json.path("all").booleanValue()) {
            return config.products();
        }
        var product = json.path("product");
        if (!product.isTextual() || product.asText().isBlank()) {
            throw new IllegalArgumentException(INVALID_SELECTION);
        }
        var id = product.asText();
        return config.products().stream()
                .filter(candidate -> candidate.id().equals(id))
                .findFirst()
                .map(List::of)
                .orElseThrow(() -> new IllegalArgumentException("Неизвестный товар " + id + "."));
    }

    private Response check(List<AppConfig.Product> products) throws IOException {
        Future<Response> task;
        try {
            task = executor.submit(() -> executeCheck(products));
        } catch (RejectedExecutionException failure) {
            return error(HTTP_UNAVAILABLE, "Сервис останавливается.");
        }

        try {
            return task.get(TimeUnit.NANOSECONDS.convert(checkTimeout), TimeUnit.NANOSECONDS);
        } catch (TimeoutException failure) {
            task.cancel(true);
            return error(HTTP_GATEWAY_TIMEOUT, "Превышено время проверки.");
        } catch (InterruptedException failure) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            return error(HTTP_UNAVAILABLE, "Проверка прервана.");
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof InterruptedException) {
                return error(HTTP_UNAVAILABLE, "Проверка прервана.");
            }
            LOG.warn("Ошибка выполнения HTTP-проверки", failure.getCause());
            return error(HTTP_INTERNAL_ERROR, "Не удалось выполнить проверку.");
        }
    }

    private Response executeCheck(List<AppConfig.Product> products)
            throws IOException, InterruptedException, ExecutionException {
        if (!runningCheck.tryAcquire()) {
            return error(HTTP_UNAVAILABLE, "Проверка уже выполняется.");
        }
        try {
            var result = service.check(config, products, 0);
            var statusCode = result.status() == Status.FAILED ? HTTP_UNAVAILABLE : HTTP_OK;
            return new Response(statusCode, renderer.render(result));
        } finally {
            runningCheck.release();
        }
    }

    private static Response error(int status, String message) throws JsonProcessingException {
        return new Response(status, JSON.writeValueAsString(Map.of("error", message)));
    }

    private static void writeResponse(HttpExchange exchange, Response response) throws IOException {
        var body = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(response.status(), body.length);
        exchange.getResponseBody().write(body);
    }

    private record Response(int status, String body) {}
}
