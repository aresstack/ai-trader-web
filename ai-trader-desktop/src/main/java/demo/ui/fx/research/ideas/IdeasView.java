package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.IdeaTools;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepots;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentLoad;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.sound.VoiceActivity;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * "Was könnte ich gerade kaufen oder verkaufen?": on the left what suggests itself, what to do with what one has and
 * what to watch, on the right everything about the chosen line. The ideas are worked out in the background by
 * {@link IdeasDesk}; what was there stays until the new ones are.
 *
 * <p>The same window shows the idea book: on the left its balance and every idea ever written down, on the right what
 * became of the chosen one, or which source and which advisor was right. And it shows the practice depots of the three
 * advisors: who is ahead, and what each of them bought for which reason.
 */
final class IdeasView extends BorderPane implements AutoCloseable {
    /** From this width on the list and the chosen idea stand beside each other, below it only in a window that is low as well. */
    private static final double WIDE = 720, LOW = 1.5;
    private static final double LIST_SHARE = 0.44;
    private static final String REMEMBERED = "window", EVERYTHING = "", BY = "von:";
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private enum Mode {
        IDEAS("Ideen"), BALANCE("Bilanz"), DEPOTS("Beraterdepots");

        private final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    /** What the window shows, kept until the next time. @param scope which ideas the balance counts */
    private record Shown(String mode, String scope) {
    }

    /** The idea book as it was read last, with what the advisors made of it. */
    private record Book(List<IdeaEntry> entries, IdeaResults results, List<TradeIdeas.SourceInfo> sources, AdvisorDepots depots) {
    }

    private final DesktopContext context;
    private final IdeasDesk desk;
    private final TradeIdeas ideas;
    private final Clock clock;
    private final IdeaActions actions;
    private final Courses courses;
    private final IdeaList list;
    private final IdeaDetail detail;
    private final BalanceView balance;
    private final DepotView depots;
    private final ReadAloud voice = new ReadAloud(Staff::voice, VoiceActivity.get(), Platform::runLater);
    private final BorderPane right = new BorderPane();
    private final SplitPane split = new SplitPane();
    private final ChoiceMenu<Mode> mode = new ChoiceMenu<>("Was das Fenster zeigt: was sich gerade anbietet, was aus früheren Ideen wurde, "
            + "oder was die drei Berater mit Spielgeld daraus gemacht haben");
    private final HBox scopes = new HBox();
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
    private Book book;
    private int bookRound;
    private String scope = EVERYTHING;
    /** The entries of the choice of ideas as they are offered now. */
    private Map<String, String> offered = Map.of();
    /** What was chosen in each of the lists. */
    private final Map<Mode, String> chosen = new EnumMap<>(Mode.class);
    private final AtomicBoolean told = new AtomicBoolean();
    private boolean closed;

    IdeasView(DesktopContext context, FxWorkspace workspace, IdeasDesk desk, DebateDesk debates, Clock clock) {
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

            @Override public String source(String id) {
                return actions.source(id);
            }

            @Override public void menu(BoardLine line, double x, double y) {
                actions.menu(line, list, x, y);
            }
        });
        detail = new IdeaDetail(context.research(), actions, courses, this::today, this::profile, desk::euros, desk::paper, desk::atStop,
                new MarketProducts(ideas), debates, voice);
        detail.setOnAside(this::putAside);
        balance = new BalanceView(this::today, this::profile, (source, choice) -> {
            ideas.choose(source, choice);
            desk.refresh();
        });
        depots = new DepotView(this::today, voice, trade -> list.choose(BoardLine.Deal.key(trade)));
        list.chosenProperty().addListener((observable, before, now) -> explain(now));
        ListPick.in(list, workspace, line -> actions.about(line).orElse(null)).by(BoardLine::key).does(actions::pick);
        InstrumentDrag.source(list, event -> list.under(event.getTarget()).flatMap(actions::about).map(InstrumentLoad::of));
        right.setCenter(detail);
        split.getItems().addAll(list, right);
        split.setDividerPositions(LIST_SHARE);
        widthProperty().addListener(observable -> turn());
        heightProperty().addListener(observable -> turn());
        for (Mode one : Mode.values()) mode.add(one, one.label);
        desk.store().value(REMEMBERED, Shown.class).ifPresent(shown -> {
            for (Mode one : Mode.values()) if (one.name().equals(shown.mode())) mode.setWanted(one);
            scope = shown.scope() == null ? EVERYTHING : shown.scope();
        });
        setTop(toolbar());
        sceneProperty().addListener(observable -> front());
        follow();
        read();
        if (!desk.wantedProperty().get().isEmpty()) choose(desk.wantedProperty().get());
    }

    private Toolbar toolbar() {
        mode.setId("ideas-mode");
        scopes.setAlignment(Pos.CENTER_LEFT);
        offer(false);
        mode.setOnChosen(now -> {
            keep();
            // What was looked at before the switch is looked at again.
            looking = Optional.ofNullable(chosen.get(now)).map(key -> line -> line.key().equals(key));
            read();
        });
        state.setId("ideas-state");
        busy.setId("ideas-busy");
        busy.setMinSize(14, 14);
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        again.setId("ideas-refresh");
        again.setOnAction(action -> desk.refresh());
        AdvisorMay.press(again);
        Toolbar bar = new Toolbar(mode, scopes, state, busy);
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
        // Without prices the window offers the login; the ideas themselves come as soon as the prices do.
        until(Offline.follow(context.connection(), () -> {
            if (getCenter() == waiting) read();
        }));
        desk.wantedProperty().addListener(wanted);
        closing.add(() -> desk.wantedProperty().removeListener(wanted));
        context.research().find(TraderProfiles.class).ifPresent(profiles -> until(profiles.onChange(profile -> IdeasDesk.ui(() -> {
            list.redraw();
            explain(list.chosenProperty().get());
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
        Orientation fitting = getWidth() < WIDE && getWidth() < LOW * getHeight() ? Orientation.VERTICAL : Orientation.HORIZONTAL;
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
        if (mode.value() != Mode.IDEAS) {
            // Every step of a run is told; the book changes when it is through.
            if (book == null || !progress.running()) readBook();
            return;
        }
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
        String stand = "Stand " + day + TIME.format(when) + " Uhr";
        return mode.value() != Mode.IDEAS ? stand : stand + ", " + IdeaText.count(board.looked(), "Aktie", "Aktien") + " geprüft";
    }

    private String notes() {
        return String.join("\n", board.notes());
    }

    /** Before the first run is through, or without any prices. */
    private void empty(TradeIdeas.Progress progress) {
        waiting.reason("").action(null, null);
        if (progress.running() || !board.computed()) waiting.loading(progress.step().isEmpty() ? "Die Ideen werden vorbereitet …" : step(progress));
        else if (Offline.is(context.connection())) Offline.show(waiting, context.connection(), PanelKind.IDEAS.label());
        else waiting.show(Icons.BULB, "Es gibt noch keine Tageskurse, aus denen Ideen entstehen könnten.").reason(notes()).action("Neu rechnen", desk::refresh);
        if (getCenter() != waiting) setCenter(waiting);
    }

    private void show(Optional<Predicate<BoardLine>> chosen) {
        list.show(BoardLine.of(board, IdeaText.MEANING, aside, noDepot()), chosen);
        looking = Optional.empty();
        explain(list.chosenProperty().get());
    }

    /** What belongs to the chosen line, on the right. */
    private void explain(BoardLine line) {
        if (line != null && !line.key().equals(chosen.put(mode.value(), line.key()))) voice.stop();
        front();
        if (line instanceof BoardLine.Balance && book != null) {
            IdeaResults counted = counted(book);
            balance.show(title(), entries(book), counted, scope.equals(EVERYTHING) ? book.sources() : List.of());
            if (right.getCenter() != balance) right.setCenter(balance);
            return;
        }
        if (line instanceof BoardLine.Depot depot) {
            depots.show(depot.all(), depot.depot());
            if (right.getCenter() != depots) right.setCenter(depots);
            return;
        }
        if (line instanceof BoardLine.Deal deal) {
            IdeaEntry entry = deal.trades().getFirst().entry();
            // What still stands under "Kaufen" can be bought from here as well.
            detail.show(board.idea(entry.idea().id()).<BoardLine>map(BoardLine.Buy::new).orElseGet(() -> new BoardLine.Past(entry)), deal.trades());
        } else detail.show(line);
        if (right.getCenter() != detail) right.setCenter(detail);
    }

    /** Tells the advisors and the charts what is chosen here, as long as somebody can see it. */
    private void front() {
        if (closed || getScene() == null) desk.front().gone(this);
        else desk.front().show(this, list.chosenProperty().get());
    }

    // ---- the idea book

    /** Reads the book next to the interface; the one on show stays until then. */
    private void readBook() {
        int asked = ++bookRound;
        IdeasDesk.aside(() -> {
            Book read = new Book(ideas.book().entries(), ideas.results(), ideas.sources(), ideas.depots(ZONE));
            IdeasDesk.ui(() -> {
                if (closed || asked != bookRound) return;
                book = read;
                if (mode.value() != Mode.IDEAS) showBook();
            });
        });
    }

    private void showBook() {
        boolean balance = mode.value() == Mode.BALANCE;
        if (book.entries().isEmpty()) {
            waiting.show(Icons.BULB, balance ? "Im Ideenbuch steht noch nichts." : "Die Berater haben noch nichts gekauft.").reason(balance
                    ? "Jede vorgeschlagene Idee wird aufgeschrieben und bis zu ihrem Ende verfolgt." : "Sie kaufen mit Spielgeld aus den Ideen, sobald es welche gibt.");
            if (getCenter() != waiting) setCenter(waiting);
            return;
        }
        offer(true);
        if (getCenter() != split) setCenter(split);
        list.show(balance ? BoardLine.of(title(), counted(book), entries(book)) : BoardLine.of(book.depots()), looking);
        looking = Optional.empty();
        explain(list.chosenProperty().get());
    }

    private String title() {
        return scope.equals(EVERYTHING) ? "Alle Ideen" : offered.getOrDefault(scope, "Alle Ideen");
    }

    /** The ideas the balance counts. */
    private List<IdeaEntry> entries(Book of) {
        if (scope.equals(EVERYTHING)) return of.entries();
        return of.entries().stream().filter(entry -> scope.startsWith(BY) ? entry.idea().author().equals(scope.substring(BY.length()))
                : entry.idea().sources().contains(scope)).toList();
    }

    private IdeaResults counted(Book of) {
        return scope.equals(EVERYTHING) ? of.results() : IdeaResults.of(entries(of), ideas::sourceName, ideas::authorName);
    }

    /** Which ideas can be counted: all of them, those of one source, those of one advisor. */
    private void offer(boolean known) {
        Map<String, String> now = new LinkedHashMap<>();
        now.put(EVERYTHING, "Alle Ideen");
        if (known) {
            for (IdeaResults.Line line : book.results().sources()) now.put(line.id(), line.name());
            for (IdeaResults.Line line : book.results().authors()) if (!line.id().equals(TradeIdea.RULES)) now.put(BY + line.id(), "Berater " + line.name());
            if (!now.containsKey(scope)) scope = EVERYTHING;
        }
        boolean shown = known && mode.value() == Mode.BALANCE;
        scopes.setVisible(shown);
        scopes.setManaged(shown);
        if (now.equals(offered)) return;
        offered = now;
        ChoiceMenu<String> menu = new ChoiceMenu<>("Welche Ideen die Bilanz zählt");
        menu.setId("ideas-scope");
        now.forEach(menu::add);
        menu.setWanted(scope);
        menu.setOnChosen(chosen -> {
            scope = chosen;
            keep();
            looking = Optional.of(line -> line instanceof BoardLine.Balance);
            showBook();
        });
        scopes.getChildren().setAll(menu);
    }

    private void keep() {
        Shown now = new Shown(mode.value().name(), scope);
        IdeasDesk.aside(() -> desk.store().keep(REMEMBERED, now));
    }

    private String noDepot() {
        return context.accountOverview() == null || context.accountOverview().portfolioProperty().get() == null
                ? "Das Depot ist noch nicht geladen." : "";
    }

    /**
     * Chooses an idea by its id, a position by its name, or whatever is about a share by its ISIN; an idea that is no longer on the
     * board is found in the book. {@link IdeaTools#DEPOT} and an advisor choose the practice depot of that one.
     */
    private void choose(String idOrIsin) {
        if (idOrIsin.startsWith(IdeaTools.DEPOT)) {
            looking = Optional.of(line -> line instanceof BoardLine.Depot && line.key().startsWith(idOrIsin));
            mode.setWanted(Mode.DEPOTS);
            read();
            return;
        }
        looking = Optional.of(line -> line.key().equals("idea:" + idOrIsin) || line.key().equals("past:" + idOrIsin)
                || line instanceof BoardLine.Held held && held.advice().position().label().equalsIgnoreCase(idOrIsin)
                || line.security() != null && !line.security().isin().isEmpty() && line.security().isin().equalsIgnoreCase(idOrIsin));
        mode.setWanted(Mode.IDEAS);
        read();
        if (ideas.board().idea(idOrIsin).isPresent()) return;
        IdeasDesk.aside(() -> {
            if (ideas.book().entry(idOrIsin).isPresent()) IdeasDesk.ui(() -> past(idOrIsin));
        });
    }

    private void past(String id) {
        if (closed) return;
        looking = Optional.of(line -> line.key().equals("past:" + id));
        scope = EVERYTHING;
        mode.setWanted(Mode.BALANCE);
        read();
    }

    private void putAside(TradeIdea idea, Dislike reason) {
        aside = ideas.putAside(idea.id(), reason).orElse(null);
        // The board has told of its change already, before the way back was known.
        read();
        // The place goes to the next best one.
        if (aside != null) desk.refresh();
    }

    // ---- for the window

    Presentable presentable() {
        return right.getCenter() == balance ? balance.chart() : right.getCenter() == depots ? depots.chart() : detail.chart();
    }

    List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        if (context.research().find(TraderProfiles.class).isPresent()) items.add(TraderProfilePane.menuItem(context.research(), this));
        return items;
    }

    @Override public void close() {
        closed = true;
        front();
        closing.forEach(Runnable::run);
        voice.stop();
        detail.close();
    }
}
