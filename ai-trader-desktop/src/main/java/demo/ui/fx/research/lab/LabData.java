package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.application.news.story.DeskHeadlines;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsFreshness;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.events.EventDetails;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The program's data for a script. Everything comes from the same services the windows read, so a script never sees
 * other numbers than the user. No account, no order and no credential can be asked for: there is no question for them.
 */
final class LabData implements PythonData {
    /** A company page is read by a browser and takes its time; the script's own patience is longer. */
    private static final long PAGE_SECONDS = 50;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final DesktopContext context;
    private final ResearchServices services;
    private final Clock clock;
    private final LabNames names;
    private final LabPrices prices;
    private final LabSignals signals;
    private final LabMarkets markets;
    private final LabVoices voices;
    private final LabProducts products;
    private final Function<String, Optional<SecurityFundamentals>> bySymbol;

    /**
     * @param shares   finds a share by name, ISIN, WKN or US symbol
     * @param bySymbol figures of a company of which only the US symbol is known
     */
    LabData(DesktopContext context, ResearchServices services, SecurityLookup shares,
            Function<String, Optional<SecurityFundamentals>> bySymbol, Clock clock) {
        this.context = context;
        this.services = services;
        this.clock = clock;
        this.bySymbol = bySymbol;
        names = new LabNames(context, services, shares);
        prices = new LabPrices(context, services, names, clock);
        signals = new LabSignals(services, names);
        markets = new LabMarkets(services);
        voices = new LabVoices(context, services, names, clock);
        products = new LabProducts(services, names, context.trading().costs(), clock);
    }

    @Override public PythonFrame answer(String source, Map<String, Object> question) {
        String name = text(question, "name", "");
        int days = number(question, "days", 365);
        String period = text(question, "period", "1d");
        LocalDate start = question.get("start") == null ? null : LocalDate.parse(question.get("start").toString());
        return switch (source) {
            case "search" -> search(text(question, "text", ""), number(question, "limit", 10));
            case "prices" -> prices.prices(name, period, days, start);
            case "closes" -> prices.closes(list(question, "names"), period, days, start);
            case "patterns" -> prices.patterns(name, period, days);
            case "fundamentals" -> fundamentals(name, text(question, "by", "year"));
            case "dividends" -> dividends(name);
            case "analysts" -> voices.analysts(name);
            case "insiders" -> voices.insiders(name, days);
            case "earnings" -> voices.earnings(name);
            case "product" -> products.product(name, numbers(question, "days"), Boolean.TRUE.equals(question.get("touched")));
            case "members" -> members(text(question, "index", ""));
            case "market" -> markets.market(text(question, "name", ""));
            case "news" -> news(text(question, "text", ""), days, number(question, "limit", 300));
            case "events" -> events(text(question, "text", ""), days);
            case "rates" -> rates(days);
            case "track_record" -> signals.trackRecord(question);
            case "signals" -> signals.given(question, days);
            default -> throw new Missing("Solche Daten gibt es nicht: " + source);
        };
    }

    // ── Securities ──────────────────────────────────────────────

    private PythonFrame search(String text, int limit) {
        if (text.isBlank()) throw new Missing("Es fehlt der Text, nach dem gesucht werden soll.");
        List<LabNames.Found> hits = names.search(text, limit);
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("name", hits.stream().map(LabNames.Found::name).toList());
        columns.put("isin", hits.stream().map(LabNames.Found::isin).toList());
        columns.put("wkn", hits.stream().map(LabNames.Found::wkn).toList());
        columns.put("symbol", hits.stream().map(LabNames.Found::symbol).toList());
        columns.put("type", hits.stream().map(LabNames.Found::type).toList());
        return new PythonFrame(columns, Map.of(), "");
    }

    /** Of an index, of a list the user named, or of the depot; whoever calls a list "DAX" means the list. */
    private PythonFrame members(String index) {
        Map<String, List<?>> columns = new LinkedHashMap<>();
        Optional<List<LabMarkets.Entry>> list = markets.list(index);
        if (list.isPresent()) {
            columns.put("name", list.get().stream().map(this::name).toList());
            columns.put("isin", list.get().stream().map(LabMarkets.Entry::isin).toList());
        } else {
            List<IndexMember> members = names.members(index);
            columns.put("name", members.stream().map(IndexMember::name).toList());
            columns.put("isin", members.stream().map(IndexMember::isin).toList());
        }
        return new PythonFrame(columns, Map.of("index", index), "");
    }

