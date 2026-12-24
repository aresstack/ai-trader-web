package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutsideWorkTest {
    private final OutsideWork work = new OutsideWork();
    private final List<AdvisorModel.Turn> said = List.of(new AdvisorModel.Turn(true, "Mach die Schrift größer."));

    @Test
    void aTaskWaitsUntilSomeoneFetchesAndAnswersIt() throws Exception {
        CompletableFuture<Optional<String>> result = CompletableFuture.supplyAsync(
                () -> work.hand("forschung", "Schrift im Assistenten größer", said, Duration.ofSeconds(10), () -> false));

        OutsideWork.Task task = work.next(Duration.ofSeconds(5)).orElseThrow();
        assertEquals("forschung", task.advisorId());
        assertEquals("Schrift im Assistenten größer", task.task());
        assertEquals(said, task.conversation());
        assertTrue(work.done(task.id(), "  Ist größer, bitte ansehen.  "));

        assertEquals(Optional.of("Ist größer, bitte ansehen."), result.get(5, TimeUnit.SECONDS));
        assertFalse(work.done(task.id(), "Noch einmal."), "answered already");
    }

    @Test
    void whenNobodyAnswersInTimeTheWaitEndsEmptyAndALateAnswerIsRefused() {
        Optional<String> result = work.hand("forschung", "Auftrag", said, Duration.ofMillis(150), () -> false);

        assertTrue(result.isEmpty());
        assertTrue(work.next(Duration.ZERO).isEmpty(), "a task nobody waits for is not offered any more");
        assertFalse(work.done(1, "Zu spät."));
    }

    @Test
    void hangingUpEndsTheWait() {
        long started = System.nanoTime();

        Optional<String> result = work.hand("forschung", "Auftrag", said, Duration.ofSeconds(30), () -> true);

        assertTrue(result.isEmpty());
        assertTrue(System.nanoTime() - started < 5_000_000_000L);
    }

    @Test
    void askingForWorkWhenThereIsNoneReturnsAfterTheWait() {
        assertTrue(work.next(Duration.ofMillis(100)).isEmpty());
    }

    @Test
    void aTaskThatWasFetchedButNeverAnsweredIsOfferedAgainAfterAWhile() throws Exception {
        java.util.concurrent.atomic.AtomicLong clock = new java.util.concurrent.atomic.AtomicLong();
        OutsideWork leased = new OutsideWork(clock::get);
        CompletableFuture<Optional<String>> result = CompletableFuture.supplyAsync(
                () -> leased.hand("forschung", "Auftrag", said, Duration.ofSeconds(10), () -> false));

        OutsideWork.Task first = leased.next(Duration.ofSeconds(5)).orElseThrow();
        assertTrue(leased.next(Duration.ZERO).isEmpty(), "it belongs to the one who fetched it for now");

        clock.addAndGet(OutsideWork.LEASE.toNanos());
        OutsideWork.Task again = leased.next(Duration.ZERO).orElseThrow();
        assertEquals(first.id(), again.id());

        assertTrue(leased.done(again.id(), "Erledigt."));
        assertEquals(Optional.of("Erledigt."), result.get(5, TimeUnit.SECONDS));
        clock.addAndGet(OutsideWork.LEASE.toNanos());
        assertTrue(leased.next(Duration.ZERO).isEmpty(), "an answered task is not offered again");
    }
}
