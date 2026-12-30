package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.currency.CurrencySplit;
import com.aresstack.aitrader.application.currency.PracticePurchases;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import static com.aresstack.aitrader.application.practice.ScriptedMarket.NEW_YORK;
import static com.aresstack.aitrader.application.practice.ScriptedMarket.XETRA;
import static com.aresstack.aitrader.application.practice.ScriptedMarket.d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a practice account knows about its purchases: day, money and the rate it was changed at. */
class PracticePurchasesTest {
    private final ScriptedMarket market = new ScriptedMarket();
    private int requests;

    @Test void everyPurchaseCountsWithWhatIsLeftOfIt() {
        market.tariff = Money.eur("10");
        market.rates.put("USD", d("1.25"));
        PracticeBroker broker = new PracticeBroker(PracticeStore.inMemory(), market, Runnable::run);
        broker.attach(market);
        AccountId account = broker.accounts().getFirst();
        PracticePurchases purchases = new PracticePurchases(broker);
        assertTrue(purchases.of(account, position(broker, account)).isEmpty());

        market.quote(XETRA, "99", "100");
        broker.place(account, "request-" + ++requests, OrderDraft.builder(XETRA, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, d("10")).build());
        List<CurrencySplit.Purchase> first = purchases.of(account, position(broker, account));
        assertEquals(1, first.size());
        assertEquals(LocalDate.of(2026, 3, 2), first.getFirst().day());
        assertEquals(0, d("1010").compareTo(first.getFirst().cost()), "with its fee: " + first);
        assertNull(first.getFirst().exchanged(), "paid in euros");

        market.now = market.now.plus(Duration.ofDays(1)).plus(Duration.ofHours(6));
        market.quote(NEW_YORK, "124", "125");
        broker.place(account, "request-" + ++requests, OrderDraft.builder(NEW_YORK, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, d("10")).build());
        broker.place(account, "request-" + ++requests, OrderDraft.builder(NEW_YORK, OrderDraft.Side.SELL, OrderDraft.Type.MARKET, d("5")).build());

        List<CurrencySplit.Purchase> both = purchases.of(account, position(broker, account));
        assertEquals(2, both.size());
        assertEquals(0, d("5").compareTo(both.getFirst().quantity()), "the oldest pieces went first");
        assertEquals(0, d("505").compareTo(both.getFirst().cost()));
        assertEquals(LocalDate.of(2026, 3, 3), both.getLast().day());
        assertEquals("USD", both.getLast().exchanged().from());
        assertEquals(0, d("0.8").compareTo(both.getLast().exchanged().value()), "the rate of the booking");
        assertTrue(purchases.of(new AccountId("DEMO-DEPOT"), position(broker, account)).isEmpty(), "no practice account");
    }

    private static PositionValuation position(PracticeBroker broker, AccountId account) {
        AccountPosition held = broker.portfolio(account).positions().stream().findFirst().orElse(new AccountPosition("DEMO-A", d("1"), d("1"), d("1")));
        return new ValueAccountPositions().value(held, "EUR", ScriptedMarket.SHARE, (Listing) null, null, ScriptedMarket.MORNING);
    }
}
