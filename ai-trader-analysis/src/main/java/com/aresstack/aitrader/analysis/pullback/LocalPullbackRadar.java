package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.CauseCandidate;
import com.aresstack.aitrader.application.pullback.CauseFinder;
import com.aresstack.aitrader.application.pullback.CauseResearch;
import com.aresstack.aitrader.application.pullback.CauseSource;
import com.aresstack.aitrader.application.pullback.CauseWriter;
import com.aresstack.aitrader.application.pullback.PullbackCompanies;
import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackList.Progress;
import com.aresstack.aitrader.application.pullback.PullbackMarkets;
import com.aresstack.aitrader.application.pullback.PullbackMarkets.Member;
import com.aresstack.aitrader.application.pullback.PullbackQuotes;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.pullback.PullbackStore;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackFacts;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import com.aresstack.aitrader.domain.pullback.SimilarCases;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The radar worked out from the daily prices the application collects. It reads them from disk, so a
 * list stands within a second, and lets everything slower follow: prices of today, earlier cases,
 * reasons. Everything is held and worked out on one thread of its own; prices and sources are read on
 * others.
 */
public final class LocalPullbackRadar implements PullbackRadar, AutoCloseable {
    private static final System.Logger LOG = System.getLogger(LocalPullbackRadar.class.getName());

    /**
     * What the radar works with.
     *
     * @param keeper keeps the daily prices of whole markets up to date; null where nobody does
     * @param causes where reports come from, the cheapest first
     * @param online whether the broker can be reached
     */
    public record Parts(PullbackMarkets markets, DailyHistory history, HistoryKeeper keeper, PullbackQuotes quotes, List<CauseSource> causes,
                        PullbackCompanies companies, CauseWriter writer, PullbackStore store, BooleanSupplier online, Clock clock) {
        public Parts {
            Objects.requireNonNull(markets, "markets");
            Objects.requireNonNull(history, "history");
            Objects.requireNonNull(clock, "clock");
            quotes = quotes == null ? PullbackQuotes.none() : quotes;
            causes = causes == null ? List.of() : List.copyOf(causes);
            companies = companies == null ? PullbackCompanies.none() : companies;
            writer = writer == null ? CauseWriter.none() : writer;
            store = store == null ? PullbackStore.inMemory() : store;
        }
    }

    /** Rows whose reason is looked for although nobody opened them; more only for {@link #wish}. */
    static final int SEARCHED = 12;
    /** So many rows of one list may be wished for. */
    private static final int MOST_WISHED = 60;
    /** What a report has to bring to be the reason of a move that is no larger than usual, e.g. quarterly figures. */
    private static final double WEIGHTY = 0.6;
    private static final int MOST_ROWS = 100;
    private static final int MOST_QUOTES = 40;
    private static final int MOST_MARKS = 500;
    private static final String OWNER = "pullback";
    private static final Duration PATIENCE = Duration.ofSeconds(45);
    /** Someone who only asked once may ask again; until then the prices stay in memory. */
    private static final Duration LINGER = Duration.ofMinutes(2), PRICES_KEPT = Duration.ofMinutes(10);
    private static final long SOON = 150, CALM = 3_000;
    private static final int UPKEEP_SECONDS = 30;
    private static final Duration OWN_AGAIN = Duration.ofMinutes(15);
    /** An index that lacks a finished day is asked for again; at some sources that day only comes in the evening. */
    private static final Duration INDEX_AGAIN = Duration.ofMinutes(5);
    /** For so long a market the collector has said nothing about yet counts as being collected. */
    private static final long COLLECTOR_STARTS = Duration.ofSeconds(60).toNanos();

    private final Parts parts;
    private final Clock clock;
    private final ScheduledExecutorService own;
    private final ExecutorService readers;
    private final ExecutorService researchers;
    private final CauseFinder finder = new CauseFinder();
    private final CauseDesk causes;
    private final Runnable stopListening;
    /** The newest list of each view, for whoever asks from another thread. */
    private final Map<String, PullbackList> told = new ConcurrentHashMap<>();

    // Everything below is used on the radar's own thread only.
    private final Map<String, MarketBoard> boards = new HashMap<>();
    /** When the source was last asked for the index of a market. */
    private final Map<String, Instant> indexAsked = new HashMap<>();
    private final Map<String, Instant> boardUsed = new HashMap<>();
    private final Map<String, View> views = new LinkedHashMap<>();
    private final Set<Exam> exams = new LinkedHashSet<>();
    /** Stocks being read or known to have no prices; so none is asked for twice. */
    private final Set<String> reading = new HashSet<>();
    private final Set<String> missing = new HashSet<>();
    /** New prices came while the stock was being read; what was read may be from before. */
    private final Set<String> outdated = new HashSet<>();
    /** How far the collector was with a market when it last said so; everything it told before is worked in. */
    private final Map<String, HistoryKeeper.Progress> heard = new HashMap<>();
    private final Map<String, Region> regions = new HashMap<>();
    private final QuoteDesk quotes;
    private List<PullbackMark> marks;
    private ScheduledFuture<?> next;
    private long nextAt;

    /** All stocks of a home market, against which each single one is seen. */
    private static final class Region {
        private List<Member> members;
        private boolean asked;
        private boolean complete;
    }

    private record Follower(int limit, Consumer<PullbackList> listener) { }

    private static final class View {
        private final PullbackUniverse universe;
        private final PullbackSpan span;
        private final Set<Follower> followers = new LinkedHashSet<>();
        private List<Member> members = List.of();
        private boolean membersKnown;
        private boolean asking;
        /** Whether prices were still being read when the list was worked out last. */
        private boolean loading = true;
        private final long openedAt = System.nanoTime();
        private Instant ownReadAt = Instant.EPOCH;
        /** The user's own stocks the source has been asked about since then. */
        private final Set<String> ownRead = new HashSet<>();
        private Instant keptUntil = Instant.EPOCH;
        /** The most rows anybody wanted; kept as long as the view, so that whoever comes back finds all of them. */
        private int asked;
        /** Rows somebody has on screen. */
        private final Set<String> wished = new HashSet<>();
        private PullbackList latest;

        private View(PullbackUniverse universe, PullbackSpan span) {
            this.universe = universe;
            this.span = span;
        }

