package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceResults;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.evidence.EvidenceStore;
import com.aresstack.aitrader.application.evidence.ShareReading;
import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The measurement as a service. It works through the stored daily prices in the background, keeps
 * what it found and answers from memory.
 *
 * <p>Two steps follow each other. First the signals of every share whose prices have changed are
 * looked for; that is the expensive part and is spread over half of the processors at the lowest
 * priority. Then the outcomes of all shares are put together; that takes seconds and happens when no
 * new prices have come in for a moment, or now and then while a collection goes on for long.
 *
 * <p>A share that no longer belongs to any index keeps its place with the prices it had: leaving out
 * those that fell out would make every purchase after a loss look better than it was.
 */
public final class EvidenceLab implements Evidence, AutoCloseable {
    private static final Logger LOG = Logger.getLogger(EvidenceLab.class.getName());

    /** Assumed costs of buying and selling together, in percent: two orders of about 5,000 euros each at comdirect. */
    public static final double COSTS = 0.7;
    private static final String RENEWED = "Die Regeln der Muster und Signale haben sich geändert, darum wird neu gemessen.";
    /** The newest trading days of each share whose signals can be asked for. */
    public static final int RECENT_DAYS = 60;
    private static final Comparator<SignalDay> NEWEST_FIRST = Comparator.comparing(SignalDay::day).reversed().thenComparing(SignalDay::name);
    /** A share with less than this has nothing to measure on. */
    private static final int FEWEST_DAYS = 70;
    private static final int LARGEST_CREW = 8;
    /** Putting the outcomes together needs a good deal of memory per worker, so fewer of them do it. */
    private static final int COUNTING_CREW = 4;
    private static final long TOLD_EVERY = TimeUnit.MILLISECONDS.toNanos(500);

    /**
     * @param settle   how long no new prices may have come in before the outcomes are put together
     * @param patience how long the newest results may lag behind while prices keep coming in
     */
    public record Pace(Duration settle, Duration patience) {
        public static Pace gentle() {
            return new Pace(Duration.ofSeconds(15), Duration.ofMinutes(4));
        }

        /** For tests and for prices that are there all at once. */
        public static Pace immediate() {
            return new Pace(Duration.ofMillis(100), Duration.ofSeconds(1));
        }
    }

    /** @param rules the fingerprint of the catalogue these answers were measured with */
    private record Answers(String rules, Map<String, Map<Situation, EvidenceReport>> reports, Map<Situation.Market, Situation.Phase> phases,
                           int securities, LocalDate newestDay, Instant measuredAt) {
        static final Answers NONE = new Answers("", Map.of(), Map.of(), 0, null, null);

        static Answers of(EvidenceResults results) {
            Map<String, Map<Situation, EvidenceReport>> reports = new HashMap<>();
            for (EvidenceReport report : results.reports()) {
                reports.computeIfAbsent(report.subject().id(), id -> new HashMap<>()).put(report.situation(), report);
            }
            return new Answers(results.rules(), reports, results.phases(), results.securities(), results.newestDay(), results.measuredAt());
        }

        /** Whether what a warrant had brought was reckoned as well. */
        boolean withWarrants() {
            return reports.values().stream().flatMap(found -> found.values().stream()).flatMap(report -> report.outcomes().stream())
                    .anyMatch(outcome -> outcome.warrant().isPresent());
        }
    }

