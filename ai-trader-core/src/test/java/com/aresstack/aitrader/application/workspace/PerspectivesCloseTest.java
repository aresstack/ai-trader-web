package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.port.WorkspaceStore;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Closing waits for a save that is being written. Otherwise the file is still being written after the
 * owner believes the store is closed; a test that then removes its folder failed now and then.
 */
class PerspectivesCloseTest {
    @Test void closeReturnsOnlyAfterARunningSaveHasFinished() throws Exception {
        CountDownLatch writing = new CountDownLatch(1);
        AtomicBoolean written = new AtomicBoolean();
        AtomicInteger saves = new AtomicInteger();
        Perspectives perspectives = new Perspectives(new WorkspaceStore() {
            @Override public PerspectiveSet load() { return PerspectiveSet.empty(); }
            @Override public void save(PerspectiveSet set) {
                saves.incrementAndGet();
                writing.countDown();
                try {
                    Thread.sleep(400);
                } catch (InterruptedException interrupted) {
                    return; // an interrupted write is a lost write
                }
                written.set(true);
            }
        });
        perspectives.load();
        perspectives.scheduleSave();
        assertTrue(writing.await(5, TimeUnit.SECONDS), "the debounced save starts");

        perspectives.close();
        assertTrue(written.get(), "the running save is complete when close returns");

        perspectives.scheduleSave(); // a late change after closing neither fails nor writes
        Thread.sleep(1000);
        assertEquals(1, saves.get());
    }

    @Test void aSaveThatHasNotStartedIsDropped() throws Exception {
        AtomicInteger saves = new AtomicInteger();
        Perspectives perspectives = new Perspectives(new WorkspaceStore() {
            @Override public PerspectiveSet load() { return PerspectiveSet.empty(); }
            @Override public void save(PerspectiveSet set) { saves.incrementAndGet(); }
        });
        perspectives.load();
        perspectives.scheduleSave();
        long started = System.nanoTime();
        perspectives.close();
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 500, "close does not wait for the quiet period");
        Thread.sleep(1000);
        assertEquals(0, saves.get());
    }
}
