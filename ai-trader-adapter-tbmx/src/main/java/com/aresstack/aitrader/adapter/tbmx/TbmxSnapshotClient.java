package com.aresstack.aitrader.adapter.tbmx;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class TbmxSnapshotClient implements AutoCloseable {
    private final URI endpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Object sendLock = new Object();
    private final Duration heartbeatInterval;
    private final Duration heartbeatTimeout;
    private volatile WebSocket socket;
    private volatile SocketInbox inbox;
    private volatile TbmxRequestRegistry requests;
    private TbmxHeartbeat heartbeat;
    private volatile String lastDisconnect = "";
    private long nextId;

    public TbmxSnapshotClient(URI endpoint) {
        this(endpoint, Duration.ofSeconds(10), Duration.ofSeconds(15));
    }

    TbmxSnapshotClient(URI endpoint, Duration heartbeatInterval, Duration heartbeatTimeout) {
        verifyRuntimeClasses();
        this.endpoint = endpoint;
        this.heartbeatInterval = heartbeatInterval;
        this.heartbeatTimeout = heartbeatTimeout;
    }

    private static void verifyRuntimeClasses() {
        // Resolve subscription dependencies before opening an authenticated session.
        Class<?>[] required = {TbmxLiveSubscription.class, TbmxTextDelta.class, TbmxRequestRegistry.class};
        for (Class<?> type : required) type.getDeclaredConstructors();
    }

    public synchronized void connect(Map<String, String> authorizedHeaders) {
        close();
        lastDisconnect = "";
        SocketInbox incoming = new SocketInbox();
        try {
            WebSocket.Builder builder = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10));
            authorizedHeaders.forEach(builder::header);
            socket = builder.buildAsync(endpoint, incoming).get(15, TimeUnit.SECONDS);
            inbox = incoming;
            incoming.log().opened(endpoint.getHost());
            send(socket, "connect 79");
            if (!"connected".equals(incoming.receive(deadline()))) {
                throw new IllegalStateException("TBMX-Protokollverhandlung abgelehnt.");
            }
            incoming.log().handshakeCompleted();
            TbmxRequestRegistry registry = new TbmxRequestRegistry();
            requests = registry;
            startDispatcher(incoming, registry);
            WebSocket connected = socket;
            heartbeat = new TbmxHeartbeat(connected, incoming, message -> send(connected, message),
                    heartbeatInterval, heartbeatTimeout);
            heartbeat.start();
        } catch (Exception failure) {
            close();
            Throwable cause = failure.getCause();
            if (cause instanceof WebSocketHandshakeException) {
                WebSocketHandshakeException rejected = (WebSocketHandshakeException) cause;
                throw new IllegalStateException("WebSocket-Anmeldung abgelehnt (HTTP "
                        + rejected.getResponse().statusCode() + ").", failure);
            }
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("TBMX-Verbindung fehlgeschlagen: "
                    + failure.getClass().getSimpleName(), failure);
        }
    }

    private void startDispatcher(SocketInbox incoming, TbmxRequestRegistry registry) {
        Thread dispatcher = new Thread(() -> {
            try {
                while (true) registry.accept(incoming.take());
            } catch (RuntimeException failure) {
                String reason = failure.getMessage();
                registry.close(reason == null ? "TBMX-Verbindung beendet." : reason);
            }
        }, "tbmx-response-dispatcher");
        dispatcher.setDaemon(true);
        dispatcher.start();
    }

    public boolean isConnected() {
        WebSocket active = socket;
        SocketInbox incoming = inbox;
        return active != null && incoming != null && !incoming.isClosed();
    }

    public String disconnectDetail() {
        SocketInbox incoming = inbox;
        return incoming != null && incoming.isClosed() ? incoming.disconnectDetail() : lastDisconnect;
    }

    public String snapshot(String topic) {
        TbmxReadOnlyGuard.requireReadOnly(topic);
        final long id;
        final WebSocket target;
        final TbmxRequestRegistry registry;
        final CompletableFuture<String> result;
        synchronized (this) {
            if (!isConnected() || requests == null) {
                throw new IllegalStateException("Keine aktive TBMX-Verbindung.");
            }
            id = ++nextId;
            target = socket;
            registry = requests;
            result = registry.register(id);
            try {
                send(target, TbmxFrames.subscribe(id, topic));
            } catch (RuntimeException failure) {
                registry.remove(id);
                throw failure;
            }
        }
        try {
            return result.get(15, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf abgebrochen.", interrupted);
        } catch (TimeoutException timeout) {
            throw new IllegalStateException("Zeitüberschreitung beim TBMX-Abruf.", timeout);
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new IllegalStateException("TBMX-Abruf fehlgeschlagen.", cause);
        } finally {
            registry.remove(id);
            synchronized (this) {
                if (socket == target && requests == registry && isConnected()) {
                    try {
                        send(target, "unsub " + id);
                    } catch (RuntimeException failure) {
                        close();
                    }
                }
            }
        }
    }

    public synchronized TbmxLiveSubscription subscribe(String topic,
            java.util.function.Consumer<String> onValue,
            java.util.function.Consumer<Throwable> onError) {
        java.util.Objects.requireNonNull(onValue, "onValue");
        java.util.Objects.requireNonNull(onError, "onError");
        TbmxReadOnlyGuard.requireReadOnly(topic);
        if (!isConnected() || requests == null) {
            throw new IllegalStateException("Keine aktive TBMX-Verbindung.");
        }
        long id = ++nextId;
        WebSocket target = socket;
        TbmxRequestRegistry registry = requests;
        TbmxLiveSubscription stream = new TbmxLiveSubscription(onValue, onError,
                () -> unsubscribe(id, target, registry));
        registry.register(id, stream);
        try {
            send(target, TbmxFrames.subscribe(id, topic));
            return stream;
        } catch (RuntimeException failure) {
            stream.close();
            throw failure;
        }
    }

    private synchronized void unsubscribe(long id, WebSocket target, TbmxRequestRegistry registry) {
        registry.remove(id);
        if (socket == target && requests == registry && isConnected()) {
            try {
                send(target, "unsub " + id);
            } catch (RuntimeException failure) {
                close();
            }
        }
    }

    private void send(WebSocket target, String message) {
        try {
            synchronized (sendLock) {
                target.sendText(message, true).get(8, TimeUnit.SECONDS);
            }
            SocketInbox incoming = inbox;
            if (incoming != null) incoming.log().sent(message);
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("TBMX-Nachricht konnte nicht gesendet werden.", failure);
        }
    }

    private long deadline() {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
    }

    @Override public synchronized void close() {
        if (heartbeat != null) {
            heartbeat.close();
            heartbeat = null;
        }
        SocketInbox incoming = inbox;
        if (incoming != null && incoming.isClosed()) lastDisconnect = incoming.disconnectDetail();
        TbmxRequestRegistry registry = requests;
        requests = null;
        if (registry != null) registry.close("TBMX-Verbindung geschlossen.");
        if (incoming != null && !incoming.isClosed()) incoming.fail("TBMX-Verbindung geschlossen.");
        WebSocket active = socket;
        socket = null;
        inbox = null;
        if (active != null) {
            try { active.sendClose(WebSocket.NORMAL_CLOSURE, "").get(2, TimeUnit.SECONDS); }
            catch (Exception ignored) { active.abort(); }
            finally { active.abort(); }
        }
    }
}
