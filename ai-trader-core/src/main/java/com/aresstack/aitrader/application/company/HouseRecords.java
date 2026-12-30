package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.HouseRecord;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;

/**
 * How often the research houses were right. A house rates many shares and its rate moves slowly, so what was read once
 * serves every share for a week.
 *
 * <p>It fills itself: with every report somebody opens, and in the background when somebody looks at ratings of houses
 * it does not know. One such report shows the way to the provider's comparison of all houses; only those missing there
 * cost a page each, one after the other with a pause.
 */
public final class HouseRecords {
    public static final Duration FRESH = Duration.ofDays(7);
    /** After a page that could not be read nothing is tried for so long, unless the user logs in anew. */
    private static final Duration LATER = Duration.ofHours(1);
    /** So many reports in a row without a rate, and the provider does not show one. */
    private static final int IN_VAIN = 3;
    /** Whoever clicks through many shares does not leave a hundred pages to read behind. */
    private static final int WAITING = 3;

    private final SecurityInfoPort port;
    private final SecurityInfoStore store;
    private final BiFunction<String, AnalystRating, AnalystReport> reports;
    private final Executor worker;
    private final Clock clock;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Deque<AnalystOpinions> waiting = new ArrayDeque<>();
    private final Set<String> vain = new HashSet<>();
    private Map<String, HouseRecord> known;
    private String explanation = "";
    private Instant compared;
    private Instant stopped;
    private int unanswered;
    private boolean running;

    /**
     * @param reports reads and keeps the report behind a call, which teaches this register its house
     * @param worker  runs the reading in the background; may take minutes
     */
    public HouseRecords(SecurityInfoPort port, SecurityInfoStore store, BiFunction<String, AnalystRating, AnalystReport> reports, Executor worker, Clock clock) {
        this.port = port;
        this.store = store;
        this.reports = reports;
        this.worker = worker;
        this.clock = clock;
    }

    /** What is known of a house at this moment, also when it is older than a week; empty for one nobody has read about yet. */
    public synchronized Optional<HouseRecord> of(String house) {
        return Optional.ofNullable(known().get(key(house)));
    }

