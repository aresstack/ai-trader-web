package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.adapter.comdirect.CustomerWebSession;
import com.aresstack.aitrader.application.company.AnalystLists;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.HouseRecord;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Opens what stands behind single calls: the report with its reason, and once in a while the comparison of all houses.
 * Every page is one the user could open with the same login. They come one after the other in one browser, which stays
 * open for a moment because somebody who opens one report often opens the next.
 *
 * <p>The log hears of every page what it was made of and what was found, never a word of a report.
 */
final class InformerReports implements AutoCloseable {
    /** Between two pages nobody waits for. */
    static final Duration PAUSE = Duration.ofSeconds(5);
    private static final String CUSTOMER = "https://kunde.comdirect.de";
    private static final Duration KEPT = Duration.ofMinutes(2);
    private static final Duration FILL = Duration.ofSeconds(6);
    private static final int KNOWN = 2000;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    /** What the last page of a call said about the way to the comparison and about the house itself. */
    private record Way(String comparison, List<String> help, String explanation, HouseRecord seen) { }

    /** What came of one question to the browser; its lines go to the log whatever happens to it. */
    private record Read<T>(T found, List<String> lines) { }

    private final Function<CustomerWebSession, BrowserBridge> browsers;
    /** For every call the address as the current login may open it; what is stored carries nothing of a login. */
    private final Map<String, String> addresses = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > KNOWN;
        }
    };
    private CustomerWebSession session;
    private KeptBrowser browser;
    private Way way;

    /** @param browsers supplies a browser with the cookies of the given login */
    InformerReports(Function<CustomerWebSession, BrowserBridge> browsers) {
        this.browsers = browsers;
    }

    /** One name for a call within its share. */
    static String call(AnalystRating rating) {
        return rating.date() + "|" + rating.time() + "|" + rating.note();
    }

    synchronized void remember(String isin, Map<String, String> found) {
        found.forEach((call, address) -> addresses.put(isin + "|" + call, address));
    }

    private synchronized String address(String isin, AnalystRating rating) {
        return addresses.getOrDefault(isin + "|" + call(rating), rating.link());
    }

    /** The browser of this login; one with the cookies of an earlier login is of no use any more. */
    private synchronized KeptBrowser browser(CustomerWebSession wanted) {
        if (browser == null || !wanted.equals(session)) {
            if (browser != null) browser.close();
            session = wanted;
            way = null;
            browser = new KeptBrowser(() -> browsers.apply(wanted), KEPT);
        }
        return browser;
    }

    @Override public synchronized void close() {
        if (browser != null) browser.close();
        browser = null;
        session = null;
    }

    // ── One report ─────────────────────────────────────────────

    AnalystReport read(String isin, AnalystRating rating, CustomerWebSession login, Consumer<String> log) {
        if (address(isin, rating).isEmpty()) throw new NotCovered("Zu dieser Bewertung gibt es keinen Bericht.");
        ReportPage page = shown(isin, rating, login, log);
        if (page.closed()) throw refused();
        synchronized (this) {
            way = new Way(page.comparison(), page.help(), page.explanation(), page.house());
        }
        if (!page.useful()) {
            log.accept(InformerAnalysis.describe(page.page(), "Bericht nicht erkannt"));
            throw new IllegalStateException("comdirect zeigt zu dieser Bewertung nichts, was das Programm erkennt. Was auf der Seite stand, steht im Protokoll.");
        }
        return page.report(Instant.now());
    }

    private ReportPage shown(String isin, AnalystRating rating, CustomerWebSession login, Consumer<String> log) {
        String address = address(isin, rating);
        Read<ReportPage> read = browser(login).ask(browser -> {
            List<String> lines = new ArrayList<>();
            ReportPage page = new ReportPage(open(browser, address), rating, Instant.now());
            lines.add("Bericht " + (page.closed() ? page.page().place() + ": Anmeldung nicht angenommen" : page.describe()));
            if (page.told() || page.closed()) return new Read<>(page, lines);
            // An address may end with the login it came from, and calls may share one: the list leads to the right one.
            InformerPage list = open(browser, InformerSecurityInfo.BASE + InformerAnalysis.KNOWN + "?ISIN=" + isin);
            String again = InformerAnalysis.report(list, rating.note(), row -> of(row, rating));
            if (again.isEmpty() || again.equals(address)) {
                lines.add("Die Liste führt zu keiner anderen Seite dieser Bewertung.");
                return new Read<>(page, lines);
            }
            ReportPage second = new ReportPage(open(browser, again), rating, Instant.now());
            lines.add("Bericht über die Liste " + second.describe());
            if (!second.told()) return new Read<>(page.useful() ? page : second, lines);
            remember(isin, Map.of(call(rating), again));
            return new Read<>(second, lines);
        });
        read.lines().forEach(log);
        return read.found();
    }

    /** True when a row of the list is of the day and the minute of the call. */
    private static boolean of(String row, AnalystRating rating) {
        LocalDate day = AnalystLists.day(row);
        return Objects.equals(day, rating.date()) && (rating.time() == null || row.contains(CLOCK.format(rating.time())));
    }

    // ── All houses ─────────────────────────────────────────────

    HouseComparison compare(String isin, AnalystRating rating, CustomerWebSession login, Consumer<String> log) {
        KeptBrowser open = browser(login);
        Way known;
        synchronized (this) {
            known = way;
        }
        if (known == null) {
            ReportPage page = shown(isin, rating, login, log);
            if (page.closed()) throw refused();
            known = new Way(page.comparison(), page.help(), page.explanation(), page.house());
            synchronized (this) {
                way = known;
            }
        }
        if (known.comparison().isEmpty() && known.help().isEmpty() && known.explanation().isEmpty()) {
            throw new NotCovered("comdirect vergleicht die Analystenhäuser auf dieser Seite nicht.");
        }
        Way from = known;
        Read<HouseComparison> read = open.ask(browser -> compare(browser, from));
        read.lines().forEach(log);
        if (read.found() == null) throw refused();
        return read.found();
    }

    private static Read<HouseComparison> compare(BrowserBridge browser, Way way) {
        List<String> lines = new ArrayList<>();
        List<HouseRecord> houses = List.of();
        String explanation = way.explanation();
        if (!way.comparison().isEmpty()) {
            InformerPage page = open(browser, way.comparison());
            if (page.login()) {
                lines.add("Vergleich der Häuser " + page.place() + ": Anmeldung nicht angenommen");
                return new Read<>(null, lines);
            }
            houses = HousesPage.houses(page, Instant.now());
            boolean agrees = HousesPage.agrees(houses, way.seen());
            String outcome = houses.isEmpty() ? "keine Liste von Häusern erkannt" : houses.size() + " Häuser mit Trefferquote"
                    + (agrees ? "" : ", aber andere Werte als auf der Seite der Bewertung, deshalb nicht verwendet");
            if (!agrees) houses = List.of();
            if (explanation.isEmpty()) explanation = Explanation.of(page, "");
            lines.add("Vergleich der Häuser " + InformerAnalysis.describe(page, outcome + ", Erklärung der Quote " + (explanation.isEmpty() ? "nicht gefunden" : "gefunden")));
        }
        for (String address : way.help()) {
            if (!explanation.isEmpty()) break;
            InformerPage page = open(browser, address);
            explanation = page.login() ? "" : Explanation.of(page, "");
            lines.add("Hilfe " + page.place() + ": Erklärung der Quote " + (explanation.isEmpty() ? "nicht gefunden" : "gefunden"));
        }
        // The provider's own definition, no report: worth checking with one's own eyes before anybody relies on it.
        if (!explanation.isEmpty()) lines.add("comdirect erklärt die Trefferquote so: „" + (explanation.length() > 300 ? explanation.substring(0, 300) + " …" : explanation) + "“");
        return new Read<>(new HouseComparison(houses, explanation), lines);
    }

    // ── Pages ──────────────────────────────────────────────────

    private static InformerPage open(BrowserBridge browser, String address) {
        InformerPage page = load(browser, address);
        if ((page.login() || page.customersOnly()) && address.startsWith(InformerSecurityInfo.BASE + "/")) {
            // The public host may not know the session although the customers' host does.
            InformerPage own = load(browser, CUSTOMER + address.substring(InformerSecurityInfo.BASE.length()));
            if (!own.login()) return own;
        }
        return page;
    }

    private static InformerPage load(BrowserBridge browser, String address) {
        browser.navigate(address);
        browser.settle(FILL);
        return InformerPage.of(browser.currentUrl(), browser.content(), browser.frames());
    }

    private static SourceTrouble refused() {
        return SourceTrouble.refused(SourceNeed.Kind.LOGIN, "comdirect hat die Anmeldung für diese Seite nicht angenommen. Melde dich bei comdirect neu an.");
    }
}
