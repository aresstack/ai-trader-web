package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.trading.data.CostInquiry;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.ACCOUNT;
import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.OTHER_ACCOUNT;
import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.n;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Acceptance test B08: an account switch while a cost request is under way, then a reconnect in
 * which a partial execution arrives twice. The old answer is discarded, the execution counts
 * exactly once, and no outdated holding is ever presented as free.
 */
class B08AccountSwitchAndReconnectTest {
    private static final String PRODUCT = TradingFixtures.PRODUCT.instrumentId();
    private static final String ORDER = "DEMO-SELL-1";

    private final DemoDataSupply supply = DemoDataSupply.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()));

    @AfterEach
    void close() {
        supply.close();
    }

    @Test
    void accountSwitchDiscardsTheRunningCostAnswer() {
        supply.costs().hold();
        List<CostEstimate> direct = new ArrayList<>();
        List<CostInquiry.View> views = new ArrayList<>();
        OrderDraft draft = sell("500", "2.12");
        supply.data().brokerCosts().estimate(draft, direct::add, failure -> { });
        CostInquiry inquiry = new CostInquiry(supply.data().brokerCosts(), views::add);
        inquiry.request(draft);
        assertEquals(CostInquiry.Status.PENDING, inquiry.view().status());
        long before = supply.data().account().generation();

        supply.selectAccount(OTHER_ACCOUNT);
        supply.costs().release();

        assertTrue(supply.data().account().generation() > before, "an account switch starts a new generation");
        assertTrue(direct.isEmpty(), "the answer for the former account must not arrive");
        assertTrue(views.stream().noneMatch(view -> view.status() == CostInquiry.Status.CONFIRMED));
        assertEquals(2, supply.data().discardedCostAnswers());

        // Asked again for the account now selected, the answer arrives.
        inquiry.request(draft);
        assertEquals(CostInquiry.Status.CONFIRMED, inquiry.view().status());
        assertEquals(0, n("1060").compareTo(inquiry.view().estimate().orElseThrow().tradeValue().orElseThrow()));
    }

    @Test
    void otherAccountNeverShowsTheFormerAccountsHoldings() {
        supply.account().workingOrder(ACCOUNT, ORDER, PRODUCT, OrderDraft.Side.SELL, "500", "2.12");
        assertEquals(0, n("1000").compareTo(quantity(supply.data().account())));

        supply.selectAccount(OTHER_ACCOUNT);

        AccountState other = supply.data().account();
        assertEquals(OTHER_ACCOUNT, other.account());
        assertTrue(other.reconciled());
        assertTrue(other.positions().isEmpty());
        assertTrue(other.orders().isEmpty());
    }

    @ParameterizedTest(name = "broker reports cumulative quantity: {0}")
    @ValueSource(booleans = {true, false})
    void reconnectCountsADoubledPartialExecutionOnce(boolean reportsCumulative) {
        List<AccountState> states = new ArrayList<>();
        supply.data().followAccount(states::add);
        supply.account().workingOrder(ACCOUNT, ORDER, PRODUCT, OrderDraft.Side.SELL, "500", "2.12", reportsCumulative);
        supply.account().fill(ACCOUNT, ORDER, "200", "2.12");
        AccountState before = supply.data().account();
        assertTrue(before.reconciled());
        assertEquals(0, n("800").compareTo(quantity(before)));
        assertEquals(0, n("300").compareTo(order(before).reserved()));
        int readsBefore = supply.account().portfolioReads();

        supply.disconnect();

        AccountState offline = supply.data().account();
        assertFalse(offline.reconciled(), "nothing is current without a connection");
        assertFalse(offline.positionsKnown());
        assertTrue(offline.positions().isEmpty(), "an outdated holding must not be offered as free");
        assertTrue(offline.orders().isEmpty());
        assertTrue(offline.generation() > before.generation());

        // While offline 100 more pieces are executed; after the reconnect the broker reports that execution twice.
        supply.account().fill(ACCOUNT, ORDER, "100", "2.12");
        supply.account().replayLastExecution(ACCOUNT, ORDER);
        supply.reconnect();

        AccountState after = supply.data().account();
        assertTrue(after.reconciled(), "positions and orders were read again after the reconnect");
        assertTrue(supply.account().portfolioReads() > readsBefore, "the account snapshot is read anew");
        assertEquals(0, n("700").compareTo(quantity(after)));
        assertEquals(0, n("300").compareTo(order(after).executed()), "200 + 100, the replayed 100 not again");
        assertEquals(0, n("200").compareTo(order(after).reserved()));
        List<TradeActivity.Execution> executions = supply.data().executions();
        assertEquals(2, executions.size(), "every execution exactly once");
        assertEquals(0, n("300").compareTo(executions.stream().map(TradeActivity.Execution::quantity).reduce(BigDecimal.ZERO, BigDecimal::add)));
        // Free pieces: 700 held minus 200 still reserved by the working order.
        assertEquals(0, n("500").compareTo(quantity(after).subtract(order(after).reserved())));
        // No state since the outage offered more than was really free.
        for (AccountState state : states) {
            if (state.generation() < offline.generation() || !state.reconciled()) continue;
            BigDecimal reserved = state.orders().stream().map(BrokerOrderState::reserved).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertTrue(quantity(state).subtract(reserved).compareTo(n("500")) <= 0, "free pieces after the reconnect");
        }
    }

    @Test
    void replayDuringARunningStreamStaysDropped() {
        supply.account().workingOrder(ACCOUNT, ORDER, PRODUCT, OrderDraft.Side.SELL, "500", "2.12", false);
        supply.account().fill(ACCOUNT, ORDER, "200", "2.12");
        supply.disconnect();
        supply.account().replayLastExecution(ACCOUNT, ORDER);
        supply.reconnect();
        assertEquals(0, n("200").compareTo(order(supply.data().account()).executed()));

        // The broker keeps the doubled row in every later snapshot; a real further fill still counts.
        supply.account().fill(ACCOUNT, ORDER, "50", "2.13");

        assertEquals(0, n("250").compareTo(order(supply.data().account()).executed()));
        assertEquals(2, supply.data().executions().size());
    }

    private OrderDraft sell(String quantity, String limit) {
        return new OrderDraft(TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, n(quantity), n(limit), null, null);
    }

    private static BigDecimal quantity(AccountState state) {
        return state.positions().stream().filter(position -> position.instrumentId().equals(PRODUCT))
                .map(AccountPosition::quantity).findFirst().orElse(BigDecimal.ZERO);
    }

    private static BrokerOrderState order(AccountState state) {
        return state.orders().stream().filter(order -> order.orderId().equals(ORDER)).findFirst().orElseThrow();
    }
}
