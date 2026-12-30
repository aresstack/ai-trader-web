package com.aresstack.aitrader.adapter.finviz.calendar;

import com.aresstack.aitrader.adapter.finviz.calendar.FinvizCalendarPage.View;
import com.aresstack.aitrader.adapter.finviz.shared.FinvizHttp;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventCoverage;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.sources.Unreached;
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
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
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
 *   <li>a page is asked again only when it is due: today's pages hourly at most, days ahead twice a
 *       day, days gone by once more after they have settled and then never again;</li>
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
    /** Pages of one day; more than the provider has shown for the busiest days. */
    static final int MAX_PAGES = 12;
    static final Duration PAUSE = Duration.ofMillis(1500);
    static final Duration BACK_OFF = Duration.ofMinutes(30);
    /** Days back and ahead of today that are read without being asked for one by one. */
    static final int DAYS_BACK = 7;
    static final int DAYS_AHEAD = 35;
    /** Monthly figures are compared with their last release, so their weeks go further back; a week gone by is read once. */
    static final int RELEASES_BACK = 45;

    /** Waits between two requests; replaced in tests. */
    public interface Pause {
        void await(Duration time) throws InterruptedException;
    }

    private record Request(View view, LocalDate day, int page) {
        String key() {
            return view.path() + "|" + day + "|" + page;
        }

        URI address() {
            return URI.create(BASE + view.path() + "?dateFrom=" + day + (page > 1 ? "&page=" + page : ""));
        }
    }

    private final FinvizHttp.Transport transport;
    private final Clock clock;
    private final Path stateFile;
    private final Pause pause;
    private final Properties fetched = new Properties();
    private Instant refusedUntil;
    private boolean requested;

    /** Reads the public pages over the network. */
    public FinvizCalendar(Clock clock, Path stateFile) {
        this(FinvizHttp::get, clock, stateFile, time -> Thread.sleep(time.toMillis()));
    }

    public FinvizCalendar(FinvizHttp.Transport transport, Clock clock, Path stateFile, Pause pause) {
        this.transport = java.util.Objects.requireNonNull(transport, "transport");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.stateFile = stateFile;
        this.pause = pause == null ? time -> { } : pause;
        if (stateFile != null && Files.isRegularFile(stateFile)) {
            try (InputStream in = Files.newInputStream(stateFile)) {
                fetched.load(in);
            } catch (IOException | IllegalArgumentException unreadable) {
                fetched.clear();
            }
        }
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
        List<MarketEvent> events = new ArrayList<>();
        List<EventCoverage> coverage = new ArrayList<>();
        int requests = 0;
        boolean open = false;
        int unread = 0;
        String failure = null;
        requested = false;
        try {
            for (Request first : plan(query, to, today)) {
                int pages = pages(first);
                boolean complete = true;
                boolean anyRead = false;
                for (int page = 1; page <= pages; page++) {
                    Request request = new Request(first.view(), first.day(), page);
                    if (!due(request, now, today)) continue;
                    if (requests >= MAX_REQUESTS) {
                        complete = false;
                        open = true;
                        break;
                    }
                    FinvizCalendarPage read = fetch(request, now);
                    requests++;
                    anyRead = true;
                    events.addAll(read.events());
                    if (read.skipped() > 0) {
                        // Rows that could not be read are not an absence of events: no claim to have covered the day.
                        complete = false;
                        unread += read.skipped();
                    }
                    fetched.setProperty(request.key(), Long.toString(now.toEpochMilli()));
                    if (page == 1) {
                        pages = Math.min(read.totalPages(), MAX_PAGES);
                        fetched.setProperty(first.view().path() + "|" + first.day() + "|pages", Integer.toString(pages));
                        String cut = first.view().path() + "|" + first.day() + "|cut";
                        if (read.totalPages() > MAX_PAGES) fetched.setProperty(cut, "true");
                        else fetched.remove(cut);
                        if (read.totalPages() > MAX_PAGES) {
                            warnings.add("Für den " + first.day() + " zeigt Finviz mehr Seiten, als abgerufen werden.");
                        }
                    }
                }
                // Pages beyond the limit stay unread: such a day is never claimed as covered, on later runs neither.
                if (fetched.containsKey(first.view().path() + "|" + first.day() + "|cut")) complete = false;
                if (complete && anyRead) coverage.add(covered(first, now));
                if (requests >= MAX_REQUESTS && open) break;
            }
        } catch (RuntimeException problem) {
            failure = problem.getMessage() == null ? problem.getClass().getSimpleName() : problem.getMessage();
        }
        save();
        if (failure != null && events.isEmpty()) throw new IllegalStateException(failure);
        if (unread > 0) warnings.add(unread + (unread == 1 ? " Zeile war" : " Zeilen waren") + " nicht lesbar und fehlen.");
        if (open) warnings.add("Weitere Tage folgen mit dem nächsten Abruf.");
        return new EventFeed(events, coverage, warnings, failure == null, open, failure);
    }

    // --- What to read, in which order ------------------------------------------------------------

    /** First pages: the economic weeks, then report dates and ex-days day by day, nearest to today first. */
    private static List<Request> plan(EventQuery query, LocalDate to, LocalDate today) {
        List<Request> plan = new ArrayList<>();
        if (query.kinds().contains(EventKind.ECONOMIC_RELEASE)) {
            Set<LocalDate> weeks = new LinkedHashSet<>();
            for (LocalDate day = max(query.from(), today.minusDays(RELEASES_BACK)); !day.isAfter(to); day = day.plusDays(1)) {
                weeks.add(day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
            }
            weeks.stream().sorted(nearest(today)).forEach(monday -> plan.add(new Request(View.ECONOMIC, monday, 1)));
        }
        boolean earnings = query.kinds().contains(EventKind.EARNINGS_RELEASE);
        boolean dividends = query.kinds().contains(EventKind.EX_DIVIDEND);
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = max(query.from(), today.minusDays(DAYS_BACK)); !day.isAfter(to); day = day.plusDays(1)) {
            // Neither reports nor ex-days are listed for a weekend.
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) days.add(day);
        }
        days.sort(nearest(today));
        for (LocalDate day : days) {
            if (earnings) plan.add(new Request(View.EARNINGS, day, 1));
            if (dividends) plan.add(new Request(View.DIVIDENDS, day, 1));
        }
        return plan;
    }

    private static Comparator<LocalDate> nearest(LocalDate today) {
        // Today, then days ahead before days gone by at the same distance.
        return Comparator.comparingLong((LocalDate day) -> Math.abs(java.time.temporal.ChronoUnit.DAYS.between(today, day)))
                .thenComparing(Comparator.reverseOrder());
    }

    private int pages(Request first) {
        try {
            return Math.max(1, Math.min(MAX_PAGES, Integer.parseInt(fetched.getProperty(first.view().path() + "|" + first.day() + "|pages", "1"))));
        } catch (NumberFormatException unreadable) {
            return 1;
        }
    }

    /**
     * A page is due when it was never read or its content may have changed since: today's and
     * yesterday's report dates and the running economic week after an hour, pages ahead after twelve
     * hours, ex-days after a day, pages gone by once more when they were last read before their days
     * had settled.
     */
    boolean due(Request request, Instant now, LocalDate today) {
        String stamp = fetched.getProperty(request.key());
        if (stamp == null) return true;
        Instant last;
        try {
            last = Instant.ofEpochMilli(Long.parseLong(stamp));
        } catch (NumberFormatException unreadable) {
            return true;
        }
        Duration age = Duration.between(last, now);
        LocalDate lastDay = request.view() == View.ECONOMIC ? request.day().plusDays(6) : request.day();
        if (request.view() == View.DIVIDENDS) {
            // An ex-day does not change within a day; one gone by is read once more after it has passed.
            boolean final_ = !LocalDate.ofInstant(last, MarketSession.NEW_YORK).isBefore(request.day());
            return (!request.day().isBefore(today) || !final_) && age.compareTo(Duration.ofHours(24)) >= 0;
        }
        boolean current = !request.day().isAfter(today) && !lastDay.isBefore(today.minusDays(1));
        if (current) return age.compareTo(Duration.ofHours(1)) >= 0;
        if (request.day().isAfter(today)) return age.compareTo(Duration.ofHours(12)) >= 0;
        // Gone by: results and published values settle within a few days.
        LocalDate settled = lastDay.plusDays(3);
        return LocalDate.ofInstant(last, MarketSession.NEW_YORK).isBefore(settled) && age.compareTo(Duration.ofHours(12)) >= 0;
    }

    private static EventCoverage covered(Request first, Instant now) {
        return switch (first.view()) {
            case ECONOMIC -> new EventCoverage(NAME, EnumSet.of(EventKind.ECONOMIC_RELEASE), first.day(), first.day().plusDays(6), now);
            case EARNINGS -> new EventCoverage(NAME, EnumSet.of(EventKind.EARNINGS_RELEASE), first.day(), throughWeekend(first.day()), now);
            case DIVIDENDS -> new EventCoverage(NAME, EnumSet.of(EventKind.EX_DIVIDEND), first.day(), throughWeekend(first.day()), now);
        };
    }

    /** Nothing is listed for a weekend, so a Friday read to its end answers for the two days after it as well. */
    private static LocalDate throughWeekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.FRIDAY ? day.plusDays(2) : day;
    }

    // --- One request -----------------------------------------------------------------------------

    private FinvizCalendarPage fetch(Request request, Instant now) {
        URI address = request.address();
        try {
            if (requested) pause.await(PAUSE);
            requested = true;
            FinvizHttp.Response response = transport.get(address);
            if (response.status() == 403 || response.status() == 429) {
                refusedUntil = now.plus(BACK_OFF);
                throw new IllegalStateException("Finviz lehnt den Abruf ab (HTTP " + response.status() + ").");
            }
            if (response.status() != 200) {
                throw new IllegalStateException("Finviz antwortet mit HTTP " + response.status() + ".");
            }
            return FinvizCalendarPage.read(response.body(), request.view(), new EventSource(NAME, address.toString(), now));
        } catch (IOException unreachable) {
            throw new IllegalStateException(Unreached.describe("Finviz", unreachable));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        }
    }

    private void save() {
        if (stateFile == null) return;
        try {
            if (stateFile.getParent() != null) Files.createDirectories(stateFile.getParent());
            try (OutputStream out = Files.newOutputStream(stateFile)) {
                fetched.store(out, "When each Finviz calendar page was last read");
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
