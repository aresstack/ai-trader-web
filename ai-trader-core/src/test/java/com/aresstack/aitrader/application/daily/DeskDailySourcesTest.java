package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.CasePrices;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.ImpactChain;
import com.aresstack.aitrader.application.impact.ImpactRules;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.ExternalNewsStore;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.application.world.CaseFixture;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.application.world.WorldDates;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.world.LeadIndex;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.application.daily.DailyFixtures.at;
import static com.aresstack.aitrader.application.daily.DeskFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/** What the report reads from the services of the program, with an invented broker behind them. */
class DeskDailySourcesTest {
    private static final LeadIndex DAX = new LeadIndex("DE", "DAX", "DE0008469008", ""), DOW = new LeadIndex("US", "Dow Jones", "US2605661048", "");
    private static final Instant MORNING = at(TUESDAY, 7, 30), BEFORE_NEW_YORK = at(TUESDAY, 15, 0), EVENING = at(TUESDAY, 22, 15);

    private final DeskFixture market = new DeskFixture();

    private DailyInputs read(DailyKind kind, Instant now, LeadIndex... indexes) {
        return new DeskDailySources(market.desk(List.of(indexes))).read(kind, now, step -> { });
    }

    private static DailyInputs.Value only(DailyInputs in) {
        assertEquals(1, in.values().size(), in.values().toString());
        return in.values().getFirst();
    }

    // ── Days ────────────────────────────────────────────────────

    @Test void inTheMorningTheMoveIsThatOfTheDayBefore() {
        market.prices(CHIP, MORNING, bar(THURSDAY, "98"), bar(FRIDAY, "100"), bar(MONDAY, "97"));
        market.watches(CHIP);
        DailyInputs.Value chip = only(read(DailyKind.MORNING, MORNING));
        assertEquals(MONDAY, chip.session());
        assertEquals(-3, chip.percent(), 1e-9);
        assertEquals(-3, chip.week(), 1e-9);
        assertFalse(chip.running() || chip.held());
        assertEquals("USD", chip.currency());
        assertEquals(List.of(), market.asked, "der gestrige Schlusskurs steht fest");
    }

    @Test void beforeTheDayIsSettledTheRunningPriceCounts() {
        market.prices(CHIP, at(TUESDAY, 21, 50), bar(FRIDAY, "100"), bar(MONDAY, "97"), bar(TUESDAY, "98"));
        market.quote(CHIP, "NAS", "USD", "99.91", at(TUESDAY, 22, 0), "97");
        market.watches(CHIP);
        DailyInputs.Value chip = only(read(DailyKind.EVENING, EVENING));
        assertEquals(new BigDecimal("99.91"), chip.price());
        assertEquals(3, chip.percent(), 1e-9);
        assertEquals(TUESDAY, chip.session());
        assertFalse(chip.running());
    }

    @Test void aReportWrittenLaterKnowsNothingThatCameAfterItsMoment() {
        market.prices(CHIP, at(TUESDAY.plusDays(1), 12, 0), bar(THURSDAY, "98"), bar(FRIDAY, "100"), bar(MONDAY, "97"), bar(TUESDAY, "120"));
        market.watches(CHIP);
        for (Instant moment : List.of(at(MONDAY, 22, 15), MORNING)) {
            DailyInputs.Value chip = only(read(moment.equals(MORNING) ? DailyKind.MORNING : DailyKind.EVENING, moment));
            assertEquals(MONDAY, chip.session());
            assertEquals(-3, chip.percent(), 1e-9);
            assertFalse(chip.at().isAfter(moment));
        }
    }

    @Test void anOldPriceIsNone() {
        market.prices(CHIP, MORNING, bar(TUESDAY.minusDays(20), "98"), bar(TUESDAY.minusDays(19), "100"));
        market.watches(CHIP);
        DailyInputs in = read(DailyKind.MORNING, MORNING);
        assertNull(only(in).price());
        assertEquals(List.of("Zu deinen Werten gab es keine Kurse."), in.gaps());
    }