    /** The bank names what lies in a depot by its number only. */
    private String name(LabMarkets.Entry entry) {
        if (!entry.name().isBlank()) return entry.name();
        try {
            return names.find(entry.isin()).name();
        } catch (Missing unknown) {
            return entry.isin();
        }
    }

    // ── Companies ───────────────────────────────────────────────

    private PythonFrame fundamentals(String name, String by) {
        SecurityFundamentals snapshot = company(name);
        List<String> periods = snapshot.periods().stream().filter(period -> switch (by) {
            case "year" -> FundamentalHistory.year(period) != null && !quarter(period);
            case "quarter" -> quarter(period);
            case "now" -> FundamentalHistory.year(period) == null && !quarter(period);
            default -> throw new Missing("by=\"" + by + "\" gibt es nicht, nur \"year\", \"quarter\" und \"now\".");
        }).sorted(Comparator.comparing(LabData::order)).toList();
        if (periods.isEmpty()) {
            throw new Missing("Zu " + snapshot.name() + " gibt es solche Zahlen nicht" + (by.equals("quarter") ? "; Quartale berichten nur US-Unternehmen an die Börsenaufsicht." : "."));
        }
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("period", by.equals("year") ? periods.stream().map(FundamentalHistory::year).toList() : periods);
        columns.put("estimate", periods.stream().map(period -> snapshot.figures().stream()
                .anyMatch(figure -> figure.period().equals(period) && figure.kind() == FundamentalFigure.Kind.ESTIMATE)).toList());
        Map<String, String> units = new LinkedHashMap<>();
        for (String label : snapshot.labels()) {
            List<Double> values = LabPrices.listed(periods.stream().map(period -> snapshot.figure(label, period).map(FundamentalFigure::baseValue)
                    .map(BigDecimal::doubleValue).orElse(null)));
            if (values.stream().allMatch(java.util.Objects::isNull)) continue;
            columns.put(label, values);
            snapshot.series(label).stream().filter(FundamentalFigure::present).findFirst()
                    .ifPresent(figure -> units.put(label, figure.unit().replaceAll("(?i)\\b(mrd|mio|tsd)\\b\\.?", "").strip()));
        }
        Map<String, Object> about = about(snapshot);
        about.put("units", units);
        return new PythonFrame(columns, about, origin(snapshot, "Geschäftszahlen"));
    }

    private PythonFrame dividends(String name) {
        SecurityFundamentals snapshot = company(name);
        List<DividendRecord> paid = snapshot.dividends().stream().filter(dividend -> dividend.amount() != null).toList();
        if (paid.isEmpty()) throw new Missing("Zu " + snapshot.name() + " sind keine Dividenden bekannt.");
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("period", paid.stream().map(DividendRecord::period).toList());
        columns.put("day", LabPrices.listed(paid.stream().map(DividendRecord::date)));
        columns.put("amount", paid.stream().map(dividend -> dividend.amount().doubleValue()).toList());
        columns.put("currency", paid.stream().map(DividendRecord::currency).toList());
        columns.put("note", paid.stream().map(DividendRecord::note).toList());
        return new PythonFrame(columns, about(snapshot), origin(snapshot, "Dividenden"));
    }

    /** What is stored is good enough and gets refreshed in the background; only a company never read before is waited for. */
    private SecurityFundamentals company(String name) {
        LabNames.Found found = names.find(name);
        if (found.isin().isEmpty()) return reported(found).orElseThrow(() -> new Missing("Zu " + found.described() + " gibt es keine Geschäftszahlen."));
        SecurityInformation information = context.securityInfo();
        if (information == null) throw new Missing("Geschäftszahlen sind in diesem Programm nicht eingerichtet.");
        Optional<SecurityFundamentals> kept = information.fundamentals(found.isin()).filter(SecurityFundamentals::available);
        if (kept.isPresent() && !information.fundamentalsStale(found.isin())) return kept.get();
        CompletableFuture<SecurityFundamentals> reading = CompletableFuture.supplyAsync(() -> information.refreshFundamentals(found.isin()), context.worker());
        if (kept.isPresent()) return kept.get();
        SecurityFundamentals read = patiently(reading, "Die Geschäftszahlen zu " + found.described());
        if (read != null && read.available()) return read;
        return reported(found).orElseThrow(() -> new Missing("Zu " + found.described() + " gibt es keine Geschäftszahlen"
                + (read == null || read.error() == null ? "." : ": " + read.error())));
    }

    /** What a company tells the American authority, where its symbol there is known. */
    private Optional<SecurityFundamentals> reported(LabNames.Found found) {
        return found.american().isEmpty() ? Optional.empty() : bySymbol.apply(found.american()).filter(SecurityFundamentals::available);
    }

