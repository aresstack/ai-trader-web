package com.aresstack.aitrader.application.today.cards;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.concurrent.Executor;

/** Runs only a few tasks at the same time, so that opening the page does not ask a provider for sixty things at once. */
public final class FewAtATime implements Executor {
    private final Executor worker;
    private final int most;
    private final Deque<Runnable> waiting = new ArrayDeque<>();
    private int running;

    public FewAtATime(Executor worker, int most) {
        this.worker = Objects.requireNonNull(worker, "worker");
        if (most < 1) throw new IllegalArgumentException("At least one task has to run.");
        this.most = most;
    }

    @Override public void execute(Runnable task) {
        synchronized (waiting) {
            waiting.add(Objects.requireNonNull(task, "task"));
            if (running == most) return;
            running++;
        }
        try {
            worker.execute(this::drain);
        } catch (RuntimeException rejected) {
            synchronized (waiting) {
                running--;
                waiting.remove(task);
            }
            throw rejected;
        }
    }

    private void drain() {
        while (true) {
            Runnable task;
            synchronized (waiting) {
                task = waiting.poll();
                if (task == null) {
                    running--;
                    return;
                }
            }
            try {
                task.run();
            } catch (RuntimeException failure) {
                // Whoever handed the task in deals with its failure; the next one still runs.
            }
        }
    }
}