    @Test void anIndexTellsWhereItIsTradedBeforeItOpens() {
        market.index(DAX, MORNING, bar(FRIDAY, "24000"), bar(MONDAY, "24240"));
        market.index(DOW, MORNING, bar(FRIDAY, "49000"), bar(MONDAY, "48510"));
        market.early = new DailyDesk.Early() {
            @Override public Optional<DailyInputs.Ahead> index(LeadIndex index, BigDecimal close) {
                return index == DAX ? Optional.of(new DailyInputs.Ahead(new BigDecimal("24361.2"), DayMove.percent(close, new BigDecimal("24361.2")), "Indikation", MORNING)) : Optional.empty();
            }

            @Override public Optional<DailyInputs.Ahead> share(Instrument share, BigDecimal close, String currency) { return Optional.empty(); }
        };
        List<DailyInputs.Market> markets = read(DailyKind.MORNING, MORNING, DAX, DOW).markets();
        assertEquals(List.of("DAX", "Dow Jones"), markets.stream().map(DailyInputs.Market::name).toList());
        assertEquals(1, markets.getFirst().percent(), 1e-9);
        assertEquals(0.5, markets.getFirst().ahead().percent(), 1e-9);
        assertNull(markets.getLast().ahead());
        assertNull(read(DailyKind.EVENING, EVENING, DAX).markets().getFirst().ahead(), "am Abend ist der Tag vorbei");
    }

    // ── Depot and warrants ──────────────────────────────────────

    @Test void aDepotThatIsStillBeingReadIsWaitedFor() {
        market.prices(CHIP, EVENING, bar(MONDAY, "100"), bar(TUESDAY, "104"));
        market.depotRead = false;
        Thread.ofVirtual().start(() -> {
            while (market.depotReader == null) Thread.onSpinWait();
            market.holds(CHIP, "5");
            market.depotRead = true;
            market.depotReader.run();
        });
        DailyInputs in = read(DailyKind.EVENING, EVENING);
        assertTrue(only(in).held());
        assertEquals(List.of(), in.gaps());
    }

    @Test void aDepotThatDoesNotComeIsMissedInTheReport() {
        market.prices(CHIP, EVENING, bar(MONDAY, "100"), bar(TUESDAY, "104"));
        market.watches(CHIP);
        market.depotRead = false;
        DailyInputs in = new DeskDailySources(market.desk(List.of()), Duration.ofSeconds(2)).read(DailyKind.EVENING, EVENING, step -> { });
        assertFalse(only(in).held());
        assertEquals(List.of("Dein Depot war noch nicht gelesen."), in.gaps());
    }

    @Test void aWarrantComesWithWhatMovesIt() {
        market.prices(CHIP, EVENING, bar(FRIDAY, "110"), bar(MONDAY, "100"), bar(TUESDAY, "104"));
        market.call(TUESDAY, "1.50", "1.00", "1.30");
        market.holds(CALL, "300");
        DailyInputs.Value call = only(read(DailyKind.EVENING, EVENING));
        assertTrue(call.held() && call.derivative());
        assertEquals(new BigDecimal("1.30"), call.price());
        assertEquals(30, call.percent(), 1e-9);
        assertEquals("Demo Chip Corp", call.underlying().name());
        assertEquals(4, call.underlying().percent(), 1e-9);
        assertFalse(call.underlying().held(), "gehalten wird der Schein");
        assertEquals(TUESDAY, call.product().today());
        assertEquals(108, call.product().daysLeft().orElseThrow());
    }

    @Test void anAdviceOfTheIdeasIsToldOnceWithWhatItMeans() {
        DailyInputs.Value call = DailyFixtures.values().get(2);
        String advice = "Die Handelsideen raten, auszusteigen: In den 45 Tagen, die bleiben, müsste die Aktie noch 9,8 % steigen, üblich sind in dieser Zeit etwa 6,1 %.";
        DailyInputs.Value advised = new DailyInputs.Value(call.key(), call.name(), call.isin(), call.symbol(), call.country(), true, call.price(), call.currency(), call.session(), false, false,
                call.percent(), call.week(), null, null, List.of(), call.product(), call.underlying(), advice, call.source(), call.at());
        String written = DailyFixtures.draft(DailyFixtures.with(DailyFixtures.morning(), List.of(advised))).part(DailySection.MINE).text();
        assertTrue(written.contains("6,1\u00A0%."), "no line ends between a number and its unit, whoever wrote the sentence");
        String mine = DailyText.plain(written);
        assertTrue(mine.endsWith("und läuft noch 45 Tage, bis zum 17. April. " + advice), mine);
        assertFalse(mine.contains("damit du im Plus bist") || mine.contains("Jeder Tag"), "the advice brings its own reason: " + mine);
    }

