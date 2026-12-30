package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.analysts.RatingColumn;
import com.aresstack.aitrader.application.analysts.RatingOrder;
import com.aresstack.aitrader.application.analysts.RatingRow;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.OpinionSummary;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.company.HouseRecords;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.settings.SettingsWindow;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What analysts advise: one row for each rating, sorted by any of its columns, and behind each row the reason. Ratings
 * that are old or come from a house with hardly any forecasts step back, but keep their place.
 */
final class RatingsTab extends TabContent {
    private static final String MONTHS = "Empfehlungen je Monat";

    private final class Look implements FoldList.Look<RatingRow> {
        @Override public Object key(RatingRow row) {
            return Reports.Key.of(row.rating());
        }

        @Override public Region line(RatingRow row) {
            return new RatingLine(plan, row, currency, today);
        }

        @Override public void fill(Region line, RatingRow row) {
            ((RatingLine) line).show(row, currency, today);
        }

        @Override public Region details(RatingRow row) {
            AnalystRating rating = row.rating();
            RatingDetails details = new RatingDetails(page, () -> {
                reports.read(rating);
                told();
            });
            details.show(row, reports.of(rating), explanation(), currency, today);
            opened = details;
            return details;
        }

        @Override public void refill(Region details, RatingRow row) {
            ((RatingDetails) details).show(row, reports.of(row.rating()), explanation(), currency, today);
        }

        @Override public void fit(double width, List<Region> lines) {
            boolean columns = width >= RatingLine.WIDE;
            if (columns != wide) {
                wide = columns;
                Platform.runLater(RatingsTab.this::arrange);
            }
            if (!columns) return;
            List<Line> all = new ArrayList<>(List.of(head));
            lines.forEach(line -> all.add((Line) line));
            int before = plan.layout();
            plan.measure(all);
            plan.fit(width);
            if (plan.layout() != before) Platform.runLater(head::requestLayout);
        }
    }

    private final RatingSettings settings;
    private final HouseRecords houses;
    private final Reports reports;
    private final Subscription learned, weighed;
    private final ColumnPlan plan = RatingLine.columns();
    private final Line head = new Line(plan, 24);
    private final Map<RatingColumn, Label> marks = new EnumMap<>(RatingColumn.class);
    private final Map<RatingColumn, Node> names = new EnumMap<>(RatingColumn.class);
    private final FoldList<RatingRow> list = new FoldList<>(new Look());
    private final Label buy = Bits.whole("", "count"), hold = Bits.whole("", "count"), sell = Bits.whole("", "count");
    /** In a narrow window the last one takes a line of its own. */
    private final FlowPane counts = new FlowPane(14, 2, count(Recommendation.BUY, buy), count(Recommendation.HOLD, hold), count(Recommendation.SELL, sell));
    private final ChoiceMenu<RatingColumn> sorting = new ChoiceMenu<>("Sortieren nach");
    private final HBox sorted = new HBox(sorting);
    private final Label only = Bits.wrapped("", "second");
    private final Button connect = new Button("Verbinden");
    private final VBox lonely = new VBox(8, only, connect);
    private final Months months = new Months();
    private final VBox top = new VBox(6, counts, lonely);
    private final BorderPane root = new BorderPane();

    private CompanyAnswers shown;
    private AnalystOpinions opinions;
    private RatingDetails opened;
    private String currency = "";
    private LocalDate today = LocalDate.EPOCH;
    private boolean wide = true;
    private boolean closed;

    RatingsTab(CompanyPage page, RatingSettings settings) {
        super(CompanyTab.ANALYSTS, page);
        this.settings = settings;
        SecurityInformation information = page.desk().context().securityInfo();
        houses = information == null ? null : information.houses();
        reports = new Reports(information, page.desk().context().worker(), this::told);
        learned = houses == null ? () -> { } : houses.onChange(() -> Platform.runLater(this::fill));
        weighed = settings.weight().onChange(() -> Platform.runLater(this::fill));
        root.setId("company-analysts");
        list.setId("analyst-ratings");
        head.getStyleClass().add("list-head");
        top.getStyleClass().add("tab-top");
        sorted.getStyleClass().add("sort-line");
        sorted.setAlignment(Pos.CENTER_RIGHT);
        sorting.setId("analyst-sorting");
        for (RatingColumn column : RatingColumn.values()) sorting.add(column, column.label());
        sorting.setOnChosen(column -> sort(new RatingOrder(column, false)));
        connect.setOnAction(event -> page.desk().context().connection().connect());
        ScrollPane sheet = sheet(new VBox(list, months));
        root.setCenter(sheet);
        root.setTop(new VBox(top, sorted, head));
        List<Node> cells = new ArrayList<>(List.of(new Region()));
        for (RatingColumn column : RatingColumn.values()) cells.add(name(column));
        cells.add(new Region());
        head.cells(cells);
        order(settings.order());
        arrange();
    }

