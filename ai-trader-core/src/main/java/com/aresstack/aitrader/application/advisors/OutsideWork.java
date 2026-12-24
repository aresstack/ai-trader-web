package com.aresstack.aitrader.application.advisors;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Tasks an advisor hands to someone outside the application: an assistant that works through the desk's tools
 * takes the place of the advisor's large model. The advisor's fast model leads the conversation; what it hands
 * over waits here until the assistant has fetched and answered it. Nobody is called: the assistant asks for
 * work when it has time for it, and an advisor whose task nobody answers in time says so. Safe from any thread.
 *
 * <p>A task that was fetched but not answered is offered again after a while: the one who fetched it may never
 * have received it (seen in use: the call that waited for work was cut off by its caller's time limit while the
 * application was still holding it open).</p>
 */
public final class OutsideWork {
    /**
     * One task.
     *
     * @param id           counts the tasks from 1
     * @param conversation what was said before the task, oldest first
     */
    public record Task(long id, String advisorId, String task, List<AdvisorModel.Turn> conversation) {
    }

    /** How long a fetched task is left to the one who fetched it before it is offered again. */
    static final Duration LEASE = Duration.ofSeconds(30);

    private final Object lock = new Object();
    private final java.util.function.LongSupplier nanoTime;
    /** Fetched and not yet answered: task id to the task and when it was fetched. */
    private final Map<Long, Task> fetched = new LinkedHashMap<>();
    private final Map<Long, Long> fetchedAt = new LinkedHashMap<>();
    private final List<Task> waiting = new ArrayList<>();
    private final Map<Long, String> results = new LinkedHashMap<>();
    private final java.util.Set<Long> open = new java.util.HashSet<>();
    private long handed;

    public OutsideWork() {
        this(System::nanoTime);
    }

    /** @param nanoTime the clock for the lease, for tests */
    OutsideWork(java.util.function.LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
    }

    /**
     * Hands a task over and waits for its result.
     *
     * @param patience  how long to wait
     * @param cancelled asked while waiting; once true, the wait ends
     * @return the result; empty when nobody answered in time or the wait was cancelled
     */
    public Optional<String> hand(String advisorId, String task, List<AdvisorModel.Turn> conversation, Duration patience,
                                 BooleanSupplier cancelled) {
        long deadline = System.nanoTime() + patience.toNanos();
        synchronized (lock) {
            long id = ++handed;
            waiting.add(new Task(id, advisorId, task, List.copyOf(conversation)));
            open.add(id);
            lock.notifyAll();
            try {
                while (!results.containsKey(id)) {
                    long left = (deadline - System.nanoTime()) / 1_000_000;
                    if (left <= 0 || cancelled != null && cancelled.getAsBoolean()) break;
                    lock.wait(Math.min(left, 250));
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            // Whatever happened, the task is closed: a result that comes later has nobody waiting for it.
            open.remove(id);
            fetched.remove(id);
            fetchedAt.remove(id);
            waiting.removeIf(waitingTask -> waitingTask.id() == id);
            return Optional.ofNullable(results.remove(id));
        }
    }

    /** The next task nobody has fetched yet, waiting up to the given time for one to arrive. */
    public Optional<Task> next(Duration wait) {
        long deadline = System.nanoTime() + wait.toNanos();
        synchronized (lock) {
            try {
                while (true) {
                    // A task fetched long ago without an answer goes back to the front of the queue.
                    long now = nanoTime.getAsLong();
                    for (Long id : new ArrayList<>(fetchedAt.keySet())) {
                        if (now - fetchedAt.get(id) >= LEASE.toNanos()) {
                            waiting.add(0, fetched.remove(id));
                            fetchedAt.remove(id);
                        }
                    }
                    if (!waiting.isEmpty()) break;
                    long left = (deadline - System.nanoTime()) / 1_000_000;
                    if (left <= 0) return Optional.empty();
                    lock.wait(Math.min(left, 1_000));
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
            Task task = waiting.remove(0);
            fetched.put(task.id(), task);
            fetchedAt.put(task.id(), nanoTime.getAsLong());
            return Optional.of(task);
        }
    }

    /**
     * Answers a task.
     *
     * @return false when nobody waits for this task any more (answered already, or the advisor gave up waiting)
     */
    public boolean done(long id, String result) {
        if (result == null || result.isBlank()) throw new IllegalArgumentException("Ein Ergebnis ohne Text.");
        synchronized (lock) {
            if (!open.contains(id) || results.containsKey(id)) return false;
            results.put(id, result.strip());
            fetched.remove(id);
            fetchedAt.remove(id);
            lock.notifyAll();
            return true;
        }
    }
}
