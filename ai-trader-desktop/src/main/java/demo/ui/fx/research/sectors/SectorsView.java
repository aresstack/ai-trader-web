package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Row;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.screener.FocusedShare;
import demo.ui.fx.research.screener.MarketChoice;
import demo.ui.fx.research.screener.SplitPlaces;
import demo.ui.fx.research.screener.StockChart.Range;
import demo.ui.fx.research.screener.StockDetail;
import demo.ui.fx.research.screener.StockInstruments;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TreeTableRow;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The sectors of a market: which are stronger than the market and which weaker, over a day, a week, a month and a quarter.
 * Beside the list stands the course of the selected sector against the market, or the chart of the selected share. All of it
 * is computed from the stored daily prices, so it is there when the window opens.
 */
final class SectorsView extends BorderPane implements AutoCloseable {
    private static final double WIDE = 760, LOW = 380;
    /** Under this name every window keeps the row it shows. */
    private static final String ROW = "sector", RANGE = "sector-range";

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final SectorDesk desk;
    private final ViewMemory.Window own;
    private final MarketChoice choice;
    private final FocusedShare focus;
    private final SectorTable table = new SectorTable();
    private final GroupDetail group;
    private final PeriodTable compared = new PeriodTable();
    private final StockDetail stock;
    private final StackPane detail = new StackPane();
    private final EmptyState empty = new EmptyState(Icons.SECTOR, "");
    private final SplitPane split = new SplitPane();
    private final SplitPlaces places;
    private final PauseTransition picking = new PauseTransition(Duration.millis(250));
    private final Subscription requests;

    private SectorTree tree;
    /** The row somebody asked for, until its market is there. */
    private String wanted;
    private Boolean wide;
    private boolean low;
    private int asked;
    private boolean closed;

    /** @param panelId the window it is shown in, which keeps its own market and row; null without one */
    SectorsView(DesktopContext context, FxWorkspace workspace, SectorDesk desk, ViewMemory memory, String panelId) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        own = memory.window(panelId);
        getStyleClass().addAll("market-view", "sectors-view");
        group = new GroupDetail(desk, context.worker(), this::pick);
        stock = new StockDetail(context, PanelKind.SECTORS, "sector-stock", memory, compared);
        choice = new MarketChoice(context, workspace, desk.stocks(), own, "sectors", "Markt, dessen Branchen verglichen werden");
        choice.onMarket(this::refresh);
        choice.onChange(this::refresh);
        focus = new FocusedShare(context, workspace, isin -> follow());

        group.range().setWanted(Range.of(memory.get(RANGE).orElse(Range.QUARTER.name())));
        group.onRange(range -> memory.put(RANGE, range.name()));
        group.onFund(fund -> withFund(fund, instrument -> StockInstruments.chart(instrument.id(), workspace)));
        group.onFundMenu((fund, node) -> withFund(fund, instrument -> menu(instrument, node)));
        detail.getChildren().addAll(group, stock);
        detail.setMinWidth(200);
        detail.setVisible(false);
        table.setPlaceholder(empty);
        table.setMinSize(160, 80);
        table.onShown(this::shown);
        table.onPicked(this::picked);
        table.onOpened(share -> StockInstruments.chart(share, workspace));
        table.dress(this::dress);
        stock.onOpened(share -> StockInstruments.chart(share, workspace));

        split.getStyleClass().add("market-split");
        places = new SplitPlaces(split, memory);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        FitRow bar = new FitRow(6);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("market-bar");
        bar.setPadding(new Insets(4, 6, 4, 6));
        bar.getChildren().addAll(choice.box(), gap, bar.givesWay(choice.standing(), 6));
        setTop(bar);
        setCenter(split);
        arrange(true, false);
        widthProperty().addListener((observable, before, width) -> fit());
        heightProperty().addListener((observable, before, height) -> fit());