    /**
     * The newest days of a share.
     *
     * @param days    these days, newest first
     * @param signals per day the ids of the signals its close gave, in alphabetical order
     */
    private record Recent(String isin, String name, Situation.Market market, Situation.Trend trend, int[] days, List<List<String>> signals) {
        static Recent of(ShareSignals share) {
            int size = Math.min(RECENT_DAYS, share.size());
            int first = share.size() - size;
            List<List<String>> signals = new ArrayList<>();
            int[] days = new int[size];
            for (int i = 0; i < size; i++) {
                days[i] = share.days()[share.size() - 1 - i];
                signals.add(new ArrayList<>());
            }
            share.signals().forEach((subject, indices) -> {
                for (int k = indices.length - 1; k >= 0 && indices[k] >= first; k--) signals.get(share.size() - 1 - indices[k]).add(subject);
            });
            for (int i = 0; i < size; i++) signals.set(i, signals.get(i).stream().map(String::intern).sorted().toList());
            Situation.Trend trend = share.size() == 0 ? Situation.Trend.ANY : Situation.Trend.values()[share.trend()[share.size() - 1]];
            return new Recent(share.isin(), share.name(), Situation.Market.of(share.market()), trend, days, List.copyOf(signals));
        }

        /** The signals not older than a day, newest first. */
        List<SignalDay> since(int day) {
            List<SignalDay> found = new ArrayList<>();
            for (int i = 0; i < days.length && days[i] >= day; i++) {
                for (String subject : signals.get(i)) found.add(signal(subject, i));
            }
            return found;
        }

        /** The newest day the share gave this signal; empty when that is longer ago than the day. */
        Optional<SignalDay> newest(String subject, int day) {
            for (int i = 0; i < days.length && days[i] >= day; i++) if (Collections.binarySearch(signals.get(i), subject) >= 0) return Optional.of(signal(subject, i));
            return Optional.empty();
        }

        private SignalDay signal(String subject, int at) {
            return new SignalDay(isin, name, market, subject, LocalDate.ofEpochDay(days[at]));
        }
    }

    /**
     * The rules the shares are worked through by.
     *
     * @param stamps the fingerprint of the prices each share was last worked through with, by its key
     */
    private record Pass(SignalCatalog catalog, String rules, Map<String, Long> stamps) {
    }

    /** What a share gives by these rules. */
    private record Examined(SignalCatalog catalog, ShareSignals share) {
    }

    private final PriceArchive archive;
    private final EvidenceStore store;
    private final Clock clock;
    private final double costs;
    private final Pace pace;
    private final List<Runnable> observers = new CopyOnWriteArrayList<>();
    private final ThreadPoolExecutor crew;
    private final Thread director;

    private final Map<String, Recent> recent = new ConcurrentHashMap<>();
    /** Shares whose prices were compared with what is stored since the start. */
    private final Set<String> seen = ConcurrentHashMap.newKeySet();
    /** What is looked for; whoever works notices a new one by comparing. */
    private volatile SignalCatalog catalog;
    /** The answers are those of other rules than the ones that hold now. */
    private volatile boolean superseded;
    private volatile Answers answers = Answers.NONE;
    /** The cases behind the answers; null as long as there are none. */
    private volatile CaseBook book;
    /** The share that was looked through last because it is not among the measured ones; the next question is mostly about it again. */
    private volatile Examined examined;
    private volatile EvidenceStatus status = EvidenceStatus.NOTHING;
    private volatile String trouble = "";

    /** Guards what is to be done; held only for a moment. */
    private final Object desk = new Object();
    private final Set<String> changed = new HashSet<>();
    private boolean everything = true;
    private long lastChange = System.nanoTime();
    private long restUntil = System.nanoTime();
    private boolean paused;
    /** The outcomes are to be put together once more, after that failed. */
    private boolean again;
    private boolean closed;
    private boolean idle;

    /** The outcomes no longer fit the signals; written by the director's thread only, like the three below. */
    private volatile boolean outdated;
    private long outdatedSince;
    /** The outcomes are being put together. No share is worked through then, and yet the measurement is not at its end. */
    private volatile boolean adding;
    private Pass pass;

