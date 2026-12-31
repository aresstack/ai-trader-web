package com.aresstack.aitrader.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LaterTest {
    @Test void runsATaskAfterItsTime() throws Exception {
        CountDownLatch ran = new CountDownLatch(1);
        try (Later later = new Later()) {
            later.after(Duration.ofMillis(5), Runnable::run, ran::countDown);
            assertTrue(ran.await(10, TimeUnit.SECONDS));
        }
    }

    @Test @Timeout(30) void whatWaitsForLongIsForgottenOnceItIsClosed() throws Exception {
        Later later = new Later();
        AtomicBoolean ran = new AtomicBoolean();
        WeakReference<Object> program = waiting(later, ran);
        later.close();
        while (program.get() != null) {
            System.gc();
            Thread.sleep(20);
        }
        assertNull(program.get());
        later.after(Duration.ZERO, Runnable::run, () -> ran.set(true));
        Thread.sleep(50);
        assertFalse(ran.get(), "nothing starts once the program is closed");
    }

    private static WeakReference<Object> waiting(Later later, AtomicBoolean ran) {
        Object program = new Object();
        later.after(Duration.ofHours(1), Runnable::run, () -> ran.set(program.hashCode() != 0));
        return new WeakReference<>(program);
    }
}
