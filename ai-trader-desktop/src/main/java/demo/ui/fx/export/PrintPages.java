package demo.ui.fx.export;

import com.aresstack.aitrader.application.export.CsvTable;
import demo.ui.fx.chart.CandleChart;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Lay out tables, articles and charts on paper pages. Pages use only shapes and text with
 * explicit fonts and colours, black on white, so the output is the same in every theme and needs
 * no stylesheet. Every row and every word lands on exactly one page; nothing is clipped.
 */
public final class PrintPages {
    static final Font TITLE = Font.font("System", FontWeight.BOLD, 13);
    static final Font META = Font.font("System", 8);
    static final Font CELL = Font.font("System", 8.5);
    static final Font CELL_BOLD = Font.font("System", FontWeight.BOLD, 8.5);
    static final Font BODY = Font.font("Serif", 10.5);
    static final Color INK = Color.BLACK;
    static final Color MUTED = Color.web("#555555");
    static final Color RULE = Color.web("#b0b0b0");
    private static final double PAD = 3;
    private static final double FOOTER = 14;
    private static final double MAX_COLUMN = 220;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private PrintPages() {
    }

    /** A table with the header row repeated on each page; columns share the width and cells wrap. */
    public static List<Pane> table(String title, CsvTable data, PrintArea area) {
        int columns = Math.max(1, data.headers().size());
        double[] widths = columnWidths(data, area.width());
        List<String> header = header(data, columns);
        String summary = data.rows().size() == 1 ? "1 Zeile" : data.rows().size() + " Zeilen";
        double bottom = area.height() - FOOTER;
        List<Pane> pages = new ArrayList<>();
        Pane page = null;
        double y = 0;
        int rowsOnPage = 0;
        for (int row = 0; row < data.rows().size(); row++) {
            List<String> values = new ArrayList<>(columns);
            for (int column = 0; column < columns; column++) values.add(data.value(row, column));
            double height = rowHeight(values, widths, false);
            if (page == null || (y + height > bottom && rowsOnPage > 0)) {
                page = page(area);
                pages.add(page);
                y = addRow(page, header, widths, heading(page, title, summary, area), true);
                rowsOnPage = 0;
            }
            // A row taller than a whole page continues on the next page instead of running past the footer.
            while (y + height > bottom) {
                List<List<String>> split = splitRow(values, widths, bottom - y);
                y = addRow(page, split.get(0), widths, y, false);
                values = split.get(1);
                height = rowHeight(values, widths, false);
                page = page(area);
                pages.add(page);
                y = addRow(page, header, widths, heading(page, title, summary, area), true);
            }
            y = addRow(page, values, widths, y, false);
            rowsOnPage++;
        }
        if (page == null) {
            page = page(area);
            pages.add(page);
            y = addRow(page, header, widths, heading(page, title, summary, area), true);
            Text empty = text("Keine Einträge.", CELL, MUTED, area.width());
            empty.setY(y + PAD);
            page.getChildren().add(empty);
        }
        return number(pages, area);
    }

    /** A headline, a metadata line and wrapped paragraphs split between pages by line. */
    public static List<Pane> article(String title, String metadata, String body, PrintArea area) {
        List<Pane> pages = new ArrayList<>();
        Pane page = page(area);
        pages.add(page);
        double y = heading(page, title, metadata, area);
        double bottom = area.height() - FOOTER;
        String content = body == null ? "" : body.replace("\r\n", "\n").replace('\r', '\n');
        for (String paragraph : content.split("\n", -1)) {
            String rest = paragraph.strip();
            if (rest.isEmpty()) {
                y += BODY.getSize() * 0.6;
                continue;
            }
            while (!rest.isEmpty()) {
                Text text = text(rest, BODY, INK, area.width());
                double height = height(text);
                if (y + height <= bottom) {
                    text.setY(y);
                    page.getChildren().add(text);
                    y += height + BODY.getSize() * 0.5;
                    break;
                }
                String[] split = fit(rest, BODY, area.width(), bottom - y, y == 0);
                if (!split[0].isEmpty()) {
                    Text part = text(split[0], BODY, INK, area.width());
                    part.setY(y);
                    page.getChildren().add(part);
                }
                rest = split[1];
                page = page(area);
                pages.add(page);
                y = 0;
            }
        }
        return number(pages, area);
    }

