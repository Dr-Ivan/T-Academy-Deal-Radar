package academy.dealradar.provider;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.config.AppConfig;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProviderRateLimiterTest {

    @Test
    @DisplayName("Между отправками одному провайдеру выдерживается минимальный интервал")
    void waitsOnlyForRemainingInterval() throws InterruptedException {
        var clock = new AtomicLong();
        var limiter = new ProviderRateLimiter(clock::get, clock::addAndGet);
        var provider = new AppConfig.Provider("provider-a", URI.create("https://partner-a.example/offers"), 250);

        var firstDispatch = limiter.dispatch(provider, clock::get);
        clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(90));
        var secondDispatch = limiter.dispatch(provider, clock::get);

        assertThat(firstDispatch).isZero();
        assertThat(secondDispatch).isEqualTo(TimeUnit.MILLISECONDS.toNanos(250));
    }

    @Test
    @DisplayName("Ожидание интервала у одного провайдера не задерживает другого")
    void waitsIndependentlyForEachProvider() throws InterruptedException, ExecutionException, TimeoutException {
        var clock = new AtomicLong();
        var aIsWaiting = new CountDownLatch(1);
        var releaseA = new CountDownLatch(1);
        var limiter = new ProviderRateLimiter(clock::get, nanos -> {
            aIsWaiting.countDown();
            releaseA.await();
            clock.addAndGet(nanos);
        });
        var url = URI.create("https://partners.example/offers");
        var a = new AppConfig.Provider("provider-a", url, 250);
        var b = new AppConfig.Provider("provider-b", url, 250);

        limiter.dispatch(a, clock::get);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                var secondA = executor.submit(() -> limiter.dispatch(a, clock::get));
                assertThat(aIsWaiting.await(3, TimeUnit.SECONDS)).isTrue();

                var firstB = executor.submit(() -> limiter.dispatch(b, clock::get));
                assertThat(firstB.get(3, TimeUnit.SECONDS)).isZero();
                assertThat(secondA.isDone()).isFalse();

                releaseA.countDown();
                assertThat(secondA.get(3, TimeUnit.SECONDS)).isEqualTo(TimeUnit.MILLISECONDS.toNanos(250));
            } finally {
                releaseA.countDown();
            }
        }
    }

    @Test
    @DisplayName("Повторная HTTP-попытка проходит через ограничение частоты")
    void rateLimitsRetryAttempts() throws IOException, InterruptedException {
        var clock = new AtomicLong();
        var requests = new AtomicInteger();
        var limiter = new ProviderRateLimiter(clock::get, clock::addAndGet);
        var host = InetAddress.ofLiteral("127.0.0.1");
        try (var executor = Executors.newVirtualThreadPerTaskExecutor();
                var client = HttpClient.newHttpClient()) {
            var server = HttpServer.create(new InetSocketAddress(host, 0), 0);
            server.setExecutor(executor);
            server.createContext("/offers", exchange -> {
                try (exchange) {
                    if (requests.incrementAndGet() == 1) {
                        exchange.sendResponseHeaders(500, -1);
                        return;
                    }
                    var body = "{}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            server.start();
            try {
                var url = URI.create("http://" + host.getHostAddress() + ":"
                        + server.getAddress().getPort() + "/offers");
                var provider = new AppConfig.Provider("provider-a", url, 250);
                var http = new ProviderHttpClient(client, Duration.ofSeconds(3), limiter);

                var response = http.fetch(provider, "headphones-x", 1);

                assertThat(new String(response, StandardCharsets.UTF_8)).isEqualTo("{}");
                assertThat(requests).hasValue(2);
                assertThat(clock).hasValue(TimeUnit.MILLISECONDS.toNanos(250));
            } finally {
                server.stop(0);
            }
        }
    }
}
