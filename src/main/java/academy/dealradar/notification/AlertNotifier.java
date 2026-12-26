package academy.dealradar.notification;

import academy.dealradar.domain.PriceAlert;
import java.io.IOException;
import java.util.List;

/** Доставляет алерты одного запуска. */
@FunctionalInterface
public interface AlertNotifier {

    void send(List<PriceAlert> alerts) throws IOException, InterruptedException;
}