    /**
     * @param costs assumed costs of buying and selling together in percent
     */
    public EvidenceLab(SignalCatalog catalog, PriceArchive archive, EvidenceStore store, Clock clock, double costs, Pace pace) {
        this.catalog = catalog;
        this.archive = archive;
        this.store = store;
        this.clock = clock;
        this.costs = costs;
        this.pace = pace;
        int workers = Math.max(1, Math.min(LARGEST_CREW, (Runtime.getRuntime().availableProcessors() - 1) / 2));
        AtomicInteger number = new AtomicInteger();
        crew = new ThreadPoolExecutor(workers, workers, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                task -> quiet(task, "evidence-" + number.incrementAndGet()));
        crew.allowCoreThreadTimeOut(true);
        director = quiet(this::run, "evidence");
    }

    private static Thread quiet(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    }

    /** Begins with what is stored, then looks which shares have new prices. */
    public void start() {
        director.start();
    }

    /** Tells that the prices of these shares have changed. */
    public void changed(Collection<String> isins) {
        if (isins.isEmpty()) return;
        synchronized (desk) {
            changed.addAll(isins);
            lastChange = System.nanoTime();
            idle = false;
            desk.notifyAll();
        }
    }

    /** Tells that these shares belong to the markets; whichever has not been looked at since the start is. */
    public void include(Collection<String> isins) {
        changed(isins.stream().filter(isin -> !seen.contains(isin)).toList());
    }

    /** Tells that shares may have been added or that any prices may have changed. */
    public void changed() {
        synchronized (desk) {
            everything = true;
            lastChange = System.nanoTime();
            idle = false;
            desk.notifyAll();
        }
    }

    /**
     * Looks for these signals from now on, for example because a tolerance has been changed. Every share is
     * worked through again; the answers stay those of the rules before until the new ones are measured.
     */
    public void use(SignalCatalog next) {
        catalog = next;
        superseded = true;
        synchronized (desk) {
            // Whoever tries one value after the other should not start the work each time.
            restUntil = System.nanoTime() + pace.settle().toNanos();
        }
        changed();
        report(status.done(), status.total());
        tell();
    }

    @Override public void pause() {
        synchronized (desk) {
            if (paused) return;
            paused = true;
        }
        report(status.done(), status.total());
        tell();
    }

    @Override public void resume() {
        synchronized (desk) {
            if (!paused && trouble.isEmpty()) return;
            paused = false;
            if (!trouble.isEmpty()) {
                trouble = "";
                again = true;
                idle = false;
            }
            desk.notifyAll();
        }
        report(status.done(), status.total());
        tell();
    }

    // ── The work ────────────────────────────────────────────────

    private void run() {
        try {
            load();
            while (true) {
                Set<String> work = next();
                try {
                    if (work == null || !work.isEmpty()) examine(work);
                    else measure();
                } catch (CancellationException ended) {
                    throw ended;
                } catch (RuntimeException | OutOfMemoryError failure) {
                    if (closed()) return;
                    // The next change of prices gives it another try.
                    LOG.log(Level.WARNING, "Die Messung der Muster und Signale ist gescheitert.", failure);
                    outdated = false;
                    trouble = "Die Messung ist gescheitert. Mit den nächsten Kursen wird sie wiederholt.";
                    report(0, 0);
                    tell();
                }
            }
        } catch (InterruptedException | CancellationException ended) {
            // closed
        }
    }

    private boolean closed() {
        synchronized (desk) {
            return closed;
        }
    }

    private void load() {
        String rules = catalog.rules();
        try {
            store.results().ifPresent(results -> {
                answer(results);
                superseded = !results.rules().equals(rules);
                report(0, 0);
                tell();
            });
            store.read(rules, share -> recent.put(share.isin(), Recent.of(share)));
        } catch (RuntimeException failure) {
            // Everything can be computed again from the prices.
            LOG.log(Level.WARNING, "Die gespeicherte Messung ließ sich nicht lesen und wird neu gerechnet.", failure);
        }
        // Found by older rules, never put together, or from the time before the warrants: then the results have to follow.
        if (!answers.rules().equals(rules) || !answers.withWarrants()) outdated();
        report(0, 0);
        tell();
    }

    private void answer(EvidenceResults results) {
        book = new CaseBook(store, results.rules());
        answers = Answers.of(results);
    }

