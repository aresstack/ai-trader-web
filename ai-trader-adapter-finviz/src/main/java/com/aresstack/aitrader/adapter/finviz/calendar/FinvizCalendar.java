package com.aresstack.aitrader.adapter.finviz.calendar;

import com.aresstack.aitrader.adapter.finviz.calendar.FinvizCalendarPage.View;
import com.aresstack.aitrader.adapter.finviz.shared.FinvizHttp;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventCoverage;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

/**
 * Fills the event calendar from the three public calendar pages of Finviz: report dates,
 * ex-dividend days and US economic figures. No login, no export address, no page of a single stock.
 *
 * <p>The pages are read the way a patient reader would open them, and never more often than their
 * content can change:
 * <ul>
 *   <li>one request at a time with a pause in between, at most {@link #MAX_REQUESTS} per run; what
 *       does not fit is read by the next run, nearest days first;</li>
 *   <li>a page shows fifty rows of its day and no more, whatever page number is asked for. But it sorts
 *       them by each of its columns, so a crowded day is read in several orders, the largest companies
 *       first, until every row has been seen. First come the large companies of all days, then the rest;</li>
 *   <li>a day whose rows have not all been seen is never claimed as covered;</li>
 *   <li>a page is asked again only when it is due: today's pages hourly at most, days ahead twice a
 *       day, days gone by once more after they have settled and then never again; the rest of a crowded
 *       day less often;</li>
 *   <li>companies' dates are read a week back, economic figures six weeks, because a monthly figure is
 *       compared with the one before;</li>
 *   <li>a refusal by the site (403, 429) stops every request for {@link #BACK_OFF};</li>
 *   <li>when a request fails, what was read before stays as it is.</li>
 * </ul>
 * When each page was last read survives a restart, so starting the application does not read
 * everything anew.
 */
public final class FinvizCalendar implements EventCalendarSource {
    public static final String NAME = "Finviz";
    static final String BASE = "https://finviz.com/calendar/";
    /** Requests of one run. */
    static final int MAX_REQUESTS = 24;
    static final Duration PAUSE = Duration.ofMillis(1500);
    static final Duration BACK_OFF = Duration.ofMinutes(30);
    /** Days back and ahead of today that are read without being asked for one by one. */
    static final int DAYS_BACK = 7;
    static final int DAYS_AHEAD = 35;
    /** Monthly figures are compared with their last release, so their weeks go further back; a week gone by is read once. */
    static final int RELEASES_BACK = 45;
    /**
     * The rest of a crowded day: results of today and yesterday come in all day long, dates ahead move slowly. A bit less
     * than the full time, because it is only looked at after the first rows of the day.
     */
    private static final Duration REST_NOW = Duration.ofMinutes(150), REST_ELSEWHERE = Duration.ofHours(20);

    /** What is noted about a sheet: when its first rows were read, when all of it, and how far a reading under way has come. */
    private static final String FIRST = "first", WHOLE = "whole", NEXT = "next", SEEN = "seen", MISSING = "missing";
    private static final Set<String> NOTES = Set.of(FIRST, WHOLE, NEXT, SEEN, MISSING);

    /** Waits between two requests; replaced in tests. */
    public interface Pause {
        void await(Duration time) throws InterruptedException;
    }

    /** A day of one of the two company lists, or a week of economic figures. */
    private record Sheet(View view, LocalDate day) {
        /**
         * The orders this list is read in. Each shows the first fifty rows of its own. On the busiest day of January 2027,
         * with 163 reports, these eight reach all but one or two; the first four already reach 142.
         */
        List<String> orders() {
            return switch (view) {
                case EARNINGS -> List.of("-marketCap", "marketCap", "ticker", "-ticker", "epsEstimate", "-salesEstimate", "-epsEstimate", "salesEstimate");
                // This list does not sort by size. At the end of a month it is full of funds nobody misses.
                case DIVIDENDS -> List.of("ticker", "-ticker", "-ordinary", "yield");
                case ECONOMIC -> List.of("");
            };
        }

        URI address(String order) {
            return URI.create(BASE + view.path() + "?dateFrom=" + day + (order.isEmpty() ? "" : "&sort=" + order));
        }

        String note(String what) {
            return view.path() + "|" + day + "|" + what;
        }

        /** Its last day: a week for economic figures. */
        LocalDate last() {
            return view == View.ECONOMIC ? day.plusDays(6) : day;
        }
    }

