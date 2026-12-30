package com.aresstack.aitrader.adapter.comdirect.events;

import com.aresstack.aitrader.adapter.comdirect.events.ComdirectCalendarPage.Row;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerPages;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.MarketEvent;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Fills the event calendar from the public comdirect "Börsenkalender": report dates and general
 * meetings of German companies, and the economic figures of the large economies. No
 * login and no broker session; the pages are the ones every visitor of the Informer sees.
 *
 * <p>comdirect's terms of use allow retrieving and storing the pages for private, non-commercial
 * use as long as other visitors are not impaired, and its robots.txt leaves the calendar and the
 * overview page of a security open. So the pages are read sparingly, one at a time and with a pause
 * ({@link InformerPages}), and:
 * <ul>
 *   <li>at most {@link #MAX_REQUESTS} pages per run;</li>
 *   <li>a list page is read again after hours, the later pages of a list after a day or more;</li>
 *   <li>the calendar names a company by comdirect's own number only. Its ISIN is read once from
 *       the company's overview page and kept for good, so each company costs one request ever.</li>
 * </ul>
 * A row is only passed on when the company's ISIN is known: without it two companies could not be
 * told apart. Dividend rows are left out because the provider does not say whether the day is the
 * ex day or the payment day.
 */
public final class ComdirectCalendar implements EventCalendarSource {
    public static final String NAME = "comdirect";
    static final String BASE = "https://www.comdirect.de/inf/boersentermine/";
    static final String COMPANY_PAGE = "https://www.comdirect.de/inf/aktien/detail/uebersicht.html?ID_COMPANY=";
    static final int MAX_REQUESTS = 14;
    /** A company whose page gave no proper answer is asked for again after this. */
    static final Duration SKIP = Duration.ofHours(24);
    /** So many company pages in a row without a proper answer, and the site has a problem of its own. */
    static final int FAILURES = 3;
    /** The first pages of a list hold the coming days. */
    private static final int NEAR_PAGES = 3;
    private static final int WORDINGS_LOGGED = 12;
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}\\d");
    private static final System.Logger LOG = System.getLogger(ComdirectCalendar.class.getName());

    private enum Listing {
        /** Every kind of company date for companies based in Germany. */
        COMPANIES("deutschland.html", 20, Duration.ofHours(6), Duration.ofHours(24)),
        /** Economic figures; the list covers all countries, the large ones are taken. */
        ECONOMY("konjunkturtermine.html", 12, Duration.ofHours(6), Duration.ofHours(24));

        final String path;
        /** More than the busiest weeks fill; keeps a page that always names a successor from being followed for ever. */
        final int maxPages;
        final Duration near;
        final Duration later;

        Listing(String path, int maxPages, Duration near, Duration later) {
            this.path = path;
            this.maxPages = maxPages;
            this.near = near;
            this.later = later;
        }

        Duration reread(int offset) {
            return offset < NEAR_PAGES ? near : later;
        }
    }

    private final InformerPages pages;
    private final Clock clock;
    private final Path stateFile;
    private final boolean includeUs;
    private final Properties state = new Properties();

    /**
     * @param includeUs whether US economic figures are taken as well; false when another source
     *                  already delivers them with times and expectations
     */
    public ComdirectCalendar(InformerPages pages, Clock clock, Path stateFile, boolean includeUs) {
        this.pages = Objects.requireNonNull(pages, "pages");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.stateFile = stateFile;
        this.includeUs = includeUs;
        if (stateFile != null && Files.isRegularFile(stateFile)) {
            try (InputStream in = Files.newInputStream(stateFile)) {
                state.load(in);
            } catch (IOException | IllegalArgumentException unreadable) {
                state.clear();
            }
        }
    }

    @Override public String name() {
        return NAME;
    }

    /** What one call has read so far. */
    private static final class Run {
        final Instant now;
        final List<MarketEvent> events = new ArrayList<>();
        final List<String> read = new ArrayList<>();
        /** Rows that were not taken, by the provider's words. */
        final Map<String, Integer> left = new LinkedHashMap<>();
        int requests;
        int unread;
        int unnamed;
        int failures;
        /** The requests of this run are used up with something still to read. */
        boolean open;

        Run(Instant now) {
            this.now = now;
        }

        boolean spent() {
            return requests >= MAX_REQUESTS;
        }
    }

    @Override public synchronized EventFeed load(EventQuery query) {
        Run run = new Run(clock.instant());
        String failure = null;
        try {
            for (Listing listing : Listing.values()) if (wanted(listing, query)) list(listing, run);
        } catch (RuntimeException problem) {
            failure = problem.getMessage() == null ? problem.getClass().getSimpleName() : problem.getMessage();
        }
        save();
        log(run, failure);
        if (failure != null && run.events.isEmpty()) throw new IllegalStateException(failure);
        List<String> warnings = new ArrayList<>();
        if (run.unread > 0) warnings.add(run.unread + (run.unread == 1 ? " Zeile war" : " Zeilen waren") + " nicht lesbar und fehlen.");
        if (run.unnamed > 0) {
            warnings.add(run.unnamed + (run.unnamed == 1 ? " Termin fehlt, weil comdirect zum Unternehmen keine ISIN zeigt."
                    : " Termine fehlen, weil comdirect zu den Unternehmen keine ISIN zeigt."));
        }
        if (run.open) warnings.add("Weitere Unternehmen folgen mit dem nächsten Abruf.");
        return new EventFeed(run.events, List.of(), warnings, failure == null, run.open, failure);
    }

    private static boolean wanted(Listing listing, EventQuery query) {
        return switch (listing) {
            case COMPANIES -> query.kinds().contains(EventKind.EARNINGS_RELEASE) || query.kinds().contains(EventKind.GENERAL_MEETING);
            case ECONOMY -> query.kinds().contains(EventKind.ECONOMIC_RELEASE);
        };
    }

    /** Reads the pages of a list that are due, as far as the requests of this run reach. */
    private void list(Listing listing, Run run) {
        int known = number("pages|" + listing.path, 1, listing.maxPages);
        for (int offset = 0; offset < known; offset++) {
            String key = "page|" + listing.path + "|" + offset;
            if (!due(key, listing.reread(offset), run.now)) continue;
            if (run.spent()) {
                run.open = true;
                return;
            }
            URI address = URI.create(BASE + listing.path + (offset > 0 ? "?OFFSET=" + offset : ""));
            ComdirectCalendarPage page = calendarPage(address, offset, run);
            if (!page.nextPage()) known = offset + 1;
            else if (offset + 1 == known && known < listing.maxPages) known++;
            state.setProperty("pages|" + listing.path, Integer.toString(known));
            run.read.add(listing.path + " " + (offset + 1) + "/" + known);
            // A page with companies still to be looked up stays due, so its remaining rows follow with the next run.
            if (rows(page.rows(), address, run)) state.setProperty(key, Long.toString(run.now.toEpochMilli()));
        }
    }

    /** A page of the calendar; anything else is a failure, because an empty calendar would look as if nothing was due. */
    private ComdirectCalendarPage calendarPage(URI address, int offset, Run run) {
        run.requests++;
        InformerPages.Page answer = pages.read(address);
        if (!answer.found()) throw new IllegalStateException("comdirect antwortet mit HTTP " + answer.status() + ".");
        ComdirectCalendarPage page = ComdirectCalendarPage.read(answer.body(), offset);
        if (page.content() == ComdirectCalendarPage.Content.OTHER) {
            LOG.log(System.Logger.Level.WARNING, "comdirect-Kalender: {0} zeigt keine Termine, sondern „{1}“ ({2} Zeichen, Adresse {3}).",
                    address, page.title(), answer.body().length(), answer.address());
            throw new IllegalStateException("comdirect zeigt an der Stelle des Börsenkalenders eine andere Seite"
                    + (page.title().isEmpty() ? "." : ": „" + page.title() + "“."));
        }
        run.unread += page.skipped();
        return page;
    }

    /** True when every row was dealt with; false when companies still have to be looked up. */
    private boolean rows(List<Row> rows, URI address, Run run) {
        EventSource source = new EventSource(NAME, address.toString(), run.now);
        boolean whole = true;
        for (Row row : rows) {
            if (row.companyId().isEmpty()) {
                ComdirectDates.economic(row, source, includeUs).ifPresent(run.events::add);
                continue;
            }
            if (ComdirectDates.kindOf(row) == null) {
                run.left.merge(ComdirectDates.what(row), 1, Integer::sum);
                continue;
            }
            String isin = isin(row.companyId(), run);
            if (isin == null) whole = false;
            else if (isin.equals("-")) run.unnamed++;
            else ComdirectDates.company(row, isin, source).ifPresent(run.events::add);
        }
        return whole;
    }

    // --- Companies -------------------------------------------------------------------------------

    /** The ISIN of a company; "-" when the site names none or did not answer properly lately, null when this run may not ask any more. */
    private String isin(String companyId, Run run) {
        String known = state.getProperty("company|" + companyId);
        if (known != null) return known;
        if (!due("skip|" + companyId, SKIP, run.now)) return "-";
        if (run.spent()) {
            run.open = true;
            return null;
        }
        run.requests++;
        InformerPages.Page page = pages.read(URI.create(COMPANY_PAGE + companyId));
        if (!page.found()) {
            // One company without a page must not keep all others from being read.
            state.setProperty("skip|" + companyId, Long.toString(run.now.toEpochMilli()));
            LOG.log(System.Logger.Level.INFO, "comdirect-Kalender: Unternehmen {0} antwortet mit HTTP {1}.", companyId, Integer.toString(page.status()));
            if (++run.failures >= FAILURES) throw new IllegalStateException("comdirect antwortet mit HTTP " + page.status() + ".");
            return "-";
        }
        run.failures = 0;
        state.remove("skip|" + companyId);
        String isin = isinOn(page);
        state.setProperty("company|" + companyId, isin);
        return isin;
    }

    /** Read from the address the overview page is forwarded to; "-" when the page names none. */
    private static String isinOn(InformerPages.Page page) {
        // The page of the company's share: …/inf/aktien/deutsche-bank-aktie-DE0005140008
        String path = page.address() == null ? "" : page.address().getPath();
        Matcher inAddress = ISIN.matcher(path == null ? "" : path.substring(path.lastIndexOf('/') + 1));
        String found = null;
        while (inAddress.find()) found = inAddress.group();
        if (found != null) return found;
        Matcher described = Pattern.compile("ISIN:\\s*(" + ISIN.pattern() + ")").matcher(page.body());
        return described.find() ? described.group(1) : "-";
    }

    // --- What is kept between two runs -----------------------------------------------------------

    private int number(String key, int least, int most) {
        try {
            return Math.max(least, Math.min(most, Integer.parseInt(state.getProperty(key, Integer.toString(least)))));
        } catch (NumberFormatException unreadable) {
            return least;
        }
    }

    /** Whether so much time has passed since the moment kept under this key. */
    private boolean due(String key, Duration after, Instant now) {
        String stamp = state.getProperty(key);
        if (stamp == null) return true;
        try {
            return Duration.between(Instant.ofEpochMilli(Long.parseLong(stamp)), now).compareTo(after) >= 0;
        } catch (NumberFormatException unreadable) {
            return true;
        }
    }

    private void save() {
        if (stateFile == null) return;
        try {
            if (stateFile.getParent() != null) Files.createDirectories(stateFile.getParent());
            try (OutputStream out = Files.newOutputStream(stateFile)) {
                state.store(out, "comdirect calendar: when each page was last read, and the ISIN of each company number");
            }
        } catch (IOException ignored) {
            // Without the file the pages are read again after a restart; nothing else is lost.
        }
    }

    /** One line per run that asked for something: what came, and which words of the provider nobody understood. */
    private static void log(Run run, String failure) {
        if (run.requests == 0 && failure == null) return;
        StringBuilder text = new StringBuilder("comdirect-Kalender: ").append(run.requests).append(run.requests == 1 ? " Abruf" : " Abrufe");
        if (!run.read.isEmpty()) text.append(" (").append(String.join(", ", run.read)).append(')');
        Map<EventKind, Long> kinds = run.events.stream().collect(Collectors.groupingBy(MarketEvent::kind, () -> new java.util.EnumMap<>(EventKind.class), Collectors.counting()));
        text.append(", übernommen: ").append(kinds.isEmpty() ? "nichts" : counted(kinds.entrySet().stream()
                .collect(Collectors.toMap(entry -> entry.getKey().label(), entry -> entry.getValue().intValue(), Integer::sum, LinkedHashMap::new))));
        if (!run.left.isEmpty()) text.append(", nicht übernommen: ").append(counted(run.left));
        if (run.unnamed > 0) text.append(", ohne ISIN: ").append(run.unnamed);
        if (run.unread > 0) text.append(", unlesbar: ").append(run.unread);
        if (run.open) text.append(", weitere Seiten folgen");
        if (failure != null) text.append(". Abbruch: ").append(failure);
        LOG.log(failure == null ? System.Logger.Level.INFO : System.Logger.Level.WARNING, text.toString());
    }

    private static String counted(Map<String, Integer> words) {
        String text = words.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(WORDINGS_LOGGED)
                .map(entry -> entry.getValue() + " × " + entry.getKey()).collect(Collectors.joining(", "));
        return words.size() > WORDINGS_LOGGED ? text + " …" : text;
    }
}