    private void outdated() {
        if (!outdated) outdatedSince = System.nanoTime();
        outdated = true;
    }

    /** What to look at next: null for every share, some shares, or none of them when the outcomes are due. Waits until there is something. */
    private Set<String> next() throws InterruptedException {
        synchronized (desk) {
            while (true) {
                if (closed) throw new CancellationException();
                long now = System.nanoTime();
                if (!paused) {
                    if (again) {
                        again = false;
                        outdated();
                    }
                    if (everything) {
                        if (restUntil - now > 0) {
                            desk.wait((restUntil - now) / 1_000_000 + 1);
                            continue;
                        }
                        everything = false;
                        changed.clear();
                        return null;
                    }
                    if (outdated && now - outdatedSince >= pace.patience().toNanos()) return Set.of();
                    if (!changed.isEmpty()) {
                        Set<String> work = new HashSet<>(changed);
                        changed.clear();
                        return work;
                    }
                    if (outdated && now - lastChange >= pace.settle().toNanos()) return Set.of();
                }
                idle = !outdated && changed.isEmpty() && !everything;
                if (idle) desk.notifyAll();
                if (outdated && !paused) desk.wait(Math.max(1, (pace.settle().toNanos() - (now - lastChange)) / 1_000_000));
                else desk.wait();
            }
        }
    }

    /** Lets a worker go on only while nobody has paused or closed the measurement. */
    private void permit() throws InterruptedException {
        synchronized (desk) {
            while (paused && !closed) desk.wait();
            if (closed) throw new CancellationException();
        }
    }

    /** Looks for the signals of the shares whose prices are not those of the last time. */
    private void examine(Set<String> isins) throws InterruptedException {
        SignalCatalog wanted = catalog;
        if (pass == null || pass.catalog() != wanted) {
            pass = new Pass(wanted, wanted.rules(), new ConcurrentHashMap<>(store.stamps(wanted.rules())));
        }
        Pass current = pass;
        List<PriceArchive.Listed> listed = archive.shares();
        if (isins == null) moved(listed, current);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (PriceArchive.Listed share : listed) if (isins == null || isins.contains(share.isin())) tasks.add(() -> examine(share, current));
        if (tasks.isEmpty()) return;
        AtomicInteger found = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        work(tasks, crew.getMaximumPoolSize(), true, fresh -> {
            if (fresh) found.incrementAndGet();
        }, failure -> {
            // One share with unusable prices must not stop the others.
            if (failed.getAndIncrement() == 0) LOG.log(Level.WARNING, "Eine Aktie konnte nicht durchsucht werden.", failure);
        });
        // The answers may also be older than the shares: when the rules were changed there and back in a hurry.
        if (found.get() > 0 || !answers.rules().equals(current.rules())) outdated();
        else if (!outdated) superseded = catalog != wanted;
        report(0, 0);
        tell();
    }

    /** A share that is now at home in another market must not be counted twice. */
    private void moved(List<PriceArchive.Listed> listed, Pass current) {
        Set<String> gone = new HashSet<>();
        for (PriceArchive.Listed share : listed) {
            for (Situation.Market market : Situation.Market.values()) {
                String key = ShareSignals.key(market.id(), share.isin());
                if (market != share.market() && current.stamps().containsKey(key)) gone.add(key);
            }
        }
        store.forget(current.rules(), gone);
        gone.forEach(current.stamps()::remove);
        if (!gone.isEmpty()) outdated();
    }

    private boolean examine(PriceArchive.Listed share, Pass current) {
        // By rules that no longer hold; the next pass begins with this share again.
        if (catalog != current.catalog()) return false;
        seen.add(share.isin());
        Optional<PriceHistory> prices = archive.prices(share);
        if (prices.isEmpty() || prices.get().size() < FEWEST_DAYS) return false;
        if (Long.valueOf(prices.get().stamp()).equals(current.stamps().get(share.key()))) return false;
        ShareSignals signals = current.catalog().examine(prices.get());
        store.save(current.rules(), signals);
        current.stamps().put(share.key(), signals.stamp());
        recent.put(share.isin(), Recent.of(signals));
        return true;
    }

