package academy.dealradar.report;

import static academy.dealradar.domain.PriceFormatter.formatPrice;

import academy.dealradar.domain.Offer;
import academy.dealradar.domain.PriceTrend;
import academy.dealradar.service.CheckRunResult;
import academy.dealradar.service.CheckRunResult.Status;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class ReportTables {

    private static final String EMPTY = "-";

    private ReportTables() {}

    static List<Table> from(CheckRunResult result) {
        var tables = new ArrayList<>(productTables(result));
        var alerts = result.alerts().stream()
                .map(alert -> List.of(
                        alert.price().productId(),
                        alert.price().providerId(),
                        alert.type().code(),
                        formatPrice(alert.price().amountMinor(), alert.price().currency()),
                        formatPrice(alert.referenceAmountMinor(), alert.price().currency())))
                .toList();
        tables.add(new Table("Алерты", List.of("Товар", "Провайдер", "Событие", "Цена", "Сравнено с"), alerts));

        if (!result.trends().isEmpty()) {
            tables.add(new Table(
                    "Динамика цен",
                    List.of(
                            "Товар",
                            "Период",
                            "Валюта",
                            "Наблюдений",
                            "Первая",
                            "Последняя",
                            "Минимум",
                            "Максимум",
                            "Изменение"),
                    result.trends().stream().map(ReportTables::trendRow).toList()));
        }
        return tables;
    }

    private static List<Table> productTables(CheckRunResult result) {
        var products = new ArrayList<List<String>>();
        var bestOffers = new ArrayList<List<String>>();
        var offers = new ArrayList<List<String>>();
        var errors = new ArrayList<List<String>>();

        for (var product : result.productResults()) {
            var id = product.productId();
            products.add(List.of(id, Status.forProduct(product).name()));
            product.bestComparedOffer()
                    .ifPresentOrElse(
                            best -> bestOffers.add(List.of(
                                    id,
                                    best.offer().providerId(),
                                    formatPrice(best.offer().price()),
                                    formatPrice(best.amountMinor(), best.currency()))),
                            () -> bestOffers.add(List.of(id, EMPTY, EMPTY, EMPTY)));

            for (var offer : product.offers()) {
                offers.add(offerRow(offer));
            }
            for (var error : product.providerErrors()) {
                errors.add(List.of(
                        id,
                        error.providerId(),
                        Objects.toString(error.httpStatus(), EMPTY),
                        Objects.toString(error.attempts(), EMPTY),
                        error.message()));
            }
            for (var warning : product.fxWarnings()) {
                errors.add(List.of(id, "FX", EMPTY, EMPTY, warning));
            }
        }

        return List.of(
                new Table("Товары", List.of("Товар", "Статус"), products),
                new Table(
                        "Лучшие предложения",
                        List.of("Товар", "Провайдер", "Исходная цена", "Цена сравнения"),
                        bestOffers),
                new Table(
                        "Все предложения",
                        List.of("Товар", "Провайдер", "Название", "Цена", "В наличии", "Доставка, дн.", "Ссылка"),
                        offers),
                new Table(
                        "Ошибки и предупреждения", List.of("Товар", "Источник", "HTTP", "Попыток", "Причина"), errors));
    }

    private static List<String> offerRow(Offer offer) {
        return List.of(
                offer.productId(),
                offer.providerId(),
                offer.title(),
                formatPrice(offer.price()),
                offer.available() ? "Да" : "Нет",
                Integer.toString(offer.deliveryDays()),
                offer.url().toASCIIString());
    }

    private static List<String> trendRow(PriceTrend trend) {
        var currency = trend.currency();
        var row = new ArrayList<>(List.of(
                trend.productId(),
                trend.fromInclusive() + " - " + trend.toInclusive(),
                currency.getCurrencyCode(),
                Integer.toString(trend.observationCount())));
        var prices = trend.summary();
        if (prices == null) {
            row.addAll(List.of(EMPTY, EMPTY, EMPTY, EMPTY, EMPTY));
        } else {
            row.addAll(List.of(
                    formatPrice(prices.firstAmountMinor(), currency),
                    formatPrice(prices.lastAmountMinor(), currency),
                    formatPrice(prices.minimumAmountMinor(), currency),
                    formatPrice(prices.maximumAmountMinor(), currency),
                    trend.changeAmountMinor()
                            .map(amount -> formatPrice(amount, currency))
                            .orElse(EMPTY)));
        }
        return row;
    }

    record Table(String title, List<String> headers, List<List<String>> rows) {}
}
