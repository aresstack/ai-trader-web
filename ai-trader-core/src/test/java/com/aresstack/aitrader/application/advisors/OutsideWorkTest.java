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
                () -> work.hand("entwicklung", "Schrift im Assistenten größer", said, Duration.ofSeconds(10), () -> false));

        OutsideWork.Task task = work.next(Duration.ofSeconds(5)).orElseThrow();
        assertEquals("entwicklung", task.advisorId());
        assertEquals("Schrift im Assistenten größer", task.task());
        assertEquals(said, task.conversation());
        assertTrue(work.done(task.id(), "  Ist größer, bitte ansehen.  "));

        assertEquals(Optional.of("Ist größer, bitte ansehen."), result.get(5, TimeUnit.SECONDS));
        assertFalse(work.done(task.id(), "Noch einmal."), "answered already");
    }

    @Test
    void whenNobodyAnswersInTimeTheWaitEndsEmptyAndALateAnswerIsRefused() {
        Optional<String> result = work.hand("entwicklung", "Auftrag", said, Duration.ofMillis(150), () -> false);

        assertTrue(result.isEmpty());
        assertTrue(work.next(Duration.ZERO).isEmpty(), "a task nobody waits for is not offered any more");
        assertFalse(work.done(1, "Zu spät."));
    }

    @Test
    void hangingUpEndsTheWait() {
        long started = System.nanoTime();

        Optional<String> result = work.hand("entwicklung", "Auftrag", said, Duration.ofSeconds(30), () -> true);

        assertTrue(result.isEmpty());
        assertTrue(System.nanoTime() - started < 5_000_000_000L);
    }

    @Test
    void askingForWorkWhenThereIsNoneReturnsAfterTheWait() {
        assertTrue(work.next(Duration.ofMillis(100)).isEmpty());
    }
}
