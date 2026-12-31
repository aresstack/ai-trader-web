package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.briefing.daily.DailyAuthor;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import com.aresstack.aitrader.domain.briefing.daily.WatchPoint;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Invented markets, companies and headlines around a Tuesday in March 2026. */
final class DailyFixtures {
    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    static final LocalDate TUESDAY = LocalDate.of(2026, 3, 3);
    static final LocalDate MONDAY = TUESDAY.minusDays(1);
    static final HeadlinePlaces PLACES = HeadlinePlaces.bundled();

    private DailyFixtures() {
    }

    static Instant at(LocalDate day, int hour, int minute) {
        return LocalDateTime.of(day, LocalTime.of(hour, minute)).atZone(BERLIN).toInstant();
    }

    static DailyInputs.Market market(String country, String name, LocalDate session, boolean running, String level, double percent, double week) {
        return new DailyInputs.Market(country, name, "", session, running, new BigDecimal(level), percent, week, null, "comdirect", at(session, 17, 35));
    }

    /** The same index with what banks quote for it before it opens. */
    static DailyInputs.Market ahead(DailyInputs.Market market, String level, double percent, Instant at) {
        return new DailyInputs.Market(market.country(), market.name(), market.isin(), market.session(), market.running(), market.level(), market.percent(), market.week(),
                new DailyInputs.Ahead(new BigDecimal(level), percent, "Société Générale", at), market.source(), market.at());
    }

    static List<DailyInputs.Market> morningMarkets() {
        return List.of(market("US", "S&P 500", MONDAY, false, "5812.4", -0.62, 0.8), market("US", "Nasdaq 100", MONDAY, false, "20418.9", -1.13, 1.4),
                market("DE", "DAX", MONDAY, false, "24318.2", 0.34, -0.9), market("EU", "Euro Stoxx 50", MONDAY, false, "5402.1", 0.21, -0.4),
                market("JP", "Nikkei 225", TUESDAY, true, "38211", -0.84, 0.3), market("HK", "Hang Seng", TUESDAY, true, "19877", -1.32, -2.1));
    }

    static DailyInputs.Value share(String key, String name, String isin, String symbol, String country, boolean held, String price, String currency,
                                   double percent, double week, Double usual, String low, DailyInputs.Cause... causes) {
        return new DailyInputs.Value(key, name, isin, symbol, country, held, new BigDecimal(price), currency, MONDAY, false, false, percent, week, usual,
                low == null ? null : new BigDecimal(low), List.of(causes), null, null, "", "comdirect", at(MONDAY, 22, 0));
    }

    static DailyInputs.Value industrie() {
        return share("i1", "Demo Industrie AG", "DE000DEMO018", "DMI", "DE", true, "128.40", "EUR", -4.21, -6.3, 1.4, "126.10",
                new DailyInputs.Cause("Demo Industrie senkt die Prognose für das laufende Jahr", true, "Demo-Agentur", "https://example.org/1", at(MONDAY, 9, 12)));
    }

    static DailyInputs.Value chips() {
        return share("i2", "Demo Halbleiter SE", "DE000DEMO026", "DEMOB", "US", false, "212.75", "USD", 3.4, 5.2, 1.9, "140.00",
                new DailyInputs.Cause("Demo Halbleiter shares rise after results beat estimates", true, "Demo Wire", "", at(MONDAY, 22, 20)));
    }

