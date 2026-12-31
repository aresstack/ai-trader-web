package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.BriefingFacts.Compared;
import com.aresstack.aitrader.application.briefing.BriefingFacts.Neighbour;
import com.aresstack.aitrader.application.briefing.BriefingFacts.Neighbourhood;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.MonthDay;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The page about one security: the answer of every card, worked out from the facts known so far. Asks
 * nobody and waits for nothing; when another fact arrives, a new briefing is made from all of them.
 * Every answer is worked out once and only when a card asks for it.
 */
public final class StockBriefing {
    /** Sessions back in which a large move is still worth a word when today is quiet. */
    private static final int RECENT_SESSIONS = 10;
    private static final double LARGE = 2.2;
    private static final double LARGE_MINIMUM = 3;
    private static final int SECTOR_MINIMUM = 3;
    private static final int YEARS_BACK = 6;
    /** What moves a whole index: the reports of its members, economic figures, central banks and politics. */
    private static final Set<EventKind> AGENDA = EnumSet.of(EventKind.EARNINGS_RELEASE, EventKind.ECONOMIC_RELEASE, EventKind.CENTRAL_BANK, EventKind.POLITICS);

    /**
     * The price the user sees at his listing.
     *
     * @param previousClose close of the session before; null when unknown
     * @param home          true when that listing belongs to the security's home market
     */
    public record Quote(BigDecimal price, BigDecimal previousClose, String currency, Instant at, boolean home) {
    }

    /**
     * Why a price moved in one session.
     *
     * @param sector   the industry's name; empty without a comparison
     * @param peers    how many similar companies the industry's move is the average of
     * @param market   the index's name; empty without a comparison
     * @param reasons  what happened, the likeliest reason first; empty when nothing was found
     * @param searched what was looked through
     */
    public record Explanation(SessionMove move, MoveComparison comparison, String sector, int peers, String market,
                              List<MoveReasons.Reason> reasons, String searched) {
        /** The reason in one line; says honestly when there is none. */
        public String reason() {
            if (!reasons.isEmpty()) return reasons.getFirst().text();
            if (comparison.verdict() == MoveComparison.Verdict.QUIET) return "";
            return comparison.explained() ? "Kein eigener Anlass, die Umgebung bewegt sich genauso" : "Kein Anlass gefunden";
        }
    }

    /**
     * One similar company as the page lists it.
     *
     * @param percent move in the last session; null when unknown
     * @param pe      price against profit; null when unknown or without a profit
     */
    public record PeerRow(String isin, String name, BigDecimal price, String currency, Double percent, BigDecimal pe, DailySeries series) {
    }

    private final Subject subject;
    private final BriefingFacts facts;
    private final Quote quote;
    private final Instant now;
    private final CurrencyRates rates;
    private final Map<String, Object> answers = new HashMap<>();

    private StockBriefing(Subject subject, BriefingFacts facts, Quote quote, Instant now, CurrencyRates rates) {
        this.subject = subject;
        this.facts = facts;
        this.quote = quote;
        this.now = now;
        this.rates = Objects.requireNonNull(rates, "rates");
    }

    /** A page that sets nothing against each other that is in two currencies. */
    public static StockBriefing of(Subject subject, BriefingFacts facts, Quote quote, Instant now) {
        return of(subject, facts, quote, now, CurrencyRates.none());
    }

    /**
     * @param quote the live price; null without one
     * @param rates for companies that report in another currency than their share is quoted in; a rate that is not there
     *              yet leaves the figure of the provider, whoever shows the page makes a new one when it has arrived
     */
    public static StockBriefing of(Subject subject, BriefingFacts facts, Quote quote, Instant now, CurrencyRates rates) {
        return new StockBriefing(subject, facts, quote, now, rates);
    }

    @SuppressWarnings("unchecked")
    private synchronized <T> T once(String name, java.util.function.Supplier<T> answer) {
        if (!answers.containsKey(name)) answers.put(name, answer.get());
        return (T) answers.get(name);
    }