    /** The house that was right most often first, among equals the newest call; houses without a known rate come last. */
    public Comparator<AnalystRating> ranking() {
        return Comparator.comparing((AnalystRating rating) -> of(rating.house()).map(HouseRecord::hitRate).orElse(null), Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(AnalystRating::date, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    /** What the provider says its rate counts, in its own words; empty when no such words were found. */
    public synchronized String explanation() {
        known();
        return explanation;
    }

    /** @param listener hears, on any thread, that something was learnt about houses */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    // ── Learning ───────────────────────────────────────────────

    /** Keeps what was read about a house. */
    public void learn(HouseRecord record) {
        learn(List.of(record), "");
    }

    private void learn(Collection<HouseRecord> records, String words) {
        synchronized (this) {
            Map<String, HouseRecord> all = known();
            boolean changed = !words.isBlank() && !words.equals(explanation);
            if (changed) explanation = words;
            for (HouseRecord record : records) {
                String key = key(record.name());
                if (key.isEmpty() || !record.counted()) continue;
                HouseRecord before = all.get(key);
                // The comparison names no single calls; those of the last report stay.
                HouseRecord now = !record.others().isEmpty() || before == null ? record
                        : new HouseRecord(record.name(), record.forecasts(), record.hitRate(), before.others(), record.collectedAt());
                changed |= !now.equals(all.put(key, now));
            }
            if (!changed) return;
            store.keepHouses(new HouseComparison(List.copyOf(all.values()), explanation));
        }
        listeners.forEach(Runnable::run);
    }

    /**
     * Somebody looks at these ratings: the houses nobody has read about yet are read in the background. Returns at once
     * and does nothing when all of them are known.
     */
    public void look(AnalystOpinions snapshot) {
        synchronized (this) {
            if (snapshot == null || !allowed() || next(snapshot) == null) return;
            // What is looked at now goes first.
            waiting.removeIf(other -> other.isin().equalsIgnoreCase(snapshot.isin()));
            waiting.addFirst(snapshot);
            while (waiting.size() > WAITING) waiting.removeLast();
            if (running) return;
            running = true;
        }
        try {
            worker.execute(this::read);
        } catch (RuntimeException ending) {
            synchronized (this) {
                running = false;
            }
        }
    }

    private void read() {
        boolean ended = false;
        try {
            for (boolean first = true; ; first = false) {
                if (!first) Thread.sleep(port.pause());
                String isin = null;
                AnalystRating call = null;
                synchronized (this) {
                    while (allowed() && !waiting.isEmpty() && call == null) {
                        isin = waiting.peekFirst().isin();
                        call = next(waiting.peekFirst());
                        if (call == null) waiting.removeFirst();
                    }
                    if (call == null) {
                        ended = end();
                        return;
                    }
                }
                read(isin, call);
            }
        } catch (InterruptedException ending) {
            Thread.currentThread().interrupt();
        } finally {
            if (!ended) end();
        }
    }

    private synchronized boolean end() {
        waiting.clear();
        running = false;
        return true;
    }

    private void read(String isin, AnalystRating call) throws InterruptedException {
        String key = key(call.house());
        try {
            HouseRecord found = reports.apply(isin, call).house();
            synchronized (this) {
                // Read, but without a word about this house: not asked again until the program starts anew.
                if (!fresh(key)) vain.add(key);
                unanswered = found.counted() ? 0 : unanswered + 1;
            }
        } catch (NotCovered nothing) {
            synchronized (this) {
                vain.add(key);
                unanswered++;
            }
            return;
        } catch (RuntimeException failure) {
            // Told by whoever read the page; what stopped one page stops the next one too.
            synchronized (this) {
                stopped = clock.instant();
            }
            return;
        }
        if (!comparable()) return;
        Thread.sleep(port.pause());
        synchronized (this) {
            compared = clock.instant();
        }
        try {
            HouseComparison all = port.compareHouses(isin, call);
            learn(all.houses(), all.explanation());
        } catch (RuntimeException unread) {
            // Without the comparison the houses are read one by one.
        }
    }

    /** The comparison is worth one attempt a week, whatever comes of it. */
    private synchronized boolean comparable() {
        return compared == null || compared.plus(FRESH).isBefore(clock.instant());
    }

    private boolean allowed() {
        if (unanswered >= IN_VAIN) return false;
        return stopped == null || stopped.plus(LATER).isBefore(clock.instant()) || port.authenticatedSince().filter(since -> since.isAfter(stopped)).isPresent();
    }

    /** The newest call with a report of a house that nobody has read about lately. */
    private AnalystRating next(AnalystOpinions snapshot) {
        return snapshot.ratings().stream().filter(rating -> !rating.link().isEmpty() && !key(rating.house()).isEmpty())
                .filter(rating -> !vain.contains(key(rating.house())) && !fresh(key(rating.house())))
                .max(Comparator.comparing(AnalystRating::date, Comparator.nullsFirst(Comparator.naturalOrder()))).orElse(null);
    }

    private boolean fresh(String key) {
        HouseRecord record = known().get(key);
        return record != null && record.collectedAt() != null && record.collectedAt().plus(FRESH).isAfter(clock.instant());
    }

    private Map<String, HouseRecord> known() {
        if (known == null) {
            HouseComparison kept = store.houses();
            known = new LinkedHashMap<>();
            kept.houses().forEach(record -> known.put(key(record.name()), record));
            explanation = kept.explanation();
        }
        return known;
    }

    /** One key for "RBC", "RBC CAPIT.." and "RBC Capital Markets". */
    private static String key(String house) {
        return AnalystHouses.name(house).toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\d]", "");
    }
}
