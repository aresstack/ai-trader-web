package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.EtfMasterData;
import com.aresstack.aitrader.analysis.research.etf.FundCourse;
import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.analysis.research.etf.IndexGap;
import com.aresstack.aitrader.analysis.research.etf.SharedPositions;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.etf.EtfCatalog;
import com.aresstack.aitrader.application.research.etf.EtfPositions;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfMatch;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.research.screener.StockDesk;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What the ETF screener and the advisors know about funds, the same for both: the funds shipped with the application, those
 * somebody has searched for, their prices, and everything that can be worked out from these.
 *
 * <p>Charges and size are there at once. The prices of an area come from the daily bars that the {@link HistoryKeeper} keeps
 * for it as for any market; ten years are only read for the few funds somebody compares. May be used from any thread;
 * listeners are called on the thread that brought the news.
 */
final class EtfDesk {
    /** Begins the ids of the groups whose days are kept: one for each area, and one for the funds found by a search. */
    private static final String GROUP = "etf:", FOUND = GROUP + "found";
    private static final FundCourse NO_COURSE = FundCourse.of(List.of());
    /** As many hits of the broker's search are looked at. */
    private static final int HITS = 30;

    /**
     * @param about  what the fund is, with the newest figures, its size in euros where a rate is known
     * @param facts  its prices; null while none are known
     * @param course the closing prices of the last two years
     */
    record Fund(EtfFund about, StockFacts facts, FundCourse course) {
        String isin() {
            return about.isin();
        }

        boolean priced() {
            return facts != null;
        }

        double change(Span span) {
            return course.change(span);
        }

        /** Its size in euros; NaN when nobody knows it. */
        double size() {
            return about.size() == null || !about.size().currency().equals("EUR") ? Double.NaN : about.size().amount().doubleValue();
        }

        double charges() {
            return about.charges() == null ? Double.NaN : about.charges().doubleValue();
        }
    }

    /**
     * A fund beside others.
     *
     * @param course   as far back as it is known
     * @param complete whether that is as far back as it is ever read, so that a fund whose course is short is a young one
     * @param gap      how far it is from its index; null when that cannot be told
     * @param noGap    why not, for the user; empty when it can
     * @param inside   the largest positions; null when nobody knows them
     */
    record Compared(Fund fund, FundCourse course, boolean complete, IndexGap gap, String noGap, EtfPositions.Holdings inside) {
    }

    record Comparison(List<Compared> funds, SharedPositions positions) {
        static final Comparison NONE = new Comparison(List.of(), SharedPositions.of(List.of()));

        Optional<Compared> find(String isin) {
            return funds.stream().filter(one -> one.fund().isin().equals(isin)).findFirst();
        }
    }

    /**
     * What a window is asked to show.
     *
     * @param area null for the area of the fund
     * @param isins funds to lay side by side, the first one selected; empty for whatever the window shows by itself
     */
    record Request(EtfArea area, List<String> isins) {
    }

    private final EtfWorkbench bench;
    private final EtfCatalog catalog;
    private final EtfPositions positions;
    private final StockDesk stocks;
    private final DailyHistory history;
    private final Supplier<CurrencyRates> rates;
    private final Function<String, Optional<Instrument>> instruments;
    private final Executor worker;
    private final Runnable regrouped;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, Consumer<Request>> windows = new ConcurrentHashMap<>();
    private final Supplier<String> opener;
    /** In the order they were found. */
    private final Map<String, EtfFund> found = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, Fund> known = new ConcurrentHashMap<>();
    /** Everything there is to read of the funds that were compared, and of the indexes beside them. */
    private final Map<String, FundCourse> whole = new ConcurrentHashMap<>();
    /** Whose whole course is being read or has been, and whose has been. */
    private final Set<String> asked = ConcurrentHashMap.newKeySet(), read = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean everything = new AtomicBoolean();