    public Subject subject() {
        return subject;
    }

    public BriefingFacts facts() {
        return facts;
    }

    public Instant now() {
        return now;
    }

    /** Today's date at the home market. */
    public LocalDate today() {
        return now.atZone(subject.home().zone()).toLocalDate();
    }

    // ── Price ─────────────────────────────────────────────────

    public List<DailyBar> bars() {
        return facts.value(BriefingFacts.PRICES).map(DailySeries::bars).orElse(List.of());
    }

    /** The newest price at the home market: live when the user looks at it, else the last daily close. */
    public BigDecimal price() {
        if (quote != null && quote.home() && quote.price() != null) return quote.price();
        return bars().isEmpty() ? null : bars().getLast().close();
    }

    /** Currency of {@link #price()}. */
    public String currency() {
        if (quote != null && quote.home() && !quote.currency().isBlank()) return quote.currency();
        String listed = facts.value(BriefingFacts.PRICES).map(series -> series.listing().currency()).orElse("");
        return listed.isBlank() ? subject.home().currency() : listed;
    }

    public Optional<PriceRange> range() {
        return once("range", () -> PriceRange.of(bars(), today()).map(range -> range.including(price(), today())));
    }

    /** The move of the running or the last session at the home market. */
    public Optional<SessionMove> move() {
        return once("move", () -> {
            List<DailyBar> bars = bars();
            if (quote == null || !quote.home() || quote.price() == null || quote.at() == null || bars.isEmpty()) return SessionMove.last(bars);
            LocalDate day = quote.at().atZone(subject.home().zone()).toLocalDate();
            DailyBar last = bars.getLast();
            // The bar of the running day is some minutes old; the live price is measured against the close before it.
            DailyBar base = last.session().isBefore(day) ? last : bars.size() > 1 && last.session().equals(day) ? bars.get(bars.size() - 2) : null;
            if (base == null) return SessionMove.last(bars);
            OptionalDouble percent = SessionMove.percent(base.close(), quote.price());
            return percent.isEmpty() ? SessionMove.last(bars) : Optional.of(new SessionMove(day, base.session(), percent.getAsDouble()));
        });
    }

    // ── Why does it move ──────────────────────────────────────

    /** The last session, and when that was quiet the last large move of the past two weeks as well. */
    public List<Explanation> explanations() {
        return once("explanations", () -> {
            List<Explanation> found = new ArrayList<>();
            move().map(this::explain).ifPresent(found::add);
            if (found.isEmpty() || found.getFirst().comparison().verdict() != MoveComparison.Verdict.QUIET && !found.getFirst().reasons().isEmpty()) return found;
            OptionalDouble usual = SessionMove.usual(bars());
            if (usual.isEmpty()) return found;
            double large = Math.max(LARGE_MINIMUM, usual.getAsDouble() * LARGE);
            List<DailyBar> bars = bars();
            for (int i = bars.size() - 1; i > 0 && i >= bars.size() - RECENT_SESSIONS; i--) {
                SessionMove before = SessionMove.at(bars, i).orElse(null);
                if (before == null || !before.session().isBefore(found.getFirst().move().session())) continue;
                if (Math.abs(before.percent()) < large || Math.abs(before.percent()) <= Math.abs(found.getFirst().move().percent())) continue;
                found.add(explain(before));
                break;
            }
            return found;
        });
    }

