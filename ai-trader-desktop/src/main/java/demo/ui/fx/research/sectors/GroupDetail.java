package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Row;
import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import demo.ui.fx.research.screener.StockChart.Range;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * A sector, an industry or the whole market looked at closely: its course against the market, the comparison over four
 * periods, the fund that holds its shares, and which of them are the strongest and the weakest.
 */
final class GroupDetail extends VBox {
    private static final int MOST = 5;
    /** The share of the market is only stated when nearly all sizes are known. */
    private static final double SIZES_KNOWN = 0.9;
    /** From this width on the comparison and the short lists stand side by side. */
    private static final double SIDE = 620;
    /** The width of the comparison then. */
    private static final double COMPARED = 290;
    /** So much of the text below the chart stays visible in a low window. */
    private static final double TEXT = 116;
    /** From this height on the short lists may stand below each other, so that long names can be read. */
    private static final double HIGH = 620;

    private final SectorDesk desk;
    private final Executor worker;
    private final Label name = new Label(), about = new Label();
    private final ChoiceMenu<Range> range = new ChoiceMenu<>("Zeitraum");
    private final GroupChart chart = new GroupChart();
    private final PeriodTable periods = new PeriodTable();
    private final Hyperlink fund = new Hyperlink();
    private final IconButton more = new IconButton(Icons.MORE, "Was mit dem ETF möglich ist");
    private final Label note = new Label();
    private final HBox funds;
    private final Ranking best, worst;
    private final VBox text = new VBox(10), compared = new VBox(10);
    private final GridPane lists = new GridPane();
    private final HBox both = new HBox(32);
    private SectorTree tree;
    private Row shown;
    private Row busy;
    private SectorFunds.Fund offered;
    private int asked;
    private Consumer<SectorFunds.Fund> onFund = fund -> { };
    private Consumer<Range> onRange = range -> { };
    private java.util.function.BiConsumer<SectorFunds.Fund, Node> onMore = (fund, node) -> { };

    /** @param chosen gets the key of a share or sector the user clicks in one of the short lists */
    GroupDetail(SectorDesk desk, Executor worker, Consumer<String> chosen) {
        this.desk = desk;
        this.worker = worker;
        getStyleClass().add("hit-detail");
        name.getStyleClass().add("hit-heading");
        name.setMinWidth(0);
        about.getStyleClass().add("caption");
        about.setMinWidth(0);
        for (Range one : Range.values()) if (one != Range.TWO_YEARS) range.add(one, one.label());
        range.setId("sector-range");
        range.setWanted(Range.QUARTER);
        range.setOnChosen(value -> {
            onRange.accept(value);
            draw();
        });
        chart.tools(range);
        chart.setMinHeight(130);
        chart.setPrefHeight(240);
        VBox.setVgrow(chart, Priority.ALWAYS);

        Label etf = new Label("ETF");
        etf.getStyleClass().add("caption");
        etf.setMinWidth(Region.USE_PREF_SIZE);
        fund.setId("sector-fund");
        fund.setMinWidth(0);
        fund.setOnAction(event -> {
            fund.setVisited(false);
            if (offered != null) onFund.accept(offered);
        });
        more.setId("sector-fund-more");
        more.setOnAction(event -> {
            if (offered != null) onMore.accept(offered, more);
        });
        note.getStyleClass().add("caption");
        note.setMinWidth(0);
        funds = new HBox(6, etf, fund, more, note);
        funds.setAlignment(Pos.CENTER_LEFT);
        funds.getStyleClass().add("sector-fund");

        best = new Ranking("Am stärksten", chosen);
        worst = new Ranking("Am schwächsten", chosen);
        lists.setHgap(20);
        lists.setVgap(8);
        lists.setMinWidth(0);
        lists.add(best, 0, 0);
        lists.add(worst, 1, 0);
        compared.getChildren().addAll(periods, funds);
        text.getChildren().addAll(compared, lists);
        text.setPadding(new Insets(0, 2, 2, 0));
        widthProperty().addListener(observable -> arrange());
        heightProperty().addListener(observable -> arrange());
        ScrollPane below = new ScrollPane(text);
        below.getStyleClass().add("hit-text");
        below.setFitToWidth(true);
        below.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        below.setMinHeight(54);
        text.heightProperty().addListener((observable, before, height) -> {
            double wanted = height.doubleValue() + 4;
            below.setPrefHeight(wanted);
            // Where it is tight the chart gives way first, because numbers one has to scroll to are not seen.
            below.setMinHeight(Math.min(wanted, TEXT));
        });
        setSpacing(6);
        setPadding(new Insets(6, 8, 6, 8));
        setMinWidth(220);
        getChildren().addAll(new VBox(0, name, about), chart, below);
    }

