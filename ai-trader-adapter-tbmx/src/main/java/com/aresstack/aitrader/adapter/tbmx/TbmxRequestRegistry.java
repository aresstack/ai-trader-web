package com.aresstack.aitrader.adapter.tbmx;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

final class TbmxRequestRegistry {
    /** The server refused a request. What it says about it may name an account and is therefore not part of the message. */
    static final class Refused extends IllegalStateException {
        private final String answer;

        Refused(String answer) {
            super("TBMX-Abonnement vom Server abgelehnt.");
            this.answer = answer;
        }

        String answer() {
            return answer;
        }
    }

    private final ConcurrentMap<Long, CompletableFuture<String>> requests = new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, TbmxLiveSubscription> streams = new ConcurrentHashMap<>();
    private boolean closed;
    private String closeReason;

    synchronized CompletableFuture<String> register(long id) {
        if (closed) throw new IllegalStateException(closeReason);
        CompletableFuture<String> request = new CompletableFuture<>();
        if (streams.containsKey(id) || requests.putIfAbsent(id, request) != null) {
            throw new IllegalStateException("Duplicate TBMX request ID.");
        }
        return request;
    }

    synchronized void register(long id, TbmxLiveSubscription subscription) {
        if (closed) throw new IllegalStateException(closeReason);
        if (requests.containsKey(id) || streams.putIfAbsent(id, subscription) != null) {
            throw new IllegalStateException("Duplicate TBMX subscription ID.");
        }
    }

    void accept(String message) {
        TbmxFrames.parse(message).ifPresent(frame -> {
            CompletableFuture<String> request = requests.get(frame.id());
            if (request == null) {
                TbmxLiveSubscription stream = streams.get(frame.id());
                if (stream != null) stream.accept(frame);
                return;
            }
            switch (frame.type()) {
                case "A":
                    request.complete(frame.payload());
                    break;
                case "C":
                    request.completeExceptionally(new IllegalStateException("Abonnement ohne Daten beendet."));
                    break;
                case "E":
                    request.completeExceptionally(new Refused(frame.payload()));
                    break;
                case "D":
                    request.completeExceptionally(new IllegalStateException("Snapshot fehlt vor Delta."));
                    break;
                default:
                    break;
            }
        });
    }

    void remove(long id) {
        requests.remove(id);
        streams.remove(id);
    }

    void close(String reason) {
        java.util.List<CompletableFuture<String>> pending;
        java.util.List<TbmxLiveSubscription> active;
        synchronized (this) {
            if (closed) return;
            closed = true;
            closeReason = reason;
            pending = new java.util.ArrayList<>(requests.values());
            active = new java.util.ArrayList<>(streams.values());
            requests.clear();
            streams.clear();
        }
        pending.forEach(request -> request.completeExceptionally(new IllegalStateException(reason)));
        active.forEach(stream -> stream.finish(new IllegalStateException(reason)));
    }
}
