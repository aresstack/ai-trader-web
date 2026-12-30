package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.company.AnalystLists;
import com.aresstack.aitrader.application.company.HouseRecords;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Fundamentals and analyst ratings for the application: serves stored snapshots immediately,
 * refreshes from the provider on request or when a snapshot is older than the configured
 * maximum age, and never fetches the same security twice at once. Refreshes run on the
 * caller's thread, so callers schedule them on a worker; listeners hear about every change.
 * What stands behind a single rating is read only when somebody asks for it.
 *
 * <p>Provider independent: the port may read public pages or an authorised customer session.
 */
public final class SecurityInformation {
    /** How long single ratings read with a login outrank mere counts read without one. */
    private static final Duration KEEP_RATINGS = Duration.ofDays(30);

    private final SecurityInfoPort port;
    private final SecurityInfoStore store;
    private final Supplier<Duration> maxAge;
    private final HouseRecords houses;
    private final List<Consumer<Event>> listeners = new CopyOnWriteArrayList<>();
    private final Set<String> inFlight = new HashSet<>();
    /** One report at a time, in the order they were asked for. */
    private final ReentrantLock reading = new ReentrantLock(true);
    private final Set<String> withoutLinks = new HashSet<>();

    /** What changed, so views refresh only what they show. */
    public sealed interface Event {
        record FundamentalsUpdated(SecurityFundamentals snapshot) implements Event { }

        record AnalystsUpdated(AnalystOpinions snapshot) implements Event { }

        record Started(String isin, String what) implements Event { }

        /** @param what the kind of data, as in {@link Started}, so a view ignores the other kind's failure */
        record Failed(String isin, String what, String message) implements Event { }
    }

    /**
     * @param maxAge how old a stored snapshot may be before it is refreshed automatically when a
     *               view asks for it; null means manual refresh only
     */
    public SecurityInformation(SecurityInfoPort port, SecurityInfoStore store, Supplier<Duration> maxAge) {
        this(port, store, maxAge, SecurityInformation::background, Clock.systemUTC());
    }

    /** @param background reads about the research houses while nobody waits for it */
    public SecurityInformation(SecurityInfoPort port, SecurityInfoStore store, Supplier<Duration> maxAge, Executor background, Clock clock) {
        this.port = Objects.requireNonNull(port, "port");
        this.store = Objects.requireNonNull(store, "store");
        this.maxAge = maxAge == null ? () -> null : maxAge;
        houses = new HouseRecords(port, store, this::report, background, clock);
    }

    private static void background(Runnable task) {
        Thread thread = new Thread(task, "research-houses");
        thread.setDaemon(true);
        thread.start();
    }