    private static HBox count(Recommendation advice, Label label) {
        return Bits.line(4, new Verdict(advice), label);
    }

    /** The name of a column; a click sorts by it, a second one the other way round. */
    private Node name(RatingColumn column) {
        Label name = Bits.whole(column.label(), "column-name"), mark = Bits.whole("", "sort-mark");
        marks.put(column, mark);
        HBox cell = Bits.click(Bits.line(3, name, mark), () -> sort(settings.order().clicked(column)));
        cell.setMinWidth(Region.USE_PREF_SIZE);
        if (column == RatingColumn.TARGET || column == RatingColumn.DISTANCE || column == RatingColumn.HIT_RATE) cell.setAlignment(Pos.CENTER_RIGHT);
        cell.setId("sort-" + column.name().toLowerCase(java.util.Locale.ROOT));
        Bits.tip(cell, column.meaning());
        names.put(column, cell);
        return cell;
    }

    /** The name of a column, or, where the window has no room for names, what stands in the first row. */
    private Optional<Presentable.Spot> column(RatingColumn column) {
        if (wide) return Optional.of(Mark.spot(names.get(column)));
        return list.first().map(line -> {
            reveal(line);
            Node cell = ((RatingLine) line).cell(column);
            return Mark.spot(cell.isVisible() ? cell : line);
        });
    }

    @Override Region node() {
        return root;
    }

    // ── The answers ───────────────────────────────────────────

    @Override boolean show(CompanyAnswers answers) {
        shown = answers;
        reports.turn(answers.isin());
        AnalystOpinions next = answers.briefing().facts().value(BriefingFacts.ANALYSTS).orElse(null);
        if (next != null && next != opinions && houses != null) page.desk().context().worker().execute(() -> houses.look(next));
        opinions = next;
        OpinionSummary.Advice advice = answers.briefing().opinions().advice();
        boolean counted = advice != null && advice.total() > 0;
        if (next == null || next.ratings().isEmpty() && !counted) return false;
        Bits.show(counts, counted);
        if (counted) {
            buy.setText(advice.buy() + " Kaufen");
            hold.setText(advice.hold() + " Halten");
            sell.setText(advice.sell() + " Verkaufen");
        }
        // Some sources only count. Which house says what, and why, is seen after a login at the broker.
        boolean lone = next.ratings().isEmpty();
        boolean offline = Offline.is(page.desk().context().connection());
        only.setText(!lone ? "" : offline ? "Welche Bank was rät und bis zu welchem Kurs, zeigt comdirect nach der Anmeldung." : "Einzelne Bewertungen sind zu dieser Aktie nicht bekannt.");
        Bits.show(lonely, lone);
        Bits.show(connect, offline);
        months.show(lone ? next.sections().stream().filter(section -> section.title().equals(MONTHS)).findFirst() : Optional.empty());
        fill();
        return true;
    }

    /** Puts the ratings into the rows, in the order the user wants. */
    private void fill() {
        if (closed || shown == null || opinions == null) return;
        String speaks = page.currency().currency();
        boolean other = !Objects.equals(speaks, currency) || !today.equals(shown.briefing().today());
        currency = speaks;
        today = shown.briefing().today();
        if (other) list.show(List.of());
        list.show(rows(opinions, today));
        arrange();
    }

    /** The ratings with what is known of their houses and with how far their targets are from today's price, in the user's order. */
    private List<RatingRow> rows(AnalystOpinions of, LocalDate day) {
        PageCurrency money = page.currency();
        Money price = money.price() == null || money.currency().isBlank() ? null : new Money(money.price(), money.currency());
        return RatingRow.of(of.ratings(), house -> houses == null ? Optional.empty() : houses.of(house), price, page.desk().rates(), settings.weight(), day)
                .stream().sorted(settings.order().comparator()).toList();
    }

    @Override List<Mark> marks(CompanyAnswers answers) {
        AnalystOpinions known = answers.briefing().facts().value(BriefingFacts.ANALYSTS).orElse(null);
        if (known == null) return List.of();
        List<Mark> marks = new ArrayList<>();
        if (!known.ratings().isEmpty()) for (RatingColumn column : RatingColumn.values()) marks.add(new Mark(column.label(), column.meaning(), () -> column(column)));
        Set<String> houses = new HashSet<>();
        for (RatingRow row : rows(known, answers.briefing().today())) {
            String house = row.rating().house().isBlank() ? "Unbekannt" : row.rating().house();
            marks.add(Mark.row(houses.add(house) ? house : house + ", " + BriefingText.shortDay(row.rating().date()), RatingLine.spoken(row, page.currency().currency()), list,
                    Reports.Key.of(row.rating())));
        }
        return marks;
    }

    /** A report has arrived, or could not be read. */
    private void told() {
        if (closed) return;
        list.open().ifPresent(row -> {
            if (opened != null) opened.show(row, reports.of(row.rating()), explanation(), currency, today);
            list.grown();
        });
    }