    /** The chart as currently shown, light palette, filling the page width. */
    public static List<Pane> chart(String title, String metadata, CandleChart chart, PrintArea area) {
        Pane page = page(area);
        double y = heading(page, title, metadata, area);
        double available = area.height() - FOOTER - y;
        double height = Math.max(150, Math.min(available, area.width() * 0.7));
        chart.setDark(false);
        chart.renderAt(area.width(), height);
        chart.setManaged(false);
        chart.relocate(0, y);
        Rectangle border = new Rectangle(0, y, area.width(), height);
        border.setFill(null);
        border.setStroke(RULE);
        page.getChildren().addAll(chart, border);
        return number(List.of(page), area);
    }

    // ── Layout helpers ────────────────────────────────────────

    static Pane page(PrintArea area) {
        Pane page = new Pane();
        page.setMinSize(area.width(), area.height());
        page.setPrefSize(area.width(), area.height());
        page.setMaxSize(area.width(), area.height());
        page.resize(area.width(), area.height());
        Rectangle paper = new Rectangle(area.width(), area.height(), Color.WHITE);
        page.getChildren().add(paper);
        return page;
    }

    private static double heading(Pane page, String title, String metadata, PrintArea area) {
        Text heading = text(title == null ? "" : title, TITLE, INK, area.width());
        heading.setY(0);
        String stamp = "Stand: " + STAMP.format(ZonedDateTime.now());
        Text meta = text(metadata == null || metadata.isBlank() ? stamp : metadata + "  ·  " + stamp, META, MUTED, area.width());
        meta.setY(height(heading) + 2);
        double y = meta.getY() + height(meta) + 4;
        Line rule = new Line(0, y, area.width(), y);
        rule.setStroke(INK);
        page.getChildren().addAll(heading, meta, rule);
        return y + 4;
    }

    private static List<Pane> number(List<Pane> pages, PrintArea area) {
        for (int i = 0; i < pages.size(); i++) {
            Text footer = text("Seite " + (i + 1) + " von " + pages.size(), META, MUTED, area.width());
            footer.setTextAlignment(javafx.scene.text.TextAlignment.RIGHT);
            footer.setY(area.height() - height(footer));
            pages.get(i).getChildren().add(footer);
        }
        return pages;
    }

    private static List<String> header(CsvTable data, int columns) {
        List<String> values = new ArrayList<>(data.headers());
        while (values.size() < columns) values.add("");
        return values;
    }

    private static double addRow(Pane page, List<String> values, double[] widths, double y, boolean header) {
        double height = rowHeight(values, widths, header);
        double x = 0;
        for (int column = 0; column < widths.length; column++) {
            String value = column < values.size() && values.get(column) != null ? values.get(column) : "";
            Text cell = text(value, header ? CELL_BOLD : CELL, INK, widths[column] - 2 * PAD);
            cell.setX(x + PAD);
            cell.setY(y + PAD);
            page.getChildren().add(cell);
            x += widths[column];
        }
        Line rule = new Line(0, y + height, x, y + height);
        rule.setStroke(header ? INK : RULE);
        rule.setStrokeWidth(header ? 0.8 : 0.4);
        page.getChildren().add(rule);
        return y + height;
    }

    private static double rowHeight(List<String> values, double[] widths, boolean header) {
        double height = 0;
        for (int column = 0; column < widths.length; column++) {
            String value = column < values.size() && values.get(column) != null ? values.get(column) : "";
            height = Math.max(height, height(text(value.isEmpty() ? " " : value, header ? CELL_BOLD : CELL, INK,
                    widths[column] - 2 * PAD)));
        }
        return height + 2 * PAD;
    }

