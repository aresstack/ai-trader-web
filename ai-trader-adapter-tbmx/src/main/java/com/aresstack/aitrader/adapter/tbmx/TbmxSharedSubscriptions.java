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
 */
final class TbmxSharedSubscriptions {
    private final TbmxSnapshotClient client;
    private final Map<String, Shared> topics = new HashMap<>();

    TbmxSharedSubscriptions(TbmxSnapshotClient client) {
        this.client = client;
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
        private TbmxLiveSubscription stream;
        private String latest;
        private boolean failed;

        private Shared(String topic) {
            this.topic = topic;
        }

        private void open() {
            stream = client.subscribe(topic, this::publish, this::fail);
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

        private synchronized void publish(String value) {
            latest = value;
            for (Listener listener : List.copyOf(listeners)) deliver(listener, value);
        }

        private void fail(Throwable failure) {
            List<Listener> affected;
            synchronized (this) {
                failed = true;
                affected = List.copyOf(listeners);
            }
            forget(this);
            for (Listener listener : affected) listener.onError().accept(failure);
        }

        private synchronized boolean isFinished() {
            return failed || stream == null || stream.isClosed();
        }

        private void close() {
            TbmxLiveSubscription current = stream;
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