        private void ask(int limit) {
            asked = Math.min(MOST_ROWS, Math.max(asked, limit));
        }
    }

    /** One stock somebody looks at in detail. */
    private static final class Exam {
        private final Instrument instrument;
        private final PullbackSpan span;
        private final Consumer<PullbackCase> listener;
        private final Consumer<String> nothing;
        private final Runnable settled;
        private MarketBoard board;
        private MarketBoard.Stock stock;
        private PullbackFacts facts = PullbackFacts.NONE;
        private boolean factsAsked, factsDone, writerAsked, writerDone, closed, complete;
        private PullbackCase told;

        private Exam(Instrument instrument, PullbackSpan span, Consumer<PullbackCase> listener, Consumer<String> nothing, Runnable settled) {
            this.instrument = instrument;
            this.span = span;
            this.listener = listener;
            this.nothing = nothing;
            this.settled = settled;
        }
    }

    public LocalPullbackRadar(Parts parts) {
        this.parts = parts;
        this.clock = parts.clock();
        this.own = Executors.newSingleThreadScheduledExecutor(threads("pullback-radar"));
        this.readers = Executors.newFixedThreadPool(4, threads("pullback-prices"));
        this.researchers = Executors.newFixedThreadPool(4, threads("pullback-causes"));
        this.causes = new CauseDesk(parts.causes(), parts.writer(), parts.store(), clock, this::later, researchers);
        this.quotes = new QuoteDesk(parts.quotes(), clock, this::later, () -> refresh(CALM));
        this.stopListening = parts.keeper() == null ? () -> { } : parts.keeper().listen(new HistoryKeeper.Listener() {
            @Override public void updated(HistoryKeeper.Update update) {
                later(() -> reread(update.all()));
            }

            @Override public void progressed(HistoryKeeper.Progress progress) {
                later(() -> collected(progress));
            }
        });
        own.scheduleWithFixedDelay(guarded(this::upkeep), UPKEEP_SECONDS, UPKEEP_SECONDS, TimeUnit.SECONDS);
    }