    private Explanation explain(SessionMove move) {
        Neighbourhood around = facts.value(BriefingFacts.PEERS).orElse(new Neighbourhood("", List.of()));
        List<Double> moves = new ArrayList<>();
        for (Neighbour neighbour : around.neighbours()) moveOn(neighbour.series(), move.session()).ifPresent(moves::add);
        Double sector = moves.size() < SECTOR_MINIMUM ? null : moves.stream().mapToDouble(Double::doubleValue).average().getAsDouble();
        Compared index = facts.value(BriefingFacts.MARKET).orElse(null);
        Double market = index == null ? null : box(moveOn(index.series(), move.session()));
        OptionalDouble usual = SessionMove.usual(bars());
        MarketSession hours = subject.session();
        BigDecimal close = bars().stream().filter(bar -> bar.session().equals(move.previous())).findFirst().map(DailyBar::close).orElse(null);
        AnalystOpinions analysts = facts.value(BriefingFacts.ANALYSTS).orElse(null);
        MoveReasons.Window window = MoveReasons.Window.of(move, hours, now);
        List<MoveReasons.Reason> reasons = onIndex() ? MoveReasons.ofIndex(move.percent(), window, facts.list(BriefingFacts.CALENDAR), pulse().orElse(null), news())
                : MoveReasons.find(move.percent(), window, hours, facts.list(BriefingFacts.CALENDAR), releases(), analysts == null ? List.of() : analysts.ratings(), news(), close);
        return new Explanation(move, MoveComparison.of(move.percent(), sector, market, box(usual)), sector == null ? "" : around.industry().isBlank() ? "Ähnliche Werte" : around.industry(),
                moves.size(), market == null ? "" : index.name(), reasons, MoveReasons.searched(news().size(), facts.fact(BriefingFacts.CALENDAR).known(), analysts != null));
    }

    /** Whether the page tells the story of an index, its own or the one behind a product. */
    private boolean onIndex() {
        return subject.company() != null && subject.company().isIndex();
    }

    private static OptionalDouble moveOn(DailySeries series, LocalDate session) {
        if (series == null) return OptionalDouble.empty();
        return SessionMove.on(series.bars(), session).filter(move -> move.session().equals(session)).map(move -> OptionalDouble.of(move.percent())).orElse(OptionalDouble.empty());
    }

    private static Double box(OptionalDouble value) {
        return value.isPresent() ? value.getAsDouble() : null;
    }

    // ── Company ───────────────────────────────────────────────

    public CompanyFigures figures() {
        return once("figures", () -> CompanyFigures.of(facts.list(BriefingFacts.COMPANY)));
    }

    public Optional<CompanyProfile> profile() {
        return figures().latest().map(SecurityFundamentals::profile);
    }

    public Valuation valuation() {
        return once("valuation", () -> Valuation.of(prices(price(), currency(), yearEndPrices()), figures(), peers().stream().map(this::multiples).toList()));
    }

    /** What the share costs today against the company's last twelve months, for each ratio that can be worked out; empty without a price or without anything newer than a whole year. */
    public Map<CompanyFigure, BigDecimal> ratios() {
        return once("ratios", () -> TodaysRatios.of(prices(price(), currency(), Map.of()), figures()));
    }

    /** Prices of the company's share, which find their way into the currency of its figures. */
    private SharePrices prices(BigDecimal price, String currency, Map<Integer, SharePrices.Close> yearEnds) {
        return new SharePrices(price, currency, yearEnds, subject.company() == null ? "" : subject.company().isin(), rates);
    }

    private Valuation.Peer multiples(PeerRow row) {
        Neighbour neighbour = facts.value(BriefingFacts.PEERS).orElseThrow().neighbours().stream().filter(entry -> entry.isin().equals(row.isin())).findFirst().orElseThrow();
        if (neighbour.figures() == null) return new Valuation.Peer(null, null, null);
        Valuation own = valuation(neighbour, row.price(), row.currency());
        return new Valuation.Peer(now(own, Valuation.Kind.EARNINGS), now(own, Valuation.Kind.SALES), now(own, Valuation.Kind.DIVIDEND));
    }

    /** What a similar company costs today; its past is not known. */
    private Valuation valuation(Neighbour neighbour, BigDecimal price, String currency) {
        return Valuation.of(new SharePrices(price, currency, Map.of(), neighbour.isin(), rates), neighbour.figures(), List.of());
    }