    /** A held warrant or knock-out on a share, a tenth of it for one piece, bought at 0.60. */
    static DailyInputs.Value warrant(DailyInputs.Value under, int days, String barrier) {
        Instrument on = new Instrument(under.key(), under.name(), "", under.currency(), under.isin(), "", BigDecimal.ONE, List.of(), under.symbol(), "Aktie");
        Instrument warrant = new Instrument("w1", "DEMO Call 135 17.04.26", "", "EUR", "DE000DEMOW11", "", BigDecimal.ONE, List.of(), "", "Optionsschein");
        DerivativeTerms terms = new DerivativeTerms(new InstrumentRef("w1", "", "", ""), barrier == null ? ProductType.CLASSIC_CALL : ProductType.TURBO_LONG, Optional.empty(), under.currency(), "EUR",
                new BigDecimal(barrier == null ? "135.00" : barrier), null, barrier == null ? null : new BigDecimal(barrier), new BigDecimal("0.1"), TUESDAY.plusDays(days), TUESDAY.plusDays(days + 7L), null,
                false, false, "Demo Bank", Set.of(), "Demo", at(MONDAY, 9, 0));
        ProductLink link = ProductLink.searching(warrant).withTerms(terms, Optional.empty(), at(MONDAY, 9, 0)).to(on, Optional.empty());
        ProductSituation situation = new ProductSituation(link, new Holding(new BigDecimal("300"), Optional.of(new BigDecimal("0.60"))),
                new ProductSituation.Prices(new BigDecimal("0.42"), new BigDecimal("0.43"), under.price(), null), curve(terms, under.price().doubleValue(), days), "", TUESDAY);
        return new DailyInputs.Value("w1", "DEMO Call 135 17.04.26", "DE000DEMOW11", "", "DE", true, new BigDecimal("0.42"), "EUR", MONDAY, false, false, -18.5, -31.0, null, null, List.of(),
                situation, under, "", "comdirect", at(MONDAY, 21, 59));
    }

    /** The payout plus 0.42 of time value that fades evenly. */
    private static ProductCurve curve(DerivativeTerms terms, double start, int days) {
        return new ProductCurve() {
            @Override public DerivativeTerms terms() { return terms; }
            @Override public double start() { return start; }
            @Override public double price() { return 0.425; }
            @Override public double spread() { return 0.01; }
            @Override public OptionalInt days() { return OptionalInt.of(days); }
            @Override public OptionalDouble volatility() { return OptionalDouble.empty(); }
            @Override public boolean volatilityFitted() { return false; }
            @Override public double worth(double underlying, int day, double shift, boolean touched) {
                return Math.max(0, underlying - terms.strike().doubleValue()) / 10 + 0.42 * Math.max(0, 1 - day / (double) days);
            }
        };
    }

    static DailyInputs.Headline headline(String id, LocalDate day, int hour, String text, boolean german, String source) {
        return new DailyInputs.Headline(id, at(day, hour, 10), text, german, source, "https://example.org/" + id);
    }

    static DailyInputs.Effect effect(String who, String isin, boolean helps, boolean guess, String reason, String source) {
        return new DailyInputs.Effect(who, isin, helps, guess, reason, source, source.isEmpty() ? "" : "https://example.org/quelle");
    }

    /** A trade dispute that reaches one of the own shares, and a central bank nobody can read yet. */
    static DailyInputs.World world() {
        String machines = "Teurere Einfuhr trifft Hersteller, die viel in die USA liefern.";
        return new DailyInputs.World(41, List.of(
                new DailyInputs.Affair("handelsstreit@CN", "Handelsstreit zwischen den USA und China", 5, null, "Neue Zölle und Gegenzölle", true,
                        List.of(headline("n1", TUESDAY, 6, "USA drohen China mit neuen Zöllen auf Maschinen", true, "Demo-Agentur"),
                                headline("n2", TUESDAY, 5, "China says it will answer new tariffs", false, "Demo Wire")),
                        List.of(effect("Maschinenbau außerhalb der USA", "", false, false, machines, "Demo-Institut: Handel (2026)"),
                                effect("Stahl aus den USA", "", true, true, "Billiger Stahl aus dem Ausland fällt weg.", "")),
                        List.of(effect("Demo Industrie AG", "DE000DEMO018", false, false, machines, "Demo-Institut: Handel (2026)"),
                                effect("Demo Autobau AG", "DE000DEMO042", false, true, "Autos werden in China teurer.", ""))),
                new DailyInputs.Affair("ezb", "Zinspolitik der EZB", 1, null, "Zinsen sinken", false, List.of(headline("n4", MONDAY, 20, "Bundesbank sieht wenig Spielraum für niedrigere Zinsen", true, "Demo-Agentur")),
                        List.of(effect("Banken aus dem Euroraum", "", false, false, "Kredite werden schneller billiger als Einlagen.", "Demo-Aufsicht (2026)")), List.of())));
    }