    /**
     * @param stocks      reads the prices of the areas
     * @param instruments the broker's instrument by ISIN; blocking
     * @param opener      brings the window on screen and returns its id; called on a worker thread
     */
    EtfDesk(EtfWorkbench bench, EtfCatalog catalog, EtfPositions positions, StockDesk stocks, DailyHistory history, Supplier<CurrencyRates> rates,
            Function<String, Optional<Instrument>> instruments, Supplier<String> opener, Executor worker) {
        this.bench = bench;
        this.catalog = catalog;
        this.positions = positions;
        this.stocks = stocks;
        this.history = history;
        this.rates = rates;
        this.instruments = instruments;
        this.opener = opener;
        this.worker = worker;
        regrouped = stocks.markets().beside(GROUP, this::group);
        stocks.listen(new StockDesk.Listener() {
            @Override public void changed(String market) {
                if (market.startsWith(GROUP)) tell();
            }

            @Override public void progressed(HistoryKeeper.Progress progress) {
                if (progress.groupId().startsWith(GROUP)) tell();
            }
        });
    }

    /** Called whenever something about any fund has changed. */
    void listen(Runnable listener) {
        listeners.add(listener);
    }

    void forget(Runnable listener) {
        listeners.remove(listener);
    }

    private void tell() {
        listeners.forEach(Runnable::run);
    }

    EtfWorkbench bench() {
        return bench;
    }

    /** Brings the window on screen and shows this there. */
    void open(Request wanted) {
        later(() -> {
            String id = opener.get();
            Consumer<Request> window = id == null ? null : windows.get(id);
            if (window != null) window.accept(wanted);
        });
    }

    /** A window that can be told what to show; called on a worker thread. */
    Subscription follow(String panelId, Consumer<Request> window) {
        if (panelId == null) return () -> { };
        windows.put(panelId, window);
        return () -> windows.remove(panelId, window);
    }

    // ── Which funds there are ───────────────────────────────────

    List<EtfArea> areas() {
        return catalog.areas();
    }

    static String group(EtfArea area) {
        return GROUP + area.name();
    }

    private Optional<HistoryGroup> group(String id) {
        List<EtfFund> funds;
        String label;
        if (id.equals(FOUND)) {
            synchronized (found) {
                funds = List.copyOf(found.values());
            }
            label = "Gesuchte ETFs";
        } else {
            EtfArea area = EtfArea.of(id.substring(GROUP.length())).orElse(null);
            if (area == null) return Optional.empty();
            funds = catalog.in(area);
            label = "ETFs " + area.label();
        }
        return funds.isEmpty() ? Optional.empty()
                : Optional.of(new HistoryGroup(id, label, funds.stream().map(fund -> new HistoryGroup.Member(fund.isin(), fund.name(), HomeMarket.GERMANY)).toList()));
    }

    /** The funds of an area, the largest first, then those somebody searched for that belong there. */
    List<Fund> funds(EtfArea area) {
        List<EtfFund> all = new ArrayList<>(catalog.in(area));
        synchronized (found) {
            found.values().stream().filter(fund -> fund.area() == area).forEach(all::add);
        }
        return all.stream().map(this::fund).toList();
    }

    Optional<Fund> find(String isin) {
        return listed(isin).map(this::fund);
    }

    private Optional<EtfFund> listed(String isin) {
        return isin == null ? Optional.empty() : catalog.find(isin).or(() -> Optional.ofNullable(found.get(isin)));
    }

    /** The known funds a text fits, whatever their area: those of the list, then those found by earlier searches. */
    List<Fund> search(String text) {
        List<EtfFund> all = new ArrayList<>(catalog.search(text));
        String number = text.strip();
        // The list knows no WKN; it comes with the prices.
        if (number.length() == 6) catalog.all().stream().filter(fund -> !all.contains(fund) && fund(fund).priced() && fund(fund).facts().wkn().equalsIgnoreCase(number)).forEach(all::add);
        synchronized (found) {
            found.values().stream().filter(fund -> EtfCatalog.fits(fund, text)).forEach(all::add);
        }
        return all.stream().map(this::fund).toList();
    }

    /** What an area is called or a fund is on, e.g. "Welt" for "MSCI World"; empty for an index the list does not know. */
    Optional<EtfArea> area(EtfFund fund) {
        return fund.area() != null ? Optional.of(fund.area())
                : catalog.all().stream().filter(one -> !fund.index().isEmpty() && one.index().equalsIgnoreCase(fund.index())).map(EtfFund::area).findFirst();
    }

