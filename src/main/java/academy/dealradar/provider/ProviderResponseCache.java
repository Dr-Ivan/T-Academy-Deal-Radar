package academy.dealradar.provider;

import academy.dealradar.config.AppConfig;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ProviderResponseCache {

    private static final Logger LOG = LoggerFactory.getLogger(ProviderResponseCache.class);
    private static final int SHA_256_BYTES = 32;

    private final Path directory;
    private final Duration ttl;
    private final Clock clock;

    public ProviderResponseCache(Path directory, long ttlMs) {
        this(directory, ttlMs, Clock.systemUTC());
    }

    ProviderResponseCache(Path directory, long ttlMs, Clock clock) {
        if (ttlMs <= 0) {
            throw new IllegalArgumentException("TTL кэша должен быть положительным");
        }
        this.directory = Objects.requireNonNull(directory);
        this.ttl = Duration.ofMillis(ttlMs);
        this.clock = Objects.requireNonNull(clock);
    }

    public Optional<byte[]> read(AppConfig.Provider provider, String productId) {
        var entry = entryPath(provider, productId);
        try (var input = new DataInputStream(Files.newInputStream(entry))) {
            var storedAtMillis = input.readLong();
            var age = Duration.between(Instant.ofEpochMilli(storedAtMillis), clock.instant());
            if (age.isNegative() || age.compareTo(ttl) >= 0) {
                return Optional.empty();
            }

            var expectedChecksum = input.readNBytes(SHA_256_BYTES);
            var body = input.readAllBytes();
            if (MessageDigest.isEqual(expectedChecksum, checksum(storedAtMillis, body))) {
                return Optional.of(body);
            }
            return Optional.empty();
        } catch (NoSuchFileException missing) {
            return Optional.empty();
        } catch (IOException failure) {
            LOG.debug("Не удалось прочитать кэш {} для {}", provider.id(), productId, failure);
            return Optional.empty();
        }
    }

    public void write(AppConfig.Provider provider, String productId, byte[] body) {
        var entry = entryPath(provider, productId);
        try {
            Files.createDirectories(directory);
            var temporary = Files.createTempFile(directory, "response-", ".tmp");
            try {
                var storedAtMillis = clock.millis();
                try (var output = new DataOutputStream(Files.newOutputStream(temporary))) {
                    output.writeLong(storedAtMillis);
                    output.write(checksum(storedAtMillis, body));
                    output.write(body);
                }
                Files.move(temporary, entry, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException failure) {
            LOG.debug("Не удалось записать кэш {} для {}", provider.id(), productId, failure);
        }
    }

    private Path entryPath(AppConfig.Provider provider, String productId) {
        var key = "v1:" + keyPart(provider.id()) + keyPart(provider.url().toASCIIString()) + keyPart(productId);
        var digest = sha256().digest(key.getBytes(StandardCharsets.UTF_8));
        return directory.resolve(HexFormat.of().formatHex(digest) + ".cache");
    }

    private static String keyPart(String value) {
        return value.length() + ":" + value;
    }

    private static byte[] checksum(long storedAtMillis, byte[] body) {
        var digest = sha256();
        digest.update(ByteBuffer.allocate(Long.BYTES).putLong(storedAtMillis).array());
        return digest.digest(body);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Нет алгоритма SHA-256", failure);
        }
    }
}
