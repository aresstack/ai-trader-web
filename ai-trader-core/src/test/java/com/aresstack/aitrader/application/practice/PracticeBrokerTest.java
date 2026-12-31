package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.OrderTradingPort.OrderRejectedException;
import com.aresstack.aitrader.application.trading.cost.OrderOutlook;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.TrailingOffset;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.application.practice.ScriptedMarket.NEW_YORK;
import static com.aresstack.aitrader.application.practice.ScriptedMarket.XETRA;
import static com.aresstack.aitrader.application.practice.ScriptedMarket.d;
import static com.aresstack.aitrader.domain.OrderDraft.Side.BUY;
import static com.aresstack.aitrader.domain.OrderDraft.Side.SELL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Orders with play money against prices a test moves by hand. */
class PracticeBrokerTest {
    private final ScriptedMarket market = new ScriptedMarket();
    private final PracticeStore store = PracticeStore.inMemory();
    private PracticeBroker broker;
    private AccountId account;
    private final List<PracticeEvent> events = new ArrayList<>();
    private int requests;

    @BeforeEach void start() {
        market.tariff = Money.eur("10");
        broker = open();
        account = broker.accounts().getFirst();
        market.quote(XETRA, "99", "100");
    }

    private PracticeBroker open() {
        PracticeBroker opened = new PracticeBroker(store, market, Runnable::run);
        opened.onEvent(events::add);
        opened.attach(market);
        return opened;
    }

    private static OrderDraft.Builder draft(OrderDraft.Side side, OrderDraft.Type type, String quantity) {
        return OrderDraft.builder(XETRA, side, type, d(quantity));
    }

    private BrokerOrder place(OrderDraft.Builder draft) {
        return broker.place(account, "request-" + ++requests, draft.build());
    }

    private BrokerOrder order(BrokerOrder placed) {
        return broker.order(account, placed.id()).orElseThrow();
    }

    private String reason(BrokerOrder placed) {
        return broker.practiceOrders(account).stream().filter(entry -> entry.id().equals(placed.id())).findFirst().orElseThrow().waitingFor();
    }

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, d(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private BigDecimal cash() {
        return broker.cash(account).getFirst().amount();
    }

    private void next(Duration time) {
        market.pass(time);
        broker.tick();
    }

    // ── Buying, selling, valuing ────────────────────────────────

    @Test void anAccountIsThereFromTheStart() {
        assertEquals("Übungskonto", broker.name(account));
        same("10000", cash());
        same("0", broker.report(account).result());
        assertTrue(broker.portfolio(account).positions().isEmpty());
    }

    @Test void aMarketOrderBuysAtTheAskAndThePositionIsWorthItsBid() {
        BrokerOrder bought = place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        assertEquals(OrderLifecycleStatus.FILLED, bought.status());
        same("100", bought.averageExecutionPrice());
        same("8990", cash());
        same("990", broker.portfolio(account).netValue());
        PracticeReport report = broker.report(account);
        same("-20", report.result());
        same("-20", report.openResult());
        same("-0.20", report.resultPercent());
        same("10", report.fees());
        // The cost of the position contains the fee, so the depot shows the result after fees.
        same("101", broker.portfolio(account).positions().getFirst().averageCost());
    }

    /** The line in the chart stands at the price that was paid, without fees and only for what is still held. */
    @Test void thePurchasePriceIsThatOfThePiecesStillHeld() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        market.quote(XETRA, "109", "110");
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        same("105", broker.positions(account).getFirst().entry());
        assertTrue(broker.positions(account).getFirst().averageCost().compareTo(d("105")) > 0, "the cost contains the fees");
        place(draft(SELL, OrderDraft.Type.MARKET, "10"));
        // What was bought first is sold first.
        same("110", broker.positions(account).getFirst().entry());
    }

