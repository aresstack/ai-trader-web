package demo.ui.fx;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.practice.PracticeStore;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the user is asked and told about an order for the practice account. */
class PracticeOrderFlowTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-02T09:30:00Z"), ZoneOffset.UTC);

    private final PracticePrices prices = new PracticePrices(CLOCK);
    private final PracticeBroker practice = new PracticeBroker(PracticeStore.inMemory(), CLOCK, Runnable::run);
    private final AccountId account = practice.accounts().getFirst();
    private final List<String> asked = new ArrayList<>();
    private final List<String> reports = new ArrayList<>();
    private OrderChange wanted;
    private final OrderDesk desk = OrderDesk.simulated(OrderCostPort.unavailable("Test"), practice, () -> account, CLOCK).withPractice(practice, CLOCK);
    private final OrderFlow flow = new OrderFlow(desk, new OrderFlow.Asker() {
        @Override public boolean confirm(String title, String text) {
            asked.add(text);
            return true;
        }

        @Override public Optional<OrderChange> change(BrokerOrder order) {
            return Optional.of(wanted);
        }
    }, Runnable::run, Runnable::run, reports::add);

    private static OrderDraft.Builder buy(String pieces) {
        return OrderDraft.builder(PracticePrices.XETRA, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, new BigDecimal(pieces)).limit(new BigDecimal("100"));
    }

    @Test void aStopAboveTheEntryIsToldBeforeAnybodyIsAsked() {
        practice.attach(prices);
        flow.practise(buy("10").build(), new PracticeExit(new BigDecimal("101"), new BigDecimal("120")), "", "Demo Aktie");
        assertEquals(List.of("Der Stopp muss unter dem Einstieg liegen."), reports);
        assertEquals(List.of(), asked);
        assertTrue(practice.orders(account).isEmpty());
        flow.practise(buy("10").build(), new PracticeExit(new BigDecimal("90"), new BigDecimal("120")), "", "Demo Aktie");
        assertEquals(1, asked.size());
        assertTrue(reports.getLast().startsWith("Gekauft: 10 Stück zu 100,00 €"), reports.getLast());
        assertTrue(reports.getLast().endsWith(" €."), reports.getLast());
    }

    @Test void whatTheAccountCannotPayOrHoldIsToldBeforeAnybodyIsAsked() {
        practice.attach(prices);
        flow.practise(buy("1000").build(), null, "", "Demo Aktie");
        assertTrue(reports.getLast().startsWith("Dafür reicht das Übungsgeld nicht: Nötig sind etwa 100."), reports.getLast());
        assertEquals(List.of(), asked);

        flow.practise(buy("10").limit(new BigDecimal("95")).build(), new PracticeExit(new BigDecimal("90"), null), "", "Demo Aktie");
        BrokerOrder waiting = practice.orders(account).getFirst();
        asked.clear();
        wanted = new OrderChange(null, new BigDecimal("89"), null, null);
        flow.change(waiting);
        assertEquals("Der Stopp muss unter dem Einstieg liegen.", reports.getLast());
        assertEquals(List.of(), asked);
        wanted = new OrderChange(null, new BigDecimal("94"), null, null);
        flow.change(waiting);
        assertEquals(1, asked.size());
        assertEquals(0, new BigDecimal("94").compareTo(practice.order(account, waiting.id()).orElseThrow().limit()));
    }

    @Test void ofAnImmediateOrderItIsSaidHowMuchOfItWasBought() {
        practice.attach(prices);
        prices.offered = "4";
        flow.practise(buy("10").restriction(OrderDraft.Restriction.IMMEDIATE_OR_CANCEL).build(), null, "", "Demo Aktie");
        assertTrue(reports.getLast().startsWith("Gekauft: 4 Stück zu 100,00 €"), reports.getLast());
        assertTrue(reports.getLast().endsWith(" Mehr gab es zu diesem Preis nicht, der Rest ist verfallen (6 Stück)."), reports.getLast());
        flow.practise(buy("10").restriction(OrderDraft.Restriction.FILL_OR_KILL).build(), null, "", "Demo Aktie");
        assertEquals("Nicht ausgeführt. Zu diesem Preis wurden nur 4 Stück angeboten.", reports.getLast());
    }
}