    /** What one run brought together. */
    private static final class Run {
        final Instant now;
        final LocalDate today;
        final List<MarketEvent> events = new ArrayList<>();
        final List<EventCoverage> coverage = new ArrayList<>();
        final List<EventCoverage> gaps = new ArrayList<>();
        int requests;
        int unread;
        /** Something due was left for the next run. */
        boolean open;

        Run(Instant now, LocalDate today) {
            this.now = now;
            this.today = today;
        }

        boolean exhausted() {
            if (requests >= MAX_REQUESTS) open = true;
            return open;
        }
    }

    private final FinvizHttp.Transport transport;
    private final Clock clock;
    private final Path stateFile;
    private final Pause pause;
    private final Properties notes = new Properties();
    private Instant refusedUntil;
    private boolean requested;

    /** Reads the public pages over the network. */
    public FinvizCalendar(Clock clock, Path stateFile) {
        this(FinvizHttp::get, clock, stateFile, time -> Thread.sleep(time.toMillis()));
    }

    public FinvizCalendar(FinvizHttp.Transport transport, Clock clock, Path stateFile, Pause pause) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.stateFile = stateFile;
        this.pause = pause == null ? time -> { } : pause;
        if (stateFile != null && Files.isRegularFile(stateFile)) {
            try (InputStream in = Files.newInputStream(stateFile)) {
                notes.load(in);
            } catch (IOException | IllegalArgumentException unreadable) {
                notes.clear();
            }
        }
        forgetOld();
    }

    @Override public String name() {
        return NAME;
    }

    @Override public synchronized EventFeed load(EventQuery query) {
        Instant now = clock.instant();
        if (refusedUntil != null && now.isBefore(refusedUntil)) {
            throw new IllegalStateException("Finviz hat den Abruf abgelehnt; der nächste Versuch folgt frühestens in "
                    + Math.max(1, Duration.between(now, refusedUntil).toMinutes()) + " Minuten.");
        }
        LocalDate today = LocalDate.ofInstant(now, MarketSession.NEW_YORK);
        LocalDate to = min(query.to(), today.plusDays(DAYS_AHEAD));
        List<String> warnings = new ArrayList<>();
        boolean companies = query.kinds().contains(EventKind.EARNINGS_RELEASE) || query.kinds().contains(EventKind.EX_DIVIDEND);
        if (query.from().isBefore(today.minusDays(companies ? DAYS_BACK : RELEASES_BACK)) || query.to().isAfter(to)) {
            warnings.add("Finviz wird nur von " + DAYS_BACK + " Tagen zurück, bei Konjunkturdaten von " + RELEASES_BACK + ", bis " + DAYS_AHEAD
                    + " Tage voraus abgerufen.");
        }
        List<Sheet> plan = plan(query, to, today);
        Run run = new Run(now, today);
        String failure = null;
        requested = false;
        try {
            for (Sheet sheet : plan) {
                if (due(sheet, now, today) && !run.exhausted()) readFirst(sheet, run);
            }
            for (Sheet sheet : plan) readRest(sheet, run);
        } catch (RuntimeException problem) {
            failure = problem.getMessage() == null ? problem.getClass().getSimpleName() : problem.getMessage();
        }
        save();
        if (failure != null && run.events.isEmpty()) throw new IllegalStateException(failure);
        if (run.unread > 0) warnings.add(run.unread + (run.unread == 1 ? " Zeile war" : " Zeilen waren") + " nicht lesbar und fehlen.");
        if (run.open) warnings.add("Weitere Tage folgen mit dem nächsten Abruf.");
        else if (plan.stream().anyMatch(sheet -> sheet.view() == View.EARNINGS && number(sheet, MISSING) > 0)) {
            warnings.add("An sehr vollen Tagen fehlen einzelne kleinere Firmen, die großen sind immer dabei.");
        }
        return new EventFeed(run.events, run.coverage, run.gaps, warnings, failure == null, run.open, failure);
    }

    // --- What to read, in which order ------------------------------------------------------------

    /** The economic weeks and the days of the two company lists, nearest to today first. */
    private static List<Sheet> plan(EventQuery query, LocalDate to, LocalDate today) {
        List<Sheet> plan = new ArrayList<>();
        if (query.kinds().contains(EventKind.ECONOMIC_RELEASE)) {
            Set<LocalDate> weeks = new LinkedHashSet<>();
            for (LocalDate day = max(query.from(), today.minusDays(RELEASES_BACK)); !day.isAfter(to); day = day.plusDays(1)) {
                weeks.add(day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
            }
            weeks.forEach(monday -> plan.add(new Sheet(View.ECONOMIC, monday)));
        }
        boolean earnings = query.kinds().contains(EventKind.EARNINGS_RELEASE);
        boolean dividends = query.kinds().contains(EventKind.EX_DIVIDEND);
        for (LocalDate day = max(query.from(), today.minusDays(DAYS_BACK)); !day.isAfter(to); day = day.plusDays(1)) {
            // Neither reports nor ex-days are listed for a weekend.
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            if (earnings) plan.add(new Sheet(View.EARNINGS, day));
            if (dividends) plan.add(new Sheet(View.DIVIDENDS, day));
        }
        // Today and the running week, then days ahead before days gone by at the same distance.
        plan.sort(Comparator.comparingLong((Sheet sheet) -> distance(sheet, today)).thenComparing(sheet -> sheet.view() != View.ECONOMIC)
                .thenComparing(Sheet::day, Comparator.reverseOrder()));
        return plan;
    }

    private static long distance(Sheet sheet, LocalDate today) {
        if (today.isBefore(sheet.day())) return ChronoUnit.DAYS.between(today, sheet.day());
        return today.isAfter(sheet.last()) ? ChronoUnit.DAYS.between(sheet.last(), today) : 0;
    }

    /**
     * A page is due when it was never read or its content may have changed since: today's and
     * yesterday's report dates and the running economic week after an hour, pages ahead after twelve
     * hours, ex-days after a day, pages gone by once more when they were last read before their days
     * had settled.
     */
    private boolean due(Sheet sheet, Instant now, LocalDate today) {
        Instant last = moment(sheet, FIRST);
        if (last == null) return true;
        Duration age = Duration.between(last, now);
        if (sheet.view() == View.DIVIDENDS) {
            // An ex-day does not change within a day; one gone by is read once more after it has passed.
            boolean settled = !LocalDate.ofInstant(last, MarketSession.NEW_YORK).isBefore(sheet.day());
            return (!sheet.day().isBefore(today) || !settled) && age.compareTo(Duration.ofHours(24)) >= 0;
        }
        if (current(sheet, today)) return age.compareTo(Duration.ofHours(1)) >= 0;
        if (sheet.day().isAfter(today)) return age.compareTo(Duration.ofHours(12)) >= 0;
        // Gone by: results and published values settle within a few days.
        return LocalDate.ofInstant(last, MarketSession.NEW_YORK).isBefore(sheet.last().plusDays(3)) && age.compareTo(Duration.ofHours(12)) >= 0;
    }

    /** Today, yesterday and the running week: figures come in while they are looked at. */
    private static boolean current(Sheet sheet, LocalDate today) {
        return !sheet.day().isAfter(today) && !sheet.last().isBefore(today.minusDays(1));
    }

    // --- Reading one day -------------------------------------------------------------------------

    /** The first rows of a day, for most days all there are. Of a crowded one the rest is read afterwards, if it is due as well. */
    private void readFirst(Sheet sheet, Run run) {
        FinvizCalendarPage page = fetch(sheet, sheet.orders().get(0), run);
        run.events.addAll(page.events());
        note(sheet, FIRST, Long.toString(run.now.toEpochMilli()));
        Instant whole = moment(sheet, WHOLE);
        if (page.whole()) {
            // Rows that could not be read are not an absence of events: no claim to have covered the day.
            finish(sheet, run, page.skipped() == 0, 0);
        } else if (whole == null || Duration.between(whole, run.now).compareTo(current(sheet, run.today) ? REST_NOW : REST_ELSEWHERE) >= 0) {
            Set<String> seen = new LinkedHashSet<>();
            page.events().forEach(event -> seen.add(row(event)));
            note(sheet, NEXT, "1");
            note(sheet, SEEN, String.join(",", seen));
            if (whole == null) run.gaps.add(span(sheet, run.now));
        }
    }

    /** Goes on with a crowded day, order by order, until every row has been seen or the orders are used up. */
    private void readRest(Sheet sheet, Run run) {
        List<String> orders = sheet.orders();
        for (int next = number(sheet, NEXT); next > 0; next = number(sheet, NEXT)) {
            if (next >= orders.size()) {
                notes.remove(sheet.note(NEXT));
                return;
            }
            if (run.exhausted()) return;
            FinvizCalendarPage page = fetch(sheet, orders.get(next), run);
            Set<String> seen = seen(sheet);
            for (MarketEvent event : page.events()) {
                if (seen.add(row(event))) run.events.add(event);
            }
            int missing = page.listed() - seen.size();
            if (missing <= 0 || next + 1 == orders.size()) {
                finish(sheet, run, missing <= 0, missing);
            } else {
                note(sheet, NEXT, Integer.toString(next + 1));
                note(sheet, SEEN, String.join(",", seen));
            }
        }
    }

    /** @param missing rows of the day that no order has shown */
    private void finish(Sheet sheet, Run run, boolean complete, int missing) {
        notes.remove(sheet.note(NEXT));
        notes.remove(sheet.note(SEEN));
        note(sheet, WHOLE, Long.toString(run.now.toEpochMilli()));
        if (missing > 0) note(sheet, MISSING, Integer.toString(missing));
        else notes.remove(sheet.note(MISSING));
        (complete ? run.coverage : run.gaps).add(span(sheet, run.now));
    }

    /** What tells one row of a day from the others: the company, and for two payments of one company the amount. */
    private static String row(MarketEvent event) {
        String amount = event.details() instanceof EventDetails.Dividend dividend && dividend.amount() != null ? "/" + dividend.amount().toPlainString() : "";
        return event.subject().symbol() + amount;
    }

    private static EventCoverage span(Sheet sheet, Instant now) {
        return switch (sheet.view()) {
            case ECONOMIC -> new EventCoverage(NAME, EnumSet.of(EventKind.ECONOMIC_RELEASE), sheet.day(), sheet.last(), now);
            case EARNINGS -> new EventCoverage(NAME, EnumSet.of(EventKind.EARNINGS_RELEASE), sheet.day(), throughWeekend(sheet.day()), now);
            case DIVIDENDS -> new EventCoverage(NAME, EnumSet.of(EventKind.EX_DIVIDEND), sheet.day(), throughWeekend(sheet.day()), now);
        };
    }

    /** Nothing is listed for a weekend, so a Friday read to its end answers for the two days after it as well. */
    private static LocalDate throughWeekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.FRIDAY ? day.plusDays(2) : day;
    }

    private FinvizCalendarPage fetch(Sheet sheet, String order, Run run) {
        URI address = sheet.address(order);
        try {
            if (requested) pause.await(PAUSE);
            requested = true;
            run.requests++;
            FinvizHttp.Response response = transport.get(address);
            if (response.status() == 403 || response.status() == 429) {
                refusedUntil = run.now.plus(BACK_OFF);
                throw new IllegalStateException("Finviz lehnt den Abruf ab (HTTP " + response.status() + ").");
            }
            if (response.status() != 200) {
                throw new IllegalStateException("Finviz antwortet mit HTTP " + response.status() + ".");
            }
            FinvizCalendarPage page = FinvizCalendarPage.read(response.body(), sheet.view(), new EventSource(NAME, address.toString(), run.now));
            run.unread += page.skipped();
            return page;
        } catch (IOException unreachable) {
            throw new IllegalStateException(Unreached.describe("Finviz", unreachable));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        }
    }

    // --- What is remembered ----------------------------------------------------------------------

    private void note(Sheet sheet, String what, String value) {
        notes.setProperty(sheet.note(what), value);
    }

    private Set<String> seen(Sheet sheet) {
        Set<String> seen = new LinkedHashSet<>(List.of(notes.getProperty(sheet.note(SEEN), "").split(",")));
        seen.remove("");
        return seen;
    }

    private int number(Sheet sheet, String what) {
        try {
            return Integer.parseInt(notes.getProperty(sheet.note(what), "0"));
        } catch (NumberFormatException unreadable) {
            return 0;
        }
    }

    private Instant moment(Sheet sheet, String what) {
        try {
            String text = notes.getProperty(sheet.note(what));
            return text == null ? null : Instant.ofEpochMilli(Long.parseLong(text));
        } catch (NumberFormatException unreadable) {
            return null;
        }
    }

    /** Days nobody asks for any more, and what an earlier version noted in another way. */
    private void forgetOld() {
        LocalDate oldest = LocalDate.ofInstant(clock.instant(), MarketSession.NEW_YORK).minusDays(RELEASES_BACK + 14);
        notes.stringPropertyNames().stream().filter(name -> {
            String[] parts = name.split("\\|");
            try {
                return parts.length != 3 || !NOTES.contains(parts[2]) || LocalDate.parse(parts[1]).isBefore(oldest);
            } catch (java.time.DateTimeException unreadable) {
                return true;
            }
        }).forEach(notes::remove);
    }

    private void save() {
        if (stateFile == null) return;
        try {
            if (stateFile.getParent() != null) Files.createDirectories(stateFile.getParent());
            try (OutputStream out = Files.newOutputStream(stateFile)) {
                notes.store(out, "When each Finviz calendar page was last read");
            }
        } catch (IOException ignored) {
            // Without the file the pages are read again after a restart; nothing else is lost.
        }
    }

    private static LocalDate max(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
