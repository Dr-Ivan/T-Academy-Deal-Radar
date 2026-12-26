package academy.dealradar.report;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

public enum OutputFormat {
    JSON(".json") {
        @Override
        public ReportRenderer createRenderer() {
            return new JsonReportRenderer();
        }
    },
    MARKDOWN(".md") {
        @Override
        public ReportRenderer createRenderer() {
            return new MarkdownReportRenderer();
        }
    },
    HTML(".html") {
        @Override
        public ReportRenderer createRenderer() {
            return new HtmlReportRenderer();
        }
    };

    private final String extension;

    OutputFormat(String extension) {
        this.extension = extension;
    }

    public abstract ReportRenderer createRenderer();

    static OutputFormat fromPath(Path path) {
        var fileName = path.getFileName();
        var name = fileName == null ? "" : fileName.toString().toLowerCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(format -> name.endsWith(format.extension))
                .findFirst()
                .orElseThrow(() ->
                        new IllegalArgumentException("Для отчёта укажите файл с расширением .json, .md или .html."));
    }
}