    private static BigDecimal now(Valuation valuation, Valuation.Kind kind) {
        return valuation.measure(kind).map(Valuation.Measure::now).orElse(null);
    }

    /** The close at the end of each past fiscal year, as far back as the daily prices reach. */
    private Map<Integer, SharePrices.Close> yearEndPrices() {
        MonthDay end = fiscalYearEnd();
        Map<Integer, SharePrices.Close> closes = new HashMap<>();
        for (int year = today().getYear() - YEARS_BACK; year <= today().getYear(); year++) {
            LocalDate day = end.atYear(year);
            if (day.isAfter(today())) continue;
            DailyBar at = null;
            for (DailyBar bar : bars()) {
                if (bar.session().isAfter(day)) break;
                at = bar;
            }
            if (at != null && at.session().isAfter(day.minusDays(10))) closes.put(year, new SharePrices.Close(at.session(), at.close()));
        }
        return closes;
    }

    private static final Pattern DAY_AND_MONTH = Pattern.compile("(\\d{1,2})\\.\\s*(\\d{1,2})\\.");
    private static final List<String> MONTHS = List.of("januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember");

    /** The last day of the company's fiscal year as the provider states it; the end of December when it says nothing. */
    MonthDay fiscalYearEnd() {
        for (Map.Entry<String, String> attribute : profile().map(CompanyProfile::attributes).orElse(Map.of()).entrySet()) {
            if (!attribute.getKey().toLowerCase(Locale.ROOT).contains("geschäftsjahr")) continue;
            Matcher digits = DAY_AND_MONTH.matcher(attribute.getValue());
            // "01.10. - 30.09.": the last day named is the end.
            MonthDay end = null;
            while (digits.find()) end = monthDay(Integer.parseInt(digits.group(2)), Integer.parseInt(digits.group(1)));
            if (end != null) return end;
            String text = attribute.getValue().toLowerCase(Locale.GERMAN);
            for (int month = MONTHS.size(); month > 0; month--) {
                if (text.contains(MONTHS.get(month - 1))) return MonthDay.of(month, YearMonth.of(2025, month).lengthOfMonth());
            }
        }
        return MonthDay.of(Month.DECEMBER, 31);
    }

    private static MonthDay monthDay(int month, int day) {
        return month < 1 || month > 12 || day < 1 || day > Month.of(month).maxLength() ? null : MonthDay.of(month, day);
    }

    public BusinessTrend business() {
        return once("business", () -> BusinessTrend.of(figures()));
    }

    // ── Dates ─────────────────────────────────────────────────

    /** The past publications of results, newest first; an index has none, its calendar lists those of its members. */
    public List<ReportReactions.Release> releases() {
        return once("releases", () -> onIndex() ? List.of()
                : ReportReactions.join(gathered().stream().map(PastReport::release).toList(), facts.list(BriefingFacts.CALENDAR), today()));
    }

    /** The former reports as the program has gathered them from every source. */
    private List<PastReport> gathered() {
        return facts.value(BriefingFacts.REPORTS).map(EarningsRecord::reports).orElse(List.of());
    }

    /**
     * What the company published last and what the price made of it, newest first. A report the calendar knows and the
     * gathered ones do not stands there as well: it has just come, or the others have not been read yet.
     */
    public EarningsRecord earnings() {
        return once("earnings", () -> {
            List<PastReport> reports = releases().stream().map(this::report).filter(report -> report.reaction().isPresent() || report.published())
                    .limit(ReportReactions.MOST).toList();
            Optional<EarningsRecord> read = facts.value(BriefingFacts.REPORTS);
            Instrument company = subject.company();
            return new EarningsRecord(read.map(EarningsRecord::subject).orElseGet(() -> EventSubject.company("", company == null ? "" : company.isin(), company == null ? "" : company.name())),
                    reports, read.map(EarningsRecord::gap).orElse(""), read.map(EarningsRecord::readAt).orElse(now));
        });
    }

