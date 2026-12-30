package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Which market a window looks at: the drop-down with the indexes and the user's lists, how current the prices are, and the
 * market's facts. Every window about whole markets uses this one, so the same words mean the same everywhere.
 *
 * <p>A window begins with the market it showed last, a new one with the market chosen last anywhere, the very first one
 * with the market the security in focus belongs to.
 */
public final class MarketChoice implements AutoCloseable {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN);
    /** The name under which windows keep their market. */
    private static final String KEPT = "market";

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final StockDesk desk;
    private final ViewMemory.Window memory;
    private final String purpose;
    private final String owner = "market-" + UUID.randomUUID();
    private final CompactComboBox<StockMarkets.Market> box = new CompactComboBox<>(StockMarkets.Market::label);
    private final ProgressBar progress = new ProgressBar();
    private final Label status = new Label();
    private final HBox standing = new HBox(6, progress, status);
    private final AtomicBoolean telling = new AtomicBoolean();
    private final StockDesk.Listener followed = new StockDesk.Listener() {
        @Override public void changed(String changed) {
            if (changed.equals(market)) tellLater();
        }

        @Override public void progressed(HistoryKeeper.Progress now) {
            if (now.groupId().equals(market)) tellLater();
        }

        @Override public void marketsChanged() {
            work(MarketChoice.this::offer);
        }
    };
    private final ChangeListener<ConnectionController.State> connected = (observable, before, now) -> tellLater();
    private final Subscription chosenElsewhere;
    private Runnable onMarket = () -> { };
    private Runnable onChange = () -> { };
    private volatile String market;
    private boolean updating;
    private boolean closed;

    /**
     * @param prefix  begins the ids of the controls, e.g. "search" for "search-market"
     * @param purpose what the market is chosen for, as the tooltip of the drop-down
     */
    public MarketChoice(DesktopContext context, FxWorkspace workspace, StockDesk desk, ViewMemory.Window memory, String prefix, String purpose) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        this.memory = memory;
        this.purpose = purpose;
        box.setId(prefix + "-market");
        box.setAccessibleText("Markt");
        box.setTooltip(new Tooltip(purpose));
        box.setVisibleRowCount(18);
        box.setCellFactory(view -> new MarketCell());
        box.valueProperty().addListener((observable, before, chosen) -> {
            if (!updating && chosen != null) choose(chosen.id());
        });
        progress.setPrefWidth(60);
        progress.setMaxHeight(6);
        progress.setPrefHeight(6);
        progress.setVisible(false);
        progress.setManaged(false);
        status.getStyleClass().add("caption");
        status.setId(prefix + "-status");
        standing.getStyleClass().add("market-standing");
        standing.setAlignment(Pos.CENTER_RIGHT);
        desk.listen(followed);
        if (context != null && context.connection() != null) context.connection().stateProperty().addListener(connected);
        chosenElsewhere = memory.onChange(() -> Platform.runLater(() -> memory.get(KEPT).filter(this::offered).ifPresent(this::choose)));
    }

    /** The user, another tab of the window or {@link #begin} has chosen another market; {@link #onChange} is not called for that. */
    public void onMarket(Runnable listener) {
        onMarket = listener;
    }

    /** There is a newer state of the market, or its collection has moved on; called on the FX thread. */
    public void onChange(Runnable listener) {
        onChange = listener;
    }

    /** The drop-down. */
    public CompactComboBox<StockMarkets.Market> box() {
        return box;
    }

    /** How current the prices are, or how far their collection has come. */
    public Node standing() {
        return standing;
    }

    /** The market that is shown; null until the first one is known. */
    public String market() {
        return market;
    }

    /** What the user calls the market; empty until the first one is known. */
    public String label() {
        return box.getValue() == null ? "" : box.getValue().label();
    }

    public Optional<MarketFacts> facts() {
        return desk.facts(market);
    }

    // ── Choosing ────────────────────────────────────────────────

    /** Finds out what can be chosen and shows the first market; {@code wanted} is one somebody asked for, or null. */
    public void begin(String wanted) {
        work(() -> {
            // The index files and the product behind the security in focus may have to be read.
            List<StockMarkets.Market> all = desk.markets().all();
            String first = Optional.ofNullable(wanted).or(() -> memory.get(KEPT)).filter(id -> all.stream().anyMatch(one -> one.id().equals(id)))
                    .or(() -> usual(all)).orElse(null);
            Platform.runLater(() -> {
                if (closed) return;
                show(all);
                if (market == null) choose(first);
                stand();
            });
        });
    }

    /** The market the security in focus belongs to; without one the largest there is. */
    private Optional<String> usual(List<StockMarkets.Market> all) {
        return FocusedShare.of(context, workspace).flatMap(share -> desk.markets().of(share.isin())).map(StockMarkets.Market::id)
                .or(() -> all.stream().max(Comparator.comparingInt(one -> one.watchlist() ? 0
                        : desk.markets().group(one.id()).map(group -> group.members().size()).orElse(0))).map(StockMarkets.Market::id));
    }

    private void offer() {
        List<StockMarkets.Market> all = desk.markets().all();
        Platform.runLater(() -> {
            if (closed) return;
            show(all);
            if (market == null && !all.isEmpty()) begin(null);
        });
    }

    private boolean offered(String id) {
        return box.getItems().stream().anyMatch(one -> one.id().equals(id));
    }

    private void show(List<StockMarkets.Market> all) {
        updating = true;
        try {
            if (!box.getItems().equals(all)) box.getItems().setAll(all);
            box.setValue(all.stream().filter(one -> one.id().equals(market)).findFirst().orElse(null));
        } finally {
            updating = false;
        }
    }

    /** Shows this market from now on. */
    public void choose(String next) {
        if (closed || next == null || next.equals(market)) return;
        market = next;
        updating = true;
        try {
            box.setValue(box.getItems().stream().filter(one -> one.id().equals(next)).findFirst().orElse(null));
        } finally {
            updating = false;
        }
        memory.put(KEPT, next);
        desk.show(owner, next);
        stand();
        onMarket.run();
    }

    // ── How current it is ───────────────────────────────────────

    private void tellLater() {
        if (!telling.compareAndSet(false, true)) return;
        Platform.runLater(() -> {
            telling.set(false);
            if (closed) return;
            stand();
            onChange.run();
        });
    }

    private void stand() {
        MarketFacts facts = facts().orElse(null);
        HistoryKeeper.Progress collected = desk.progress(market).orElse(null);
        boolean loading = collected != null && collected.state() == HistoryKeeper.State.LOADING && collected.share() < 0.97;
        progress.setVisible(loading);
        progress.setManaged(loading);
        if (loading) progress.setProgress(collected.share());
        boolean offline = collected != null && collected.state() == HistoryKeeper.State.OFFLINE;
        if (loading) status.setText(collected.current() + " von " + collected.reachable());
        else if (facts != null && facts.session() != null) status.setText(since(facts) + (offline ? ", ohne Verbindung" : ""));
        else status.setText("");
        String about = facts == null || facts.session() == null ? "" : explained(label(), facts, collected);
        status.setTooltip(about.isEmpty() ? null : tip(about));
        // In a narrow window there is no room for the status; it can still be read here.
        box.setTooltip(tip(purpose + (about.isEmpty() ? "" : "\n" + about)));
    }

    /**
     * Says in the window's empty area what it waits for.
     *
     * @return false when nothing has to be waited for: shares of the market are known, and the area is the window's
     */
    public boolean waiting(EmptyState empty) {
        MarketFacts facts = facts().orElse(null);
        if (facts != null && !facts.stocks().isEmpty()) return false;
        boolean online = context == null || context.connection() == null || context.connection().state() == ConnectionController.State.CONNECTED;
        if (online) empty.loading(label().isEmpty() ? "Die Märkte werden geladen …" : "Die Tageskurse werden gelesen: " + label()).action(null, null);
        else empty.show(Icons.PLUG, "Nach der Anmeldung bei comdirect füllt sich das Fenster von selbst.").action("Anmelden", () -> context.connection().connect());
        return true;
    }

    /** Which day the prices are from, e.g. "Schluss gestern" or "Stand 15:42". */
    public static String since(MarketFacts facts) {
        LocalDate session = facts.session();
        String day = BriefingText.session(session, facts.today());
        if (facts.dayOver()) return "Schluss " + day;
        Instant read = facts.readAt().orElse(null);
        return read == null ? "Stand " + day : "Stand " + (day.equals("heute") ? "" : day + ", ") + TIME.format(read.atZone(ZoneId.systemDefault()));
    }

    private static String explained(String name, MarketFacts facts, HistoryKeeper.Progress collected) {
        List<String> lines = new ArrayList<>();
        long current = facts.stocks().stream().filter(facts::current).count();
        lines.add(name + ": " + facts.members() + " Aktien, " + (current == facts.members() ? "alle mit Kursen" : current + " davon mit Kursen") + " vom "
                + DAY.format(facts.session()) + ".");
        facts.readAt().ifPresent(read -> lines.add("Zuletzt gelesen um " + TIME.format(read.atZone(ZoneId.systemDefault())) + " Uhr."));
        if (collected != null && collected.unknown() > 0) {
            lines.add(collected.unknown() == 1 ? "Eine Aktie kennt comdirect nicht." : collected.unknown() + " Aktien kennt comdirect nicht.");
        }
        return String.join("\n", lines);
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(380);
        return tip;
    }

    private void work(Runnable task) {
        try {
            context.worker().execute(task);
        } catch (RejectedExecutionException ending) {
            // The program ends.
        }
    }

    @Override public void close() {
        closed = true;
        chosenElsewhere.close();
        if (context != null && context.connection() != null) context.connection().stateProperty().removeListener(connected);
        desk.forget(followed);
        desk.hide(owner);
    }

    /** An index or a watchlist, told apart by its symbol. */
    private static final class MarketCell extends ListCell<StockMarkets.Market> {
        @Override protected void updateItem(StockMarkets.Market one, boolean none) {
            super.updateItem(one, none);
            setText(none || one == null ? null : one.label());
            setGraphic(none || one == null ? null : Icons.of(one.watchlist() ? Icons.STAR : Icons.INDEX, 13));
        }
    }
}
