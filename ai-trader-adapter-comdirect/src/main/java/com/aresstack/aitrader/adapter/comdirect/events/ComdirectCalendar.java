package com.aresstack.aitrader.adapter.comdirect.events;

import com.aresstack.aitrader.adapter.comdirect.events.ComdirectCalendarPage.Row;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fills the event calendar from the public comdirect "Börsenkalender": report dates and general
 * meetings of German companies, and the economic figures of the large economies. No
 * login and no broker session; the pages are the ones every visitor of the Informer sees.
 *
 * <p>comdirect's terms of use allow retrieving and storing the pages for private, non-commercial
 * use as long as other visitors are not impaired, and its robots.txt leaves the calendar and the
 * overview page of a security open. So the pages are read sparingly:
 * <ul>
 *   <li>one request at a time with a pause in between, at most {@link #MAX_REQUESTS} per run;</li>
 *   <li>a list page is read again after {@link #REREAD} at the earliest;</li>
 *   <li>the calendar names a company by comdirect's own number only. Its ISIN is read once from
 *       the company's overview page and kept for good, so each company costs one request ever;</li>
 *   <li>a refusal by the site (403, 429) stops every request for {@link #BACK_OFF}.</li>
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
    /** Pages of one list; the busiest weeks of the reporting season stay well below this. */
    static final int MAX_PAGES = 10;
    static final Duration PAUSE = Duration.ofSeconds(2);
    static final Duration REREAD = Duration.ofHours(6);
    static final Duration BACK_OFF = Duration.ofMinutes(30);

    /** One GET request that follows redirects. */
    public interface Transport {
        Response get(URI address) throws IOException, InterruptedException;
    }

    /** @param address the address the answer finally came from, after redirects */
    public record Response(int status, String body, URI address) {
    }

    /** Waits between two requests; replaced in tests. */
    public interface Pause {
        void await(Duration time) throws InterruptedException;
    }

    private enum Listing {
        /** Every kind of company date for companies based in Germany. */
        COMPANIES("deutschland.html"),
        /** Economic figures; the list covers all countries, {@link #COUNTRIES} are taken. */
        ECONOMY("konjunkturtermine.html");

        final String path;

        Listing(String path) {
            this.path = path;
        }
    }

    private final Transport transport;
    private final Clock clock;
    private final Path stateFile;
    private final Pause pause;
    private final boolean includeUs;
    private final Properties state = new Properties();
    private Instant refusedUntil;
    private boolean requested;
    private int requests;

    /**
     * Reads the public pages over the network.
     *
     * @param includeUs whether US economic figures are taken as well; false when another source
     *                  already delivers them with times and expectations
     */
    public ComdirectCalendar(Clock clock, Path stateFile, boolean includeUs) {
        this(ComdirectCalendar::get, clock, stateFile, time -> Thread.sleep(time.toMillis()), includeUs);
    }

    public ComdirectCalendar(Transport transport, Clock clock, Path stateFile, Pause pause, boolean includeUs) {
        this.transport = java.util.Objects.requireNonNull(transport, "transport");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.stateFile = stateFile;
        this.pause = pause == null ? time -> { } : pause;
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

    @Override public synchronized EventFeed load(EventQuery query) {
        Instant now = clock.instant();
        if (refusedUntil != null && now.isBefore(refusedUntil)) {
            throw new IllegalStateException("comdirect hat den Abruf abgelehnt; der nächste Versuch folgt frühestens in "
                    + Math.max(1, Duration.between(now, refusedUntil).toMinutes()) + " Minuten.");
        }
        List<MarketEvent> events = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        boolean open = false;
        int unread = 0;
        int unnamed = 0;
        String failure = null;
        requested = false;
        requests = 0;
        try {
            for (Listing listing : Listing.values()) {
                if (!wanted(listing, query)) continue;
                int pages = known(listing);
                for (int offset = 0; offset < pages && offset < MAX_PAGES; offset++) {
                    String key = "page|" + listing.path + "|" + offset;
                    if (!due(key, now)) continue;
                    if (requests >= MAX_REQUESTS) {
                        open = true;
                        break;
                    }
                    URI address = URI.create(BASE + listing.path + (offset > 0 ? "?OFFSET=" + offset : ""));
                    ComdirectCalendarPage page = ComdirectCalendarPage.read(fetch(address, now).body(), offset);
                    unread += page.skipped();
                    if (page.nextPage() && offset + 1 == pages && pages < MAX_PAGES) pages++;
                    if (!page.nextPage()) pages = offset + 1;
                    state.setProperty("pages|" + listing.path, Integer.toString(pages));
                    EventSource source = new EventSource(NAME, address.toString(), now);
                    boolean whole = true;
                    for (Row row : page.rows()) {
                        if (row.companyId().isEmpty()) {
                            economic(row, source).ifPresent(events::add);
                            continue;
                        }
                        if (kindOf(row) == null) continue;
                        String isin = state.getProperty("company|" + row.companyId());
                        if (isin == null) {
                            if (requests >= MAX_REQUESTS) {
                                whole = false;
                                open = true;
                                continue;
                            }
                            isin = lookUp(row.companyId(), now);
                            state.setProperty("company|" + row.companyId(), isin);
                        }
                        if (isin.equals("-")) {
                            unnamed++;
                            continue;
                        }
                        company(row, isin, source).ifPresent(events::add);
                    }
                    // A page with companies still to be looked up stays due, so its remaining rows follow with the next run.
                    if (whole) state.setProperty(key, Long.toString(now.toEpochMilli()));
                }
            }
        } catch (RuntimeException problem) {
            failure = problem.getMessage() == null ? problem.getClass().getSimpleName() : problem.getMessage();
        }
        save();
        if (failure != null && events.isEmpty()) throw new IllegalStateException(failure);
        if (unread > 0) warnings.add(unread + (unread == 1 ? " Zeile war" : " Zeilen waren") + " nicht lesbar und fehlen.");
        if (unnamed > 0) {
            warnings.add(unnamed + (unnamed == 1 ? " Termin fehlt, weil comdirect zum Unternehmen keine ISIN zeigt."
                    : " Termine fehlen, weil comdirect zu den Unternehmen keine ISIN zeigt."));
        }
        if (open) warnings.add("Weitere Unternehmen folgen mit dem nächsten Abruf.");
        return new EventFeed(events, List.of(), warnings, failure == null, open, failure);
    }

    private static boolean wanted(Listing listing, EventQuery query) {
        return switch (listing) {
            case COMPANIES -> query.kinds().contains(EventKind.EARNINGS_RELEASE) || query.kinds().contains(EventKind.GENERAL_MEETING);
            case ECONOMY -> query.kinds().contains(EventKind.ECONOMIC_RELEASE);
        };
    }

    private int known(Listing listing) {
        try {
            return Math.max(1, Math.min(MAX_PAGES, Integer.parseInt(state.getProperty("pages|" + listing.path, "1"))));
        } catch (NumberFormatException unreadable) {
            return 1;
        }
    }

    private boolean due(String key, Instant now) {
        String stamp = state.getProperty(key);
        if (stamp == null) return true;
        try {
            return Duration.between(Instant.ofEpochMilli(Long.parseLong(stamp)), now).compareTo(REREAD) >= 0;
        } catch (NumberFormatException unreadable) {
            return true;
        }
    }

    // --- Rows ------------------------------------------------------------------------------------

    private static final Pattern STATUS = Pattern.compile("\\s*\\((bestätigt|unbestätigt)\\)\\s*$");
    private static final Pattern PERIOD = Pattern.compile("\\s+((?:(?:Januar|Februar|März|April|Mai|Juni|Juli|August|September|Oktober|November|Dezember)"
            + "|Q[1-4]|[1-4]\\. Quartal|[12]\\. Halbjahr|Jahr)\\s+\\d{4}|\\d{4})$");
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}\\d");

    /** What follows the name: the event in the provider's words without its status. */
    private record Wording(String name, String what, EventStatus status) {
        static Wording of(String text) {
            Matcher marker = STATUS.matcher(text);
            EventStatus status = EventStatus.UNKNOWN;
            String rest = text;
            if (marker.find()) {
                status = marker.group(1).equals("bestätigt") ? EventStatus.CONFIRMED : EventStatus.ESTIMATED;
                rest = text.substring(0, marker.start());
            }
            int colon = rest.indexOf(": ");
            return colon < 0 ? new Wording("", rest.strip(), status)
                    : new Wording(rest.substring(0, colon).strip(), rest.substring(colon + 2).strip(), status);
        }
    }

    /** The kind of a company row; null for rows that are not taken (dividends, conferences, board meetings). */
    static EventKind kindOf(Row row) {
        String what = Wording.of(row.text()).what();
        if (what.startsWith("Bericht")) return EventKind.EARNINGS_RELEASE;
        if (what.toLowerCase(Locale.ROOT).contains("hauptversammlung")) return EventKind.GENERAL_MEETING;
        return null;
    }

    static Optional<MarketEvent> company(Row row, String isin, EventSource source) {
        EventKind kind = kindOf(row);
        if (kind == null) return Optional.empty();
        Wording wording = Wording.of(row.text());
        EventSubject subject = EventSubject.company("", isin, wording.name().isEmpty() ? row.company() : wording.name());
        EventTiming timing = EventTiming.on(row.day(), MarketPhase.UNKNOWN, MarketSession.BERLIN);
        if (kind == EventKind.EARNINGS_RELEASE) {
            return Optional.of(new MarketEvent(kind, subject, timing, wording.status(), source,
                    wording.what().substring("Bericht".length()).strip(), EventDetails.NONE));
        }
        // An extraordinary meeting is said in the source's words; two of them are two events, so no period is set.
        if (!wording.what().equalsIgnoreCase("Hauptversammlung")) timing = timing.withRawText(wording.what());
        return Optional.of(MarketEvent.of(kind, subject, timing, wording.status(), source));
    }

    /**
     * Countries whose figures are taken, in the provider's spelling. The list covers every country
     * of the world; figures of small economies would bury the ones that move the markets traded here.
     */
    static final java.util.Set<String> COUNTRIES = java.util.Set.of("Deutschland", "Eurozone", "Euroraum", "Euroland", "Europäische Union", "EU",
            "Frankreich", "Italien", "Spanien", "Niederlande", "Österreich", "Schweiz", "Großbritannien", "Japan", "China");

    Optional<MarketEvent> economic(Row row, EventSource source) {
        Wording wording = Wording.of(row.text());
        if (wording.name().isEmpty() || wording.what().isEmpty()) return Optional.empty();
        String country = switch (wording.name()) {
            case "Deutschland" -> "DE";
            case "USA", "Vereinigte Staaten" -> "USA";
            default -> wording.name();
        };
        if (country.equals("USA") ? !includeUs : !COUNTRIES.contains(wording.name())) return Optional.empty();
        String title = wording.what();
        String period = "";
        Matcher tail = PERIOD.matcher(title);
        if (tail.find()) {
            period = tail.group(1);
            title = title.substring(0, tail.start()).strip();
        }
        return Optional.of(new MarketEvent(EventKind.ECONOMIC_RELEASE, EventSubject.country(country),
                EventTiming.on(row.day(), MarketPhase.UNKNOWN, MarketSession.BERLIN), wording.status(), source, period,
                new EventDetails.Economic(title, null, null, null)));
    }

    // --- Requests --------------------------------------------------------------------------------

    /** The ISIN of a company, read from the address its overview page is forwarded to; "-" when the page names none. */
    private String lookUp(String companyId, Instant now) {
        Response response = fetch(URI.create(COMPANY_PAGE + companyId), now);
        // The page of the company's share: …/inf/aktien/deutsche-bank-aktie-DE0005140008
        String path = response.address() == null ? "" : response.address().getPath();
        Matcher inAddress = ISIN.matcher(path == null ? "" : path.substring(path.lastIndexOf('/') + 1));
        String found = null;
        while (inAddress.find()) found = inAddress.group();
        if (found != null) return found;
        Matcher described = Pattern.compile("ISIN:\\s*(" + ISIN.pattern() + ")").matcher(response.body() == null ? "" : response.body());
        return described.find() ? described.group(1) : "-";
    }

    private Response fetch(URI address, Instant now) {
        try {
            if (requested) pause.await(PAUSE);
            requested = true;
            requests++;
            Response response = transport.get(address);
            if (response.status() == 403 || response.status() == 429) {
                refusedUntil = now.plus(BACK_OFF);
                throw new IllegalStateException("comdirect lehnt den Abruf ab (HTTP " + response.status() + ").");
            }
            if (response.status() != 200) {
                throw new IllegalStateException("comdirect antwortet mit HTTP " + response.status() + ".");
            }
            return response;
        } catch (IOException unreachable) {
            throw new IllegalStateException(Unreached.describe("comdirect", unreachable));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        }
    }

    private static Response get(URI address) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(45)).header("User-Agent", "AiTrader")
                .header("Accept", "text/html").header("Accept-Language", "de").GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(), response.body(), response.uri());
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
}
