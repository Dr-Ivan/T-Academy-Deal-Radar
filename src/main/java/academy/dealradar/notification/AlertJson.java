package academy.dealradar.notification;

import academy.dealradar.domain.PriceAlert;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.util.List;

final class AlertJson {

    private static final JsonMapper JSON = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    private AlertJson() {}

    static String lines(List<PriceAlert> alerts) throws JsonProcessingException {
        var out = new StringBuilder();
        for (var alert : alerts) {
            out.append(JSON.writeValueAsString(entry(alert))).append('\n');
        }
        return out.toString();
    }

    static byte[] batch(List<PriceAlert> alerts) throws JsonProcessingException {
        var payload = JSON.createObjectNode();
        var items = payload.putArray("alerts");
        for (var alert : alerts) {
            items.add(entry(alert));
        }
        return JSON.writeValueAsBytes(payload);
    }

    private static ObjectNode entry(PriceAlert alert) {
        ObjectNode node = JSON.valueToTree(alert.price());
        return node.put("type", alert.type().code()).put("referenceAmountMinor", alert.referenceAmountMinor());
    }
}
