package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.screener.VolumeCurve;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * The one state that screener, sectors, market map and the advisors' tools look at: for every market in use the facts of
 * its shares, computed from the shared daily bars, the application's sectors and the companies' figures.
 *
 * <p>A market is read when somebody needs it ({@link #show}, {@link #need}) and kept from then on. The first state appears
 * while the rest is still being read; afterwards only the shares are read again whose days the {@link HistoryKeeper} says
 * have changed. Whatever was shown stays until something newer is there. Nothing here asks the broker.
 *
 * <p>May be used from any thread; listeners are called on the desk's own threads.
 */
public final class StockDesk implements AutoCloseable {
    public interface Listener {
        /** A newer state of the market is there. */
        default void changed(String market) {
        }

        /** The collection of the market's daily bars has moved on. */
        default void progressed(HistoryKeeper.Progress progress) {
        }

        /** Another market can be chosen, or one is gone. */
        default void marketsChanged() {
        }

        /** A window shows this market from now on. */
        default void shown(String market) {
        }
    }

    private static final int LANES = 3;
    private static final int BATCH = 48;
    private static final long PUBLISH_EVERY = Duration.ofMillis(700).toNanos();
    /** With so many of its shares a market can be judged while the rest is still being collected. */
    private static final double MOST = 0.7;
    /** Once the last day of a market is stored, its state follows within this time. */
    private static final Duration SETTLING = Duration.ofSeconds(2);

    private record Key(String home, String isin) {
    }

    private final DailyHistory history;
    private final HistoryKeeper keeper;
    private final StockMarkets markets;
    private final StockSectors sectors;
    private final FigureBook figures;
    private final ReportDates reports;
    private final Supplier<CurrencyRates> currencies;
    private final Clock clock;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService lanes = Executors.newFixedThreadPool(LANES, task -> thread(task, "stock-desk-read"));
    private final ExecutorService builder = Executors.newSingleThreadExecutor(task -> thread(task, "stock-desk"));

    private final Map<Key, StockFacts> stocks = new ConcurrentHashMap<>();
    private final Map<String, MarketFacts> facts = new ConcurrentHashMap<>();
    /** Markets somebody has asked for; they are kept current. */
    private final Set<String> used = ConcurrentHashMap.newKeySet();
    /** Guards the two sets below, which collect the work while the builder is busy. */
    private final Object work = new Object();
    private final Set<String> marketsToBuild = new LinkedHashSet<>();
    private final Set<String> sharesToRead = new LinkedHashSet<>();
    private boolean building;
    /** Shares whose company reports in another currency than its price has. */
    private final Set<String> foreign = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean following = new AtomicBoolean();
    /** From and to of the rates nobody knew when they were needed. */
    private final Set<List<String>> missing = ConcurrentHashMap.newKeySet();

    /** @param currencies the exchange rates; looked up when one is needed */
    StockDesk(DailyHistory history, HistoryKeeper keeper, StockMarkets markets, StockSectors sectors, FigureBook figures, ReportDates reports,
              Supplier<CurrencyRates> currencies, Clock clock) {
        this.history = history;
        this.keeper = keeper;
        this.markets = markets;
        this.sectors = sectors;
        this.figures = figures;
        this.reports = reports;
        this.currencies = currencies;
        this.clock = clock;
        builder.execute(figures::open);
        figures.onChange(isins -> later(Set.of(), isins));
        markets.onChange(() -> {
            // The members of a shown watchlist or index may be others now.
            later(used, Set.of());
            listeners.forEach(Listener::marketsChanged);
        });
        if (keeper != null) keeper.listen(new HistoryKeeper.Listener() {
            @Override public void updated(HistoryKeeper.Update update) {
                later(Set.of(), update.all());
            }

            @Override public void progressed(HistoryKeeper.Progress progress) {
                listeners.forEach(listener -> listener.progressed(progress));
            }
        });
    }

    private static Thread thread(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    }

    public StockMarkets markets() {
        return markets;
    }

    public void listen(Listener listener) {
        listeners.add(listener);
    }

    public void forget(Listener listener) {
        listeners.remove(listener);
    }

    /** The owner's window shows this market: its days are collected first, and it is read if it is not yet. */
    public void show(String owner, String market) {
        if (keeper != null) keeper.show(owner, market);
        need(market);
        if (markets.market(market)) listeners.forEach(listener -> listener.shown(market));
    }

    /** The owner's window is closed or out of sight. */
    public void hide(String owner) {
        if (keeper != null) keeper.hide(owner);
    }

    /** Keep the facts of this market from now on; they arrive through {@link Listener#changed}. */
    public void need(String market) {
        if (market != null && (used.add(market) || !facts.containsKey(market))) later(Set.of(market), Set.of());
    }

    /** The newest state; empty while nothing has been read yet. */
    public Optional<MarketFacts> facts(String market) {
        return market == null ? Optional.empty() : Optional.ofNullable(facts.get(market));
    }

    /**
     * The state of a market, waited for when it is not there yet. For worker threads, e.g. an advisor's tool. While
     * somebody waits, the days of this market are collected before those of others.
     *
     * @return empty when nothing of the market is known within that time
     */
    public Optional<MarketFacts> await(String market, Duration patience) {
        need(market);
        long until = System.nanoTime() + patience.toNanos();
        String owner = "await:" + market;
        boolean first = false;
        long behind = 0;
        try {
            while (true) {
                MarketFacts known = facts.get(market);
                long now = System.nanoTime();
                if (known != null && enough(known) || now > until) {
                    // The days are stored a moment before this state is computed from them.
                    if (known == null || now > until || !behind(known)) return Optional.ofNullable(known);
                    if (behind == 0) behind = now;
                    else if (now - behind > SETTLING.toNanos()) return Optional.of(known);
                } else {
                    behind = 0;
                }
                if (!first && keeper != null) {
                    first = true;
                    keeper.show(owner, market);
                }
                Thread.sleep(50);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Optional.ofNullable(facts.get(market));
        } finally {
            if (first) keeper.hide(owner);
        }
    }

    /** Whether waiting any longer would change little: most shares are there, or nobody is about to bring more. */
    private boolean enough(MarketFacts known) {
        int there = known.stocks().size();
        if (there >= known.members()) return true;
        if (busy()) return false;
        HistoryKeeper.State state = progress(known.code()).map(HistoryKeeper.Progress::state).orElse(HistoryKeeper.State.LOADING);
        return keeper == null || state != HistoryKeeper.State.LOADING || there >= known.members() * MOST;
    }

    /** Whether everything has been read, but not all of it has arrived in this state. */
    private boolean behind(MarketFacts known) {
        return progress(known.code()).filter(read -> read.state() == HistoryKeeper.State.READY && known.stocks().size() < read.current()).isPresent();
    }

    /** Whether something is still being read or computed. */
    public boolean busy() {
        synchronized (work) {
            return building;
        }
    }

    public Optional<HistoryKeeper.Progress> progress(String market) {
        return keeper == null || market == null ? Optional.empty() : keeper.progress(market);
    }

    /** A share together with a market it is part of, which is what it can be compared with. */
    public record Place(MarketFacts market, StockFacts stock) {
    }

    /** The share with this ticker in the first index whose state is known; asks nobody. */
    public Optional<Place> byTicker(String symbol) {
        if (symbol == null || symbol.isBlank()) return Optional.empty();
        return facts.values().stream().filter(market -> !market.code().startsWith(StockMarkets.LIST) && markets.market(market.code()))
                .flatMap(market -> market.stocks().stream().filter(stock -> symbol.strip().equalsIgnoreCase(stock.symbol())).map(stock -> new Place(market, stock)))
                .findFirst();
    }

    /** A share of any market in use. */
    public Optional<StockFacts> stock(String isin) {
        return stocks.entrySet().stream().filter(entry -> entry.getKey().isin().equals(isin)).map(Map.Entry::getValue).findFirst();
    }

    /** All securities of the markets in use by their ISIN. */
    public Map<String, StockFacts> all() {
        Map<String, StockFacts> all = new java.util.HashMap<>();
        stocks.forEach((key, stock) -> all.putIfAbsent(key.isin(), stock));
        return all;
    }

    // ── Reading and computing, on the desk's threads ────────────

    private void later(Collection<String> build, Collection<String> read) {
        synchronized (work) {
            marketsToBuild.addAll(build);
            sharesToRead.addAll(read);
            if (building || marketsToBuild.isEmpty() && (sharesToRead.isEmpty() || used.isEmpty())) return;
            building = true;
        }
        try {
            builder.execute(this::work);
        } catch (RejectedExecutionException closed) {
            synchronized (work) {
                building = false;
            }
        }
    }

    private void work() {
        while (true) {
            Set<String> build;
            Set<String> read;
            synchronized (work) {
                if (marketsToBuild.isEmpty() && sharesToRead.isEmpty()) {
                    building = false;
                    return;
                }
                build = new LinkedHashSet<>(marketsToBuild);
                read = Set.copyOf(sharesToRead);
                marketsToBuild.clear();
                sharesToRead.clear();
            }
            try {
                build.addAll(reread(read));
                for (String market : build) build(market);
            } catch (RejectedExecutionException ending) {
                // The program ends.
                return;
            } catch (RuntimeException failure) {
                System.getLogger(StockDesk.class.getName()).log(System.Logger.Level.WARNING, "Marktdaten nicht lesbar: " + failure.getMessage(), failure);
            }
        }
    }

    /** Reads the shares whose days or figures have changed; returns the markets in use that hold one of them. */
    private Set<String> reread(Set<String> isins) {
        Set<String> touched = new LinkedHashSet<>();
        if (isins.isEmpty()) return touched;
        Map<Key, HistoryGroup.Member> changed = new LinkedHashMap<>();
        for (String market : used) {
            markets.group(market).ifPresent(group -> group.members().forEach(member -> {
                if (!isins.contains(member.isin())) return;
                changed.put(key(member), member);
                touched.add(market);
            }));
        }
        read(List.copyOf(changed.values()), () -> { });
        return touched;
    }

    private void build(String market) {
        HistoryGroup group = markets.group(market).orElse(null);
        if (group == null) return;
        List<HistoryGroup.Member> missing = group.members().stream().filter(member -> !stocks.containsKey(key(member))).toList();
        MarketFacts before = facts.get(market);
        // A first state after the first batch; later ones only replace a smaller state.
        read(missing, () -> {
            if (before == null || before.stocks().size() < known(group).size()) publish(group, List.of());
        });
        List<StockFacts> neighbours = new ArrayList<>();
        List<HistoryGroup.Member> further = new ArrayList<>();
        for (String other : StockMarkets.neighbours(market)) {
            if (!other.equals(market)) markets.group(other).ifPresent(peers -> further.addAll(peers.members()));
        }
        List<HistoryGroup.Member> unread = further.stream().filter(member -> !stocks.containsKey(key(member))).toList();
        if (!unread.isEmpty()) {
            if (!missing.isEmpty() || before == null) publish(group, List.of());
            read(unread, () -> { });
        }
        further.forEach(member -> Optional.ofNullable(stocks.get(key(member))).ifPresent(neighbours::add));
        publish(group, neighbours);
    }

    private void publish(HistoryGroup group, List<StockFacts> neighbours) {
        List<StockFacts> shares = known(group);
        LocalDate today = LocalDate.now(clock.withZone(group.members().isEmpty() ? clock.getZone() : group.members().getFirst().market().zone()));
        facts.put(group.id(), new MarketFacts(group.id(), group.label(), group.members().size(), shares, neighbours, today,
                stock -> reports.next(stock, today), currency -> rate(currency, "EUR")));
        listeners.forEach(listener -> listener.changed(group.id()));
    }

    private List<StockFacts> known(HistoryGroup group) {
        return group.members().stream().map(member -> stocks.get(key(member))).filter(java.util.Objects::nonNull).toList();
    }

    private static Key key(HistoryGroup.Member member) {
        return new Key(member.market().id(), member.isin());
    }

    /** Reads these shares side by side; {@code meanwhile} is called on this thread now and then while it goes on. */
    private void read(List<HistoryGroup.Member> members, Runnable meanwhile) {
        List<Future<?>> parts = new ArrayList<>();
        for (int from = 0; from < members.size(); from += BATCH) {
            List<HistoryGroup.Member> part = members.subList(from, Math.min(members.size(), from + BATCH));
            parts.add(lanes.submit(() -> part.forEach(this::read)));
        }
        long told = System.nanoTime() - PUBLISH_EVERY;
        for (Future<?> part : parts) {
            try {
                part.get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException failure) {
                System.getLogger(StockDesk.class.getName()).log(System.Logger.Level.DEBUG, "Tageskurse nicht lesbar", failure.getCause());
            }
            if (part != parts.getLast() && System.nanoTime() - told >= PUBLISH_EVERY) {
                meanwhile.run();
                told = System.nanoTime();
            }
        }
    }

    private void read(HistoryGroup.Member member) {
        DailySeries series = history.stored(member.isin(), member.market(), StockFacts.KEPT).orElse(null);
        if (series == null || series.bars().isEmpty()) return;
        String currency = series.listing().currency();
        StockFigures known = figures.of(member.isin()).orElse(null);
        if (known != null && !known.currency().isEmpty() && !known.currency().equalsIgnoreCase(currency)) {
            foreign.add(member.isin());
            known = known.in(currency, rate(known.currency(), currency));
        }
        stocks.put(key(member), new StockFacts(member.isin(), member.name(), series, sectors.find(member.isin()).orElse(null), known,
                dayShare(series, member.market())));
    }

    /** What one unit of a currency is worth in another; NaN while no rate is known. A missing one arrives by itself later. */
    private double rate(String from, String to) {
        CurrencyRates rates = currencies.get();
        if (rates == null) return Double.NaN;
        if (following.compareAndSet(false, true)) rates.onChange(() -> ratesChanged(rates));
        double rate = rates.rate(from, to).map(found -> found.value().doubleValue()).orElse(Double.NaN);
        if (Double.isNaN(rate)) missing.add(List.of(from, to));
        return rate;
    }

    /** Only a rate that was missing changes anything here: a slightly different one moves no size anybody could see. */
    private void ratesChanged(CurrencyRates rates) {
        if (missing.removeIf(pair -> rates.rate(pair.getFirst(), pair.getLast()).isPresent())) later(used, foreign);
    }

    /** The part of a usual day's volume that was traded when the newest bar was read; 1 when that day is over. */
    static double dayShare(DailySeries series, HomeMarket home) {
        TradingCalendar calendar = SessionTimes.calendar(home);
        LocalDate newest = series.bars().getLast().session();
        Instant read = series.checkedAt();
        if (!newest.equals(calendar.dayOf(read)) || !read.isBefore(calendar.sessionEnd(newest))) return 1;
        Instant opened = newest.atTime(calendar.sessionOpen(newest)).atZone(calendar.zone()).toInstant();
        VolumeCurve curve = HomeMarket.US.zone().equals(home.zone()) ? VolumeCurve.US : VolumeCurve.EUROPE;
        return curve.share(Duration.between(opened, read).toSeconds() / 60d);
    }

    /** Asks who among the American companies has reported since, at most once a day. */
    void refreshFigures() {
        if (figures.old()) readFigures();
    }

    /** Asks once more if the last attempt failed. */
    void figuresAgain() {
        if (!figures.failure().isEmpty()) readFigures();
    }

    private void readFigures() {
        Set<String> isins = new LinkedHashSet<>();
        for (StockMarkets.Market market : markets.all()) {
            markets.group(market.id()).ifPresent(group -> group.members().stream().filter(member -> member.market().equals(HomeMarket.US))
                    .forEach(member -> isins.add(member.isin())));
        }
        if (!isins.isEmpty()) figures.refresh(isins);
    }

    @Override public void close() {
        builder.shutdownNow();
        lanes.shutdownNow();
        try {
            builder.awaitTermination(500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** For tests and tools: the ISINs by market that are known at the moment. */
    Map<String, Integer> known() {
        Map<String, Integer> sizes = new LinkedHashMap<>();
        facts.forEach((market, state) -> sizes.put(market, state.stocks().size()));
        return sizes;
    }
}
