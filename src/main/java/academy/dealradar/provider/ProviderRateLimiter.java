package academy.dealradar.provider;

import academy.dealradar.config.AppConfig;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

final class ProviderRateLimiter {

    private final Map<String, ProviderState> states = new ConcurrentHashMap<>();
    private final LongSupplier nanoTime;
    private final Sleeper sleeper;

    ProviderRateLimiter() {
        this(System::nanoTime, TimeUnit.NANOSECONDS::sleep);
    }

    ProviderRateLimiter(LongSupplier nanoTime, Sleeper sleeper) {
        this.nanoTime = Objects.requireNonNull(nanoTime);
        this.sleeper = Objects.requireNonNull(sleeper);
    }

    <T> T dispatch(AppConfig.Provider provider, Supplier<T> request) throws InterruptedException {
        var intervalNanos = TimeUnit.MILLISECONDS.toNanos(provider.minRequestIntervalMs());
        if (intervalNanos == 0) {
            return request.get();
        }

        var state = states.computeIfAbsent(provider.id(), ignored -> new ProviderState());
        state.lock.lockInterruptibly();
        try {
            awaitInterval(state, intervalNanos);
            var pending = request.get();
            state.lastDispatchNanos = nanoTime.getAsLong();
            state.dispatched = true;
            return pending;
        } finally {
            state.lock.unlock();
        }
    }

    private void awaitInterval(ProviderState state, long intervalNanos) throws InterruptedException {
        if (!state.dispatched) {
            return;
        }

        while (true) {
            var elapsedNanos = nanoTime.getAsLong() - state.lastDispatchNanos;
            var remainingNanos = intervalNanos - elapsedNanos;
            if (remainingNanos <= 0) {
                return;
            }
            sleeper.sleep(remainingNanos);
        }
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(long nanos) throws InterruptedException;
    }

    private static final class ProviderState {
        private final ReentrantLock lock = new ReentrantLock();
        private boolean dispatched;
        private long lastDispatchNanos;
    }
}
