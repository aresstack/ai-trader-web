package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.research.screener.DemoMarkets;
import demo.ui.fx.trading.PlanObservation.Candidate;
import demo.ui.fx.trading.PlanObservation.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.trading.FxHarness.onFx;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.enter;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.fire;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.text;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a plan rests on is written down once and only ever added to. */
class PlanObservationsTest {
    private static final Instant NOW = TradingFixtures.NOW;
    @TempDir Path home;

    @Test void whatWasRecordedStaysAndLaterKnowledgeIsAppended() {
        Path file = home.resolve("plan-observations.json");
        PlanObservationStore store = new PlanObservationStore(file);
        Candidate date = new Candidate(Kind.EVENT, "event-1", "Quartalszahlen · DEMOA", "Demo-Kalender", NOW.minus(Duration.ofHours(3)),
                "12.03.2026 nach Börsenschluss, geschätzt", "12.03.2026 nach Börsenschluss, geschätzt");
        PlanObservation first = store.record("plan-1", 1, date, NOW);
        // The same thing of the same source is one observation, however often it is offered.
        assertEquals(first.id(), store.record("plan-1", 2, date, NOW.plusSeconds(60)).id());

        Instant later = NOW.plus(Duration.ofDays(2));
        assertTrue(store.noteChange(first.id(), "Termin jetzt: 19.03.2026", "19.03.2026", later));
        assertFalse(store.noteChange(first.id(), "Termin jetzt: 19.03.2026", "19.03.2026", later.plusSeconds(60)));

        PlanObservation held = new PlanObservationStore(file).of("plan-1").get(0);
        assertEquals("12.03.2026 nach Börsenschluss, geschätzt", held.knownDate());
        assertEquals("Demo-Kalender", held.source());
        assertEquals(NOW.minus(Duration.ofHours(3)), held.dataAsOf());
        assertEquals(NOW, held.recordedAt());
        assertEquals(1, held.planVersion());
        assertEquals(List.of(new PlanObservation.Change(later, "Termin jetzt: 19.03.2026", "19.03.2026")), held.changes());
        assertTrue(new PlanObservationStore(file).of("another-plan").isEmpty());
    }