        choice.waiting(empty);
        requests = desk.follow(panelId, this::look);
        choice.begin(null);
    }

    // ── What is shown ───────────────────────────────────────────

    /** Shows this row of this market, e.g. the sector somebody typed into the search of the program. */
    void look(SectorDesk.Request request) {
        wanted = request.key();
        if (request.market() != null && !request.market().equals(choice.market())) {
            choice.begin(request.market());
            choice.choose(request.market());
        } else if (tree != null) show(tree);
    }

    private void refresh() {
        if (closed) return;
        boolean waiting = choice.waiting(empty);
        MarketFacts facts = choice.facts().orElse(null);
        int number = ++asked;
        if (waiting || facts == null) {
            // The rows of another market must not stand under this one's name.
            if (tree != null && !tree.facts().code().equals(choice.market())) show(null);
            return;
        }
        CompletableFuture<SectorTree> next = desk.tree(facts);
        if (next.isDone() && !next.isCompletedExceptionally()) show(next.join());
        else next.thenAccept(found -> Platform.runLater(() -> {
            if (!closed && number == asked) show(found);
        }));
    }

    private void show(SectorTree next) {
        boolean other = tree == null || next == null || !tree.facts().code().equals(next.facts().code());
        Row before = table.selected().orElse(null);
        tree = next;
        table.show(next);
        detail.setVisible(next != null);
        if (next == null || !other && wanted == null && table.selected().isPresent()) return;
        String first = first(next, before);
        wanted = null;
        if (first != null) table.select(first, true);
    }

    /** What was asked for, else what the window showed before, else the sector of the share in focus, else the strongest. */
    private String first(SectorTree in, Row before) {
        Stream<String> shown = before == null ? own.own(ROW).stream() : Stream.concat(Stream.of(before.key()), before.sector().map(Sector::name).stream());
        Stream<String> home = in.find(focus.isin()).flatMap(Row::sector).map(Sector::name).stream();
        return Stream.of(Stream.ofNullable(wanted), shown, home).flatMap(keys -> keys)
                .flatMap(key -> key.contains("/") ? Stream.of(key, key.substring(0, key.indexOf('/'))) : Stream.of(key))
                .filter(key -> key.isEmpty() || in.find(key).isPresent()).findFirst()
                .orElseGet(() -> table.strongest().map(Row::key).orElse(null));
    }

    private void shown(Row row) {
        boolean share = row.level() == Level.STOCK;
        for (Node one : List.of(group, stock)) one.setVisible(one == stock == share);
        if (share) {
            stock.show(tree.facts(), row.stock().orElseThrow(), null);
            compared.show(above(row), row);
        } else {
            group.show(tree, row, tree.find(focus.isin()).orElse(null));
        }
    }

    /** The row and everything it is part of, up to the market. */
    private List<Row> above(Row row) {
        List<Row> rows = new ArrayList<>();
        for (Row one = row; one != null; one = tree.parent(one).orElse(null)) rows.add(one);
        rows.add(tree.market());
        return rows;
    }

    /** Another security has the focus: its sector is shown, unless what is shown contains it already. */
    private void follow() {
        Row share = tree == null ? null : tree.find(focus.isin()).orElse(null);
        Row now = table.selected().orElse(null);
        if (share == null || now == null) return;
        boolean inside = now.level() != Level.MARKET && now.stocks().contains(share.stock().orElseThrow());
        if (inside) shown(now);
        else share.sector().ifPresent(sector -> table.select(sector.name(), true));
    }

    // ── What the user picks ─────────────────────────────────────

    /** The user has selected a row: a share is what all linked windows show from now on. */
    private void picked(Row row) {
        own.keep(ROW, row.key());
        picking.stop();
        row.stock().ifPresent(share -> {
            picking.setOnFinished(event -> StockInstruments.select(share, workspace));
            picking.playFromStart();
        });
    }

    /** A share or a sector in one of the short lists. */
    private void pick(String key) {
        if (table.select(key, true)) table.selected().ifPresent(this::picked);
    }

    private void withFund(SectorFunds.Fund fund, Consumer<Instrument> then) {
        group.note("");
        desk.instrument(fund).handle((found, failure) -> found == null ? Optional.<Instrument>empty() : found).thenAccept(found -> Platform.runLater(() -> {
            if (closed || !fund.equals(group.fund())) return;
            boolean online = context.connection() == null || context.connection().state() == ConnectionController.State.CONNECTED;
            if (found.isPresent()) then.accept(found.get());
            else group.note(online ? "Bei comdirect nicht gefunden" : "Erst nach der Anmeldung");
        }));
    }

    private void menu(Instrument instrument, Node node) {
        if (context.research() == null || node.getScene() == null) return;
        var at = node.localToScreen(0, node.getLayoutBounds().getHeight() + 2);
        InstrumentActions.show(context.research(), new InstrumentActions.Target(instrument, null, null, PanelKind.SECTORS, node), at.getX(), at.getY());
    }

    private void dress(TreeTableRow<Row> row) {
        ContextMenu menu = new ContextMenu(new MenuItem("…"));
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> menu.getItems().setAll(row.getItem() == null ? List.of() : actions(row.getItem())));
        InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(row.getItem()).flatMap(Row::stock)
                .map(share -> StockInstruments.target(share, PanelKind.SECTORS, row)));
        row.contextMenuProperty().bind(javafx.beans.binding.Bindings.when(row.emptyProperty()).then((ContextMenu) null).otherwise(menu));
    }

    /** What can be done with a row beyond what is possible with every security. */
    private List<MenuItem> actions(Row row) {
        List<MenuItem> items = new ArrayList<>();
        if (row.level() == Level.STOCK) {
            MenuItem chart = new MenuItem("Chart öffnen");
            chart.setOnAction(event -> row.stock().ifPresent(share -> StockInstruments.chart(share, workspace)));
            items.add(chart);
        }
        MenuItem map = new MenuItem("Auf der Marktkarte zeigen");
        map.setOnAction(event -> desk.open(PanelKind.MARKET_MAP, new SectorDesk.Request(choice.market(), row.key())));
        items.add(map);
        if (row.level() != Level.STOCK) desk.fund(row).ifPresent(fund -> {
            MenuItem chart = new MenuItem("ETF: " + fund.name());
            chart.setOnAction(event -> {
                table.select(row.key(), false);
                withFund(fund, instrument -> StockInstruments.chart(instrument.id(), workspace));
            });
            items.add(chart);
        });
        return items;
    }

    /** Entries for the menu of the window. */
    List<MenuItem> options() {
        MenuItem close = new MenuItem("Alle Branchen zuklappen");
        close.setDisable(!table.opened());
        close.setOnAction(event -> table.collapse());
        return List.of(close, table.columns().menu());
    }

    // ── Room ────────────────────────────────────────────────────

    private void fit() {
        double width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        boolean across = width >= WIDE, tight = !across && height < LOW;
        if (!Objects.equals(across, wide) || tight != low) arrange(across, tight);
        else places.resized();
    }

    private void arrange(boolean across, boolean tight) {
        wide = across;
        low = tight;
        split.setOrientation(across ? Orientation.HORIZONTAL : Orientation.VERTICAL);
        if (tight) split.getItems().setAll(table);
        else split.getItems().setAll(table, detail);
        places.arranged(across ? "sectors-wide" : "sectors-narrow", this::usual);
    }

    /** The list gets what its columns need, the chart all the rest. */
    private double[] usual() {
        if (low) return new double[0];
        return new double[] {wide ? Math.max(0.52, Math.min(0.58, 1000 / Math.max(getWidth(), WIDE))) : 0.52};
    }

    // ── For the window around it, and tests ─────────────────────

    SectorTable table() {
        return table;
    }

    GroupDetail group() {
        return group;
    }

    StockDetail stock() {
        return stock;
    }

    PeriodTable compared() {
        return compared;
    }

    MarketChoice choice() {
        return choice;
    }

    SectorTree tree() {
        return tree;
    }

    boolean loading() {
        return tree == null || !tree.facts().code().equals(choice.market());
    }

    @Override public void close() {
        closed = true;
        picking.stop();
        requests.close();
        focus.close();
        choice.close();
        stock.close();
    }
}