    /** Puts the outcomes of all shares together. */
    private void measure() throws InterruptedException {
        SignalCatalog wanted = catalog;
        EvidenceResults results;
        outdated = false;
        adding = true;
        report(0, 0);
        tell();
        try {
            results = outcomes(wanted);
        } finally {
            adding = false;
        }
        if (results != null && catalog != wanted) {
            // The shares come first again, by the new rules.
            outdated();
            return;
        }
        if (results != null) {
            answer(results);
            superseded = catalog != wanted;
            trouble = "";
        }
        report(0, 0);
        tell();
        if (results != null) store.publish(results);
    }

    /** What became of the signals of these rules, as far as nobody changes them meanwhile; null when no share has been worked through yet. */
    private EvidenceResults outcomes(SignalCatalog wanted) throws InterruptedException {
        List<ShareSignals> shares = new ArrayList<>();
        String rules = wanted.rules();
        store.read(rules, share -> {
            if (share.size() > 0) shares.add(share);
        });
        if (shares.isEmpty()) return null;
        Measurement measurement = new Measurement(shares, costs);
        shares.clear();
        List<EvidenceReport> reports = Collections.synchronizedList(new ArrayList<>());
        ThreadLocal<Measurement.Workspace> workspace = ThreadLocal.withInitial(measurement::workspace);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (EvidenceSubject subject : wanted.subjects()) {
            tasks.add(() -> catalog == wanted && reports.addAll(measurement.measure(subject, workspace.get())));
        }
        work(tasks, Math.min(COUNTING_CREW, crew.getMaximumPoolSize()), false, done -> { }, failure -> {
            throw new IllegalStateException("measuring failed", failure);
        });
        Map<Situation.Market, Situation.Phase> phases = new EnumMap<>(Situation.Market.class);
        for (Situation.Market market : Situation.Market.values()) {
            if (measurement.phase(market) != Situation.Phase.ANY) phases.put(market, measurement.phase(market));
        }
        return new EvidenceResults(rules, clock.instant(), measurement.securities(), measurement.newestDay(), phases, reports);
    }

    private interface Failed {
        void with(Throwable failure);
    }

    /** Has the crew do the tasks, a limited number of them at a time, and waits for the end. */
    private void work(List<Callable<Boolean>> tasks, int atOnce, boolean counted, java.util.function.Consumer<Boolean> done, Failed failed)
            throws InterruptedException {
        AtomicInteger next = new AtomicInteger();
        AtomicInteger finished = new AtomicInteger();
        long[] told = {System.nanoTime()};
        if (counted) report(0, tasks.size());
        List<Future<?>> lanes = new ArrayList<>();
        for (int lane = 0; lane < Math.min(atOnce, tasks.size()); lane++) {
            lanes.add(crew.submit(() -> {
                for (int i = next.getAndIncrement(); i < tasks.size(); i = next.getAndIncrement()) {
                    permit();
                    try {
                        done.accept(tasks.get(i).call());
                    } catch (CancellationException | InterruptedException ended) {
                        throw ended;
                    } catch (Exception failure) {
                        failed.with(failure);
                    }
                    int ready = finished.incrementAndGet();
                    if (!counted) continue;
                    synchronized (told) {
                        report(ready, tasks.size());
                        if (System.nanoTime() - told[0] < TOLD_EVERY) continue;
                        told[0] = System.nanoTime();
                    }
                    tell();
                }
                return null;
            }));
        }
        try {
            for (Future<?> lane : lanes) lane.get();
        } catch (ExecutionException failure) {
            // Nobody takes another task. Whoever is at one finishes it: a database whose writer is interrupted closes its file.
            next.set(tasks.size());
            if (failure.getCause() instanceof CancellationException || failure.getCause() instanceof InterruptedException) throw new CancellationException();
            throw new IllegalStateException(failure.getCause());
        }
    }

