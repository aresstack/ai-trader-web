package com.aresstack.aitrader.adapter.tbmx;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Share one server subscription between listeners of an identical topic.
 *
 * <p>A late listener immediately receives the latest value. The server subscription ends when
 * the last listener leaves; failed or completed streams are replaced on the next request.
 *
 * <p>A stream is expected to push its changes. One that stays silent is asked again: the server
 * subscription is replaced by a fresh one, whose first answer is the current state. Listeners
 * only hear of it when that state differs. The wait starts short and doubles while the answer
 * stays the same (closed market), and starts short again after any change. A stream that failed
 * or was completed by the server is replaced the same way instead of leaving its listeners with
 * a frozen value. They are told when the server rejects the request, when the stream fails
 * {@value #FAILURES_IN_A_ROW} times in a row without a value in between, or when the connection is gone.
 */
final class TbmxSharedSubscriptions {
    private final TbmxSnapshotClient client;
    private final Map<String, Shared> topics = new HashMap<>();

    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.adapter.tbmx.stream");
    private static final java.util.concurrent.ScheduledExecutorService WATCH =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "tbmx-silent-streams");
                thread.setDaemon(true);
                return thread;
            });
    static final int FAILURES_IN_A_ROW = 5;
    private final java.time.Duration firstWait;
    private final java.time.Duration longestWait;

    /** Streams that stay silent are asked again after 10 seconds, at most once a minute while nothing changes. */
    TbmxSharedSubscriptions(TbmxSnapshotClient client) {
        this(client, java.time.Duration.ofSeconds(10), java.time.Duration.ofSeconds(60));
    }

    TbmxSharedSubscriptions(TbmxSnapshotClient client, java.time.Duration firstWait, java.time.Duration longestWait) {
        this.client = client;
        this.firstWait = firstWait;
        this.longestWait = longestWait;
        long step = Math.max(50, Math.min(firstWait.toMillis() / 2, 5_000));
        java.lang.ref.WeakReference<TbmxSharedSubscriptions> self = new java.lang.ref.WeakReference<>(this);
        java.util.concurrent.ScheduledFuture<?>[] task = new java.util.concurrent.ScheduledFuture<?>[1];
        task[0] = WATCH.scheduleWithFixedDelay(() -> {
            TbmxSharedSubscriptions owner = self.get();
            if (owner == null) task[0].cancel(false);
            else owner.askSilentStreams();
        }, step, step, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void askSilentStreams() {
        List<Shared> current;
        synchronized (this) { current = new ArrayList<>(topics.values()); }
        for (Shared shared : current) {
            try {
                shared.askIfSilent();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "{0}: could not be asked again: {1}", shared.label, failure.toString());
            }
        }
    }

    AutoCloseable subscribe(String topic, Consumer<String> onValue, Consumer<Throwable> onError) {
        Listener listener = new Listener(Objects.requireNonNull(onValue, "onValue"),
                Objects.requireNonNull(onError, "onError"));
        Shared shared;
        synchronized (this) {
            shared = topics.get(topic);
            if (shared == null || shared.isFinished()) {
                shared = new Shared(topic);
                topics.put(topic, shared);
                shared.open();
            }
            shared.add(listener);
        }
        Shared owner = shared;
        return () -> release(owner, listener);
    }

    synchronized int activeTopics() {
        return (int) topics.values().stream().filter(shared -> !shared.isFinished()).count();
    }

    private void release(Shared shared, Listener listener) {
        boolean last;
        synchronized (this) {
            last = shared.remove(listener);
            if (last && topics.get(shared.topic) == shared) topics.remove(shared.topic);
        }
        if (last) shared.close();
    }

    private synchronized void forget(Shared shared) {
        if (topics.get(shared.topic) == shared) topics.remove(shared.topic);
    }

    private record Listener(Consumer<String> onValue, Consumer<Throwable> onError) {
    }

    private final class Shared {
        private final String topic;
        private final List<Listener> listeners = new ArrayList<>();
        private final String label;
        private TbmxLiveSubscription stream;
        private String latest;
        private boolean failed;
        private boolean released;
        private long heardAt = System.nanoTime();
        private long wait = firstWait.toNanos();
        private int asked;
        private int failures;
        private int failuresInARow;
        private int generation;

        private Shared(String topic) {
            this.topic = topic;
            this.label = TbmxLiveSubscription.label(topic);
        }

        private synchronized void open() {
            int mine = ++generation;
            heardAt = System.nanoTime();
            stream = client.subscribe(topic, value -> publish(mine, value), failure -> fail(mine, failure));
        }

        /** Replace a stream that has pushed nothing for its wait, or that ended, by a fresh subscription. */
        private void askIfSilent() {
            TbmxLiveSubscription old;
            synchronized (this) {
                if (released || failed || listeners.isEmpty() || !client.isConnected()) return;
                if (System.nanoTime() - heardAt < wait) return;
                old = stream;
                asked++;
                if (asked == 1 || asked % 20 == 0) {
                    LOG.log(System.Logger.Level.INFO, "{0}: nothing pushed for {1} s, asked again ({2} times so far)",
                            label, java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(wait), asked);
                }
                generation++;
                heardAt = System.nanoTime();
            }
            if (old != null) old.close();
            synchronized (this) {
                if (released || failed) return;
                open();
            }
        }

        private synchronized void add(Listener listener) {
            listeners.add(listener);
            // Replay under the lock so a newer update cannot be overtaken by the replay.
            if (latest != null) deliver(listener, latest);
        }

        /** Remove a listener and report whether it was the last one. */
        private synchronized boolean remove(Listener listener) {
            listeners.remove(listener);
            return listeners.isEmpty();
        }

        private synchronized void publish(int from, String value) {
            if (from != generation || released) return;
            failuresInARow = 0;
            boolean changed = !value.equals(latest);
            // An unchanged answer to a repeated question: wait longer. Anything new: back to the short wait.
            wait = changed ? firstWait.toNanos() : Math.min(wait * 2, longestWait.toNanos());
            heardAt = System.nanoTime();
            if (!changed) return;
            latest = value;
            for (Listener listener : List.copyOf(listeners)) deliver(listener, value);
        }

        private void fail(int from, Throwable failure) {
            List<Listener> affected;
            synchronized (this) {
                if (from != generation || released) return;
                // A stream that broke while the connection stands is asked again by the watch; only a lost
                // connection ends it for its listeners, who subscribe anew after the reconnect.
                boolean terminal = failure instanceof TbmxLiveSubscription.Rejected || ++failuresInARow >= FAILURES_IN_A_ROW;
                if (client.isConnected() && !terminal) {
                    if (++failures <= 3 || failures % 50 == 0) {
                        LOG.log(System.Logger.Level.WARNING, "{0}: stream failed ({1} times), will be asked again: {2}", label, failures, failure.toString());
                    }
                    heardAt = System.nanoTime() - wait;
                    return;
                }
                failed = true;
                affected = List.copyOf(listeners);
            }
            forget(this);
            for (Listener listener : affected) listener.onError().accept(failure);
        }

        private synchronized boolean isFinished() {
            return failed || released || stream == null;
        }

        private void close() {
            TbmxLiveSubscription current;
            synchronized (this) {
                released = true;
                current = stream;
            }
            if (current != null) current.close();
        }

        private void deliver(Listener listener, String value) {
            try {
                listener.onValue().accept(value);
            } catch (RuntimeException failure) {
                listener.onError().accept(failure);
            }
        }
    }
}
