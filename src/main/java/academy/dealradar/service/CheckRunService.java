package academy.dealradar.service;

import academy.dealradar.config.AppConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;

/** Проверяет выбранные товары в порядке переданного списка. */
public final class CheckRunService {

    private final DealCheckService dealCheckService;

    public CheckRunService(DealCheckService dealCheckService) {
        this.dealCheckService = Objects.requireNonNull(dealCheckService);
    }

    public CheckRunResult check(AppConfig config, List<AppConfig.Product> products)
            throws InterruptedException, ExecutionException {
        var results = new ArrayList<ProductCheckResult>(products.size());
        for (var product : products) {
            results.add(dealCheckService.check(config, product.id()));
        }
        return new CheckRunResult(results);
    }
}
