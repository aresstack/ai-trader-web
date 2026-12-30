package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.product.ProductMemory.State;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ProductMemoryTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    private final List<State> written = new ArrayList<>();
    private Optional<State> kept = Optional.empty();

    private ProductMemory memory() {
        return new ProductMemory(new ProductMemory.Store() {
            @Override public Optional<State> load() { return kept; }
            @Override public void save(State state) {
                written.add(state);
                kept = Optional.of(state);
            }
        }, Runnable::run);
    }

    @Test void whatWasSetIsThereAfterTheNextStart() {
        ProductMemory memory = memory();
        assertEquals(ProductReminders.USUAL, memory.current().reminders());
        memory.change(state -> state.marking("DEMOW1", false));
        memory.change(state -> state.telling(List.of("DEMOW1 30"), TODAY));
        memory.change(state -> state.marking("DEMOW1", false));
        assertEquals(2, written.size(), "nothing is written when nothing is different");
        assertEquals(new State(Map.of("DEMOW1", false), null, Map.of("DEMOW1 30", TODAY)), memory().current());
    }

    @Test void whatWasToldLongAgoIsForgotten() {
        ProductMemory memory = memory();
        memory.change(state -> state.telling(List.of("DEMOW1 30"), TODAY));
        memory.change(state -> state.telling(List.of("DEMOX1 30"), TODAY.plusDays(401)));
        assertEquals(Map.of("DEMOX1 30", TODAY.plusDays(401)), memory.current().told());
    }

    @Test void aSlowDiskDoesNotBringBackAnOlderState() throws Exception {
        CountDownLatch writing = new CountDownLatch(1), both = new CountDownLatch(2);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        ProductMemory memory = new ProductMemory(new ProductMemory.Store() {
            @Override public Optional<State> load() { return Optional.empty(); }
            @Override public void save(State state) {
                writing.countDown();
                both.countDown();
                try {
                    both.await(300, TimeUnit.MILLISECONDS);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
                synchronized (written) {
                    written.add(state);
                }
            }
        }, workers);
        memory.change(state -> state.marking("DEMOW1", true));
        assertTrue(writing.await(10, TimeUnit.SECONDS));
        memory.change(state -> state.marking("DEMOX1", true));
        workers.shutdown();
        assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(List.of(1, 2), written.stream().map(state -> state.marks().size()).toList());
    }
}
