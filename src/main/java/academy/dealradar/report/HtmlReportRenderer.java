package academy.dealradar.report;

import academy.dealradar.report.ReportTables.Table;
import academy.dealradar.service.CheckRunResult;
import java.util.List;

final class HtmlReportRenderer implements ReportRenderer {

    private static final String HTML_HEADER = """
            <!doctype html>
            <html lang="ru">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>Отчёт Deal Radar</title>
              <style>
                body { margin: 0 auto; padding: 20px; max-width: 76rem; font: 16px/1.5 system-ui, sans-serif; color: #182534; }
                .table { overflow-x: auto; }
                table { width: 100%; border-collapse: collapse; }
                th, td { padding: .5rem; border: 1px solid #ccd6e2; text-align: left; vertical-align: top; }
                th { background: #eaf0f7; }
              </style>
            </head>
            <body><main>
            <h1>Отчёт Deal Radar</h1>
            """;

    @Override
    public String render(CheckRunResult result) {
        var out = new StringBuilder(HTML_HEADER)
                .append("<p>Время запуска <time>")
                .append(result.generatedAt())
                .append("</time></p>\n")
                .append("<p>Статус <strong>")
                .append(result.status())
                .append("</strong></p>\n");
        for (var table : ReportTables.from(result)) {
            appendTable(out, table);
        }
        return out.append("</main></body></html>\n").toString();
    }

    private static void appendTable(StringBuilder out, Table table) {
        out.append("<h2>").append(HtmlEscaping.escape(table.title())).append("</h2>\n");
        if (table.rows().isEmpty()) {
            out.append("<p>Нет записей.</p>\n");
            return;
        }

        out.append("<div class=\"table\"><table><thead>\n");
        appendRow(out, table.headers(), "th");
        out.append("</thead><tbody>\n");
        for (var row : table.rows()) {
            appendRow(out, row, "td");
        }
        out.append("</tbody></table></div>\n");
    }

    private static void appendRow(StringBuilder out, List<String> cells, String tag) {
        out.append("<tr>");
        for (var cell : cells) {
            out.append('<')
                    .append(tag)
                    .append('>')
                    .append(HtmlEscaping.escape(cell))
                    .append("</")
                    .append(tag)
                    .append('>');
        }
        out.append("</tr>\n");
    }
}
