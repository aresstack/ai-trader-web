package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.etf.EtfDesk.Compared;
import demo.ui.fx.research.etf.EtfDesk.Comparison;
import demo.ui.fx.research.etf.EtfDesk.Fund;
import demo.ui.fx.research.etf.EtfDesk.Request;
import demo.ui.fx.research.etf.FundFilter.Swap;
import demo.ui.fx.research.screener.FocusedShare;
import demo.ui.fx.research.screener.MarketChoice;
import demo.ui.fx.research.screener.SplitPlaces;
import demo.ui.fx.research.screener.StockInstruments;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Exchange-traded funds by what they invest in, or by what somebody types: a list with what matters about each, and beside it
 * the selected one compared with others, in a chart and in figures. Everything is there when the window opens; prices of an area
 * nobody has looked at yet follow within seconds.
 */
final class EtfView extends BorderPane implements AutoCloseable {
    enum Mode { WIDE, MEDIUM, NARROW }

    private static final double WIDE = 1040, MEDIUM = 740, LOW = 400;
    /** Room for the longest name of an area with its number, for what a list of funds must not be without, and for four funds side by side. */
    private static final double AREAS = 214, FUNDS = 366, COMPARED = 372;
    /** Below this height only the figures of the comparison are left, which say the same as the chart. */
    private static final double CHART = 300;
    /** From so many letters on the broker is asked as well. */
    private static final int LETTERS = 3;
    /** Under these names a window keeps what it shows. */
    private static final String AREA = "etf-area", FUND = "etf-fund", TICKED = "etf-ticked", SPAN = "etf-span", PAYING = "etf-distribution",
            CHARGES = "etf-charges", SIZE = "etf-size", SWAP = "etf-swap", COMPANY = "etf-company", PURCHASE = "etf-purchase";

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final EtfDesk desk;
    private final ViewMemory.Window own;
    private final String owner = "etf-" + UUID.randomUUID();
    private final Lineup lineup = new Lineup();

    private final CompactComboBox<AreaEntry> areas = new CompactComboBox<>(AreaEntry::label);
    private final ListView<AreaEntry> list = new ListView<>();
    private final ChoiceMenu<Distribution> paying = new ChoiceMenu<>("Was mit den Dividenden geschieht");
    private final SearchField search = new SearchField("ETF suchen");
    private final ToggleIconButton narrow = new ToggleIconButton(Icons.FILTER, "Nach Kosten, Größe und Anbieter filtern");
    private final FilterRow filters = new FilterRow();
    private final ProgressBar progress = new ProgressBar();
    private final Label status = new Label();
    private final HBox standing = new HBox(6, progress, status);
    private final FundTable table;
    private final EmptyState empty = new EmptyState(Icons.SEARCH, "");
    private final FundChart chart = new FundChart();
    private final FundCompare compare = new FundCompare();
    private final PurchaseView purchase;
    private final VBox side = new VBox(4, chart, compare);
    private final SplitPane split = new SplitPane();
    private final SplitPlaces places;
    private final FocusedShare focus;
    private final Subscription requests;

    private final PauseTransition picking = new PauseTransition(Duration.millis(250)), beyond = new PauseTransition(Duration.millis(400));
    private final AtomicBoolean telling = new AtomicBoolean();
    private final Runnable heard = this::refreshLater;
    private final ChangeListener<ConnectionController.State> connected = (observable, before, now) -> Platform.runLater(this::reconnected);

    private EtfArea area;
    private FundFilter filter = FundFilter.NONE;
    /** What is searched for; empty while an area is shown. */
    private String text = "";
    /** What the broker has found for it. */
    private List<String> asked = List.of();
    private boolean asking, thorough;
    /** The fund somebody asked for, until it is in the list. */
    private String wanted;
    /** The funds whose whole courses were asked for. */
    private List<String> deepened = List.of();
    private String counted = "";
    private Lineup.Look look;
    private Mode mode;
    private boolean low;
    private boolean updating;
    private boolean closed;