    /** Puts the comparison and the short lists where there is room for them. */
    private void arrange() {
        boolean side = getWidth() >= SIDE;
        if (side != text.getChildren().contains(both)) {
            text.getChildren().clear();
            both.getChildren().clear();
            if (side) both.getChildren().addAll(compared, lists);
            compared.setPrefWidth(side ? COMPARED : Region.USE_COMPUTED_SIZE);
            compared.setMinWidth(side ? COMPARED : Region.USE_COMPUTED_SIZE);
            HBox.setHgrow(lists, side ? Priority.ALWAYS : null);
            text.getChildren().addAll(side ? List.of(both) : List.of(compared, lists));
        }
        double room = getWidth() - 20 - (side ? COMPARED + both.getSpacing() : 0);
        boolean beside = 2 * Math.max(best.needed(), worst.needed()) + lists.getHgap() <= room || getHeight() < HIGH;
        int columns = beside ? 2 : 1;
        if (lists.getColumnConstraints().size() == columns) return;
        GridPane.setConstraints(worst, beside ? 1 : 0, beside ? 0 : 1);
        ColumnConstraints one = new ColumnConstraints();
        one.setPercentWidth(100.0 / columns);
        lists.getColumnConstraints().setAll(Collections.nCopies(columns, one));
    }

    void onFund(Consumer<SectorFunds.Fund> listener) {
        onFund = listener;
    }

    void onFundMenu(java.util.function.BiConsumer<SectorFunds.Fund, Node> listener) {
        onMore = listener;
    }

    void onRange(Consumer<Range> listener) {
        onRange = listener;
    }

    ChoiceMenu<Range> range() {
        return range;
    }

    GroupChart chart() {
        return chart;
    }

    PeriodTable periods() {
        return periods;
    }

    Row shown() {
        return shown;
    }

    SectorFunds.Fund fund() {
        return offered;
    }

    Ranking best() {
        return best;
    }

    Ranking worst() {
        return worst;
    }

    /** Says beside the fund why nothing came of a click on it; empty for nothing to say. */
    void note(String text) {
        note.setText(text);
    }

    /** @param focus the share the user is busy with, compared too when it is one of the group; null for none */
    void show(SectorTree next, Row row, Row focus) {
        Row inside = focus != null && row.level() != Level.MARKET && row.stocks().contains(focus.stock().orElse(null)) ? focus : null;
        if (next == tree && row == shown && inside == busy) return;
        boolean redraw = next != tree || row != shown;
        tree = next;
        shown = row;
        busy = inside;
        name.setText(row.name());
        name.setTooltip(new Tooltip(row.name()));
        about.setText(about(next, row));
        List<Row> compared = new ArrayList<>();
        if (inside != null) compared.add(inside);
        compared.add(row);
        next.parent(row).ifPresent(compared::add);
        if (row.level() != Level.MARKET) compared.add(next.market());
        periods.show(compared, row);
        if (!redraw) return;
        note("");
        offered = desk.fund(row).orElse(null);
        funds.setVisible(offered != null);
        funds.setManaged(offered != null);
        if (offered != null) {
            fund.setText(offered.name());
            fund.setTooltip(new Tooltip(offered.name() + "\nHält die Aktien der Branche „" + offered.sector().label() + "“, " + offered.region().label() + "."));
        }
        draw();
    }

