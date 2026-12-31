package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.Expectations;
import com.aresstack.aitrader.application.briefing.FigureTable;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.research.briefing.YearBars;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Figures of a company as rows, by years or by quarters. A click on a row says what the figure means, how it has changed
 * within a year, and shows it over all years, reported and expected ones. In a narrow window the years furthest from today
 * leave first.
 */
final class FigureList {
    private static final double ROW = 27, HEAD = 26;

    private sealed interface Item permits Part, Figure {
    }

    /** A heading between the rows. */
    private record Part(String title) implements Item {
    }

    /**
     * @param cells   in the order of the columns
     * @param change  how it has changed within a year, e.g. "2025 gegenüber 2024: +5 %"; empty when that cannot be said
     * @param history every known year, the oldest first
     */
    private record Figure(CompanyFigure figure, String label, String explanation, List<FigureTable.Cell> cells, List<Boolean> strong,
                          String change, List<YearColumns.Value> history) implements Item {
    }

    private final class Look implements FoldList.Look<Item> {
        @Override public Object key(Item item) {
            return switch (item) {
                case Part part -> "part " + part.title();
                case Figure row -> row.figure() == null ? row.label() : row.figure();
            };
        }

        @Override public Region line(Item item) {
            return switch (item) {
                case Part part -> Bits.text(part.title(), "part");
                case Figure row -> new Line(plan, ROW, cells(row).toArray(Node[]::new));
            };
        }

        @Override public void fill(Region line, Item item) {
            if (item instanceof Figure row) ((Line) line).cells(cells(row));
        }

        @Override public boolean opens(Item item) {
            return item instanceof Figure;
        }

        @Override public Region details(Item item) {
            Details details = new Details();
            details.show((Figure) item);
            return details;
        }

        @Override public void refill(Region details, Item item) {
            ((Details) details).show((Figure) item);
        }

        @Override public void fit(double width, List<Region> lines) {
            List<Line> all = new ArrayList<>(List.of(head));
            for (Region line : lines) if (line instanceof Line row) all.add(row);
            int before = plan.layout();
            plan.measure(all);
            plan.fit(width);
            // The head stands outside the list and may already have been laid out.
            if (plan.layout() != before) Platform.runLater(head::requestLayout);
        }
    }

    /** What stands below an open row. */
    private static final class Details extends VBox {
        private final Label explanation = Bits.wrapped("", "second"), change = Bits.wrapped("");
        private final YearColumns columns = new YearColumns();

        Details() {
            super(10);
            getChildren().addAll(explanation, change, columns);
        }

        void show(Figure row) {
            explanation.setText(row.explanation());
            Bits.show(explanation, !row.explanation().isEmpty());
            change.setText(row.change());
            Bits.show(change, !row.change().isEmpty());
            columns.show(row.history());
            Bits.show(columns, row.history().size() > 1);
        }
    }

    private final ColumnPlan plan = new ColumnPlan(ColumnPlan.Column.words(0, 116, 320));
    private final Line head = new Line(plan, HEAD);
    private final FoldList<Item> list = new FoldList<>(new Look());

    FigureList() {
        head.getStyleClass().add("list-head");
    }

    /** The names of the columns; stands above the rows and stays there while they roll. */
    Region head() {
        return head;
    }

    FoldList<?> list() {
        return list;
    }

    /**
     * @param table    what the rows and the columns show
     * @param oldest   whether the columns begin with the oldest year, as somebody reads who looks ahead
     * @param reported every reported year, for the details of a row
     * @param expected the years to come, likewise
     */
    void show(FigureTable table, boolean oldest, FigureTable reported, FigureTable expected) {
        int count = table.years().size();
        List<Integer> order = IntStream.range(0, count).map(i -> oldest ? count - 1 - i : i).boxed().toList();
        columns(table, order);
        List<Item> items = new ArrayList<>();
        int newest = IntStream.range(0, count).filter(i -> !table.years().get(i).expected()).findFirst().orElse(-1);
        List<Boolean> strong = order.stream().map(i -> i == newest).toList();
        for (FigureTable.Block block : table.blocks()) {
            if (table.blocks().size() > 1) items.add(new Part(block.statement().label()));
            for (FigureTable.Row row : block.rows()) {
                items.add(new Figure(row.figure(), row.label(), row.explanation(), order.stream().map(row.cells()::get).toList(), strong, table.change(row), history(row, table, reported, expected)));
            }
        }
        list.show(items);
    }