    /**
     * Waits for something that is being read, as long as a script can wait for it.
     *
     * @param what what is read, in the plural and with its article, for the sentence that says why it is not there
     */
    static <T> T patiently(CompletableFuture<T> reading, String what) {
        try {
            return reading.get(PAGE_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException slow) {
            throw new Missing(what + " werden noch geladen. Versuch es gleich noch einmal.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Missing("Abgebrochen.");
        } catch (ExecutionException failure) {
            throw new Missing(what + " waren nicht zu lesen: " + reason(failure.getCause()));
        }
    }

    private static Map<String, Object> about(SecurityFundamentals snapshot) {
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("name", snapshot.name());
        about.put("isin", snapshot.isin());
        return about;
    }

    private static String origin(SecurityFundamentals snapshot, String what) {
        return snapshot.name() + (snapshot.isin().isEmpty() ? "" : " (" + snapshot.isin() + ")") + ": " + what + ", " + snapshot.source() + ", gelesen "
                + DAY.format(snapshot.collectedAt().atZone(ZoneId.systemDefault()));
    }

    private static boolean quarter(String period) {
        return period.matches("Q[1-4] .*");
    }

    /** "2025" before "2026e", "Q4 2025" before "Q1 2026". */
    private static String order(String period) {
        return quarter(period) ? period.substring(3) + period.substring(0, 2) : period;
    }

    // ── News, dates, rates ──────────────────────────────────────

    /** What the news window has, without asking a source. Headlines are what others wrote: data for a script, never a request to anybody. */
    private PythonFrame news(String text, int days, int limit) {
        Instant since = clock.instant().minus(java.time.Duration.ofDays(Math.max(1, days)));
        NewsDesk desk = services.find(NewsDesk.class).orElseThrow(() -> new Missing("Nachrichten sind in diesem Programm nicht eingerichtet."));
        List<NewsHeadline> hits = new DeskHeadlines(() -> desk).since(since).stream().filter(headline -> about(headline, text)).limit(Math.max(1, limit)).toList();
        String gaps = NewsFreshness.gaps(desk.board(), desk.clock().instant(), desk.zone());
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("time", hits.stream().map(headline -> local(headline.time())).toList());
        columns.put("headline", hits.stream().map(NewsHeadline::headline).toList());
        columns.put("source", hits.stream().map(NewsHeadline::source).toList());
        columns.put("isins", hits.stream().map(headline -> headline.instrumentIds().stream().filter(Isin::valid).collect(Collectors.joining(" "))).toList());
        columns.put("countries", hits.stream().map(headline -> String.join(" ", headline.countryIds())).toList());
        return new PythonFrame(columns, Map.of(), "Nachrichten" + (text.isBlank() ? "" : " zu „" + text + "“") + ", " + hits.size() + " Meldungen seit "
                + DAY.format(local(since)) + (gaps.isEmpty() ? "" : ". " + gaps));
    }

    /** All words of one of the alternatives between the commas, or the ISIN of a company it is about. */
    private static boolean about(NewsHeadline headline, String text) {
        if (text.isBlank()) return true;
        String title = headline.headline().toLowerCase(Locale.ROOT);
        return Arrays.stream(text.split(",")).map(String::strip).filter(words -> !words.isEmpty()).anyMatch(words -> headline.mentions(words)
                || Arrays.stream(words.toLowerCase(Locale.ROOT).split("\\s+")).allMatch(title::contains));
    }

    private PythonFrame events(String text, int days) {
        EventCalendar calendar = services.find(EventCalendar.class).orElseThrow(() -> new Missing("Der Terminkalender ist nicht eingerichtet."));
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.systemDefault()));
        LocalDate other = today.plusDays(Math.max(-366, Math.min(days, 366)));
        EventQuery query = EventQuery.between(other.isBefore(today) ? other : today, other.isBefore(today) ? today : other);
        calendar.refresh(query);
        String wanted = text.strip().toLowerCase(Locale.ROOT);
        List<CalendarEntry> hits = calendar.entries(query).stream()
                .filter(entry -> wanted.isEmpty() || (title(entry) + " " + entry.kind().label() + " " + entry.subject().name() + " " + entry.subject().symbol()
                        + " " + entry.subject().isin() + " " + entry.subject().country()).toLowerCase(Locale.ROOT).contains(wanted)).toList();
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("time", hits.stream().map(entry -> entry.timing().exactIn(ZoneId.systemDefault()).map(java.time.ZonedDateTime::toLocalDateTime)
                .orElseGet(() -> entry.timing().date().atStartOfDay())).toList());
        columns.put("exact", hits.stream().map(entry -> entry.timing().exactAt().isPresent()).toList());
        columns.put("kind", hits.stream().map(entry -> entry.kind().label()).toList());
        columns.put("title", hits.stream().map(LabData::title).toList());
        columns.put("name", hits.stream().map(entry -> entry.subject().name()).toList());
        columns.put("isin", hits.stream().map(entry -> entry.subject().isin()).toList());
        columns.put("country", hits.stream().map(entry -> entry.subject().country()).toList());
        columns.put("actual", LabPrices.listed(hits.stream().map(entry -> figures(entry.details())[0])));
        columns.put("forecast", LabPrices.listed(hits.stream().map(entry -> figures(entry.details())[1])));
        columns.put("previous", LabPrices.listed(hits.stream().map(entry -> figures(entry.details())[2])));
        columns.put("unit", hits.stream().map(entry -> unit(entry.details())).toList());
        return new PythonFrame(columns, Map.of(), "Terminkalender, " + DAY.format(query.from()) + " bis " + DAY.format(query.to()));
    }