    /** The part of each cell that fits into {@code height}, and the rest of each cell. */
    private static List<List<String>> splitRow(List<String> values, double[] widths, double height) {
        List<String> head = new ArrayList<>();
        List<String> tail = new ArrayList<>();
        for (int column = 0; column < widths.length; column++) {
            String value = column < values.size() && values.get(column) != null ? values.get(column) : "";
            String[] split = fit(value, CELL, widths[column] - 2 * PAD, height - 2 * PAD, false);
            if (split[0].isEmpty() && !value.isEmpty()) split = characters(value, widths[column] - 2 * PAD, height - 2 * PAD);
            head.add(split[0]);
            tail.add(split[1]);
        }
        return List.of(head, tail);
    }

    /** Split a single word that is wider and taller than the cell, character by character. */
    private static String[] characters(String value, double width, double height) {
        int low = 0;
        int high = value.length();
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (height(text(value.substring(0, middle), CELL, INK, width)) <= height) low = middle;
            else high = middle - 1;
        }
        low = Math.max(1, low);
        return new String[]{value.substring(0, low), value.substring(low).strip()};
    }

    /** Natural widths, capped, then scaled to the page width so no column runs off the paper. */
    static double[] columnWidths(CsvTable data, double available) {
        int columns = Math.max(1, data.headers().size());
        double[] widths = new double[columns];
        for (int column = 0; column < columns; column++) {
            double width = column < data.headers().size() ? natural(data.headers().get(column), CELL_BOLD) : 0;
            for (int row = 0; row < data.rows().size(); row++) width = Math.max(width, natural(data.value(row, column), CELL));
            widths[column] = Math.max(24, Math.min(MAX_COLUMN, width + 2 * PAD));
        }
        double total = 0;
        for (double width : widths) total += width;
        double factor = available / total;
        if (factor < 1 || total < available) {
            for (int i = 0; i < columns; i++) widths[i] *= factor;
        }
        return widths;
    }

    private static double natural(String value, Font font) {
        if (value == null || value.isEmpty()) return 0;
        Text text = new Text(value);
        text.setFont(font);
        return Math.ceil(text.getLayoutBounds().getWidth()) + 1;
    }

    static Text text(String value, Font font, Color color, double wrap) {
        Text text = new Text(value);
        text.setFont(font);
        text.setFill(color);
        text.setTextOrigin(VPos.TOP);
        text.setWrappingWidth(Math.max(1, wrap));
        return text;
    }

    static double height(Text text) {
        return Math.ceil(text.getLayoutBounds().getHeight());
    }

    /** Longest word prefix of {@code value} that fits into the height; the rest continues on the next page. */
    private static String[] fit(String value, Font font, double width, double height, boolean emptyPage) {
        String[] words = value.split(" ");
        int low = 0;
        int high = words.length;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            Text probe = text(String.join(" ", java.util.Arrays.copyOfRange(words, 0, middle)), font, INK, width);
            if (height(probe) <= height) low = middle;
            else high = middle - 1;
        }
        if (low == 0 && emptyPage) low = 1; // a single word taller than a page cannot be split further
        String head = String.join(" ", java.util.Arrays.copyOfRange(words, 0, low));
        String tail = String.join(" ", java.util.Arrays.copyOfRange(words, low, words.length)).strip();
        return new String[]{head, tail};
    }

    /** All text a page set shows, in order, for tests that check nothing went missing. */
    static List<String> texts(List<? extends Node> pages) {
        List<String> values = new ArrayList<>();
        for (Node page : pages) {
            if (page instanceof Pane pane) {
                for (Node child : pane.getChildren()) if (child instanceof Text text) values.add(text.getText());
            }
        }
        return values;
    }
}