    /**
     * The rows of a table for an advisor, e.g. "Umsatz in $: 2025 803 Mrd., 2024 732 Mrd.".
     *
     * @param prefix before the id, where another list of the tab has the same rows
     */
    List<TabContent.Mark> marks(FigureTable table, String prefix) {
        List<TabContent.Mark> marks = new ArrayList<>();
        for (FigureTable.Block block : table.blocks()) {
            for (FigureTable.Row row : block.rows()) {
                String values = IntStream.range(0, table.years().size()).filter(i -> row.cells().get(i).known())
                        .mapToObj(i -> table.years().get(i).name() + (table.years().get(i).expected() ? " erwartet " : " ") + row.cells().get(i).text()).collect(Collectors.joining(", "));
                boolean money = row.figure() != null && (row.figure().form() == CompanyFigure.Form.MONEY || row.figure().form() == CompanyFigure.Form.PER_SHARE);
                marks.add(TabContent.Mark.row(prefix + row.label(), row.label() + (money && !table.currency().isEmpty() ? " in " + BriefingText.sign(table.currency()) : "") + ": " + values,
                        list, row.figure() == null ? row.label() : row.figure()));
            }
        }
        return marks;
    }

    private void columns(FigureTable table, List<Integer> order) {
        List<ColumnPlan.Column> columns = new ArrayList<>();
        columns.add(ColumnPlan.Column.words(0, 116, 320));
        // The small columns say at a glance where it is going; the numbers are more important.
        columns.add(ColumnPlan.Column.words(100, 64, 96));
        List<Node> names = new ArrayList<>();
        names.add(Bits.text(table.currency().isEmpty() ? "" : "Angaben in " + BriefingText.sign(table.currency()), "column-name"));
        names.add(Bits.text("Verlauf", "column-name"));
        boolean both = table.years().stream().anyMatch(FigureTable.Year::expected);
        int nearest = (int) table.years().stream().filter(FigureTable.Year::expected).count();
        for (int i : order) {
            FigureTable.Year year = table.years().get(i);
            // Seen from the last report, the years further away leave first, and the last report before the next year.
            int away = both ? (year.expected() ? nearest - 1 - i : nearest + i) : table.quarters() ? quarterRank(i) : i;
            columns.add(ColumnPlan.Column.numbers(away, 48, 118));
            Label name = Bits.tip(Bits.whole(year.label(), "column-name", "year"), year.explanation());
            if (!both) {
                names.add(name);
                continue;
            }
            VBox two = new VBox(-2, name, Bits.whole(year.expected() ? "erwartet" : "gemeldet", "tick"));
            two.setAlignment(Pos.CENTER_RIGHT);
            names.add(two);
        }
        plan.columns(columns);
        head.cells(names);
    }

    /** The same quarter a year before is what the newest one is read against, so it stays when the ones between them leave. */
    private static int quarterRank(int column) {
        return column == 4 ? 1 : column > 0 && column < 4 ? column + 1 : column;
    }

    private static List<YearColumns.Value> history(FigureTable.Row row, FigureTable own, FigureTable reported, FigureTable expected) {
        // A quarter beside a whole year would look like a collapse.
        if (row.figure() == null || reported.quarters()) return values(row, own, false);
        List<YearColumns.Value> values = new ArrayList<>(reported.row(row.figure()).map(all -> values(all, reported, false)).orElse(List.of()));
        if (values.isEmpty()) values.addAll(values(row, own, false).stream().filter(value -> !value.expected()).toList());
        expected.row(row.figure()).ifPresent(ahead -> values.addAll(values(ahead, expected, true)));
        return List.copyOf(values);
    }

    /** The oldest first; years without a value are left out. */
    private static List<YearColumns.Value> values(FigureTable.Row row, FigureTable of, boolean onlyExpected) {
        List<YearColumns.Value> values = new ArrayList<>();
        for (int i = of.years().size() - 1; i >= 0; i--) {
            FigureTable.Year year = of.years().get(i);
            FigureTable.Cell cell = row.cells().get(i);
            if (cell.known() && (year.expected() || !onlyExpected)) values.add(new YearColumns.Value(year.label(), cell.value().doubleValue(), cell.text(), year.expected()));
        }
        return values;
    }

