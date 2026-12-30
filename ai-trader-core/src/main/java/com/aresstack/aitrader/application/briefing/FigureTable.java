package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure.Form;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure.Statement;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory.Point;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory.Series;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Yearly figures of a company as a table, the newest year first; quarters where it has not reported a whole year so far. The rows have the names and the explanations of
 * {@link CompanyFigure}, whatever the provider calls them, and the numbers are rounded the way they are said. A row the
 * application does not know keeps the provider's name, a year without a value stays empty.
 *
 * @param years    the columns
 * @param currency the currency of all money in the table; a cell in another one names it itself
 * @param blocks   the parts of the report with their rows; a part without any row is left out
 */
public record FigureTable(List<Year> years, String currency, List<Block> blocks) {
    /** Marks a missing value. */
    public static final String MISSING = "–";

    /**
     * @param year     counts up from column to column
     * @param label    the fiscal year, e.g. "2025" or "2024/25", or a quarter such as "Q3 2026"
     * @param expected true for a year that is only estimated so far
     */
    public record Year(int year, String label, boolean expected) {
    }

    /** @param value in base units; null when the provider names none */
    public record Cell(BigDecimal value, String text) {
        private static final Cell NONE = new Cell(null, MISSING);

        public boolean known() {
            return value != null;
        }
    }

    /**
     * @param figure      null for a row the application does not know
     * @param explanation what the row says, in plain words; empty for an unknown row
     * @param cells       one per year
     */
    public record Row(CompanyFigure figure, String label, String explanation, List<Cell> cells) {
    }

    public record Block(Statement statement, List<Row> rows) {
    }

    public static final FigureTable EMPTY = new FigureTable(List.of(), "", List.of());

    /** Every reported year with everything the provider states about it, or the quarters of a company without a whole year. */
    public static FigureTable reported(CompanyFigures figures) {
        FundamentalHistory told = figures.quarters().isEmpty() ? figures.history() : figures.quarters();
        List<Series> series = told.series().stream().filter(entry -> entry.points().stream().anyMatch(point -> !point.estimate())).toList();
        return of(series, point -> !point.estimate());
    }

    /** The years to come, and beside them the last reported one to compare with; only figures somebody estimates. */
    public static FigureTable expected(CompanyFigures figures) {
        List<Series> series = figures.history().series().stream().filter(entry -> entry.points().stream().anyMatch(Point::estimate)).toList();
        int last = series.stream().flatMap(entry -> entry.points().stream()).filter(point -> !point.estimate()).mapToInt(Point::year).max().orElse(0);
        return of(series, point -> point.estimate() ? point.year() > last : point.year() == last);
    }

    private static FigureTable of(List<Series> series, java.util.function.Predicate<Point> shown) {
        Map<Integer, Year> years = new TreeMap<>(Comparator.reverseOrder());
        for (Series entry : series) {
            for (Point point : entry.points()) {
                if (shown.test(point)) years.merge(point.year(), year(point), (one, other) -> one.expected() ? other : one);
            }
        }
        if (years.isEmpty()) return EMPTY;
        String currency = currency(series);
        Map<CompanyFigure, Long> rowsOf = series.stream().flatMap(entry -> CompanyFigure.of(entry.label()).stream())
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        Map<Statement, List<Row>> blocks = new TreeMap<>();
        for (Series entry : series) {
            CompanyFigure figure = CompanyFigure.of(entry.label()).orElse(null);
            List<Cell> cells = years.values().stream().map(year -> entry.point(year.year()).filter(shown)
                    .map(point -> cell(point, figure, entry.label(), currency)).orElse(Cell.NONE)).toList();
            if (cells.stream().noneMatch(Cell::known)) continue;
            Statement statement = figure == null ? Statement.of(entry.group()) : figure.statement();
            blocks.computeIfAbsent(statement, ignored -> new ArrayList<>()).add(new Row(figure,
                    figure != null && rowsOf.get(figure) == 1 ? figure.label() : entry.label(), figure == null ? "" : figure.explanation(), cells));
        }
        // Known rows in the order they are read in, unknown ones after them as the provider lists them.
        blocks.values().forEach(rows -> rows.sort(Comparator.comparingInt(row -> row.figure() == null ? Integer.MAX_VALUE : row.figure().ordinal())));
        return new FigureTable(List.copyOf(years.values()), currency, blocks.entrySet().stream().map(block -> new Block(block.getKey(), List.copyOf(block.getValue()))).toList());
    }

    private static Year year(Point point) {
        return new Year(point.year(), point.period().replaceAll("(?i)\\s*e$", "").strip(), point.estimate());
    }

    /** The currency most of the money is in, by the newest year of every row. */
    private static String currency(List<Series> series) {
        Map<String, Long> count = series.stream().map(entry -> CompanyFigures.currency(entry.unit())).filter(code -> !code.isEmpty())
                .collect(Collectors.groupingBy(Function.identity(), TreeMap::new, Collectors.counting()));
        return count.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
    }

    private static Cell cell(Point point, CompanyFigure figure, String label, String currency) {
        String own = CompanyFigures.currency(point.unit());
        return new Cell(point.value(), text(point.value(), form(figure, label, point.value(), point.unit()), own.equals(currency) ? "" : own));
    }

    static Form form(CompanyFigure figure, String label, BigDecimal value, String unit) {
        if (unit.contains("%")) return Form.PERCENT;
        if (figure != null) return figure.form();
        if (label.toLowerCase(Locale.ROOT).contains("je aktie")) return Form.PER_SHARE;
        if (!CompanyFigures.currency(unit).isEmpty()) return value.abs().compareTo(BigDecimal.valueOf(1_000)) < 0 ? Form.PER_SHARE : Form.MONEY;
        return value.stripTrailingZeros().scale() <= 0 ? Form.COUNT : Form.MULTIPLE;
    }

    /** A number as it is said; the currency only when it has to be named. */
    static String text(BigDecimal value, Form form, String currency) {
        return switch (form) {
            case MONEY -> BriefingText.money(value, currency);
            case PER_SHARE -> BriefingText.price(value, currency);
            case PERCENT -> BriefingText.number(value, 1) + " %";
            case MULTIPLE -> BriefingText.number(value, value.abs().compareTo(BigDecimal.valueOf(100)) >= 0 ? 0 : 1);
            case COUNT -> value.abs().compareTo(BigDecimal.valueOf(10_000_000)) >= 0 ? BriefingText.money(value, "") : BriefingText.number(value, 0);
        };
    }

    public boolean isEmpty() {
        return blocks.isEmpty();
    }

    /** Whether the columns are quarters. */
    public boolean quarters() {
        return !years.isEmpty() && years.getFirst().label().startsWith("Q");
    }

    public Optional<Row> row(CompanyFigure figure) {
        return blocks.stream().flatMap(block -> block.rows().stream()).filter(row -> row.figure() == figure).findFirst();
    }

    /** The same table with only its first years, for a narrow window; a row that has nothing left is dropped. */
    public FigureTable newest(int count) {
        if (count >= years.size()) return this;
        return new FigureTable(years.subList(0, count), currency, blocks.stream().map(block -> new Block(block.statement(), block.rows().stream()
                .map(row -> new Row(row.figure(), row.label(), row.explanation(), row.cells().subList(0, count)))
                .filter(row -> row.cells().stream().anyMatch(Cell::known)).toList())).filter(block -> !block.rows().isEmpty()).toList());
    }
}