    @Test void aWarrantNobodyTradedSinceSaysNothingAboutToday() {
        market.prices(CHIP, EVENING, bar(MONDAY, "100"), bar(TUESDAY, "104"));
        market.call(MONDAY, "1.50", "1.00");
        market.holds(CALL, "300");
        DailyInputs in = read(DailyKind.EVENING, EVENING);
        assertNull(only(in).percent());
        assertNull(in.depot());
    }

    @Test void theDepotIsCountedInEurosWithTheMoveOfTheDollar() {
        market.prices(CHIP, EVENING, bar(FRIDAY, "90"), bar(MONDAY, "100"), bar(TUESDAY, "110"));
        market.prices(CAR, EVENING, bar(FRIDAY, "50"), bar(MONDAY, "50"), bar(TUESDAY, "49"));
        market.call(TUESDAY, "1.00", "1.30");
        market.holds(CHIP, "10");
        market.holds(CAR, "4");
        market.holds(CALL, "100");
        market.rate("USD", "EUR", "0.90", null);
        market.rate("USD", "EUR", "0.95", MONDAY);
        DailyInputs.Depot depot = read(DailyKind.EVENING, EVENING).depot();
        // 10 * 110 * 0.90 + 4 * 49 + 100 * 1.30 against 10 * 100 * 0.95 + 4 * 50 + 100 * 1.00
        assertEquals(new BigDecimal("66.00"), depot.amount());
        assertEquals(66 / 1250.0 * 100, depot.percent(), 1e-9);
        assertEquals(List.of(), depot.without());
        assertFalse(depot.practice());
        market.practising = true;
        assertTrue(read(DailyKind.EVENING, EVENING).depot().practice());
        DailyInputs.Depot week = read(DailyKind.WEEK, at(TUESDAY.plusDays(4), 10, 0)).depot();
        assertNull(week.amount(), "Käufe der Woche zählen nicht als Gewinn der Woche");
    }

    @Test void onMondayMorningTheDepotNamesTheDayItTellsOf() {
        market.prices(CAR, at(MONDAY, 7, 30), bar(THURSDAY, "50"), bar(FRIDAY, "51"));
        market.holds(CAR, "10");
        DailyInputs in = read(DailyKind.MORNING, at(MONDAY, 7, 30));
        assertEquals(FRIDAY, in.depot().day());
        String text = DailyFixtures.text(DailyFixtures.draft(in));
        assertTrue(text.contains("Die Werte in deinem Depot haben am Freitag zusammen 2 % gewonnen, das sind 10,00 €."), text);
    }

    @Test void aDepotNamesWhatItCannotCount() {
        market.prices(CHIP, EVENING, bar(MONDAY, "100"), bar(TUESDAY, "110"));
        market.prices(CAR, EVENING, bar(MONDAY, "50"), bar(TUESDAY, "49"));
        Instrument unknown = share("DE000DEMO777", "Demo Verschollen AG", "", "EUR");
        market.instruments.put(unknown.id(), unknown);
        market.rate("USD", "EUR", "0.90", null);
        market.holds(CAR, "4");
        market.holds(unknown, "7");
        DailyInputs in = read(DailyKind.EVENING, EVENING);
        assertNull(in.depot(), "die Hälfte fehlt");
        assertEquals(List.of("Keinen Kurs gab es zu Demo Verschollen."), in.gaps());
        market.holds(CHIP, "1");
        assertEquals(List.of("Demo Verschollen AG"), read(DailyKind.EVENING, EVENING).depot().without());
    }