    private String explanation() {
        return houses == null ? "" : houses.explanation();
    }

    // ── Order ─────────────────────────────────────────────────

    private void sort(RatingOrder next) {
        settings.order(next);
        order(next);
        fill();
    }

    private void order(RatingOrder order) {
        marks.forEach((column, mark) -> mark.setText(column != order.column() ? "" : order.falling() ? "▼" : "▲"));
        sorting.setWanted(order.column());
        sorting.setText(order.column().order(order.reversed()));
    }

    /** With room the names of the columns stand above the rows and sort them, otherwise a menu does. */
    private void arrange() {
        boolean some = opinions != null && !opinions.ratings().isEmpty();
        Bits.show(head, some && wide);
        Bits.show(sorted, some && !wide);
    }

    @Override List<MenuItem> options() {
        Menu menu = new Menu("Sortieren");
        ToggleGroup group = new ToggleGroup();
        RatingOrder now = settings.order();
        for (RatingColumn column : RatingColumn.values()) {
            RadioMenuItem item = new RadioMenuItem(column.label() + ": " + column.order(now.column() == column && now.reversed()));
            item.setToggleGroup(group);
            item.setSelected(now.column() == column);
            item.setOnAction(event -> sort(new RatingOrder(column, false)));
            menu.getItems().add(item);
        }
        MenuItem turn = new MenuItem("Umgekehrt");
        turn.setOnAction(event -> sort(settings.order().clicked(settings.order().column())));
        menu.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(), turn);
        MenuItem pale = new MenuItem("Blasse Zeilen einstellen …");
        pale.setOnAction(event -> page.desk().context().research().find(SettingsWindow.class).ifPresent(window -> window.show(root.getScene().getWindow(), "research/rating-months")));
        return List.of(menu, pale);
    }

    RatingOrder order() {
        return settings.order();
    }

    void choose(RatingOrder order) {
        sort(order);
    }

    // ── The tab ───────────────────────────────────────────────

    @Override void refresh() {
        reports.forget();
        if (list.open().isPresent()) told();
    }

    @Override String what() {
        return "Bewertungen von Analysten";
    }

    @Override String none(CompanyAnswers answers) {
        return "Zu dieser Aktie sind keine Bewertungen von Analysten bekannt.";
    }

    @Override BriefingFacts.Part<?> part() {
        return BriefingFacts.ANALYSTS;
    }

    @Override Origin origin(CompanyAnswers answers) {
        return opinions == null ? Origin.NONE : new Origin(opinions.collectedAt(), opinions.source(), opinions.sourceUrl());
    }

    @Override void close() {
        closed = true;
        reports.forget();
        learned.close();
        weighed.close();
    }

    /** How many gave which advice in each of the last months, from a source that names no houses. */
    private static final class Months extends VBox {
        private InfoSection drawn;

        void show(Optional<InfoSection> section) {
            Bits.show(this, section.filter(table -> !table.isEmpty()).isPresent());
            if (section.isEmpty() || section.get().equals(drawn)) return;
            drawn = section.get();
            int count = drawn.columns().size();
            List<ColumnPlan.Column> columns = new ArrayList<>(List.of(ColumnPlan.Column.words(0, 60, 160)));
            for (int i = 1; i < count; i++) columns.add(ColumnPlan.Column.numbers(0, 34, 120));
            ColumnPlan plan = new ColumnPlan(columns.toArray(ColumnPlan.Column[]::new));
            Line names = new Line(plan, 24, drawn.columns().stream().map(name -> Bits.whole(name, "column-name")).toArray(Node[]::new));
            names.getStyleClass().add("list-head");
            FoldList<List<String>> rows = new FoldList<>(new FoldList.Look<>() {
                @Override public Object key(List<String> row) {
                    return row.getFirst();
                }

                @Override public Region line(List<String> row) {
                    return new Line(plan, 26, row.stream().map(cell -> Bits.whole(cell, "list-figure")).toArray(Node[]::new));
                }

                @Override public void fill(Region line, List<String> row) {
                }

                @Override public boolean opens(List<String> row) {
                    return false;
                }

                @Override public String style(List<String> row) {
                    return "plain";
                }

                @Override public Region details(List<String> row) {
                    return new Region();
                }

                @Override public void fit(double width, List<Region> lines) {
                    List<Line> all = new ArrayList<>(List.of(names));
                    lines.forEach(line -> all.add((Line) line));
                    int before = plan.layout();
                    plan.measure(all);
                    plan.fit(width);
                    if (plan.layout() != before) Platform.runLater(names::requestLayout);
                }
            });
            rows.setFocusTraversable(false);
            rows.show(drawn.rows());
            getChildren().setAll(Bits.text("Monat für Monat", "part-title"), names, rows);
            setPadding(new javafx.geometry.Insets(8, 0, 0, 0));
        }
    }
}
