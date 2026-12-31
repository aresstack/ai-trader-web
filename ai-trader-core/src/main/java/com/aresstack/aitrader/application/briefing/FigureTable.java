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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Figures of a company as a table, the newest first: by years or by quarters. The rows have the names and the explanations of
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
    /** Two years, so that every quarter of the last one stands beside its own year before. */
    static final int QUARTERS = 8;

    /**
     * One column.
     *
     * @param year        counts up from column to column; {@link CompanyFigures#NOW} for the last twelve months
     * @param label       the fiscal year, e.g. "2025" or "2024/25", a quarter such as "Q3 2026", or "12 Monate"
     * @param expected    true for a year that is only estimated so far
     * @param explanation what the column covers when its label does not say it, for a tooltip; empty for a year
     */
    public record Year(int year, String label, boolean expected, String explanation) {
        /** Whether the column is no fiscal year but what the company has reported since: its last twelve months. */
        public boolean running() {
            return year == CompanyFigures.NOW;
        }

        /** As a sentence names it: "2025" or "letzte 12 Monate". */
        public String name() {
            return running() ? "letzte " + label : label;
        }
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

    /**
     * Every reported year with everything the provider states about it. Before them stand the last twelve months as soon as
     * the company has reported a quarter since. One that has not reported a whole year so far is told by its quarters.
     */
    public static FigureTable reported(CompanyFigures figures) {
        if (!figures.quarters().isEmpty()) return of(stated(figures.quarters()), point -> !point.estimate(), "");
        List<Series> years = stated(figures.history());
        List<Series> now = years.stream().map(entry -> figures.running(entry.label()).map(point -> with(entry, point)).orElse(entry)).toList();
        // What a company owns today says little beside empty cells for what it earns.
        boolean told = now.stream().anyMatch(entry -> CompanyFigures.isResult(entry.label()) && entry.point(CompanyFigures.NOW).isPresent());
        return of(told ? now : years, point -> !point.estimate(), told ? quarter(FundamentalHistory.quarter(figures.newestSinceTheYear())) : "");
    }

    /** The last quarters of a company that has reported whole years as well; empty when it reports only once a year. */
    public static FigureTable quarters(CompanyFigures figures) {
        if (!figures.quarters().isEmpty() || figures.lately().isEmpty()) return EMPTY;
        List<Series> all = stated(figures.everyQuarter());
        List<Integer> newest = all.stream().filter(entry -> CompanyFigures.isResult(entry.label())).flatMap(entry -> entry.points().stream()).map(Point::year).distinct()
                .sorted(Comparator.reverseOrder()).limit(QUARTERS).toList();
        return newest.size() < 2 ? EMPTY : of(all, point -> newest.contains(point.year()), "");
    }

    /**
     * The same table with what the share costs today in the column of the last twelve months. A source states such ratios for
     * whole years at most; one it does not know at all gets a row of its own.
     *
     * @param ratios today's ratios, see {@link StockBriefing#ratios}
     */
    public FigureTable today(Map<CompanyFigure, BigDecimal> ratios) {
        if (ratios.isEmpty() || isEmpty() || !years.getFirst().running()) return this;
        Map<Statement, List<Row>> rows = new TreeMap<>();
        blocks.forEach(block -> rows.put(block.statement(), new ArrayList<>(block.rows())));
        ratios.forEach((figure, value) -> {
            List<Row> of = rows.computeIfAbsent(figure.statement(), ignored -> new ArrayList<>());
            Cell now = new Cell(value, text(value, figure.form(), ""));
            int at = 0;
            while (at < of.size() && of.get(at).figure() != figure) at++;
            Row known = at < of.size() ? of.get(at) : new Row(figure, figure.label(), figure.explanation(), Collections.nCopies(years.size(), Cell.NONE));
            if (known.cells().getFirst().known()) return;
            List<Cell> cells = new ArrayList<>(known.cells());
            cells.set(0, now);
            Row filled = new Row(known.figure(), known.label(), known.explanation(), List.copyOf(cells));
            if (at < of.size()) of.set(at, filled);
            else of.add(filled);
        });
        Year now = years.getFirst();
        List<Year> columns = new ArrayList<>(years);
        columns.set(0, new Year(now.year(), now.label(), false, now.explanation() + "\nKGV, KUV und Ähnliches: zum Kurs von heute."));
        return new FigureTable(List.copyOf(columns), currency, blocks(rows));
    }

    private static List<Series> stated(FundamentalHistory history) {
        return history.series().stream().filter(entry -> entry.points().stream().anyMatch(point -> !point.estimate())).toList();
    }

    private static Series with(Series series, Point newest) {
        List<Point> points = new ArrayList<>(series.points());
        points.add(newest);
        return new Series(series.label(), series.group(), series.unit(), series.mixedUnits(), points);
    }

    /** The years to come, and beside them the last reported one to compare with; only figures somebody estimates. */
    public static FigureTable expected(CompanyFigures figures) {
        List<Series> series = figures.history().series().stream().filter(entry -> entry.points().stream().anyMatch(Point::estimate)).toList();
        int last = series.stream().flatMap(entry -> entry.points().stream()).filter(point -> !point.estimate()).mapToInt(Point::year).max().orElse(0);
        return of(series, point -> point.estimate() ? point.year() > last : point.year() == last, "");
    }

    /** @param until the quarter the last twelve months end with, where they are a column */
    private static FigureTable of(List<Series> series, java.util.function.Predicate<Point> shown, String until) {
        Map<Integer, Year> years = new TreeMap<>(Comparator.reverseOrder());
        for (Series entry : series) {
            for (Point point : entry.points()) {
                if (shown.test(point)) years.merge(point.year(), year(point, until), (one, other) -> one.expected() ? other : one);
            }
        }
        if (years.isEmpty()) return EMPTY;
        String currency = currency(series);
        boolean quarters = quarterly(years.values());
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
                    figure == null || rowsOf.get(figure) > 1 ? entry.label() : quarters ? ofQuarter(figure) : figure.label(), figure == null ? "" : figure.explanation(), cells));
        }
        return new FigureTable(List.copyOf(years.values()), currency, blocks(blocks));
    }

    /** The name of a row between quarters, where nothing can be called after the year. */
    private static String ofQuarter(CompanyFigure figure) {
        return figure == CompanyFigure.NET_INCOME ? "Gewinn nach Steuern" : figure.label();
    }

    private static boolean quarterly(Collection<Year> years) {
        return !years.isEmpty() && years.iterator().next().label().startsWith("Q");
    }

    /** Known rows in the order they are read in, unknown ones after them as the provider lists them. */
    private static List<Block> blocks(Map<Statement, List<Row>> rows) {
        rows.values().forEach(of -> of.sort(Comparator.comparingInt(row -> row.figure() == null ? Integer.MAX_VALUE : row.figure().ordinal())));
        return rows.entrySet().stream().map(block -> new Block(block.getKey(), List.copyOf(block.getValue()))).toList();
    }

    private static Year year(Point point, String until) {
        if (point.year() == CompanyFigures.NOW) {
            return new Year(point.year(), "12 Monate", false, "Die letzten vier Quartale zusammen, bis zum " + until + ".\nVermögen und Schulden: der Stand am Ende dieses Quartals.");
        }
        String label = point.period().replaceAll("(?i)\\s*e$", "").strip();
        return new Year(point.year(), label, point.estimate(), quarter(label));
    }

    /** "3. Quartal des Geschäftsjahres 2026" for "Q3 2026", which need not be the third one of the calendar; empty for a year. */
    static String quarter(String label) {
        return label.startsWith("Q") ? label.charAt(1) + ". Quartal des Geschäftsjahres" + label.substring(2) : "";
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
        return quarterly(years);
    }

    /**
     * How the newest whole period of a row compares with the one a year before, e.g. "Q3 2026 gegenüber Q3 2025: +8,1 %":
     * one quarter of the year is often better than the next, so a quarter only says something beside its own year before.
     * Empty for a ratio, and where a loss makes a percentage meaningless.
     */
    public String change(Row row) {
        if (row.figure() == null || row.figure().form() != Form.MONEY && row.figure().form() != Form.PER_SHARE && row.figure().form() != Form.COUNT) return "";
        for (int i = 0; i < years.size(); i++) {
            Year now = years.get(i);
            if (now.expected() || now.running() || !row.cells().get(i).known()) continue;
            for (int j = i + 1; j < years.size(); j++) {
                if (years.get(j).year() != now.year() - (quarters() ? 4 : 1) || !row.cells().get(j).known()) continue;
                double before = row.cells().get(j).value().doubleValue(), today = row.cells().get(i).value().doubleValue();
                return before <= 0 || today < 0 ? "" : now.label() + " gegenüber " + years.get(j).label() + ": " + BriefingText.signed((today / before - 1) * 100);
            }
            return "";
        }
        return "";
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
