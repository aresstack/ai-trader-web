package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * The next report of a company whose day nobody has announced, estimated from the days of its former ones, see
 * {@link ReportRhythm}. The calendar pages reach five weeks ahead and leave out companies on crowded days; an estimate
 * still warns whoever is about to buy. And where they guess, they do it badly: a quarter after the last report, although
 * the figures of a whole year take weeks longer than those of a quarter. Coca-Cola stood on the 27th of January that way
 * and reports around the 10th of February every year. So the estimate takes the place of a guess ({@link #better}).
 *
 * <p>It is worked out whenever it is asked for and never stored in the calendar, so it is gone the moment a source knows
 * the day. It stands before the official directory of publications and remembers what that says about a company, over
 * the end of the program as well: an answer comes at once, and the directory is asked about a company once in a month.
 */
public final class ReportForecast implements ReportDays {
    /** The source an estimated date names. */
    public static final String SOURCE = "eigene Schätzung";
    /** Two years for most companies, more than one for those that publish twice in a quarter. */
    static final int MOST = 12;
    /** Closer to the estimated day than half a quarter, a date of the calendar means the same report. */
    private static final int SAME_REPORT_DAYS = 45;
    /** Between two reports nothing changes in what is known of a company. */
    private static final Duration FRESH = Duration.ofDays(30);
    /** Some days before the estimated one the report may be out already, and from that day on any hour. */
    private static final Duration FRESH_WHEN_NEAR = Duration.ofDays(1), FRESH_WHEN_DUE = Duration.ofHours(6);
    /** What could not be read rests this long, so one company in trouble does not keep the others from their turn. */
    private static final Duration PAUSE = Duration.ofHours(1);
    /** So many failures in a row mean that the directory cannot be reached at all. */
    private static final int FAILURES = 3;
    /** Readers look again after every so many companies, not after each. */
    private static final int AT_A_TIME = 10;

    /**
     * What the directory said about a company.
     *
     * @param days days of its reports in New York, newest first; empty when it has none there
     */
    public record Published(Instant readAt, List<LocalDate> days) {
        public Published {
            Objects.requireNonNull(readAt, "readAt");
            days = List.copyOf(days);
        }
    }

    /** Keeps the answers of the directory by ticker. */
    public interface Store {
        Map<String, Published> load();

        void save(Map<String, Published> companies);

        static Store none() {
            return new Store() {
                @Override public Map<String, Published> load() { return Map.of(); }
                @Override public void save(Map<String, Published> companies) { }
            };
        }
    }

    private final EventCalendar calendar;
    private final Supplier<ReportDays> directory;
    private final Store store;
    private final Executor worker;
    private final Map<String, Published> known = new HashMap<>();
    private final Object writing = new Object();
    private final Map<String, Instant> failed = new HashMap<>();
    private final Set<String> waiting = new LinkedHashSet<>();
    private boolean running;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** @param directory asked each time, because it may start later; may give null */
    public ReportForecast(EventCalendar calendar, Supplier<ReportDays> directory, Store store, Executor worker) {
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.directory = directory == null ? ReportDays::none : directory;
        this.store = store == null ? Store.none() : store;
        this.worker = Objects.requireNonNull(worker, "worker");
        try {
            known.putAll(this.store.load());
        } catch (RuntimeException unreadable) {
            // Without the file the directory is asked again; nothing else is lost.
        }
    }

    private static String key(String symbol) {
        return symbol.strip().toUpperCase(Locale.ROOT);
    }

    private LocalDate today() {
        return LocalDate.now(calendar.clock().withZone(GermanMoment.ZONE));
    }

    // --- The directory -------------------------------------------------------------------------

    /** What the directory answers now; it is remembered. Blocking. */
    @Override public List<ReportDay> past(String symbol, int most) {
        ReportDays source = directory.get();
        if (source == null || symbol == null || symbol.isBlank()) return List.of();
        List<ReportDay> answer = source.past(symbol, Math.max(most, MOST));
        if (keep(symbol, answer)) tell();
        return answer.stream().limit(most).toList();
    }

    /** True when the days are other ones than those known before. */
    private boolean keep(String symbol, List<ReportDay> answer) {
        List<LocalDate> days = answer.stream().map(report -> report.published().atZone(MarketSession.NEW_YORK).toLocalDate())
                .distinct().sorted(Comparator.reverseOrder()).toList();
        Published before;
        synchronized (this) {
            before = known.put(key(symbol), new Published(calendar.clock().instant(), days));
            failed.remove(key(symbol));
        }
        save();
        return before == null || !before.days().equals(days);
    }

    private void save() {
        synchronized (writing) {
            Map<String, Published> all;
            synchronized (this) {
                all = Map.copyOf(known);
            }
            try {
                store.save(all);
            } catch (RuntimeException unwritable) {
                // It holds until the program ends; after the next start the directory is asked again.
            }
        }
    }

    /**
     * Reads the former reports of these companies one after the other in the background, as far as they are not known, nobody
     * has announced the next one and there is a ticker to ask by. {@link #onChange} tells when something new is known.
     *
     * @param most so many of them at a time; whoever is left has its turn when this is called again
     */
    public void look(Collection<EventSubject> companies, int most) {
        List<String> missing = companies.stream().filter(company -> company.company() && !company.symbol().isEmpty() && due(company.symbol()) && !announced(company))
                .map(company -> key(company.symbol())).distinct().limit(most).toList();
        synchronized (this) {
            waiting.addAll(missing);
            if (running || waiting.isEmpty()) return;
            running = true;
        }
        try {
            worker.execute(this::work);
        } catch (RuntimeException rejected) {
            // The program is closing.
            synchronized (this) {
                running = false;
            }
        }
    }

    private void work() {
        int read = 0, failures = 0;
        boolean news = false;
        ReportDays source = directory.get();
        while (true) {
            String symbol;
            synchronized (this) {
                // The next look asks again for whoever is left when the directory cannot be reached.
                if (source == null || failures >= FAILURES) waiting.clear();
                if (waiting.isEmpty()) {
                    running = false;
                    break;
                }
                symbol = waiting.iterator().next();
                waiting.remove(symbol);
            }
            try {
                news |= keep(symbol, source.past(symbol, MOST));
                failures = 0;
            } catch (RuntimeException | LinkageError unreachable) {
                failures++;
                synchronized (this) {
                    failed.put(symbol, calendar.clock().instant());
                }
            }
            if (news && ++read % AT_A_TIME == 0) {
                tell();
                news = false;
            }
        }
        if (news) tell();
    }

    private boolean due(String symbol) {
        Published answer;
        synchronized (this) {
            Instant tried = failed.get(key(symbol));
            if (tried != null && calendar.clock().instant().isBefore(tried.plus(PAUSE))) return false;
            answer = known.get(key(symbol));
        }
        if (answer == null) return true;
        LocalDate today = today();
        long days = ReportRhythm.next(answer.days(), today).map(expected -> ChronoUnit.DAYS.between(today, expected.day())).orElse(Long.MAX_VALUE);
        Duration fresh = days <= 1 ? FRESH_WHEN_DUE : days <= ReportRhythm.AROUND_DAYS ? FRESH_WHEN_NEAR : FRESH;
        return Duration.between(answer.readAt(), calendar.clock().instant()).compareTo(fresh) >= 0;
    }

    // --- The estimate --------------------------------------------------------------------------

    /** The report to reckon with where the calendar has none, as an entry like those of the calendar; empty while nothing is known. Never blocks. */
    public Optional<CalendarEntry> next(EventSubject company) {
        if (company == null || !company.company()) return Optional.empty();
        List<CalendarEntry> reports = reports(company);
        LocalDate today = today();
        Published answer;
        synchronized (this) {
            answer = company.symbol().isEmpty() ? null : known.get(key(company.symbol()));
        }
        List<LocalDate> days = new ArrayList<>(answer == null ? List.of() : answer.days());
        reports.stream().filter(entry -> happened(entry, today)).map(entry -> entry.timing().date()).forEach(days::add);
        ReportRhythm.Expected expected = ReportRhythm.next(days, today).orElse(null);
        if (expected == null || reports.stream().map(entry -> entry.timing().date()).anyMatch(day -> !day.isBefore(today) && same(day, expected.day()))) return Optional.empty();
        Instant learnt = answer != null ? answer.readAt() : reports.stream().map(entry -> entry.source().observedAt()).max(Comparator.naturalOrder()).orElseThrow();
        return Optional.of(entry(company, expected, learnt));
    }

    /**
     * The same report on the day to reckon with, where all sources only guess its day and the company's former reports are
     * known; the entry itself otherwise. Never blocks. What the sources expect of the report stays, and a guess that has
     * passed without a result is still one.
     */
    public CalendarEntry better(CalendarEntry guess) {
        // Who had announced a day and guesses now has postponed the report: the year before is no guide any more.
        if (guess.status() != EventStatus.ESTIMATED || !guess.timing().dated() || guess.previous() != null || guess.subject().symbol().isEmpty()
                || EarningsHistory.result(guess.details())) return guess;
        LocalDate today = today();
        Published answer;
        synchronized (this) {
            answer = known.get(key(guess.subject().symbol()));
        }
        ReportRhythm.Expected expected = answer == null ? null : ReportRhythm.next(answer.days(), today).orElse(null);
        // A company later than last year may report on any day, and then one guess is as good as the other.
        if (expected == null || expected.first().isBefore(today) || !same(guess.timing().date(), expected.day())) return guess;
        List<EventSource> sources = new ArrayList<>(List.of(EventSource.of(SOURCE, answer.readAt())));
        sources.addAll(guess.sources());
        return new CalendarEntry(guess.id(), guess.kind(), guess.subject(), timing(guess.subject(), expected.day(), expected.before()), EventStatus.ESTIMATED,
                sources.getFirst(), "", sources, "", guess.period(), guess.details(), guess.firstKnown(), null, guess.revision(), guess.firstKnownAt());
    }

    private static boolean same(LocalDate named, LocalDate expected) {
        return Math.abs(ChronoUnit.DAYS.between(named, expected)) <= SAME_REPORT_DAYS;
    }

    private boolean announced(EventSubject company) {
        LocalDate today = today();
        return reports(company).stream().anyMatch(entry -> !entry.timing().date().isBefore(today) && entry.status() != EventStatus.ESTIMATED);
    }

    private List<CalendarEntry> reports(EventSubject company) {
        return calendar.eventsOf(company).stream().filter(entry -> entry.kind() == EventKind.EARNINGS_RELEASE && entry.timing().dated()).toList();
    }

    /** An estimated day that passed without a result was a guess, not a report. */
    private static boolean happened(CalendarEntry entry, LocalDate today) {
        return !entry.timing().date().isAfter(today) && (EarningsHistory.result(entry.details())
                || entry.status() != EventStatus.ESTIMATED && entry.timing().date().isBefore(today));
    }

    /** @param learnt when its former reports were read; the same estimate is the same entry, whenever it is asked for */
    private static CalendarEntry entry(EventSubject company, ReportRhythm.Expected expected, Instant learnt) {
        EventSource source = EventSource.of(SOURCE, learnt);
        // A late report moves along with today; what is kept about it, such as a notice already given, goes by its first day.
        return new CalendarEntry("expected|" + company.display(), EventKind.EARNINGS_RELEASE, company, timing(company, expected.day(), expected.before()),
                EventStatus.ESTIMATED, source, "", List.of(source), "", "", EventDetails.NONE, timing(company, expected.first(), expected.before()), null, 0, learnt);
    }

    /** The day of a year ago is all there is to say about how the estimate came about. */
    private static EventTiming timing(EventSubject company, LocalDate day, LocalDate before) {
        ZoneId zone = company.symbol().isEmpty() ? MarketSession.BERLIN : MarketSession.NEW_YORK;
        return EventTiming.on(day, MarketPhase.UNKNOWN, zone).withRawText(BriefingText.day(before, before));
    }

    /** Whether the program itself estimated this date, and no source named it. */
    public static boolean made(CalendarEntry entry) {
        return entry.source().name().equals(SOURCE);
    }

    /** The day of the report a year before an estimated one, e.g. "30. Januar". */
    static String yearBefore(CalendarEntry entry) {
        return entry.timing().rawText();
    }

    // --- Listeners -----------------------------------------------------------------------------

    /** Called on a worker thread after more is known about a company. */
    public AutoCloseable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void tell() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
                // One failing listener must not keep the others from learning about it.
            }
        }
    }
}