    @Test void beforeNewYorkAnAmericanShareCostsWhatGermanyPays() {
        market.prices(CHIP, BEFORE_NEW_YORK, bar(FRIDAY, "90"), bar(MONDAY, "100"));
        market.quote(CHIP, "GAT", "EUR", "93.60", at(TUESDAY, 14, 58), "88");
        market.rate("EUR", "USD", "1.10", null);
        market.rate("USD", "EUR", "0.909090909090909", null);
        market.early = new EarlyQuotes(market.desk(List.of()).overview(), (instrument, listings) -> listings.stream().findFirst(), market.services, Clock.fixed(BEFORE_NEW_YORK, ZoneOffset.UTC));
        market.holds(CHIP, "10");
        DailyInputs in = read(DailyKind.BEFORE_NEW_YORK, BEFORE_NEW_YORK);
        DailyInputs.Value chip = only(in);
        assertTrue(chip.early());
        assertEquals("EUR", chip.currency());
        assertEquals(2.96, chip.percent(), 1e-9, "gegen den Schlusskurs in New York, nicht gegen den der deutschen Börse");
        assertEquals("GAT", chip.source());
        assertEquals(2.96, in.depot().percent(), 1e-6);
        // Yesterday's price is no price of today.
        market.listings.clear();
        market.quote(CHIP, "GAT", "EUR", "93.60", at(MONDAY, 21, 58), "88");
        assertFalse(only(read(DailyKind.BEFORE_NEW_YORK, BEFORE_NEW_YORK)).early());
        // Without the running rate of the dollar the exchange's own close has to do.
        market.listings.clear();
        market.quote(CHIP, "GAT", "EUR", "88.88", at(TUESDAY, 14, 58), "88");
        market.rates.clear();
        assertEquals(1, only(read(DailyKind.BEFORE_NEW_YORK, BEFORE_NEW_YORK)).percent(), 1e-9);
    }

    // ── Reasons, world, ideas ───────────────────────────────────

    @Test void aLargeMoveGetsItsReason() {
        market.prices(CHIP, EVENING, bar(FRIDAY, "100"), bar(MONDAY, "100"), bar(TUESDAY, "92"));
        market.prices(CAR, EVENING, bar(FRIDAY, "50"), bar(MONDAY, "50"), bar(TUESDAY, "50.1"));
        market.watches(CHIP);
        market.watches(CAR);
        market.headlines = List.of(new NewsHeadline("n1", at(TUESDAY, 15, 40), "Demo Chip senkt die Prognose", "Demo Agentur", List.of(CHIP.id())),
                new NewsHeadline("n2", at(TUESDAY, 15, 45), "Demo Autobau senkt die Prognose", "Demo Agentur", List.of(CAR.id())));
        market.services.provide(CombinedNews.class, new CombinedNews(ExternalNewsPort.unavailable("x", "X", "aus"), ExternalNewsStore.inMemory(), SymbolLookup.none(),
                Clock.fixed(EVENING, ZoneOffset.UTC), Duration.ofMinutes(5)));
        List<DailyInputs.Value> values = read(DailyKind.EVENING, EVENING).values();
        DailyInputs.Cause cause = values.getFirst().causes().getFirst();
        assertEquals("Demo Chip senkt die Prognose", cause.text());
        assertTrue(cause.headline());
        assertEquals("Demo Agentur", cause.source());
        assertEquals(List.of(), values.getLast().causes(), "wer sich kaum bewegt, braucht keinen Grund");
    }

