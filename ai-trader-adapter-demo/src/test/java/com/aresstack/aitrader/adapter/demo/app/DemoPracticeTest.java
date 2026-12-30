package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeReport;
import com.aresstack.aitrader.application.practice.PracticeStore;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The account the demo begins with has a past that adds up, on whatever day the demo is started. */
class DemoPracticeTest {
    private static Clock at(String moment) {
        return Clock.fixed(Instant.parse(moment), ZoneId.of("Europe/Berlin"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-03-02T10:30:00Z", "2026-12-30T17:00:00Z", "2027-01-02T23:30:00Z", "2027-06-14T05:00:00Z"})
    void theAccountHasPositionsOrdersAndACourse(String moment) {
        Clock clock = at(moment);
        PracticeAccount account = DemoPractice.account(clock);
        assertEquals("Übungskonto", account.name());
        assertEquals("", account.owner(), "it is the user's own");
        assertTrue(account.days().size() >= 25, "the course of the account: " + account.days().size());
        assertTrue(account.bookings().stream().allMatch(booking -> booking.time().isBefore(clock.instant())), "all of it is past");
        assertTrue(account.bookings().stream().filter(booking -> booking.kind() == PracticeBooking.Kind.SELL).count() >= 3);

        PracticeBroker broker = new PracticeBroker(stored(account), clock, Runnable::run);
        AccountId id = account.accountId();
        PracticeReport report = broker.report(id);
        assertEquals(0, report.total().compareTo(report.cash().add(report.positions())), "cash and positions are the total");
        assertTrue(report.realisedResult().signum() != 0 && report.openResult().signum() != 0, "something was won and lost: " + report);
        BigDecimal parts = report.openResult().add(report.realisedResult());
        assertTrue(report.result().subtract(parts).abs().compareTo(new BigDecimal("0.05")) <= 0, "open and realised make the result: " + report);
        List<PracticeOrder> waiting = broker.practiceOrders(id).stream().filter(PracticeOrder::working).toList();
        assertTrue(waiting.stream().anyMatch(order -> order.terms().side() == OrderDraft.Side.BUY), "a purchase waits: " + waiting);
        assertTrue(broker.positions().stream().anyMatch(position -> position.origin().startsWith("Idee")), "one position came from an idea");
    }

    @Test void theSameDayMakesTheSameAccount() {
        assertEquals(DemoPractice.account(at("2026-12-30T17:00:00Z")), DemoPractice.account(at("2026-12-30T19:00:00Z")));
    }

    private static PracticeStore stored(PracticeAccount account) {
        PracticeStore store = PracticeStore.inMemory();
        store.save(account);
        return store;
    }
}
