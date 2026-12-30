package com.aresstack.aitrader.application.journal;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalExecution.Kind;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import com.aresstack.aitrader.domain.journal.Ledger;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JournalTest {
    private static final JournalBook PRACTICE = new JournalBook("book", "Übungskonto", true, false), DEPOT = new JournalBook("9990001", "Depot", false, false);
    private final JournalStore store = JournalStore.inMemory();
    private List<JournalExecution> files = List.of();

    private Journal journal() {
        return new Journal(store, CurrencyRates.none(), () -> files, Runnable::run);
    }

    private static JournalExecution line(String id, String book, Kind kind, String time, boolean timed, int pieces, String price, String fee) {
        BigDecimal quantity = BigDecimal.valueOf(pieces), each = new BigDecimal(price);
        return new JournalExecution(id, book, InstrumentRef.ofWkn("DEMO01", ""), null, kind, Ledger.at(time), timed, quantity, each, "EUR", null,
                fee == null ? null : new BigDecimal(fee), "", null, null);
    }

    @Test void sentencesStayWithTheirTradeAcrossAStart() {
        Journal journal = journal();
        journal.complete(PRACTICE, new Ledger().buy("DEMO1", "2026-01-05T10:00", 10, "100").lines());
        String id = journal.pages().getFirst().trades().trades().getFirst().id();
        journal.note(id, note -> note.why("Weil sie gefallen ist"));
        journal.complete(PRACTICE, new Ledger().buy("DEMO1", "2026-01-05T10:00", 10, "100").sell("DEMO1", "2026-01-06T10:00", 10, "110").lines());
        journal.note(id, note -> note.lesson("Geduld lohnt sich"));

        JournalTrade later = journal().trade(id).orElseThrow();
        assertEquals("Weil sie gefallen ist", later.why());
        assertEquals("Geduld lohnt sich", later.note().lesson());
        assertEquals(0, new BigDecimal("100").compareTo(later.result()));
    }

    @Test void theFirstPlanCounts() {
        Journal journal = journal();
        journal.complete(PRACTICE, new Ledger().plan("90", "120").buy("DEMO1", "2026-01-05T10:00", 10, "100").lines());
        journal.complete(PRACTICE, new Ledger().plan("70", "120").buy("DEMO1", "2026-01-05T10:00", 10, "100").sell("DEMO1", "2026-01-09T10:00", 10, "75").lines());
        JournalTrade trade = journal.pages().getFirst().trades().trades().getFirst();
        assertEquals(new BigDecimal("90"), trade.stop());
        assertEquals(JournalTrade.StopOutcome.BROKEN, trade.stopOutcome());
    }

    @Test void anAccountThatWasStartedOverStaysToLookBackAt() {
        Journal journal = journal();
        journal.complete(PRACTICE, new Ledger().round("2026-01-05", 1, 10).lines());
        journal.practising(List.of("new"));
        assertTrue(journal.pages().getFirst().book().past());
        assertEquals(1, journal.pages().getFirst().counted().size());
    }

    @Test void aTradeOfTheBankAndOfItsFileIsCountedOnce() {
        Journal journal = journal();
        journal.latest(DEPOT, List.of(line("o1#1", "9990001", Kind.BUY, "2026-01-05T09:12", true, 60, "10", null),
                line("o1#2", "9990001", Kind.BUY, "2026-01-05T09:13", true, 40, "10", null)));
        journal.latest(DEPOT, List.of(line("o2#1", "9990001", Kind.STOP, "2026-01-08T16:00", true, 100, "9", null)));
        files = List.of(line("f1", "Depot 9990001", Kind.BUY, "2026-01-05T12:00", false, 100, "10", "4"),
                line("f2", "Depot 9990001", Kind.SALE, "2026-01-08T12:00", false, 100, "9", "3"),
                line("f0", "Depot 9990001", Kind.BUY, "2025-12-01T12:00", false, 1, "10", "1"));
        journal.refresh();
        assertEquals(1, journal.pages().size());
        Journal.Page page = journal.pages().getFirst();
        JournalTrade trade = page.trades().trades().getFirst();
        assertEquals(3, trade.executions().size());
        assertEquals(Kind.STOP, trade.last().kind(), "the file does not know that it was the stop, the order does");
        assertEquals(Ledger.at("2026-01-08T16:00"), trade.last().time());
        assertEquals(0, new BigDecimal("8").compareTo(trade.fees()), "the file states the fees");
    }

    @Test void whatTheBankNoLongerListsStaysKnown() {
        Journal journal = journal();
        journal.latest(DEPOT, List.of(line("o1#1", "9990001", Kind.BUY, "2026-01-05T09:12", true, 100, "10", null)));
        Journal later = journal();
        later.latest(DEPOT, List.of(line("o2#1", "9990001", Kind.SALE, "2026-02-08T16:00", true, 100, "11", null)));
        assertEquals(1, later.pages().getFirst().counted().size());
        assertTrue(later.pages().getFirst().trades().unmatched().isEmpty());
    }

    @Test void ordersOfTheBankBecomeExecutions() {
        Instrument share = new Instrument("i1", "Demo Industrie AG", "", "EUR", "", "DEMO01", BigDecimal.ONE, List.of("E1"), "", "Aktie");
        List<BrokerOrder> orders = new ArrayList<>();
        orders.add(order("o1", OrderDraft.Side.BUY, null, "2026-01-05T09:12", "10"));
        orders.add(order("o2", OrderDraft.Side.SELL, "9", "2026-01-06T09:12", "8.95"));
        List<JournalExecution> lines = JournalSources.bank("9990001", orders, id -> Optional.of(share), order -> "EUR", (order, instrument, executed) -> Optional.empty());
        assertEquals(List.of(Kind.BUY, Kind.STOP), lines.stream().map(JournalExecution::kind).toList());
        assertEquals(new BigDecimal("9"), lines.getFirst().stop());
    }

    @Test void theBankChargesThePartsOfADayTogether() {
        Instrument share = new Instrument("i1", "Demo Industrie AG", "", "EUR", "", "DEMO01", BigDecimal.ONE, List.of("E1"), "", "Aktie");
        List<OrderExecution> parts = List.of(part("40", "10", "2026-01-05T09:12"), part("60", "11", "2026-01-05T15:00"), part("20", "12", "2026-01-06T10:00"));
        BrokerOrder order = new BrokerOrder("o1", "i1", "E1", OrderDraft.Side.BUY, "", new BigDecimal("120"), null, null, "", OrderLifecycleStatus.FILLED,
                OrderActionState.values()[0], null, parts, Ledger.at("2026-01-05T09:00"), Ledger.at("2026-01-06T10:00"));
        List<String> asked = new ArrayList<>();
        List<JournalExecution> lines = JournalSources.bank("9990001", List.of(order), id -> Optional.of(share), any -> "EUR", (one, instrument, executed) -> {
            asked.add(executed.quantity().toPlainString() + " x " + executed.price().stripTrailingZeros().toPlainString());
            return Optional.of(new BigDecimal("9.90"));
        });
        assertEquals(List.of("100 x 10.6", "20 x 12"), asked, "the pieces of a day at their average price");
        assertEquals(List.of("9.90", "0", "9.90"), lines.stream().map(line -> line.fee().toPlainString()).toList());
    }

    private static OrderExecution part(String pieces, String price, String time) {
        return new OrderExecution(new BigDecimal(pieces), new BigDecimal(price), Ledger.at(time), ExecutionBookingStatus.BOOKED);
    }

    private static BrokerOrder order(String id, OrderDraft.Side side, String stop, String time, String price) {
        return new BrokerOrder(id, "i1", "E1", side, "", BigDecimal.TEN, null, stop == null ? null : new BigDecimal(stop), "", OrderLifecycleStatus.FILLED, OrderActionState.values()[0], null,
                List.of(new OrderExecution(BigDecimal.TEN, new BigDecimal(price), Ledger.at(time), ExecutionBookingStatus.BOOKED)), Ledger.at(time), Ledger.at(time));
    }
}
