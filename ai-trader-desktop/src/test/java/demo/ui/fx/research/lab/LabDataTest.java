package demo.ui.fx.research.lab;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.adapter.demo.app.DemoInsiderTrades;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.python.PythonTools;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.informer.JsonSecurityInfoStore;
import demo.ui.fx.research.screener.DemoMarkets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LabDataTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);
    private static final String BANK = DemoCompanies.all().stream().filter(company -> company.instrument().name().contains("Bank")).findFirst().orElseThrow().isin();

    @TempDir Path home;
    private DemoLab lab;

    @BeforeEach void openTheLab() {
        lab = new DemoLab(home);
    }

    @Test void dailyPricesComeFromTheSharedStoreWithWhatHoldsForAll() {
        PythonFrame frame = lab.data.answer("prices", Map.of("name", "Demo Bank", "days", 90, "period", "1d"));
        assertEquals(List.of("time", "open", "high", "low", "close", "volume"), List.copyOf(frame.columns().keySet()));
        assertEquals(List.of(BANK), lab.prices.asked);
        assertTrue(frame.rows() > 55 && frame.rows() < 70, frame.rows() + " trading days in 90 days");
        List<?> days = frame.columns().get("time");
        assertFalse(((LocalDate) days.get(0)).isBefore(TODAY.minusDays(90)));
        assertEquals(TODAY, days.get(days.size() - 1));
        assertEquals("Demo Bank AG", frame.about().get("name"));
        assertEquals(BANK, frame.about().get("isin"));
        assertEquals("EUR", frame.about().get("currency"));
        assertEquals(false, frame.about().get("last_finished"), "Xetra still trades");
        assertTrue(frame.origin().startsWith("Demo Bank AG (" + BANK + "): Tageskurse ") && frame.origin().endsWith("bis 04.03.2026"), frame.origin());
    }

    @Test void shortCandlesReachBackAsFarAsTheirSourceDoes() {
        PythonFrame frame = lab.data.answer("prices", Map.of("name", BANK, "days", 365, "period", "15m"));
        assertTrue(frame.columns().get("time").stream().allMatch(LocalDateTime.class::isInstance));
        assertEquals(TODAY.minusDays(7), lab.requests.get(0).startDate(), "a quarter of an hour: seven days, not a year");
        lab.data.answer("prices", Map.of("name", BANK, "days", 365, "period", "1m"));
        assertEquals(TODAY, lab.requests.get(1).startDate());
        lab.data.answer("prices", Map.of("name", BANK, "days", 2, "period", "1h"));
        assertEquals(TODAY.minusDays(2), lab.requests.get(2).startDate());
        assertTrue(lab.prices.asked.isEmpty());
        assertThrows(PythonData.Missing.class, () -> lab.data.answer("prices", Map.of("name", BANK, "period", "2h")));
    }

    @Test void shortCandlesBeginWhereTheScriptWantedThemTo() {
        PythonFrame frame = lab.data.answer("prices", Map.of("name", BANK, "days", 1, "period", "5m"));
        assertFalse(((LocalDateTime) frame.columns().get("time").getFirst()).isBefore(TODAY.minusDays(1).atStartOfDay()), frame.origin());
    }

    /** The user reads the tables of a script that did not rename anything. */
    @Test void everyColumnHasAGermanName() {
        lab.services.provide(Evidence.class, new DemoEvidence(BANK, TODAY));
        lab.services.provide(InsiderTrades.class, new InsiderTrades(new DemoInsiderTrades(DemoLab.CLOCK), null, DemoInsiderTrades.symbols(), DemoLab.CLOCK, null));
        Map<String, Map<String, Object>> questions = new LinkedHashMap<>();
        questions.put("search", Map.of("text", "Demo"));
        questions.put("members", Map.of("index", "Demo-Index 12"));
        questions.put("prices", Map.of("name", BANK));
        questions.put("patterns", Map.of("name", BANK));
        questions.put("track_record", Map.of("market", "de", "trend", "", "phase", ""));
        questions.put("signals", Map.of("where", "de"));
        questions.put("fundamentals", Map.of("name", BANK));
        questions.put("dividends", Map.of("name", BANK));
        questions.put("analysts", Map.of("name", BANK));
        questions.put("insiders", Map.of("name", BANK));
        lab.services.provide(UpcomingEvents.class, new Reports());
        questions.put("earnings", Map.of("name", BANK));
        lab.readNews();
        questions.put("news", Map.of("days", 30));
        lab.calculateProducts();
        questions.put("product", Map.of("name", "DEMO01"));
        questions.forEach((source, question) -> lab.data.answer(source, question).columns().keySet().forEach(column ->
                assertFalse(column.matches("[a-z_]+") && LabWords.heading(column).equals(column), source + ": " + column)));
    }

    @Test void whatWasMeasuredAboutSignalsIsThereByTheProgramsWords() {
        assertThrows(PythonData.Missing.class, () -> lab.data.answer("track_record", Map.of()), "no measurement in this program");
        DemoEvidence evidence = new DemoEvidence(BANK, TODAY);
        lab.services.provide(Evidence.class, evidence);

        PythonFrame record = lab.data.answer("track_record", Map.of("market", "de", "trend", "", "phase", ""));
        assertEquals(List.of("Hammer", "Hammer", "Doji"), record.columns().get("signal"));
        assertEquals(List.of(5, 10, 10), record.columns().get("days"));
        assertEquals(List.of("steigende Kurse", "steigende Kurse", "keine Richtung"), record.columns().get("expectation"));
        assertEquals(0.5, (Double) record.columns().get("advantage").get(1), 1e-9);
        assertEquals("messbar besser als üblich", record.columns().get("verdict").get(1));
        assertEquals(Map.of("pattern/hammer", "Langer Docht nach unten.", "pattern/doji", ""), record.about().get("rules"));
        assertEquals("Gemessene Signale, deutsche Aktien: 40 Aktien, 04.03.2016 bis 03.03.2026", record.origin());
        assertEquals("Für deutsche Aktien im Abwärtstrend ist nichts gemessen.",
                assertThrows(PythonData.Missing.class, () -> lab.data.answer("track_record", Map.of("market", "de", "trend", "down"))).getMessage());
        assertEquals("Trend „bergauf“ gibt es nicht. Es gibt: up, sideways, down.",
                assertThrows(PythonData.Missing.class, () -> lab.data.answer("track_record", Map.of("trend", "bergauf"))).getMessage());

        PythonFrame all = lab.data.answer("signals", Map.of("where", "de", "days", 5));
        assertEquals(List.of(List.of(TODAY.minusDays(1)), List.of("Demo Bank AG"), List.of(BANK), List.of("de"), List.of("Hammer"), List.of("pattern/hammer")),
                List.copyOf(all.columns().values()));
        assertEquals("Signale, deutsche Aktien, letzte 5 Handelstage bis 03.03.2026", all.origin());
        assertEquals(1, lab.data.answer("signals", Map.of("where", "Demo Bank", "days", 5)).rows());
        assertTrue(assertThrows(PythonData.Missing.class, () -> lab.data.answer("signals", Map.of("where", "Demo Chemie"))).getMessage().startsWith("Zu Demo Chemie AG ("));

        evidence.done = false;
        assertEquals("Die Signale sind noch nicht gemessen: Misst, 3 von 40 Aktien.",
                assertThrows(PythonData.Missing.class, () -> lab.data.answer("signals", Map.of())).getMessage());
    }

    /** Nothing can be calculated in percent from a price of zero, and a source has one where nobody traded. */
    @Test void aPriceOfNothingIsLeftOut() {
        int all = lab.data.answer("prices", Map.of("name", BANK, "days", 30, "period", "1h")).rows(), daily = lab.data.answer("prices", Map.of("name", BANK, "days", 90)).rows();
        lab.candles = candle -> candle.time().atZone(DemoLab.BERLIN).toLocalDate().equals(TODAY.minusDays(1))
                ? new Candle(candle.time(), candle.open(), candle.high(), BigDecimal.valueOf(-37), candle.volume().signum() == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(-36.98), candle.volume()) : candle;
        PythonFrame hours = lab.data.answer("prices", Map.of("name", BANK, "days", 30, "period", "1h")), days = lab.data.answer("prices", Map.of("name", BANK, "days", 90));
        assertTrue(hours.rows() < all, hours.rows() + " of " + all);
        assertEquals(daily - 1, days.rows());
        for (PythonFrame frame : List.of(hours, days)) assertTrue(frame.columns().get("close").stream().allMatch(close -> (Double) close > 0));
        assertFalse(lab.data.answer("closes", Map.of("names", List.of(BANK), "days", 90)).columns().get("time").contains(TODAY.minusDays(1)));
    }

    @Test void severalClosingPricesStandSideBySide() {
        PythonFrame frame = lab.data.answer("closes", Map.of("names", List.of("Demo Chemie", BANK, "Gibt es nicht"), "days", 30));
        assertEquals(List.of("time", "Demo Chemie", "Demo Bank AG"), List.copyOf(frame.columns().keySet()), "as asked, an ISIN by its name");
        assertEquals(Map.of("Demo Chemie", "EUR", "Demo Bank AG", "EUR"), frame.about().get("currency"));
        assertEquals(List.of("Gibt es nicht"), List.copyOf(((Map<?, ?>) frame.about().get("missing")).keySet()));
        assertTrue(frame.origin().startsWith("Schlusskurse von Demo Chemie, Demo Bank AG, "), frame.origin());
        assertThrows(PythonData.Missing.class, () -> lab.data.answer("closes", Map.of("names", List.of("Gibt es nicht"))));
    }

    @Test void aLongListIsReadFromTheStoreAndOnlyWhatLacksIsAskedFor() {
        List<String> names = DemoCompanies.all().stream().map(company -> company.instrument().name()).toList();
        lab.data.answer("closes", Map.of("names", names, "days", 200));
        assertEquals(names.size(), lab.prices.asked.size(), "a short list is always brought up to date");
        // One of them ends weeks ago, one was never read.
        String old = DemoCompanies.all().get(3).isin(), never = DemoCompanies.all().get(4).isin();
        DailySeries whole = lab.prices.kept.get(old);
        lab.prices.kept.put(old, new DailySeries(whole.isin(), whole.instrumentId(), "", whole.name(), "", whole.listing(), true, whole.since(),
                whole.bars().subList(0, whole.bars().size() - 30), whole.checkedAt()));
        lab.prices.kept.remove(never);
        lab.prices.asked.clear();
        List<String> many = new ArrayList<>(names);
        many.addAll(DemoCompanies.all().stream().map(DemoCompanies.Company::isin).toList());
        PythonFrame frame = lab.data.answer("closes", Map.of("names", many, "days", 180));
        assertEquals(List.of(old, never), lab.prices.asked);
        assertTrue(((Map<?, ?>) frame.about().get("missing")).isEmpty());
    }

    @Test void patternsCarryTheDayTheyBecameKnown() {
        PythonFrame frame = lab.data.answer("patterns", Map.of("name", "Demo Pharma", "days", 365));
        assertTrue(frame.rows() > 0);
        for (int row = 0; row < frame.rows(); row++) {
            LocalDate start = (LocalDate) frame.columns().get("start").get(row), known = (LocalDate) frame.columns().get("known").get(row);
            assertFalse(known.isBefore(start));
            assertTrue(known.isBefore(TODAY), "today's candle still moves and shows nothing yet");
        }
        assertTrue(List.of("bullish", "bearish", "neutral").containsAll(frame.columns().get("direction")));
        assertTrue(List.of("forming", "confirmed", "failed", "expired").containsAll(frame.columns().get("status")));
    }

    @Test void companyFiguresAreInBaseUnitsByBusinessYear() {
        PythonFrame frame = lab.data.answer("fundamentals", Map.of("name", "Demo Chemie", "by", "year"));
        List<?> years = frame.columns().get("period");
        assertTrue(years.stream().allMatch(Integer.class::isInstance), years.toString());
        assertEquals(years.stream().map(Integer.class::cast).sorted().toList(), years);
        Double sales = (Double) frame.columns().get("Umsatz").get(0);
        assertTrue(sales > 1_000_000, "not in millions: " + sales);
        assertEquals("EUR", ((Map<?, ?>) frame.about().get("units")).get("Umsatz"));
        assertTrue(frame.columns().get("estimate").contains(false));
        assertThrows(PythonData.Missing.class, () -> lab.data.answer("fundamentals", Map.of("name", "Demo Chemie", "by", "week")));
        assertTrue(lab.data.answer("dividends", Map.of("name", "Demo Chemie")).rows() > 0);
    }

    @Test void analystsCallsCarryTheirDayAndWhatWasSaidBefore() {
        PythonFrame first = lab.data.answer("analysts", Map.of("name", "Demo Bank"));
        assertTrue(first.rows() > 2);
        List<?> times = first.columns().get("time");
        for (int row = 1; row < first.rows(); row++) {
            assertFalse(((LocalDateTime) times.get(row)).isAfter((LocalDateTime) times.get(row - 1)), "newest first");
        }
        assertTrue(List.of("Kaufen", "Halten", "Verkaufen").containsAll(first.columns().get("advice")), first.columns().get("advice").toString());
        assertTrue(first.columns().get("exact").stream().allMatch(Boolean.TRUE::equals), "every call of the demo names its minute");
        assertTrue((Double) first.columns().get("target").getFirst() > 0);
        assertEquals(first.rows(), ((Map<?, ?>) first.about().get("consensus")).values().stream().mapToInt(Integer.class::cast).sum());
        assertTrue(first.origin().startsWith("Demo Bank AG (" + BANK + "): Einstufungen von Analysten, "), first.origin());

        // A later reading shows the new call and no longer the oldest one; the program still knows it.
        AnalystOpinions kept = lab.context.securityInfo().analysts(BANK).orElseThrow();
        List<AnalystRating> calls = new ArrayList<>(kept.ratings());
        calls.sort(Comparator.comparing(AnalystRating::date));
        calls.removeFirst();
        calls.add(new AnalystRating("Testhaus", TODAY, null, "Halten", AnalystRating.Recommendation.BUY, new BigDecimal("14"), "EUR",
                "Testhaus senkt Demo Bank auf Halten", null, new BigDecimal("17"), null, LocalTime.of(8, 5), ""));
        new JsonSecurityInfoStore(home).appendAnalysts(new AnalystOpinions(BANK, kept.name(), kept.collectedAt().plusSeconds(60), kept.source(), "",
                kept.availability(), true, null, calls, null));
        PythonFrame later = lab.data.answer("analysts", Map.of("name", BANK));
        assertEquals(first.rows() + 1, later.rows());
        Map<String, Object> call = new LinkedHashMap<>();
        later.columns().forEach((column, values) -> call.put(column, values.getFirst()));
        assertEquals("{time=2026-03-04T08:05, exact=true, house=Testhaus, advice=Halten, before=Kaufen, change=down, target=14.0, target_before=17.0, "
                + "target_change=down, currency=EUR, headline=Testhaus senkt Demo Bank auf Halten}", call.toString());
        assertThrows(PythonData.Missing.class, () -> lab.data.answer("analysts", Map.of("name", "Demo-Index 12")));
    }

    @Test void insidersTradesCountFromTheMomentTheyWerePublished() {
        assertEquals("Insidergeschäfte sind in diesem Programm nicht eingerichtet.",
                assertThrows(PythonData.Missing.class, () -> lab.data.answer("insiders", Map.of("name", "Demo Bank"))).getMessage());
        lab.services.provide(InsiderTrades.class, new InsiderTrades(new DemoInsiderTrades(DemoLab.CLOCK), null, DemoInsiderTrades.symbols(), DemoLab.CLOCK, null));
        PythonFrame frame = lab.data.answer("insiders", Map.of("name", "Demo Bank", "days", 365));
        assertEquals(6, frame.rows());
        assertEquals(List.of("time", "day", "person", "role", "kind", "shares", "price", "value", "currency", "shares_after"), List.copyOf(frame.columns().keySet()));
        for (int row = 0; row < frame.rows(); row++) {
            LocalDateTime published = (LocalDateTime) frame.columns().get("time").get(row);
            assertTrue(published.toLocalDate().isAfter((LocalDate) frame.columns().get("day").get(row)), "a report comes after its trade");
            assertTrue(row == 0 || !published.isAfter((LocalDateTime) frame.columns().get("time").get(row - 1)), "newest first");
        }
        assertTrue(frame.columns().get("kind").containsAll(List.of("Kauf", "Verkauf", "Zuteilung")), frame.columns().get("kind").toString());
        int granted = frame.columns().get("kind").indexOf("Zuteilung");
        assertNull(frame.columns().get("price").get(granted));
        PythonFrame lately = lab.data.answer("insiders", Map.of("name", "Demo Bank", "days", 30));
        assertTrue(lately.rows() > 0 && lately.rows() < 6);
        assertEquals(frame.about(), lately.about(), "how far the reports reach back does not depend on the question");
        assertTrue(lately.origin().endsWith(": Insidergeschäfte, Demo-Daten (frei erfunden), " + lately.rows() + " Meldungen seit 02.02.2026"), lately.origin());
    }

    @Test void aReportCarriesWhatThePriceMadeOfIt() {
        assertEquals("Termine von Unternehmen sind in diesem Programm nicht eingerichtet.",
                assertThrows(PythonData.Missing.class, () -> lab.data.answer("earnings", Map.of("name", "Demo Bank"))).getMessage());
        Reports reports = new Reports();
        lab.services.provide(UpcomingEvents.class, reports);
        PythonFrame frame = lab.data.answer("earnings", Map.of("name", "Demo Bank"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int row = 0; row < frame.rows(); row++) {
            Map<String, Object> values = new LinkedHashMap<>();
            for (Map.Entry<String, List<?>> column : frame.columns().entrySet()) values.put(column.getKey(), column.getValue().get(row));
            rows.add(values);
        }
        assertEquals("{day=2026-01-15, period=2025 Q4, eps=1.2, eps_forecast=1.0, revenue=3.1E9, revenue_forecast=null, currency=EUR, surprise=20.0, "
                + "verdict=besser als erwartet, session=2026-01-16, move=-3.5, two_days=false}", rows.getFirst().toString());
        assertEquals("{day=2025-10-15, period=, eps=null, eps_forecast=null, revenue=null, revenue_forecast=null, currency=, surprise=null, verdict=, session=null, "
                + "move=null, two_days=false}", rows.getLast().toString());
        assertEquals("2026-03-10", frame.about().get("next"));
        assertEquals("Demo Bank AG (" + BANK + "): 2 Quartalsberichte seit 15.10.2025", frame.origin());

        reports.past = List.of();
        assertEquals("Zu Demo Bank AG (" + BANK + ") sind keine früheren Quartalsberichte bekannt. Der nächste kommt am 10.03.2026.",
                assertThrows(PythonData.Missing.class, () -> lab.data.answer("earnings", Map.of("name", "Demo Bank"))).getMessage());
    }

    /** A script need not know which index belongs to a share: the chart and the page about the company compare with the same one. */
    @Test void aShareNamesTheIndexItIsComparedWith() {
        String index = lab.data.answer("prices", Map.of("name", BANK, "days", 30)).about().get("index").toString();
        assertEquals("Demo-Index 12", index);
        PythonFrame prices = lab.data.answer("prices", Map.of("name", index, "days", 30));
        assertTrue(prices.rows() > 15);
        assertEquals("", prices.about().get("index"), "an index is not compared with itself");
        assertEquals("", prices.about().get("currency"), "it counts in points, whatever the source calls them");
        assertFalse(prices.origin().contains("PKT"), prices.origin());
    }

    /** The sentences of an answer say the same name as its title, however the broker and the lists write it. */
    @Test void everythingGoesByTheNamePeopleKnow() {
        lab.commonNames.put(BANK, "Demobank");
        lab.commonNames.put(DemoIndexes.ALL_ISIN, "Demo 12");
        for (String asked : List.of(BANK, "Demo Bank")) {
            PythonFrame prices = lab.data.answer("prices", Map.of("name", asked, "days", 30));
            assertEquals("Demobank", prices.about().get("name"), asked);
            assertTrue(prices.origin().startsWith("Demobank (" + BANK + "): Tageskurse "), prices.origin());
        }
        assertEquals("Demo 12", lab.data.answer("prices", Map.of("name", "Demo-Index 12", "days", 30)).about().get("name"));
        assertEquals(List.of("time", "Demobank"), List.copyOf(lab.data.answer("closes", Map.of("names", List.of(BANK), "days", 30)).columns().keySet()));
        assertEquals("Demobank", lab.data.answer("search", Map.of("text", BANK)).columns().get("name").getFirst());
    }

    @Test void theListsOfTheUserHaveMembersToo() {
        assertEquals("Dein Depot ist noch nicht gelesen. Das geschieht nach der Anmeldung.",
                assertThrows(PythonData.Missing.class, () -> lab.data.answer("members", Map.of("index", "Mein Depot"))).getMessage());
        Depot depot = new Depot();
        lab.services.provide(Holdings.class, depot);
        assertEquals("In deinem Depot liegt gerade nichts, was einen Kurs hat.",
                assertThrows(PythonData.Missing.class, () -> lab.data.answer("members", Map.of("index", "Mein Depot"))).getMessage());
        // The bank names what is held by its number, in two positions of the same share as well.
        for (String isin : List.of(BANK, DemoCompanies.all().get(1).isin(), BANK)) depot.held.add(new Holdings.Held(new InstrumentRef("", "", isin, ""), null));
        PythonFrame members = lab.data.answer("members", Map.of("index", "mein depot"));
        assertEquals(List.of(BANK, DemoCompanies.all().get(1).isin()), members.columns().get("isin"));
        assertEquals(List.of("Demo Bank AG", DemoCompanies.all().get(1).instrument().name()), members.columns().get("name"));
        assertEquals(Set.of("name", "isin"), members.columns().keySet(), "which shares, and nothing else about the depot");
        assertEquals("", members.origin());
    }

    /** What the window offers to compare each with each: enough of them to compare, and not more than one picture shows. */
    @Test void listsOfAFewSharesCanBeCompared() {
        assertEquals(List.of(), new LabMarkets(lab.services).comparable());
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            demo.watch("Zwei", List.of(demo.instrument("ARVX"), demo.instrument("Demo Bank")));
            demo.watch("Meine Ideen", List.of(demo.instrument("ARVX"), demo.instrument("Demo Bank"), demo.instrument("LMOD")));
            LabMarkets markets = new LabMarkets(demo.services);
            assertEquals(List.of("Meine Ideen", "Demo-US-Index", "Demo-Index 12"), markets.comparable());
            assertEquals(List.of("ARVX", "Demo Bank", "LMOD").stream().map(name -> demo.instrument(name).isin()).toList(),
                    markets.list("meine ideen").orElseThrow().stream().map(LabMarkets.Entry::isin).toList());
            assertTrue(markets.list("Gibt es nicht").isEmpty());
            Depot depot = new Depot();
            demo.services.provide(Holdings.class, depot);
            for (int at = 0; at < 3; at++) depot.held.add(new Holdings.Held(new InstrumentRef("", "", DemoCompanies.all().get(at).isin(), ""), null));
            assertEquals("Mein Depot", markets.comparable().getFirst());
            demo.watch("Mein Depot", List.of(demo.instrument("LMOD"), demo.instrument("ARVX"), demo.instrument("Demo Chemie")));
            assertEquals(1, markets.comparable().stream().filter("Mein Depot"::equals).count());
            assertEquals(demo.instrument("LMOD").isin(), markets.list("Mein Depot").orElseThrow().getFirst().isin(), "a list the user called that comes first");
        }
    }

    private static final class Depot implements Holdings {
        final List<Held> held = new ArrayList<>();

        @Override public List<Held> all() {
            return List.copyOf(held);
        }

        @Override public Optional<String> account() {
            return Optional.of("Demo");
        }

        @Override public Subscription onChange(Runnable listener) {
            return () -> { };
        }
    }

    /** One report of which everything is known, and one of which only the day is. */
    private static final class Reports implements UpcomingEvents {
        List<PastReport> past = List.of(new PastReport(LocalDate.of(2026, 1, 15), MarketPhase.AFTER_CLOSE, "2025 Q4",
                        new EventDetails.Earnings(new BigDecimal("1.00"), new BigDecimal("1.20"), null, new BigDecimal("3100000000"), "EUR"),
                        ReportReactions.Surprise.BETTER, OptionalDouble.of(-3.5), LocalDate.of(2026, 1, 16), false, ""),
                new PastReport(LocalDate.of(2025, 10, 15), null, "", null, null, null, null, false, ""));

        @Override public List<UpcomingEvent> between(Instrument instrument, LocalDate from, LocalDate to) {
            return List.of();
        }

        @Override public Optional<UpcomingEvent> nextReport(Instrument instrument) {
            return Optional.of(new UpcomingEvent(UpcomingEvent.Type.REPORT, LocalDate.of(2026, 3, 10), Optional.empty(), false, "", "Quartalszahlen am 10. März.",
                    OptionalDouble.empty(), Optional.empty()));
        }

        @Override public boolean reportsKnown(Instrument instrument, LocalDate to) {
            return true;
        }

        @Override public List<UpcomingEvent> market(LocalDate from, LocalDate to) {
            return List.of();
        }

        @Override public Optional<EarningsRecord> readHistory(Instrument instrument) {
            return Optional.of(new EarningsRecord(EventSubject.company("", instrument.isin(), instrument.name()), past, "", DemoLab.CLOCK.instant()));
        }

        @Override public AutoCloseable onChange(Runnable listener) {
            return () -> { };
        }
    }

    @Test void newsAreFoundByWordsAndByTheShareTheyAreTaggedWith() {
        assertThrows(PythonData.Missing.class, () -> lab.data.answer("news", Map.of("days", 10)), "this program has no news");
        lab.readNews();
        PythonFrame all = lab.data.answer("news", Map.of("days", 10));
        assertTrue(all.rows() > 3);
        assertTrue(all.columns().get("isins").stream().allMatch(isins -> isins.toString().isEmpty() || Arrays.stream(isins.toString().split(" ")).allMatch(Isin::valid)),
                "only numbers a script can look up: " + all.columns().get("isins"));
        assertFalse(((LocalDateTime) all.columns().get("time").get(0)).isBefore((LocalDateTime) all.columns().get("time").get(1)), "newest first");
        String word = all.columns().get("headline").get(0).toString().split(" ")[0];
        PythonFrame hits = lab.data.answer("news", Map.of("days", 10, "text", "gibtesnicht, " + word));
        assertTrue(hits.rows() > 0 && hits.rows() <= all.rows());
        assertEquals(0, lab.data.answer("news", Map.of("days", 10, "text", "gibtesnicht")).rows());
    }

    @Test void indexesLeadToTheirMembers() {
        PythonFrame members = lab.data.answer("members", Map.of("index", "Demo-Index 12"));
        assertEquals(12, members.rows());
        PythonData.Missing missing = assertThrows(PythonData.Missing.class, () -> lab.data.answer("members", Map.of("index", "MDAX")));
        assertTrue(missing.getMessage().contains("Demo-Index 12"), missing.getMessage());
        PythonFrame found = lab.data.answer("search", Map.of("text", "Demo-Index 12"));
        assertEquals(DemoIndexes.ALL_ISIN, found.columns().get("isin").get(0));
        assertEquals("Index", found.columns().get("type").get(0));
    }

    /** Of most American companies the program knows the symbol and the name only; their share is found at the broker. */
    @Test void aCompanyKnownByItsSymbolLeadsToItsShare() {
        List<SecurityLookup.Security> american = List.of(new SecurityLookup.Security("", "", "DBNK", "DEMO BANK SE /ADR/"),
                new SecurityLookup.Security("", "", "DBNK-PA", "DEMO BANK SE /ADR/"), new SecurityLookup.Security("", "", "DRKT", "Demo Rocket Inc."));
        List<String> reported = new ArrayList<>();
        LabData data = new LabData(lab.context, lab.services, new SecurityLookup(List.of(() -> american), null), symbol -> {
            reported.add(symbol);
            return Optional.empty();
        }, DemoLab.CLOCK);

        lab.offline = true;
        assertThrows(PythonData.Missing.class, () -> data.answer("prices", Map.of("name", "DBNK", "days", 30)));
        lab.offline = false;
        assertEquals(BANK, data.answer("prices", Map.of("name", "DBNK", "days", 30)).about().get("isin"), "logged in after the first question");
        PythonFrame found = data.answer("search", Map.of("text", "DBNK"));
        assertEquals(List.of(List.of("DEMO BANK SE /ADR/"), List.of(BANK), List.of("DBNK")),
                List.of(found.columns().get("name"), found.columns().get("isin"), found.columns().get("symbol")));

        String preferred = "Zu DEMO BANK SE /ADR/ (US-Symbol DBNK-PA) ist beim Broker keine Aktie eindeutig zu finden. Mit der ISIN klappt es; "
                + "desk.search(\"…\") zeigt, was der Broker hat.";
        assertEquals(preferred, assertThrows(PythonData.Missing.class, () -> data.answer("prices", Map.of("name", "DBNK-PA"))).getMessage());
        assertThrows(PythonData.Missing.class, () -> data.answer("prices", Map.of("name", "Demo Rocket")));
        assertEquals("Zu Demo Rocket Inc. (US-Symbol DRKT) gibt es keine Geschäftszahlen.",
                assertThrows(PythonData.Missing.class, () -> data.answer("fundamentals", Map.of("name", "Demo Rocket"))).getMessage());
        assertEquals(List.of("DRKT"), reported, "what a company reports is found by its symbol");
    }

    @Test void aWholeMarketStandsSideBySideAsTheScreenerSeesIt() {
        assertThrows(PythonData.Missing.class, () -> lab.data.answer("market", Map.of("name", "DAX")), "no markets in this program");
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            demo.watch("Meine Ideen", List.of(demo.instrument("ARVX"), demo.instrument("Demo Bank")));
            LabMarkets markets = new LabMarkets(demo.services);
            PythonFrame frame = markets.market("demo us index");
            assertEquals(60, frame.rows());
            assertEquals(List.of("name", "isin", "symbol", "sector", "industry", "currency", "price"), List.copyOf(frame.columns().keySet()).subList(0, 7));
            assertEquals("Demo-US-Index", frame.about().get("market"));
            assertEquals("2026-12-29", frame.about().get("day"));
            assertEquals("Kennzahlen Demo-US-Index, 60 Aktien, 29.12.2026", frame.origin());
            MarketFacts facts = demo.desk().facts(DemoMarkets.US).orElseThrow();
            StockFacts first = facts.find(frame.columns().get("isin").getFirst().toString()).orElseThrow();
            assertEquals(facts.value(first, Measure.AGAINST_SECTOR_MONTH, 0), (Double) frame.columns().get("against_sector_month").getFirst(), 1e-12);
            assertEquals("KGV", ((Map<?, ?>) frame.about().get("labels")).get("pe"));
            for (Map.Entry<String, List<?>> column : frame.columns().entrySet()) {
                assertTrue(column.getValue().stream().allMatch(value -> value == null || value instanceof String || Double.isFinite((Double) value)), column.getKey());
                assertTrue(PythonTools.guide().contains(column.getKey()), "the guide does not name " + column.getKey());
            }

            PythonFrame ideas = markets.market("Meine Ideen");
            assertEquals(2, ideas.rows());
            assertEquals(Set.of("USD", "EUR"), Set.copyOf(ideas.columns().get("currency")));
            String unknown = assertThrows(PythonData.Missing.class, () -> markets.market("Nikkei")).getMessage();
            assertTrue(unknown.contains("„Nikkei“") && unknown.contains("Demo-US-Index") && unknown.contains("Meine Ideen"), unknown);
        }
    }

    @Test void whatIsNotThereIsSaidInWords() {
        PythonData.Missing none = assertThrows(PythonData.Missing.class, () -> lab.data.answer("prices", Map.of("name", "Gibt es nicht")));
        assertTrue(none.getMessage().contains("Gibt es nicht"), none.getMessage());
        PythonData.Missing many = assertThrows(PythonData.Missing.class, () -> lab.data.answer("prices", Map.of("name", "AG")));
        assertTrue(many.getMessage().contains("mehrere") && many.getMessage().contains("Demo Bank AG (ISIN " + BANK), many.getMessage());
        assertThrows(PythonData.Missing.class, () -> lab.data.answer("rates", Map.of()));
        assertThrows(PythonData.Missing.class, () -> lab.data.answer("events", Map.of()));
        assertNull(lab.context.accountOverview());
    }

    @Test void nothingLeadsToAccountsOrOrders() {
        for (String source : List.of("accounts", "account", "positions", "portfolio", "orders", "order", "login", "keys", "settings", "files")) {
            PythonData.Missing refused = assertThrows(PythonData.Missing.class, () -> lab.data.answer(source, Map.of()));
            assertEquals("Solche Daten gibt es nicht: " + source, refused.getMessage());
        }
    }
}