    /** How many shares it has and what part of the market they are. */
    private static String about(SectorTree tree, Row row) {
        MarketFacts facts = tree.facts();
        String count = row.stocks().size() == 1 ? "Eine Aktie" : row.stocks().size() + " Aktien";
        if (row.level() == Level.MARKET) return count + " in " + tree.sectors().stream().filter(sector -> sector.sector().isPresent()).count() + " Branchen";
        long known = facts.stocks().stream().filter(stock -> facts.size(stock) > 0).count();
        if (known < SIZES_KNOWN * facts.stocks().size()) return count;
        double all = worth(facts, tree.market().stocks()), own = worth(facts, row.stocks());
        long share = Math.round(own / all * 100);
        return count + ", " + (share < 1 ? "unter 1" : String.valueOf(share)) + " % vom Börsenwert in " + facts.label();
    }

    private static double worth(MarketFacts facts, List<StockFacts> stocks) {
        return stocks.stream().mapToDouble(facts::size).filter(size -> size > 0).sum();
    }

    /** The course and the short lists over the chosen period; the lines of a whole market are worked out in the background. */
    private void draw() {
        SectorTree of = tree;
        Row row = shown;
        if (of == null || row == null) return;
        Range period = range.value();
        int number = ++asked;
        worker.execute(() -> {
            GroupChart.Course course = course(of, row, period.days());
            List<Ranking.Entry> entries = entries(of, row, period.days());
            Platform.runLater(() -> {
                if (number != asked) return;
                chart.show(course);
                // Each of the two lists has at most half of them, so nothing stands in both.
                int count = Math.min(MOST, (entries.size() + 1) / 2);
                best.show(entries.subList(0, count));
                worst.show(entries.reversed().subList(0, Math.min(count, entries.size() - count)));
                arrange();
            });
        });
    }

    static GroupChart.Course course(SectorTree tree, Row row, int sessions) {
        MarketFacts facts = tree.facts();
        double[] own = SectorTree.path(facts, row.stocks(), sessions);
        if (own.length < 2) return new GroupChart.Course(row.name(), "", List.of(), new double[0], new double[0]);
        double[] market = row.level() == Level.MARKET ? new double[0] : SectorTree.path(facts, tree.market().stocks(), own.length - 1);
        // A market that is known for fewer days sets the start for both.
        int length = market.length > 1 ? Math.min(own.length, market.length) : own.length;
        List<LocalDate> days = facts.days(length);
        if (days.size() < length) length = days.size();
        return new GroupChart.Course(row.name(), market.length > 1 ? facts.label() : "", days.subList(days.size() - length, days.size()), last(own, length),
                market.length > 1 ? last(market, length) : new double[0]);
    }

    /** The newest values, in percent since the first of them. */
    private static double[] last(double[] values, int count) {
        double[] part = Arrays.copyOfRange(values, values.length - count, values.length);
        double start = 1 + part[0] / 100;
        for (int i = 0; i < part.length; i++) part[i] = ((1 + part[i] / 100) / start - 1) * 100;
        return part;
    }

    /** The shares of a group, or the sectors of the market, the strongest first. */
    private static List<Ranking.Entry> entries(SectorTree tree, Row row, int sessions) {
        MarketFacts facts = tree.facts();
        List<Row> parts = new ArrayList<>();
        if (row.level() == Level.MARKET) tree.sectors().stream().filter(sector -> sector.sector().isPresent()).forEach(parts::add);
        else shares(row, parts);
        return parts.stream().map(part -> new Ranking.Entry(part.key(), part.name(), facts.average(part.stocks(), sessions, 0)))
                .filter(entry -> !Double.isNaN(entry.change())).sorted(Comparator.comparingDouble(Ranking.Entry::change).reversed()).toList();
    }

    private static void shares(Row row, List<Row> shares) {
        for (Row inside : row.rows()) {
            if (inside.level() == Level.STOCK) shares.add(inside);
            else shares(inside, shares);
        }
    }
}