    /** As it was gathered, completed by what the calendar and the prices of this page have told since. */
    private PastReport report(ReportReactions.Release release) {
        Optional<PastReport> gathered = gathered().stream().filter(report -> report.day().equals(release.date())).findFirst();
        EventDetails.Earnings figures = gathered.filter(PastReport::published).map(PastReport::figures).orElseGet(() -> facts.list(BriefingFacts.CALENDAR).stream()
                .filter(entry -> entry.kind() == EventKind.EARNINGS_RELEASE && entry.timing().dated() && ReportReactions.same(entry.timing().date(), release.date()))
                .filter(entry -> entry.details() instanceof EventDetails.Earnings).map(entry -> (EventDetails.Earnings) entry.details()).findFirst().orElse(null));
        return PastReport.of(release, figures, gathered.flatMap(PastReport::answer)
                .or(() -> ReportReactions.of(List.of(release), bars(), 1).reactions().stream().findFirst()).orElse(null));
    }

    public ReportReactions reactions() {
        return once("reactions", () -> new ReportReactions(earnings().reports().stream().map(PastReport::answer).flatMap(Optional::stream).toList()));
    }

    public UpcomingDates dates() {
        return once("dates", () -> UpcomingDates.of(facts.list(BriefingFacts.CALENDAR), releases(), today()));
    }

    // ── Others ────────────────────────────────────────────────

    public OpinionSummary opinions() {
        return once("opinions", () -> OpinionSummary.of(facts.value(BriefingFacts.ANALYSTS).orElse(null), facts.value(BriefingFacts.INSIDERS).orElse(null), today(), rates));
    }

    /**
     * How far the analysts' average price target is from a price, in percent of that price.
     *
     * @param price in {@code currency}; the targets may be in another one, empty when there is no rate between the two
     */
    public OptionalDouble toTarget(BigDecimal price, String currency) {
        OpinionSummary.Targets targets = opinions().targets();
        if (targets == null) return OptionalDouble.empty();
        return prices(price, currency, Map.of()).today(targets.currency()).map(told -> targets.distance(told.value(), targets.currency())).orElse(OptionalDouble.empty());
    }

    public List<NewsRanking.Ranked> news() {
        return facts.list(BriefingFacts.NEWS);
    }

    public List<PeerRow> peers() {
        return once("peers", () -> facts.value(BriefingFacts.PEERS).map(Neighbourhood::neighbours).orElse(List.of()).stream().map(this::row).toList());
    }

    private PeerRow row(Neighbour neighbour) {
        DailySeries series = neighbour.series();
        BigDecimal price = series == null || series.bars().isEmpty() ? null : series.bars().getLast().close();
        String currency = series == null ? "" : series.listing().currency();
        Double percent = series == null ? null : SessionMove.last(series.bars()).map(SessionMove::percent).orElse(null);
        BigDecimal pe = price == null || neighbour.figures() == null ? null
                : now(valuation(neighbour, price, currency), Valuation.Kind.EARNINGS);
        return new PeerRow(neighbour.isin(), neighbour.name(), price, currency, percent, pe, series);
    }

    public Assessment assessment() {
        return once("assessment", () -> Assessment.computed(this));
    }

    public Optional<IndexPulse> pulse() {
        return facts.value(BriefingFacts.MEMBERS);
    }

    /** Dates of an index: the reports of its members, economic figures, central banks and politics, nearest first. */
    public List<com.aresstack.aitrader.application.events.CalendarEntry> agenda(int most) {
        return facts.list(BriefingFacts.CALENDAR).stream().filter(entry -> entry.timing().dated() && !entry.timing().date().isBefore(today()))
                .filter(entry -> AGENDA.contains(entry.kind()))
                .sorted(Comparator.comparing(entry -> entry.timing().date())).limit(most).toList();
    }
}
