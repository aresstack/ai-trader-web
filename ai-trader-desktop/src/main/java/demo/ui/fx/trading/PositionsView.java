package demo.ui.fx.trading;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.position.PositionNote;
import com.aresstack.aitrader.application.trading.position.PositionWatch;
import com.aresstack.aitrader.application.trading.position.PositionWatch.Board;
import com.aresstack.aitrader.application.trading.position.WatchedPosition;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.export.CsvExportDialog;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.export.PrintPages;
import demo.ui.fx.export.PrintPreview;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.InSight;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Everything the user holds, in the depot of the bank and in the practice accounts. What cannot wait stands at the top;
 * every position says in one sentence how it stands, and the button beside it does what helps. A click shows more about
 * it: beside the list, in a narrow window in its place. A double click passes its value on to the windows that go by
 * lists ({@link ListPick}). Nothing is sent from here.
 */
public final class PositionsView extends BorderPane implements AutoCloseable {
    private enum Place { ALL, DEPOT, PRACTICE }

    private static final String NAME = "Positionsüberwachung";
    private static final String PLACE = "positions.place", CHOSEN = "positions.chosen", DIVIDER = "positions.divider";
    /** Below this width there is room for the list or for one position, not for both. */
    private static final double SLIM = 660;

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final WindowMemory memory;
    private final PositionWatch watch;
    /** Whether the watch belongs to this window, because the program has none. */
    private final boolean own;
    private final PositionDeeds deeds;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(NAME);
    private final Hyperlink summary = new Hyperlink();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final ChoiceMenu<Place> place = new ChoiceMenu<>("Welche Positionen zu sehen sind");
    private final VBox cards = new VBox();
    private final Label unknown = TradingUi.muted("Dein Depot bei der Bank ist nicht verbunden.");
    private final ScrollPane list = TradingUi.scroll(new VBox(cards, unknown));
    private final PositionDetail detail;
    private final ScrollPane beside;
    private final SplitPane split = new SplitPane();
    private final EmptyState empty = new EmptyState(Icons.BRIEFCASE, "");
    private final ContextMenu menu = new ContextMenu();
    private final Map<String, PositionCard> known = new HashMap<>();
    private final AtomicReference<Board> arrived = new AtomicReference<>();
    private final ListPick<WatchedPosition> picks;
    private final InSight inSight;
    private final ChangeListener<TradingWorkbench.Asked<String>> wanted = (observable, before, key) -> wanted();
    private Subscription following = () -> { };
    private Board board;
    private List<WatchedPosition> shown = List.of();
    private WatchedPosition clicked;
    /** In a narrow window: what the last click opened, until the mouse is pressed anew. */
    private WatchedPosition opened;
    private String chosen;
    /** In a narrow window: whether one position stands in the place of the list. */
    private boolean inside;
    private Boolean slim;
    private boolean closed;

    public PositionsView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        memory = TradingWorkbench.of(context).windows();
        PositionWatch shared = context.research().find(PositionWatch.class).orElse(null);
        own = shared == null;
        watch = own ? TradingFeature.positions(context) : shared;
        deeds = new PositionDeeds(context, () -> workspace, this::problem);
        detail = new PositionDetail(context, deeds, this::toList);
        beside = TradingUi.scroll(detail);
        beside.setFitToHeight(true);
        beside.addEventFilter(MouseEvent.ANY, this::secondClick);
        picks = ListPick.tiles(this, workspace, () -> shown, held -> InstrumentTransfer.of(held.position().instrument(), held.position().listing()))
                .by(held -> held.position().key());
        chosen = memory.text(CHOSEN, "");
        getStyleClass().add("positions-view");
        setId("positions-view");

        setTop(toolbar());
        cards.setId("positions-list");
        cards.getStyleClass().add("position-cards");
        unknown.getStyleClass().add("positions-unknown");
        list.setMinWidth(0);
        split.setId("positions-split");
        split.getItems().setAll(list, beside);
        SplitPane.setResizableWithParent(list, false);
        split.setDividerPositions(memory.read(DIVIDER, Double.class).orElse(0.42));
        split.getDividers().getFirst().positionProperty().addListener((observable, before, now) -> {
            if (split.getScene() != null && split.getWidth() > 0) memory.keep(DIVIDER, Math.round(now.doubleValue() * 100) / 100.0);
        });
        empty.setId("positions-empty");
        widthProperty().addListener(observable -> turn());

