package academy.dealradar.report;

import academy.dealradar.report.ReportTables.Table;
import academy.dealradar.service.CheckRunResult;
import java.util.Collections;
import java.util.List;

final class MarkdownReportRenderer implements ReportRenderer {

    @Override
    public String render(CheckRunResult result) {
        var out = new StringBuilder("# Отчёт Deal Radar\n\n")
                .append("Время запуска ")
                .append(result.generatedAt())
                .append("\n\n")
                .append("Статус **")
                .append(result.status())
                .append("**\n\n");
        for (var table : ReportTables.from(result)) {
            appendTable(out, table);
        }
        return out.toString();
    }

    private static void appendTable(StringBuilder out, Table table) {
        out.append("## ").append(table.title()).append("\n\n");
        if (table.rows().isEmpty()) {
            out.append("Нет записей.\n\n");
            return;
        }

        appendRow(out, table.headers());
        appendRow(out, Collections.nCopies(table.headers().size(), "---"));
        for (var row : table.rows()) {
            appendRow(out, row);
        }
        out.append('\n');
    }

    private static void appendRow(StringBuilder out, List<String> cells) {
        out.append('|');
        for (var cell : cells) {
            out.append(' ').append(escapeMarkdown(cell)).append(" |");
        }
        out.append('\n');
    }

    private static String escapeMarkdown(String text) {
        return HtmlEscaping.escape(text)
                .replace("\\", "&#92;")
                .replace("|", "&#124;")
                .replace("`", "&#96;")
                .replace("*", "&#42;")
                .replace("_", "&#95;")
                .replace("[", "&#91;")
                .replace("]", "&#93;")
                .replace("~", "&#126;")
                .replace('\r', ' ')
                .replace('\n', ' ');
    }
}
