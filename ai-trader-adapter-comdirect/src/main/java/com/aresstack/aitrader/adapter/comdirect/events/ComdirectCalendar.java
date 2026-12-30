package com.aresstack.aitrader.adapter.comdirect.events;

import com.aresstack.aitrader.adapter.comdirect.events.ComdirectCalendarPage.Row;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerForm;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerPages;
import com.aresstack.aitrader.application.events.CompanyNames;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventCountries;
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
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Fills the event calendar from the public comdirect "Börsenkalender": what companies based in Germany announce, the
 * dates of own values and of the members of leading indexes wherever they are at home, American splits and listings,
 * economic figures of the large economies and the days on which large exchanges stay closed. No login and no broker
 * session; the pages are the ones every visitor of the Informer sees.
 *
 * <p>comdirect's terms of use allow retrieving and storing the pages for private, non-commercial
 * use as long as other visitors are not impaired, and its robots.txt leaves the calendar and the
 * overview page of a security open. So the pages are read sparingly, one at a time and with a pause
 * ({@link InformerPages}), and:
 * <ul>
 *   <li>at most {@link #MAX_REQUESTS} pages per run;</li>
 *   <li>a list page is read again after hours, the later pages of a list after a day or more;</li>
 *   <li>the calendar names a company by comdirect's own number only. Its ISIN is read once from
 *       the company's overview page and kept for good, so each company costs one request ever;</li>
 *   <li>a single company outside Germany is asked for with the filter of the calendar page, once in a few days. When
 *       the filter cannot be read any more, the lists of the neighbouring countries take its place.</li>
 * </ul>
 * A row is only passed on when the company's ISIN is known: without it two companies could not be
 * told apart. A dividend is taken only where its row says whether the day is the ex day or the payment day.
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
    /** The dates of one company are asked for this often. */
    static final Duration ASK_AGAIN = Duration.ofDays(3);
    /** A year of one company fills one page, rarely two. */
    private static final int COMPANY_PAGES = 3;
    /** So many companies in a row for which the site shows other companies' dates, and it does not look at the question. */
    static final int STRAYS = 3;
    /** The page with the filter for a company, a country and the kinds of dates. */
    static final String FILTER_PAGE = "boersenkalender.html";
    private static final Duration DAYS = Duration.ofDays(3);
    /** The first pages of a list hold the coming days. */
    private static final int NEAR_PAGES = 3;
    private static final int WORDINGS_LOGGED = 12;
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}\\d");
    private static final System.Logger LOG = System.getLogger(ComdirectCalendar.class.getName());

    private static final Set<EventKind> COMPANY = EnumSet.of(EventKind.EARNINGS_RELEASE, EventKind.GENERAL_MEETING, EventKind.EX_DIVIDEND,
            EventKind.DIVIDEND_PAYMENT, EventKind.STOCK_SPLIT, EventKind.CAPITAL_MEASURE, EventKind.LISTING);

    /**
     * A company whose dates are wanted wherever it is at home.
     *
     * @param wkn    empty when unknown; the company is looked for by its name then
     * @param symbol its ticker at the American exchanges, by which other sources know it; empty when it has none or nobody knows it
     * @param own    held or watched by the user, and not only a member of a leading index
     */
    public record Company(String isin, String wkn, String symbol, String name, boolean own) {
        public Company(String isin, String wkn, String name, boolean own) {
            this(isin, wkn, "", name, own);
        }

        public Company {
            isin = isin == null ? "" : isin.strip().toUpperCase(Locale.ROOT);
            wkn = wkn == null ? "" : wkn.strip();
            symbol = symbol == null ? "" : symbol.strip().toUpperCase(Locale.ROOT);
            name = name == null ? "" : name.strip();
            // The number of a German share is a part of its ISIN.
            if (wkn.isEmpty() && isin.startsWith("DE000") && isin.length() == 12) wkn = isin.substring(5, 11);
        }

        String words() {
            return wkn.isEmpty() ? CompanyNames.shortName(name) : wkn;
        }

        /** The same name but for its legal form and accents: "L'Oréal S.A." and "L'Oreal". */
        private boolean named(String other) {
            return !letters(name).isEmpty() && letters(name).equals(letters(other));
        }

        /** One name is a part of the other: often the same company, but only its ISIN says so. */
        private boolean resembles(String other) {
            String mine = letters(name), theirs = letters(other);
            return named(other) || Math.min(mine.length(), theirs.length()) >= 6 && (mine.contains(theirs) || theirs.contains(mine));
        }

        /** Whether an answer to the question for {@link #words()} may contain this name. */
        private boolean answeredBy(String other) {
            return wkn.isEmpty() && letters(other).contains(letters(words()));
        }

        private static String letters(String name) {
            return Normalizer.normalize(CompanyNames.shortName(name), Normalizer.Form.NFD).replaceAll("[^\\p{Alnum}]", "").toLowerCase(Locale.ROOT);
        }
    }

    /**
     * A list of several pages.
     *
     * @param most  more pages than the busiest weeks fill; keeps a page that always names a successor from being followed for ever
     * @param near  the first pages are read again after this
     * @param later the pages after them
     * @param taken which rows count at all
     */
    private record Listing(String id, IntFunction<URI> address, int most, Duration near, Duration later, Predicate<Row> taken) {
        static Listing of(String path, int most, Duration near, Duration later, Predicate<Row> taken) {
            return new Listing(path, offset -> URI.create(BASE + path + (offset > 0 ? "?OFFSET=" + offset : "")), most, near, later, taken);
        }

        Duration reread(int offset) {
            return offset < NEAR_PAGES ? near : later;
        }
    }

    /** Every kind of company date for companies based in Germany. */
    private static final Listing GERMANY = Listing.of("deutschland.html", 20, Duration.ofHours(6), Duration.ofHours(24), row -> true);
    /** Economic figures; the list covers all countries, the large ones are taken. */
    private static final Listing ECONOMY = Listing.of("konjunkturtermine.html", 12, Duration.ofHours(6), Duration.ofHours(24), row -> true);
    private static final Listing HOLIDAYS = Listing.of("boersenfeiertage.html", 10, DAYS, DAYS, ComdirectDates::closed);
    /** Under this name the pages of the American splits and listings are kept; their address comes from the filter. */
    private static final String AMERICA = "usa-kapital";
    private static final int AMERICAN_PAGES = 10;
    /** The other countries with a list of their own, by the first letters of the ISINs from there. */
    private static final Map<String, String> NEIGHBOURS = Map.of("FR", "frankreich.html", "GB", "grossbritannien.html", "CH", "schweiz.html", "AT", "oesterreich.html",
            "LU", "luxemburg.html");

    private final InformerPages pages;
    private final Clock clock;
    private final Path stateFile;
    private final boolean includeUs;
    private final Supplier<List<Company>> wanted;
    private final Properties state = new Properties();
    /** The filter of the calendar page; read once per start of the program. */
    private InformerForm filter;
    /** The filter could not be read or did not do what it says; until the next start the lists have to do. */
    private boolean filterUseless;
    private int strays;

    /**
     * @param includeUs whether US economic figures and the reports of all US companies are taken as well; false
     *                  when another source already delivers them with times and expectations. The companies of
     *                  {@code wanted} are always taken whole, because that source looks some weeks ahead only
     * @param wanted    companies whose dates are asked for one by one, the most important first; asked on the reading thread
     */
    public ComdirectCalendar(InformerPages pages, Clock clock, Path stateFile, boolean includeUs, Supplier<List<Company>> wanted) {
        this.pages = Objects.requireNonNull(pages, "pages");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.stateFile = stateFile;
        this.includeUs = includeUs;
        this.wanted = Objects.requireNonNull(wanted, "wanted");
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
        /** Companies asked for one by one. */
        int companies;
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
            read(query.kinds(), run);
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

    /** What matters to the user first, because a run ends when its requests are used up. */
    private void read(Set<EventKind> kinds, Run run) {
        boolean companies = !Collections.disjoint(kinds, COMPANY);
        List<Company> asked = companies ? wanted.get().stream().filter(company -> !company.isin().isEmpty()).toList() : List.of();
        // Half of the requests are for the lists, so a long watchlist does not keep them waiting for minutes.
        ask(asked.stream().filter(Company::own).toList(), run, MAX_REQUESTS / 2);
        if (companies) list(GERMANY, run);
        if (kinds.contains(EventKind.ECONOMIC_RELEASE)) list(ECONOMY, run);
        if (kinds.contains(EventKind.EXCHANGE_HOLIDAY)) list(HOLIDAYS, run);
        if (!companies) return;
        americanShares(run);
        // The list above has the German ones.
        List<Company> abroad = asked.stream().filter(company -> !company.isin().startsWith("DE")).toList();
        ask(asked.stream().filter(company -> company.own() || abroad.contains(company)).toList(), run, MAX_REQUESTS);
        if (!filterUseless) return;
        NEIGHBOURS.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(country -> {
            List<Company> there = abroad.stream().filter(company -> company.isin().startsWith(country.getKey())).toList();
            if (!there.isEmpty()) list(Listing.of(country.getValue(), 20, DAYS, DAYS, row -> there.stream().anyMatch(company -> company.resembles(name(row)))), run);
        });
    }

    private static String name(Row row) {
        String name = ComdirectDates.Wording.of(row.text()).name();
        return name.isEmpty() ? row.company() : name;
    }

    /** Reads the pages of a list that are due, as far as the requests of this run reach. */
    private void list(Listing listing, Run run) {
        int known = number("pages|" + listing.id(), 1, listing.most());
        for (int offset = 0; offset < known; offset++) {
            String key = "page|" + listing.id() + "|" + offset;
            if (!due(key, listing.reread(offset), run.now)) continue;
            if (run.spent()) {
                run.open = true;
                return;
            }
            URI address = listing.address().apply(offset);
            ComdirectCalendarPage page = calendarPage(address, offset, run);
            if (!page.nextPage()) known = offset + 1;
            else if (offset + 1 == known && known < listing.most()) known++;
            state.setProperty("pages|" + listing.id(), Integer.toString(known));
            run.read.add(listing.id() + " " + (offset + 1) + "/" + known);
            // A page with companies still to be looked up stays due, so its remaining rows follow with the next run.
            if (rows(page.rows().stream().filter(listing.taken()).toList(), address, run)) state.setProperty(key, Long.toString(run.now.toEpochMilli()));
        }
    }

    // --- The filter of the calendar page -----------------------------------------------------------

    /**
     * Asks for a year of dates of each company that is due; ends quietly when the filter cannot be used.
     *
     * @param most requests of this run after which no further company is asked for
     */
    private void ask(List<Company> companies, Run run, int most) {
        for (Company company : companies) {
            String key = "asked|" + company.isin();
            if (filterUseless || company.words().isEmpty() || !due(key, ASK_AGAIN, run.now)) continue;
            if (run.requests >= most) {
                run.open = true;
                return;
            }
            InformerForm form = filter(run);
            if (form != null && ask(company, form.pick("1 Jahr").write("WKN", company.words()), run)) state.setProperty(key, Long.toString(run.now.toEpochMilli()));
        }
    }

    /** True when the site has answered for this company, also when it has no dates of it. */
    private boolean ask(Company company, InformerForm form, Run run) {
        if (useless(form)) return false;
        for (int offset = 0; offset < COMPANY_PAGES; offset++) {
            // What is begun is finished: a company needs one page, seldom two.
            URI address = form.address(offset);
            ComdirectCalendarPage page = calendarPage(address, offset, run);
            Set<String> numbers = page.rows().stream().map(Row::companyId).collect(Collectors.toSet());
            // The number of a security belongs to one company, whatever the calendar calls it.
            boolean one = !company.wkn().isEmpty() && numbers.size() == 1;
            List<Row> rows = new ArrayList<>();
            for (Row row : page.rows()) {
                boolean same = one || company.named(name(row));
                if (!same && company.resembles(name(row))) {
                    String isin = isin(row.companyId(), run);
                    if (isin == null) return false;
                    same = isin.equals(company.isin());
                }
                if (same) rows.add(row);
            }
            if (rows.isEmpty() && numbers.size() > 2 && !page.rows().stream().allMatch(row -> company.answeredBy(name(row)))) {
                // One company the site does not know is no reason to stop asking for the others.
                if (++strays >= STRAYS) giveUp("Fragen nach " + STRAYS + " Firmen brachten Termine anderer Firmen");
                return strays < STRAYS;
            }
            strays = 0;
            EventSource source = new EventSource(NAME, address.toString(), run.now);
            for (Row row : rows) take(row, company, source, run);
            if (!page.nextPage() || run.spent()) break;
        }
        run.companies++;
        return true;
    }

    /** Splits, new shares and listings of American companies, which no other source of the calendar has. */
    private void americanShares(Run run) {
        int known = number("pages|" + AMERICA, 1, AMERICAN_PAGES);
        if (filterUseless || IntStream.range(0, known).noneMatch(offset -> due("page|" + AMERICA + "|" + offset, DAYS, run.now))) return;
        if (run.spent()) {
            run.open = true;
            return;
        }
        InformerForm form = filter(run);
        if (form == null) return;
        InformerForm filled = form.pick("1 Monat").tick(List.of("Kapitalmaßnahmen", "Neuemission")).pick("USA", "Vereinigte Staaten");
        if (useless(filled)) return;
        list(new Listing(AMERICA, filled::address, AMERICAN_PAGES, DAYS, DAYS, row -> {
            EventKind kind = ComdirectDates.kindOf(row);
            return (row.country().isEmpty() || EventCountries.name(row.country()).equals(EventCountries.USA))
                    && (kind == null || kind == EventKind.STOCK_SPLIT || kind == EventKind.CAPITAL_MEASURE || kind == EventKind.LISTING);
        }), run);
    }

    /** The filter as the page offers it; null when there is none to use. */
    private InformerForm filter(Run run) {
        if (filter != null || filterUseless) return filter;
        run.requests++;
        InformerPages.Page page = pages.read(URI.create(BASE + FILTER_PAGE));
        if (page.found()) filter = InformerForm.on(page, "1 Jahr").orElse(null);
        if (filter == null) giveUp("HTTP " + page.status() + ", kein Formular mit „1 Jahr“");
        return filter;
    }

    private boolean useless(InformerForm form) {
        if (form.missing().isEmpty()) return false;
        giveUp("es fehlt: " + String.join(", ", form.missing()));
        return true;
    }

    /** Asking the same way again would bring the same; the log keeps what is needed to understand the page. */
    private void giveUp(String reason) {
        filterUseless = true;
        LOG.log(System.Logger.Level.WARNING, "comdirect-Kalender: Der Filter der Seite " + FILTER_PAGE + " ist nicht nutzbar (" + reason
                + "). Die Länderlisten werden gelesen." + (filter == null ? "" : " Formular: " + filter.describe()));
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
                if (ComdirectDates.closed(row)) ComdirectDates.holiday(row, source).ifPresent(run.events::add);
                else ComdirectDates.economic(row, source, includeUs).ifPresent(run.events::add);
                continue;
            }
            EventKind kind = ComdirectDates.kindOf(row);
            String isin = kind == null ? "-" : isin(row.companyId(), run);
            if (isin == null) whole = false;
            // A company has no share yet when its first day at an exchange is announced.
            else if (isin.equals("-") && kind != null && kind != EventKind.LISTING) run.unnamed++;
            else take(row, isin.equals("-") ? "" : isin, source, run);
        }
        return whole;
    }

    /** A row of a list, where every company of a country appears. */
    private void take(Row row, String isin, EventSource source, Run run) {
        if (!includeUs && isin.startsWith("US") && ComdirectDates.kindOf(row) == EventKind.EARNINGS_RELEASE) return;
        take(row, isin, "", source, run);
    }

    /** A row of a company that was asked for. */
    private static void take(Row row, Company company, EventSource source, Run run) {
        take(row, company.isin(), company.symbol(), source, run);
    }

    private static void take(Row row, String isin, String symbol, EventSource source, Run run) {
        if (ComdirectDates.kindOf(row) == null) run.left.merge(ComdirectDates.what(row), 1, Integer::sum);
        else ComdirectDates.company(row, isin, symbol, source).ifPresent(run.events::add);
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
        if (run.companies > 0) run.read.add(run.companies + (run.companies == 1 ? " Firma" : " Firmen") + " einzeln");
        if (!run.read.isEmpty()) text.append(" (").append(String.join(", ", run.read)).append(')');
        Map<EventKind, Long> kinds = run.events.stream().collect(Collectors.groupingBy(MarketEvent::kind, () -> new EnumMap<>(EventKind.class), Collectors.counting()));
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
