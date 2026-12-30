package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.port.OrderTradingPort.OrderRejectedException;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.TrailingOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.aresstack.aitrader.domain.OrderDraft.Side.BUY;
import static com.aresstack.aitrader.domain.OrderDraft.Side.SELL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A demo depot wins and loses like a real one: it buys at the ask, is worth its bid, pays fees and lets orders wait. */
class DemoOrderBrokerTest {
    private static final AccountId DEPOT = TradingFixtures.OTHER_ACCOUNT;
    private static final Listing EURO = listing("demo-x", "XETRA", "EUR");
    private static final Listing DOLLAR = listing("demo-us", "XNAS", "USD");

    private final Map<String, BigDecimal[]> quotes = new HashMap<>();
    private Instant now = TradingFixtures.NOW;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return TradingFixtures.ZONE; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private DemoAccount account;
    private DemoOrderBroker broker;
    private int requests;

    private static Listing listing(String instrument, String exchange, String currency) {
        return new Listing(new ListingId(instrument + "." + exchange), instrument, exchange, exchange, currency, BigDecimal.ONE);
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, d(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    @BeforeEach void open() {
        account = new DemoAccount(clock);
        broker = new DemoOrderBroker(account, clock, listing -> quotes.get(listing.instrumentId()), currency -> currency.equals("USD") ? d("1.25") : BigDecimal.ONE);
        account.valuedBy(instrument -> {
            BigDecimal[] quote = quotes.get(instrument);
            return quote == null ? null : instrument.equals(DOLLAR.instrumentId()) ? quote[0].divide(d("1.25")) : quote[0];
        });
        quote(EURO, "19.90", "20.00");
        quote(DOLLAR, "99.90", "100.00");
    }

    private void quote(Listing listing, String bid, String ask) {
        quotes.put(listing.instrumentId(), new BigDecimal[] {d(bid), d(ask)});
        broker.tick();
    }

    private static OrderDraft.Builder draft(Listing listing, OrderDraft.Side side, OrderDraft.Type type, String quantity) {
        return OrderDraft.builder(listing, side, type, d(quantity));
    }

    private BrokerOrder place(OrderDraft.Builder draft) {
        return broker.place(DEPOT, "request-" + ++requests, draft.build());
    }

    private OrderLifecycleStatus status(BrokerOrder placed) {
        return broker.order(DEPOT, placed.id()).orElseThrow().status();
    }

    private AccountPosition position() {
        return account.portfolio(DEPOT).positions().getFirst();
    }

    @Test void aPurchasePaysTheAskAndTheFeeAndIsWorthTheBid() {
        BrokerOrder bought = place(draft(EURO, BUY, OrderDraft.Type.MARKET, "100"));
        assertEquals(OrderLifecycleStatus.FILLED, bought.status());
        same("20", bought.averageExecutionPrice());
        same("7996.10", account.balance(DEPOT));
        same("1990", account.portfolio(DEPOT).netValue());
        same("20", position().averageCost());
        quote(EURO, "25.00", "25.10");
        same("2500", account.portfolio(DEPOT).netValue());
    }

    @Test void gainsAndLossesStayInTheCash() {
        place(draft(EURO, BUY, OrderDraft.Type.MARKET, "100"));
        quote(EURO, "25.00", "25.10");
        place(draft(EURO, SELL, OrderDraft.Type.MARKET, "50"));
        // 1,250 EUR come in, and the tariff takes nothing from a sale of that size.
        same("9246.10", account.balance(DEPOT));
        same("50", position().quantity());
        quote(EURO, "10.00", "10.10");
        place(draft(EURO, SELL, OrderDraft.Type.MARKET, "50"));
        same("9742.20", account.balance(DEPOT));
        assertTrue(account.portfolio(DEPOT).positions().isEmpty());
    }

    @Test void ordersWaitForTheirPrice() {
        BrokerOrder limit = place(draft(EURO, BUY, OrderDraft.Type.LIMIT, "100").limit(d("19.00")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        assertEquals(OrderLifecycleStatus.ACTIVE, limit.status());
        quote(EURO, "18.80", "18.90");
        assertEquals(OrderLifecycleStatus.FILLED, status(limit));
        same("18.90", broker.order(DEPOT, limit.id()).orElseThrow().averageExecutionPrice());

        BrokerOrder oco = place(draft(EURO, SELL, OrderDraft.Type.OCO, "60").limit(d("22")).stop(d("17")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        BrokerOrder trailing = place(draft(EURO, SELL, OrderDraft.Type.TRAILING_STOP, "40")
                .trailingOffset(new TrailingOffset(d("1"), TrailingOffset.Unit.ABSOLUTE)).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        quote(EURO, "21.00", "21.10");
        assertEquals(List.of(OrderLifecycleStatus.ACTIVE, OrderLifecycleStatus.ACTIVE), List.of(status(oco), status(trailing)));
        quote(EURO, "19.95", "20.05");
        assertEquals(OrderLifecycleStatus.FILLED, status(trailing), "it follows the price up and sells one euro below the top");
        assertEquals(OrderLifecycleStatus.ACTIVE, status(oco));
        quote(EURO, "16.90", "17.00");
        assertEquals(OrderLifecycleStatus.FILLED, status(oco));
        same("16.90", broker.order(DEPOT, oco.id()).orElseThrow().averageExecutionPrice());
    }

    @Test void theExitComesIntoTheDepotWithThePurchase() {
        place(draft(EURO, BUY, OrderDraft.Type.MARKET, "10")
                .followUp(draft(EURO, SELL, OrderDraft.Type.STOP, "10").stop(d("18")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED).build()));
        List<BrokerOrder> orders = account.orders(DEPOT);
        assertEquals(List.of(OrderLifecycleStatus.FILLED, OrderLifecycleStatus.ACTIVE), orders.stream().map(BrokerOrder::status).toList());
        quote(EURO, "17.50", "17.60");
        assertTrue(account.portfolio(DEPOT).positions().isEmpty());
    }

    @Test void dollarsArePaidInEuros() {
        place(draft(DOLLAR, BUY, OrderDraft.Type.MARKET, "10"));
        // 1,000 USD are 800 EUR, and the fee comes on top.
        same("9196.10", account.balance(DEPOT));
        same("80", position().averageCost());
        same("799.20", account.portfolio(DEPOT).netValue());
    }

    @Test void anOrderAtAnExchangeInAmericaCostsMore() {
        place(draft(listing("demo-us", "NASDAQ", "USD"), BUY, OrderDraft.Type.MARKET, "10"));
        // 800 EUR for the shares and 12.90 EUR as the demo tariff says.
        same("9187.10", account.balance(DEPOT));
    }

    @Test void nobodyBuysOrSellsWhatIsNotThere() {
        assertThrows(OrderRejectedException.class, () -> place(draft(EURO, BUY, OrderDraft.Type.MARKET, "500")), "10,003.90 EUR are too much");
        assertThrows(OrderRejectedException.class, () -> place(draft(EURO, SELL, OrderDraft.Type.MARKET, "1")));
        place(draft(EURO, BUY, OrderDraft.Type.MARKET, "10"));
        place(draft(EURO, SELL, OrderDraft.Type.LIMIT, "8").limit(d("30")));
        assertThrows(OrderRejectedException.class, () -> place(draft(EURO, SELL, OrderDraft.Type.MARKET, "3")), "eight are promised to the other sale");
        same("2", place(draft(EURO, SELL, OrderDraft.Type.MARKET, "2")).executedQuantity());
    }

    @Test void anOrderForTodayEndsWithTheDayAndAChangedOneFollowsItsNewPrice() {
        BrokerOrder today = place(draft(EURO, BUY, OrderDraft.Type.LIMIT, "10").limit(d("15")));
        BrokerOrder longer = place(draft(EURO, BUY, OrderDraft.Type.LIMIT, "10").limit(d("15")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        now = now.plus(Duration.ofDays(1));
        broker.tick();
        assertEquals(OrderLifecycleStatus.EXPIRED, status(today));
        assertEquals(OrderLifecycleStatus.ACTIVE, status(longer));
        broker.change(DEPOT, "request-change", longer.id(), new OrderChange(null, d("20"), null, null));
        assertEquals(OrderLifecycleStatus.FILLED, status(longer));
        assertThrows(OrderRejectedException.class, () -> broker.cancel(DEPOT, "request-cancel", longer.id()), "what is executed cannot be cancelled");
    }

    /** While the demo connection is down nothing is executed, as nobody could have seen it. */
    @Test void anOutageStopsEverything() {
        BrokerOrder waiting = place(draft(EURO, BUY, OrderDraft.Type.LIMIT, "10").limit(d("15")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED));
        account.outage();
        quote(EURO, "13.90", "14.00");
        assertThrows(OrderRejectedException.class, () -> place(draft(EURO, BUY, OrderDraft.Type.MARKET, "1")));
        account.restore();
        assertEquals(OrderLifecycleStatus.ACTIVE, status(waiting));
        broker.tick();
        assertEquals(OrderLifecycleStatus.FILLED, status(waiting));
    }
}