    @Test void sellingBringsTheBidAndTheResultIsAfterBothFees() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        market.quote(XETRA, "120", "121");
        BrokerOrder sold = place(draft(SELL, OrderDraft.Type.MARKET, "10"));
        assertEquals(OrderLifecycleStatus.FILLED, sold.status());
        PracticeReport report = broker.report(account);
        same("180", report.realisedResult());
        same("180", report.result());
        same("0", report.openResult());
        same("10180", report.total());
    }

    @Test void aValueInDollarsIsConverted() {
        market.rates.put("USD", d("1.25"));
        market.quote(NEW_YORK, "124", "125");
        BrokerOrder bought = broker.place(account, "usd", OrderDraft.builder(NEW_YORK, BUY, OrderDraft.Type.MARKET, d("10")).build());
        assertEquals(OrderLifecycleStatus.FILLED, bought.status());
        same("8990", cash());
        same("992", broker.portfolio(account).netValue());
        market.rates.clear();
        assertEquals(1, broker.bookings(account).stream().filter(line -> line.currency().equals("USD")).count());
    }

    /** London quotes in pence; read as pounds, everything would cost a hundred times as much. */
    @Test void penceAreHundredthsOfAPound() {
        for (String written : List.of("GBp", "GBX")) {
            Listing london = new Listing(new ListingId("DEMO-A@LON-" + written), "DEMO-A", "LON-" + written, "Demo London", written, BigDecimal.ONE);
            // 80 pence are one euro.
            market.rates.put("GBX", d("80"));
            market.rates.put("GBP", d("0.80"));
            market.quote(london, "1590", "1600");
            BigDecimal before = cash();
            BrokerOrder bought = broker.place(account, written, OrderDraft.builder(london, BUY, OrderDraft.Type.MARKET, d("10")).build());
            assertEquals(OrderLifecycleStatus.FILLED, bought.status());
            // 16,000 pence are 160 pounds or 200 euros, and the fee is 10.
            same("210", before.subtract(cash()));
        }
    }

    @Test void whatIsBookedAfterwardsCountsWithTheRateOfItsDay() {
        market.rates.put("USD", d("1.25"));
        market.quote(NEW_YORK, "124", "125");
        BrokerOrder waiting = broker.place(account, "usd", OrderDraft.builder(NEW_YORK, BUY, OrderDraft.Type.LIMIT, d("10")).limit(d("110"))
                .validity(OrderDraft.Validity.GOOD_TILL_CANCELLED).build());
        broker.close();
        market.minute(NEW_YORK, "2026-03-03T12:01:00Z", "112", "112", "109", "111");
        market.dividends.put("DEMO-A", List.of(new PracticeMarket.Dividend(LocalDate.of(2026, 3, 4), d("1.2"), "USD")));
        market.pastRates.put("USD2026-03-03", d("1.10"));
        market.pastRates.put("USD2026-03-04", d("1.20"));
        market.now = Instant.parse("2026-03-05T09:00:00Z");
        broker = open();
        broker.tick();
        assertEquals(OrderLifecycleStatus.FILLED, order(waiting).status());
        List<PracticeBooking> lines = broker.bookings(account);
        same("1.10", lines.stream().filter(line -> line.kind() == PracticeBooking.Kind.BUY).findFirst().orElseThrow().perEuro());
        same("10", lines.stream().filter(line -> line.kind() == PracticeBooking.Kind.DIVIDEND).findFirst().orElseThrow().cash());
    }

    @Test void aRateThatWasMissingIsTakenOverWhenItArrives() {
        market.quote(NEW_YORK, "124", "125");
        BrokerOrder waiting = broker.place(account, "usd", OrderDraft.builder(NEW_YORK, BUY, OrderDraft.Type.MARKET, d("10")).build());
        market.rates.put("USD", d("1.25"));
        broker.tick();
        assertEquals(OrderLifecycleStatus.ACTIVE, order(waiting).status(), "asked a moment ago");
        broker.lookAgain();
        assertEquals(OrderLifecycleStatus.FILLED, order(waiting).status());
    }

    @Test void withoutAnExchangeRateTheOrderWaitsAndSaysSo() {
        market.quote(NEW_YORK, "124", "125");
        BrokerOrder waiting = broker.place(account, "usd", OrderDraft.builder(NEW_YORK, BUY, OrderDraft.Type.MARKET, d("10")).build());
        assertEquals(OrderLifecycleStatus.ACTIVE, waiting.status());
        assertTrue(reason(waiting).contains("Wechselkurs"), reason(waiting));
        market.rates.put("USD", d("1.25"));
        next(Duration.ofSeconds(30));
        assertEquals(OrderLifecycleStatus.FILLED, order(waiting).status());
    }

    @Test void withoutATariffTheFeeIsAssumedAndMarked() {
        market.tariff = null;
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        PracticeBooking line = broker.bookings(account).getLast();
        same("9.90", line.fee());
        assertTrue(line.feeAssumed());
    }

    // ── What the account refuses ────────────────────────────────

    @Test void moreThanTheCashIsNotBought() {
        OrderRejectedException refused = assertThrows(OrderRejectedException.class, () -> place(draft(BUY, OrderDraft.Type.MARKET, "100")));
        assertTrue(refused.getMessage().contains("10.010,00 €"), refused.getMessage());
        assertTrue(broker.orders(account).isEmpty());
        // Money of an open purchase is set aside.
        place(draft(BUY, OrderDraft.Type.LIMIT, "90").limit(d("95")));
        assertThrows(OrderRejectedException.class, () -> place(draft(BUY, OrderDraft.Type.MARKET, "20")));
        same("1440", broker.report(account).available());
    }

    @Test void onlyPiecesInTheAccountAreSold() {
        assertThrows(OrderRejectedException.class, () -> place(draft(SELL, OrderDraft.Type.MARKET, "1")));
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        BrokerOrder waiting = place(draft(SELL, OrderDraft.Type.LIMIT, "8").limit(d("150")));
        same("2", broker.free(account, "DEMO-A"));
        OrderRejectedException refused = assertThrows(OrderRejectedException.class, () -> place(draft(SELL, OrderDraft.Type.MARKET, "11")));
        assertTrue(refused.getMessage().contains("10 Stück"), refused.getMessage());
        // A refused sale leaves the waiting one alone.
        same("8", order(waiting).quantity());
        assertThrows(OrderRejectedException.class, () -> broker.change(account, "more", waiting.id(), new OrderChange(d("11"), null, null, null)));
    }

    @Test void aNewSaleTakesItsPiecesFromTheSalesThatStillWait() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        BrokerOrder stop = place(draft(SELL, OrderDraft.Type.STOP, "10").stop(d("90")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        PracticeCheck check = broker.check(account, draft(SELL, OrderDraft.Type.MARKET, "4").build());
        same("0", check.free());
        assertEquals(stop.id(), check.replaced().getFirst().order().id());
        same("6", check.replaced().getFirst().left());
        assertEquals(OrderLifecycleStatus.FILLED, place(draft(SELL, OrderDraft.Type.MARKET, "4")).status());
        assertEquals(OrderLifecycleStatus.UNTRIGGERED, order(stop).status());
        same("6", order(stop).quantity());
        // Everything that is left: the stop has nothing to protect any more.
        assertEquals(OrderLifecycleStatus.FILLED, place(draft(SELL, OrderDraft.Type.MARKET, "6")).status());
        assertEquals(OrderLifecycleStatus.CANCELED, order(stop).status());
        assertEquals("Durch einen neuen Verkauf ersetzt.", reason(stop));
        assertTrue(broker.portfolio(account).positions().isEmpty());
    }

    @Test void theNewestWaitingSaleGivesUpItsPiecesFirst() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        BrokerOrder stop = place(draft(SELL, OrderDraft.Type.STOP, "4").stop(d("90")));
        BrokerOrder target = place(draft(SELL, OrderDraft.Type.LIMIT, "6").limit(d("130")));
        place(draft(SELL, OrderDraft.Type.MARKET, "7"));
        assertEquals(OrderLifecycleStatus.CANCELED, order(target).status());
        same("3", order(stop).quantity());
        same("0", broker.free(account, "DEMO-A"));
    }

    @Test void theSameRequestIsBookedOnce() {
        OrderDraft draft = draft(BUY, OrderDraft.Type.MARKET, "10").build();
        broker.place(account, "once", draft);
        assertThrows(OrderRejectedException.class, () -> broker.place(account, "once", draft));
        same("8990", cash());
        assertTrue(broker.findByRequest(account, "once").isPresent());
    }

    @Test void aDepotOfTheBankIsTurnedAway() {
        AccountId depot = new AccountId("1234567");
        assertThrows(OrderRejectedException.class, () -> broker.place(depot, "x", draft(BUY, OrderDraft.Type.MARKET, "1").build()));
        assertThrows(OrderRejectedException.class, () -> broker.cancel(depot, "x", "1-2"));
        assertTrue(broker.order(depot, "1-2").isEmpty());
    }

    // ── Waiting orders ──────────────────────────────────────────

    @Test void aLimitOrderIsExecutedWhenThePriceArrives() {
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")));
        assertEquals(OrderLifecycleStatus.ACTIVE, waiting.status());
        market.pass(Duration.ofSeconds(5));
        market.quote(XETRA, "94", "94.50");
        broker.tick();
        assertEquals(OrderLifecycleStatus.FILLED, order(waiting).status());
        same("94.50", order(waiting).averageExecutionPrice());
        assertEquals(PracticeEvent.Kind.EXECUTED, events.getLast().kind());
    }

    @Test void anOrderExecutedAtOnceIsToldLikeAnyOther() {
        BrokerOrder bought = place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        assertEquals(List.of(PracticeEvent.Kind.EXECUTED), events.stream().map(PracticeEvent::kind).toList());
        assertEquals(bought.id(), events.getFirst().order().orElseThrow().id());
        place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("90")));
        assertEquals(1, events.size(), "an order that waits is no news");
    }

    @Test void whatAnOpenPurchaseHoldsIsNotAvailable() {
        BigDecimal before = cash();
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("90")));
        PracticeReport report = broker.report(account);
        assertTrue(cash().compareTo(before) < 0, "the money for the order is set aside");
        same(broker.available(account).toPlainString(), cash());
        same(before.toPlainString(), report.cash());
        same(report.cash().subtract(report.reserved()).toPlainString(), cash());
        broker.cancel(account, "request-" + ++requests, waiting.id());
        same(before.toPlainString(), cash());
    }

    @Test void aStopLossSellsAndAnOcoOrderEndsWithItsFirstSide() {
        place(draft(BUY, OrderDraft.Type.MARKET, "20"));
        BrokerOrder stop = place(draft(SELL, OrderDraft.Type.STOP, "10").stop(d("90")));
        BrokerOrder oco = place(draft(SELL, OrderDraft.Type.OCO, "10").limit(d("110")).stop(d("85")));
        assertEquals(OrderLifecycleStatus.UNTRIGGERED, stop.status());
        market.quote(XETRA, "89", "90");
        broker.tick();
        assertEquals(OrderLifecycleStatus.FILLED, order(stop).status());
        same("89", order(stop).averageExecutionPrice());
        assertEquals(OrderLifecycleStatus.UNTRIGGERED, order(oco).status());
        market.quote(XETRA, "111", "112");
        broker.tick();
        same("111", order(oco).averageExecutionPrice());
        assertTrue(broker.portfolio(account).positions().isEmpty());
    }

    @Test void aTrailingStopShowsWhereItStands() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        BrokerOrder trailing = place(draft(SELL, OrderDraft.Type.TRAILING_STOP, "10")
                .trailingOffset(new TrailingOffset(d("5"), TrailingOffset.Unit.ABSOLUTE)));
        same("94", trailing.stop());
        market.quote(XETRA, "109", "110");
        broker.tick();
        same("104", order(trailing).stop());
        market.quote(XETRA, "103", "104");
        broker.tick();
        same("103", order(trailing).averageExecutionPrice());
    }

    @Test void aFollowUpOrderWakesWithTheExecution() {
        OrderDraft exit = draft(SELL, OrderDraft.Type.LIMIT, "10").limit(d("120")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED).build();
        BrokerOrder entry = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).followUp(exit));
        assertEquals(2, broker.orders(account).size());
        BrokerOrder sleeping = broker.orders(account).get(1);
        assertEquals(OrderLifecycleStatus.UNTRIGGERED, sleeping.status());
        assertEquals("Limit (Folgeorder)", sleeping.type());
        market.quote(XETRA, "121", "122");
        broker.tick();
        assertEquals(OrderLifecycleStatus.UNTRIGGERED, order(sleeping).status());
        market.quote(XETRA, "94", "95");
        broker.tick();
        assertEquals(OrderLifecycleStatus.FILLED, order(entry).status());
        assertEquals(OrderLifecycleStatus.ACTIVE, order(sleeping).status());
        market.quote(XETRA, "121", "122");
        broker.tick();
        same("121", order(sleeping).averageExecutionPrice());
    }

    @Test void aCancelledOrderTakesItsFollowUpWithIt() {
        OrderDraft exit = draft(SELL, OrderDraft.Type.LIMIT, "10").limit(d("120")).build();
        BrokerOrder entry = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).followUp(exit));
        assertEquals(OrderLifecycleStatus.CANCELED, broker.cancel(account, "cancel", entry.id()).status());
        assertEquals(OrderLifecycleStatus.CANCELED, broker.orders(account).get(1).status());
        same("10000", broker.report(account).available());
        assertThrows(OrderRejectedException.class, () -> broker.cancel(account, "cancel", entry.id()));
    }

    @Test void aChangedOrderFollowsItsNewValues() {
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("90")));
        BrokerOrder changed = broker.change(account, "change", waiting.id(), new OrderChange(d("20"), d("99.50"), null, null));
        same("20", changed.quantity());
        same("99.50", changed.limit());
        assertThrows(OrderRejectedException.class, () -> broker.change(account, "change", waiting.id(), new OrderChange(d("200"), null, null, null)));
        market.quote(XETRA, "99", "99.40");
        broker.tick();
        same("99.40", order(waiting).averageExecutionPrice());
    }

    /** Who changes a purchase from 10 to 20 pieces wants the stop for 20, not for the 10 of before. */
    @Test void stopAndTargetFollowTheNumberOfPiecesOfTheirPurchase() {
        BrokerOrder waiting = broker.place(account, "exit", draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).build(), new PracticeExit(d("90"), d("120")), "");
        broker.change(account, "more", waiting.id(), new OrderChange(d("20"), null, null, null));
        same("20", broker.orders(account).get(1).quantity());
        broker.change(account, "less", waiting.id(), new OrderChange(d("4"), d("96"), null, null));
        same("4", broker.orders(account).get(1).quantity());
        market.quote(XETRA, "94", "95");
        broker.tick();
        PracticePosition position = broker.positions().getFirst();
        same("4", position.quantity());
        same("90", position.stop());
        same("120", position.target());
        assertEquals(OrderLifecycleStatus.UNTRIGGERED, broker.orders(account).get(1).status());
    }

    @Test void aSaleThatWaitsForItsPurchaseNeverAsksForMoreThanThereIs() {
        broker.place(account, "exit", draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).build(), new PracticeExit(d("90"), null), "");
        broker.change(account, "more", broker.orders(account).get(1).id(), new OrderChange(d("15"), null, null, null));
        market.quote(XETRA, "94", "95");
        broker.tick();
        BrokerOrder stop = broker.orders(account).get(1);
        same("10", stop.quantity());
        market.quote(XETRA, "89", "90");
        broker.tick();
        assertEquals(OrderLifecycleStatus.FILLED, order(stop).status());
        assertTrue(broker.positions().isEmpty());
    }

    /** Otherwise the stop would go off together with the purchase, and the user would pay twice for nothing. */
    @Test void aPurchaseStaysBetweenItsStopAndItsTarget() {
        BrokerOrder waiting = broker.place(account, "exit", draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).build(), new PracticeExit(d("90"), d("97")), "");
        BrokerOrder sleeping = broker.orders(account).get(1);
        assertEquals("Der Stopp muss unter dem Einstieg liegen.", assertThrows(OrderRejectedException.class,
                () -> broker.change(account, "below", waiting.id(), new OrderChange(null, d("89"), null, null))).getMessage());
        assertEquals("Das Ziel muss über dem Einstieg liegen.", assertThrows(OrderRejectedException.class,
                () -> broker.change(account, "above", waiting.id(), new OrderChange(null, d("98"), null, null))).getMessage());
        assertThrows(OrderRejectedException.class, () -> broker.change(account, "stop", sleeping.id(), new OrderChange(null, null, d("96"), null)));
        assertThrows(OrderRejectedException.class, () -> broker.change(account, "target", sleeping.id(), new OrderChange(null, d("94"), null, null)));
        same("95", order(waiting).limit());
        same("90", order(sleeping).stop());
        broker.change(account, "both", sleeping.id(), new OrderChange(null, d("130"), d("85"), null));
        same("89", broker.change(account, "now", waiting.id(), new OrderChange(null, d("89"), null, null)).limit());
    }

    @Test void aSaleEnteredAsAnOrderAfterThePurchaseHasToFitItsPriceToo() {
        OrderDraft above = draft(SELL, OrderDraft.Type.STOP, "10").stop(d("101")).build();
        assertThrows(OrderRejectedException.class, () -> place(draft(BUY, OrderDraft.Type.MARKET, "10").followUp(above)));
        OrderDraft below = draft(SELL, OrderDraft.Type.LIMIT, "10").limit(d("99")).build();
        assertThrows(OrderRejectedException.class, () -> place(draft(BUY, OrderDraft.Type.MARKET, "10").followUp(below)));
        assertTrue(broker.orders(account).isEmpty());
        // A limit above the present price is not used up: the pieces cost 100, so 105 is a target and 102 no stop.
        broker.place(account, "a", draft(BUY, OrderDraft.Type.LIMIT, "1").limit(d("110")).build(), new PracticeExit(null, d("105")), "");
        assertThrows(OrderRejectedException.class,
                () -> broker.place(account, "b", draft(BUY, OrderDraft.Type.LIMIT, "1").limit(d("110")).build(), new PracticeExit(d("102"), null), ""));
    }

    @Test void whatWasBoughtOfAnImmediateOrderGetsItsStopAndTarget() {
        market.quote(XETRA, "99", "100", DataQuality.LIVE, market.now, "4");
        OrderDraft some = draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("100")).restriction(OrderDraft.Restriction.IMMEDIATE_OR_CANCEL).build();
        BrokerOrder part = broker.place(account, "part", some, new PracticeExit(d("90"), d("120")), "");
        same("4", part.executedQuantity());
        BrokerOrder exit = broker.orders(account).get(1);
        assertEquals(OrderLifecycleStatus.UNTRIGGERED, exit.status());
        same("4", exit.quantity());
        same("90", broker.positions().getFirst().stop());
    }

    @Test void anImmediateOrderTakesWhatIsThereOrExpires() {
        market.quote(XETRA, "99", "100", DataQuality.LIVE, market.now, "4");
        BrokerOrder all = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("100")).restriction(OrderDraft.Restriction.FILL_OR_KILL));
        assertEquals(OrderLifecycleStatus.EXPIRED_IMMEDIATE, all.status());
        BrokerOrder part = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("100")).restriction(OrderDraft.Restriction.IMMEDIATE_OR_CANCEL));
        assertEquals(OrderLifecycleStatus.EXPIRED_IMMEDIATE, part.status());
        same("4", part.executedQuantity());
        BrokerOrder missed = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("90")).restriction(OrderDraft.Restriction.IMMEDIATE_OR_CANCEL));
        assertEquals(OrderLifecycleStatus.EXPIRED_IMMEDIATE, missed.status());
        same("0", missed.executedQuantity());
    }

    @Test void anOrderLargerThanTheOfferIsExecutedWithARemark() {
        market.quote(XETRA, "99", "100", DataQuality.LIVE, market.now, "4");
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        assertTrue(broker.bookings(account).getLast().note().contains("nur 4 Stück"), broker.bookings(account).getLast().note());
    }

    @Test void stopAndTargetBecomeASellOrderWithTheExecution() {
        BrokerOrder entry = broker.place(account, "exit", draft(BUY, OrderDraft.Type.MARKET, "10").build(), new PracticeExit(d("90"), d("120")), "Idee: Rücksetzer");
        assertEquals(OrderLifecycleStatus.FILLED, entry.status());
        PracticePosition position = broker.positions().getFirst();
        same("90", position.stop());
        same("120", position.target());
        assertEquals("Idee: Rücksetzer", position.origin());
        same("101", position.averageCost());
        same("-20", position.result());
        BrokerOrder exit = broker.orders(account).get(1);
        assertEquals("OCO", exit.type());
        market.quote(XETRA, "89", "90");
        broker.tick();
        same("89", order(exit).averageExecutionPrice());
        assertTrue(broker.positions().isEmpty());
    }

    @Test void stopAndTargetOnTheWrongSideAreRefused() {
        OrderDraft buy = draft(BUY, OrderDraft.Type.MARKET, "10").build();
        assertThrows(OrderRejectedException.class, () -> broker.place(account, "a", buy, new PracticeExit(d("101"), null), ""));
        assertThrows(OrderRejectedException.class, () -> broker.place(account, "b", buy, new PracticeExit(null, d("99")), ""));
        assertThrows(OrderRejectedException.class, () -> broker.place(account, "c", buy, new PracticeExit(d("130"), d("120")), ""));
        assertTrue(broker.orders(account).isEmpty());
    }

    @Test void aModelAccountBelongsToSomebodyElse() {
        AccountId model = broker.openModel("Technik", "Musterdepot Technik", d("10000"));
        assertEquals(List.of(account), broker.ownAccounts());
        assertEquals(List.of(account, model), broker.accounts());
        assertEquals("Technik", broker.owner(model));
        broker.place(model, "model", draft(BUY, OrderDraft.Type.MARKET, "1").build());
        assertTrue(broker.positions().getFirst().model());
        assertThrows(IllegalStateException.class, () -> broker.remove(account));
        broker.remove(model);
        assertEquals(List.of(account), broker.accounts());
    }

    @Test void anAmountBuysAsManyPiecesAsItPaysForWithTheFee() {
        OrderDraft now = draft(BUY, OrderDraft.Type.MARKET, "1").build();
        // 1,000 euros at 100 with a fee of 10 leave 990 for the pieces.
        same("9", broker.affordable(account, now, d("1000")).orElseThrow());
        same("10", broker.affordable(account, now, d("1010")).orElseThrow());
        same("19", broker.affordable(account, draft(BUY, OrderDraft.Type.LIMIT, "1").limit(d("50")).build(), d("1000")).orElseThrow());
        same("0", broker.affordable(account, now, d("50")).orElseThrow());
        BigDecimal all = broker.affordable(account, now, broker.available(account)).orElseThrow();
        assertEquals(OrderLifecycleStatus.FILLED, place(OrderDraft.builder(XETRA, BUY, OrderDraft.Type.MARKET, all)).status());
        market.quotes.clear();
        assertTrue(broker.affordable(account, now, d("1000")).isEmpty());
    }

    /** The warrants of some banks cost no fee from 1,000 euros on. */
    @Test void anAmountThatSavesTheFeeBuysForAllOfIt() {
        market.quote(XETRA, "0.82", "0.83");
        market.freeFrom = d("1000");
        OrderDraft now = draft(BUY, OrderDraft.Type.MARKET, "1").build();
        same("1206", broker.affordable(account, now, d("1001")).orElseThrow());
        same("1192", broker.affordable(account, now, d("1000")).orElseThrow());
        same("0", broker.affordable(account, now, d("0.80")).orElseThrow());
    }

    /** A limit above the present price is executed at the present one, and what is bought for less may be too little to be free. */
    @Test void aPurchaseReckonsWithTheFeeOfThePriceItIsExecutedAt() {
        market.quote(XETRA, "0.82", "0.83");
        market.tariff = Money.eur("9.90");
        market.freeFrom = d("1000");
        OrderDraft.Builder above = draft(BUY, OrderDraft.Type.LIMIT, "1195").limit(d("0.84"));
        PracticeCheck.Costs costs = broker.check(account, above.build()).costs().orElseThrow();
        same("1003.80", costs.value());
        same("9.90", costs.fee());
        same("0", broker.check(account, draft(BUY, OrderDraft.Type.LIMIT, "1205").limit(d("0.84")).build()).costs().orElseThrow().fee());
        // What the money is said to be enough for is accepted.
        same("1184", broker.affordable(account, above.build(), d("1005")).orElseThrow());
        broker.place(account, "above", above.build());
        same("9.90", broker.bookings(account).getLast().fee());
        same("8998.25", cash());
    }

    /** The ticket says what comes of an order before it is sent, and that is what the account books in the end. */
    @Test void whatComesOfAnOrderIsWhatIsBookedLater() {
        OrderDraft buy = draft(BUY, OrderDraft.Type.MARKET, "10").build();
        OrderOutlook outlook = broker.check(account, buy, new PracticeExit(d("90"), d("120"))).outlook();
        same("180", outlook.atTarget());
        same("-120", outlook.atStop());
        same("102", outlook.even());
        // A follow-up order says the same as an exit.
        same("-120", broker.check(account, draft(BUY, OrderDraft.Type.MARKET, "10").followUp(draft(SELL, OrderDraft.Type.STOP, "10").stop(d("90")).build()).build())
                .outlook().atStop());
        // Below the present price a limit is what the pieces cost, above it the present price is.
        same("230", broker.check(account, draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).build(), new PracticeExit(null, d("120"))).outlook().atTarget());
        same("180", broker.check(account, draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("105")).build(), new PracticeExit(null, d("120"))).outlook().atTarget());

        broker.place(account, "first", buy);
        market.quote(XETRA, "79", "80");
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        market.quote(XETRA, "119", "120");
        // The oldest pieces go first: 1,190 - 10 against 1,010, and with all of them another 810.
        same("170", broker.check(account, draft(SELL, OrderDraft.Type.MARKET, "10").build()).outlook().sold());
        same("550", broker.check(account, draft(SELL, OrderDraft.Type.MARKET, "20").build()).outlook().sold());
        assertEquals(OrderOutlook.UNKNOWN, broker.check(account, draft(SELL, OrderDraft.Type.MARKET, "21").build()).outlook());
        place(draft(SELL, OrderDraft.Type.MARKET, "10"));
        same("170", broker.resultOf(account, broker.bookings(account).getLast().id()).orElseThrow());

        market.quotes.clear();
        assertEquals(OrderOutlook.UNKNOWN, broker.check(account, buy, new PracticeExit(d("90"), d("120"))).outlook());
    }

    /** 100 euros a piece and 10 for each order: down to a stop at 95 every piece costs five. */
    @Test void thePiecesFollowFromWhatATradeMayLoseAndTieUp() {
        TraderProfile limits = TraderProfile.standard().withLossPerTrade(Money.eur("100")).withStakePerTrade(Money.eur("2000"));
        OrderDraft piece = draft(BUY, OrderDraft.Type.MARKET, "1").build();
        assertEquals(new PracticeSize(d("16"), PracticeSize.Limit.LOSS), broker.suiting(account, piece, d("95"), limits).orElseThrow());
        assertEquals(new PracticeSize(d("20"), PracticeSize.Limit.STAKE), broker.suiting(account, piece, d("99"), limits).orElseThrow());
        assertEquals(new PracticeSize(d("99"), PracticeSize.Limit.MONEY),
                broker.suiting(account, piece, d("99"), limits.withLossPerTrade(Money.eur("500")).withStakePerTrade(Money.eur("50000"))).orElseThrow());
        assertEquals(new PracticeSize(d("0"), PracticeSize.Limit.LOSS), broker.suiting(account, piece, d("1"), limits).orElseThrow());
        assertEquals("Der Stopp muss unter dem Einstieg liegen.",
                assertThrows(OrderRejectedException.class, () -> broker.suiting(account, piece, d("100"), limits)).getMessage());
        // The same number loses no more than allowed when it is entered.
        assertTrue(broker.check(account, draft(BUY, OrderDraft.Type.MARKET, "16").build(), new PracticeExit(d("95"), null)).outlook().atStop().compareTo(d("-100")) >= 0);
        assertTrue(broker.check(account, draft(BUY, OrderDraft.Type.MARKET, "17").build(), new PracticeExit(d("95"), null)).outlook().atStop().compareTo(d("-100")) < 0);
        market.quotes.clear();
        assertTrue(broker.suiting(account, piece, d("95"), limits).isEmpty());
    }

    /** Whoever buys at 80 or at 125, whatever comes first, may have paid 125. */
    @Test void aPurchaseAtTwoPricesReckonsWithTheDearerOne() {
        TraderProfile limits = TraderProfile.standard().withLossPerTrade(Money.eur("100"));
        for (OrderDraft.Builder waiting : List.of(draft(BUY, OrderDraft.Type.OCO, "10").limit(d("80")).stop(d("125")),
                draft(BUY, OrderDraft.Type.TRAILING_STOP, "10").trailingOffset(new TrailingOffset(d("25"), TrailingOffset.Unit.ABSOLUTE)))) {
            OrderDraft order = waiting.build();
            OrderOutlook outlook = broker.check(account, order, new PracticeExit(d("75"), d("150"))).outlook();
            same("-520", outlook.atStop());
            same("230", outlook.atTarget());
            // 50 euros for the piece, and 10 for each of the two orders.
            assertEquals(new PracticeSize(d("1"), PracticeSize.Limit.LOSS), broker.suiting(account, order, d("75"), limits).orElseThrow());
            assertEquals("Das Ziel muss über dem Einstieg liegen.", broker.check(account, order, new PracticeExit(null, d("120"))).refusal());
        }
        // Bought at 80, a stop at 90 would sell at once.
        assertEquals("Der Stopp muss unter dem Einstieg liegen.",
                broker.check(account, draft(BUY, OrderDraft.Type.OCO, "10").limit(d("80")).stop(d("125")).build(), new PracticeExit(d("90"), null)).refusal());
    }

    /** A purchase that waits for a higher price has to have the money for that one, not for the present one. */
    @Test void theWholeMoneyIsEnoughForThePriceThePurchaseWaitsFor() {
        for (OrderDraft.Builder waiting : List.of(draft(BUY, OrderDraft.Type.STOP, "1").stop(d("125")),
                draft(BUY, OrderDraft.Type.OCO, "1").limit(d("80")).stop(d("125")),
                draft(BUY, OrderDraft.Type.STOP_LIMIT, "1").stop(d("124")).limit(d("125")),
                draft(BUY, OrderDraft.Type.TRAILING_STOP, "1").trailingOffset(new TrailingOffset(d("25"), TrailingOffset.Unit.ABSOLUTE)))) {
            OrderDraft one = waiting.build();
            BigDecimal all = broker.affordable(account, one, broker.available(account)).orElseThrow();
            same("79", all);
            PracticeCheck check = broker.check(account, pieces(one, all));
            assertEquals("", check.refusal(), one.type().name());
            same("9885", check.costs().orElseThrow().total());
            assertEquals("Dafür reicht das Übungsgeld nicht: Nötig sind etwa 10.010,00 €, frei sind 10.000,00 €.",
                    broker.check(account, pieces(one, all.add(BigDecimal.ONE))).refusal(), one.type().name());
        }
        // Whoever sells for an amount gets the bid, or the price the order waits for.
        same("10", broker.affordable(account, draft(SELL, OrderDraft.Type.MARKET, "1").build(), d("1000")).orElseThrow());
        same("11", broker.affordable(account, draft(SELL, OrderDraft.Type.STOP, "1").stop(d("90")).build(), d("1000")).orElseThrow());
    }

    private static OrderDraft pieces(OrderDraft order, BigDecimal number) {
        return OrderDraft.builder(order.listing(), order.side(), order.type(), number).limit(order.limit()).stop(order.stop())
                .trailingOffset(order.trailingOffset()).build();
    }

    @Test void aTrailingPurchaseOfTheWholeMoneyIsExecutedAtItsStop() {
        TrailingOffset ten = new TrailingOffset(d("10"), TrailingOffset.Unit.PERCENT);
        BigDecimal all = broker.affordable(account, draft(BUY, OrderDraft.Type.TRAILING_STOP, "1").trailingOffset(ten).build(), broker.available(account)).orElseThrow();
        BrokerOrder waiting = place(OrderDraft.builder(XETRA, BUY, OrderDraft.Type.TRAILING_STOP, all).trailingOffset(ten));
        same("110", order(waiting).stop());
        market.quote(XETRA, "109", "110");
        next(Duration.ofSeconds(5));
        assertEquals(OrderLifecycleStatus.FILLED, order(waiting).status(), reason(waiting));
    }

    @Test void theTicketIsToldMoneyPiecesAndCosts() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        place(draft(SELL, OrderDraft.Type.LIMIT, "4").limit(d("120")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        PracticeCheck check = broker.check(account, draft(SELL, OrderDraft.Type.MARKET, "6").build());
        same("8990", check.available());
        same("10", check.held());
        same("6", check.free());
        same("594", check.costs().orElseThrow().value());
        same("10", check.costs().orElseThrow().fee());
        assertEquals("Geldkurs", check.costs().orElseThrow().basis());
        assertFalse(check.costs().orElseThrow().assumed());
        assertTrue(check.replaced().isEmpty());
    }

    @Test void whatWouldBeRefusedIsKnownBeforeAnythingIsSent() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        BrokerOrder waiting = place(draft(SELL, OrderDraft.Type.LIMIT, "4").limit(d("120")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        List<PracticeOrder> before = broker.practiceOrders(account);
        assertEquals("Dafür reicht das Übungsgeld nicht: Nötig sind etwa 10.010,00 €, frei sind 8.990,00 €.",
                broker.check(account, draft(BUY, OrderDraft.Type.MARKET, "100").build()).refusal());
        assertEquals("Im Übungskonto liegen davon nur 10 Stück.", broker.check(account, draft(SELL, OrderDraft.Type.MARKET, "11").build()).refusal());
        assertEquals("Der letzte Gültigkeitstag ist schon vorbei.", broker.check(account, draft(BUY, OrderDraft.Type.LIMIT, "1").limit(d("90"))
                .validity(OrderDraft.Validity.GOOD_TILL_DATE).validUntil(LocalDate.of(2026, 2, 27)).build()).refusal());
        assertEquals("", broker.check(account, draft(SELL, OrderDraft.Type.MARKET, "10").build()).refusal(), "the waiting sale would give up its pieces");
        assertEquals("Im Übungskonto liegen davon nur 10 Stück.", broker.refusal(account, waiting.id(), new OrderChange(d("11"), null, null, null)));
        assertEquals("", broker.refusal(account, waiting.id(), new OrderChange(d("9"), d("130"), null, null)));
        assertEquals("Diese Order gibt es im Übungskonto nicht.", broker.refusal(account, "none", new OrderChange(d("9"), null, null, null)));
        assertEquals(before, broker.practiceOrders(account), "nothing has changed by asking");
    }

    /** Whoever takes a stop for a target would otherwise sell at once, at the present price. */
    @Test void aStopThePriceHasAlreadyPassedIsRefused() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        assertEquals("Der Stopp muss unter dem Kurs von 99,00 liegen, sonst wird sofort verkauft.",
                broker.check(account, draft(SELL, OrderDraft.Type.STOP, "10").stop(d("120")).build()).refusal());
        assertEquals("Der Stopp muss über dem Kurs von 100,00 liegen, sonst wird sofort gekauft.",
                broker.check(account, draft(BUY, OrderDraft.Type.STOP, "1").stop(d("100")).build()).refusal());
        for (OrderDraft.Builder passed : List.of(draft(SELL, OrderDraft.Type.STOP, "10").stop(d("99")),
                draft(SELL, OrderDraft.Type.STOP_LIMIT, "10").stop(d("120")).limit(d("119")), draft(SELL, OrderDraft.Type.OCO, "10").stop(d("120")).limit(d("130")),
                draft(BUY, OrderDraft.Type.STOP_LIMIT, "1").stop(d("90")).limit(d("91")))) {
            assertThrows(OrderRejectedException.class, () -> place(passed));
        }
        BrokerOrder waiting = place(draft(SELL, OrderDraft.Type.STOP, "10").stop(d("90")));
        assertEquals("Der Stopp muss unter dem Kurs von 99,00 liegen, sonst wird sofort verkauft.",
                broker.refusal(account, waiting.id(), new OrderChange(null, null, d("101"), null)));
        same("98", broker.change(account, "closer", waiting.id(), new OrderChange(null, null, d("98"), null)).stop());
        same("10", broker.held(account, XETRA.instrumentId()));
        same("99", broker.priceNow(XETRA, SELL).orElseThrow());
        same("100", broker.priceNow(XETRA, BUY).orElseThrow());
        market.quotes.clear();
        assertTrue(broker.priceNow(XETRA, BUY).isEmpty());
    }

    /** Whoever is refused a new stop keeps the one that protects the position. */
    @Test void aRefusedSaleTakesNothingFromTheOneThatWaits() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        BrokerOrder stop = place(draft(SELL, OrderDraft.Type.STOP, "10").stop(d("90")));
        for (OrderDraft.Builder refused : List.of(draft(SELL, OrderDraft.Type.STOP, "10").stop(d("120")), draft(SELL, OrderDraft.Type.STOP, "4").stop(d("120")),
                draft(SELL, OrderDraft.Type.STOP, "11").stop(d("80")))) {
            assertThrows(OrderRejectedException.class, () -> place(refused));
            assertEquals(List.of(stop.id()), broker.practiceOrders(account).stream().filter(PracticeOrder::working).map(PracticeOrder::id).toList());
            same("10", order(stop).quantity());
        }
        market.quote(XETRA, "89", "90");
        broker.tick();
        same("0", broker.held(account, XETRA.instrumentId()));
    }

    /** A position is valued where it was bought; an order that waits elsewhere goes by the prices and the currency there. */
    @Test void anOrderAtAnotherVenueIsComparedWithItsOwnPrices() {
        market.rates.put("USD", d("1.25"));
        market.quote(NEW_YORK, "150", "151");
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        BrokerOrder stop = broker.place(account, "stop", OrderDraft.builder(NEW_YORK, SELL, OrderDraft.Type.STOP, d("10")).stop(d("140")).build());
        assertEquals("", broker.refusal(account, stop.id(), new OrderChange(null, null, d("130"), null)));
        same("130", broker.change(account, "wider", stop.id(), new OrderChange(null, null, d("130"), null)).stop());
        assertEquals("Der Stopp muss unter dem Kurs von 150,00 liegen, sonst wird sofort verkauft.",
                broker.refusal(account, stop.id(), new OrderChange(null, null, d("155"), null)));

        // 10 pieces at 125 dollars are 1,000 euros, and the fee comes on top.
        BigDecimal before = broker.available(account);
        BrokerOrder purchase = broker.place(account, "dollars", OrderDraft.builder(NEW_YORK, BUY, OrderDraft.Type.LIMIT, d("10")).limit(d("125")).build());
        same("1010", before.subtract(broker.available(account)));
        same("70", broker.change(account, "more", purchase.id(), new OrderChange(d("70"), null, null, null)).quantity());
        same("7010", before.subtract(broker.available(account)));
        assertTrue(broker.refusal(account, purchase.id(), new OrderChange(d("99"), null, null, null)).contains("Nötig sind etwa 9.910,00 €"));
    }

    /** Said while the user still types, not after the question before sending. */
    @Test void theTicketIsToldWhenStopOrTargetDoNotFitThePrice() {
        OrderDraft buy = draft(BUY, OrderDraft.Type.MARKET, "10").build();
        assertEquals("", broker.check(account, buy, new PracticeExit(d("90"), d("120"))).refusal());
        assertEquals("Der Stopp muss unter dem Einstieg liegen.", broker.check(account, buy, new PracticeExit(d("101"), d("120"))).refusal());
        assertEquals("Das Ziel muss über dem Einstieg liegen.", broker.check(account, buy, new PracticeExit(d("90"), d("99"))).refusal());
        PracticeCheck followed = broker.check(account, draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95"))
                .followUp(draft(SELL, OrderDraft.Type.STOP, "10").stop(d("96")).build()).build());
        assertEquals("Der Stopp muss unter dem Einstieg liegen.", followed.refusal());
        same("950", followed.costs().orElseThrow().value());
        assertTrue(broker.orders(account).isEmpty());
    }

    // ── Which prices count ──────────────────────────────────────

    @Test void nothingIsExecutedAgainstAStalePrice() {
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")));
        market.quote(XETRA, "94", "95");
        market.stale(XETRA);
        broker.tick();
        assertEquals(OrderLifecycleStatus.ACTIVE, order(waiting).status());
        assertTrue(reason(waiting).startsWith("Wartet auf einen frischen Kurs."), reason(waiting));
    }

    @Test void outsideTradingHoursAMarketOrderWaitsForTheOpening() {
        market.now = Instant.parse("2026-03-02T19:00:00Z");
        market.quote(XETRA, "99", "100");
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        assertEquals(OrderLifecycleStatus.ACTIVE, waiting.status());
        assertEquals("Der Handelsplatz hat geschlossen. Weiter geht es am Dienstag, 09:00 Uhr.", reason(waiting));
        assertEquals(reason(waiting), broker.closed(XETRA), "whoever fills in a ticket can say it before the order is sent");
        market.now = Instant.parse("2026-03-03T08:00:30Z");
        assertEquals("", broker.closed(XETRA));
        market.quote(XETRA, "101", "102");
        broker.tick();
        assertEquals(OrderLifecycleStatus.FILLED, order(waiting).status());
        same("102", order(waiting).averageExecutionPrice());
    }

    @Test void aDelayedVenueExecutesWithTheFirstPriceMadeAfterTheOrder() {
        market.quote(XETRA, "99", "100", DataQuality.DELAYED, market.now.minus(Duration.ofMinutes(15)), null);
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        assertEquals(OrderLifecycleStatus.ACTIVE, waiting.status());
        assertTrue(reason(waiting).contains("verzögerte Kurse"), reason(waiting));
        market.pass(Duration.ofMinutes(2));
        market.quote(XETRA, "104", "105", DataQuality.DELAYED, ScriptedMarket.MORNING.plusSeconds(60), null);
        broker.tick();
        same("105", order(waiting).averageExecutionPrice());
        assertEquals(ScriptedMarket.MORNING.plusSeconds(60), order(waiting).executions().getFirst().time());
    }

    @Test void aVenueWithoutBidAndAskExecutesAtTheNextTrade() {
        market.trade(XETRA, "100", market.now.minusSeconds(30));
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        assertEquals("Wartet auf das nächste Geschäft an diesem Handelsplatz.", reason(waiting));
        market.pass(Duration.ofSeconds(20));
        market.trade(XETRA, "101", market.now);
        broker.tick();
        same("101", order(waiting).averageExecutionPrice());
        assertTrue(broker.bookings(account).getLast().note().contains("letzten Kurs"));
    }

    @Test void aDayOrderEndsWithTheSession() {
        BrokerOrder day = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("50")));
        BrokerOrder lasting = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("50")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        market.now = Instant.parse("2026-03-02T16:31:00Z");
        broker.tick();
        assertEquals(OrderLifecycleStatus.EXPIRED, order(day).status());
        assertEquals(OrderLifecycleStatus.ACTIVE, order(lasting).status());
        assertEquals(PracticeEvent.Kind.EXPIRED, events.getLast().kind());
    }

    // ── The time the program was off ────────────────────────────

    @Test void aLimitReachedWhileTheProgramWasOffIsExecutedAfterwards() {
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        broker.close();
        market.minute(XETRA, "2026-03-02T12:00:00Z", "98", "98", "97", "97");
        market.minute(XETRA, "2026-03-02T12:01:00Z", "96", "96", "94", "96");
        market.minute(XETRA, "2026-03-02T12:02:00Z", "99", "99", "98", "99");
        market.now = Instant.parse("2026-03-02T19:00:00Z");
        market.quote(XETRA, "101", "102", DataQuality.STALE, market.now, null);
        broker = open();
        BrokerOrder done = order(waiting);
        assertEquals(OrderLifecycleStatus.FILLED, done.status());
        same("95", done.averageExecutionPrice());
        assertEquals(Instant.parse("2026-03-02T12:01:00Z"), done.executions().getFirst().time());
        PracticeBooking line = broker.bookings(account).getLast();
        assertTrue(line.caughtUp());
        assertTrue(line.note().contains("Kerzen"));
    }

    @Test void aFollowUpIsCaughtUpFromTheMomentItWokeUp() {
        OrderDraft exit = draft(SELL, OrderDraft.Type.LIMIT, "10").limit(d("99")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED).build();
        place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED).followUp(exit));
        broker.close();
        market.minute(XETRA, "2026-03-02T11:00:00Z", "99.50", "99.50", "98", "99");
        market.minute(XETRA, "2026-03-02T12:01:00Z", "96", "96", "94", "96");
        market.minute(XETRA, "2026-03-02T13:00:00Z", "98", "100", "98", "99");
        market.now = Instant.parse("2026-03-02T15:00:00Z");
        broker = open();
        broker.tick();
        assertTrue(broker.portfolio(account).positions().isEmpty());
        assertEquals(Instant.parse("2026-03-02T13:00:00Z"), broker.orders(account).get(1).executions().getFirst().time());
        same("20", broker.report(account).realisedResult());
    }

    /** The exchange rates come after the candles when the program starts; what was found meanwhile must not get lost. */
    @Test void anExecutionFoundAfterwardsWaitsForItsExchangeRate() {
        BrokerOrder waiting = place(OrderDraft.builder(NEW_YORK, BUY, OrderDraft.Type.LIMIT, d("10")).limit(d("95")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        broker.close();
        market.minute(NEW_YORK, "2026-03-02T12:01:00Z", "96", "96", "94", "96");
        market.now = Instant.parse("2026-03-02T14:00:00Z");
        market.quote(NEW_YORK, "99", "100");
        broker = open();
        assertEquals(OrderLifecycleStatus.ACTIVE, order(waiting).status());
        assertEquals("Wartet auf den Wechselkurs für USD.", reason(waiting));
        int asked = market.historyRequests;
        next(Duration.ofSeconds(10));
        assertEquals(asked, market.historyRequests, "asked again too soon");
        market.rates.put("USD", d("1.25"));
        broker.lookAgain();
        assertEquals(OrderLifecycleStatus.FILLED, order(waiting).status());
        same("95", order(waiting).averageExecutionPrice());
        assertEquals(Instant.parse("2026-03-02T12:01:00Z"), order(waiting).executions().getFirst().time());
    }

    @Test void aDayOrderThatWasMissedEndsOnItsOwnDay() {
        BrokerOrder missed = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")));
        broker.close();
        // Reached only on the next day, when the order was no longer valid.
        market.minute(XETRA, "2026-03-03T10:00:00Z", "94", "94", "93", "94");
        market.now = Instant.parse("2026-03-03T12:00:00Z");
        broker = open();
        assertEquals(OrderLifecycleStatus.EXPIRED, order(missed).status());
        assertEquals(Instant.parse("2026-03-02T16:30:00Z"), order(missed).modified());
    }

    @Test void withoutHistoryTheOrderWaitsForItAndIsNotLost() {
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        broker.close();
        market.historyDown = true;
        market.quotes.clear();
        market.now = Instant.parse("2026-03-02T14:00:00Z");
        broker = open();
        assertEquals(OrderLifecycleStatus.ACTIVE, order(waiting).status());
        assertTrue(reason(waiting).startsWith("Wird nachgeholt"), reason(waiting));
        int asked = market.historyRequests;
        next(Duration.ofSeconds(10));
        assertEquals(asked, market.historyRequests, "asked again too soon");
        market.minute(XETRA, "2026-03-02T12:01:00Z", "96", "96", "94", "96");
        market.historyDown = false;
        next(Duration.ofMinutes(1));
        assertEquals(OrderLifecycleStatus.FILLED, order(waiting).status());
    }

    @Test void aVenueWithoutAnyHistoryDoesNotBlockTheOrderForever() {
        BrokerOrder waiting = place(draft(BUY, OrderDraft.Type.LIMIT, "10").limit(d("95")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        broker.close();
        market.historyDown = true;
        market.now = Instant.parse("2026-03-02T14:00:00Z");
        market.quote(XETRA, "93", "94");
        broker = open();
        for (int i = 0; i < PracticeBroker.HISTORY_ATTEMPTS; i++) next(PracticeBroker.RETRY);
        assertEquals(OrderLifecycleStatus.FILLED, order(waiting).status());
        same("94", order(waiting).averageExecutionPrice());
    }

    // ── After a restart ─────────────────────────────────────────

    @Test void everythingIsThereAgainAfterARestart() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        BrokerOrder waiting = place(draft(SELL, OrderDraft.Type.LIMIT, "10").limit(d("130")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        PracticeReport before = broker.report(account);
        broker.close();
        market.quotes.clear();
        // Without any connection: the depot is shown with the last known prices.
        PracticeBroker offline = new PracticeBroker(store, market, Runnable::run);
        assertEquals(before, offline.report(account));
        assertEquals(OrderLifecycleStatus.ACTIVE, offline.order(account, waiting.id()).orElseThrow().status());
        assertEquals("Demo Aktie", offline.instrument("DEMO-A").orElseThrow().name());
        assertThrows(OrderRejectedException.class, () -> offline.place(account, "offline", draft(BUY, OrderDraft.Type.MARKET, "1").build()));
    }

    @Test void startingOverKeepsTheNameAndForgetsTheRest() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        broker.rename(account, "Optionsscheine");
        broker.startOver(account, d("5000"));
        assertEquals("Optionsscheine", broker.name(account));
        same("5000", cash());
        assertTrue(broker.orders(account).isEmpty());
        assertTrue(broker.portfolio(account).positions().isEmpty());
        BrokerOrder first = place(draft(BUY, OrderDraft.Type.MARKET, "1"));
        assertFalse(first.id().equals("1-2"), "numbers of the old account must not come back");
    }

    @Test void severalAccountsLiveSideBySide() {
        AccountId second = broker.open("", d("2000"));
        assertEquals("Übungskonto 2", broker.name(second));
        broker.place(second, "second", draft(BUY, OrderDraft.Type.MARKET, "10").build());
        same("990", broker.portfolio(second).netValue());
        assertTrue(broker.portfolio(account).positions().isEmpty());
        broker.remove(account);
        assertEquals(List.of(second), broker.accounts());
        assertThrows(IllegalStateException.class, () -> broker.remove(second));
        assertEquals(second, new PracticeBroker(store, market, Runnable::run).accounts().getFirst());
    }

    // ── Days, dividends, products ───────────────────────────────

    @Test void todayComparesWithTheEndOfTheLastDay() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        next(Duration.ofMinutes(1));
        same("-20", broker.report(account).todayResult());
        market.now = Instant.parse("2026-03-03T09:00:00Z");
        market.days.put(XETRA.id().value(), List.of(new Candle(Instant.parse("2026-03-02T08:00:00Z"), d("100"), d("105"), d("98"), d("104"), 1)));
        market.quote(XETRA, "110", "111");
        broker.tick();
        PracticeReport report = broker.report(account);
        // Closed at 104 yesterday, although the program last saw 99: 10 pieces gained 6 each today.
        same("60", report.todayResult());
        same("90", report.result());
        assertEquals(2, report.days().size());
    }

    @Test void aDayWithoutTheProgramCountsWithItsOwnExchangeRate() {
        market.rates.put("USD", d("1.25"));
        market.quote(NEW_YORK, "99", "100");
        broker.place(account, "dollar", OrderDraft.builder(NEW_YORK, BUY, OrderDraft.Type.MARKET, d("10")).build());
        next(Duration.ofMinutes(1));
        broker.close();
        market.days.put(NEW_YORK.id().value(), List.of(new Candle(Instant.parse("2026-03-02T08:00:00Z"), d("100"), d("105"), d("98"), d("100"), 1),
                new Candle(Instant.parse("2026-03-03T08:00:00Z"), d("100"), d("105"), d("98"), d("100"), 1)));
        market.pastRates.put("USD2026-03-02", d("1.25"));
        market.pastRates.put("USD2026-03-03", d("1.00"));
        market.rates.put("USD", d("2.00"));
        market.now = Instant.parse("2026-03-04T09:00:00Z");
        broker = open();
        broker.tick();
        // 10,000 less 800 for the pieces and 10 for the order, and 1,000 dollars at the rate of each day.
        same("9990", broker.report(account).days().get(0).value());
        same("10190", broker.report(account).days().get(1).value());
    }

    /** After a year there are hundreds of securities in the books; each question is a request to the bank. */
    @Test void onlyWhatWasInTheAccountIsAskedForItsClosingPrices() {
        market.rates.put("USD", d("1.25"));
        market.quote(NEW_YORK, "99", "100");
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        place(draft(SELL, OrderDraft.Type.MARKET, "10"));
        Instrument other = new Instrument("DEMO-B", "Demo Zweite", "", "EUR", "DE000DEMO0B9", "DEMO0B", BigDecimal.ONE, List.of("XETRA"), "", "Aktie");
        Listing second = new Listing(new ListingId("DEMO-B@XETRA"), "DEMO-B", "XETRA", "Xetra", "EUR", BigDecimal.ONE);
        market.instruments.put("DEMO-B", other);
        market.quote(second, "49", "50");
        broker.place(account, "second", OrderDraft.builder(second, BUY, OrderDraft.Type.MARKET, d("10")).build());
        next(Duration.ofMinutes(1));
        market.now = Instant.parse("2026-03-03T09:00:00Z");
        market.closesAsked.clear();
        broker.tick();
        assertEquals(List.of("DEMO-B@XETRA"), market.closesAsked);
    }

    @Test void aDividendIsBookedOnceForThePiecesHeldBeforeTheExDay() {
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        market.dividends.put("DEMO-A", List.of(new PracticeMarket.Dividend(LocalDate.of(2026, 3, 3), d("1.50"), "EUR"),
                new PracticeMarket.Dividend(LocalDate.of(2026, 3, 2), d("9"), "EUR")));
        market.now = Instant.parse("2026-03-03T09:00:00Z");
        market.quote(XETRA, "98", "99");
        broker.tick();
        next(Duration.ofHours(2));
        PracticeReport report = broker.report(account);
        same("15", report.dividends());
        assertEquals(1, broker.bookings(account).stream().filter(line -> line.kind() == PracticeBooking.Kind.DIVIDEND).count());
    }

    private static final Instrument TURBO = new Instrument("DEMO-TL1", "Demo Turbo", "", "EUR", "", "DEMOTL", BigDecimal.ONE, List.of("XETRA"), "",
            "Knock-out-Zertifikat");
    private static final Listing TURBO_LISTING = new Listing(new ListingId("DEMO-TL1@XETRA"), "DEMO-TL1", "XETRA", "Xetra", "EUR", BigDecimal.ONE);

    private DerivativeTerms terms(ProductType type, String strike, String barrier, LocalDate last) {
        return new DerivativeTerms(InstrumentRef.of(TURBO), type, Optional.of(new UnderlyingId("DEMO-A")), "EUR", "EUR",
                d(strike), null, d(barrier), d("0.1"), last, last, null, false, false, "", null, "Test", market.now);
    }

    private void turbo(ProductType type, String barrier, LocalDate last) {
        market.instruments.put("DEMO-TL1", TURBO);
        market.underlying = XETRA;
        market.terms.put("DEMO-TL1", terms(type, "90", barrier, last));
        market.quote(TURBO_LISTING, "0.95", "1.00");
        broker.place(account, "turbo", OrderDraft.builder(TURBO_LISTING, BUY, OrderDraft.Type.MARKET, d("100")).build());
        broker.place(account, "exit", OrderDraft.builder(TURBO_LISTING, SELL, OrderDraft.Type.LIMIT, d("100")).limit(d("2"))
                .validity(OrderDraft.Validity.GOOD_TILL_CANCELLED).build());
        broker.tick();
    }

    @Test void aKnockOutLosesTheWholeStakeAndEndsTheOpenOrders() {
        turbo(ProductType.TURBO_LONG, "90", null);
        next(Duration.ofSeconds(40));
        assertEquals(1, broker.portfolio(account).positions().size());
        market.quote(XETRA, "89.90", "90.10");
        next(Duration.ofSeconds(1));
        assertEquals(1, broker.portfolio(account).positions().size(), "the issuer's next prices tell whether it has ended");
        next(Duration.ofSeconds(100));
        assertTrue(broker.portfolio(account).positions().isEmpty());
        same("-110", broker.report(account).realisedResult());
        assertEquals(ScriptedMarket.MORNING.plusSeconds(40), broker.bookings(account).getLast().time(), "booked at the time of the touch");
        assertEquals(OrderLifecycleStatus.CANCELED, broker.orders(account).getLast().status());
        assertEquals(PracticeEvent.Kind.PRODUCT_ENDED, events.getLast().kind());
    }

    @Test void aProductTheIssuerStillPaysForHasNotEnded() {
        turbo(ProductType.TURBO_LONG, "90", null);
        next(Duration.ofSeconds(40));
        // The issuer looks at another venue, or has moved the barrier since the terms were read.
        market.quote(XETRA, "89.90", "90.10");
        next(Duration.ofSeconds(50));
        market.quote(TURBO_LISTING, "0.12", "0.14");
        next(Duration.ofMinutes(3));
        assertEquals(1, broker.portfolio(account).positions().size());
        assertEquals(OrderLifecycleStatus.ACTIVE, broker.orders(account).getLast().status());
        // Without a new price of the underlying nothing has happened; with one the question is open again.
        market.quote(TURBO_LISTING, "0.001", null);
        next(Duration.ofMinutes(3));
        next(Duration.ofMinutes(3));
        assertEquals(1, broker.portfolio(account).positions().size());
        market.quote(XETRA, "89.50", "89.70");
        next(Duration.ofSeconds(1));
        next(Duration.ofMinutes(2));
        assertTrue(broker.portfolio(account).positions().isEmpty(), "nobody pays for it any more");
    }

    @Test void afterTheCloseATouchIsJudgedInTheMorning() {
        turbo(ProductType.TURBO_LONG, "90", null);
        market.now = Instant.parse("2026-03-02T16:29:50Z");
        market.quote(TURBO_LISTING, "0.20", "0.22");
        market.quote(XETRA, "89.90", "90.10");
        broker.tick();
        next(Duration.ofMinutes(30));
        assertEquals(1, broker.portfolio(account).positions().size(), "the venue of the product closed ten seconds later");
        market.now = Instant.parse("2026-03-03T08:00:01Z");
        broker.tick();
        assertEquals(1, broker.portfolio(account).positions().size(), "its first price of the day is on the way");
        next(Duration.ofMinutes(1));
        market.quote(TURBO_LISTING, "0.15", "0.17");
        market.quote(XETRA, "91.50", "91.60");
        next(Duration.ofMinutes(1));
        assertEquals(1, broker.portfolio(account).positions().size());
    }

    @Test void whereTheBarrierLiesBeforeTheStrikeARestIsPaid() {
        turbo(ProductType.TURBO_LONG, "93", null);
        next(Duration.ofSeconds(40));
        market.quote(XETRA, "92.90", "93.10");
        next(Duration.ofSeconds(1));
        PracticeBooking end = broker.bookings(account).getLast();
        assertEquals(PracticeBooking.Kind.KNOCK_OUT, end.kind());
        same("30", end.cash());
        assertTrue(end.note().contains("Restwert"), end.note());
    }

    @Test void aBarrierThatIsKnownLaterOrMovesIsWatchedAsItIsNow() {
        market.instruments.put("DEMO-TL1", TURBO);
        market.quote(TURBO_LISTING, "0.95", "1.00");
        broker.place(account, "turbo", OrderDraft.builder(TURBO_LISTING, BUY, OrderDraft.Type.MARKET, d("100")).build());
        next(Duration.ofMinutes(1));
        assertTrue(broker.with(account, book -> book.instrument("DEMO-TL1").orElseThrow().terms()).isEmpty());
        // The terms are found out in the background and the issuer moves the barrier overnight.
        market.underlying = XETRA;
        market.terms.put("DEMO-TL1", terms(ProductType.TURBO_LONG, "90", "90", null));
        next(Duration.ofMinutes(1));
        market.terms.put("DEMO-TL1", terms(ProductType.TURBO_LONG, "95", "95", null));
        next(Duration.ofMinutes(1));
        market.quote(XETRA, "94.90", "95.10");
        next(Duration.ofSeconds(1));
        next(Duration.ofMinutes(2));
        assertTrue(broker.portfolio(account).positions().isEmpty());
        assertTrue(broker.bookings(account).getLast().note().contains("95,00"), broker.bookings(account).getLast().note());
    }

    @Test void aKnockOutWhileTheProgramWasOffIsFoundInTheCandles() {
        turbo(ProductType.TURBO_LONG, "90", null);
        next(Duration.ofSeconds(40));
        broker.close();
        market.minute(XETRA, "2026-03-02T12:01:00Z", "92", "92", "89", "95");
        market.now = Instant.parse("2026-03-02T15:00:00Z");
        market.quote(XETRA, "99", "100");
        broker = open();
        broker.tick();
        next(Duration.ofMinutes(1));
        PracticeBooking end = broker.bookings(account).getLast();
        assertEquals(PracticeBooking.Kind.KNOCK_OUT, end.kind());
        assertEquals(Instant.parse("2026-03-02T12:01:00Z"), end.time());
        assertTrue(end.note().contains("Nachträglich"), end.note());
    }

    /** An index often comes without candles; its running price has to do then. */
    @Test void aKnockOutIsNoticedWithoutAnyCandles() {
        turbo(ProductType.TURBO_LONG, "90", null);
        next(Duration.ofSeconds(40));
        broker.close();
        market.historyDown = true;
        market.now = Instant.parse("2026-03-02T12:00:00Z");
        market.quote(XETRA, "95", "96");
        broker = open();
        broker.tick();
        int asked = market.historyRequests;
        next(Duration.ofSeconds(5));
        assertEquals(asked, market.historyRequests, "asked again too soon");
        market.quote(XETRA, "89.90", "90.10");
        next(Duration.ofSeconds(5));
        next(Duration.ofMinutes(2));
        PracticeBooking end = broker.bookings(account).getLast();
        assertEquals(PracticeBooking.Kind.KNOCK_OUT, end.kind());
        assertEquals(Instant.parse("2026-03-02T12:00:05Z"), end.time());
    }

    @Test void aBarrierGoesOnBeingWatchedWhenItsCandlesNeverCome() {
        turbo(ProductType.TURBO_LONG, "90", null);
        next(Duration.ofSeconds(40));
        broker.close();
        market.historyDown = true;
        market.now = Instant.parse("2026-03-02T12:00:00Z");
        market.quote(XETRA, "95", "96");
        broker = open();
        for (int i = 0; i < PracticeBroker.HISTORY_ATTEMPTS; i++) {
            next(PracticeBroker.RETRY);
            market.quote(XETRA, "95", "96");
        }
        int asked = market.historyRequests;
        for (int i = 0; i < 5; i++) {
            next(PracticeBroker.RETRY);
            market.quote(XETRA, "95", "96");
        }
        broker.tick();
        // The purchase of the test has an open sale as well, which gives up in the same way.
        assertEquals(asked, market.historyRequests, "the gap is left open, nobody asks for ever");
        assertEquals(1, broker.portfolio(account).positions().size());
    }

    @Test void aProductPaysOutAfterItsLastDay() {
        turbo(ProductType.CLASSIC_CALL, "0", LocalDate.of(2026, 3, 2));
        market.days.put(XETRA.id().value(), List.of(new Candle(Instant.parse("2026-03-02T08:00:00Z"), d("100"), d("116"), d("98"), d("115"), 1)));
        market.now = Instant.parse("2026-03-03T08:30:00Z");
        broker.tick();
        PracticeBooking end = broker.bookings(account).getLast();
        assertEquals(PracticeBooking.Kind.EXPIRY, end.kind());
        same("250", end.cash());
        same("140", broker.report(account).realisedResult());
    }

    // ── Costs ───────────────────────────────────────────────────

    @Test void theCostPreviewShowsWhatWillBeBooked() {
        List<com.aresstack.aitrader.domain.CostEstimate> estimates = new ArrayList<>();
        new PracticeOrderCosts(broker, () -> account).estimate(draft(BUY, OrderDraft.Type.MARKET, "10").build(), estimates::add, failure -> { throw new AssertionError(failure); });
        same("1010", estimates.getFirst().totalAmount().orElseThrow().amount());
        place(draft(BUY, OrderDraft.Type.MARKET, "10"));
        same("-1010", broker.bookings(account).getLast().cash());
    }
}
