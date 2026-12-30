package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DepotCardTest {
    private static final String ALPHA = "XX000000DE01", BETA = "XX000000DE02", CALL = "XX000000DE03", SHARE = "XX000000US01";
    private final TodayMarket market = new TodayMarket("2026-03-04T13:30:00");
    private Map<String, Underlyings.Behind> behind = Map.of();

    DepotCardTest() {
        market.add(ALPHA, "Demo Alpha AG Namens-Aktien o.N.", "EUR");
        market.add(BETA, "Demo Beta AG", "EUR");
        market.add(CALL, "Demo Call 120 auf Demo Chip", "EUR");
        market.add(SHARE, "Demo Chip Corp.", "USD");
        market.price(ALPHA, 102, 100, "2026-03-04T13:29:00");
        market.price(BETA, 48.5, 50, "2026-03-04T13:29:00");
        market.price(CALL, 1.5, 1.25, "2026-03-04T13:29:00");
        market.price(SHARE, 121, 118, "2026-03-04T13:29:00");
    }

    private DepotCard card(DepotSource.Depot depot) {
        return new DepotCard(() -> Optional.ofNullable(depot), market.instruments(), market.quotes(), (Instrument security) -> Optional.ofNullable(behind.get(security.isin())));
    }

    private static DepotSource.Depot depot(List<AccountPosition> positions, BrokerOrder... orders) {
        return new DepotSource.Depot("Depot", "EUR", null, positions, List.of(orders), List.of());
    }

    private static BrokerOrder order(String isin, OrderDraft.Side side, Double limit, Double stop) {
        return new BrokerOrder("O-" + isin + side, "I-" + isin, "ETR", side, "LIMIT", BigDecimal.TEN, limit == null ? null : BigDecimal.valueOf(limit),
                stop == null ? null : BigDecimal.valueOf(stop), "", OrderLifecycleStatus.ACTIVE, OrderActionState.NONE, null, List.of(), null, null);
    }

    private static TodayLine line(TodayContent content, String key) {
        return content.lines().stream().filter(line -> line.key().equals(key)).findFirst().orElseThrow(() -> new AssertionError(key + " fehlt: " + content.lines()));
    }

    @Test
    void theHeadSaysWhatItIsWorthAndWhatTodayBrought() {
        TodayContent content = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90), TodayMarket.position(BETA, 20, 55)))).load(market.moment());
        TodayLine head = content.head();
        // 10 × 102 + 20 × 48.50, yesterday 1,000 + 1,000.
        assertEquals("1.990,00 €", head.value());
        assertEquals("heute", head.lead());
        assertEquals("−10,00 € (−0,50 %)", head.change());
        assertEquals(TodayLine.Trend.DOWN, head.trend());
        assertEquals("Gesamt −10,00 € (−0,50 %)", head.note());
        assertEquals(PanelKind.PORTFOLIO, head.target().window());
        TodayLine best = line(content, "best");
        assertEquals("Stärkster", best.lead());
        assertEquals("Demo Alpha AG", best.text());
        assertEquals("+2,00 %", best.change());
        assertTrue(best.detail().contains("Seit dem Kauf +13,33 %"), best.detail());
        assertEquals("Demo Beta AG", line(content, "worst").text());
        assertFalse(content.pending());
    }

    @Test
    void aWarrantIsToldWithTheShareBehindItAndItsEnd() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 3, 20), null));
        TodayContent content = card(depot(List.of(TodayMarket.position(CALL, 1000, 1)))).load(market.moment());
        TodayLine best = line(content, "best");
        assertEquals("Demo Chip Corp. +2,54 %", best.note());
        assertEquals("+20,00 %", best.change());
        TodayLine ending = line(content, "ending");
        assertEquals("Läuft aus", ending.lead());
        assertEquals("in 16 Tagen", ending.value());
        assertTrue(ending.detail().contains("letzter Tag Freitag, 20. März"), ending.detail());
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 9, 18), null));
        assertTrue(card(depot(List.of(TodayMarket.position(CALL, 1000, 1)))).load(market.moment()).lines().stream().noneMatch(line -> line.key().equals("ending")));
    }

    @Test
    void theClosestStopOrKnockOutIsNamedOnlyWhileItIsClose() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), null, new BigDecimal("115")));
        List<AccountPosition> held = List.of(TodayMarket.position(ALPHA, 10, 90), TodayMarket.position(CALL, 100, 1));
        TodayLine near = line(card(depot(held, order(ALPHA, OrderDraft.Side.SELL, null, 90.0))).load(market.moment()), "near");
        assertEquals("Nah am Knock-out", near.lead());
        assertEquals("noch 5,0 %", near.value());
        assertTrue(near.detail().contains("der Basiswert steht bei 121,00 $"), near.detail());
        near = line(card(depot(held, order(ALPHA, OrderDraft.Side.SELL, null, 101.0))).load(market.moment()), "near");
        assertEquals("Nah am Stopp", near.lead());
        assertEquals("noch 1,0 %", near.value());
        behind = Map.of();
        assertTrue(card(depot(held, order(ALPHA, OrderDraft.Side.SELL, null, 80.0))).load(market.moment()).lines().stream().noneMatch(line -> line.key().equals("near")));
    }

    @Test
    void openOrdersAreCountedAndNamed() {
        TodayContent content = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90)), order(BETA, OrderDraft.Side.BUY, 45.0, null), order(ALPHA, OrderDraft.Side.SELL, 120.0, null)))
                .load(market.moment());
        TodayLine orders = line(content, "orders");
        assertEquals("2 offene Orders", orders.text());
        assertEquals("Kauf Demo Beta AG und 1 weitere", orders.note());
        assertEquals(PanelKind.ORDERS, orders.target().window());
        assertTrue(content.lines().size() <= 5);
    }

    @Test
    void whatIsQuotedInAnotherCurrencyIsLeftOutOfTodayAndThatIsSaid() {
        TodayContent content = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90), TodayMarket.position(SHARE, 5, 100)))).load(market.moment());
        assertEquals("+20,00 €", content.head().change().substring(0, 8));
        assertTrue(content.head().detail().contains("ohne einen Wert, für den kein Kurs in EUR vorliegt"), content.head().detail());
    }

    @Test
    void onTheMorningAfterTheDayIsCalledYesterday() {
        market.now = TodayMarket.berlin("2026-03-05T07:30:00");
        TodayContent content = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90)))).load(market.moment());
        assertEquals("gestern", content.head().lead());
        assertEquals("", line(content, "best").lead());
    }

    @Test
    void anUnknownDepotIsWaitedForAndAnEmptyOneSaysSo() {
        assertTrue(card(null).load(market.moment()).pending());
        TodayContent empty = card(depot(List.of())).load(market.moment());
        assertEquals("Noch keine Werte im Depot.", empty.empty());
        assertFalse(empty.pending());
    }
}
