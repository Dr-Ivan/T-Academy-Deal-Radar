package academy.dealradar.report;

import academy.dealradar.service.CheckRunResult;
import academy.dealradar.service.CheckRunResult.Status;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/** Формирует отчёт из результата одного запуска. */
final class JsonReportRenderer implements ReportRenderer {

    private static final JsonMapper JSON = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Override
    public String render(CheckRunResult result) throws JsonProcessingException {
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(jsonReport(result)) + "\n";
    }

    private static ObjectNode jsonReport(CheckRunResult result) {
        var report = JSON.createObjectNode();
        report.put("generatedAt", result.generatedAt().toString());
        report.put("status", result.status().name());
        var products = report.putArray("products");
        var offers = report.putArray("offers");
        var bestOffers = report.putObject("bestOffer");
        var alerts = report.putArray("alerts");
        var errors = report.putArray("providerErrors");
        var fxWarnings = report.putArray("fxWarnings");

        for (var product : result.productResults()) {
            var id = product.productId();
            products.addObject()
                    .put("id", id)
                    .put("status", Status.forProduct(product).name());
            for (var offer : product.offers()) {
                offers.add(JSON.valueToTree(offer));
            }
            product.bestComparedOffer()
                    .ifPresentOrElse(best -> bestOffers.set(id, JSON.valueToTree(best)), () -> bestOffers.putNull(id));
            for (var error : product.providerErrors()) {
                ObjectNode entry = JSON.valueToTree(error);
                errors.add(entry.put("productId", id));
            }
            for (var warning : product.fxWarnings()) {
                fxWarnings.addObject().put("productId", id).put("message", warning);
            }
        }

        for (var alert : result.alerts()) {
            ObjectNode entry = JSON.valueToTree(alert.price());
            alerts.add(
                    entry.put("type", alert.type().code()).put("referenceAmountMinor", alert.referenceAmountMinor()));
        }

        if (!result.trends().isEmpty()) {
            var trends = report.putArray("trends");
            for (var trend : result.trends()) {
                ObjectNode entry = JSON.valueToTree(trend);
                trends.add(
                        entry.put("changeAmountMinor", trend.changeAmountMinor().orElse(null)));
            }
        }

        return report;
    }
}
