package demo.ui.fx;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeStore;
import com.aresstack.aitrader.application.trading.OrderPreview;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.practice.PracticeSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The order desk as a real connection builds it: the bank's counter is locked, the practice accounts have
 * their own. No order of the windows, whatever it does and whenever the depot is changed, touches the bank.
 */
class PracticeOrderSafetyTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-02T09:30:00Z"), ZoneOffset.UTC);
    private static final AccountId REAL = new AccountId("DEMO-DEPOT-1");
    private static final String LOCKED = "Orderaufgabe gesperrt";

    /** Every method of the bank's order connection, reading included, is written down here. */
    private final List<String> bankAsked = new ArrayList<>();
    private final OrderTradingPort bank = (OrderTradingPort) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {OrderTradingPort.class}, (proxy, method, arguments) -> {
                bankAsked.add(method.getName());
                throw new AssertionError("The bank was asked: " + method.getName());
            });
    private final PracticeBroker practice = new PracticeBroker(PracticeStore.inMemory(), CLOCK, Runnable::run);
    private final AccountId account = practice.accounts().getFirst();
    private final List<String> reports = new ArrayList<>();
    private final List<String> asked = new ArrayList<>();
    private AccountId chosen = account;
    private Runnable whileAsking = () -> { };
    private OrderDesk desk;

    @BeforeEach void open() {
        practice.attach(new PracticePrices(CLOCK));
        desk = OrderDesk.locked(OrderCostPort.unavailable("Test"), bank, () -> chosen, CLOCK, LOCKED).withPractice(practice, CLOCK);
    }

    private OrderFlow flow() {
        return new OrderFlow(desk, new OrderFlow.Asker() {
            @Override public boolean confirm(String title, String text) {
                asked.add(title + "\n" + text);
                whileAsking.run();
                return true;
            }

            @Override public Optional<OrderChange> change(BrokerOrder order) {
                return Optional.of(new OrderChange(null, new BigDecimal("91"), null, null));
            }
        }, Runnable::run, Runnable::run, reports::add);
    }

    private static OrderDraft buy(OrderDraft.Type type, String limit) {
        return OrderDraft.builder(PracticePrices.XETRA, OrderDraft.Side.BUY, type, new BigDecimal("10")).limit(limit == null ? null : new BigDecimal(limit)).build();
    }

    @Test void placingChangingAndCancellingInPracticeNeverReachesTheBank() {
        flow().practise(buy(OrderDraft.Type.MARKET, null), null, "", "Demo Aktie");
        assertEquals(OrderLifecycleStatus.FILLED, practice.orders(account).getFirst().status());
        flow().practise(buy(OrderDraft.Type.LIMIT, "90"), null, "", "Demo Aktie");
        BrokerOrder waiting = practice.orders(account).getLast();
        assertEquals(OrderLifecycleStatus.ACTIVE, waiting.status());
        flow().change(waiting);
        assertEquals(0, new BigDecimal("91").compareTo(practice.order(account, waiting.id()).orElseThrow().limit()));
        flow().cancel(waiting);
        assertEquals(OrderLifecycleStatus.CANCELED, practice.order(account, waiting.id()).orElseThrow().status());
        assertEquals(List.of(), bankAsked);
    }

    @Test void severalAreCancelledWithOneQuestionAndOnlyInPractice() {
        flow().practise(buy(OrderDraft.Type.LIMIT, "90"), null, "", "Demo Aktie");
        flow().practise(buy(OrderDraft.Type.LIMIT, "80"), null, "", "Demo Aktie");
        List<BrokerOrder> waiting = practice.orders(account);
        asked.clear();
        chosen = REAL;
        flow().cancelAll(waiting);
        assertEquals(LOCKED, reports.getLast());
        assertEquals(List.of(), asked);
        chosen = account;
        // The depot is changed while the question is open: nothing happens anywhere.
        whileAsking = () -> chosen = REAL;
        flow().cancelAll(waiting);
        assertTrue(practice.orders(account).stream().allMatch(order -> order.status() == OrderLifecycleStatus.ACTIVE));
        whileAsking = () -> { };
        chosen = account;
        asked.clear();
        flow().cancelAll(waiting);
        assertEquals(1, asked.size());
        assertEquals("2 Orders gestrichen.", reports.getLast());
        assertTrue(practice.orders(account).stream().allMatch(order -> order.status() == OrderLifecycleStatus.CANCELED));
        assertEquals(List.of(), bankAsked);
    }

    @Test void theRealDepotIsLockedTheMomentItIsChosen() {
        assertTrue(desk.open());
        chosen = REAL;
        assertFalse(desk.open());
        assertEquals(LOCKED, desk.lockReason());
        flow().place(buy(OrderDraft.Type.MARKET, null), null, List.of(), "Entwurf");
        flow().practise(buy(OrderDraft.Type.MARKET, null), null, "", "Demo Aktie");
        assertEquals(List.of(LOCKED, LOCKED), reports);
        assertEquals(List.of(), asked);
        assertTrue(practice.orders(account).isEmpty());
        assertEquals(List.of(), bankAsked);
    }

    @Test void withoutAQuestionBeforeSendingTheRealDepotStaysLockedJustTheSame() {
        practice.settings(PracticeSettings.USUAL.confirming(PracticeSettings.Confirmation.OFF));
        assertEquals(PracticeSettings.Confirmation.OFF, desk.confirmation());
        chosen = REAL;
        assertEquals(PracticeSettings.Confirmation.ONE_CLICK, desk.confirmation(), "the setting is for practice only");
        flow().place(buy(OrderDraft.Type.MARKET, null), null, List.of(), "Entwurf");
        assertEquals(List.of(LOCKED), reports);
        assertEquals(List.of(), bankAsked);
    }

    @Test void changingTheDepotWhileTheQuestionIsOpenSendsNothingAnywhere() {
        whileAsking = () -> chosen = REAL;
        flow().practise(buy(OrderDraft.Type.MARKET, null), null, "", "Demo Aktie");
        assertEquals(1, asked.size());
        assertTrue(practice.orders(account).isEmpty());
        assertEquals(List.of(), bankAsked);
        assertTrue(reports.getLast().contains("Depot wurde inzwischen gewechselt"), reports.toString());
    }

    @Test void anOrderPreparedForTheRealDepotIsRefusedEvenWhilePractising() {
        OrderPreview prepared = desk.previewPlace(REAL, buy(OrderDraft.Type.MARKET, null), null, "", null, List.of());
        OrderSubmission elsewhere = desk.confirm(prepared);
        assertEquals(OrderSubmission.Outcome.REJECTED, elsewhere.outcome());
        chosen = REAL;
        assertEquals(OrderSubmission.Reason.READ_ONLY, desk.confirm(prepared).reason());
        assertTrue(practice.orders(account).isEmpty());
        assertEquals(List.of(), bankAsked);
    }
}