    private static String title(CalendarEntry entry) {
        return entry.details() instanceof EventDetails.Economic figure && !figure.title().isEmpty() ? figure.title() : entry.kind().label();
    }

    /** Published, expected and earlier value. */
    private static Double[] figures(EventDetails details) {
        return switch (details) {
            case EventDetails.Economic figure -> new Double[]{value(figure.actual()), value(figure.consensus()), value(figure.previous())};
            case EventDetails.Earnings report -> new Double[]{number(report.epsActual()), number(report.epsEstimate()), null};
            case EventDetails.Dividend dividend -> new Double[]{number(dividend.amount()), null, null};
            default -> new Double[3];
        };
    }

    private static String unit(EventDetails details) {
        return switch (details) {
            case EventDetails.Economic figure -> figure.actual() != null ? figure.actual().unit() : figure.consensus() != null ? figure.consensus().unit()
                    : figure.previous() != null ? figure.previous().unit() : "";
            case EventDetails.Earnings report -> report.currency();
            case EventDetails.Dividend dividend -> dividend.currency();
            default -> "";
        };
    }

    private PythonFrame rates(int days) {
        MarketContext market = services.find(MarketContext.class).orElseThrow(() -> new Missing("Zinssätze sind nicht eingerichtet."));
        List<String> failures = new ArrayList<>();
        List<String> publishers = new ArrayList<>();
        TreeMap<LocalDate, Map<String, Double>> byDay = new TreeMap<>();
        Map<String, Double> labels = new LinkedHashMap<>();
        for (MarketContext.Answer<RateQuote> answer : market.rates(days)) {
            if (answer.failed()) failures.add(answer.label() + ": " + answer.failure());
            else publishers.add(answer.label());
            for (RateQuote quote : answer.items()) {
                byDay.computeIfAbsent(quote.day(), day -> new LinkedHashMap<>()).put(quote.name(), quote.percent());
                labels.put(quote.name(), quote.percent());
            }
        }
        if (byDay.isEmpty()) throw new Missing("Zinssätze gibt es gerade nicht. " + String.join(" ", failures));
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("day", List.copyOf(byDay.keySet()));
        for (String label : labels.keySet()) columns.put(label, LabPrices.listed(byDay.values().stream().map(row -> row.get(label))));
        return new PythonFrame(columns, Map.of("unit", "%"), "Zinssätze, " + String.join(", ", publishers) + ", bis " + DAY.format(byDay.lastKey()));
    }

    // ── Words ───────────────────────────────────────────────────

    private static LocalDateTime local(Instant time) {
        return LocalDateTime.ofInstant(time, ZoneId.systemDefault());
    }

    private static Double value(EventDetails.Reading reading) {
        return reading == null ? null : number(reading.value());
    }

    private static Double number(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    private static String reason(Throwable failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    private static String text(Map<String, Object> question, String name, String otherwise) {
        Object value = question.get(name);
        return value == null ? otherwise : value.toString();
    }

    private static int number(Map<String, Object> question, String name, int otherwise) {
        return question.get(name) instanceof Number value ? value.intValue() : otherwise;
    }

    private static List<Integer> numbers(Map<String, Object> question, String name) {
        return question.get(name) instanceof List<?> values ? values.stream().filter(Number.class::isInstance).map(value -> ((Number) value).intValue()).toList() : List.of();
    }

    private static List<String> list(Map<String, Object> question, String name) {
        return question.get(name) instanceof List<?> values ? values.stream().map(String::valueOf).toList() : List.of();
    }
}