    // ── The answers ─────────────────────────────────────────────

    @Override public List<EvidenceSubject> subjects() {
        return catalog.subjects();
    }

    @Override public Optional<EvidenceSubject> subject(String id) {
        return catalog.subject(id);
    }

    @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
        return Optional.ofNullable(answers.reports().getOrDefault(subjectId, Map.of()).get(situation));
    }

    @Override public Situation situation(String isin) {
        Recent share = isin == null ? null : recent.get(isin);
        return share == null ? Situation.ANY : situation(share);
    }

    private Situation situation(Recent share) {
        return new Situation(share.market(), share.trend(), answers.phases().get(share.market()));
    }

    @Override public Situation.Phase phase(Situation.Market market) {
        Map<Situation.Market, Situation.Phase> phases = answers.phases();
        if (market != Situation.Market.ANY) return phases.getOrDefault(market, Situation.Phase.ANY);
        Set<Situation.Phase> all = Set.copyOf(phases.values());
        return all.size() == 1 ? all.iterator().next() : Situation.Phase.ANY;
    }

    @Override public List<SignalDay> signals(String isin, int tradingDays) {
        Recent share = isin == null ? null : recent.get(isin);
        if (share == null || tradingDays <= 0 || share.days().length == 0) return List.of();
        return share.since(share.days()[Math.min(tradingDays, share.days().length) - 1]);
    }

    @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) {
        List<Recent> shares = shares(market);
        int first = first(shares, tradingDays);
        List<SignalDay> found = new ArrayList<>();
        for (Recent share : shares) found.addAll(share.since(first));
        found.sort(NEWEST_FIRST.thenComparing(SignalDay::subject));
        return found;
    }

    @Override public Map<String, List<SignalDay>> showing(Situation situation, int tradingDays) {
        List<Recent> shares = shares(situation.market());
        int first = first(shares, tradingDays);
        Map<String, List<SignalDay>> found = new HashMap<>();
        for (Recent share : shares) {
            if (!situation.covers(situation(share))) continue;
            Set<String> given = new HashSet<>();
            for (SignalDay signal : share.since(first)) {
                if (given.add(signal.subject())) found.computeIfAbsent(signal.subject(), none -> new ArrayList<>()).add(signal);
            }
        }
        found.values().forEach(signals -> signals.sort(NEWEST_FIRST));
        return found;
    }

    /** Looks through sixty days of a thousand shares while the user waits, so only the one signal is picked out. */
    @Override public List<SignalDay> showing(String subjectId, Situation situation, int tradingDays) {
        List<Recent> shares = shares(situation.market());
        int first = first(shares, tradingDays);
        List<SignalDay> found = new ArrayList<>();
        for (Recent share : shares) if (situation.covers(situation(share))) share.newest(subjectId, first).ifPresent(found::add);
        found.sort(NEWEST_FIRST);
        return found;
    }

    private List<Recent> shares(Situation.Market market) {
        return recent.values().stream().filter(share -> market == Situation.Market.ANY || share.market() == market).toList();
    }

    /** The first of the newest trading days of these shares; one share alone may have missed some of them. */
    private static int first(List<Recent> shares, int tradingDays) {
        TreeSet<Integer> days = new TreeSet<>(Comparator.reverseOrder());
        for (Recent share : shares) for (int i = 0; i < Math.min(tradingDays, share.days().length); i++) days.add(share.days()[i]);
        return days.stream().limit(Math.max(0, tradingDays)).reduce((before, after) -> after).orElse(Integer.MAX_VALUE);
    }

    /**
     * What a share gives at the moment, also one that is not among the measured ones. Works through its whole
     * history, about a tenth of a second.
     */
    public ShareReading read(PriceHistory prices, int tradingDays) {
        if (prices.size() == 0) throw new IllegalArgumentException("no prices");
        Recent share = Recent.of(examined(prices));
        Situation situation = situation(share);
        int first = share.days()[Math.max(1, Math.min(tradingDays, share.days().length)) - 1];
        return new ShareReading(share.isin(), share.name(), situation, LocalDate.ofEpochDay(share.days()[0]), share.since(first));
    }

    private ShareSignals examined(PriceHistory prices) {
        SignalCatalog rules = catalog;
        Examined last = examined;
        if (last != null && last.catalog() == rules && last.share().isin().equals(prices.isin()) && last.share().stamp() == prices.stamp()) return last.share();
        ShareSignals share = rules.examine(prices);
        examined = new Examined(rules, share);
        return share;
    }

    @Override public PastCases past(String subjectId, Situation situation, String isin, int days) {
        CaseBook cases = book;
        // While it is measured by new rules the stored shares are replaced one after the other.
        if (cases == null || superseded) return PastCases.none(days);
        try {
            if (isin == null || isin.isBlank()) return cases.all(subjectId, situation, days);
            Recent share = recent.get(isin);
            return share == null ? PastCases.none(days)
                    : cases.one(ShareSignals.key(share.market().id(), isin), subjectId, situation, days).orElseGet(() -> PastCases.none(days));
        } catch (RuntimeException failure) {
            // The store closes with the program.
            if (closed()) return PastCases.none(days);
            throw failure;
        }
    }

    /**
     * What became of a signal of a share that is not among the measured ones. Its whole history is worked through, about a
     * tenth of a second; the next question about the same share is answered at once.
     */
    public PastCases past(PriceHistory prices, String subjectId, Situation situation, int days) {
        CaseBook cases = book;
        return cases == null || prices.size() == 0 ? PastCases.none(days) : cases.of(examined(prices), subjectId, situation, days);
    }

    @Override public EvidenceStatus status() {
        return status;
    }

    @Override public boolean current() {
        return !superseded;
    }

    @Override public Subscription observe(Runnable changed) {
        observers.add(changed);
        return () -> observers.remove(changed);
    }

    private void report(int done, int total) {
        Answers current = answers;
        EvidenceStatus.State state;
        String message = trouble;
        boolean stopped;
        synchronized (desk) {
            stopped = paused;
        }
        if (stopped || !trouble.isEmpty()) {
            state = EvidenceStatus.State.PAUSED;
            if (trouble.isEmpty()) message = "Die Messung ist angehalten.";
        } else {
            // Answers by other rules are not the last word, not even while nobody has begun with the new ones.
            boolean renewed = superseded && current.measuredAt() != null;
            if (renewed || adding || total > 0 || outdated && !recent.isEmpty()) state = EvidenceStatus.State.MEASURING;
            else state = current.measuredAt() == null ? EvidenceStatus.State.WAITING : EvidenceStatus.State.READY;
            if (renewed) message = RENEWED;
        }
        status = new EvidenceStatus(state, done, total, current.securities(), current.newestDay(), current.measuredAt(), message);
    }

    private void tell() {
        for (Runnable observer : observers) {
            try {
                observer.run();
            } catch (RuntimeException failure) {
                LOG.log(Level.FINE, "An observer of the measurement failed.", failure);
            }
        }
    }

    /** Waits until everything known is worked through and put together; false when that takes longer. */
    boolean settled(Duration atMost) throws InterruptedException {
        long end = System.nanoTime() + atMost.toNanos();
        synchronized (desk) {
            while (!idle) {
                long left = (end - System.nanoTime()) / 1_000_000;
                if (left <= 0) return false;
                desk.wait(left);
            }
            return true;
        }
    }

    @Override public void close() {
        synchronized (desk) {
            if (closed) return;
            closed = true;
            desk.notifyAll();
        }
        crew.shutdown();
        try {
            // Whoever is writing finishes first, so that the store is closed in one piece.
            crew.awaitTermination(5, TimeUnit.SECONDS);
            if (director.isAlive()) director.join(5_000);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        store.close();
    }
}
