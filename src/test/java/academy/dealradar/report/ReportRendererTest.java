package academy.dealradar.report;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.domain.Money;
import academy.dealradar.domain.Offer;
import academy.dealradar.domain.OfferSelector.ComparedOffer;
import academy.dealradar.service.CheckRunResult;
import academy.dealradar.service.ProductCheckResult;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReportRendererTest {

    @Test
    @DisplayName("Markdown и HTML сохраняют данные предложения и экранируют название")
    void rendersTextReports() throws IOException {
        var rub = Currency.getInstance("RUB");
        var offer = new Offer(
                "headphones-x",
                "provider-a",
                "Наушники | A < B & C",
                new Money(700_000, rub),
                URI.create("https://partner-a.example/headphones-x"),
                true,
                2);
        var product = new ProductCheckResult(
                offer.productId(),
                List.of(offer),
                Optional.of(new ComparedOffer(offer, BigInteger.valueOf(700_000), rub)),
                List.of(offer.providerId()),
                List.of(),
                List.of());
        var result = new CheckRunResult(Instant.parse("2026-03-08T10:00:00Z"), List.of(product), List.of(), List.of());

        var markdown =
                OutputFormat.fromPath(Path.of("deals.md")).createRenderer().render(result);
        var html = OutputFormat.fromPath(Path.of("deals.HTML")).createRenderer().render(result);

        assertThat(markdown)
                .contains(
                        "# Отчёт Deal Radar", "## Все предложения", "Наушники &#124; A &lt; B &amp; C", "7000.00 RUB");
        assertThat(html)
                .contains("<!doctype html>", "<table>", "Наушники | A &lt; B &amp; C", "7000.00 RUB", "</html>");
    }
}
