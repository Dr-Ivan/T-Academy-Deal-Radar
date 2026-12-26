package academy.dealradar.http;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public record PendingHttpResponse<T>(CompletableFuture<HttpResponse<T>> future, long startedAtNanos) {

    private static final long MAX_BUFFERED_BODY_BYTES = 1_048_576L;

    public static PendingHttpResponse<byte[]> send(HttpClient client, HttpRequest request) {
        var bodyHandler =
                HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), MAX_BUFFERED_BODY_BYTES);
        return send(client, request, bodyHandler);
    }

    public static <T> PendingHttpResponse<T> send(
            HttpClient client, HttpRequest request, HttpResponse.BodyHandler<T> bodyHandler) {
        var startedAt = System.nanoTime();
        return new PendingHttpResponse<>(client.sendAsync(request, bodyHandler), startedAt);
    }

    public HttpResponse<T> await(Duration timeout) throws IOException, InterruptedException {
        try {
            var remainingNanos = TimeUnit.NANOSECONDS.convert(timeout) - (System.nanoTime() - startedAtNanos);
            if (remainingNanos <= 0) {
                throw new TimeoutException();
            }
            return future.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException failure) {
            future.cancel(true);
            var timeoutFailure = new HttpTimeoutException("Истёк таймаут HTTP-запроса");
            timeoutFailure.initCause(failure);
            throw timeoutFailure;
        } catch (InterruptedException failure) {
            future.cancel(true);
            throw failure;
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof IOException ioFailure) {
                throw ioFailure;
            }
            throw new IllegalStateException("Ошибка выполнения HTTP-запроса", failure.getCause());
        }
    }
}