    static CalendarEntry entry(String id, EventKind kind, EventSubject subject, EventTiming timing, EventDetails details) {
        EventSource source = new EventSource("Demo", "", at(MONDAY, 8, 0));
        return new CalendarEntry(id, kind, subject, timing, EventStatus.CONFIRMED, source, "", List.of(source), "", "", details, timing, null, 0, at(MONDAY, 8, 0));
    }

    static CalendarEntry prices(LocalDate day, String actual) {
        return entry("cpi", EventKind.ECONOMIC_RELEASE, EventSubject.country("US"), EventTiming.at(day, LocalTime.of(8, 30), MarketSession.NEW_YORK),
                new EventDetails.Economic("CPI YoY", new EventDetails.Reading(new BigDecimal("3.0"), "%", "Jan"), new EventDetails.Reading(new BigDecimal("3.1"), "%", "Feb"),
                        actual == null ? null : new EventDetails.Reading(new BigDecimal(actual), "%", "Feb")));
    }

    static CalendarEntry results(LocalDate day, String actual) {
        return results(day, MarketPhase.AFTER_CLOSE, actual);
    }

    static CalendarEntry results(LocalDate day, MarketPhase phase, String actual) {
        return entry("eb", EventKind.EARNINGS_RELEASE, EventSubject.company("DEMOB", "", "Demo Halbleiter SE").withMarketCap(new BigDecimal("96500000000"), "USD"),
                EventTiming.us(day, phase), new EventDetails.Earnings(new BigDecimal("3.10"), actual == null ? null : new BigDecimal(actual), null, null, "USD"));
    }

    /** The dates the way the calendar gives them, with the usual jump of the one company that reports. */
    static List<DailyInputs.Appointment> appointments(CalendarEntry... entries) {
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(List.of(entries)).stream()
                .map(item -> new DailyInputs.Appointment(item, item.entry().subject().symbol().equals("DEMOB") ? 6.2 : null)).toList();
    }

    static List<DailyInputs.Appointment> dates(LocalDate day) {
        return appointments(prices(day, null), results(day, null),
                entry("eg", EventKind.EARNINGS_RELEASE, EventSubject.company("DEMOX", "", "Demo Großkonzern Inc.").withMarketCap(new BigDecimal("812000000000"), "USD"),
                        EventTiming.us(day, MarketPhase.BEFORE_OPEN), EventDetails.NONE),
                ifo(day));
    }

    /** A figure whose last reading is known and nobody's expectation. */
    static CalendarEntry ifo(LocalDate day) {
        return entry("ifo", EventKind.ECONOMIC_RELEASE, EventSubject.country("DE"), EventTiming.at(day, LocalTime.of(10, 0), MarketSession.BERLIN),
                new EventDetails.Economic("ifo Geschäftsklimaindex", new EventDetails.Reading(new BigDecimal("88.4"), "Punkte", ""), null, null));
    }

    static List<DailyInputs.Rate> rates() {
        return List.of(new DailyInputs.Rate("UST10Y", "US-Staatsanleihen 10 Jahre", 4.12, 4.07, 4.21, MONDAY, "US-Finanzministerium"),
                new DailyInputs.Rate(DailyInputs.Rate.EURO_DOLLAR, "Euro in Dollar", 1.0842, 1.0801, 1.0910, MONDAY, "comdirect"));
    }

    static List<DailyInputs.Value> values() {
        List<DailyInputs.Value> values = new ArrayList<>(List.of(industrie(), chips(), warrant(industrie(), 45, null)));
        values.add(share("i3", "Demo Getränke Co.", "US000DEMO034", "DEMOE", "US", false, "61.20", "USD", 0.4, 1.1, 0.9, "50.00"));
        values.add(share("i4", "Demo Autobau AG", "DE000DEMO042", "DMA", "DE", false, "58.10", "EUR", -1.2, 0.3, 1.6, "50.00"));
        return values;
    }

    static DailyInputs morning() {
        return new DailyInputs(DailyKind.MORNING, at(TUESDAY, 7, 30), BERLIN, morningMarkets(), rates(), values(), null, world(), dates(TUESDAY), List.of(), List.of());
    }

