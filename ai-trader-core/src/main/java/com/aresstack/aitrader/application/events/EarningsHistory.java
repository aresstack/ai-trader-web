package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What former reports of a company did to its price. Joins four sources, each of which may be missing: the
 * calendar with its expectations and results, the official directory with the minute of publication, a data
 * provider with the quarters before, and the daily prices.
 *
 * <p>{@link #known} answers at once; {@link #request} reads the rest in the background, one company at a time
 * and the one asked for last first, because that is the one the user is looking at.
 */
public final class EarningsHistory {
    /** Two years of trading days and a bit, for eight quarters. */
    static final int SESSIONS = 540;
    /** Results of the day arrive during the day; more often is no use. */
    private static final Duration FRESH = Duration.ofHours(3);
    /** What came back with a gap is asked again sooner. */
    private static final Duration RETRY = Duration.ofMinutes(10);
    /** Two sources mean the same report when their days are this close. */
    private static final int SAME_REPORT_DAYS = 3;
    /** A quarter is reported at the latest this long after its end; annual reports take longest. */
    private static final int REPORTED_WITHIN_DAYS = 100;

    /** Daily prices of a company at its home exchange. */
    @FunctionalInterface
    public interface Prices {
        /**
         * Oldest first; empty when the company cannot be found or there is no source. Blocking.
         *
         * @param market the exchange the company reports at, New York or Xetra
         */
        List<DailyBar> bars(EventSubject subject, MarketSession market, int sessions);
    }

    private final EventCalendar calendar;
    private final Supplier<ReportDays> days;
    private final Supplier<PastFigures> figures;
    private final Prices prices;
    private final Executor worker;
    private final Clock clock;
    private final Map<String, EarningsRecord> known = new HashMap<>();
    private final LinkedHashMap<String, EventSubject> waiting = new LinkedHashMap<>();
    /** Read before the sources got better, see {@link #again}. */
    private final Set<String> stale = new HashSet<>();
    /** Counts the calls of {@link #again}: what was being read meanwhile may have missed the better source. */
    private int times;
    private boolean running;
    private final List<Consumer<EventSubject>> listeners = new CopyOnWriteArrayList<>();

    /**
     * @param days    asked each time, because the source may start later; may give null
     * @param figures the same
     */
    public EarningsHistory(EventCalendar calendar, Supplier<ReportDays> days, Supplier<PastFigures> figures, Prices prices, Executor worker, Clock clock) {
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.days = days == null ? ReportDays::none : days;
        this.figures = figures == null ? PastFigures::none : figures;
        this.prices = prices == null ? (subject, market, sessions) -> List.of() : prices;
        this.worker = Objects.requireNonNull(worker, "worker");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    private static String key(EventSubject subject) {
        return subject.isin().isEmpty() ? subject.symbol() : subject.isin();
    }

    /** What a company is kept under: a US share by its ticker as well, because half of the sources know nothing else of it. */
    private static List<String> names(EventSubject subject) {
        boolean both = subject.isin().startsWith("US") && !subject.symbol().isEmpty();
        return both ? List.of(subject.isin(), subject.symbol()) : List.of(key(subject));
    }

    /** What has been read already; never blocks and never starts anything. */
    public synchronized Optional<EarningsRecord> known(EventSubject subject) {
        return names(subject).stream().map(known::get).filter(Objects::nonNull).findFirst();
    }

    /** The usual move as far as it is known at once. */
    public OptionalDouble usual(EventSubject subject) {
        return known(subject).map(EarningsRecord::usual).orElse(OptionalDouble.empty());
    }

    public synchronized boolean loading(EventSubject subject) {
        return waiting.containsKey(key(subject));
    }

    /** Reads a company in the background unless it was read lately; {@link #onChange} tells when it is there. */
    public void request(EventSubject subject) {
        if (subject == null || !subject.company()) return;
        synchronized (this) {
            String key = key(subject);
            if (lately(subject).isPresent()) return;
            waiting.remove(key);
            waiting.put(key, subject);
            if (running) return;
            running = true;
        }
        try {
            worker.execute(this::work);
        } catch (RuntimeException rejected) {
            synchronized (this) {
                running = false;
            }
        }
    }

    /** What was read not long ago and would not get better by reading it again. */
    private synchronized Optional<EarningsRecord> lately(EventSubject subject) {
        if (names(subject).stream().anyMatch(stale::contains)) return Optional.empty();
        // With its ticker a company is found in more sources than by its ISIN alone.
        return known(subject).filter(record -> record.gap().isEmpty() || !record.subject().symbol().isEmpty() || subject.symbol().isEmpty())
                .filter(record -> clock.instant().isBefore(record.readAt().plus(record.gap().isEmpty() ? FRESH : RETRY)));
    }

    /** What is known, read now unless it was read lately. Blocking; for a worker thread. */
    public EarningsRecord fresh(EventSubject subject) {
        return lately(subject).orElseGet(() -> read(subject));
    }

    /**
     * The sources can give more than before, for instance prices after the login: what came back with a gap is read
     * again now, everything else the next time it is asked for.
     */
    public void again() {
        List<EventSubject> gaps;
        synchronized (this) {
            times++;
            stale.addAll(known.keySet());
            gaps = known.values().stream().distinct().filter(record -> !record.gap().isEmpty()).map(EarningsRecord::subject).toList();
        }
        gaps.forEach(this::request);
    }

    private void work() {
        while (true) {
            EventSubject subject;
            synchronized (this) {
                if (waiting.isEmpty()) {
                    running = false;
                    return;
                }
                subject = waiting.lastEntry().getValue();
            }
            try {
                read(subject);
            } catch (RuntimeException | LinkageError failure) {
                keep(new EarningsRecord(subject, List.of(), "Die früheren Berichte ließen sich gerade nicht laden.", clock.instant()), times());
            }
        }
    }

    private synchronized int times() {
        return times;
    }

    /** Reads a company now. Blocking; for a worker thread. */
    public EarningsRecord read(EventSubject subject) {
        int started = times();
        LocalDate today = LocalDate.now(clock.withZone(GermanMoment.ZONE));
        List<CalendarEntry> entries = calendar.eventsOf(subject).stream().filter(entry -> entry.kind() == EventKind.EARNINGS_RELEASE && entry.timing().dated()).toList();
        MarketSession market = german(subject, entries) ? MarketSession.XETRA : MarketSession.US_EQUITIES;
        String symbol = subject.symbol().isEmpty() ? entries.stream().map(entry -> entry.subject().symbol()).filter(text -> !text.isEmpty()).findFirst().orElse("") : subject.symbol();
        List<ReportDays.ReportDay> documents = symbol.isEmpty() ? List.of() : quietly(() -> days.get() == null ? List.of() : days.get().past(symbol, ReportReactions.MOST + 4));
        List<PastFigures.Quarter> quarters = symbol.isEmpty() ? List.of() : quietly(() -> figures.get() == null ? List.of() : figures.get().of(symbol, ReportReactions.MOST + 4));
        // An estimated day that passed without a result was a guess, not a report.
        List<CalendarEntry> happened = entries.stream().filter(entry -> entry.status() != com.aresstack.aitrader.domain.events.EventStatus.ESTIMATED || result(entry.details())).toList();
        List<ReportReactions.Release> releases = new ArrayList<>(ReportReactions.releases(documents, happened, market, today));
        for (PastFigures.Quarter quarter : quarters) {
            LocalDate day = quarter.reported();
            if (day != null && !day.isAfter(today) && releases.stream().noneMatch(release -> near(release.date(), day))) {
                releases.add(new ReportReactions.Release(day, null, "", null, ""));
            }
        }
        releases.sort(java.util.Comparator.comparing(ReportReactions.Release::date).reversed());
        List<DailyBar> bars = releases.isEmpty() ? List.of() : quietly(() -> prices.bars(subject, market, SESSIONS));
        ReportReactions reactions = ReportReactions.of(releases, bars, releases.size());
        List<PastReport> reports = new ArrayList<>();
        for (ReportReactions.Release release : releases) {
            if (reports.size() >= ReportReactions.MOST) break;
            EventDetails.Earnings numbers = figures(release, releases, happened, quarters);
            // Today's report before its result is one ahead, not one of the past.
            if (release.date().equals(today) && !result(numbers) && release.link().isEmpty()) continue;
            ReportReactions.Reaction reaction = reactions.reactions().stream().filter(item -> item.release().equals(release)).findFirst().orElse(null);
            reports.add(new PastReport(release.date(), release.phase(), release.period(), numbers,
                    numbers == null ? release.surprise() : ReportReactions.surprise(numbers),
                    reaction == null ? PastReport.told(numbers) : OptionalDouble.of(reaction.percent()), reaction == null ? null : reaction.session(),
                    reaction != null && reaction.twoDays(), release.link()));
        }
        EarningsRecord record = new EarningsRecord(subject, reports, gap(reports, bars), clock.instant());
        keep(record, started);
        return record;
    }

    /** Whether the figures of a report are out. */
    static boolean result(EventDetails details) {
        return details instanceof EventDetails.Earnings earnings && (earnings.epsActual() != null || earnings.revenueActual() != null);
    }

    private static boolean german(EventSubject subject, List<CalendarEntry> entries) {
        if (!subject.isin().isEmpty()) return !subject.isin().startsWith("US") && entries.stream().noneMatch(entry -> MarketSession.NEW_YORK.equals(entry.timing().marketZone()));
        return !entries.isEmpty() && entries.stream().allMatch(entry -> MarketSession.BERLIN.equals(entry.timing().marketZone()));
    }

    private static boolean near(LocalDate one, LocalDate two) {
        return Math.abs(ChronoUnit.DAYS.between(one, two)) <= SAME_REPORT_DAYS;
    }

    /** The figures of a report: from the calendar, else the provider's quarter that ended last before it. */
    private static EventDetails.Earnings figures(ReportReactions.Release release, List<ReportReactions.Release> releases, List<CalendarEntry> entries,
                                                 List<PastFigures.Quarter> quarters) {
        for (CalendarEntry entry : entries) {
            if (near(entry.timing().date(), release.date()) && result(entry.details())) return (EventDetails.Earnings) entry.details();
        }
        PastFigures.Quarter best = null;
        for (PastFigures.Quarter quarter : quarters) {
            if (quarter.reported() != null) {
                if (near(quarter.reported(), release.date())) return earnings(quarter);
                continue;
            }
            if (quarter.periodEnd() == null || !quarter.periodEnd().isBefore(release.date())
                    || ChronoUnit.DAYS.between(quarter.periodEnd(), release.date()) > REPORTED_WITHIN_DAYS) continue;
            // A report belongs to the quarter before it unless another report lies in between.
            boolean another = releases.stream().anyMatch(other -> other.date().isAfter(quarter.periodEnd()) && other.date().isBefore(release.date()) && !near(other.date(), release.date()));
            if (!another && (best == null || quarter.periodEnd().isAfter(best.periodEnd()))) best = quarter;
        }
        if (best != null) return earnings(best);
        return entries.stream().filter(entry -> near(entry.timing().date(), release.date()) && entry.details() instanceof EventDetails.Earnings)
                .map(entry -> (EventDetails.Earnings) entry.details()).findFirst().orElse(null);
    }

    private static EventDetails.Earnings earnings(PastFigures.Quarter quarter) {
        return new EventDetails.Earnings(quarter.epsEstimate(), quarter.epsActual(), quarter.revenueEstimate(), quarter.revenueActual(), quarter.currency());
    }

    private static String gap(List<PastReport> reports, List<DailyBar> bars) {
        if (reports.isEmpty()) return "Zu früheren Berichten ist noch nichts bekannt.";
        if (!bars.isEmpty() || reports.stream().allMatch(report -> report.reaction().isPresent())) return "";
        return reports.stream().anyMatch(report -> report.reaction().isPresent()) ? "Es sind keine Tageskurse da, deshalb fehlt bei früheren Berichten, wie der Kurs reagiert hat."
                : "Es sind keine Tageskurse da, deshalb fehlt, wie der Kurs reagiert hat.";
    }

    private static <T> List<T> quietly(Supplier<List<T>> source) {
        try {
            List<T> answer = source.get();
            return answer == null ? List.of() : answer;
        } catch (RuntimeException | LinkageError unavailable) {
            // One source missing leaves the others; the record says what is not there.
            return List.of();
        }
    }

    private void keep(EarningsRecord record, int started) {
        synchronized (this) {
            for (String name : names(record.subject())) {
                known.put(name, record);
                if (started == times) stale.remove(name);
                else stale.add(name);
            }
            // A gap that a better source may have closed in the meantime is read once more right away.
            if (started == times || record.gap().isEmpty()) waiting.remove(key(record.subject()));
        }
        for (Consumer<EventSubject> listener : listeners) {
            try {
                listener.accept(record.subject());
            } catch (RuntimeException ignored) {
                // One failing listener must not keep the others from learning about it.
            }
        }
    }

    /** Called on a worker thread after a company was read. */
    public AutoCloseable onChange(Consumer<EventSubject> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
