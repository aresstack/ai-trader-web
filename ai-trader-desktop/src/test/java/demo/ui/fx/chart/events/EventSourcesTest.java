package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.chart.ChartEvents;
import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Query;
import com.aresstack.aitrader.application.chart.TradeActivity.Execution;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventCountries;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.news.story.HeadlineReader;
import com.aresstack.aitrader.application.news.story.NewsArchive;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsLook;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the marks at the time axis tell about a share, about the warrant on it and about the user's own purchases. Everything here is made up. */
class EventSourcesTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC);
    private static final Instrument SHARE = new Instrument("IE00DEMO0001", "Demo Medizin", "", "USD", "IE00DEMO0001", "", null, List.of("NYS"), "DMM", "SHARE");
    private static final Instrument WARRANT = new Instrument("DE000DEMO0C1", "Call Demo Medizin 100", "", "EUR", "DE000DEMO0C1", "", null, List.of("STU"), "", "WARRANT");
    private static final Instrument INDEX = new Instrument("DE000DEMOIX1", "Demo-Index 12", "", "PKT", "DE000DEMOIX1", "", null, List.of("IX"), "", "INDEX");

    private final Opened opened = new Opened();
    private final Dates dates = new Dates();
    private final ChartEvents charts = new ChartEvents();
    private final Subject subject = new Subject(() -> new Links(WARRANT, SHARE));
    private final Settled settled = new Settled(charts, Runnable::run, CLOCK);

    private static Query query(Instrument instrument, LocalDate from, boolean daily) {
        return new Query(instrument, null, from.atStartOfDay(EventTime.ZONE).toInstant(), daily);
    }

    private static LocalDate day(int month, int day) {
        return LocalDate.of(2026, month, day);
    }

    // ── Reports ─────────────────────────────────────────────────

    private static EventDetails.Earnings figures(String expected, String actual) {
        return new EventDetails.Earnings(new BigDecimal(expected), actual == null ? null : new BigDecimal(actual), null, null, "USD");
    }

    private static PastReport former(LocalDate day, MarketPhase phase, String expected, String actual, ReportReactions.Surprise surprise, String link) {
        return new PastReport(day, phase, "", figures(expected, actual), surprise, OptionalDouble.of(-3.1), day.plusDays(1), false, link);
    }

    private static UpcomingEvent date(UpcomingEvent.Type type, EventKind kind, EventTiming timing, EventStatus status, EventDetails details) {
        CalendarEntry entry = new CalendarEntry(kind + "-" + timing.date(), kind, EventSubject.ofIsin(SHARE.isin()), timing, status, null, "", List.of(), "", "",
                details, timing, null, 0, Instant.parse("2026-01-01T00:00:00Z"));
        GermanMoment moment = GermanMoment.of(timing).orElseThrow();
        return new UpcomingEvent(type, moment.day(), Optional.of(moment), status == EventStatus.ESTIMATED, "", "", OptionalDouble.empty(), Optional.of(entry));
    }

    private static UpcomingEvent report(LocalDate day, EventStatus status, EventDetails details) {
        return date(UpcomingEvent.Type.REPORT, EventKind.EARNINGS_RELEASE, EventTiming.us(day, MarketPhase.AFTER_CLOSE), status, details);
    }

    private ReportEvents reports() {
        return new ReportEvents(() -> dates, subject, settled, opened, CLOCK);
    }

    @Test void aReportStandsWhereThePriceAnswersIt() {
        dates.record = new EarningsRecord(EventSubject.ofIsin(SHARE.isin()), List.of(
                former(day(7, 30), MarketPhase.AFTER_CLOSE, "1.20", "1.31", ReportReactions.Surprise.BETTER, "https://demo.invalid/bericht"),
                former(day(4, 29), MarketPhase.BEFORE_OPEN, "1.10", "1.02", ReportReactions.Surprise.WORSE, "")), "", CLOCK.instant());
        dates.dates.add(report(LocalDate.of(2027, 1, 28), EventStatus.CONFIRMED, figures("1.30", null)));

        List<Event> events = reports().events(query(SHARE, day(1, 5), true));
        assertEquals(2, events.size(), "the next report lies ahead of the chart");
        Event evening = events.getFirst();
        assertEquals("Do 30.07., nach Börsenschluss (ab 22:00 Uhr)", evening.when(), "it reports in New York, whatever its ISIN begins with");
        assertEquals(Instant.parse("2026-07-30T20:00:00Z"), evening.at());
        assertEquals("Quartalszahlen besser als erwartet", evening.title());
        assertEquals("Der Gewinn je Aktie lag mit 1,31 $ über den erwarteten 1,20 $.", evening.text(), "what the price made of it is read from the chart");
        Event morning = events.getLast();
        assertEquals("Mi 29.04., vor Börsenbeginn (bis 15:30 Uhr)", morning.when());
        assertEquals(Instant.parse("2026-04-29T13:30:00Z"), morning.at(), "the opening is the first price that knows it");
        assertEquals("Quartalszahlen schlechter als erwartet", morning.title());

        reports().open(evening, SHARE, null);
        assertEquals("page https://demo.invalid/bericht", opened.last());
        reports().open(morning, SHARE, null);
        assertEquals("company " + SHARE.id(), opened.last(), "without a document the company tells more");
    }

    @Test void theCalendarAndTheFormerReportsMeanTheSameDay() {
        dates.record = new EarningsRecord(EventSubject.ofIsin(SHARE.isin()), List.of(former(day(11, 24), MarketPhase.UNKNOWN, "1.20", "1.31",
                ReportReactions.Surprise.BETTER, "")), "", CLOCK.instant());
        dates.dates.add(report(day(11, 23), EventStatus.CONFIRMED, figures("1.20", "1.31")));
        dates.dates.add(report(day(11, 30), EventStatus.ESTIMATED, figures("1.25", null)));

        List<Event> events = reports().events(query(SHARE, day(11, 20), true));
        assertEquals(1, events.size(), "an estimated day that passed without figures was a guess: " + events);
        assertEquals("Mo 23.11., nach Börsenschluss (ab 22:00 Uhr)", events.getFirst().when(), "the calendar knows the time");
        reports().open(events.getFirst(), SHARE, null);
        assertEquals("calendar 2026-11-23", opened.last());
    }

    @Test void theChartOfAWarrantTellsWhoReports() {
        dates.dates.add(report(day(11, 24), EventStatus.CONFIRMED, figures("1.20", "1.10")));
        assertEquals("Quartalszahlen von Demo Medizin schlechter als erwartet", reports().events(query(WARRANT, day(11, 20), false)).getFirst().title());
        dates.reports = false;
        assertEquals(List.of(), reports().events(query(INDEX, day(11, 20), false)));
        assertEquals("Ein Index veröffentlicht keine Quartalszahlen.", reports().missing(Kind.REPORT, INDEX));
    }

    @Test void formerReportsAreReadForAChartThatStaysAndNeedsThem() {
        reports().events(query(SHARE, day(11, 25), false));
        assertEquals(0, dates.prepared, "a chart of a few days needs the calendar only");
        reports().events(query(SHARE, day(1, 5), true));
        assertEquals(0, dates.prepared, "the user has moved on to another security");
        charts.showing(this, query(SHARE, day(1, 5), true));
        reports().events(query(SHARE, day(1, 5), true));
        reports().events(query(SHARE, day(1, 5), true));
        assertEquals(1, dates.prepared, "asked again only after a while");
    }

    // ── Dividends and analysts ──────────────────────────────────

    @Test void aDividendIsNamedOnceEvenIfTwoSourcesKnowIt() {
        dates.dates.add(date(UpcomingEvent.Type.EX_DIVIDEND, EventKind.EX_DIVIDEND, EventTiming.us(day(9, 10), MarketPhase.UNKNOWN), EventStatus.CONFIRMED, EventDetails.NONE));
        SecurityInformation companies = companies(List.of(new DividendRecord("Q3", day(9, 25), new BigDecimal("0.35"), "USD", new BigDecimal("0.4"), ""),
                new DividendRecord("Q2", day(6, 12), new BigDecimal("0.35"), "USD", new BigDecimal("0.4"), "")), List.of());
        DividendEvents dividends = new DividendEvents(() -> dates, companies, subject, settled, opened, CLOCK);

        List<Event> events = dividends.events(query(SHARE, day(1, 5), true));
        assertEquals(List.of("Do 10.09.", "Fr 12.06."), events.stream().map(Event::when).toList(), "paid some days after the day without it");
        assertEquals("Dividende für Q2: 0,35 $ je Aktie", events.getLast().title());
        assertEquals("Das waren 0,4 % des Kurses.", events.getLast().text());
        assertTrue(dividends.events(query(WARRANT, day(9, 1), true)).getFirst().text().contains("Inhaber des Scheins bekommen sie nicht"));
        assertEquals("Ein Index zahlt keine Dividende.", dividends.missing(Kind.DIVIDEND, INDEX));
        assertEquals("", dividends.missing(Kind.DIVIDEND, WARRANT));
        dividends.open(events.getLast(), SHARE, null);
        assertEquals("company " + SHARE.id(), opened.last());
    }

    @Test void aChangedOpinionStandsOut() {
        SecurityInformation companies = companies(List.of(), List.of(
                new AnalystRating("Demo Research", day(11, 12), AnalystRating.Recommendation.BUY, "Buy", AnalystRating.Recommendation.HOLD,
                        new BigDecimal("120"), "USD", "", null, new BigDecimal("100"), null, LocalTime.of(14, 5), ""),
                new AnalystRating("Demo Bank", day(11, 5), AnalystRating.Recommendation.HOLD, "Hold", null, null, "USD", ""),
                new AnalystRating("Demo Alt", day(3, 5), AnalystRating.Recommendation.HOLD, "Hold", null, null, "USD", "")));
        AnalystEvents analysts = new AnalystEvents(companies, subject, settled, opened, CLOCK);

        List<Event> events = analysts.events(query(SHARE, day(11, 1), true));
        assertEquals(2, events.size(), "what lies before the chart stays away");
        Event changed = events.getFirst();
        assertTrue(changed.strong());
        assertEquals("Do 12.11., 14:05 Uhr", changed.when());
        assertEquals("Vorher: Halten, Kursziel 100,00 $.", changed.text());
        assertFalse(events.getLast().strong());
        assertEquals("Analysten beurteilen nur Aktien.", analysts.missing(Kind.ANALYST, INDEX));
        analysts.open(changed, WARRANT, null);
        assertEquals("analysts " + SHARE.id(), opened.last(), "the opinions are about the share behind the warrant");
    }

    // ── Own purchases and sales ─────────────────────────────────

    private static Execution fill(String order, Instrument instrument, Side side, String pieces, String price, String time) {
        return new Execution(order, instrument.id(), "NYS", null, side, new BigDecimal(pieces), new BigDecimal(price), Instant.parse(time), null);
    }

    @Test void theFillsOfAnOrderAreOnePurchaseAndWarrantsBelongToTheirShare() {
        List<Execution> fills = List.of(fill("7", SHARE, Side.BUY, "30", "100", "2026-11-10T15:00:00Z"), fill("7", SHARE, Side.BUY, "10", "104", "2026-11-10T15:20:00Z"),
                fill("8", SHARE, Side.SELL, "40", "110", "2026-11-20T15:00:00Z"), fill("9", WARRANT, Side.BUY, "500", "0.84", "2026-11-24T15:00:00Z"),
                fill("10", INDEX, Side.BUY, "1", "1", "2026-11-24T15:00:00Z"));
        boolean[] practising = {false};
        TradeEvents trades = new TradeEvents(() -> fills, () -> practising[0], () -> new Links(WARRANT, SHARE), opened, CLOCK);

        Listing venue = new Listing(new ListingId(SHARE.id() + ".NYS"), SHARE.id(), "NYS", "NYSE", "USD", null);
        List<Event> events = trades.events(new Query(SHARE, venue, day(11, 1).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant(), true));
        assertEquals(List.of("K", "V", "K"), events.stream().map(Event::sign).toList());
        assertEquals("Gekauft, 40 Stück zu 101,00 $", events.getFirst().title(), "the average of both fills in the currency of the venue on screen");
        assertEquals("Di 10.11., 16:00 Uhr", events.getFirst().when());
        assertEquals("Verkauft, 40 Stück zu 110,00 $", events.get(1).title());
        assertEquals("Gekauft, 500 Stück zu 0,84", events.getLast().title(), "nobody has told the currency of that venue");
        assertEquals(WARRANT.name(), events.getLast().text());

        practising[0] = true;
        assertEquals("Übungskonto: gekauft, 500 Stück zu 0,84", trades.events(query(WARRANT, day(11, 1), true)).getFirst().title());
        trades.open(events.getFirst(), SHARE, venue);
        assertEquals("orders", opened.last());
    }

    // ── The economy ─────────────────────────────────────────────

    private static CalendarItem item(CalendarItem.Group group, CalendarItem.Size size, String title, String country, EventTiming timing) {
        CalendarEntry entry = new CalendarEntry(title, EventKind.ECONOMIC_RELEASE, EventSubject.country(country), timing, EventStatus.CONFIRMED, null, "", List.of(), "",
                "", EventDetails.NONE, timing, null, 0, Instant.parse("2026-01-01T00:00:00Z"));
        return new CalendarItem(title, group, GermanMoment.of(timing).orElseThrow(), title, size, 0, null, List.of(entry), null, country);
    }

    @Test void whatMovesThePriceForMinutesStaysAwayFromAChartOfMonths() {
        List<CalendarItem> items = List.of(
                item(CalendarItem.Group.ECONOMY, CalendarItem.Size.LARGE, "US-Inflation", EventCountries.USA, EventTiming.at(TODAY, LocalTime.of(8, 30), MarketSession.NEW_YORK)),
                item(CalendarItem.Group.ECONOMY, CalendarItem.Size.LARGE, "Inflation Deutschland", EventCountries.GERMANY, EventTiming.at(TODAY, LocalTime.of(14, 0), MarketSession.BERLIN)),
                item(CalendarItem.Group.ECONOMY, CalendarItem.Size.SMALL, "Kleines aus den USA", EventCountries.USA, EventTiming.at(TODAY, LocalTime.of(10, 0), MarketSession.NEW_YORK)),
                item(CalendarItem.Group.CENTRAL_BANK, CalendarItem.Size.LARGE, "Zinsentscheid der Fed", EventCountries.USA, EventTiming.at(day(10, 28), LocalTime.of(14, 0), MarketSession.NEW_YORK)));
        EconomyEvents economy = new EconomyEvents(() -> new CalendarReader() {
            @Override public List<CalendarItem> between(LocalDate from, LocalDate to) {
                return items.stream().filter(item -> !item.day().isBefore(from) && !item.day().isAfter(to)).toList();
            }

            @Override public List<OwnValue> own() {
                return List.of();
            }
        }, subject, opened, CLOCK);

        assertEquals(List.of("US-Inflation"), titles(economy.events(query(SHARE, TODAY, false))), "a share in dollars follows the USA");
        assertEquals(List.of("US-Inflation", "Inflation Deutschland"), titles(economy.events(query(INDEX, TODAY, false))));
        assertEquals(List.of(), titles(economy.events(query(SHARE, day(9, 2), true))), "months of a single share");
        assertEquals(List.of("Zinsentscheid der Fed"), titles(economy.events(query(INDEX, day(9, 2), true))));
        Event inflation = economy.events(query(SHARE, TODAY, false)).getFirst();
        assertEquals("Mi 02.12., 14:30 Uhr", inflation.when());
        economy.open(inflation, SHARE, null);
        assertEquals("calendar 2026-12-02", opened.last());
    }

    // ── News ────────────────────────────────────────────────────

    private static final Instrument PHARMA = new Instrument("US000DEMO018", "Sample Pharma Inc.", "", "USD", "US000DEMO018", "", null, List.of(), "", "Aktie");

    private static NewsDesk desk(List<NewsHeadline> headlines, PublicNews pages) {
        Companies companies = new Companies(List.of(new String[] {SHARE.isin(), SHARE.name(), "pharma", "US", "US", "1", "Demo Medizin"},
                new String[] {PHARMA.isin(), PHARMA.name(), "pharma", "US", "US", "1", "Sample Pharma"}), Industries.bundled());
        LiveNews feed = new LiveNews(() -> headlines);
        return new NewsDesk(() -> feed, () -> null, new HeadlineReader(WorldTopics.bundled(), HeadlinePlaces.bundled(), companies), id -> id, NewsArchive.none(),
                new NewsLook(NewsLook.Store.inMemory(new NewsLook.State(null, null, Set.of()))), Map::of, NewsInGerman::none, CLOCK, EventTime.ZONE).with(pages).start();
    }

    private NewsEvents news(NewsDesk desk) {
        return news(desk, NewsInGerman.none());
    }

    private NewsEvents news(NewsDesk desk, NewsInGerman german) {
        return new NewsEvents(() -> desk, german, subject, charted -> {
            Instrument about = subject.of(charted);
            return new Focus(about.id(), about.isin(), about.isIndex() ? "Demo-Index" : "", about.isIndex() ? "DE" : "", Set.of(), about.name());
        }, settled, opened, CLOCK);
    }

    private static NewsHeadline headline(String id, String title, String time, String... tags) {
        return new NewsHeadline(id, Instant.parse(time), title, "Agentur", List.of(tags), List.of());
    }

    @Test void onlyWhatIsAboutTheShareItselfStandsInItsChartAndOverWeeksOnlyWhatMatters() throws Exception {
        try (NewsDesk desk = desk(List.of(headline("n1", "Demo Medizin hebt die Jahresprognose an", "2026-12-02T08:05:00Z", SHARE.id()),
                headline("n2", "Demo Medizin lädt zum Tag der offenen Tür", "2026-12-01T10:00:00Z", SHARE.id()),
                headline("n3", "Sample Pharma hebt die Jahresprognose an, auch Demo Medizin gefragt", "2026-12-01T12:00:00Z", PHARMA.id(), SHARE.id(), "A", "B", "C", "D"),
                headline("n4", "Demo-Index eröffnet wenig verändert", "2026-12-01T08:00:00Z")), PublicNews.none())) {
            NewsEvents news = news(desk);
            await(() -> !desk.board().loading() && desk.board().stories().size() >= 4);

            List<Event> days = news.events(query(SHARE, day(12, 1), false));
            assertTrue(titles(days).containsAll(List.of("Demo Medizin hebt die Jahresprognose an", "Demo Medizin lädt zum Tag der offenen Tür")), "" + days);
            Event outlook = days.getFirst();
            assertEquals("Mi 02.12., 9:05 Uhr · Agentur", outlook.when());
            assertTrue(outlook.strong(), "a forecast moves the price");
            assertFalse(days.stream().filter(event -> event.title().contains("offenen Tür")).findFirst().orElseThrow().strong());
            assertEquals(titles(days), titles(news.events(query(WARRANT, day(12, 1), false))), "the warrant has the news of its share");

            assertFalse(titles(news.events(query(SHARE, day(11, 1), true))).contains("Demo Medizin lädt zum Tag der offenen Tür"), "weeks show only what matters");
            assertEquals(List.of(), titles(news.events(query(INDEX, day(12, 1), false))), "the daily remark on the index is no event");
            news.open(outlook, SHARE, null);
            assertEquals("article n1", opened.last());
        }
        assertEquals("Es sind gerade keine Nachrichten da.", news(null).missing(Kind.NEWS, SHARE));
    }

    @Test void aForeignHeadlineIsReadInGermanAsSoonAsThatIsKnown() throws Exception {
        String english = "Update 1: Demo Medizin raises full-year outlook", german = "Demo Medizin hebt den Ausblick für das Jahr an";
        List<String> questions = new java.util.concurrent.CopyOnWriteArrayList<>();
        NewsInGerman translations = new NewsInGerman(() -> {
            questions.add("model");
            return null;
        }, NewsInGerman.Store.none(), CLOCK);
        NewsHeadline foreign = new NewsHeadline("n1", Instant.parse("2026-12-02T08:05:00Z"), english, "Wire", List.of(SHARE.id()), List.of());
        try (NewsDesk desk = desk(List.of(foreign), PublicNews.none()); translations) {
            await(() -> desk.board().stories().size() == 1);
            NewsEvents news = news(desk, translations);
            Event event = news.events(query(SHARE, TODAY, false)).getFirst();
            assertTrue(event.title().startsWith("Demo Medizin raises"), event.title());
            assertEquals(List.of(), questions, "a mark alone costs nothing");
            news.looked(event);
            await(() -> !questions.isEmpty());
        }
        NewsInGerman.Store known = new NewsInGerman.Store() {
            @Override public boolean on() { return true; }
            @Override public void on(boolean wanted) { }
            @Override public NewsInGerman.Texts load() {
                return new NewsInGerman.Texts(Map.of(english, new NewsInGerman.Kept(german, CLOCK.instant())), Map.of());
            }
            @Override public void save(NewsInGerman.Texts texts) { }
        };
        try (NewsDesk desk = desk(List.of(foreign), PublicNews.none()); NewsInGerman later = new NewsInGerman(() -> null, known, CLOCK)) {
            await(() -> desk.board().stories().size() == 1);
            assertEquals(german, news(desk, later).events(query(SHARE, TODAY, false)).getFirst().title());
        }
    }

    @Test void aLongerChartAsksForAFewOlderPages() throws Exception {
        List<Integer> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        PublicNews pages = new PublicNews() {
            @Override public Page about(String isin, Kind kind, int page) {
                asked.add(page);
                Instant time = CLOCK.instant().minus(Duration.ofDays(3 + 7L * page));
                return new Page(List.of(new Headline("p" + page, "Sample Pharma hebt die Jahresprognose an, Teil " + page, time, "https://demo.invalid/" + page)), true);
            }

            @Override public Optional<Listing> next(boolean everything) {
                return Optional.empty();
            }
        };
        try (NewsDesk desk = desk(List.of(), pages)) {
            NewsEvents news = news(desk);
            Query months = query(PHARMA, day(9, 1), true);
            charts.showing(this, months);
            await(() -> news.events(months).size() == 3);
            for (int again = 0; again < 5; again++) {
                news.events(months);
                Thread.sleep(30);
            }
            assertEquals(List.of(0, 1, 2), asked, "sparing with a public page");
        }
    }

    private static void await(java.util.function.BooleanSupplier check) throws InterruptedException {
        for (int tries = 0; tries < 250; tries++) {
            if (check.getAsBoolean()) return;
            Thread.sleep(40);
        }
        throw new AssertionError("not reached");
    }

    private static List<String> titles(List<Event> events) {
        return events.stream().map(Event::title).toList();
    }

    // ── Stand-ins ───────────────────────────────────────────────

    private static SecurityInformation companies(List<DividendRecord> dividends, List<AnalystRating> ratings) {
        SecurityFundamentals figures = new SecurityFundamentals(SHARE.isin(), "", SHARE.name(), CLOCK.instant(), "Demo", "", DataAvailability.AVAILABLE, false, null,
                List.of(), dividends, "");
        AnalystOpinions opinions = new AnalystOpinions(SHARE.isin(), SHARE.name(), CLOCK.instant(), "Demo", "", DataAvailability.AVAILABLE, false, null, ratings, "");
        SecurityInfoStore store = new SecurityInfoStore() {
            @Override public Optional<SecurityFundamentals> latestFundamentals(String isin) { return Optional.of(figures).filter(known -> known.isin().equals(isin)); }
            @Override public List<SecurityFundamentals> fundamentalsHistory(String isin) { return List.of(); }
            @Override public void appendFundamentals(SecurityFundamentals snapshot) { }
            @Override public Optional<AnalystOpinions> latestAnalysts(String isin) { return Optional.of(opinions).filter(known -> known.isin().equals(isin)); }
            @Override public List<AnalystOpinions> analystHistory(String isin) { return List.of(); }
            @Override public void appendAnalysts(AnalystOpinions snapshot) { }
        };
        SecurityInfoPort nobody = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) { throw new IllegalStateException("nothing is read here"); }
            @Override public AnalystOpinions collectAnalysts(String isin) { throw new IllegalStateException("nothing is read here"); }
        };
        return new SecurityInformation(nobody, store, () -> Duration.ofDays(3000));
    }

    private static final class Dates implements UpcomingEvents {
        final List<UpcomingEvent> dates = new ArrayList<>();
        EarningsRecord record;
        boolean reports = true;
        int prepared;

        @Override public List<UpcomingEvent> between(Instrument instrument, LocalDate from, LocalDate to) {
            return dates.stream().filter(date -> !date.day().isBefore(from) && !date.day().isAfter(to)).toList();
        }

        @Override public Optional<UpcomingEvent> nextReport(Instrument instrument) { return Optional.empty(); }
        @Override public boolean reportsKnown(Instrument instrument, LocalDate to) { return true; }
        @Override public boolean reports(Instrument instrument) { return reports; }
        @Override public List<UpcomingEvent> market(LocalDate from, LocalDate to) { return List.of(); }
        @Override public void prepare(Instrument instrument) { prepared++; }
        @Override public Optional<EarningsRecord> history(Instrument instrument) { return Optional.ofNullable(record); }
        @Override public AutoCloseable onChange(Runnable listener) { return () -> { }; }
    }

    /** One warrant and the share behind it. */
    private record Links(Instrument product, Instrument underlying) implements ProductLinks {
        @Override public ProductLink find(Instrument instrument) {
            return !instrument.id().equals(product.id()) ? ProductLink.itself(instrument) : new ProductLink(product, ProductLink.State.KNOWN, Optional.of(underlying),
                    Optional.empty(), List.of(), Optional.empty(), Optional.empty(), false, Optional.empty());
        }

        @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
        @Override public void choose(Instrument product, Instrument underlying) { }
        @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
    }

    private static final class Opened implements Opening {
        private final List<String> windows = new ArrayList<>();

        String last() {
            return windows.isEmpty() ? "" : windows.getLast();
        }

        @Override public void calendar(UpcomingEvent date) { windows.add("calendar " + date.day()); }
        @Override public void company(Instrument instrument) { windows.add("company " + instrument.id()); }
        @Override public void analysts(Instrument instrument) { windows.add("analysts " + instrument.id()); }
        @Override public void article(String storyId) { windows.add("article " + storyId); }
        @Override public void orders() { windows.add("orders"); }
        @Override public void page(String address) { windows.add("page " + address); }
    }
}
