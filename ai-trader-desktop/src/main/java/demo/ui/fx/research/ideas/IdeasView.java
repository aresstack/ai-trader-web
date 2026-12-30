package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * "Was könnte ich gerade kaufen oder verkaufen?": on the left what suggests itself, what to do with what one has and
 * what to watch, on the right everything about the chosen line. The ideas are worked out in the background by
 * {@link IdeasDesk}; what was there stays until the new ones are.
 */
final class IdeasView extends BorderPane implements AutoCloseable {
    /** Below this width the list and the chosen idea stand one above the other. */
    private static final double NARROW = 720, LOW = 460;
    private static final double LIST_SHARE = 0.44;
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private final DesktopContext context;
    private final IdeasDesk desk;
    private final TradeIdeas ideas;
    private final Clock clock;
    private final IdeaActions actions;
    private final Courses courses;
    private final IdeaList list;
    private final IdeaDetail detail;
    private final SplitPane split = new SplitPane();
    private final Label state = IdeaList.label("", "muted");
    private final ProgressIndicator busy = new ProgressIndicator();
    private final IconButton again = new IconButton(Icons.REFRESH, "Neu rechnen");
    private final EmptyState waiting = new EmptyState(Icons.BULB, "Noch keine Ideen.");
    private final List<Runnable> closing = new ArrayList<>();
    private final ChangeListener<String> wanted = (observable, before, now) -> {
        if (!now.isEmpty()) choose(now);
    };
    private IdeaBoard board = IdeaBoard.empty();
    private IdeaEntry aside;
    private Optional<Predicate<BoardLine>> looking = Optional.empty();
    private final AtomicBoolean told = new AtomicBoolean();
    private boolean closed;

    IdeasView(DesktopContext context, FxWorkspace workspace, IdeasDesk desk, Clock clock) {
        this.context = context;
        this.desk = desk;
        this.clock = clock;
        ideas = desk.ideas();
        actions = new IdeaActions(context, workspace, desk);
        courses = new Courses(desk.shares()::series);
        getStyleClass().add("ideas");
        setId("ideas-view");
        list = new IdeaList(courses, this::today, this::profile, new IdeaList.Actions() {
            @Override public void showAgain(IdeaEntry entry) {
                ideas.showAgain(entry.idea().id());
                aside = null;
                show(Optional.of(line -> line.key().equals("idea:" + entry.idea().id())));
            }

            @Override public void watch(WatchIdea watch) {
                actions.alarm(watch);
            }

            @Override public boolean watched(WatchIdea watch) {
                return actions.alarmed(watch);
            }

            @Override public void open(BoardLine line) {
                actions.chart(line.security());
            }
        });
        detail = new IdeaDetail(context.research(), actions, courses, this::today, this::profile, desk::euros, desk::paper,
                new MarketProducts(ideas, () -> context.research().findOr(SecurityStatistics.class, SecurityStatistics.none())));
        detail.setOnAside(this::putAside);
        list.chosenProperty().addListener((observable, before, now) -> detail.show(now));
        split.getItems().addAll(list, detail);
        split.setDividerPositions(LIST_SHARE);
        widthProperty().addListener(observable -> turn());
        heightProperty().addListener(observable -> turn());
        setTop(toolbar());
        follow();
        read();
        if (!desk.wantedProperty().get().isEmpty()) choose(desk.wantedProperty().get());
    }

    private Toolbar toolbar() {
        state.setId("ideas-state");
        busy.setId("ideas-busy");
        busy.setMinSize(14, 14);
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        again.setId("ideas-refresh");
        again.setOnAction(action -> desk.refresh());
        AdvisorMay.press(again);
        Toolbar bar = new Toolbar(state, busy);
        bar.spacer();
        bar.getChildren().add(again);
        return bar;
    }

    private void follow() {
        closing.add(ideas.listen(() -> IdeasDesk.ui(this::read)));
        closing.add(desk.watch(() -> {
            // Hundreds of prices may arrive in a second; one look at the state is enough for all of them.
            if (told.compareAndSet(false, true)) Platform.runLater(() -> {
                told.set(false);
                if (!closed) state();
            });
        }));
        desk.wantedProperty().addListener(wanted);
        closing.add(() -> desk.wantedProperty().removeListener(wanted));
        context.research().find(TraderProfiles.class).ifPresent(profiles -> until(profiles.onChange(profile -> IdeasDesk.ui(() -> {
            list.redraw();
            detail.show(list.chosenProperty().get());
        }))));
        context.research().find(AlertDesk.class).ifPresent(alarms -> until(alarms.onChange(() -> IdeasDesk.ui(() -> {
            list.redraw();
            detail.refreshActions();
        }))));
    }