    @Test void theWorldIsReadFromTheEventsTheProgramFollows() {
        WorldCases cases = CaseFixture.cases("2026-12-29T14:00:00Z | Reuters | Trump threatens new tariffs on semiconductors from Taiwan",
                "2026-12-29T10:00:00Z | dpa-AFX | USA wollen Zölle auf Halbleiter im Januar erhöhen",
                "2026-12-29T07:00:00Z | Reuters | Oil prices climb as supply fears grow", "2026-12-05T07:00:00Z | AP | France moves presidential election forward");
        Companies known = Companies.bundled(Industries.bundled());
        Company nvidia = known.find("US67066G1040").orElseThrow();
        Clock clock = Clock.fixed(CaseFixture.NOW, ZoneOffset.UTC);
        CasePrices none = company -> Optional.empty();
        market.services.provide(WorldImpact.class, new WorldImpact(cases, new ImpactChain(ImpactRules.bundled(), known, cases.countries(), isin -> List.of()), new CaseMoves(none, known, clock),
                () -> List.of(new WorldImpact.Own(nvidia, true, false)), words -> Optional.empty(), companies -> { }, clock, DailyFixtures.BERLIN));
        DailyInputs.World world = read(DailyKind.EVENING, CaseFixture.NOW).world();
        assertEquals(3, world.reports(), "die Wahl ist Wochen her");
        DailyInputs.Affair tariffs = world.affairs().getFirst();
        assertEquals("US-Zölle auf Halbleiter", tariffs.title());
        assertEquals(2, tariffs.reports());
        assertFalse(tariffs.course().isBlank());
        assertFalse(tariffs.effects().isEmpty());
        assertTrue(tariffs.effects().stream().allMatch(effect -> !effect.who().isBlank() && !effect.reason().isBlank() && (effect.guess() || !effect.source().isBlank())), tariffs.effects().toString());
        assertEquals(List.of(false, true), tariffs.headlines().stream().map(DailyInputs.Headline::german).sorted().toList());
    }

    @Test void whatWasDueTodayBringsItsEventIntoTheEvening() {
        LocalDate today = LocalDate.of(2026, 12, 29);
        // The hearing belongs to three events, the summit to one with a single report, and the central bank decides later tonight.
        List<WorldDates.Entry> list = List.of(due(today.minusDays(1), null, "Demovorlage im Kongress", "us-haushalt"),
                due(today, null, "Anhörung zu Demozöllen", "zoelle-halbleiter", "us-zollpolitik", "oelpreis"),
                due(today, null, "NATO-Demogipfel", "ruestungsausgaben"), due(today, LocalTime.of(22, 0), "Zinsentscheid der Fed", "fed"));
        WorldCases cases = CaseFixture.cases("2026-12-29T14:00:00Z | Reuters | Trump threatens new tariffs on semiconductors from Taiwan",
                "2026-12-29T10:00:00Z | dpa-AFX | USA wollen Zölle auf Halbleiter im Januar erhöhen",
                "2026-12-29T09:00:00Z | Reuters | Oil prices climb as supply fears grow", "2026-12-29T08:00:00Z | Reuters | Oil prices rise again on supply fears",
                "2026-12-29T07:30:00Z | Reuters | Oil prices jump on supply fears", "2026-12-29T12:00:00Z | dpa-AFX | NATO-Staaten erhöhen ihre Verteidigungsausgaben",
                "2026-12-29T13:00:00Z | Reuters | Fed officials see case for higher rates", "2026-12-29T13:10:00Z | dpa-AFX | Shutdown droht: US-Kongress streitet über den Haushalt",
                "2026-12-29T13:30:00Z | dpa-AFX | Inflation in Deutschland sinkt auf 1,9 Prozent", "2026-12-29T13:40:00Z | Reuters | US consumer prices rise faster than expected");
        Clock clock = Clock.fixed(CaseFixture.NOW, ZoneOffset.UTC);
        EventCalendar calendar = new EventCalendar(clock);
        // One source names the day alone, the other an expectation the evening compares with.
        calendar.record(List.of(release("Germany", today, "Inflation Rate YoY", null), release("United States", today, "Inflation Rate YoY", new EventDetails.Reading(new BigDecimal("3.1"), "%", ""))));
        Companies known = Companies.bundled(Industries.bundled());
        market.services.provide(WorldImpact.class, new WorldImpact(cases, new ImpactChain(ImpactRules.bundled(), known, cases.countries(), isin -> List.of()),
                new CaseMoves(company -> Optional.empty(), known, clock), List::of, words -> Optional.empty(), companies -> { },
                new CaseDates(new WorldDates("Demo", () -> list, clock), () -> Optional.of(calendar), WorldTopics.bundled(), HeadlinePlaces.bundled(), clock), clock, DailyFixtures.BERLIN));

        List<DailyInputs.Affair> evening = read(DailyKind.EVENING, CaseFixture.NOW).world().affairs();
        assertEquals(List.of("Ölpreis: Anhörung zu Demozöllen", "Inflation in Deutschland: Inflation Deutschland", "Rüstungsausgaben: NATO-Demogipfel"),
                evening.stream().map(affair -> affair.title() + ": " + (affair.occasion() == null ? "" : affair.occasion().title())).toList());
        assertEquals(new DailyInputs.Occasion("Anhörung zu Demozöllen", "Demo-Kanzlei", "https://demo.invalid/termin"), evening.getFirst().occasion());
        assertEquals(1, evening.getLast().reports(), "eine einzelne Meldung genügt am Tag des Gipfels");
        assertTrue(read(DailyKind.BEFORE_NEW_YORK, CaseFixture.NOW).world().affairs().stream().allMatch(affair -> affair.occasion() == null), "am Nachmittag steht er noch bei den Terminen");
    }