        MenuItem sell = ExportActions.item("Verkaufen …", () -> Optional.ofNullable(clicked).ifPresent(held -> deeds.sell(held, null)));
        menu.getItems().addAll(sell, InstrumentActions.place());
        menu.getItems().addAll(export());
        menu.setOnShowing(event -> sell.setDisable(clicked == null || !deeds.gap(clicked, PositionNote.Step.SELL).isEmpty()));
        InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(clicked).map(WatchedPosition::position)
                .map(held -> new InstrumentActions.Target(held.instrument(), held.listing(), null, PanelKind.POSITIONS, this)));

        show(watch.now());
        TradingWorkbench.of(context).positionAskedProperty().addListener(wanted);
        // Prices are only followed while somebody sees them.
        inSight = new InSight(this, seen -> {
            following.close();
            following = seen ? watch.follow(this::arrived) : () -> { };
        });
    }

    private Toolbar toolbar() {
        summary.setId("positions-summary");
        summary.getStyleClass().add("strategies-verdict");
        summary.setMinWidth(0);
        summary.setTooltip(PlanPriceField.tip("Bei so vielen Positionen solltest du etwas tun oder nachsehen. Klick: zur dringendsten."));
        summary.setOnAction(event -> {
            if (!shown.isEmpty()) choose(shown.getFirst(), true);
        });
        AdvisorMay.press(summary);
        busy.setId("positions-busy");
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        busy.setMinSize(14, 14);
        place.setId("positions-place");
        place.add(Place.ALL, "Alle").add(Place.DEPOT, "Depot").add(Place.PRACTICE, "Übungskonto");
        place.setWanted(memory.read(PLACE, Place.class).orElse(Place.ALL));
        place.setOnChosen(wanted -> {
            memory.keep(PLACE, wanted);
            show(board);
        });
        Toolbar bar = new Toolbar(summary, busy);
        bar.spacer();
        Label mode = TradingUi.modeBadge(context.trading().mode());
        mode.setMinWidth(Region.USE_PREF_SIZE);
        bar.getChildren().addAll(place, mode);
        return bar;
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** What belongs into the menu of the window. */
    public List<MenuItem> options() {
        return export();
    }

    Presentable presentable() {
        return detail.chart().presentation();
    }

    // ── What the watch says ─────────────────────────────────────

    /** Boards come faster than anybody reads; only the newest is painted. */
    private void arrived(Board next) {
        if (arrived.getAndSet(next) == null) Platform.runLater(() -> {
            Board newest = arrived.getAndSet(null);
            if (newest != null && !closed) show(newest);
        });
    }

    private void show(Board next) {
        board = next;
        boolean practising = next.positions().stream().anyMatch(held -> held.position().practising()), bank = next.positions().stream().anyMatch(held -> !held.position().practising());
        visible(place, practising && bank);
        Place wanted = practising && bank ? place.value() : Place.ALL;
        shown = next.positions().stream().filter(held -> wanted == Place.ALL || held.position().practising() == (wanted == Place.PRACTICE)).toList();

        LocalDate today = LocalDate.now(context.trading().environment().clock());
        List<Node> order = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (WatchedPosition held : shown) {
            String key = held.position().key();
            keys.add(key);
            PositionCard card = known.computeIfAbsent(key, fresh -> card());
            // Play money never looks like the real thing; what bears no name lies in the depot.
            card.show(held, today, held.position().practising());
            picks.tile(card, held);
            order.add(card);
        }
        known.keySet().retainAll(keys);
        arrange(order);

        boolean none = shown.isEmpty();
        visible(unknown, next.complete() && !next.depot() && !none);
        visible(busy, !next.complete() && !none);
        summary.setText(next.summary());
        summary.setDisable(none || next.count(PositionNote.Urgency.ACT) + next.count(PositionNote.Urgency.LOOK) == 0);
        if (none) nothing(next);
        paint();
        wanted();
    }

    /** Another part of the program wants one of them to be seen; one that is not known yet is waited for. */
    private void wanted() {
        ObjectProperty<TradingWorkbench.Asked<String>> asked = TradingWorkbench.of(context).positionAskedProperty();
        TradingWorkbench.Asked<String> wish = asked.get();
        WatchedPosition held = wish == null || !wish.desk().same(workspace) ? null : board.find(wish.request()).orElse(null);
        if (held == null) return;
        asked.set(null);
        if (!shown.contains(held)) {
            place.setWanted(Place.ALL);
            memory.keep(PLACE, Place.ALL);
            show(board);
        }
        choose(held, true);
    }

    /** What is new or gone is seen at once; the order only changes while nobody is about to click. */
    private void arrange(List<Node> order) {
        List<Node> now = cards.getChildren();
        if (now.equals(order)) return;
        if (cards.isHover() && new HashSet<>(now).equals(new HashSet<>(order))) return;
        cards.getChildren().setAll(order);
    }

    private void nothing(Board next) {
        if (!next.complete()) {
            empty.loading("Deine Positionen werden gelesen …").action(null, null);
            return;
        }
        empty.show(Icons.BRIEFCASE, next.depot() ? "Du hältst gerade nichts." : "Dein Depot bei der Bank ist noch nicht verbunden.")
                .reason(next.depot() ? "Sobald du etwas kaufst, steht hier, wie es läuft, und wann du etwas tun solltest."
                        : "Nach der Anmeldung stehen deine Positionen von selbst hier. Was du im Übungskonto kaufst, steht sofort hier.");
        empty.action("Handelsideen", workspace == null ? null : () -> workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.IDEAS)));
    }

    // ── One position ────────────────────────────────────────────

    private PositionCard card() {
        PositionCard[] made = new PositionCard[1];
        PositionCard card = new PositionCard(deeds.of(() -> made[0].held()));
        made[0] = card;
        card.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress() || onButton(event)) return;
            card.requestFocus();
            if (event.getClickCount() > 1) return;
            choose(card.held(), true);
            if (Boolean.TRUE.equals(slim)) opened = card.held();
        });
        card.setOnContextMenuRequested(event -> {
            clicked = card.held();
            menu.show(card, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        card.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getTarget() != card) return;
            int step = event.getCode() == KeyCode.DOWN ? 1 : event.getCode() == KeyCode.UP ? -1 : 0;
            if (step != 0) {
                int at = cards.getChildren().indexOf(card) + step;
                if (at >= 0 && at < cards.getChildren().size() && cards.getChildren().get(at) instanceof PositionCard next) {
                    next.requestFocus();
                    if (!Boolean.TRUE.equals(slim)) choose(next.held(), false);
                    reveal(next);
                }
            } else if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                choose(card.held(), true);
                if (event.getCode() == KeyCode.ENTER) picks.pick(card.held());
            } else {
                return;
            }
            event.consume();
        });
        return card;
    }

    private static boolean onButton(MouseEvent event) {
        for (Node at = event.getPickResult().getIntersectedNode(); at != null; at = at.getParent()) if (at instanceof ButtonBase) return true;
        return false;
    }

    /** The first of two clicks put the position in the place of its card, so the second one arrives here; it means the card, not a button that lies there now. */
    private void secondClick(MouseEvent event) {
        boolean pressed = event.getEventType() == MouseEvent.MOUSE_PRESSED, clicked = event.getEventType() == MouseEvent.MOUSE_CLICKED;
        if (pressed && event.getClickCount() == 1) opened = null;
        if (opened == null || event.getButton() != MouseButton.PRIMARY || event.getClickCount() < 2
                || !pressed && !clicked && event.getEventType() != MouseEvent.MOUSE_RELEASED) return;
        event.consume();
        if (clicked && event.getClickCount() == 2) picks.pick(opened);
    }

    /** @param open whether a narrow window goes on to the position */
    private void choose(WatchedPosition held, boolean open) {
        chosen = held.position().key();
        memory.keep(CHOSEN, chosen);
        inside = open;
        paint();
        PositionCard card = known.get(chosen);
        if (card != null) reveal(card);
    }

    private void toList() {
        inside = false;
        paint();
        PositionCard card = known.get(chosen);
        if (card != null) card.requestFocus();
    }

    private void reveal(PositionCard card) {
        double all = list.getContent().getBoundsInLocal().getHeight(), seen = list.getViewportBounds().getHeight();
        if (all <= seen) return;
        double top = card.getBoundsInParent().getMinY(), bottom = card.getBoundsInParent().getMaxY(), at = list.getVvalue() * (all - seen);
        if (top < at) list.setVvalue(top / (all - seen));
        else if (bottom > at + seen) list.setVvalue((bottom - seen) / (all - seen));
    }

    // ── List and detail ─────────────────────────────────────────

    private void turn() {
        if (getWidth() <= 0 || slim != null && slim == getWidth() < SLIM) return;
        slim = getWidth() < SLIM;
        paint();
    }

    private void paint() {
        WatchedPosition now = shown.stream().filter(held -> held.position().key().equals(chosen)).findFirst().orElse(shown.isEmpty() ? null : shown.getFirst());
        if (now == null) {
            inside = false;
            setCenter(empty);
            return;
        }
        boolean narrow = Boolean.TRUE.equals(slim);
        // In a narrow window nothing is chosen while the list is on show, so nothing looks like it.
        for (PositionCard card : known.values()) card.choose(!narrow && card.held().position().key().equals(now.position().key()));
        detail.withBack(narrow);
        if (!narrow || inside) detail.show(now, LocalDate.now(context.trading().environment().clock()), context.trading().environment().clock().getZone());
        if (!narrow) {
            if (split.getItems().size() < 2) {
                double divider = memory.read(DIVIDER, Double.class).orElse(0.42);
                split.getItems().setAll(list, beside);
                split.setDividerPositions(divider);
            }
            setCenter(split);
        } else {
            split.getItems().clear();
            setCenter(inside ? beside : list);
        }
    }

    // ── Everything as a table ───────────────────────────────────

    private List<MenuItem> export() {
        return List.of(ExportActions.item("Als CSV exportieren …", () -> CsvExportDialog.export(ExportActions.window(this), NAME, 0, selection -> PositionWords.table(shown))),
                ExportActions.item("Drucken …", () -> PrintPreview.show(ExportActions.window(this), NAME, area -> PrintPages.table(NAME, PositionWords.table(shown), area))));
    }

    private void problem(String text) {
        if (workspace != null) workspace.reportFailure(text);
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }

    @Override public void close() {
        closed = true;
        TradingWorkbench.of(context).positionAskedProperty().removeListener(wanted);
        inSight.close();
        following.close();
        detail.close();
        deeds.close();
        if (own) watch.close();
    }
}
