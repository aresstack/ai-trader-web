package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayLine.Trend;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The cards that only repeat in short what another service has worked out. */
class IdeaAlertPullbackCardTest {
    private static final String ALPHA = "XX000000DE01", BETA = "XX000000DE02";
    private final TodayMarket market = new TodayMarket("2026-03-04T13:30:00");

    IdeaAlertPullbackCardTest() {
        market.add(ALPHA, "Demo Alpha AG", "EUR");
        market.add(BETA, "Demo Beta AG", "EUR");
    }

    // ---- ideas

    private TradeIdea idea(String id, IdeaProduct... products) {
        IdeaSecurity security = new IdeaSecurity(ALPHA, "I-" + ALPHA, "", "Demo Alpha AG", "EUR", "de", "");
        return new TradeIdea(id, security, Horizon.WEEKS, market.now, LocalDate.of(2026, 3, 3), BigDecimal.valueOf(100), PriceLevels.of(100, 95, 112), "Rücksetzer im Aufwärtstrend.",
                List.of(new IdeaReason("ruecksetzer", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend", "Tageskurse", 30)), List.of(), "Schluss unter 95 €", List.of(), null,
                List.of("ruecksetzer"), TradeIdea.RULES, List.of(), List.of(), List.of(products));
    }

    /** A call on the share: 0.90 to buy, 1.60 at the target, 0.50 at the stop. */
    private static IdeaProduct call() {
        LocalDate day = LocalDate.of(2026, 3, 4);
        DerivativeTerms terms = new DerivativeTerms(new InstrumentRef("", "DEMO01", "", "Call"), ProductType.CLASSIC_CALL, Optional.empty(), "EUR", "EUR", BigDecimal.valueOf(105), null, null,
                new BigDecimal("0.1"), LocalDate.of(2026, 9, 18), LocalDate.of(2026, 9, 18), null, false, false, "Demobank", Set.of(), "", null);
        return new IdeaProduct(TraderProfile.Product.WARRANT, terms, null, 0.3, 0.02, day, 100, 0.9, 0.02, day.plusDays(42), 1.6, 0.5);
    }

    private static PositionAdvice advice(String isin, String name, String product, boolean practice, PositionAdvice.Action action) {
        HeldPosition position = new HeldPosition(new IdeaSecurity(isin, "I-" + isin, "", name, "EUR", "de", ""), product, BigDecimal.TEN, -8.0, null, null, null, practice, "");
        return new PositionAdvice(position, action, "Der Kurs steht unter dem Stopp.", List.of(), List.of(), null, null, null, List.of());
    }

    private IdeaBoard board(List<IdeaEntry> buy, List<WatchIdea> watch) {
        return new IdeaBoard(market.now, LocalDate.of(2026, 3, 3), buy, List.of(), watch, List.of(), 40, 12, List.of());
    }

    private TodayContent ideas(IdeaBoard board, boolean running) {
        return ideas(board, running, "");
    }

    private TodayContent ideas(IdeaBoard board, boolean running, String missing) {
        return new IdeasCard(() -> Optional.of(new IdeasCard.Ideas(board, running, missing, TraderProfile.Product.WARRANT)), market.instruments()).load(market.moment());
    }

    @Test
    void threeIdeasAtMostEachLeadingToItself() {
        List<IdeaEntry> many = new ArrayList<>();
        for (int i = 1; i <= 5; i++) many.add(IdeaEntry.open(idea("idee-" + i)));
        TodayContent content = ideas(board(many, List.of()), false);
        assertEquals(3, content.lines().size());
        TodayLine line = content.lines().get(0);
        assertEquals("Demo Alpha AG", line.text());
        assertEquals(PanelKind.IDEAS, line.target().window());
        assertEquals("idee-1", line.target().reference());
        assertEquals("I-" + ALPHA, line.target().instrument().id());
        assertTrue(line.detail().contains("Risiko 5,0 %, Chance 12,0 %"), line.detail());
        assertEquals("Chance 12,0 %", line.value(), "without a product the figures are those of the share");
        assertEquals("Risiko 5,0 %", line.change());
        assertEquals(Trend.NONE, line.trend(), "a chance is no price move and so has no colour");
    }

    @Test
    void whoBuysWarrantsSeesTheWarrantAndItsFigures() {
        TodayLine line = ideas(board(List.of(IdeaEntry.open(idea("idee-1", call()))), List.of()), false).lines().get(0);
        assertTrue(line.note().startsWith("Call 105 €, September 2026"), line.note());
        assertEquals("Chance 78 %", line.value());
        assertEquals("Risiko 44 %", line.change());
        assertTrue(line.detail().contains("Aktie: Risiko 5,0 %, Chance 12,0 %"), line.detail());
    }

    @Test
    void aPositionToSellIsNamedTheRealOneFirstOneToKeepIsNot() {
        List<PositionAdvice> held = List.of(advice(BETA, "Demo Beta AG", "", true, PositionAdvice.Action.EXIT), advice(ALPHA, "Demo Alpha AG", "Call Demo Alpha", false, PositionAdvice.Action.EXIT),
                advice(BETA, "Demo Beta AG", "", false, PositionAdvice.Action.EXIT), advice(BETA, "Demo Beta AG", "", false, PositionAdvice.Action.LET_RUN));
        TodayContent content = ideas(new IdeaBoard(market.now, LocalDate.of(2026, 3, 3), List.of(), held, List.of(), List.of(), 40, 12, List.of()), false);
        assertEquals(List.of("Heute nichts, was sich aufdrängt.", "Call Demo Alpha und eine weitere"), content.lines().stream().map(TodayLine::text).toList());
        TodayLine line = content.lines().get(1);
        assertEquals("Aussteigen", line.lead());
        assertEquals(ALPHA, line.target().reference());
        assertFalse(line.note().contains("Übungskonto"), "practice and real money are never put together");
        TodayContent practised = ideas(new IdeaBoard(market.now, LocalDate.of(2026, 3, 3), List.of(), held.subList(0, 1), List.of(), List.of(), 40, 12, List.of()), false);
        assertTrue(practised.lines().get(1).note().startsWith("Übungskonto: "), practised.lines().get(1).note());
        assertEquals("Heute nichts, was sich aufdrängt.", ideas(new IdeaBoard(market.now, LocalDate.of(2026, 3, 3), List.of(), held.subList(3, 4), List.of(), List.of(), 40, 12, List.of()),
                false).empty());
    }

    @Test
    void withoutAnIdeaThatIsSaidPlainly() {
        assertEquals("Heute nichts, was sich aufdrängt.", ideas(board(List.of(), List.of()), false).empty());
        IdeaBoard blind = new IdeaBoard(market.now, null, List.of(), List.of(), List.of(), List.of(), 0, 0, List.of("Ohne Verbindung"));
        assertEquals(TodayContent.NOTHING, ideas(blind, false), "without prices nobody has looked");
        assertEquals(TodayContent.PENDING, ideas(blind, true));
        WatchIdea watch = new WatchIdea(new IdeaSecurity(BETA, "I-" + BETA, "", "Demo Beta AG", "EUR", "de", ""), true, BigDecimal.valueOf(55), true, "Steht knapp unter dem Hoch.",
                List.of(), null, BigDecimal.valueOf(54), LocalDate.of(2026, 3, 3), List.of("ausbruch"), 20);
        TodayContent content = ideas(board(List.of(), List.of(watch)), false);
        assertEquals("Heute nichts, was sich aufdrängt.", content.lines().get(0).text());
        assertEquals("Demo Beta AG", content.lines().get(1).text());
        assertFalse(content.lines().get(1).note().isEmpty());
        assertEquals(BETA, content.lines().get(1).target().reference());
    }

    @Test
    void nobodySaysThatThereIsNothingWhileTheAnswerIsStillOpen() {
        TodayContent measuring = ideas(board(List.of(), List.of()), false, "alte Kurse werden noch ausgewertet");
        assertEquals("Noch nichts, was sich aufdrängt. Alte Kurse werden noch ausgewertet.", measuring.empty());
        assertTrue(measuring.pending());
        TodayContent running = ideas(board(List.of(), List.of()), true);
        assertEquals("Noch nichts, was sich aufdrängt.", running.empty());
        assertTrue(running.pending());
        // Prices are loaded for minutes at the very first start; the card says so instead of coming and going.
        TodayContent loading = ideas(IdeaBoard.empty(), false, "Kurse von 312 weiteren werden noch geladen");
        assertEquals("Noch nichts, was sich aufdrängt. Kurse von 312 weiteren werden noch geladen.", loading.empty());
        IdeaBoard held = new IdeaBoard(market.now, LocalDate.of(2026, 3, 3), List.of(), List.of(advice(ALPHA, "Demo Alpha AG", "", false, PositionAdvice.Action.EXIT)), List.of(), List.of(),
                40, 12, List.of());
        TodayContent lines = ideas(held, false, "neue Kurse kommen gleich dazu");
        assertEquals("Noch nichts, was sich aufdrängt.", lines.lines().get(0).text());
        assertEquals("Neue Kurse kommen gleich dazu.", lines.lines().get(0).note());
        assertTrue(lines.pending());
        assertFalse(ideas(board(List.of(IdeaEntry.open(idea("idee-1"))), List.of()), false, "alte Kurse werden noch ausgewertet").pending(), "an idea that stands there is an answer");
    }

    @Test
    void whatWasWorkedOutBeforeTheLastTurnOfTheDayIsNotTheAnswerOfToday() {
        Instant yesterday = market.now.minus(Duration.ofDays(1));
        TodayContent nothing = ideas(new IdeaBoard(yesterday, LocalDate.of(2026, 3, 2), List.of(), List.of(), List.of(), List.of(), 40, 12, List.of()), false);
        assertEquals("Noch nichts, was sich aufdrängt.", nothing.empty(), "the program was off, the next run comes in a moment");
        assertTrue(nothing.pending());
        TodayContent old = ideas(new IdeaBoard(yesterday, LocalDate.of(2026, 3, 2), List.of(IdeaEntry.open(idea("idee-1"))), List.of(), List.of(), List.of(), 40, 12, List.of()), false);
        assertEquals("Demo Alpha AG", old.lines().get(0).text());
        assertTrue(old.pending());
    }

    @Test
    void beforeTheFirstRunTheCardWaitsAndWithoutTheServiceItIsMissing() {
        assertTrue(ideas(IdeaBoard.empty(), true).pending());
        assertEquals(TodayContent.PENDING, ideas(IdeaBoard.empty(), false), "the first run comes by itself, so the card is asked again at once and not half a minute later");
        // The first run judges what is held before it looks for something to buy.
        TodayContent judged = ideas(new IdeaBoard(null, null, List.of(), List.of(advice(ALPHA, "Demo Alpha AG", "", false, PositionAdvice.Action.EXIT)), List.of(), List.of(), 0, 0, List.of()), true);
        assertEquals(List.of("Demo Alpha AG"), judged.lines().stream().map(TodayLine::text).toList());
        assertTrue(judged.pending());
        assertFalse(ideas(board(List.of(IdeaEntry.open(idea("idee-1"))), List.of()), true).pending(), "what stands there stays while a later run looks again");
        assertFalse(new IdeasCard(Optional::empty, market.instruments()).load(market.moment()).visible());
    }

    // ---- alarms

    private AlertView alert(String id, AlertView.State state, AlertHit hit, Distance distance) {
        Alert alert = new Alert(id, market.instrument(ALPHA), market.listings.get(ALPHA), PriceCondition.above(BigDecimal.valueOf(110)), "", "", "", false, null, true, false, market.now,
                BigDecimal.valueOf(100), AlertMemory.EMPTY, null, hit);
        return new AlertView(alert, state, "", null, BigDecimal.valueOf(110), distance, false, null);
    }

    @Test
    void triggeredAlarmsAndTheNearestAreShownTheRestIsNot() {
        AlertHit hit = new AlertHit(TodayMarket.berlin("2026-03-04T11:12:00"), BigDecimal.valueOf(110.2), "über 110 €", "Demo Alpha steht über 110 €.", "Seit heute früh +4 %", false, false);
        List<AlertView> all = List.of(alert("a", AlertView.State.FRESH, hit, null), alert("b", AlertView.State.ARMED, null, new Distance(1.8, "noch 1,8 %")), alert("c", AlertView.State.OFF, null, null),
                // It waits for something without a distance, so it is never near.
                alert("d", AlertView.State.ARMED, null, null));
        TodayContent content = new AlertsCard(() -> Optional.of(all)).load(market.moment());
        assertEquals(2, content.lines().size());
        TodayLine fresh = content.lines().get(0);
        assertEquals("11:12", fresh.lead());
        assertEquals("über 110 €", fresh.note());
        assertEquals("ausgelöst", fresh.value());
        assertEquals("noch 1,8 %", content.lines().get(1).value());
        assertEquals("b", content.lines().get(1).target().reference());
        assertFalse(new AlertsCard(Optional::empty).load(market.moment()).visible());
    }

    // ---- fallen shares

    private Pullback fallen(String isin, double percent) {
        PullbackStock stock = new PullbackStock(isin, market.instrument(isin).name(), market.instrument(isin), market.listings.get(isin), "", "de");
        PullbackDrop drop = new PullbackDrop(percent, 90, market.now, 100, LocalDate.of(2026, 3, 3), LocalDate.of(2026, 3, 4), LocalDate.of(2026, 3, 4), percent);
        return new Pullback(stock, PullbackSpan.TODAY, drop, List.of(100.0, 98.0, 90.0), null, null, CauseFinding.OPEN, null, null, null, null);
    }

    private TodayContent pullbacks(PullbackList.State state, Pullback... rows) {
        PullbackRadar radar = new PullbackRadar() {
            @Override public PullbackList list(PullbackUniverse universe, PullbackSpan span, int limit) {
                return new PullbackList(universe, span, List.of(rows), rows.length, new PullbackList.Progress(state, 40, 40, rows.length, 0, ""), "DAX", -0.4, LocalDate.of(2026, 3, 4), market.now);
            }

            @Override public PullbackList await(PullbackUniverse universe, PullbackSpan span, int limit, Duration patience) { return list(universe, span, limit); }
            @Override public Subscription follow(PullbackUniverse universe, PullbackSpan span, int limit, Consumer<PullbackList> onList) { throw new UnsupportedOperationException(); }
            @Override public Optional<PullbackCase> explain(Instrument instrument, PullbackSpan span) { return Optional.empty(); }
            @Override public Map<PullbackSpan, Double> changes(Instrument instrument) { return Map.of(); }
            @Override public Subscription examine(Instrument instrument, PullbackSpan span, Consumer<PullbackCase> onCase, Consumer<String> onProblem) { throw new UnsupportedOperationException(); }
            @Override public void mark(Pullback pullback, PullbackMark.Kind kind) { }
            @Override public List<PullbackReview> reviews() { return List.of(); }
        };
        return new PullbacksCard(() -> Optional.of(radar)).load(market.moment());
    }

    @Test
    void aRealFallIsNamedAnOrdinaryDayIsNot() {
        TodayContent content = pullbacks(PullbackList.State.READY, fallen(ALPHA, -10), fallen(BETA, -1.1));
        assertEquals(1, content.lines().size());
        TodayLine line = content.lines().get(0);
        assertEquals("Demo Alpha AG", line.text());
        assertEquals("−10,00 %", line.change());
        assertEquals(Trend.DOWN, line.trend());
        assertEquals(3, line.course().values().size());
        assertEquals(PanelKind.PULLBACKS, line.target().window());
        assertTrue(content.title().startsWith("Stark gefallen"), content.title());
        assertFalse(pullbacks(PullbackList.State.READY, fallen(BETA, -1.1)).visible(), "a quiet day leaves its place to the other cards");
        assertTrue(pullbacks(PullbackList.State.LOADING).pending());
        assertTrue(pullbacks(PullbackList.State.OFFLINE).pending(), "right after the connection the radar has not noticed it yet");
        assertFalse(pullbacks(PullbackList.State.UNKNOWN).visible());
        assertFalse(new PullbacksCard(Optional::empty).load(market.moment()).visible());
    }
}