    public Subscription observe(Consumer<Event> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public boolean authenticated() {
        return port.authenticated();
    }

    public Optional<SecurityFundamentals> fundamentals(String isin) {
        return store.latestFundamentals(isin);
    }

    public List<SecurityFundamentals> fundamentalsHistory(String isin) {
        return store.fundamentalsHistory(isin);
    }

    /** The newest ratings, together with what the reports read so far add to them, such as the price targets before. */
    public Optional<AnalystOpinions> analysts(String isin) {
        return store.latestAnalysts(isin).map(snapshot -> AnalystLists.completed(snapshot, store.reports(isin)));
    }

    public List<AnalystOpinions> analystHistory(String isin) {
        return store.analystHistory(isin);
    }

    /**
     * True when there is no snapshot, it is older than the configured maximum age, a source it lacks
     * can be read meanwhile, or it lacks a customer-only part that the session of a later login can
     * now read, or parts that an earlier version did not read; never in manual-only mode.
     */
    public boolean fundamentalsStale(String isin) {
        Optional<SecurityFundamentals> latest = fundamentals(isin);
        return stale(latest.map(SecurityFundamentals::collectedAt))
                || maxAge.get() != null && latest.filter(port::incomplete).isPresent()
                || latest.filter(snapshot -> snapshot.forecast() == DataAvailability.LOGIN_REQUIRED || port.mayHoldMore(snapshot))
                        .map(SecurityFundamentals::collectedAt).filter(this::beforeCurrentLogin).isPresent();
    }

    public boolean analystsStale(String isin) {
        Optional<AnalystOpinions> latest = analysts(isin);
        return stale(latest.map(AnalystOpinions::collectedAt))
                // What was read without a login is less than the broker shows its customers.
                || latest.filter(snapshot -> snapshot.availability() == DataAvailability.LOGIN_REQUIRED || !snapshot.authenticated() || port.mayHoldMore(snapshot))
                        .map(AnalystOpinions::collectedAt).filter(this::beforeCurrentLogin).isPresent();
    }

    /** A snapshot from before the current login is worth one new attempt per login, not one per view. */
    private boolean beforeCurrentLogin(Instant collectedAt) {
        if (maxAge.get() == null) return false;
        return port.authenticatedSince().filter(collectedAt::isBefore).isPresent();
    }

    private boolean stale(Optional<Instant> collectedAt) {
        Duration limit = maxAge.get();
        // Manual only (no maximum age): nothing is collected on its own, not even the first snapshot.
        if (limit == null) return false;
        return collectedAt.isEmpty() || collectedAt.get().plus(limit).isBefore(Instant.now());
    }

    /** Collect the provider's fundamentals and keep them as a new snapshot. */
    public SecurityFundamentals refreshFundamentals(String isin) {
        if (!begin(isin + ":fundamentals")) return fundamentals(isin).orElse(null);
        try {
            emit(new Event.Started(isin, "Fundamentaldaten"));
            SecurityFundamentals snapshot = port.collectFundamentals(isin);
            if (snapshot.availability() == DataAvailability.ERROR) {
                // A failed collection keeps the last usable snapshot and does not count as fresh.
                emit(new Event.Failed(isin, "Fundamentaldaten", failureText(snapshot.error())));
                return fundamentals(isin).orElse(snapshot);
            }
            if (port.partial(snapshot) && fundamentals(isin).filter(kept -> kept.available() && !port.partial(kept)
                    && !port.incomplete(kept)).isPresent()) {
                // One of several sources could not be read: what is stored knows more than this.
                emit(new Event.Failed(isin, "Fundamentaldaten", failureText(snapshot.error())));
                return fundamentals(isin).orElse(snapshot);
            }
            store.appendFundamentals(snapshot);
            emit(new Event.FundamentalsUpdated(snapshot));
            return snapshot;
        } catch (RuntimeException failure) {
            emit(new Event.Failed(isin, "Fundamentaldaten", message(failure)));
            throw failure;
        } finally {
            end(isin + ":fundamentals");
        }
    }

    /** Collect the provider's analyst ratings and keep them as a new snapshot. */
    public AnalystOpinions refreshAnalysts(String isin) {
        if (!begin(isin + ":analysts")) return analysts(isin).orElse(null);
        try {
            emit(new Event.Started(isin, "Analystenbewertungen"));
            AnalystOpinions snapshot = port.collectAnalysts(isin);
            if (snapshot.availability() == DataAvailability.ERROR) {
                emit(new Event.Failed(isin, "Analystenbewertungen", failureText(snapshot.error())));
                return analysts(isin).orElse(snapshot);
            }
            if (snapshot.availability() == DataAvailability.LOGIN_REQUIRED
                    && analysts(isin).filter(AnalystOpinions::available).isPresent()
                    || !snapshot.authenticated() && analysts(isin).filter(this::ratedRecently).isPresent()) {
                // Ratings read earlier stay visible when this login was not accepted, and mere counts
                // read without a login do not push single ratings with price targets aside.
                emit(new Event.Failed(isin, "Analystenbewertungen", failureText(snapshot.error())));
                return analysts(isin).orElse(snapshot);
            }
            store.appendAnalysts(snapshot);
            AnalystOpinions completed = AnalystLists.completed(snapshot, store.reports(isin));
            emit(new Event.AnalystsUpdated(completed));
            return completed;
        } catch (RuntimeException failure) {
            emit(new Event.Failed(isin, "Analystenbewertungen", message(failure)));
            throw failure;
        } finally {
            end(isin + ":analysts");
        }
    }

    private boolean ratedRecently(AnalystOpinions kept) {
        return kept.available() && kept.authenticated() && !kept.ratings().isEmpty()
                && kept.collectedAt().plus(KEEP_RATINGS).isAfter(Instant.now());
    }

    // ── Behind a rating ────────────────────────────────────────

    /** How often the research houses were right; views call {@link HouseRecords#look} for the ratings they show. */
    public HouseRecords houses() {
        return houses;
    }

    /** The report behind a call if somebody opened it before; answers at once. */
    public Optional<AnalystReport> keptReport(String isin, AnalystRating rating) {
        return store.reports(isin).stream().filter(report -> report.of(rating)).findFirst();
    }

    /**
     * The report behind a call: the kept one, otherwise read from the provider now. Blocks for some seconds, so call it
     * from a worker.
     *
     * @throws IllegalStateException with a sentence for the user when it cannot be read or there is none
     */
    public AnalystReport report(String isin, AnalystRating rating) {
        Optional<AnalystReport> kept = keptReport(isin, rating);
        if (kept.isPresent()) return kept.get();
        AnalystReport report;
        AnalystOpinions before;
        reading.lock();
        try {
            // Somebody else may have asked for it meanwhile.
            kept = keptReport(isin, rating);
            if (kept.isPresent()) return kept.get();
            AnalystRating call = linked(isin, rating);
            before = analysts(isin).orElse(null);
            report = port.collectReport(isin, call);
            // A page that only told about the house may tell its reason another time.
            if (!report.text().isEmpty()) store.keepReport(isin, report);
        } finally {
            reading.unlock();
        }
        HouseRecord house = report.house();
        // The page may write the house out; the list and its order know it by the name of the call.
        houses.learn(rating.house().isEmpty() ? house : new HouseRecord(rating.house(), house.forecasts(), house.hitRate(), house.others(), house.collectedAt()));
        analysts(isin).filter(now -> !now.equals(before)).ifPresent(now -> emit(new Event.AnalystsUpdated(now)));
        return report;
    }

    /** Lists stored by earlier versions know no addresses; such a list is read once more, and the call looked up in it. */
    private AnalystRating linked(String isin, AnalystRating rating) {
        if (!rating.link().isEmpty()) return rating;
        AnalystOpinions latest = analysts(isin).orElse(null);
        if ((latest == null || latest.ratings().stream().allMatch(call -> call.link().isEmpty())) && withoutLinks.add(isin)) latest = refreshAnalysts(isin);
        return (latest == null ? List.<AnalystRating>of() : latest.ratings()).stream().filter(call -> !call.link().isEmpty() && call.note().equals(rating.note())
                && Objects.equals(call.date(), rating.date())).findFirst().orElseThrow(() -> new NotCovered("Zu dieser Bewertung gibt es keinen Bericht."));
    }

    /** Refresh only when stale; the automatic path views take when a security is selected. */
    public void ensureFundamentals(String isin) {
        if (fundamentalsStale(isin)) refreshFundamentals(isin);
    }

    public void ensureAnalysts(String isin) {
        if (analystsStale(isin)) refreshAnalysts(isin);
    }

    private synchronized boolean begin(String key) {
        return inFlight.add(key);
    }

    private synchronized void end(String key) {
        inFlight.remove(key);
    }

    private void emit(Event event) {
        for (Consumer<Event> listener : listeners) listener.accept(event);
    }

    private static String failureText(String error) {
        return error == null || error.isBlank() ? "Abruf fehlgeschlagen." : error;
    }

    private static String message(RuntimeException failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank()
                ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