    private static List<Node> cells(Figure row) {
        List<Node> cells = new ArrayList<>();
        cells.add(Bits.text(row.label(), "list-name"));
        YearBars bars = new YearBars();
        List<YearColumns.Value> past = row.history().stream().filter(value -> !value.expected()).toList();
        List<YearColumns.Value> drawn = past.size() > 1 ? past : row.history();
        // One value alone is no course of time, and neither is a dividend that never was.
        if (drawn.size() > 1 && drawn.stream().anyMatch(value -> value.value() != 0)) bars.show(drawn.stream().map(YearColumns.Value::value).toList(), drawn.stream().map(value -> value.year() + ": " + value.text()).toList());
        cells.add(bars);
        for (int i = 0; i < row.cells().size(); i++) {
            FigureTable.Cell cell = row.cells().get(i);
            cells.add(Bits.whole(cell.text(), cell.known() ? row.strong().get(i) ? "figure-strong" : "list-figure" : "missing"));
        }
        return cells;
    }

    // ── Estimates in the course of time ────────────────────────

    /** Rows of words instead of years: how the estimates have changed. */
    static final class Changes {
        private final class Rows implements FoldList.Look<Expectations.Row> {
            @Override public Object key(Expectations.Row row) {
                return row.label();
            }

            @Override public Region line(Expectations.Row row) {
                return new Line(plan, ROW, cells(row).toArray(Node[]::new));
            }

            @Override public void fill(Region line, Expectations.Row row) {
                ((Line) line).cells(cells(row));
            }

            @Override public boolean opens(Expectations.Row row) {
                return !row.explanation().isEmpty();
            }

            @Override public String style(Expectations.Row row) {
                return "plain";
            }

            @Override public Region details(Expectations.Row row) {
                return new VBox(Bits.wrapped(row.explanation(), "second"));
            }

            @Override public void fit(double width, List<Region> lines) {
                List<Line> all = new ArrayList<>(List.of(head));
                lines.forEach(line -> all.add((Line) line));
                int before = plan.layout();
                plan.measure(all);
                plan.fit(width);
                if (plan.layout() != before) Platform.runLater(head::requestLayout);
            }
        }

        private final ColumnPlan plan = new ColumnPlan(ColumnPlan.Column.words(0, 116, 320));
        private final Line head = new Line(plan, HEAD);
        private final FoldList<Expectations.Row> list = new FoldList<>(new Rows());
        private List<String> names = List.of();

        Changes() {
            head.getStyleClass().add("list-head");
        }

        Region head() {
            return head;
        }

        FoldList<?> list() {
            return list;
        }

        void show(Expectations.Revisions next) {
            if (!Objects.equals(next.columns(), names)) {
                names = next.columns();
                List<ColumnPlan.Column> columns = new ArrayList<>(List.of(ColumnPlan.Column.words(0, 116, 320)));
                List<Node> heads = new ArrayList<>(List.of(Bits.text("", "column-name")));
                for (int i = 0; i < names.size(); i++) {
                    // Today and a year ago say the most; what lies between leaves first.
                    int rank = i == 0 ? 0 : i == names.size() - 1 ? 1 : names.size() - i + 1;
                    columns.add(ColumnPlan.Column.numbers(rank, 44, 118));
                    heads.add(Bits.whole(names.get(i), "column-name"));
                }
                plan.columns(columns);
                head.cells(heads);
            }
            list.show(next.rows());
        }

        /** E.g. "Schätzung für Umsatz: heute 882 Mrd., vor 1 Monat 875 Mrd.". */
        List<TabContent.Mark> marks(Expectations.Revisions revisions) {
            return revisions.rows().stream().map(row -> TabContent.Mark.row("Schätzung " + row.label(), "Schätzung für " + row.label() + ": "
                    + IntStream.range(0, Math.min(row.cells().size(), revisions.columns().size())).filter(i -> !row.cells().get(i).equals(FigureTable.MISSING))
                    .mapToObj(i -> revisions.columns().get(i) + " " + row.cells().get(i)).collect(Collectors.joining(", ")), list, row.label())).toList();
        }

        private static List<Node> cells(Expectations.Row row) {
            List<Node> cells = new ArrayList<>(List.of(Bits.text(row.label(), "list-name")));
            for (int i = 0; i < row.cells().size(); i++) {
                String text = row.cells().get(i);
                cells.add(Bits.whole(text, text.equals(FigureTable.MISSING) ? "missing" : i == 0 ? "figure-strong" : "list-figure"));
            }
            return cells;
        }
    }
}
