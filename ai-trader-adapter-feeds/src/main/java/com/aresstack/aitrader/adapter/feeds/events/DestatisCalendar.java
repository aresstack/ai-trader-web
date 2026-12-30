package com.aresstack.aitrader.adapter.feeds.events;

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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Release dates of German official statistics from the "Veröffentlichungskalender" of the
 * Statistisches Bundesamt (Destatis): inflation, gross domestic product, orders, production,
 * foreign trade, labour market and the like.
 *
 * <p>Destatis allows reproducing and distributing its website content with the source named, and
 * its robots.txt opens the calendar's search form while asking for 30 seconds between requests.
 * The calendar is a list of ten dates per page, nearest first. So one page is read per call and
 * never sooner than {@link #CRAWL_DELAY} after the one before; the feed says that more follows and
 * the calendar asks again. A page is read again after {@link #REREAD} at the earliest.
 *
 * <p>The list names a day, not a time; Destatis publishes at 8:00 as a rule, but that is not
 * stated per date and is therefore not filled in.
 */
public final class DestatisCalendar implements EventCalendarSource {
    public static final String NAME = "Destatis";
    static final String ADDRESS = "https://www.destatis.de/SiteGlobals/Forms/Suche/Termine/DE/Terminsuche_Formular.html";
    static final Duration CRAWL_DELAY = Duration.ofSeconds(30);
    static final Duration REREAD = Duration.ofHours(12);
    static final Duration BACK_OFF = Duration.ofMinutes(30);
    /** Days ahead of today that are read without being asked for. */
    static final int DAYS_AHEAD = 35;
    static final int MAX_PAGES = 8;

    /** One GET request. */
    public interface Transport {
        Response get(URI address) throws IOException, InterruptedException;
    }

    public record Response(int status, String body) {
    }

    private final Transport transport;
    private final Clock clock;
    private final Path stateFile;
    private final Properties state = new Properties();
    private Instant lastRequest;
    private Instant refusedUntil;

    /** Reads the public calendar over the network. */
    public DestatisCalendar(Clock clock, Path stateFile) {
        this(DestatisCalendar::get, clock, stateFile);
    }

    public DestatisCalendar(Transport transport, Clock clock, Path stateFile) {
        this.transport = java.util.Objects.requireNonNull(transport, "transport");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.stateFile = stateFile;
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
        if (!query.kinds().contains(EventKind.ECONOMIC_RELEASE)) return new EventFeed(List.of(), List.of(), List.of(), true, false);
        Instant now = clock.instant();
        if (refusedUntil != null && now.isBefore(refusedUntil)) {
            throw new IllegalStateException("Destatis hat den Abruf abgelehnt; der nächste Versuch folgt frühestens in "
                    + Math.max(1, Duration.between(now, refusedUntil).toMinutes()) + " Minuten.");
        }
        LocalDate today = LocalDate.ofInstant(now, MarketSession.BERLIN);
        LocalDate horizon = today.plusDays(DAYS_AHEAD);
        if (query.to().isBefore(horizon)) horizon = query.to();
        int page = nextDue(now, horizon);
        if (page == 0) return new EventFeed(List.of(), List.of(), List.of(), true, false);
        if (lastRequest != null && Duration.between(lastRequest, now).compareTo(CRAWL_DELAY) < 0) {
            // Too soon after the last page: nothing is asked, the calendar comes back for the rest.
            return new EventFeed(List.of(), List.of(), List.of(), true, true);
        }
        URI address = URI.create(ADDRESS + (page > 1 ? "?gtp=245710_list%253D" + page : ""));
        lastRequest = now;
        Response response;
        try {
            response = transport.get(address);
        } catch (IOException unreachable) {
            throw new IllegalStateException(Unreached.describe("Destatis", unreachable));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        }
        if (response.status() == 403 || response.status() == 429) {
            refusedUntil = now.plus(BACK_OFF);
            throw new IllegalStateException("Destatis lehnt den Abruf ab (HTTP " + response.status() + ").");
        }
        if (response.status() != 200) throw new IllegalStateException("Destatis antwortet mit HTTP " + response.status() + ".");
        Page read = read(response.body(), new EventSource(NAME, address.toString(), now));
        if (read.events().isEmpty() && read.unread() == 0 && page == 1) {
            throw new IllegalStateException("Der Veröffentlichungskalender von Destatis war nicht lesbar.");
        }
        state.setProperty("page|" + page, Long.toString(now.toEpochMilli()));
        // The last day of a page tells whether the next page is still within reach.
        LocalDate last = read.events().stream().map(event -> event.timing().date()).max(LocalDate::compareTo).orElse(null);
        if (last == null) state.remove("last|" + page);
        else state.setProperty("last|" + page, last.toString());
        save();
        List<String> warnings = new ArrayList<>();
        if (read.unread() > 0) warnings.add(read.unread() + (read.unread() == 1 ? " Termin war" : " Termine waren") + " nicht lesbar und fehlen.");
        return new EventFeed(read.events(), List.of(), warnings, true, nextDue(now, horizon) != 0);
    }

    /** The first page that should be read now; 0 when everything up to the horizon is fresh. */
    private int nextDue(Instant now, LocalDate horizon) {
        for (int page = 1; page <= MAX_PAGES; page++) {
            String stamp = state.getProperty("page|" + page);
            boolean fresh = false;
            if (stamp != null) {
                try {
                    fresh = Duration.between(Instant.ofEpochMilli(Long.parseLong(stamp)), now).compareTo(REREAD) < 0;
                } catch (NumberFormatException unreadable) {
                    fresh = false;
                }
            }
            if (!fresh) return page;
            String last = state.getProperty("last|" + page);
            // An empty page is the end of the list; a page that reaches past the horizon is far enough.
            if (last == null) return 0;
            try {
                if (LocalDate.parse(last).isAfter(horizon)) return 0;
            } catch (DateTimeParseException unreadable) {
                return page;
            }
        }
        return 0;
    }

    // --- The page --------------------------------------------------------------------------------

    record Page(List<MarketEvent> events, int unread) {
    }

    private static final Pattern RESULT = Pattern.compile("<div\\s+class=\"c-result [^\"]*\">(.*?)</ul>", Pattern.DOTALL);
    private static final Pattern HEADING = Pattern.compile("<h3 class=\"c-result__heading\">(.*?)</h3>", Pattern.DOTALL);
    private static final Pattern NOTE = Pattern.compile("</h3>\\s*<p>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern PERIOD = Pattern.compile("<strong>Berichts?zeitraum</strong>:\\s*(.*?)</li>", Pattern.DOTALL);
    private static final Pattern RELEASE = Pattern.compile("<strong>Veröffentlichungstermin</strong>:\\s*(\\d{2}\\.\\d{2}\\.\\d{4})\\s*(\\([^)<]*\\))?");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** Reads the dates of one result page; the markup is the one of the federal "Government Site Builder". */
    static Page read(String html, EventSource source) {
        List<MarketEvent> events = new ArrayList<>();
        int unread = 0;
        Matcher result = RESULT.matcher(html == null ? "" : html);
        while (result.find()) {
            String block = result.group(1);
            Matcher heading = HEADING.matcher(block);
            Matcher release = RELEASE.matcher(block);
            if (!heading.find() || !release.find()) {
                unread++;
                continue;
            }
            LocalDate day;
            try {
                day = LocalDate.parse(release.group(1), DAY);
            } catch (DateTimeParseException unreadable) {
                unread++;
                continue;
            }
            String title = text(heading.group(1));
            // "Schnellmeldung" and the like tell two dates of one statistic apart.
            Matcher note = NOTE.matcher(block);
            if (note.find() && !text(note.group(1)).isEmpty()) title = title + " (" + text(note.group(1)) + ")";
            Matcher period = PERIOD.matcher(block);
            String marker = release.group(2) == null ? "" : release.group(2).replaceAll("[()]", "").strip();
            EventTiming timing = EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN);
            // "Schlusstermin": published on this day at the latest.
            if (!marker.isEmpty()) timing = timing.withRawText(marker);
            events.add(new MarketEvent(EventKind.ECONOMIC_RELEASE, EventSubject.country("DE"), timing,
                    marker.isEmpty() ? EventStatus.CONFIRMED : EventStatus.ESTIMATED, source,
                    period.find() ? text(period.group(1)) : "", new EventDetails.Economic(title, null, null, null)));
        }
        return new Page(events, unread);
    }

    private static final java.util.Map<String, String> ENTITIES = java.util.Map.ofEntries(
            java.util.Map.entry("&amp;", "&"), java.util.Map.entry("&nbsp;", " "), java.util.Map.entry("&shy;", ""),
            java.util.Map.entry("&mdash;", "–"), java.util.Map.entry("&ndash;", "–"), java.util.Map.entry("&quot;", "\""),
            java.util.Map.entry("&auml;", "ä"), java.util.Map.entry("&ouml;", "ö"), java.util.Map.entry("&uuml;", "ü"),
            java.util.Map.entry("&Auml;", "Ä"), java.util.Map.entry("&Ouml;", "Ö"), java.util.Map.entry("&Uuml;", "Ü"),
            java.util.Map.entry("&szlig;", "ß"));

    /** Plain text of a piece of markup; footnote marks are dropped. */
    private static String text(String markup) {
        String plain = markup.replaceAll("(?s)<sup>.*?</sup>", "").replaceAll("<[^>]*>", " ");
        for (var entity : ENTITIES.entrySet()) plain = plain.replace(entity.getKey(), entity.getValue());
        return plain.replace("\u00AD", "").replaceAll("\\s+", " ").strip();
    }

    private static Response get(URI address) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(45)).header("User-Agent", "AiTrader")
                .header("Accept", "text/html").header("Accept-Language", "de").GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(), response.body());
    }

    private void save() {
        if (stateFile == null) return;
        try {
            if (stateFile.getParent() != null) Files.createDirectories(stateFile.getParent());
            try (OutputStream out = Files.newOutputStream(stateFile)) {
                state.store(out, "When each page of the Destatis release calendar was last read");
            }
        } catch (IOException ignored) {
            // Without the file the pages are read again after a restart; nothing else is lost.
        }
    }
}
