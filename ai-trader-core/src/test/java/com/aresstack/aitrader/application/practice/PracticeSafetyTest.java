package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.application.port.OrderTradingPort.OrderRejectedException;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.ManageOrders;
import com.aresstack.aitrader.application.trading.OrderPreview;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.application.trading.TradingGate;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.practice.ScriptedMarket.XETRA;
import static com.aresstack.aitrader.application.practice.ScriptedMarket.d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No order for play money can reach a bank, and no depot of the bank can be traded with play money. */
class PracticeSafetyTest {
    private static final AccountId DEPOT = new AccountId("DEMO-DEPOT-1");
    private final ScriptedMarket market = new ScriptedMarket();
    private final Bank bank = new Bank();
    private PracticeBroker practice;
    private AccountId account;

    @BeforeEach void start() {
        market.tariff = Money.eur("10");
        market.quote(XETRA, "99", "100");
        practice = new PracticeBroker(PracticeStore.inMemory(), market, Runnable::run);
        practice.attach(market);
        account = practice.accounts().getFirst();
    }

    private static OrderDraft buy() {
        return OrderDraft.builder(XETRA, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, d("10")).build();
    }

    @Test void thePracticeBrokerKnowsNoConnection() {
        for (Class<?> type : List.of(PracticeBroker.class, PracticeBook.class, PracticeUpkeep.class, OrderWatch.class, DeskPracticeMarket.class)) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                assertFalse(OrderTradingPort.class.isAssignableFrom(field.getType()) && field.getType() != PracticeBroker.class,
                        type.getSimpleName() + "." + field.getName() + " could send an order");
                assertFalse(AccountDataPort.class.isAssignableFrom(field.getType()) && field.getType() != PracticeBroker.class,
                        type.getSimpleName() + "." + field.getName() + " could read a depot");
            }
        }
    }

    @Test void aPracticeOrderHandedToTheBankIsTurnedAwayBeforeTheConnection() {
        OrderTradingPort guarded = new BankOrdersOnly(bank);
        assertThrows(OrderRejectedException.class, () -> guarded.place(account, "r", buy()));
        assertThrows(OrderRejectedException.class, () -> guarded.change(account, "r", "1-2", new OrderChange(d("5"), null, null, null)));
        assertThrows(OrderRejectedException.class, () -> guarded.cancel(account, "r", "1-2"));
        assertThrows(OrderRejectedException.class, () -> guarded.confirmHeld(account, "r", "1-2"));
        assertTrue(guarded.order(account, "1-2").isEmpty());
        assertTrue(guarded.findByRequest(account, "r").isEmpty());
        assertEquals(List.of(), bank.asked);
    }

    @Test void evenAnOpenDeskOfTheBankCannotSendAPracticeOrder() {
        TradingGate open = new TradingGate();
        open.enable("Test");
        ManageOrders desk = new ManageOrders(new BankOrdersOnly(bank), open, market);
        OrderPreview preview = desk.previewPlace(account, buy(), null, List.of());
        assertEquals(OrderSubmission.Outcome.REJECTED, desk.confirm(preview).outcome());
        assertEquals(List.of(), bank.asked);
    }

    @Test void theOrdersOfADepotDoNotReachThePracticeAccount() {
        assertThrows(OrderRejectedException.class, () -> practice.place(DEPOT, "r", buy()));
        assertThrows(OrderRejectedException.class, () -> practice.change(DEPOT, "r", "1-2", new OrderChange(d("5"), null, null, null)));
        assertThrows(OrderRejectedException.class, () -> practice.cancel(DEPOT, "r", "1-2"));
        assertTrue(practice.orders(account).isEmpty());
    }

    @Test void theBankIsNeverAskedAboutAPracticeAccount() {
        AccountDataPort all = new RoutedAccounts(bank, practice);
        assertEquals(List.of(DEPOT, account), all.accounts());
        bank.asked.clear();
        practice.place(account, "r", buy());
        assertEquals(OrderLifecycleStatus.FILLED, all.orders(account).getFirst().status());
        assertEquals(1, all.portfolio(account).positions().size());
        assertEquals(0, d("8990").compareTo(all.cash(account).getFirst().amount()));
        List<Subscription> streams = List.of(all.subscribeOrders(account, value -> { }, failure -> { }),
                all.subscribeCash(account, value -> { }, failure -> { }), all.subscribePortfolio(account, value -> { }, failure -> { }));
        streams.forEach(Subscription::close);
        assertEquals(List.of(), bank.asked);
        all.cash(DEPOT);
        assertEquals(List.of("cash"), bank.asked);
    }

    /** A bank that writes down every contact. */
    private static final class Bank implements AccountDataPort, OrderTradingPort {
        private final List<String> asked = new ArrayList<>();

        @Override public List<AccountId> accounts() { asked.add("accounts"); return List.of(DEPOT); }
        @Override public AccountPortfolio portfolio(AccountId depot) { asked.add("portfolio"); return new AccountPortfolio(d("0"), "EUR", List.of()); }
        @Override public List<AccountCash> cash(AccountId depot) { asked.add("cash"); return List.of(); }
        @Override public Subscription subscribePortfolio(AccountId depot, Consumer<AccountPortfolio> onValue, Consumer<Throwable> onError) {
            asked.add("subscribePortfolio");
            return () -> { };
        }
        @Override public Subscription subscribeCash(AccountId depot, Consumer<List<AccountCash>> onValue, Consumer<Throwable> onError) {
            asked.add("subscribeCash");
            return () -> { };
        }
        @Override public List<BrokerOrder> orders(AccountId depot) { asked.add("orders"); return List.of(); }
        @Override public Subscription subscribeOrders(AccountId depot, Consumer<List<BrokerOrder>> onValue, Consumer<Throwable> onError) {
            asked.add("subscribeOrders");
            return () -> { };
        }
        @Override public Optional<BrokerOrder> order(AccountId depot, String orderId) { asked.add("order"); return Optional.empty(); }
        @Override public Optional<BrokerOrder> findByRequest(AccountId depot, String requestId) { asked.add("findByRequest"); return Optional.empty(); }
        @Override public BrokerOrder place(AccountId depot, String requestId, OrderDraft draft) { asked.add("place"); return null; }
        @Override public BrokerOrder change(AccountId depot, String requestId, String orderId, OrderChange change) { asked.add("change"); return null; }
        @Override public BrokerOrder cancel(AccountId depot, String requestId, String orderId) { asked.add("cancel"); return null; }
        @Override public BrokerOrder confirmHeld(AccountId depot, String requestId, String orderId) { asked.add("confirmHeld"); return null; }
    }
}