    private static ThreadFactory threads(String name) {
        return task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        };
    }

    // ---- what others ask

    @Override public PullbackList list(PullbackUniverse universe, PullbackSpan span, int limit) {
        later(() -> {
            View view = view(universe, span);
            view.ask(limit);
            view.keptUntil = clock.instant().plus(LINGER);
            refresh(SOON);
        });
        PullbackList known = told.get(key(universe, span));
        return known == null ? empty(universe, span, 0) : cut(known, limit);
    }

    @Override public PullbackList await(PullbackUniverse universe, PullbackSpan span, int limit, Duration patience) {
        CompletableFuture<PullbackList> settled = new CompletableFuture<>();
        PullbackList[] latest = {null};
        try (Subscription ignored = follow(universe, span, limit, list -> {
            latest[0] = list;
            if (list.progress().settled()) settled.complete(list);
        })) {
            return settled.get(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException unfinished) {
            LOG.log(System.Logger.Level.DEBUG, "The list is told unfinished", unfinished);
        }
        return latest[0] != null ? latest[0] : list(universe, span, limit);
    }

    @Override public Subscription follow(PullbackUniverse universe, PullbackSpan span, int limit, Consumer<PullbackList> listener) {
        Follower follower = new Follower(limit, listener);
        later(() -> {
            View view = view(universe, span);
            view.ask(limit);
            view.followers.add(follower);
            show(view);
            tell(follower, view.latest == null ? empty(universe, span, view.members.size()) : view.latest);
            refresh(0);
        });
        return () -> later(() -> {
            View view = views.get(key(universe, span));
            if (view == null || !view.followers.remove(follower)) return;
            // Whoever switches back at once finds everything as it was.
            view.keptUntil = clock.instant().plus(LINGER);
            if (view.followers.isEmpty()) hide(view);
        });
    }

    @Override public void wish(PullbackUniverse universe, PullbackSpan span, Collection<String> isins) {
        List<String> rows = List.copyOf(isins);
        later(() -> {
            View view = views.get(key(universe, span));
            if (view == null) return;
            boolean more = false;
            for (String isin : rows) if (view.wished.size() < MOST_WISHED) more |= view.wished.add(isin);
            if (more) refresh(SOON);
        });
    }

    @Override public Optional<PullbackCase> explain(Instrument instrument, PullbackSpan span) {
        CompletableFuture<Optional<PullbackCase>> done = new CompletableFuture<>();
        PullbackCase[] latest = {null};
        Exam exam = new Exam(instrument, span, found -> latest[0] = found, reason -> done.complete(Optional.empty()), () -> done.complete(Optional.ofNullable(latest[0])));
        later(() -> begin(exam));
        try {
            return done.get(PATIENCE.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException unfinished) {
            LOG.log(System.Logger.Level.DEBUG, "The case is told unfinished", unfinished);
        } finally {
            later(() -> end(exam));
        }
        return Optional.ofNullable(latest[0]);
    }

    @Override public Map<PullbackSpan, Double> changes(Instrument instrument) {
        String isin = instrument.isin().strip().toUpperCase(java.util.Locale.ROOT);
        if (isin.isEmpty()) return Map.of();
        PriceBars known = on(() -> boards.values().stream().map(board -> board.stock(isin)).filter(Objects::nonNull).map(stock -> stock.bars).findFirst().orElse(null));
        if (known != null) return changes(known);
        HomeMarket home = parts.markets().market(isin, instrument.currency());
        return series(isin, instrument.name(), home, HistoryKeeper.FIRST_SESSIONS).map(series -> changes(PriceBars.of(series.bars()))).orElse(Map.of());
    }

    @Override public Subscription examine(Instrument instrument, PullbackSpan span, Consumer<PullbackCase> listener, Consumer<String> nothing) {
        Exam exam = new Exam(instrument, span, listener, nothing, () -> { });
        later(() -> begin(exam));
        return () -> later(() -> end(exam));
    }

    @Override public void askAgain() {
        later(() -> {
            causes.askAgain();
            // The sentence of the language model was written about what was known then.
            for (Exam exam : exams) exam.writerAsked = false;
            refresh(0);
        });
    }

    /** What happens every half minute, now. */
    @Override public void lookAgain() {
        later(this::upkeep);
    }

    @Override public void mark(Pullback pullback, PullbackMark.Kind kind) {
        later(() -> {
            List<PullbackMark> kept = new ArrayList<>(marks());
            LocalDate day = pullback.drop().worstDay();
            PullbackMark before = kept.stream().filter(mark -> mark.about(pullback.isin(), day)).findFirst().orElse(null);
            // Having looked at it takes nothing back that the user decided.
            if (before != null && kind == PullbackMark.Kind.SEEN || before != null && before.kind() == kind) return;
            kept.remove(before);
            if (kind != null) kept.addFirst(before != null ? before.as(kind) : marked(pullback, kind));
            marks = List.copyOf(kept.subList(0, Math.min(kept.size(), MOST_MARKS)));
            parts.store().saveMarks(marks);
            refresh(0);
        });
    }

    @Override public void forget(PullbackMark mark) {
        later(() -> {
            List<PullbackMark> kept = marks().stream().filter(each -> !each.about(mark.isin(), mark.fallDay())).toList();
            if (kept.size() == marks().size()) return;
            marks = kept;
            parts.store().saveMarks(marks);
            refresh(0);
        });
    }

    private PullbackMark marked(Pullback pullback, PullbackMark.Kind kind) {
        PullbackStock stock = pullback.stock();
        return new PullbackMark(kind, stock.isin(), stock.name(), stock.instrument().id(), stock.listing(), stock.market(), pullback.drop().worstDay(),
                pullback.span(), pullback.drop().percent(), pullback.drop().price(), pullback.drop().until(), clock.instant(),
                pullback.finding().done() ? pullback.finding().brief() : "", pullback.verdict() == null ? "" : pullback.verdict().text());
    }

    /** What became of a marked stock until a day. */
    private record Since(PullbackMark mark, HomeMarket home, int sessions, LocalDate day, double percent) { }

    @Override public List<PullbackReview> reviews() {
        List<Since> all = new ArrayList<>();
        for (PullbackMark mark : on(() -> List.copyOf(marks()))) since(mark, home(mark)).ifPresent(all::add);
        Map<String, LocalDate> until = new HashMap<>();
        for (Since each : all) until.merge(each.home.id(), each.day, (one, other) -> one.isAfter(other) ? one : other);
        Map<String, Optional<PriceBars>> indexes = new HashMap<>();
        List<PullbackReview> reviews = new ArrayList<>();
        for (Since each : all) {
            Double market = indexes.computeIfAbsent(each.home.id(), id -> index(each.home, until.get(id))).map(index -> MarketBoard.change(index, each.mark.markedDay(), each.day)).orElseGet(() -> on(() -> {
                MarketBoard board = boards.get(each.home.id());
                return board == null ? null : board.marketChange(each.mark.markedDay(), each.day);
            }));
            reviews.add(new PullbackReview(each.mark, each.sessions, each.day, each.percent, market));
        }
        reviews.sort(Comparator.comparing((PullbackReview review) -> review.mark().markedAt()).reversed());
        return reviews;
    }

    private Optional<Since> since(PullbackMark mark, HomeMarket home) {
        PriceBars bars = bars(mark, home).orElse(null);
        int then = bars == null ? -1 : bars.at(mark.markedDay());
        int now = bars == null ? -1 : Math.min(bars.last(), then + PullbackReview.AFTER);
        if (then < 0 || now <= then) return Optional.empty();
        // What was paid then, in today's shares when they were split since.
        double paid = mark.price() * bars.close(then) / bars.rawClose(then);
        return Optional.of(new Since(mark, home, bars.last() - then, bars.day(now), (bars.close(now) / paid - 1) * 100));
    }

    /** The prices of a marked stock. The source is asked only while there is something to come that the user is waiting for. */
    private Optional<PriceBars> bars(PullbackMark mark, HomeMarket home) {
        Optional<PriceBars> stored = stored(new Member(mark.isin(), mark.name(), home, "")).map(series -> PriceBars.of(series.bars()));
        boolean over = stored.filter(bars -> bars.at(mark.markedDay()) >= 0 && bars.last() - bars.at(mark.markedDay()) >= PullbackReview.AFTER).isPresent();
        if (over || stored.isPresent() && mark.kind() == PullbackMark.Kind.SEEN) return stored;
        return series(mark.isin(), mark.name(), home, HistoryKeeper.FIRST_SESSIONS).map(series -> PriceBars.of(series.bars())).or(() -> stored);
    }

    /** The index of a market, from the source when what is stored does not reach this day. */
    private Optional<PriceBars> index(HomeMarket home, LocalDate day) {
        return parts.markets().benchmark(home).flatMap(benchmark -> {
            Member member = new Member(benchmark.isin(), benchmark.name(), benchmark.market(), "");
            Optional<PriceBars> stored = stored(member).map(series -> PriceBars.of(series.bars()));
            if (stored.filter(bars -> !bars.day(bars.last()).isBefore(day)).isPresent()) return stored;
            return series(benchmark.isin(), benchmark.name(), benchmark.market(), HistoryKeeper.FIRST_SESSIONS).map(series -> PriceBars.of(series.bars())).or(() -> stored);
        });
    }

    private HomeMarket home(PullbackMark mark) {
        HomeMarket home = parts.markets().market(mark.isin(), mark.listing().currency());
        for (HomeMarket known : on(() -> boards.values().stream().map(board -> board.home).toList())) if (known.id().equals(mark.market())) return known;
        return home;
    }

    @Override public void close() {
        stopListening.run();
        later(() -> {
            views.values().forEach(this::hide);
            quotes.close();
        });
        own.shutdown();
        readers.shutdownNow();
        researchers.shutdownNow();
    }

    private boolean online() {
        return parts.online() == null || parts.online().getAsBoolean();
    }

    // ---- one thread

    private void later(Runnable task) {
        try {
            own.execute(guarded(task));
        } catch (RejectedExecutionException closed) {
            LOG.log(System.Logger.Level.DEBUG, "The radar is closed", closed);
        }
    }

    /** An unexpected failure must not stop everything that comes after it. */
    private static Runnable guarded(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RejectedExecutionException closed) {
                LOG.log(System.Logger.Level.DEBUG, "The radar is closed", closed);
            } catch (RuntimeException unexpected) {
                LOG.log(System.Logger.Level.WARNING, "Rücksetzer: Schritt fehlgeschlagen.", unexpected);
            }
        };
    }

    private <T> T on(java.util.concurrent.Callable<T> question) {
        try {
            return own.submit(question).get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abgebrochen.");
        } catch (ExecutionException failed) {
            throw failed.getCause() instanceof RuntimeException known ? known : new IllegalStateException(failed.getCause());
        }
    }

    /** Works everything out again after the given time, or earlier when somebody asked for that. */
    private void refresh(long delay) {
        long at = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delay);
        if (next != null && !next.isDone()) {
            if (nextAt - at <= 0) return;
            next.cancel(false);
        }
        nextAt = at;
        try {
            next = own.schedule(guarded(this::work), delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException closed) {
            next = null;
        }
    }

    private void work() {
        next = null;
        Instant now = clock.instant();
        quotes.take();
        for (View view : List.copyOf(views.values())) if (wanted(view, now)) compute(view);
        for (Exam exam : List.copyOf(exams)) compute(exam);
        follow(now);
    }

    private static boolean wanted(View view, Instant now) {
        return !view.followers.isEmpty() || view.keptUntil.isAfter(now);
    }

    /** Lets go of what nobody looks at any more, and looks for what has become old. */
    private void upkeep() {
        Instant now = clock.instant();
        for (View view : List.copyOf(views.values())) {
            if (!wanted(view, now)) {
                views.remove(key(view.universe, view.span));
                told.remove(key(view.universe, view.span));
            }
            // The members may have come in or changed: a watchlist, an index collected just now.
            else members(view);
        }
        Set<String> used = new HashSet<>();
        for (View view : views.values()) for (Member member : view.members) used.add(member.market().id());
        for (Exam exam : exams) if (exam.board != null) used.add(exam.board.home.id());
        for (String id : used) boardUsed.put(id, now);
        for (String id : List.copyOf(boards.keySet())) {
            if (Duration.between(boardUsed.getOrDefault(id, now), now).compareTo(PRICES_KEPT) <= 0) continue;
            boards.remove(id);
            boardUsed.remove(id);
            regions.remove(id);
            indexAsked.remove(id);
        }
        for (MarketBoard board : boards.values()) {
            if (online() && board.indexBehind() && Duration.between(indexAsked.getOrDefault(board.home.id(), Instant.EPOCH), now).compareTo(INDEX_AGAIN) >= 0) index(board.home);
        }
        // What had no prices yesterday may have some today.
        missing.clear();
        causes.tidy();
        if (!views.isEmpty() || !exams.isEmpty()) refresh(0);
        else quotes.keep(Map.of());
    }

    // ---- members and prices

    private static String key(PullbackUniverse universe, PullbackSpan span) {
        return universe.id() + "|" + span.id();
    }

    private View view(PullbackUniverse universe, PullbackSpan span) {
        View view = views.get(key(universe, span));
        if (view != null) return view;
        view = new View(universe, span);
        View open = view;
        // The same stocks over another span are there already.
        views.values().stream().filter(other -> other.universe.equals(universe) && other.membersKnown).findFirst().ifPresent(other -> {
            open.members = other.members;
            open.membersKnown = true;
            open.ownReadAt = other.ownReadAt;
            open.ownRead.addAll(other.ownRead);
        });
        views.put(key(universe, span), view);
        for (String group : parts.markets().groups(universe)) if (parts.keeper() != null) parts.keeper().want(OWNER, group, HistoryKeeper.ALL_SESSIONS);
        members(view);
        return view;
    }

    /** The collector reads what is on screen first; the last group shown is read first, so the best known index comes last here. */
    private void show(View view) {
        if (parts.keeper() == null) return;
        for (String group : parts.markets().groups(view.universe).reversed()) parts.keeper().show(OWNER + ":" + group, group);
    }

    private void hide(View view) {
        if (parts.keeper() == null) return;
        Set<String> needed = new HashSet<>();
        for (View other : views.values()) if (other != view && !other.followers.isEmpty()) needed.addAll(parts.markets().groups(other.universe));
        for (String group : parts.markets().groups(view.universe)) if (!needed.contains(group)) parts.keeper().hide(OWNER + ":" + group);
    }

    private void members(View view) {
        if (view.asking) return;
        view.asking = true;
        readers.execute(() -> {
            List<Member> found = null;
            try {
                found = parts.markets().members(view.universe);
            } catch (RuntimeException unavailable) {
                LOG.log(System.Logger.Level.DEBUG, "No members for " + view.universe.id(), unavailable);
            }
            List<Member> members = found;
            later(() -> {
                view.asking = false;
                List<Member> before = view.membersKnown ? view.members : null;
                view.membersKnown = true;
                boolean own = view.universe.equals(PullbackUniverse.MINE);
                // An index that cannot be read for a moment keeps its members; only the user's own list may be empty.
                if (members != null && (own || !members.isEmpty())) view.members = members;
                if (own) load(due(view), true);
                load(view.members, false);
                view.members.stream().map(Member::market).distinct().forEach(this::region);
                if (!view.members.equals(before)) refresh(0);
            });
        });
    }

    /**
     * The user's own stocks belong to no index the collector follows, so the source is asked here: about a new one at
     * once, about the others every now and then. Asked in vain without a connection, they would wait for the next turn
     * after the login; so that does not count.
     */
    private List<Member> due(View view) {
        if (!online()) return List.of();
        Instant now = clock.instant();
        if (Duration.between(view.ownReadAt, now).compareTo(OWN_AGAIN) >= 0) {
            view.ownReadAt = now;
            view.ownRead.clear();
        }
        return view.members.stream().filter(member -> view.ownRead.add(member.isin())).toList();
    }

    /** The other stocks of a home market, from disk only: they are what a fall is compared with. */
    private Region region(HomeMarket home) {
        Region region = regions.computeIfAbsent(home.id(), id -> new Region());
        if (region.asked) return region;
        region.asked = true;
        index(home);
        readers.execute(() -> {
            Map<String, Member> found = new LinkedHashMap<>();
            for (PullbackUniverse universe : List.of(PullbackUniverse.USA, PullbackUniverse.GERMANY, PullbackUniverse.EUROPE)) {
                try {
                    for (Member member : parts.markets().members(universe)) if (member.market().id().equals(home.id())) found.putIfAbsent(member.isin(), member);
                } catch (RuntimeException unavailable) {
                    LOG.log(System.Logger.Level.DEBUG, "No members for " + universe.id(), unavailable);
                }
            }
            later(() -> {
                region.members = List.copyOf(found.values());
                load(region.members, false);
                refresh(SOON);
            });
        });
        return region;
    }

    /** All stocks of the market are there, as far as they are stored. */
    private boolean complete(HomeMarket home) {
        Region region = regions.get(home.id());
        if (region == null || region.members == null) return false;
        // Once they were all there they stay, also while single ones are read again.
        if (!region.complete) region.complete = region.members.stream().noneMatch(member -> reading.contains(id(home, member.isin())));
        return region.complete;
    }

    private MarketBoard board(HomeMarket home) {
        boardUsed.put(home.id(), clock.instant());
        return boards.computeIfAbsent(home.id(), id -> new MarketBoard(home, clock));
    }

    private static String id(HomeMarket home, String isin) {
        return home.id() + "/" + isin;
    }

    /** @param ask whether the source may be asked for what is not stored or is out of date */
    private void load(Collection<Member> members, boolean ask) {
        for (Member member : members) {
            String id = id(member.market(), member.isin());
            boolean known = board(member.market()).stock(member.isin()) != null || missing.contains(id);
            if (known && !ask || !reading.add(id)) continue;
            read(member, ask);
        }
    }

    private void read(Member member, boolean ask) {
        readers.execute(() -> {
            Optional<DailySeries> stored = stored(member);
            PriceBars bars = stored.map(series -> PriceBars.of(series.bars())).orElse(null);
            later(() -> {
                if (bars != null) put(member, stored.get(), bars);
                if (!ask) finished(member, bars == null);
                refresh(SOON);
            });
            if (!ask) return;
            Optional<DailySeries> asked = series(member.isin(), member.name(), member.market(), HistoryKeeper.FIRST_SESSIONS);
            // The answer may reach less far back than what is stored; the store has both.
            Optional<DailySeries> whole = asked.isEmpty() ? asked : stored(member).or(() -> asked);
            PriceBars fresh = whole.map(series -> PriceBars.of(series.bars())).orElse(null);
            later(() -> {
                if (fresh != null) put(member, whole.get(), fresh);
                finished(member, fresh == null && bars == null);
                refresh(SOON);
            });
        });
    }

    private void finished(Member member, boolean nothing) {
        String id = id(member.market(), member.isin());
        reading.remove(id);
        if (nothing) missing.add(id);
        if (outdated.remove(id) && reading.add(id)) read(member, false);
    }

    private Optional<DailySeries> stored(Member member) {
        try {
            return parts.history().stored(member.isin(), member.market()).filter(series -> !series.bars().isEmpty());
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private Optional<DailySeries> series(String isin, String name, HomeMarket home, int sessions) {
        try {
            return parts.history().series(isin, name, home, sessions).filter(series -> !series.bars().isEmpty());
        } catch (RuntimeException unavailable) {
            LOG.log(System.Logger.Level.DEBUG, "No daily prices for " + isin, unavailable);
            return Optional.empty();
        }
    }

    private void put(Member member, DailySeries series, PriceBars bars) {
        MarketBoard.Stock known = board(member.market()).stock(member.isin());
        board(member.market()).put(known != null ? known.stock : stock(member, series), bars, series.checkedAt());
        missing.remove(id(member.market(), member.isin()));
    }

    private PullbackStock stock(Member member, DailySeries series) {
        Listing listing = series.listing();
        String name = member.name().equals(member.isin()) ? series.name() : member.name();
        Instrument instrument = new Instrument(series.instrumentId(), series.name(), listing.venue(), listing.currency(), member.isin(), series.wkn(),
                listing.priceFactor() == null ? BigDecimal.ONE : listing.priceFactor(), List.of(listing.exchangeId()), series.symbol(), "");
        return new PullbackStock(member.isin(), name, instrument, listing, parts.markets().sector(member.isin()), member.market().id());
    }

    /** The collector has new days or a newer price of today. */
    private void reread(Set<String> isins) {
        Map<String, Member> wanted = new LinkedHashMap<>();
        for (View view : views.values()) for (Member member : view.members) if (isins.contains(member.isin())) wanted.putIfAbsent(id(member.market(), member.isin()), member);
        for (Region region : regions.values()) {
            if (region.members == null) continue;
            for (Member member : region.members) if (isins.contains(member.isin())) wanted.putIfAbsent(id(member.market(), member.isin()), member);
        }
        for (Map.Entry<String, Member> each : wanted.entrySet()) {
            if (reading.add(each.getKey())) read(each.getValue(), false);
            else outdated.add(each.getKey());
        }
    }

    /** Once the collector is through with a market, whatever had no prices at the first look is looked up again before the list calls itself complete. */
    private void collected(HistoryKeeper.Progress progress) {
        HistoryKeeper.Progress before = heard.put(progress.groupId(), progress);
        if (progress.state() == HistoryKeeper.State.READY && (before == null || before.state() != HistoryKeeper.State.READY)) {
            missing.clear();
            for (View view : views.values()) load(view.members, false);
            for (Region region : regions.values()) if (region.members != null) load(region.members, false);
        }
        refresh(SOON);
    }

    /** The index a market is measured by: what is stored at once, then what the source has. */
    private void index(HomeMarket home) {
        // Without a connection only what is stored is read, and the first look after the login asks for the rest.
        if (online()) indexAsked.put(home.id(), clock.instant());
        parts.markets().benchmark(home).ifPresent(benchmark -> readers.execute(() -> {
            Member member = new Member(benchmark.isin(), benchmark.name(), benchmark.market(), "");
            stored(member).ifPresent(series -> put(home, benchmark, series));
            series(benchmark.isin(), benchmark.name(), benchmark.market(), HistoryKeeper.ALL_SESSIONS).ifPresent(series -> put(home, benchmark, series));
        }));
    }

    private void put(HomeMarket home, PullbackMarkets.Benchmark benchmark, DailySeries series) {
        PriceBars bars = PriceBars.of(series.bars());
        later(() -> {
            board(home).index(benchmark.name(), bars, series.checkedAt());
            quotes.index(home.id(), series.listing());
            refresh(SOON);
        });
    }

    // ---- the list

    private PullbackList empty(PullbackUniverse universe, PullbackSpan span, int members) {
        return new PullbackList(universe, span, List.of(), 0, new Progress(PullbackList.State.LOADING, members, 0, 0, 0, ""), "", null, null, clock.instant());
    }

    private record Fallen(MarketBoard board, MarketBoard.Stock stock, Fall fall, LocalDate day) { }

    private void compute(View view) {
        Map<MarketBoard, List<MarketBoard.Stock>> byMarket = new LinkedHashMap<>();
        int readNow = 0, pending = 0;
        for (Member member : view.members) {
            MarketBoard board = board(member.market());
            MarketBoard.Stock stock = board.stock(member.isin());
            if (reading.contains(id(member.market(), member.isin()))) pending++;
            if (stock == null) continue;
            byMarket.computeIfAbsent(board, key -> new ArrayList<>()).add(stock);
        }
        boolean loading = pending > 0 || online() && collecting(view);
        // A list that calls itself complete is compared with everything, not with what was there first.
        if (view.loading && !loading) byMarket.keySet().forEach(MarketBoard::settled);
        view.loading = loading;
        List<Fallen> fallen = new ArrayList<>();
        LocalDate newest = null;
        for (Map.Entry<MarketBoard, List<MarketBoard.Stock>> market : byMarket.entrySet()) {
            LocalDate day = market.getKey().day(market.getValue());
            if (day == null) continue;
            if (newest == null || day.isAfter(newest)) newest = day;
            for (MarketBoard.Stock stock : market.getValue()) {
                Fall fall = market.getKey().fall(stock, view.span, day);
                if (fall == null) continue;
                readNow++;
                if (fall.raw() <= PullbackDrop.LEAST) fallen.add(new Fallen(market.getKey(), stock, fall, day));
            }
        }
        fallen.sort(Comparator.comparingDouble(each -> each.fall().raw()));
        List<Pullback> rows = new ArrayList<>();
        int searched = 0, toSearch = 0;
        for (Fallen each : fallen.subList(0, Math.min(view.asked, fallen.size()))) {
            MarketBoard.Reading reading = each.board().read(each.stock(), view.span, each.fall(), each.day(), parts.companies(), complete(each.board().home));
            // What moves every other day anyway needs no reason.
            boolean worth = !noLoss(reading) && !view.span.slight(reading.drop().percent());
            boolean counted = worth && (toSearch < SEARCHED || view.wished.contains(each.stock().stock.isin()));
            CauseDesk.Depth depth = counted ? CauseDesk.Depth.LIGHT : CauseDesk.Depth.MEMORY;
            // The first list is told before anybody is asked, so it stands at once.
            if (worth && view.latest != null) {
                causes.search(each.stock().stock, reading.drop().worstDay(), reading.days(), depth, () -> refresh(SOON));
            }
            if (counted) {
                toSearch++;
                if (causes.searched(each.stock().stock.isin(), reading.drop().worstDay(), CauseDesk.Depth.LIGHT)) searched++;
            }
            rows.add(row(reading, finding(reading), parts.companies().facts(each.stock().stock, false)));
        }
        MarketBoard main = byMarket.keySet().stream().max(Comparator.comparingInt(board -> byMarket.get(board).size())).orElse(null);
        PullbackList list = new PullbackList(view.universe, view.span, rows, fallen.size(), progress(view, readNow, loading, searched, toSearch, newest),
                main == null ? "" : main.marketName(main.day(byMarket.get(main))), main == null ? null : main.marketChange(view.span, main.day(byMarket.get(main))), newest, clock.instant());
        PullbackList before = view.latest;
        view.latest = list;
        told.put(key(view.universe, view.span), list);
        if (before != null && same(before, list)) return;
        for (Follower follower : List.copyOf(view.followers)) tell(follower, list);
        // Now the reasons may be looked for.
        if (before == null) refresh(0);
    }

    private static boolean noLoss(MarketBoard.Reading reading) {
        return reading.adjustment() != null && reading.adjustment().explains(reading.drop().percent());
    }

    private Pullback row(MarketBoard.Reading reading, CauseFinding finding, PullbackFacts facts) {
        PullbackVerdict verdict = Judge.verdict(facts(reading, finding, facts));
        PullbackMark mark = marks().stream().filter(each -> each.about(reading.stock().stock.isin(), reading.drop().worstDay())).findFirst().orElse(null);
        return new Pullback(reading.stock().stock, reading.span(), reading.drop(), MarketBoard.line(reading.bars(), reading.span()), reading.parts(), reading.adjustment(),
                finding, cases(reading, finding), verdict, reading.trend().turn(), mark);
    }

    /** A company that may be lost is not one of many that fell; what became of those says nothing about it. */
    private static SimilarCases cases(MarketBoard.Reading reading, CauseFinding finding) {
        return finding.grave().isPresent() ? null : reading.cases();
    }

    private static PullbackPlan plan(MarketBoard.Reading reading, CauseFinding finding) {
        return finding.grave().isPresent() ? null : reading.plan();
    }

    private Judge.Facts facts(MarketBoard.Reading reading, CauseFinding finding, PullbackFacts company) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), board(reading).calendar().zone());
        return new Judge.Facts(reading.span(), reading.drop(), reading.stock().stock.currency(), reading.parts(), reading.adjustment(), reading.trend(), plan(reading, finding), cases(reading, finding), finding, company, today);
    }

    private MarketBoard board(MarketBoard.Reading reading) {
        return boards.get(reading.stock().stock.market());
    }

    /** What the reports and the prices together say about the reason. */
    private CauseFinding finding(MarketBoard.Reading reading) {
        String isin = reading.stock().stock.isin();
        LocalDate day = reading.drop().worstDay();
        CauseResearch research = causes.research(isin, day);
        List<CauseCandidate> candidates = research == null ? List.of() : research.candidates();
        CauseFinding found = finder.find(reading.stock().stock.name(), reading.drop(), reading.days(), reading.parts(), reading.adjustment(), candidates,
                research == null ? List.of() : research.silent(), board(reading).calendar().zone(), research == null ? null : research.at());
        // On a quiet day there is always some report; that it explains nothing would go unnoticed.
        if (reading.span().slight(reading.drop().percent()) && !noLoss(reading)) found = found.weighty(WEIGHTY);
        else if (research != null) found = research.write(found);
        if (causes.searching(isin, day)) return found.searching();
        // Nobody has asked the news yet, so "no reason" would be a claim.
        boolean asked = causes.searched(isin, day, CauseDesk.Depth.LIGHT);
        return !asked && found.state() == CauseFinding.State.NONE ? CauseFinding.OPEN : found;
    }

    private Progress progress(View view, int readNow, boolean loading, int searched, int toSearch, LocalDate day) {
        int members = view.members.size();
        if (!view.membersKnown) return new Progress(PullbackList.State.LOADING, 0, 0, 0, 0, "");
        boolean online = online();
        if (members == 0 && view.universe.equals(PullbackUniverse.MINE)) {
            return online ? new Progress(PullbackList.State.UNKNOWN, 0, 0, 0, 0, "Auf der Watchlist und im Depot liegt noch keine Aktie.")
                    : new Progress(PullbackList.State.OFFLINE, 0, 0, 0, 0, "Auf der Watchlist liegt noch keine Aktie. Dein Depot kommt nach der Anmeldung dazu.");
        }
        if (members == 0) return new Progress(PullbackList.State.UNKNOWN, 0, 0, 0, 0, "Welche Werte zu „" + view.universe.label() + "“ gehören, ist noch nicht geladen.");
        if (loading) return new Progress(PullbackList.State.LOADING, members, readNow, searched, toSearch, "");
        if (!online) {
            return new Progress(PullbackList.State.OFFLINE, members, readNow, searched, toSearch,
                    day == null ? "Noch keine Kurse gespeichert. Nach der Anmeldung kommen sie von selbst." : "Keine Verbindung, Kurse vom " + PullbackText.day(day));
        }
        return new Progress(PullbackList.State.READY, members, readNow, searched, toSearch, readNow == 0 ? "Zu diesen Werten gibt es noch keine Kurse." : "");
    }

    private boolean collecting(View view) {
        if (parts.keeper() == null) return false;
        // Right after the start the collector has not looked at the market yet; "there are no prices" would be a claim.
        boolean starting = System.nanoTime() - view.openedAt < COLLECTOR_STARTS;
        return parts.markets().groups(view.universe).stream().map(group -> heard.containsKey(group) ? heard.get(group) : parts.keeper().progress(group).orElse(null))
                .anyMatch(progress -> collecting(progress, starting));
    }

    /**
     * Asked while the broker can be reached: a collector that says otherwise has not noticed the connection yet and goes on in a moment.
     *
     * @param progress what the collector says about a market; null while it says nothing
     */
    static boolean collecting(HistoryKeeper.Progress progress, boolean starting) {
        if (progress == null) return starting;
        return (progress.state() == HistoryKeeper.State.LOADING || progress.state() == HistoryKeeper.State.OFFLINE) && progress.current() < progress.reachable();
    }

    private static boolean same(PullbackList one, PullbackList other) {
        return one.rows().equals(other.rows()) && one.fallen() == other.fallen() && one.progress().equals(other.progress()) && one.market().equals(other.market())
                && Objects.equals(one.change(), other.change()) && Objects.equals(one.day(), other.day());
    }

    /** As many rows as somebody wants. A list worked out for fewer than that is not finished for them: the others follow. */
    private static PullbackList cut(PullbackList list, int limit) {
        if (list.rows().size() > limit) return list.with(list.rows().subList(0, Math.max(0, limit)));
        if (list.rows().size() >= Math.min(Math.min(limit, MOST_ROWS), list.fallen())) return list;
        Progress known = list.progress();
        return new PullbackList(list.universe(), list.span(), list.rows(), list.fallen(), new Progress(PullbackList.State.LOADING, known.members(), known.read(), known.searched(), known.toSearch(), ""),
                list.market(), list.change(), list.day(), list.at());
    }

    private static void tell(Follower follower, PullbackList list) {
        try {
            follower.listener().accept(cut(list, follower.limit()));
        } catch (RuntimeException broken) {
            LOG.log(System.Logger.Level.WARNING, "Rücksetzer: Eine Anzeige konnte die Liste nicht übernehmen.", broken);
        }
    }

    // ---- one stock

    private void begin(Exam exam) {
        String isin = exam.instrument.isin().strip().toUpperCase(java.util.Locale.ROOT);
        if (isin.isEmpty()) {
            exam.nothing.accept("Zu „" + exam.instrument.name() + "“ ist keine ISIN bekannt, deshalb findet das Programm keine Tageskurse.");
            return;
        }
        exams.add(exam);
        for (MarketBoard board : boards.values()) {
            if (board.stock(isin) == null) continue;
            begin(exam, board, board.stock(isin));
            return;
        }
        HomeMarket home = parts.markets().market(isin, exam.instrument.currency());
        Member member = new Member(isin, exam.instrument.name(), home, "");
        region(home);
        readers.execute(() -> {
            Optional<DailySeries> stored = stored(member);
            Optional<DailySeries> series = stored.isPresent() ? stored : series(isin, member.name(), home, HistoryKeeper.FIRST_SESSIONS);
            PriceBars bars = series.map(found -> PriceBars.of(found.bars())).orElse(null);
            later(() -> {
                if (exam.closed) return;
                if (bars == null) {
                    exams.remove(exam);
                    exam.nothing.accept("Zu „" + exam.instrument.name() + "“ gibt es " + (online() ? "keine Tageskurse." : "noch keine Tageskurse. Nach der Anmeldung kommen sie von selbst."));
                    return;
                }
                put(member, series.get(), bars);
                begin(exam, board(home), board(home).stock(isin));
            });
            // What was stored may be some days old, and ten years tell more than one.
            if (series.isPresent()) {
                series(isin, member.name(), home, HistoryKeeper.ALL_SESSIONS).ifPresent(whole -> {
                    PriceBars deep = PriceBars.of(whole.bars());
                    later(() -> {
                        put(member, whole, deep);
                        refresh(SOON);
                    });
                });
            }
        });
    }

    private void begin(Exam exam, MarketBoard board, MarketBoard.Stock stock) {
        exam.board = board;
        exam.stock = stock;
        region(board.home);
        refresh(0);
    }

    private void end(Exam exam) {
        exam.closed = true;
        exams.remove(exam);
    }

    private void compute(Exam exam) {
        if (exam.stock == null || exam.closed || exam.stock.bars.size() == 0) return;
        LocalDate until = listed(exam).orElse(exam.stock.bars.day(exam.stock.bars.last()));
        Fall fall = Fall.of(exam.stock.bars.until(until), exam.span).orElse(null);
        if (fall == null) {
            exams.remove(exam);
            exam.nothing.accept("Von „" + exam.stock.stock.name() + "“ gibt es noch zu wenige Tageskurse.");
            return;
        }
        boolean complete = complete(exam.board.home);
        MarketBoard.Reading reading = exam.board.read(exam.stock, exam.span, fall, until, parts.companies(), complete);
        PullbackStock stock = exam.stock.stock;
        LocalDate worst = reading.drop().worstDay();
        boolean fell = reading.drop().fell();
        if (fell) causes.search(stock, worst, reading.days(), CauseDesk.Depth.FULL, () -> refresh(0));
        if (!exam.factsAsked) ask(exam);
        CauseFinding finding = finding(reading);
        boolean researched = !fell || causes.searched(stock.isin(), worst, CauseDesk.Depth.FULL);
        if (researched && complete && !exam.writerAsked) {
            exam.writerAsked = true;
            exam.writerDone = !fell || exam.span.slight(reading.drop().percent()) || !causes.write(stock, reading.drop(), reading.parts(), finding, () -> {
                exam.writerDone = true;
                refresh(0);
            });
        }
        PullbackFacts facts = exam.factsDone ? exam.facts : parts.companies().facts(stock, false);
        Pullback pullback = row(reading, finding, facts);
        Instant at = exam.told == null ? clock.instant() : exam.told.at();
        PullbackCase found = new PullbackCase(pullback, MarketBoard.days(reading.bars(), fall.from()), reading.trend(), plan(reading, finding),
                Judge.points(facts(reading, finding, facts)), notes(finding), changes(exam.stock.bars.until(until)), at);
        if (!found.equals(exam.told)) {
            exam.told = new PullbackCase(pullback, found.days(), found.trend(), found.plan(), found.points(), found.notes(), found.changes(), clock.instant());
            exam.listener.accept(exam.told);
        }
        if (!exam.complete && researched && complete && exam.factsDone && exam.writerDone) {
            exam.complete = true;
            exam.settled.run();
        }
    }

    /** The day a list on screen speaks of, so that the detail beside it means the same fall. */
    private Optional<LocalDate> listed(Exam exam) {
        String isin = exam.stock.stock.isin();
        for (View view : views.values()) {
            if (view.span != exam.span || view.followers.isEmpty() || view.latest == null) continue;
            for (Pullback row : view.latest.rows()) if (row.isin().equals(isin)) return Optional.of(row.drop().until());
        }
        return Optional.empty();
    }

    private void ask(Exam exam) {
        exam.factsAsked = true;
        researchers.execute(() -> {
            PullbackFacts facts = PullbackFacts.NONE;
            try {
                facts = parts.companies().facts(exam.stock.stock, true);
            } catch (RuntimeException unavailable) {
                LOG.log(System.Logger.Level.DEBUG, "No company facts for " + exam.stock.stock.isin(), unavailable);
            }
            PullbackFacts known = facts;
            later(() -> {
                exam.facts = known;
                exam.factsDone = true;
                refresh(0);
            });
        });
    }

    private static Map<PullbackSpan, Double> changes(PriceBars bars) {
        Map<PullbackSpan, Double> changes = new EnumMap<>(PullbackSpan.class);
        for (PullbackSpan span : PullbackSpan.values()) Fall.of(bars, span).ifPresent(fall -> changes.put(span, fall.raw()));
        return changes;
    }

    private static List<String> notes(CauseFinding finding) {
        return finding.silent();
    }

    // ---- running prices and marks

    /** Follows the prices of what is on screen: the stocks looked at, then the first rows. */
    private void follow(Instant now) {
        Map<String, QuoteDesk.Wanted> wanted = new LinkedHashMap<>();
        for (Exam exam : exams) if (exam.stock != null) wanted.put(id(exam.board.home, exam.stock.stock.isin()), new QuoteDesk.Wanted(exam.board, exam.stock));
        for (View view : views.values()) {
            if (view.followers.isEmpty() || view.latest == null) continue;
            for (Pullback row : view.latest.rows()) {
                if (wanted.size() >= MOST_QUOTES) break;
                MarketBoard board = boards.get(row.stock().market());
                MarketBoard.Stock stock = board == null ? null : board.stock(row.isin());
                if (stock != null) wanted.putIfAbsent(id(board.home, row.isin()), new QuoteDesk.Wanted(board, stock));
            }
        }
        quotes.keep(wanted);
        Set<MarketBoard> shown = new LinkedHashSet<>();
        for (QuoteDesk.Wanted each : wanted.values()) shown.add(each.board());
        quotes.indexes(shown);
        for (View view : views.values()) if (!view.followers.isEmpty()) sweep(view, now);
    }

    /**
     * The collected daily prices may lack the running day, depending on the source. Then the list would show
     * yesterday's falls all day, so every stock is asked once for its price, a few at a time.
     */
    private void sweep(View view, Instant now) {
        if (!view.membersKnown || view.members.isEmpty() || collecting(view) || !online()) return;
        Map<MarketBoard, List<MarketBoard.Stock>> behind = new LinkedHashMap<>();
        for (Member member : view.members) {
            MarketBoard board = boards.get(member.market().id());
            MarketBoard.Stock stock = board == null ? null : board.stock(member.isin());
            if (stock != null) behind.computeIfAbsent(board, key -> new ArrayList<>()).add(stock);
        }
        behind.forEach((board, stocks) -> {
            if (!board.calendar().inSession(now)) return;
            LocalDate today = board.calendar().dayOf(now);
            List<MarketBoard.Stock> without = stocks.stream().filter(stock -> stock.stored.size() > 0 && stock.stored.day(stock.stored.last()).isBefore(today)).toList();
            // When most of them have it, the collector is just reading the rest.
            if (without.size() * 2 > stocks.size() && quotes.sweep(board, without)) refresh(QuoteDesk.NO_ANSWER.toMillis());
        });
    }

    private List<PullbackMark> marks() {
        if (marks == null) marks = List.copyOf(parts.store().marks());
        return marks;
    }
}
