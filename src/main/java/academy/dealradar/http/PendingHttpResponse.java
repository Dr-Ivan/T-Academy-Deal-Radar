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

public record PendingHttpResponse(CompletableFuture<HttpResponse<byte[]>> future, long startedAtNanos) {

    public static PendingHttpResponse send(HttpClient client, HttpRequest request) {
        var startedAt = System.nanoTime();
        var future = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        return new PendingHttpResponse(future, startedAt);
    }

    public HttpResponse<byte[]> await(Duration timeout) throws IOException, InterruptedException {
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