    /** @param panelId the window it is shown in, which keeps its own choices; null without one */
    EtfView(DesktopContext context, FxWorkspace workspace, EtfDesk desk, ViewMemory memory, String panelId) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        own = memory.window(panelId);
        getStyleClass().addAll("market-view", "etf-view");
        table = new FundTable(context, lineup);
        purchase = new PurchaseView(context, desk, this::online);

        List<AreaEntry> entries = AreaEntry.of(desk.areas());
        areas.setId("etf-area");
        areas.setAccessibleText("Bereich");
        areas.setPromptText("Alle Bereiche");
        areas.setVisibleRowCount(24);
        areas.setCellFactory(view -> new AreaEntry.Cell(desk::year));
        areas.getItems().setAll(entries);
        areas.setButtonCell(new ListCell<>() {
            @Override protected void updateItem(AreaEntry entry, boolean none) {
                super.updateItem(entry, none);
                setText(none || entry == null ? areas.getPromptText() : entry.label());
            }
        });
        areas.valueProperty().addListener((observable, before, chosen) -> {
            if (updating) return;
            if (chosen != null && chosen.area() != null) choose(chosen.area());
            else Platform.runLater(this::mark);
        });
        list.setId("etf-areas");
        list.setAccessibleText("Bereiche");
        list.getStyleClass().add("area-list");
        list.setMinWidth(150);
        list.fixedCellSizeProperty().bind(ThemeManager.get().row(24, 21));
        list.setCellFactory(view -> new AreaEntry.Cell(desk::year));
        list.getItems().setAll(entries);
        list.getSelectionModel().selectedIndexProperty().addListener((observable, before, now) -> walk(before.intValue(), now.intValue()));

