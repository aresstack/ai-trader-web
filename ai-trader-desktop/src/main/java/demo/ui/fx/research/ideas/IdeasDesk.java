package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.ideas.IdeaSchedule;
import com.aresstack.aitrader.application.ideas.IdeaStore;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.ideas.sources.SignalSource;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The trade ideas of the running application, found with {@code research().find(IdeasDesk.class)}. Works them out in
 * the background: at the times of {@link IdeaSchedule}, when prices or settings have changed, and on request. The
 * window, the start page and the advisors share it.
 */
public final class IdeasDesk implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(IdeasDesk.class.getName());

    /**
     * How patient the desk is.
     *
     * @param start  after the start of the program, so that it does not slow the windows down
     * @param quiet  without further news before prices that arrive one after the other count as arrived
     * @param pause  between two runs nobody asked for
     */
    record Pace(Duration start, Duration quiet, Duration pause) {
        static final Pace GENTLE = new Pace(Duration.ofSeconds(12), Duration.ofSeconds(25), Duration.ofMinutes(5));
        /** For invented prices, which are all there at once. */
        static final Pace IMMEDIATE = new Pace(Duration.ofMillis(300), Duration.ofMillis(900), Duration.ofSeconds(2));
    }

    private static final Duration TRADED = Duration.ofSeconds(2), NEW_PRICES = Duration.ofMinutes(1);

    private final TradeIdeas ideas;
    private final IdeaStore store;
    private final IdeaInstruments instruments;
    private final MarketShares shares;
    private final MarketFacts facts;
    private final HeldPositions held;
    private final Clock clock;
    private final Pace pace;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(work -> {
        Thread thread = new Thread(work, "Handelsideen");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final List<Runnable> watchers = new CopyOnWriteArrayList<>();
    private final ReadOnlyStringWrapper wanted = new ReadOnlyStringWrapper("");
    private final Measured measured = new Measured();
    private ScheduledFuture<?> next;
    private ScheduledFuture<?> positions;
    private long ranAt;
    /** Prices or measurements arrived since the last run looked at them. */
    private volatile boolean stale;
    private volatile ResearchServices services;
    private volatile String viewed = "";
    private BooleanSupplier before = () -> true;

    IdeasDesk(TradeIdeas ideas, IdeaStore store, IdeaInstruments instruments, MarketShares shares, MarketFacts facts, HeldPositions held, Clock clock,
              Pace pace) {
        this.ideas = ideas;
        this.store = store;
        this.instruments = instruments;
        this.shares = shares;
        this.facts = facts;
        this.held = held;
        this.clock = clock;
        this.pace = pace;
    }

    /** The ideas themselves; reading them never waits. */
    public TradeIdeas ideas() {
        return ideas;
    }

    IdeaInstruments instruments() {
        return instruments;
    }

    MarketShares shares() {
        return shares;
    }

    /** What one unit of a currency is worth in euros; {@code null} when no rate is known. */
    Double euros(String currency) {
        return facts.inEuros(currency);
    }

    /** What is actually held, the share itself or the warrant on it. */
    Optional<HeldPositions.Paper> paper(HeldPosition position) {
        return held.paper(position);
    }

    /** What that is worth with the share at the suggested stop, as a sentence; empty for a share and when nobody knows. */
    String atStop(PositionAdvice advice) {
        return held.atStop(advice);
    }

    /** Which security really lies in the depot behind a position, e.g. the warrant on the share; empty while nobody has looked. */
    public Optional<InstrumentRef> holding(HeldPosition position) {
        return held.paper(position).map(paper -> InstrumentRef.of(paper.instrument()));
    }

    /** What the window remembers, kept next to the ideas. */
    IdeaStore store() {
        return store;
    }

    /** Opens the window with one idea, position, security or condition chosen; an id of the idea, the name of what is held, or an ISIN. JavaFX thread. */
    public void show(FxWorkspace workspace, String idea) {
        wanted.set("");
        wanted.set(idea == null ? "" : idea);
        if (workspace != null) workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.IDEAS));
    }

    /** What the window has in front: the id of an idea, the name of a position, else the ISIN of the share it is about; empty for nothing. */
    String viewed() {
        return viewed;
    }

    void viewed(String name) {
        viewed = name == null ? "" : name;
    }

    /** What {@link #show} asked for last. */
    ReadOnlyStringProperty wantedProperty() {
        return wanted.getReadOnlyProperty();
    }

    // ---- working it out

    /** Works the ideas out anew as soon as possible; the window shows the progress. */
    public void refresh() {
        run(0);
    }

    private synchronized void run(long delayMillis) {
        if (next != null && !next.isDone() && next.getDelay(TimeUnit.MILLISECONDS) > 0) next.cancel(false);
        try {
            next = worker.schedule(this::round, delayMillis, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException closing) {
            // The program ends.
        }
    }

    /** Something to do on the worker before a run, tried again each time until it says that it is through. */
    void before(BooleanSupplier work) {
        before = work;
    }

    private void round() {
        try {
            if (before.getAsBoolean()) before = () -> true;
        } catch (RuntimeException failure) {
            before = () -> true;
            LOG.log(Level.WARNING, "Die Handelsideen konnten nicht vorbereitet werden.", failure);
        }
        try {
            stale = false;
            ranAt = System.nanoTime();
            ideas.refresh();
        } catch (RuntimeException failure) {
            // The board of before stays; the next time comes by itself. While the program ends the other services go one by one.
            if (!worker.isShutdown()) LOG.log(Level.WARNING, "Die Handelsideen konnten nicht neu berechnet werden.", failure);
        }
    }

    /** Looks at the positions again after a while; an earlier time that is already planned stays. */
    private synchronized void positionsChanged(Duration after) {
        long wait = after.toMillis();
        if (positions != null && !positions.isDone()) {
            if (positions.getDelay(TimeUnit.MILLISECONDS) <= wait) return;
            positions.cancel(false);
        }
        try {
            positions = worker.schedule(() -> {
                try {
                    int before = ideas.board().buy().size();
                    // The place of an idea the user has bought goes to the next best one.
                    if (ideas.refreshPositions().buy().size() < before) run(0);
                } catch (RuntimeException failure) {
                    if (!worker.isShutdown()) LOG.log(Level.WARNING, "Die Positionen konnten nicht beurteilt werden.", failure);
                }
            }, wait, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException closing) {
            // The program ends.
        }
    }

    /** What is held in the bank's depot, to tell a purchase from a new price. */
    private static Map<String, BigDecimal> pieces(AccountPortfolio depot) {
        Map<String, BigDecimal> pieces = new HashMap<>();
        if (depot != null) depot.positions().forEach(position -> pieces.put(position.instrumentId(), position.quantity()));
        return pieces;
    }

    /** Begins to follow the time, the prices, the settings and the depot. JavaFX thread. */
    void start(DesktopContext context) {
        services = context.research();
        worker.scheduleWithFixedDelay(this::look, pace.start().toMillis(), 30_000, TimeUnit.MILLISECONDS);
        services.find(HistoryKeeper.class).ifPresent(keeper -> keeper.listen(new HistoryKeeper.Listener() {
            @Override public void progressed(HistoryKeeper.Progress progress) {
                watchers.forEach(Runnable::run);
            }

            @Override public void updated(HistoryKeeper.Update update) {
                measured.arrived(update);
                // Years before the latest ones change no idea, and a market nobody trades none either.
                if (update.newDays().isEmpty() && update.rewritten().isEmpty() || !ideas.preferences().markets().contains(update.groupId())) return;
                stale = true;
                arrived();
            }
        }));
        services.find(TraderProfiles.class).ifPresent(profiles -> subscriptions.add(profiles.onChange(profile -> run(800))));
        ConnectionController connection = context.connection();
        if (connection != null) connection.stateProperty().addListener((observable, before, now) -> {
            if (now == ConnectionController.State.CONNECTED) worker.schedule(this::look, pace.start().toMillis(), TimeUnit.MILLISECONDS);
        });
        // Purchases and sales matter at once, new prices from time to time.
        if (context.accountOverview() != null) context.accountOverview().portfolioProperty().addListener((observable, before, now) ->
                positionsChanged(pieces(before).equals(pieces(now)) ? NEW_PRICES : TRADED));
        services.find(PracticeDesk.class).map(PracticeDesk::broker).ifPresent(practice -> {
            subscriptions.add(practice.onEvent(event -> positionsChanged(TRADED)));
            subscriptions.add(practice.onAccounts(() -> positionsChanged(TRADED)));
            subscriptions.add(practice.onReport(account -> positionsChanged(NEW_PRICES)));
        });
        // Whoever has a stop now needs no advice to set one.
        if (context.trading() != null) subscriptions.add(context.trading().plans().onChange(plan -> positionsChanged(TRADED)));
        // The measurement and the alarms are installed after the ideas.
        Platform.runLater(() -> {
            services.find(Evidence.class).ifPresent(this::follow);
            services.find(AlertDesk.class).ifPresent(alarms -> subscriptions.add(alarms.onChange(() -> positionsChanged(TRADED))));
        });
    }

    /** When the measurement of past prices has something new to say, the ideas change. */
    private void follow(Evidence evidence) {
        Supplier<SignalSource.Reading> reading = () -> SignalSource.Reading.of(evidence);
        measured.news(evidence.status(), reading);
        subscriptions.add(evidence.observe(() -> {
            watchers.forEach(Runnable::run);
            if (!measured.news(evidence.status(), reading)) return;
            stale = true;
            arrived();
        }));
    }

    /**
     * Whether the measurement of past prices has something to say that the ideas do not know. Results decide by what is in them. While they are still
     * in the making, only the prices that go into them tell whether they will be news: another share or a new day will, further years once half of
     * all shares have got some.
     */
    static final class Measured {
        private EvidenceStatus known;
        private SignalSource.Reading read;
        private boolean fresh;
        private final Set<String> deeper = new HashSet<>();

        /** Prices have arrived that will be measured. */
        synchronized void arrived(HistoryKeeper.Update update) {
            fresh |= !update.newDays().isEmpty() || !update.rewritten().isEmpty();
            deeper.addAll(update.earlier());
        }

        /** Whether what is being measured now will be news. */
        synchronized boolean expected(EvidenceStatus now) {
            return now.state() == EvidenceStatus.State.MEASURING && (fresh || known == null || known.securities() != now.securities()
                    || !Objects.equals(known.newestDay(), now.newestDay()) || !deeper.isEmpty() && deeper.size() * 2 >= now.securities());
        }

        /**
         * Whether these results are news; they are only once.
         *
         * @param reading what is in them
         */
        synchronized boolean news(EvidenceStatus now, Supplier<SignalSource.Reading> reading) {
            if (now.state() != EvidenceStatus.State.READY) return false;
            SignalSource.Reading next = reading.get();
            boolean news = read == null || read.outdatedBy(next);
            known = now;
            fresh = false;
            if (!news) return false;
            read = next;
            deeper.clear();
            return true;
        }
    }

    /** New daily prices come one after the other for minutes; the ideas wait until it is quiet, but not for ever. */
    private void arrived() {
        long since = Duration.ofNanos(System.nanoTime() - ranAt).toMillis();
        run(ranAt == 0 || since > pace.pause().toMillis() ? pace.quiet().toMillis() : Math.max(pace.quiet().toMillis(), pace.pause().toMillis() - since));
    }

    private void look() {
        IdeaBoard board = ideas.board();
        if (IdeaSchedule.due(board.computed() ? board.computedAt() : null, clock.instant())) round();
    }

    /** Whether newer prices or measurements wait to be looked at. */
    boolean stale() {
        return stale;
    }

    /**
     * What is still missing before the ideas rest on everything there is, as the end of a sentence; empty when nothing is.
     * Until then other ideas may take the place of those on show.
     */
    public String pending() {
        if (services == null) return "";
        HistoryKeeper keeper = services.find(HistoryKeeper.class).orElse(null);
        int wanted = 0, there = 0;
        boolean loading = false;
        if (keeper != null) for (String market : ideas.preferences().markets()) {
            HistoryKeeper.Progress progress = keeper.progress(market).orElse(null);
            if (progress == null) continue;
            wanted += progress.reachable();
            there += progress.stored();
            loading |= progress.state() == HistoryKeeper.State.LOADING;
        }
        if (loading && there < wanted * 0.95) return "Kurse von " + IdeaText.number(wanted - there, 0) + " weiteren werden noch geladen";
        if (measured.expected(services.find(Evidence.class).map(Evidence::status).orElse(EvidenceStatus.NOTHING))) return "alte Kurse werden noch ausgewertet";
        return stale ? "neue Kurse kommen gleich dazu" : "";
    }

    /** Called on any thread when {@link #pending} may have changed. Returns how to stop. */
    Runnable watch(Runnable watcher) {
        watchers.add(watcher);
        return () -> watchers.remove(watcher);
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
        // The book first: a run that is still at it then writes nothing any more, and nobody is interrupted in the middle of writing.
        if (store instanceof AutoCloseable open) {
            try {
                open.close();
            } catch (Exception failure) {
                LOG.log(Level.WARNING, "Das Ideenbuch wurde nicht sauber geschlossen.", failure);
            }
        }
        worker.shutdownNow();
    }

    /** Runs something on the JavaFX thread, at once when that is this one. */
    static void ui(Runnable work) {
        if (Platform.isFxApplicationThread()) work.run();
        else Platform.runLater(work);
    }

    /** Runs something that may wait, next to the calculation of the ideas and not behind it. */
    static void aside(Runnable work) {
        Thread.ofVirtual().name("Handelsideen, nebenbei").start(work);
    }
}