    @Test void theDistanceToTheSectorNamesSourceAndDataTime() throws InterruptedException {
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            MarketFacts market = demo.full(DemoMarkets.US);
            StockFacts share = market.stocks().stream().filter(stock -> stock.sector().isPresent()).findFirst().orElseThrow();
            Candidate gap = PlanObservationSources.sector(market, share.isin()).orElseThrow();
            assertEquals(Kind.SECTOR, gap.kind());
            assertTrue(gap.text().startsWith("Abstand zur Branche " + share.sector().orElseThrow().label() + ": "), gap.text());
            assertTrue(gap.text().contains(" Prozentpunkte in einer Woche") && gap.text().endsWith(" in einem Monat"), gap.text());
            assertTrue(gap.source().contains(market.label()), gap.source());
            assertEquals(market.readAt().orElseThrow(), gap.dataAsOf());
            assertEquals(market.value(share, Measure.AGAINST_SECTOR_WEEK, 0), Double.parseDouble(gap.state()), 0.006);
            // The distance moves daily: it counts as changed once it is a whole point away from what was noted.
            PlanObservation held = PlanObservationStore.inMemory().record("plan-1", 1,
                    new Candidate(Kind.SECTOR, gap.key(), gap.text(), gap.source(), gap.dataAsOf(), "", "1.5"), NOW);
            assertFalse(PlanObservationSources.differs(held, new Candidate(Kind.SECTOR, gap.key(), "", "", null, "", "2.4")));
            assertTrue(PlanObservationSources.differs(held, new Candidate(Kind.SECTOR, gap.key(), "", "", null, "", "2.5")));
            assertTrue(PlanObservationSources.differs(held, new Candidate(Kind.SECTOR, gap.key(), "", "", null, "", "0.49")));
            // A share the market does not know yields nothing rather than a guess.
            assertTrue(PlanObservationSources.sector(market, "XX0000000000").isEmpty());
        }
    }

    @Test void aRecordedDateIsFollowedHoweverOldItIs() {
        EventCalendar calendar = new EventCalendar(TradingFixtures.clock());
        EventSubject company = EventSubject.company("DEMOA", null, "Demo Industrie AG");
        LocalDate past = LocalDate.of(2026, 1, 15);
        calendar.record(List.of(MarketEvent.earnings(company, EventTiming.us(past, MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED,
                EventSource.of("Demo-Kalender", NOW.minus(Duration.ofDays(60))))));
        com.aresstack.aitrader.application.research.ResearchServices research = new com.aresstack.aitrader.application.research.ResearchServices();
        research.provide(EventCalendar.class, calendar);
        PlanObservationSources sources = new PlanObservationSources(research, TradingFixtures.clock());
        com.aresstack.aitrader.domain.trading.InstrumentRef underlying = com.aresstack.aitrader.domain.trading.InstrumentRef.of(TradingTestDesk.UNDERLYING);

        // Long past: not offered as something new.
        assertTrue(sources.candidates(underlying, TradingTestDesk.UNDERLYING, java.util.Set.of()).isEmpty());
        // But once the plan holds it, it is still looked up, so a later correction is not missed.
        String key = PlanObservationSources.eventKey(calendar.all().get(0));
        List<Candidate> followed = sources.candidates(underlying, TradingTestDesk.UNDERLYING, java.util.Set.of(key));
        assertEquals(1, followed.size());
        assertEquals(key, followed.get(0).key());
    }

    /** The calendar drops a guessed day on which nothing came. A plan that holds it still hears of the real one. */
    @Test void aGuessedDayThatPassedLeadsToTheRealOne() {
        EventCalendar calendar = new EventCalendar(TradingFixtures.clock());
        EventSubject company = EventSubject.company("DEMOA", null, "Demo Industrie AG");
        String guessed = calendar.record(List.of(MarketEvent.earnings(company, EventTiming.us(LocalDate.of(2026, 2, 20), MarketPhase.UNKNOWN), EventStatus.ESTIMATED,
                EventSource.of("Demo-Kalender", NOW.minus(Duration.ofDays(60)))))).getFirst().eventId();
        String key = PlanObservationSources.eventKey(calendar.entry(guessed).orElseThrow());
        com.aresstack.aitrader.application.research.ResearchServices research = new com.aresstack.aitrader.application.research.ResearchServices();
        research.provide(EventCalendar.class, calendar);
        PlanObservationSources sources = new PlanObservationSources(research, TradingFixtures.clock());
        com.aresstack.aitrader.domain.trading.InstrumentRef underlying = com.aresstack.aitrader.domain.trading.InstrumentRef.of(TradingTestDesk.UNDERLYING);
        assertTrue(sources.candidates(underlying, TradingTestDesk.UNDERLYING, java.util.Set.of(key)).isEmpty());

        calendar.record(List.of(MarketEvent.earnings(company, EventTiming.us(LocalDate.of(2026, 3, 19), MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED,
                EventSource.of("Demo-Kalender", NOW.minus(Duration.ofHours(1))))));
        Candidate real = sources.candidates(underlying, TradingTestDesk.UNDERLYING, java.util.Set.of(key)).getFirst();
        assertEquals(key, real.key());
        assertTrue(real.knownDate().startsWith("19.03.2026"), real.knownDate());
    }

    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    @Test void aPlanKeepsTheDateKnownThenAndMarksTheMove() throws Exception {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        TradingDesk desk = TradingTestDesk.desk(data, new FixtureCostPlanning(TradingFixtures.tariff()), new TradingTestDesk.Plans());
        EventCalendar calendar = new EventCalendar(TradingFixtures.clock());
        EventSubject company = EventSubject.company("DEMOA", null, "Demo Industrie AG");
        LocalDate planned = LocalDate.of(2026, 3, 12);
        calendar.record(List.of(MarketEvent.earnings(company, EventTiming.us(planned, MarketPhase.AFTER_CLOSE), EventStatus.ESTIMATED,
                EventSource.of("Demo-Kalender", NOW.minus(Duration.ofHours(3))))));
        try (FxHarness fx = FxHarness.create(home, desk, Map.of(TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING)))) {
            fx.context.research().provide(EventCalendar.class, calendar);
            TradePlanView view = onFx(() -> new TradePlanView(fx.context, fx.workspace));
            fx.show(view, Theme.DARK, 1000, 900);
            onFx(() -> {
                TradingActions.planFor(fx.context, fx.workspace, TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING,
                        "Demo-Meldung: Auftragseingang unter Erwartung", "Demo-Agentur", NOW.minus(Duration.ofHours(1)));
                // Before the plan is kept there is nothing to look at, and the word for the page says why.
                view.details().turnTo(PlanDetails.Page.OBSERVATIONS);
                assertFalse(view.details().shows(PlanDetails.Page.OBSERVATIONS));
                enter(view, "#plan-entry", "100");
                enter(view, "#plan-stop", "96");
                enter(view, "#plan-target", "108");
                fire(view, "#plan-save");
                view.details().turnTo(PlanDetails.Page.OBSERVATIONS);
                return null;
            });
            onFx(() -> {
                // The triggering message and the date known at planning are recorded without a further click.
                List<PlanObservation> held = view.observations().observations();
                assertEquals(List.of(Kind.NEWS, Kind.EVENT), held.stream().map(PlanObservation::kind).toList());
                assertEquals("Nachricht: Demo-Meldung: Auftragseingang unter Erwartung", text(view, "#obs-0-text"));
                assertEquals("Demo-Agentur · Stand vom 02.03.2026", text(view, "#obs-0-origin"));
                String date = text(view, "#obs-1-text");
                assertTrue(date.contains("12.03.2026") && date.contains("geschätzt"), date);
                assertEquals("Demo-Kalender · Stand vom 02.03.2026", text(view, "#obs-1-origin"));
                assertEquals(null, view.lookup("#obs-1-change-0"));

                // An own note with its source.
                type(view, "#obs-text", "Wettbewerber meldet am Vortag");
                type(view, "#obs-source", "Eigene Notiz");
                fire(view, "#obs-add");
                assertEquals(3, view.observations().observations().size());
                return null;
            });
            String before = onFx(() -> text(view, "#obs-1-text"));

            // The source moves the date after the plan was made.
            calendar.record(List.of(MarketEvent.earnings(company, EventTiming.us(planned.plusDays(7), MarketPhase.AFTER_CLOSE),
                    EventStatus.CONFIRMED, EventSource.of("Demo-Kalender", NOW.plus(Duration.ofHours(1))))));
            onFx(() -> {
                look(view);
                return null;
            });
            onFx(() -> {
                assertEquals(before, text(view, "#obs-1-text"));
                String change = text(view, "#obs-1-change-0");
                assertTrue(change.startsWith("Geändert: "), change);
                assertTrue(change.contains("Termin jetzt: 19.03.2026"), change);
                assertTrue(change.contains("(bei der Planung: 12.03.2026"), change);
                assertTrue(view.lookup("#obs-1-change-0").getStyleClass().contains("plan-observation-change"));
                PlanObservation held = view.observations().observations().get(1);
                assertTrue(held.knownDate().startsWith("12.03.2026"), held.knownDate());
                assertEquals(NOW.minus(Duration.ofHours(3)), held.dataAsOf());
                // Looking again adds nothing while nothing moved.
                look(view);
                assertEquals(1, view.observations().observations().get(1).changes().size());
                return null;
            });
            onFx(() -> {
                UiPreview.write(view, "plan-observations-dark.png");
                view.close();
                return null;
            });
            assertTrue(Files.exists(home.resolve("trading/desktop/plan-observations-demo.json")));
        }
    }

    /** Comes back to the page, which looks again at what is known now. */
    private static void look(TradePlanView view) {
        view.details().turnTo(PlanDetails.Page.HISTORY);
        view.details().turnTo(PlanDetails.Page.OBSERVATIONS);
    }
}