    static DailyInputs evening() {
        List<DailyInputs.Market> markets = List.of(market("US", "S&P 500", TUESDAY, false, "5849.1", 0.63, 1.4), market("US", "Nasdaq 100", TUESDAY, false, "20461", 0.21, 1.6),
                market("DE", "DAX", TUESDAY, false, "24101.5", -0.89, -1.8));
        DailyInputs.Value industrie = new DailyInputs.Value("i1", "Demo Industrie AG", "DE000DEMO018", "DMI", "DE", true, new BigDecimal("130.10"), "EUR", TUESDAY,
                false, false, 1.32, -5.0, 1.4, new BigDecimal("126.10"), List.of(), null, null, "", "comdirect", at(TUESDAY, 22, 0));
        List<DailyInputs.Value> values = List.of(industrie, chips(), warrant(industrie, 45, null));
        return new DailyInputs(DailyKind.EVENING, at(TUESDAY, 22, 15), BERLIN, markets, rates(), values, new DailyInputs.Depot(false, TUESDAY, 0.8, new BigDecimal("96.40"), "EUR", List.of()), world(),
                appointments(prices(TUESDAY, "3.3"), results(TUESDAY, null), ifo(TUESDAY.plusDays(1))),
                List.of(new DailyInputs.Idea("Demo Versand AG", DailyInputs.Idea.State.TARGET, "Die Idee zu Demo Versand hat ihr Ziel bei 44,00 € erreicht, mit 8,2 % Gewinn.")), List.of());
    }

    /** Three o'clock on Tuesday: the American shares trade in Germany already, Frankfurt is open. */
    static DailyInputs beforeNewYork() {
        List<DailyInputs.Market> markets = List.of(market("US", "S&P 500", MONDAY, false, "5812.4", -0.62, 0.8), market("US", "Nasdaq 100", MONDAY, false, "20418.9", -1.13, 1.4),
                market("DE", "DAX", TUESDAY, true, "24201.7", -0.48, -1.4), market("EU", "Euro Stoxx 50", TUESDAY, true, "5391.4", -0.2, -0.6),
                market("JP", "Nikkei 225", TUESDAY, false, "38011", -1.36, -0.2));
        DailyInputs.Value chips = chips();
        DailyInputs.Value early = new DailyInputs.Value(chips.key(), chips.name(), chips.isin(), chips.symbol(), "US", false, new BigDecimal("190.20"), "EUR", TUESDAY, true, true,
                2.6, 6.1, 1.9, null, chips.causes(), null, null, "", "comdirect", at(TUESDAY, 14, 58));
        DailyInputs.Value drinks = new DailyInputs.Value("i3", "Demo Getränke Co.", "US000DEMO034", "DEMOE", "US", false, new BigDecimal("56.40"), "EUR", TUESDAY, true, true,
                0.0, 1.1, 0.9, null, List.of(), null, null, "", "comdirect", at(TUESDAY, 14, 58));
        DailyInputs.Value knockOut = warrant(early, 210, "181.00");
        return new DailyInputs(DailyKind.BEFORE_NEW_YORK, at(TUESDAY, 15, 0), BERLIN, markets, rates(), List.of(early, drinks, industrie(), knockOut), null, world(), dates(TUESDAY),
                List.of(new DailyInputs.Idea("Demo Versand AG", DailyInputs.Idea.State.NEW, "Neu bei den Ideen: Demo Versand mit einem Ziel bei 48,00 € und einem Stopp bei 40,00 €.")), List.of());
    }

    /** The same data read for another report at another moment. */
    static DailyInputs read(DailyInputs in, DailyKind kind, Instant now) {
        return new DailyInputs(kind, now, in.zone(), in.markets(), in.rates(), in.values(), in.depot(), in.world(), in.dates(), in.ideas(), in.gaps());
    }

    static DailyInputs with(DailyInputs in, List<DailyInputs.Value> values) {
        return new DailyInputs(in.kind(), in.now(), in.zone(), in.markets(), in.rates(), values, in.depot(), in.world(), in.dates(), in.ideas(), in.gaps());
    }

    static DailyInputs withMarkets(DailyInputs in, List<DailyInputs.Market> markets) {
        return new DailyInputs(in.kind(), in.now(), in.zone(), markets, in.rates(), in.values(), in.depot(), in.world(), in.dates(), in.ideas(), in.gaps());
    }

    static DailyInputs withDates(DailyInputs in, List<DailyInputs.Appointment> dates) {
        return new DailyInputs(in.kind(), in.now(), in.zone(), in.markets(), in.rates(), in.values(), in.depot(), in.world(), dates, in.ideas(), in.gaps());
    }

