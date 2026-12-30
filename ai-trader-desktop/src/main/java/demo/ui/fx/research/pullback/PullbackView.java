package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.CauseSources;
import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackList.Progress;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.MenuDividers;
import demo.ui.fx.ui.OnScreen;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The window "Rücksetzer": the fallen stocks of a market with the reason of each, and beside them everything about the
 * one that is looked at. It is filled as soon as it opens and stays up to date by itself. What the user watches or
 * dismisses is remembered, and after twenty trading days the review shows what became of it.
 */
final class PullbackView extends BorderPane implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(PullbackView.class.getName());
    /** Stands for "what is open now" in the list of markets. */
    private static final String AUTOMATIC = "auto";
    private static final int ROWS = 60;
    /** Below this width the detail stands under the list instead of beside it. */
    private static final double NARROW = 940, LOW = 460;
    private static final double[] SMALLEST = {0, 3, 5, 10, 20};
    /** Rows of the market before stay for so long, so that a quick answer changes the list only once. */
    private static final Duration OLD_ROWS = Duration.millis(250);
    /** Whoever runs through the list with the arrow keys asks for one detail, not for twenty. */
    private static final Duration SOON = Duration.millis(140);
    /** So long somebody has to look at a fall for it to count as seen. */
    private static final Duration SEEN = Duration.seconds(3);
    private static final Duration UNDO = Duration.seconds(8), MINUTE = Duration.seconds(60);
    /** So long after its last movement the mouse still points at a row; then the largest fall may move to the top again. */
    private static final Duration POINTING = Duration.seconds(4);
    /** Whoever looks something up elsewhere for a moment comes back to a list that has gone on. */
    private static final Duration OUT_OF_SIGHT = Duration.seconds(10);
    /** After a rest the rows from before stay at most so long while the prices are read again. */
    private static final Duration RETURNING = Duration.seconds(5);
    /** Stored prices are read by then. Before that nobody knows which fall comes first, and the detail would soon change again. */
    private static final Duration CHOOSING = Duration.seconds(2);
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    /** The fall the detail shows. */
    private record Subject(Instrument instrument, String isin, PullbackSpan span) {
    }

    /**
     * What came of a question about a security.
     *
     * @param fall    null when there is none to look at
     * @param problem why there is none
     * @param later   whether the login brings the answer
     */
    private record Answer(Subject fall, String problem, boolean later) {
    }

    private final PullbackDesk desk;
    private final DesktopContext context;
    private final PullbackRadar radar;
    private final PullbackActions actions;
    private final BankLogin login;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.PULLBACKS.label());

    private final ChoiceMenu<String> universes = new ChoiceMenu<>("Welche Aktien durchsucht werden");
    private final ChoiceMenu<PullbackSpan> spans = new ChoiceMenu<>("Über welchen Zeitraum der Rückgang gemessen wird");
    private final Label marketName = PullbackUi.whole("", "muted"), marketMove = PullbackUi.whole("", "figure");
    private final HBox market = new HBox(5, marketName, marketMove);
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Label note = PullbackUi.text("", "muted");
    private final Hyperlink undo = PullbackUi.link("Rückgängig", this::undo);
    private final Label undone = PullbackUi.text("", "muted");
    private final HBox undoing = new HBox(4, undone, undo);
    private final Hyperlink fresh = PullbackUi.link("", () -> review(true));
    private final ToggleIconButton reviewing = new ToggleIconButton(Icons.CLOCK, "Rückblick: Was aus deinen beobachteten und verworfenen Rücksetzern wurde");

    private final ReasonWords words;
    private final PullbackTable table;
    private final ReviewTable reviews = new ReviewTable(new ReviewTable.Acts() {
        @Override public void open(PullbackMark mark) {
            stock(mark).ifPresent(stock -> actions().open(PanelKind.CHART, stock));
        }

        @Override public ContextMenu menu(PullbackMark mark) {
            return PullbackView.this.menu(mark);
        }
    });
    private final EmptyState empty = new EmptyState(Icons.PULLBACK, "");
    private final StackPane list;
    private final PullbackDetail detail;
    private final SplitPane split = new SplitPane();

    private final PauseTransition blank = new PauseTransition(OLD_ROWS), soon = new PauseTransition(SOON), seen = new PauseTransition(SEEN), forget = new PauseTransition(UNDO), pointing = new PauseTransition(POINTING),
            unseen = new PauseTransition(OUT_OF_SIGHT), returning = new PauseTransition(RETURNING), choosing = new PauseTransition(CHOOSING);
    private final Timeline minute = new Timeline(new KeyFrame(MINUTE, event -> minutePassed()));
    private final List<Subscription> subscriptions = new ArrayList<>();
    /** Null while the window has been out of sight for a while. */
    private Latest<PullbackList> following;
    private Latest<PullbackCase> examining;
    private PullbackUniverse universe;
    private PullbackSpan span;
    /** The newest list of the present choice; null until the radar has said something about it. */
    private PullbackList latest;
    /** An unfinished list that waits while the rows from before a rest are still shown. */
    private PullbackList unfinished;
    private final FirstLook firstLook = new FirstLook();
    private Subject subject;
    /** The security somebody asked about, until its fall is shown or another one is picked; otherwise null. */
    private Instrument asked;
    /** Whether it is still being found out which share that means. */
    private boolean asking;
    /** What the other windows show; it is looked at first when it is among the falls. */
    private volatile String focus = "";
    private Pullback undoable;
    /** Trading day the reviews were read for. */
    private LocalDate reviewedFor;
    private boolean filling, closed;
    /** When the first rows of the present choice came; null while there are none. */
    private Long filledAt;
    private ContextMenu menu;

    PullbackView(PullbackDesk desk, DesktopContext context, FxWorkspace workspace, String panel) {
        this.desk = desk;
        this.context = context;
        radar = desk.radar();
        actions = new PullbackActions(context, workspace, panel);
        login = new BankLogin(context.connection());
        NewsInGerman german = desk.services().findOr(NewsInGerman.class, NewsInGerman.none());
        words = new ReasonWords(german);
        getStyleClass().add("pullback");
        setId("pullback-view");
        table = new PullbackTable(words, new PullbackTable.Acts() {
            @Override public void open(Pullback row) {
                actions.chart(row);
            }

            @Override public void dismiss(Pullback row) {
                mark(row, row.dismissed() ? null : PullbackMark.Kind.DISMISSED);
            }

            @Override public ContextMenu menu(Pullback row) {
                return PullbackView.this.menu(row, null, table().view());
            }
        });
        detail = new PullbackDetail(desk, login, words, reader(), new DetailHead.Acts() {
            @Override public void watch(boolean on) {
                current().ifPresent(row -> mark(row, on ? PullbackMark.Kind.WATCHED : null));
            }

            @Override public void dismiss(boolean on) {
                current().ifPresent(row -> mark(row, on ? PullbackMark.Kind.DISMISSED : null));
            }

            @Override public void span(PullbackSpan wanted) {
                if (subject != null) look(new Subject(subject.instrument(), subject.isin(), wanted));
            }

            @Override public List<MenuItem> menu() {
                return current().map(row -> actions.items(row.stock(), null, PullbackView.this)).orElse(List.of());
            }
        }, new ProductBox.Acts() {
            @Override public void all(Pullback pullback) {
                actions.open(PanelKind.WARRANTS, pullback.stock());
            }

            @Override public void open(Instrument product) {
                actions.open(PanelKind.CHART, product);
            }

            @Override public List<MenuItem> menu(Instrument product, Node owner) {
                return actions.items(product, owner);
            }

            @Override public boolean practises() {
                return actions.practises();
            }

            @Override public void practise(FittingProduct product, Pullback pullback) {
                actions.practise(product, pullback);
            }

            @Override public void fluctuation(Pullback pullback) {
                actions.open(PanelKind.VOLATILITY, pullback.stock());
            }
        });
        detail.setOnMenu((price, event) -> current().ifPresent(row -> show(menu(row, price, detail), event.getScreenX(), event.getScreenY())));

        list = new StackPane(table.view(), reviews.view(), empty);
        list.setMinWidth(0);
        reviews.view().setVisible(false);
        split.setId("pullback-split");
        split.getItems().add(list);
        SplitPane.setResizableWithParent(list, true);
        rememberDivider();
        setTop(toolbar());
        setCenter(split);
        widthProperty().addListener(observable -> turn());
        heightProperty().addListener(observable -> turn());

        table.view().getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> {
            if (filling || after == null) return;
            firstLook.decided();
            pick(after, true);
        });
        // While the user points at the table no row moves; what waited is done as soon as the mouse rests or leaves.
        table.view().hoverProperty().addListener((observable, before, over) -> {
            if (!over) refill();
        });
        // Only what the hand does counts: rows that change under a resting mouse make it enter and leave them as well.
        for (var moved : List.of(MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_PRESSED, ScrollEvent.SCROLL)) {
            table.view().addEventFilter(moved, event -> pointing.playFromStart());
        }
        pointing.setOnFinished(event -> refill());
        table.onVisible(this::wish);
        reviews.view().getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> {
            if (!filling && after != null) look(new Subject(instrument(after.mark()), after.mark().isin(), after.mark().span()));
        });
        blank.setOnFinished(event -> {
            if (latest == null) nothingYet();
        });
        soon.setOnFinished(event -> examine());
        seen.setOnFinished(event -> current().filter(row -> row.mark() == null).ifPresent(row -> radar.mark(row, PullbackMark.Kind.SEEN)));
        forget.setOnFinished(event -> forgetUndo());
        minute.setCycleCount(Animation.INDEFINITE);
        minute.play();
        unseen.setOnFinished(event -> rest());
        returning.setOnFinished(event -> {
            if (unfinished != null) heard(unfinished);
        });
        choosing.setOnFinished(event -> choose());
        // Whoever clicks into the detail or scrolls in it reads what stands there, and a row may be clicked that is chosen already.
        for (var touched : List.of(MouseEvent.MOUSE_PRESSED, ScrollEvent.SCROLL, KeyEvent.KEY_PRESSED)) detail.addEventFilter(touched, event -> firstLook.decided());
        table.view().addEventFilter(MouseEvent.MOUSE_CLICKED, event -> {
            if (subject != null) firstLook.decided();
        });
        subscriptions.add(OnScreen.follow(this, seenNow -> {
            if (seenNow) wake();
            else unseen.playFromStart();
        }));
        unseen.playFromStart();
        subscriptions.add(login.follow(this::connection));
        InstrumentDrag.target(this, transfer -> {
            if (transfer.resolved()) ask(transfer.instrument());
        });
        subscriptions.add(german.onChange(() -> Platform.runLater(() -> {
            if (closed) return;
            table.reword();
            detail.reword();
        })));

        span = desk.files().choices().span();
        follow(desk.universe());
        // Whatever another window asked about comes before the list.
        subscriptions.add(desk.window(asked -> Platform.runLater(() -> {
            if (!closed) ask(asked);
        })));
        readReviews();
    }

    // ---- toolbar

    private Node toolbar() {
        universes.setId("pullback-universe");
        universes.add(AUTOMATIC, "Automatisch").add(PullbackUniverse.MINE.id(), PullbackUniverse.MINE.label());
        for (PullbackUniverse one : PullbackUniverse.all()) {
            if (one.equals(PullbackUniverse.MINE)) continue;
            if (!one.single()) universes.getItems().add(new SeparatorMenuItem());
            universes.add(one.id(), one.label());
            universes.setAvailable(one.id(), desk.markets().offered(one), one.label(), "nicht im Demo-Modus");
        }
        universes.setWanted(desk.files().choices().universe().map(PullbackUniverse::id).orElse(AUTOMATIC));
        universes.setOnChosen(chosen -> {
            desk.files().save(desk.files().choices().with(chosen.equals(AUTOMATIC) ? Optional.empty() : PullbackUniverse.of(chosen)));
            follow(desk.universe());
        });
        spans.setId("pullback-span");
        for (PullbackSpan one : PullbackSpan.values()) spans.add(one, one.label());
        spans.setWanted(desk.files().choices().span());
        spans.setOnChosen(chosen -> {
            desk.files().save(desk.files().choices().with(chosen));
            span = chosen;
            follow(universe);
        });
        market.setAlignment(Pos.CENTER_LEFT);
        market.setMinWidth(HBox.USE_PREF_SIZE);
        busy.setId("pullback-busy");
        busy.setMinSize(14, 14);
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        note.setId("pullback-note");
        undoing.setAlignment(Pos.CENTER_LEFT);
        undo.setId("pullback-undo");
        PullbackUi.show(undoing, false);
        fresh.setId("pullback-fresh");
        AdvisorMay.press(fresh);
        PullbackUi.show(fresh, false);
        reviewing.setId("pullback-review");
        reviewing.setOnAction(event -> review(reviewing.isSelected()));
        AdvisorMay.press(reviewing);
        FitRow row = new FitRow(Ui.GAP);
        row.getStyleClass().add("toolbar");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinHeight(Ui.TOOLBAR_HEIGHT);
        row.setPrefHeight(Ui.TOOLBAR_HEIGHT);
        row.setMaxHeight(Ui.TOOLBAR_HEIGHT);
        note.setMinWidth(0);
        undone.setMinWidth(0);
        row.getChildren().addAll(universes, spans, row.givesWay(market, Ui.GAP), busy, note, undoing, PullbackUi.space(), row.givesWay(fresh, Ui.GAP), reviewing);
        row.shrinks(note);
        return row;
    }

    /** What belongs into the menu of the window. */
    List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        items.add(reviewing.isSelected() ? reviews.columns().menu() : table.columns().menu());
        Menu least = new Menu("Mindestrückgang");
        ToggleGroup group = new ToggleGroup();
        for (double one : SMALLEST) {
            RadioMenuItem item = new RadioMenuItem(one == 0 ? "Alle zeigen" : "ab " + Math.round(one) + " %");
            item.setToggleGroup(group);
            item.setSelected(desk.files().choices().smallest() == one);
            item.setOnAction(event -> {
                desk.files().save(desk.files().choices().withSmallest(one));
                refill();
            });
            least.getItems().add(item);
        }
        items.add(least);
        CheckMenuItem dismissed = new CheckMenuItem("Verworfene zeigen");
        dismissed.setSelected(desk.files().choices().dismissed());
        dismissed.setOnAction(event -> {
            desk.files().save(desk.files().choices().withDismissed(dismissed.isSelected()));
            refill();
        });
        items.add(dismissed);
        items.add(TraderProfilePane.menuItem(desk.services(), this));
        return items;
    }

    // ---- the list

    /** Turns to these stocks over the chosen span. What the user has picked stays in the detail. */
    private void follow(PullbackUniverse wanted) {
        universe = wanted;
        universes.setAvailable(AUTOMATIC, true, "Automatisch: " + desk.open().label(), "");
        title.set(PanelKind.PULLBACKS.label() + " – " + wanted.label());
        latest = null;
        filledAt = null;
        returning.stop();
        choosing.stop();
        blank.playFromStart();
        listen();
    }

    private void listen() {
        if (following != null) following.close();
        unfinished = null;
        PullbackUi.show(busy, !reviewing.isSelected());
        PullbackUi.tip(busy, "Kurse werden gelesen");
        following = Latest.of(this::heard, listener -> radar.follow(universe, span, ROWS, listener));
    }

    /** Nobody has looked for a while. The rows stay as they are, but no prices and reasons are fetched for them any more. */
    private void rest() {
        if (closed || following == null) return;
        following.close();
        following = null;
        minute.stop();
    }

    /** Somebody looks again: what stood there still does, and is replaced as soon as the new list is complete. */
    private void wake() {
        unseen.stop();
        if (closed || following != null) return;
        minute.play();
        minutePassed();
        if (following != null) return;
        if (latest != null && !latest.rows().isEmpty()) returning.playFromStart();
        listen();
        wish(table.visible());
    }

    /** The reasons of the rows on screen are looked for as well, however far down they stand. */
    private void wish(List<Pullback> rows) {
        if (!rows.isEmpty()) radar.wish(universe, span, rows.stream().map(Pullback::isin).toList());
    }

    /** Whether nothing is fetched for the list at the moment. */
    boolean resting() {
        return following == null;
    }

    private void heard(PullbackList told) {
        if (!told.universe().equals(universe) || told.span() != span) return;
        // After a rest the prices are read again. The rows from before say more than the first few of the new ones.
        if (returning.getStatus() == Animation.Status.RUNNING && told.progress().state() == PullbackList.State.LOADING) {
            unfinished = told;
            return;
        }
        returning.stop();
        unfinished = null;
        // The first word is only that the radar has begun: the old rows may stay a moment longer.
        if (latest == null && told.rows().isEmpty() && told.progress().state() == PullbackList.State.LOADING && blank.getStatus() == Animation.Status.RUNNING) return;
        latest = told;
        blank.stop();
        refill();
        state();
        // The first prices after the start, or those of another trading day: more falls may be old enough now.
        if (told.progress().state() != PullbackList.State.LOADING && told.day() != null && !told.day().equals(reviewedFor)) {
            reviewedFor = told.day();
            readReviews();
        }
        if (told.progress().state() != PullbackList.State.LOADING) {
            choose();
        } else if (firstLook.open(told) && !reviewing.isSelected() && !table.view().getItems().isEmpty() && choosing.getStatus() != Animation.Status.RUNNING) {
            choosing.playFromStart();
            // The detail has its place already, so that the rows do not move once it is filled.
            if (subject == null) {
                showDetail();
                detail.wait("Kurse werden gelesen …");
            }
        }
    }

    /** Shows the fall that comes first, unless the user has decided what stands there. */
    private void choose() {
        choosing.stop();
        if (latest == null || reviewing.isSelected()) return;
        firstLook.next(latest, table.view().getItems(), focus, System.nanoTime()).ifPresent(row -> pick(row, false));
        // Not one of the first rows is left, so there is nothing to look at.
        if (subject == null && asked == null && latest.progress().state() != PullbackList.State.LOADING) split.getItems().remove(detail);
    }

    /** What is known, as the user wants to see it. */
    private void refill() {
        if (latest == null || closed) return;
        List<Pullback> rows = PullbackRows.wanted(latest.rows(), desk.files().choices().smallest(), desk.files().choices().dismissed());
        boolean pointed = table.view().isHover() && pointing.getStatus() == Animation.Status.RUNNING;
        boolean hold = PullbackRows.stay(filledAt == null ? null : java.time.Duration.ofNanos(System.nanoTime() - filledAt), pointed, menu != null && menu.isShowing());
        if (filledAt == null && !rows.isEmpty()) filledAt = System.nanoTime();
        filling = true;
        try {
            table.show(rows, hold);
            select();
        } finally {
            filling = false;
        }
        if (!reviewing.isSelected()) placeholder(rows);
    }

    /** The row of the fall the detail shows, if it is in the list; otherwise none. */
    private void select() {
        var selection = table.view().getSelectionModel();
        int at = -1;
        for (int i = 0; subject != null && subject.span() == span && i < table.view().getItems().size(); i++) if (table.view().getItems().get(i).isin().equals(subject.isin())) at = i;
        if (at < 0) selection.clearSelection();
        else if (selection.getSelectedIndex() != at) selection.clearAndSelect(at);
    }

    private void nothingYet() {
        filling = true;
        table.view().getItems().clear();
        filling = false;
        if (!reviewing.isSelected()) cover(empty.loading("Kurse werden gelesen …").reason("").action(null, null));
    }

    private void placeholder(List<Pullback> rows) {
        if (!rows.isEmpty()) {
            cover(null);
            return;
        }
        Progress progress = latest.progress();
        empty.reason("").action(null, null);
        if (!latest.rows().isEmpty()) {
            boolean small = desk.files().choices().smallest() > 0;
            empty.show(Icons.PULLBACK, small ? "Keine Aktie ist um " + Math.round(desk.files().choices().smallest()) + " % oder mehr gefallen." : "Alle gefallenen Aktien hast du schon verworfen.")
                    .action("Alle zeigen", () -> {
                        desk.files().save(small ? desk.files().choices().withSmallest(0) : desk.files().choices().withDismissed(true));
                        refill();
                    });
        } else if (progress.state() == PullbackList.State.LOADING) {
            empty.loading("Kurse werden gelesen …").reason(counted(progress));
        } else if (progress.state() == PullbackList.State.OFFLINE && progress.read() == 0) {
            // Right after the login the radar has yet to say that it goes on.
            if (login.missing()) login.offer(empty, progress.note());
            else empty.loading("Kurse werden gelesen …");
        } else if (progress.read() == 0) {
            empty.show(Icons.PULLBACK, progress.note()).action("Andere Werte", universes::show);
        } else {
            empty.show(Icons.PULLBACK, PullbackRows.none(progress.read(), span, today())).action("Andere Werte", universes::show);
        }
        cover(empty);
    }

    /** Whether the newest prices are from today; on a Sunday they are from Friday. */
    private boolean today() {
        return latest.day() == null || latest.day().equals(LocalDate.ofInstant(desk.clock().instant(), BERLIN));
    }

    /** Somebody logs in or out: whatever waits for the login says so, and goes on with it. */
    private void connection() {
        if (closed) return;
        refill();
        detail.awaited().ifPresent(reason -> {
            if (login.missing()) detail.nothingYet(reason);
            else if (asked != null) ask(asked);
            else {
                detail.wait(subject.instrument().name());
                examine();
            }
        });
    }

    /** Puts a message in place of the rows; null shows the rows. */
    private void cover(EmptyState message) {
        boolean shown = message != null && !reviewing.isSelected();
        empty.setVisible(shown);
        table.view().setVisible(!shown && !reviewing.isSelected());
    }

    /** What the toolbar says about the list. In the review it speaks about the review, whatever the prices do meanwhile. */
    private void state() {
        if (reviewing.isSelected()) return;
        Progress progress = latest.progress();
        PullbackUi.show(busy, !progress.settled());
        PullbackUi.tip(busy, progress.state() == PullbackList.State.LOADING ? counted(progress) : "Gründe werden gesucht: " + progress.searched() + " von " + progress.toSearch());
        // Without prices the sentence stands in place of the rows already.
        note.setText(latest.rows().isEmpty() && progress.read() == 0 ? "" : progress.note());
        PullbackUi.tip(note, note.getText());
        PullbackUi.show(note, !note.getText().isEmpty());
        boolean measured = latest.change() != null && !latest.market().isEmpty();
        marketName.setText(measured ? latest.market() : "");
        PullbackUi.move(marketMove, measured ? latest.change() : null);
        PullbackUi.show(market, measured);
        String fallen = latest.fallen() + " von " + progress.read() + " Aktien sind gefallen" + (latest.day() == null ? "." : ", Kurse vom " + PullbackText.day(latest.day()));
        PullbackUi.tip(marketName, fallen);
        PullbackUi.tip(marketMove, fallen);
        spans.setAvailable(PullbackSpan.TODAY, true, today() ? PullbackSpan.TODAY.label() : "letzter Handelstag", "");
    }

    private static String counted(Progress progress) {
        return progress.members() == 0 ? "Kurse werden gelesen" : "Kurse von " + progress.read() + " der " + progress.members() + " Aktien sind da";
    }

    /** At the opening in New York the list turns to America by itself, unless the user chose something. */
    private void minutePassed() {
        if (universes.wanted().equals(AUTOMATIC) && !desk.universe().equals(universe)) follow(desk.universe());
    }

    // ---- one stock

    private void pick(Pullback row, boolean byUser) {
        asked = null;
        asking = false;
        subject = new Subject(row.stock().instrument(), row.isin(), row.span());
        desk.view(subject.instrument());
        showDetail();
        detail.begin(row);
        if (!byUser) {
            filling = true;
            select();
            filling = false;
            examine();
            return;
        }
        soon.playFromStart();
        seen.playFromStart();
        focus = row.isin();
        actions.follow(row.stock());
    }

    /** A fall that is not picked from the list, or another span of the one that is. */
    private void look(Subject wanted) {
        Optional<Pullback> row = wanted.span() == span && latest != null ? PullbackRows.find(table.view().getItems(), wanted.isin()) : Optional.empty();
        firstLook.decided();
        asked = null;
        asking = false;
        subject = wanted;
        desk.view(wanted.instrument());
        showDetail();
        if (row.isPresent()) detail.begin(row.get());
        else if (detail.shown() == null || !detail.shown().pullback().isin().equals(wanted.isin())) detail.wait(wanted.instrument().name());
        filling = true;
        select();
        filling = false;
        seen.stop();
        examine();
    }

    private void examine() {
        soon.stop();
        if (examining != null) examining.close();
        if (subject == null || closed) return;
        Subject wanted = subject;
        boolean offline = login.missing();
        examining = Latest.of(detail::show, listener -> radar.examine(wanted.instrument(), wanted.span(), listener, reason -> Platform.runLater(() -> {
            if (closed || !wanted.equals(subject)) return;
            // The login came while the radar was still looking without it.
            if (offline && !login.missing()) examine();
            else if (login.missing() && !wanted.isin().isBlank()) detail.nothingYet(reason);
            else detail.nothing(reason);
        })));
    }

    /** "Warum gefallen?" at any security, also at a warrant: then its share is meant. */
    void ask(Instrument instrument) {
        firstLook.decided();
        asked = instrument;
        asking = true;
        if (examining != null) examining.close();
        showDetail();
        detail.wait(instrument.name());
        if (reviewing.isSelected()) review(false);
        boolean online = !login.missing();
        context.worker().execute(() -> {
            Answer found = answer(instrument, online);
            Platform.runLater(() -> {
                // Whoever has asked about another one meanwhile, or picked a row, does not want this one any more.
                if (!closed && asking && asked == instrument) answered(found);
            });
        });
    }

    /** Which fall is meant by a security. Blocking. */
    private Answer answer(Instrument instrument, boolean online) {
        String name = "„" + instrument.name() + "“";
        try {
            ShareFinder.Subject found = ShareFinder.subject(instrument, desk.services(), online);
            if (found.unknown()) return new Answer(null, "Worauf sich " + name + " bezieht, ist " + (online ? "nicht bekannt." : "erst nach der Anmeldung bekannt."), !online);
            if (found.instrument().isIndex()) return new Answer(null, "„" + found.instrument().name() + "“ ist ein Index. Hier geht es um einzelne Aktien.", false);
            Instrument share = DeskMarkets.identified(found.instrument());
            return new Answer(new Subject(share, share.isin().toUpperCase(Locale.ROOT), PullbackSpan.notable(radar.changes(share))), "", false);
        } catch (RuntimeException failed) {
            LOG.log(System.Logger.Level.WARNING, "Rücksetzer: Eine Frage ließ sich nicht beantworten.", failed);
            return new Answer(null, "Zu " + name + " ließ sich gerade nichts herausfinden.", false);
        }
    }

    private void answered(Answer found) {
        asking = false;
        if (found.fall() != null) {
            // A fall that stands in the list is looked at over the span of the list.
            boolean listed = latest != null && PullbackRows.find(table.view().getItems(), found.fall().isin()).isPresent();
            look(listed ? new Subject(found.fall().instrument(), found.fall().isin(), span) : found.fall());
            return;
        }
        subject = null;
        if (!found.later()) detail.nothing(found.problem());
        else if (login.missing()) detail.nothingYet(found.problem());
        // The login came while the answer was on its way.
        else ask(asked);
    }

    /**
     * Another window turned to a security. When it, or the share behind it, has fallen, that fall is looked at here as
     * well; otherwise there is nothing to explain, and what the user reads here stays.
     */
    void selected(Instrument instrument) {
        if (instrument == null || closed) return;
        Instrument meant = DeskMarkets.identified(instrument);
        String isin = meant.isin();
        if (isin.isBlank() || isin.equalsIgnoreCase(focus)) return;
        focus = isin;
        // A question asked here comes before what another window happens to show.
        if (reviewing.isSelected() || asking || subject != null && subject.isin().equalsIgnoreCase(isin)) return;
        Optional<Pullback> row = PullbackRows.find(table.view().getItems(), isin);
        if (row.isPresent()) {
            firstLook.decided();
            pick(row.get(), false);
            return;
        }
        boolean online = !login.missing();
        context.worker().execute(() -> {
            // Whoever runs through a watchlist means the last one.
            if (!isin.equals(focus)) return;
            ShareFinder.Subject found = ShareFinder.subject(meant, desk.services(), online);
            if (found.unknown() || found.instrument().isIndex()) return;
            Instrument share = DeskMarkets.identified(found.instrument());
            Map<PullbackSpan, Double> changes = radar.changes(share);
            PullbackSpan noticed = PullbackSpan.notable(changes);
            if (!noticed.notable(changes.getOrDefault(noticed, 0.0))) return;
            Platform.runLater(() -> {
                if (closed || asking || !isin.equals(focus) || reviewing.isSelected()) return;
                if (subject == null || !subject.isin().equalsIgnoreCase(share.isin())) look(new Subject(share, share.isin().toUpperCase(Locale.ROOT), noticed));
            });
        });
    }

    /** The fall the detail shows, with its present figures. */
    private Optional<Pullback> current() {
        if (subject == null) return Optional.empty();
        PullbackCase found = detail.shown();
        if (found != null && found.pullback().isin().equals(subject.isin())) return Optional.of(found.pullback());
        return subject.span() == span ? PullbackRows.find(table.view().getItems(), subject.isin()) : Optional.empty();
    }

    private static Optional<PullbackStock> stock(PullbackMark mark) {
        return Optional.ofNullable(mark.listing()).map(listing -> new PullbackStock(mark.isin(), mark.name(), instrument(mark), listing, "", mark.market()));
    }

    private static Instrument instrument(PullbackMark mark) {
        return new Instrument(mark.instrumentId(), mark.name(), mark.listing() == null ? "" : mark.listing().venue(), mark.listing() == null ? "" : mark.listing().currency(), mark.isin(), "", null, List.of());
    }

    // ---- remembering

    /** @param kind null takes a mark back */
    private void mark(Pullback row, PullbackMark.Kind kind) {
        seen.stop();
        boolean leaves = kind == PullbackMark.Kind.DISMISSED && !desk.files().choices().dismissed();
        Optional<Pullback> next = leaves && !reviewing.isSelected() ? PullbackRows.beside(table.view().getItems(), row.isin()) : Optional.empty();
        radar.mark(row, kind);
        // Whoever takes a decision back has still seen the fall.
        if (kind == null) radar.mark(row, PullbackMark.Kind.SEEN);
        if (kind == PullbackMark.Kind.DISMISSED) {
            undoable = row;
            undone.setText(row.stock().name() + " verworfen");
            PullbackUi.show(undoing, true);
            forget.playFromStart();
        }
        if (next.isPresent() && subject != null && subject.isin().equals(row.isin())) {
            firstLook.decided();
            pick(next.get(), false);
        }
        if (reviewing.isSelected()) readReviews();
    }

    private void undo() {
        Pullback row = undoable;
        forgetUndo();
        if (row == null) return;
        radar.mark(row, row.mark() == null || row.mark().kind() == PullbackMark.Kind.DISMISSED ? null : row.mark().kind());
        if (row.mark() == null || row.mark().kind() == PullbackMark.Kind.SEEN) radar.mark(row, PullbackMark.Kind.SEEN);
        look(new Subject(row.stock().instrument(), row.isin(), row.span()));
    }

    private void forgetUndo() {
        forget.stop();
        undoable = null;
        PullbackUi.show(undoing, false);
    }

    /** Between the falls of now and what became of the ones the user decided about. */
    private void review(boolean on) {
        reviewing.setSelected(on);
        reviews.view().setVisible(on);
        PullbackUi.show(universes, !on);
        PullbackUi.show(spans, !on);
        PullbackUi.show(fresh, false);
        if (on) {
            forgetUndo();
            cover(null);
            PullbackUi.show(market, false);
            PullbackUi.show(busy, false);
            PullbackUi.show(note, false);
            desk.files().save(desk.files().choices().reviewed(LocalDate.ofInstant(desk.clock().instant(), BERLIN)));
            readReviews();
        } else {
            reviews.view().getSelectionModel().clearSelection();
            if (latest == null) nothingYet();
            else {
                refill();
                state();
                choose();
            }
        }
    }

    private void readReviews() {
        context.worker().execute(() -> {
            List<PullbackReview> found = radar.reviews();
            Platform.runLater(() -> {
                if (!closed) show(found);
            });
        });
    }

    private void show(List<PullbackReview> found) {
        List<PullbackReview> decided = ReviewTable.decided(found);
        filling = true;
        reviews.show(decided);
        filling = false;
        long waiting = ReviewTable.fresh(found, desk.files().choices().reviewed());
        fresh.setText(waiting == 1 ? "1 neuer Rückblick" : waiting + " neue Rückblicke");
        PullbackUi.show(fresh, waiting > 0 && !reviewing.isSelected());
        if (!reviewing.isSelected()) return;
        note.setText(ReviewTable.summary(decided));
        PullbackUi.tip(note, note.getText());
        PullbackUi.show(note, !note.getText().isEmpty());
        boolean none = decided.isEmpty();
        reviews.view().setVisible(!none);
        empty.setVisible(none);
        if (none) empty.show(Icons.CLOCK, "Hier steht, was aus den Rücksetzern wurde, die du beobachtest oder verwirfst. Noch ist keiner dabei.").reason("").action("Zur Liste", () -> review(false));
    }

    // ---- menus and reports

    private ContextMenu menu(Pullback row, BigDecimal price, Node owner) {
        boolean watched = row.mark() != null && row.mark().kind() == PullbackMark.Kind.WATCHED;
        List<MenuItem> items = new ArrayList<>();
        items.add(PullbackActions.item(watched ? "Nicht mehr beobachten" : "Beobachten", () -> mark(row, watched ? null : PullbackMark.Kind.WATCHED)));
        items.add(PullbackActions.item(row.dismissed() ? "Nicht mehr verwerfen" : "Verwerfen", () -> mark(row, row.dismissed() ? null : PullbackMark.Kind.DISMISSED)));
        items.add(new SeparatorMenuItem());
        items.addAll(actions.items(row.stock(), price, owner));
        menu = new ContextMenu(MenuDividers.tidy(items).toArray(MenuItem[]::new));
        menu.setAutoHide(true);
        menu.setOnHidden(event -> refill());
        return menu;
    }

    /** At a fall of weeks ago: what every security offers, and the way out of the review. */
    private ContextMenu menu(PullbackMark mark) {
        List<MenuItem> items = new ArrayList<>();
        items.add(PullbackActions.item("Aus dem Rückblick entfernen", () -> {
            radar.forget(mark);
            readReviews();
        }));
        items.add(new SeparatorMenuItem());
        items.addAll(stock(mark).map(stock -> actions.items(stock, null, reviews.view())).orElseGet(() -> actions.items(instrument(mark), reviews.view())));
        ContextMenu shown = new ContextMenu(MenuDividers.tidy(items).toArray(MenuItem[]::new));
        shown.setAutoHide(true);
        return shown;
    }

    private PullbackActions actions() {
        return actions;
    }

    private void show(ContextMenu shown, double x, double y) {
        shown.show(this, x, y);
    }

    private PullbackTable table() {
        return table;
    }

    private CauseBox.Reader reader() {
        return new CauseBox.Reader() {
            @Override public void text(CauseReport report, Consumer<String> told) {
                context.worker().execute(() -> {
                    String text;
                    try {
                        text = context.articles().load(report.id().substring(CauseSources.BROKER.length())).strip();
                        if (text.isEmpty()) text = "Zu dieser Meldung gibt es keinen Text.";
                    } catch (RuntimeException unavailable) {
                        text = "Der Text ließ sich nicht laden" + (unavailable.getMessage() == null ? "." : ": " + unavailable.getMessage());
                    }
                    String shown = text;
                    Platform.runLater(() -> told.accept(shown));
                });
            }

            @Override public void browse(String url) {
                MarketIntelUi.browse(url);
            }

            @Override public void again() {
                desk.radar().askAgain();
            }
        };
    }

    // ---- where things stand

    /** The detail takes its place once there is something to show in it. */
    private void showDetail() {
        if (split.getItems().contains(detail)) return;
        split.getItems().add(detail);
        turn();
        divide();
    }

    /** List and detail side by side where there is room, else one above the other; a low window has none for that. */
    private void turn() {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        Orientation wanted = getWidth() < NARROW && getHeight() > LOW ? Orientation.VERTICAL : Orientation.HORIZONTAL;
        if (split.getOrientation() == wanted) return;
        split.setOrientation(wanted);
        divide();
    }

    private void divide() {
        PullbackFiles.Choices choices = desk.files().choices();
        split.setDividerPositions(split.getOrientation() == Orientation.VERTICAL ? choices.above() : choices.beside());
    }

    /** Only what the user drags is remembered, not what a smaller window does to the divider. */
    private void rememberDivider() {
        boolean[] dragged = {false};
        split.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> dragged[0] |= event.getTarget() instanceof Node node && divider(node));
        split.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            if (!dragged[0] || split.getDividers().isEmpty()) return;
            dragged[0] = false;
            double at = split.getDividerPositions()[0];
            PullbackFiles.Choices choices = desk.files().choices();
            desk.files().save(split.getOrientation() == Orientation.VERTICAL ? choices.withAbove(at) : choices.withBeside(at));
        });
    }

    private static boolean divider(Node node) {
        for (Node at = node; at != null && !(at instanceof SplitPane); at = at.getParent()) if (at.getStyleClass().contains("split-pane-divider")) return true;
        return false;
    }

    ReadOnlyStringProperty titleProperty() {
        return title.getReadOnlyProperty();
    }

    Presentable presentable() {
        return detail.presentation();
    }

    /** What the user looks at, for the entries another part adds to a menu. */
    Optional<InstrumentActions.Target> target() {
        return current().map(row -> new InstrumentActions.Target(row.stock().instrument(), row.stock().listing(), null, PanelKind.PULLBACKS, this));
    }

    PullbackDetail detail() {
        return detail;
    }

    @Override public void close() {
        closed = true;
        minute.stop();
        for (PauseTransition pause : List.of(blank, soon, seen, forget, pointing, unseen, returning, choosing)) pause.stop();
        if (following != null) following.close();
        if (examining != null) examining.close();
        subscriptions.forEach(Subscription::close);
        detail.close();
        desk.view(null);
    }
}