    /** The broker's instrument of a fund or of a company in it; blocking. */
    Optional<Instrument> instrument(String isin) {
        return instruments.apply(isin);
    }

    /** What the calculation of costs needs to know about a fund; empty when the broker does not trade it. Blocking. */
    Optional<EtfProduct> product(Fund fund) {
        return instrument(fund.isin()).map(instrument -> bench.master().apply(bench.names()
                .read(fund.isin(), instrument.wkn(), "", fund.about().name(), EtfWorkbench.BROKER_SOURCE).withInstrument(instrument)));
    }

    // ── Searching beyond the list ───────────────────────────────

    /**
     * Asks the broker for funds that are not on the list. What is found is known from then on. Blocking.
     *
     * @param thorough also asks the broker's public pages, which takes some seconds
     * @return ISINs in the order of the hits, funds of the list among them
     */
    List<String> ask(String text, boolean thorough) {
        List<EtfScreening.Row> rows = hits((thorough ? bench.thorough() : bench.quick()).run(EtfProfile.adHoc(text.strip())));
        List<String> isins = new ArrayList<>();
        boolean more = false;
        for (EtfScreening.Row row : rows) {
            more |= remember(row.product());
            isins.add(row.product().isin());
        }
        if (more) added();
        return isins;
    }

    private static List<EtfScreening.Row> hits(EtfScreening screening) {
        return screening.rows().stream().filter(row -> Isin.valid(row.product().isin()) && row.tradability() != EtfScreening.Tradability.NOT_FOUND)
                .sorted(Comparator.comparing((EtfScreening.Row row) -> row.match().grade() == EtfMatch.Grade.ALTERNATIVE)).limit(HITS).toList();
    }

    /** A fund somebody has picked elsewhere is known here from now on; false when it is none. */
    boolean adopt(Instrument instrument) {
        if (instrument == null || !Isin.valid(instrument.isin())) return false;
        if (listed(instrument.isin()).isPresent()) return true;
        if (!EtfWorkbench.fund(instrument)) return false;
        if (remember(bench.names().read(instrument.isin(), instrument.wkn(), "", instrument.name(), EtfWorkbench.BROKER_SOURCE))) added();
        return true;
    }

    private boolean remember(EtfProduct product) {
        if (listed(product.isin()).isPresent()) return false;
        EtfFund fund = new EtfFund(product.isin(), product.name(), null, product.index().known() ? product.index().display() : "", product.distribution(),
                product.replication(), product.ongoingCharges(), product.fundVolume(), null);
        EtfArea area = area(fund).orElse(null);
        found.put(product.isin(), area == null ? fund : new EtfFund(fund.isin(), fund.name(), area, fund.index(), fund.distribution(), fund.replication(),
                fund.charges(), fund.size(), fund.asOf()));
        return true;
    }

    private void added() {
        regrouped.run();
        stocks.need(FOUND);
        tell();
        List<String> isins;
        synchronized (found) {
            isins = List.copyOf(found.keySet());
        }
        figures(isins);
    }

    // ── Prices and figures ──────────────────────────────────────

    /** The owner's window shows this area: its prices come first, then those of the others, which say how they did. */
    void show(String owner, EtfArea area) {
        stocks.show(owner, area == null ? FOUND : group(area));
        if (!everything.getAndSet(true)) areas().forEach(one -> stocks.need(group(one)));
    }

    void hide(String owner) {
        stocks.hide(owner);
    }

    /** How far the prices of an area have been read; null for the funds found by a search. */
    Optional<HistoryKeeper.Progress> progress(EtfArea area) {
        return stocks.progress(area == null ? FOUND : group(area));
    }

    /** The prices of an area as a whole, for the day they are from. */
    Optional<MarketFacts> prices(EtfArea area) {
        return stocks.facts(area == null ? FOUND : group(area));
    }

    /** Reads the prices of these funds and of their areas, after what is on screen. */
    void need(Collection<Fund> funds) {
        funds.stream().map(this::group).distinct().forEach(stocks::need);
    }

