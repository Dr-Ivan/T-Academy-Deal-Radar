package academy.dealradar.report;

import academy.dealradar.service.CheckRunResult;
import java.io.IOException;

/** Формирование текста отчёта. */
@FunctionalInterface
public interface ReportRenderer {

    String render(CheckRunResult result) throws IOException;
}
