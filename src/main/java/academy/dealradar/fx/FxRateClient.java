package academy.dealradar.fx;

import static java.net.HttpURLConnection.HTTP_OK;

import academy.dealradar.domain.Money;
import academy.dealradar.http.PendingHttpResponse;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.Currency;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class FxRateClient {

    private static final ObjectReader JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build()
            .readerFor(JsonNode.class);

    private final HttpClient client;
    private final Duration timeout;
    private final URI endpoint;

    public FxRateClient(HttpClient client, Duration timeout, URI endpoint) {
        this.client = Objects.requireNonNull(client);
        this.timeout = Objects.requireNonNull(timeout);
        this.endpoint = Objects.requireNonNull(endpoint);
    }

    public Rates fetch() throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(endpoint)
                .header("Accept", "application/json")
                .GET()
                .build();
        var response = PendingHttpResponse.send(client, request).await(timeout);
        if (response.statusCode() != HTTP_OK) {
            throw new IOException("FX API вернул HTTP " + response.statusCode());
        }
        JsonNode json = JSON.readValue(response.body());
        if (json == null || !(json.path("rates") instanceof ObjectNode data)) {
            throw new IOException("FX API должен вернуть объект rates");
        }

        var rates = new HashMap<String, BigDecimal>();
        for (var entry : data.properties()) {
            var value = entry.getValue();
            if (!value.isNumber() || value.decimalValue().signum() <= 0) {
                throw new IOException("Курс " + entry.getKey() + " должен быть положительным числом");
            }
            var rate = value.decimalValue();
            StreamReadConstraints.defaults().validateBigIntegerScale(rate.scale());
            rates.put(entry.getKey(), rate);
        }
        return new Rates(rates);
    }

    public record Rates(Map<String, BigDecimal> values) {

        public Rates {
            values = Map.copyOf(values);
        }

        public Optional<BigInteger> convertToMinor(Money price, Currency target) {
            var rate = values.get(price.currency().getCurrencyCode() + "/" + target.getCurrencyCode());
            if (rate == null) {
                return Optional.empty();
            }
            var amount =
                    BigDecimal.valueOf(price.amountMinor(), price.currency().getDefaultFractionDigits());
            return Optional.of(amount.multiply(rate)
                    .setScale(target.getDefaultFractionDigits(), RoundingMode.HALF_EVEN)
                    .unscaledValue());
        }
    }
}