    /** Waits for the prices of these funds; blocking. */
    void prices(Collection<Fund> funds, Duration patience) {
        long end = System.nanoTime() + patience.toNanos();
        funds.stream().map(this::group).distinct().forEach(group -> stocks.await(group, Duration.ofNanos(Math.max(0, end - System.nanoTime()))));
    }

    private String group(Fund fund) {
        return catalog.find(fund.isin()).isPresent() ? group(fund.about().area()) : FOUND;
    }

    /** What the largest fund of an area did in a year; null while no prices are known. */
    AreaEntry.Year year(EtfArea area) {
        for (EtfFund listed : catalog.in(area)) {
            Fund fund = fund(listed);
            double change = fund.priced() ? fund.change(Span.YEAR) : Double.NaN;
            if (!Double.isNaN(change)) return new AreaEntry.Year(change, fund.about().shortName());
        }
        return null;
    }

    private Fund fund(EtfFund listed) {
        String isin = listed.isin();
        EtfFund about = inEuros(bench.master().known(isin).map(listed::stated).orElse(listed));
        String group = catalog.find(isin).isPresent() ? group(listed.area()) : FOUND;
        StockFacts facts = stocks.facts(group).flatMap(market -> market.find(isin)).orElse(null);
        return known.compute(isin, (key, before) -> before != null && before.facts() == facts && before.about().equals(about) ? before
                : new Fund(about, facts, facts == null ? NO_COURSE : course(facts)));
    }

    private static FundCourse course(StockFacts facts) {
        int newest = facts.size() - 1;
        return FundCourse.of(facts.size(), at -> facts.day(newest - at), at -> facts.close(newest - at));
    }

    private EtfFund inEuros(EtfFund fund) {
        Money size = fund.size();
        if (size == null || size.currency().equals("EUR")) return fund;
        return rates.get().convert(size, "EUR").map(euros -> new EtfFund(fund.isin(), fund.name(), fund.area(), fund.index(), fund.distribution(),
                fund.replication(), fund.charges(), euros, fund.asOf())).orElse(fund);
    }

    // ── Comparing ───────────────────────────────────────────────

    /** Lays funds side by side with what is known at the moment; {@link #deepen} brings the rest. */
    Comparison compare(Collection<String> isins) {
        List<Compared> all = new ArrayList<>();
        for (String isin : isins) {
            Fund fund = find(isin).orElse(null);
            if (fund == null) continue;
            all.add(compared(fund));
        }
        return new Comparison(List.copyOf(all), SharedPositions.of(all.stream().map(one -> Optional.ofNullable(one.inside())).toList()));
    }

    private Compared compared(Fund fund) {
        FundCourse deep = whole.get(fund.isin()), course = deep == null || deep.size() < fund.course().size() ? fund.course() : deep;
        IndexGap gap = null;
        String noGap = "";
        if (fund.about().distribution() == Distribution.DISTRIBUTING) {
            noGap = "Der ETF zahlt Dividenden aus. Sie fehlen in seinem Kurs, deshalb lässt er sich so nicht mit dem Index vergleichen.";
        } else if (fund.about().distribution() == Distribution.UNKNOWN) {
            noGap = "Es ist nicht bekannt, ob der ETF Dividenden auszahlt.";
        } else if (Double.isNaN(fund.change(Span.YEAR))) {
            noGap = fund.priced() ? "Dafür braucht es die Kurse eines ganzen Jahres." : "Die Kurse fehlen noch.";
        } else {
            Optional<String> index = catalog.indexCourse(fund.about());
            gap = index.map(whole::get).flatMap(other -> IndexGap.measured(fund.course(), other)).or(() -> IndexGap.estimated(fund.course(), peers(fund))).orElse(null);
            if (gap == null) noGap = "Auf diesen Index gibt es zu wenige ETFs, die ihre Erträge behalten, um ihn zu schätzen.";
        }
        return new Compared(fund, course, read.contains(fund.isin()), gap, noGap, positions.of(fund.about()).orElse(null));
    }

    /** The funds on the same index that keep their earnings, so that their prices tell what the index did. */
    private List<IndexGap.Peer> peers(Fund fund) {
        return catalog.all().stream().filter(one -> one.index().equalsIgnoreCase(fund.about().index()) && one.distribution() == Distribution.ACCUMULATING)
                .map(this::fund).filter(one -> one.priced() && !Double.isNaN(one.charges())).map(one -> new IndexGap.Peer(one.course(), one.charges())).toList();
    }