        paying.setId("etf-paying");
        paying.entries(List.of(new ChoiceMenu.Entry<>(Distribution.UNKNOWN, "Alle ETFs", "", "Mit und ohne Ausschüttung"),
                new ChoiceMenu.Entry<>(Distribution.DISTRIBUTING, "Ausschüttend", "", "Dividenden werden ausgezahlt."),
                new ChoiceMenu.Entry<>(Distribution.ACCUMULATING, "Thesaurierend", "", "Dividenden bleiben im ETF und lassen seinen Kurs steigen.")));
        paying.setOnChosen(next -> filter(filter.paying(next)));
        filters.onChanged(this::filter);
        narrow.setId("etf-filters");
        narrow.setOnAction(event -> {
            // Switched off, the filter is off: nothing that cannot be seen hides a fund.
            if (!narrow.isSelected() && filter.narrowed()) filter(filter.wide());
            showFilters(narrow.isSelected());
        });
        search.textField().setId("etf-search");
        search.textField().setAccessibleText("ETF suchen");
        search.textField().setTooltip(new Tooltip("Name, Index, Anbieter, ISIN oder WKN. Was nicht in der Liste steht, wird bei comdirect gesucht."));
        search.setPrefWidth(190);
        search.setMinWidth(120);
        search.textProperty().addListener((observable, before, now) -> typed());
        search.textField().setOnAction(event -> ask(true));
        search.textField().addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.DOWN) table.requestFocus();
        });
        beyond.setOnFinished(event -> ask(false));
        progress.setPrefSize(60, 6);
        progress.setMaxHeight(6);
        status.getStyleClass().add("caption");
        status.setId("etf-status");
        standing.setAlignment(Pos.CENTER_RIGHT);
        standing.getStyleClass().add("market-standing");

        table.setPlaceholder(empty);
        table.setMinSize(180, 80);
        table.onShown(fund -> {
            lineup.select(fund.isin());
            compare();
        });
        table.onPicked(this::picked);
        table.onOpened(fund -> withInstrument(fund.isin(), instrument -> StockInstruments.chart(instrument.id(), workspace)));
        table.onTicked(fund -> tick(fund.isin(), !lineup.ticked(fund.isin())));
        chart.span().setOnChosen(span -> {
            own.put(SPAN, span.name());
            chart.draw();
        });
        compare.onChosen(this::look);
        compare.onRemoved(isin -> tick(isin, false));
        compare.onCompany(isin -> withInstrument(isin, instrument -> StockInstruments.chart(instrument.id(), workspace)));
        compare.onMenu((isin, node) -> withInstrument(isin, instrument -> menu(instrument, node)));
        compare.append(purchase);
        purchase.onOpened((instrument, listing) -> {
            if (workspace != null) workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, listing));
        });
        purchase.expandedProperty().addListener((observable, before, open) -> {
            own.put(PURCHASE, open ? "open" : null);
            // It folds out below what can be seen: up with it.
            if (open && getScene() != null) Platform.runLater(() -> compare.reveal(purchase));
        });
        VBox.setVgrow(compare, Priority.ALWAYS);
        side.getStyleClass().add("fund-side");
        side.setPadding(new Insets(4, 8, 0, 10));
        side.setMinWidth(220);
        side.heightProperty().addListener((observable, before, height) -> share());

        split.getStyleClass().add("market-split");
        places = new SplitPlaces(split, memory);
        SplitPane.setResizableWithParent(list, false);
        setCenter(split);
        restore();
        arrange(Mode.WIDE, false);
        widthProperty().addListener((observable, before, width) -> fit());
        heightProperty().addListener((observable, before, height) -> fit());

        focus = new FocusedShare(context, workspace, isin -> follow());
        requests = desk.follow(panelId, request -> Platform.runLater(() -> look(request)));
        if (context != null && context.connection() != null) context.connection().stateProperty().addListener(connected);
        desk.listen(heard);
        desk.show(owner, area);
        refresh();
        follow();
    }

    /** What the window showed last. */
    private void restore() {
        List<EtfArea> offered = desk.areas();
        area = own.get(AREA).flatMap(EtfArea::of).filter(offered::contains).orElse(offered.isEmpty() ? null : offered.getFirst());
        wanted = own.own(FUND).orElse(null);
        lineup.tick(own.own(TICKED).stream().flatMap(kept -> Arrays.stream(kept.split(";"))).filter(isin -> desk.find(isin).isPresent()).toList());
        chart.span().setWanted(own.get(SPAN).flatMap(name -> value(Span.values(), name)).orElse(Span.YEAR));
        filter = new FundFilter(own.get(PAYING).flatMap(name -> value(Distribution.values(), name)).orElse(Distribution.UNKNOWN), number(CHARGES), number(SIZE),
                own.get(SWAP).flatMap(name -> value(Swap.values(), name)).orElse(Swap.ANY), own.get(COMPANY).orElse(""));
        paying.setWanted(filter.distribution());
        filters.show(filter);
        narrow.setSelected(filter.narrowed());
        purchase.setExpanded(own.get(PURCHASE).isPresent());
        mark();
    }

    private double number(String name) {
        try {
            return own.get(name).map(Double::parseDouble).orElse(Double.NaN);
        } catch (NumberFormatException unreadable) {
            return Double.NaN;
        }
    }

    private static <T extends Enum<T>> Optional<T> value(T[] values, String name) {
        return Arrays.stream(values).filter(value -> value.name().equals(name)).findFirst();
    }

    // ── Which funds ─────────────────────────────────────────────

    /** Shows the funds of this area from now on. */
    void choose(EtfArea next) {
        beyond.stop();
        area = next;
        own.put(AREA, next.name());
        leaveSearch();
        mark();
        desk.show(owner, next);
        refresh();
    }

    private void leaveSearch() {
        text = "";
        asked = List.of();
        asking = false;
        updating = true;
        search.setText("");
        updating = false;
    }

    /** The headings between the areas are stepped over. */
    private void walk(int before, int now) {
        if (updating || now < 0 || now >= list.getItems().size()) return;
        AreaEntry entry = list.getItems().get(now);
        if (entry.area() != null) {
            choose(entry.area());
            return;
        }
        int next = now < before && now > 0 ? now - 1 : now + 1;
        Platform.runLater(() -> list.getSelectionModel().select(next));
    }

    /** List and drop-down show the area, or none during a search. */
    private void mark() {
        updating = true;
        try {
            AreaEntry entry = text.isEmpty() ? list.getItems().stream().filter(one -> one.area() != null && one.area() == area).findFirst().orElse(null) : null;
            areas.setValue(entry);
            areas.setTooltip(new Tooltip(entry == null ? "Worin der ETF anlegt" : entry.area().meaning()));
            if (entry == null) list.getSelectionModel().clearSelection();
            else list.getSelectionModel().select(entry);
        } finally {
            updating = false;
        }
    }

    private void filter(FundFilter next) {
        filter = next;
        own.put(PAYING, next.distribution() == Distribution.UNKNOWN ? null : next.distribution().name());
        own.put(CHARGES, Double.isNaN(next.charges()) ? null : String.valueOf(next.charges()));
        own.put(SIZE, Double.isNaN(next.size()) ? null : String.valueOf(next.size()));
        own.put(SWAP, next.swap() == Swap.ANY ? null : next.swap().name());
        own.put(COMPANY, next.company().isEmpty() ? null : next.company());
        paying.setWanted(next.distribution());
        filters.show(next);
        refresh();
    }

    private void showFilters(boolean on) {
        narrow.setSelected(on);
        filters.setVisible(on);
        filters.setManaged(on);
    }

    private void typed() {
        String next = search.getText().strip();
        if (updating || next.equals(text)) return;
        text = next;
        asked = List.of();
        asking = false;
        thorough = false;
        beyond.stop();
        mark();
        refresh();
        if (text.length() >= LETTERS && online()) beyond.playFromStart();
    }

    /** Looks beyond the list at the broker; thoroughly also at its public pages, which takes some seconds. */
    private void ask(boolean everywhere) {
        beyond.stop();
        String sought = text;
        if (sought.length() < LETTERS || !online() || asking || everywhere && thorough) return;
        asking = true;
        thorough = everywhere;
        refresh();
        work(() -> {
            List<String> found;
            try {
                found = desk.ask(sought, everywhere);
            } catch (RuntimeException unreachable) {
                found = List.of();
            }
            List<String> isins = found;
            Platform.runLater(() -> {
                if (closed || !sought.equals(text)) return;
                asking = false;
                LinkedHashSet<String> all = new LinkedHashSet<>(asked);
                all.addAll(isins);
                asked = List.copyOf(all);
                refresh();
                if (table.getItems().isEmpty() && !everywhere && desk.bench().pages()) ask(true);
            });
        });
    }

    private List<Fund> funds() {
        if (text.isEmpty()) return area == null ? List.of() : desk.funds(area);
        List<Fund> all = new ArrayList<>(desk.search(text));
        for (String isin : asked) if (all.stream().noneMatch(fund -> fund.isin().equals(isin))) desk.find(isin).ifPresent(all::add);
        return all;
    }

    // ── What is shown ───────────────────────────────────────────

    private void refreshLater() {
        if (!telling.compareAndSet(false, true)) return;
        Platform.runLater(() -> {
            telling.set(false);
            refresh();
        });
    }

    private void refresh() {
        if (closed) return;
        List<Fund> all = funds(), fitting = all.stream().filter(filter::fits).toList();
        filters.companies(all);
        String asks = wanted;
        if (asks != null && fitting.stream().anyMatch(fund -> fund.isin().equals(asks))) wanted = null;
        table.show(fitting, asks);
        lineup.show(fitting.stream().map(Fund::about).toList(), table.selected().map(Fund::isin).orElse(null));
        say(all, fitting);
        stand();
        compare();
        years();
        if (!text.isEmpty()) desk.need(fitting);
    }

    /** What the area of the list says while there is nothing in it. */
    private void say(List<Fund> all, List<Fund> fitting) {
        if (!fitting.isEmpty()) return;
        if (!all.isEmpty()) empty.show(Icons.FILTER, "Kein ETF passt zu den Filtern.").action("Zurücksetzen", () -> {
            filter(FundFilter.NONE);
            showFilters(false);
        });
        else if (asking) empty.loading("Wird bei comdirect gesucht …").action(null, null);
        else if (!text.isEmpty() && !online()) empty.show(Icons.SEARCH, "Nicht in der Liste. Nach der Anmeldung wird auch bei comdirect gesucht.").action("Anmelden", this::connect);
        else empty.show(Icons.SEARCH, text.length() < LETTERS && !text.isEmpty() ? "" : "Kein ETF gefunden.").action(null, null);
    }

    /** Lays the selected fund beside the others that are ticked or suggested. */
    private void compare() {
        List<String> isins = lineup.funds();
        Comparison next = desk.compare(isins);
        boolean drawn = next.funds().stream().anyMatch(one -> !one.course().isEmpty());
        if (!drawn) waiting(next.funds());
        // News about any fund lead here; what somebody is reading off is only drawn anew when it has changed.
        if (!next.funds().equals(compare.shown().funds()) || !lineup.look().equals(look)) {
            look = lineup.look();
            chart.show(next.funds(), lineup::colour);
            compare.show(next, lineup);
            side.setVisible(!next.funds().isEmpty());
        }
        purchase.show(next.find(lineup.selected()).map(Compared::fund).orElse(null));
        table.marks();
        if (!isins.equals(deepened)) {
            deepened = isins;
            desk.deepen(isins);
        }
    }

    private void waiting(List<Compared> funds) {
        boolean loading = desk.progress(shownArea()).map(HistoryKeeper.Progress::state).filter(state -> state == HistoryKeeper.State.READY).isEmpty();
        if (!online()) chart.empty().show(Icons.PLUG, "Nach der Anmeldung stehen hier die Kurse.").action("Anmelden", this::connect);
        else if (loading) chart.empty().loading("Kurse werden gelesen …").action(null, null);
        else chart.empty().show(Icons.LINE_CHART, funds.size() > 1 ? "comdirect hat keine Kurse für diese ETFs." : "comdirect hat keine Kurse für diesen ETF.").action(null, null);
    }

    /** The area whose prices matter now: during a search that of the selected fund. */
    private EtfArea shownArea() {
        return text.isEmpty() ? area : desk.find(lineup.selected()).map(fund -> fund.about().area()).orElse(area);
    }

    private void stand() {
        EtfArea now = shownArea();
        HistoryKeeper.Progress read = desk.progress(now).orElse(null);
        MarketFacts prices = desk.prices(now).orElse(null);
        boolean loading = read != null && read.state() == HistoryKeeper.State.LOADING && read.share() < 0.97;
        progress.setVisible(loading);
        progress.setManaged(loading);
        if (loading) progress.setProgress(read.share());
        boolean offline = read != null && read.state() == HistoryKeeper.State.OFFLINE;
        status.setText(loading ? read.current() + " von " + read.reachable()
                : prices == null || prices.session() == null ? "" : MarketChoice.since(prices) + (offline ? ", ohne Verbindung" : ""));
    }

    /** The numbers behind the areas are drawn again only when one of them reads differently. */
    private void years() {
        String now = desk.areas().stream().map(one -> Optional.ofNullable(desk.year(one)).map(year -> String.valueOf(Math.round(year.change()))).orElse("-")).toList().toString();
        if (now.equals(counted)) return;
        counted = now;
        list.refresh();
    }

    private void reconnected() {
        if (closed) return;
        deepened = List.of();
        refresh();
        purchase.read();
        if (online() && table.getItems().isEmpty() && text.length() >= LETTERS) ask(false);
    }

    private boolean online() {
        return context == null || context.connection() == null || context.connection().state() == ConnectionController.State.CONNECTED;
    }

    private void connect() {
        context.connection().connect();
    }

    // ── What the user picks ─────────────────────────────────────

    /** The user has selected a fund: it is what all linked windows show from now on. */
    private void picked(Fund fund) {
        own.keep(FUND, fund.isin());
        picking.stop();
        picking.setOnFinished(event -> withInstrument(fund.isin(), instrument -> StockInstruments.select(instrument.id(), workspace)));
        picking.playFromStart();
    }

    void tick(String isin, boolean on) {
        if (!lineup.tick(isin, on)) return;
        own.keep(TICKED, lineup.ticked().isEmpty() ? null : String.join(";", lineup.ticked()));
        compare();
    }

    /** A security that is known by its ISIN alone; the broker may have to be asked. */
    private void withInstrument(String isin, Consumer<Instrument> then) {
        work(() -> {
            Optional<Instrument> found;
            try {
                found = desk.instrument(isin);
            } catch (RuntimeException unreachable) {
                found = Optional.empty();
            }
            found.ifPresent(instrument -> Platform.runLater(() -> {
                if (!closed) then.accept(instrument);
            }));
        });
    }

    private void menu(Instrument instrument, Node node) {
        if (context == null || context.research() == null || node.getScene() == null) return;
        var at = node.localToScreen(0, node.getLayoutBounds().getHeight() + 2);
        InstrumentActions.show(context.research(), new InstrumentActions.Target(instrument, null, null, PanelKind.ETF_SCREENER, node), at.getX(), at.getY());
    }

    /** An ETF somebody has picked in another window is shown here among its like; anything else changes nothing. */
    private void follow() {
        Instrument instrument = (workspace == null ? Optional.<Selection>empty() : workspace.focusSelection()).map(Selection::instrument).orElse(null);
        if (instrument == null || instrument.isin().isEmpty() || instrument.isin().equals(lineup.selected())) return;
        work(() -> {
            if (desk.adopt(instrument)) Platform.runLater(() -> {
                if (!closed) look(instrument.isin());
            });
        });
    }

    /** What another window or an advisor wants to see here. */
    void look(Request request) {
        if (closed) return;
        if (!request.isins().isEmpty()) {
            lineup.tick(request.isins().size() < 2 ? List.of() : request.isins());
            own.keep(TICKED, lineup.ticked().isEmpty() ? null : String.join(";", lineup.ticked()));
            look(request.isins().getFirst());
            compare();
        } else if (request.area() != null) {
            choose(request.area());
        }
    }

    /** Selects a fund, in its area when it is not in the list at the moment. */
    void look(String isin) {
        Fund fund = desk.find(isin).orElse(null);
        if (fund == null || isin.equals(lineup.selected())) return;
        wanted = isin;
        own.keep(FUND, isin);
        if (!filter.fits(fund)) {
            filter(FundFilter.NONE);
            showFilters(false);
        }
        if (funds().stream().anyMatch(one -> one.isin().equals(isin))) {
            refresh();
            return;
        }
        EtfArea home = desk.area(fund.about()).orElse(null);
        if (home != null && desk.funds(home).stream().anyMatch(one -> one.isin().equals(isin))) choose(home);
        else search.setText(fund.about().shortName());
    }

    /** Entries for the menu of the window. */
    List<MenuItem> options() {
        MenuItem clear = new MenuItem("Auswahl zum Vergleich aufheben");
        clear.setDisable(lineup.ticked().isEmpty());
        clear.setOnAction(event -> List.copyOf(lineup.ticked()).forEach(isin -> tick(isin, false)));
        return List.of(clear, table.columns().menu());
    }

    // ── Room ────────────────────────────────────────────────────

    private void fit() {
        double width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        Mode next = width >= WIDE ? Mode.WIDE : width >= MEDIUM ? Mode.MEDIUM : Mode.NARROW;
        boolean tight = next == Mode.NARROW && height < LOW;
        if (next != mode || tight != low) arrange(next, tight);
        else places.resized();
    }

    private void arrange(Mode next, boolean tight) {
        mode = next;
        low = tight;
        // A control stands in one place only: out of the old bar first.
        for (Node node : List.of(areas, paying, search, narrow, standing, filters)) if (node.getParent() instanceof Pane parent) parent.getChildren().remove(node);
        FitRow bar = new FitRow(6);
        bar.setAlignment(Pos.CENTER_LEFT);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        if (next != Mode.WIDE) bar.getChildren().add(areas);
        HBox.setHgrow(search, next == Mode.NARROW ? Priority.ALWAYS : Priority.NEVER);
        bar.getChildren().addAll(paying, search, narrow);
        if (next != Mode.NARROW) bar.getChildren().addAll(gap, bar.givesWay(standing, 6));
        VBox top = new VBox(4, bar, filters);
        top.getStyleClass().add("market-bar");
        top.setPadding(new Insets(4, 6, 4, 6));
        setTop(top);
        showFilters(narrow.isSelected());
        split.getItems().clear();
        split.setOrientation(next == Mode.NARROW ? Orientation.VERTICAL : Orientation.HORIZONTAL);
        switch (next) {
            case WIDE -> split.getItems().setAll(list, table, side);
            case MEDIUM -> split.getItems().setAll(table, side);
            case NARROW -> {
                if (tight) split.getItems().setAll(table);
                else split.getItems().setAll(table, side);
            }
        }
        places.arranged("etf-" + next.name().toLowerCase(Locale.ROOT), this::usual);
    }

    /** The areas get what their names need, the funds what their usual columns need, the comparison all the rest. */
    private double[] usual() {
        return switch (mode) {
            case WIDE -> {
                double all = Math.max(getWidth(), WIDE), left = AREAS / all;
                yield new double[] {left, left + Math.max(0.36, Math.min(0.42, 540 / all))};
            }
            case MEDIUM -> {
                double all = Math.max(getWidth(), MEDIUM);
                yield new double[] {Math.max(FUNDS / all, Math.min(0.54, 1 - COMPARED / all))};
            }
            case NARROW -> low ? new double[0] : new double[] {0.45};
        };
    }

    /** The chart gets two fifths of the height; where that is too little, the figures have all of it. */
    private void share() {
        double height = side.getHeight();
        boolean drawn = height >= CHART;
        chart.setVisible(drawn);
        chart.setManaged(drawn);
        double high = Math.max(140, Math.min(340, Math.floor(height * 0.4)));
        chart.setMinHeight(high);
        chart.setPrefHeight(high);
    }

    // ── For the window around it, and tests ─────────────────────

    FundTable table() {
        return table;
    }

    FundChart chart() {
        return chart;
    }

    FundCompare comparison() {
        return compare;
    }

    PurchaseView purchase() {
        return purchase;
    }

    ListView<AreaEntry> list() {
        return list;
    }

    CompactComboBox<AreaEntry> areas() {
        return areas;
    }

    SearchField search() {
        return search;
    }

    FilterRow filters() {
        return filters;
    }

    ToggleIconButton narrow() {
        return narrow;
    }

    Lineup lineup() {
        return lineup;
    }

    EmptyState empty() {
        return empty;
    }

    EtfArea area() {
        return area;
    }

    Mode mode() {
        return mode;
    }

    /** Whether what the window is about is still on its way. */
    boolean loading() {
        return asking || !table.getItems().isEmpty() && chart.lines().isEmpty() && online()
                && desk.progress(shownArea()).map(HistoryKeeper.Progress::state).filter(state -> state == HistoryKeeper.State.READY).isEmpty();
    }

    private void work(Runnable task) {
        try {
            if (context == null) task.run();
            else context.worker().execute(task);
        } catch (RejectedExecutionException ending) {
            // The program ends.
        }
    }

    @Override public void close() {
        closed = true;
        picking.stop();
        beyond.stop();
        desk.forget(heard);
        desk.hide(owner);
        requests.close();
        focus.close();
        purchase.close();
        if (context != null && context.connection() != null) context.connection().stateProperty().removeListener(connected);
    }
}