    private void until(Subscription subscription) {
        closing.add(subscription::close);
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZONE);
    }

    private TraderProfile profile() {
        return context.research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard);
    }

    /** List and detail beside each other where there is room, else one above the other. */
    private void turn() {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        Orientation fitting = getWidth() < NARROW && getHeight() > LOW ? Orientation.VERTICAL : Orientation.HORIZONTAL;
        if (split.getOrientation() == fitting) return;
        split.setOrientation(fitting);
        split.setDividerPositions(fitting == Orientation.VERTICAL ? 0.46 : LIST_SHARE);
    }

    // ---- reading

    /** Something about the ideas has changed. */
    private void read() {
        if (closed) return;
        TradeIdeas.Progress progress = ideas.progress();
        IdeaBoard now = ideas.board();
        boolean fresh = now.computedAt() != null && !now.computedAt().equals(board.computedAt());
        board = now;
        if (fresh) courses.forget();
        state();
        if (!board.computed() || board.session() == null && board.positions().isEmpty()) {
            empty(progress);
            return;
        }
        if (getCenter() != split) setCenter(split);
        show(looking);
    }

    /** How new the ideas are, and what is still being done about them. */
    private void state() {
        TradeIdeas.Progress progress = ideas.progress();
        String pending = progress.running() || !board.computed() ? "" : desk.pending();
        busy.setVisible(progress.running() || !pending.isEmpty());
        again.setDisable(progress.running());
        state.setText(!board.computed() ? "" : progress.running() ? step(progress) : pending.isEmpty() ? asOf() : asOf() + ", " + pending);
        String more = pending.isEmpty() ? notes() : "Die Liste kann sich noch ändern: " + pending + "." + (notes().isEmpty() ? "" : "\n" + notes());
        state.setTooltip(more.isEmpty() ? null : IdeaList.tip(more));
    }

    private static String step(TradeIdeas.Progress progress) {
        return progress.total() > 1 && progress.done() > 0 ? progress.step() + " " + IdeaText.number(progress.done(), 0) + " von " + IdeaText.number(progress.total(), 0)
                : progress.step();
    }

    private String asOf() {
        var when = board.computedAt().atZone(ZONE);
        String day = when.toLocalDate().equals(today()) ? "" : IdeaText.day(when.toLocalDate(), today()) + ", ";
        return "Stand " + day + TIME.format(when) + " Uhr, " + IdeaText.number(board.looked(), 0) + (board.looked() == 1 ? " Aktie" : " Aktien") + " geprüft";
    }

    private String notes() {
        return String.join("\n", board.notes());
    }

    /** Before the first run is through, or without any prices. */
    private void empty(TradeIdeas.Progress progress) {
        if (progress.running() || !board.computed()) waiting.loading(progress.step().isEmpty() ? "Die Ideen werden vorbereitet …" : step(progress));
        else waiting.show(Icons.BULB, "Es gibt noch keine Tageskurse, aus denen Ideen entstehen könnten.").reason(notes()).action("Neu rechnen", desk::refresh);
        if (getCenter() != waiting) setCenter(waiting);
    }

    private void show(Optional<Predicate<BoardLine>> chosen) {
        list.show(BoardLine.of(board, IdeaText.MEANING, aside, noDepot()), chosen);
        looking = Optional.empty();
        detail.show(list.chosenProperty().get());
    }

    private String noDepot() {
        return context.accountOverview() == null || context.accountOverview().portfolioProperty().get() == null
                ? "Das Depot ist noch nicht geladen." : "";
    }

    /** Chooses an idea by its id, or whatever is about a share by its ISIN. */
    private void choose(String idOrIsin) {
        Predicate<BoardLine> test = line -> line.key().equals("idea:" + idOrIsin)
                || line.security() != null && !line.security().isin().isEmpty() && line.security().isin().equalsIgnoreCase(idOrIsin);
        if (getCenter() == split) show(Optional.of(test));
        else looking = Optional.of(test);
    }

    private void putAside(TradeIdea idea, Dislike reason) {
        aside = ideas.putAside(idea.id(), reason).orElse(null);
        // The board has told of its change already, before the way back was known.
        read();
    }

    // ---- for the window

    Presentable presentable() {
        return detail.chart();
    }

    List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        if (context.research().find(TraderProfiles.class).isPresent()) items.add(TraderProfilePane.menuItem(context.research(), this));
        return items;
    }

    @Override public void close() {
        closed = true;
        closing.forEach(Runnable::run);
        detail.close();
    }
}
