package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.DisconnectReason;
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
    private volatile DisconnectReason lastReason = DisconnectReason.NONE;
    /** Headers of the last successful login, kept only in memory so a transport failure can be resumed. */
    private volatile Map<String, String> authorizedHeaders;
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
        lastReason = DisconnectReason.NONE;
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
            this.authorizedHeaders = Map.copyOf(authorizedHeaders);
        } catch (Exception failure) {
            close();
            Throwable cause = failure.getCause();
            if (cause instanceof WebSocketHandshakeException) {
                WebSocketHandshakeException rejected = (WebSocketHandshakeException) cause;
                int status = rejected.getResponse().statusCode();
                lastReason = status == 401 || status == 403 ? DisconnectReason.AUTHENTICATION_EXPIRED
                        : status >= 500 ? DisconnectReason.TRANSPORT_ERROR : DisconnectReason.SERVER_CLOSED;
                lastDisconnect = lastReason.text() + ": WebSocket-Anmeldung abgelehnt (HTTP " + status + ").";
                throw new IllegalStateException("WebSocket-Anmeldung abgelehnt (HTTP " + status + ").", failure);
            }
            // A close frame during negotiation was already classified by the inbox (e.g. 1008, "Session
            // closed by User"); keep that. Only an otherwise unexplained failure is a transport error.
            if (lastReason == DisconnectReason.NONE || lastReason == DisconnectReason.USER_REQUESTED) {
                lastReason = DisconnectReason.TRANSPORT_ERROR;
                lastDisconnect = lastReason.text() + ": " + failure.getClass().getSimpleName() + ".";
            }
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("TBMX-Verbindung fehlgeschlagen: "
                    + failure.getClass().getSimpleName(), failure);
        }
    }

    /**
     * Open a new stream with the headers of the last login after a transport failure. Requests
     * and subscriptions of the old stream are not replayed: they already failed, and their owners
     * subscribe again. A rejected handshake reports {@link DisconnectReason#AUTHENTICATION_EXPIRED}.
     */
    public synchronized void reconnect() {
        Map<String, String> headers = authorizedHeaders;
        if (headers == null) throw new IllegalStateException("Keine frühere Anmeldung vorhanden.");
        connect(headers);
    }

    /** Forget the login headers, e.g. after the login expired; a new login is needed. */
    public synchronized void forgetLogin() {
        authorizedHeaders = null;
    }

    public boolean hasLogin() {
        return authorizedHeaders != null;
    }

    /** Classified cause of the last disconnect; NONE while connected. */
    public DisconnectReason disconnectReason() {
        SocketInbox incoming = inbox;
        if (incoming != null && incoming.isClosed()) return incoming.disconnectReason();
        return isConnected() ? DisconnectReason.NONE : lastReason;
    }

    private void startDispatcher(SocketInbox incoming, TbmxRequestRegistry registry) {
        Thread dispatcher = new Thread(() -> {
            try {
                while (true) registry.accept(incoming.take());
            } catch (RuntimeException failure) {
                String reason = failure.getMessage();
                registry.close(reason == null ? "TBMX-Verbindung beendet." : reason);
            } catch (Error failure) {
                // Without the dispatcher no stream gets another frame: say so and end them, never stall silently.
                System.getLogger(TbmxConnectionLog.LOGGER).log(System.Logger.Level.ERROR,
                        "TBMX dispatcher stopped: " + failure, failure);
                registry.close("TBMX-Verarbeitung abgebrochen: " + failure.getClass().getSimpleName());
                throw failure;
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
                        abortTransport();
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
        TbmxLiveSubscription stream = new TbmxLiveSubscription(TbmxLiveSubscription.label(topic), onValue, onError,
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
                abortTransport();
            }
        }
    }

    /** A frame could not be sent: the transport is broken, not closed on purpose. */
    private synchronized void abortTransport() {
        SocketInbox incoming = inbox;
        if (incoming != null) incoming.fail(DisconnectReason.TRANSPORT_ERROR, "TBMX-Nachricht konnte nicht gesendet werden.");
        close();
    }

    /** The only way out to the bank. The lock is asked here once more, so that no future kind of request can go around it. */
    private void send(WebSocket target, String message) {
        TbmxReadOnlyGuard.requireReadOnlyMessage(message);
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
        if (incoming != null && incoming.isClosed()) {
            lastDisconnect = incoming.disconnectDetail();
            lastReason = incoming.disconnectReason();
        } else if (incoming != null) {
            lastReason = DisconnectReason.USER_REQUESTED;
            lastDisconnect = lastReason.text() + ".";
        }
        TbmxRequestRegistry registry = requests;
        requests = null;
        if (registry != null) registry.close("TBMX-Verbindung geschlossen.");
        if (incoming != null && !incoming.isClosed()) incoming.fail(DisconnectReason.USER_REQUESTED, "TBMX-Verbindung geschlossen.");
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
