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
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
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
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    private TradeIdea idea(String id) {
        IdeaSecurity security = new IdeaSecurity(ALPHA, "I-" + ALPHA, "", "Demo Alpha AG", "EUR", "de", "");
        return new TradeIdea(id, security, Horizon.WEEKS, market.now, LocalDate.of(2026, 3, 3), BigDecimal.valueOf(100), PriceLevels.of(100, 95, 112), "Rücksetzer im Aufwärtstrend.",
                List.of(new IdeaReason("ruecksetzer", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend", "Tageskurse", 30)), List.of(), "Schluss unter 95 €", List.of(), null,
                List.of("ruecksetzer"), TradeIdea.RULES, List.of(), List.of());
    }

    private IdeaBoard board(List<IdeaEntry> buy, List<WatchIdea> watch) {
        return new IdeaBoard(market.now, LocalDate.of(2026, 3, 3), buy, List.of(), watch, List.of(), 40, 12, List.of());
    }

    private TodayContent ideas(IdeaBoard board, boolean running) {
        return new IdeasCard(() -> Optional.of(new IdeasCard.Ideas(board, running)), market.instruments()).load(market.moment());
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
    }

    @Test
    void withoutAnIdeaThatIsSaidPlainly() {
        assertEquals("Heute nichts, was sich aufdrängt.", ideas(board(List.of(), List.of()), false).empty());
        WatchIdea watch = new WatchIdea(new IdeaSecurity(BETA, "I-" + BETA, "", "Demo Beta AG", "EUR", "de", ""), true, BigDecimal.valueOf(55), true, "Steht knapp unter dem Hoch.",
                List.of(), null, BigDecimal.valueOf(54), LocalDate.of(2026, 3, 3), List.of("ausbruch"), 20);
        TodayContent content = ideas(board(List.of(), List.of(watch)), false);
        assertEquals("Heute nichts, was sich aufdrängt.", content.lines().get(0).text());
        assertEquals("Demo Beta AG", content.lines().get(1).text());
        assertFalse(content.lines().get(1).note().isEmpty());
    }

    @Test
    void beforeTheFirstRunTheCardWaitsAndWithoutTheServiceItIsMissing() {
        assertTrue(ideas(IdeaBoard.empty(), true).pending());
        assertFalse(ideas(IdeaBoard.empty(), false).visible());
        assertFalse(new IdeasCard(Optional::empty, market.instruments()).load(market.moment()).visible());
    }

    // ---- alarms

    private AlertView alert(String id, AlertView.State state, AlertHit hit, Distance distance) {
        Alert alert = new Alert(id, market.instrument(ALPHA), market.listings.get(ALPHA), PriceCondition.above(BigDecimal.valueOf(110)), "", "", "", false, null, true, false, market.now,
                BigDecimal.valueOf(100), AlertMemory.EMPTY, null, hit);
        return new AlertView(alert, state, "", null, BigDecimal.valueOf(110), distance, null);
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
        assertEquals("Nichts ist stark gefallen.", pullbacks(PullbackList.State.READY, fallen(BETA, -1.1)).empty());
        assertTrue(pullbacks(PullbackList.State.LOADING).pending());
        assertFalse(pullbacks(PullbackList.State.UNKNOWN).visible());
        assertFalse(new PullbacksCard(Optional::empty).load(market.moment()).visible());
    }
}