    private static MarketEvent release(String country, LocalDate day, String title, EventDetails.Reading expected) {
        return new MarketEvent(EventKind.ECONOMIC_RELEASE, EventSubject.country(country), EventTiming.on(day, MarketPhase.UNKNOWN, DailyFixtures.BERLIN), EventStatus.CONFIRMED,
                new EventSource("Demo", "https://demo.invalid/kalender", CaseFixture.NOW), "", new EventDetails.Economic(title, null, expected, null));
    }

    private static WorldDates.Entry due(LocalDate day, LocalTime time, String title, String... cases) {
        return new WorldDates.Entry(day, day, time, DailyFixtures.BERLIN, EventKind.POLITICS, "USA", title, true, Set.of(cases), "Danach steht mehr fest.", "Demo-Kanzlei", "https://demo.invalid/termin");
    }

    @Test void whatIsMissingCostsItsOwnPartOnly() {
        DailyDesk whole = market.desk(List.of(DAX));
        market.prices(CAR, EVENING, bar(MONDAY, "50"), bar(TUESDAY, "49"));
        market.watches(CAR);
        DailyDesk broken = new DailyDesk(whole.overview(), whole.venues(), whole.watchlists(), whole.practising(), () -> false, () -> null, whole.indexes(),
                (index, sessions) -> { throw new IllegalStateException("Zeitüberschreitung"); }, whole.early(), since -> { throw new IllegalStateException("Keine Nachrichten"); },
                whole.ratings(), whole.identified(), whole.ideas(), whole.source(), whole.services(), whole.zone());
        DailyInputs in = new DeskDailySources(broken).read(DailyKind.EVENING, EVENING, step -> { });
        assertEquals(-2, only(in).percent(), 1e-9);
        assertEquals(List.of(), in.markets());
        assertNull(in.world());
        assertEquals(2, in.gaps().size(), in.gaps().toString());
        assertTrue(in.gaps().getFirst().contains("Demo-Broker"));
        assertEquals("Der Stand des DAX fehlt.", in.gaps().getLast());
    }

    @Test void aSecurityOnTwoListsIsReadOnce() {
        market.prices(CAR, EVENING, bar(MONDAY, "50"), bar(TUESDAY, "49"));
        market.holds(CAR, "4");
        market.watches(new Instrument("ANDERE-NUMMER", CAR.name(), "", "EUR", CAR.isin(), "", BigDecimal.ONE, List.of()));
        DailyInputs in = read(DailyKind.EVENING, EVENING);
        assertTrue(only(in).held());
        assertEquals(List.of(), in.gaps());
    }

    @Test void knownNamesAreWholeAndLongEnough() {
        market.watches(CAR);
        market.watches(share("US000DEMO333", "3M Co.", "MMM", "USD"));
        var names = new DeskDailySources(market.desk(List.of(DAX, DOW))).knownNames();
        assertTrue(names.contains("Demo Autobau") && names.contains("Dow Jones"), names.toString());
        assertTrue(names.stream().noneMatch(name -> name.length() < 4), names.toString());
    }
}