    static DailyInputs withWorld(DailyInputs in, DailyInputs.World world) {
        return new DailyInputs(in.kind(), in.now(), in.zone(), in.markets(), in.rates(), in.values(), in.depot(), world, in.dates(), in.ideas(), in.gaps());
    }

    static DailyInputs.Value renamed(DailyInputs.Value value, String key, String name) {
        return new DailyInputs.Value(key, name, "", value.symbol(), value.country(), value.held(), value.price(), value.currency(), value.session(), value.running(), value.early(),
                value.percent(), value.week(), value.usual(), value.low(), value.causes(), value.product(), value.underlying(), value.advice(), value.source(), value.at());
    }

    static DailyInputs.Value traded(DailyInputs.Value value, LocalDate session) {
        return new DailyInputs.Value(value.key(), value.name(), value.isin(), value.symbol(), value.country(), value.held(), value.price(), value.currency(), session, value.running(), value.early(),
                value.percent(), value.week(), value.usual(), value.low(), value.causes(), value.product(), value.underlying(), value.advice(), value.source(), value.at());
    }

    static final LocalDate SATURDAY = TUESDAY.plusDays(4);

    static DailyInputs week() {
        List<DailyInputs.Market> markets = List.of(market("US", "S&P 500", SATURDAY.minusDays(1), false, "5866.3", 0.21, 1.4), market("US", "Nasdaq 100", SATURDAY.minusDays(1), false, "20702", 0.33, 2.1),
                market("DE", "DAX", SATURDAY.minusDays(1), false, "24012.8", -0.4, -1.7), market("JP", "Nikkei 225", SATURDAY.minusDays(1), false, "38590", 0.7, 1.0));
        LocalDate wednesday = SATURDAY.plusDays(4);
        // The calendar still holds the days that have passed.
        List<DailyInputs.Appointment> dates = new ArrayList<>(appointments(ifo(TUESDAY.plusDays(1))));
        dates.addAll(dates(wednesday));
        return new DailyInputs(DailyKind.WEEK, at(SATURDAY, 10, 0), BERLIN, markets, rates(), values(), null, world(), dates,
                List.of(new DailyInputs.Idea("Demo Versand AG", DailyInputs.Idea.State.TARGET, "Die Idee zu Demo Versand hat ihr Ziel bei 44,00 € erreicht, mit 8,2 % Gewinn."),
                        new DailyInputs.Idea("Demo Reederei AG", DailyInputs.Idea.State.STOP, "Die Idee zu Demo Reederei endete am Stopp bei 12,10 €, mit 3,1 % Verlust.")), List.of());
    }

    static DailyDraft draft(DailyInputs in) {
        return draft(in, List.of(), List.of());
    }

    /** The program's report. What it says itself has to pass the check it holds a language model to, or right sentences would be lost there. */
    static DailyDraft draft(DailyInputs in, List<WatchPoint> due, List<WatchOutcome> settled) {
        DailyDraft draft = DailyDraft.of(in, due, settled);
        SentenceCheck check = new SentenceCheck(draft.facts(), DatePart.FIGURES, in.today(), PLACES::countries);
        for (DailyPart part : draft.parts()) {
            String cited = part.sentences().stream().map(sentence -> sentence.facts().isEmpty() ? sentence.text() : sentence.text() + " [" + String.join(", ", sentence.facts()) + "]").collect(Collectors.joining(" "));
            assertEquals(List.of(), check.part(cited).dropped(), () -> in.kind() + ", " + part.section());
        }
        return draft;
    }

    /** The report as it is kept when nobody words it. */
    static DailyReport report(DailyInputs in) {
        DailyDraft draft = draft(in);
        return new DailyReport("r1", in.kind(), in.today(), in.now(), draft.parts(), draft.facts(), draft.points(), draft.outcomes(), DailyAuthor.program(), in.gaps());
    }

    static String text(DailyDraft draft) {
        StringBuilder text = new StringBuilder();
        draft.parts().forEach(part -> text.append(part.section().title(draft.kind())).append('\n').append(part.text()).append("\n\n"));
        return DailyText.plain(text.toString());
    }
}