    /** Reads what a comparison lacks in the background: ten years of prices, the indexes, and what the funds state now. */
    void deepen(Collection<String> isins) {
        List<EtfFund> funds = isins.stream().map(isin -> listed(isin).orElse(null)).filter(Objects::nonNull).toList();
        for (EtfFund fund : funds) {
            // The other areas of a comparison are read as well, but after the one on screen.
            stocks.need(catalog.find(fund.isin()).isPresent() ? group(fund.area()) : FOUND);
            deepen(fund.isin(), fund.name(), HomeMarket.GERMANY, HistoryKeeper.ALL_SESSIONS);
            catalog.indexCourse(fund).ifPresent(index -> deepen(index, fund.index(), Subject.INDEXES, HistoryKeeper.FIRST_SESSIONS));
        }
        figures(isins);
    }

    private void deepen(String isin, String name, HomeMarket market, int sessions) {
        FundCourse before = whole.get(isin);
        Fund now = known.get(isin);
        boolean behind = before != null && now != null && !now.course().isEmpty() && before.last().isBefore(now.course().last());
        if (!behind && !asked.add(isin)) return;
        later(() -> {
            // What is on disk is there at once; the rest may take the broker a moment.
            boolean shown = history.stored(isin, market).filter(series -> keep(isin, FundCourse.of(series))).isPresent();
            if (shown) tell();
            try {
                DailySeries series = history.series(isin, name, market, sessions).orElse(null);
                boolean more = series != null && keep(isin, FundCourse.of(series));
                // Without a connection only what is stored comes back, which may be less than was asked for.
                boolean all = series != null && !series.since().isAfter(LocalDate.now(bench.clock()).minusDays(sessions * 7L / 5));
                if (all) more |= read.add(isin);
                // Somebody may be waiting for the end of it, whatever came of it.
                if (!all) more |= asked.remove(isin);
                if (more) tell();
            } catch (RuntimeException unreachable) {
                asked.remove(isin);
                tell();
            }
        });
    }

    /** Lays funds side by side once everything about them has been read, or with what is known when the patience ends; blocking. */
    Comparison await(Collection<String> isins, Duration patience) {
        long end = System.nanoTime() + patience.toNanos();
        Semaphore news = new Semaphore(0);
        Runnable listener = news::release;
        listen(listener);
        try {
            List<Fund> funds = isins.stream().map(isin -> find(isin).orElse(null)).filter(Objects::nonNull).toList();
            prices(funds, patience);
            deepen(isins);
            Set<String> courses = new HashSet<>(isins);
            funds.forEach(fund -> catalog.indexCourse(fund.about()).ifPresent(courses::add));
            while (true) {
                news.drainPermits();
                // Asked before comparing, so that nothing of what has just arrived is missing.
                boolean all = courses.stream().noneMatch(isin -> asked.contains(isin) && !read.contains(isin));
                Comparison now = compare(isins);
                long left = end - System.nanoTime();
                if (all || left <= 0) return now;
                news.tryAcquire(left, TimeUnit.NANOSECONDS);
            }
        } catch (InterruptedException ended) {
            Thread.currentThread().interrupt();
            return compare(isins);
        } finally {
            forget(listener);
        }
    }

    /** @return whether there is anything new in it */
    private boolean keep(String isin, FundCourse course) {
        if (course.isEmpty()) return false;
        FundCourse before = whole.put(isin, course);
        return before == null || before.size() != course.size() || !before.last().equals(course.last()) || before.close(before.size() - 1) != course.close(course.size() - 1);
    }

    /** What these funds state about themselves, where that has not been read for a week. */
    private void figures(Collection<String> isins) {
        EtfMasterData master = bench.master();
        if (!master.port().available() || master.due(isins).isEmpty()) return;
        later(() -> {
            if (master.refresh(isins).read() > 0) tell();
        });
    }

    private void later(Runnable task) {
        try {
            worker.execute(task);
        } catch (RejectedExecutionException ending) {
            // The program ends.
        }
    }
}
