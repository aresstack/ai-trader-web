package com.aresstack.aitrader.adapter.tbmx;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class TbmxSnapshotClient implements AutoCloseable {
    private final URI endpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile WebSocket socket;
    private volatile SocketInbox inbox;
    private final Object sendLock = new Object();
    private final Duration heartbeatInterval;
    private final Duration heartbeatTimeout;
    private TbmxHeartbeat heartbeat;
    private volatile String lastDisconnect = "";
    private long nextId;

    public TbmxSnapshotClient(URI endpoint) {
        this(endpoint, Duration.ofSeconds(10), Duration.ofSeconds(15));
    }

    TbmxSnapshotClient(URI endpoint, Duration heartbeatInterval, Duration heartbeatTimeout) {
        this.endpoint = endpoint;
        this.heartbeatInterval = heartbeatInterval;
        this.heartbeatTimeout = heartbeatTimeout;
    }

    public synchronized void connect(Map<String, String> authorizedHeaders) {
        close();
        lastDisconnect = "";
        SocketInbox incoming = new SocketInbox();
        try {
            var builder = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10));
            authorizedHeaders.forEach(builder::header);
            socket = builder.buildAsync(endpoint, incoming).get(15, TimeUnit.SECONDS);
            inbox = incoming;
            send("connect 79");
            if (!"connected".equals(incoming.receive(deadline()))) {
                throw new IllegalStateException("TBMX-Protokollverhandlung abgelehnt.");
            }
            WebSocket connected = socket;
            heartbeat = new TbmxHeartbeat(connected, incoming, message -> send(connected, message),
                    heartbeatInterval, heartbeatTimeout);
            heartbeat.start();
        } catch (Exception failure) {
            close();
            Throwable cause = failure.getCause();
            if (cause instanceof WebSocketHandshakeException rejected) {
                throw new IllegalStateException("WebSocket-Anmeldung abgelehnt (HTTP "
                        + rejected.getResponse().statusCode() + ").");
            }
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("TBMX-Verbindung fehlgeschlagen: " + failure.getClass().getSimpleName());
        }
    }

    public boolean isConnected() {
        WebSocket active = socket;
        SocketInbox incoming = inbox;
        return active != null && incoming != null && !incoming.isClosed()
                && !active.isInputClosed() && !active.isOutputClosed();
    }

    public String disconnectDetail() {
        SocketInbox incoming = inbox;
        return incoming != null && incoming.isClosed() ? incoming.disconnectDetail() : lastDisconnect;
    }

    public synchronized String snapshot(String topic) {
        if (!isConnected()) throw new IllegalStateException("Keine aktive TBMX-Verbindung.");
        long id = ++nextId;
        send(TbmxFrames.subscribe(id, topic));
        try {
            long deadline = deadline();
            while (true) {
                var frame = TbmxFrames.parse(inbox.receive(deadline));
                if (frame.isEmpty() || frame.get().id() != id) continue;
                switch (frame.get().type()) {
                    case "A" -> { return frame.get().payload(); }
                    case "C" -> throw new IllegalStateException("Abonnement ohne Daten beendet.");
                    case "E" -> throw new IllegalStateException("Nachrichtenabonnement vom Server abgelehnt.");
                    case "D" -> throw new IllegalStateException("Snapshot fehlt vor Delta.");
                    default -> { }
                }
            }
        } finally {
            if (isConnected()) {
                try { send("unsub " + id); }
                catch (RuntimeException ignored) { close(); }
            }
        }
    }

    private void send(String message) {
        send(socket, message);
    }

    private void send(WebSocket target, String message) {
        try {
            synchronized (sendLock) {
                target.sendText(message, true).get(8, TimeUnit.SECONDS);
            }
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("TBMX-Nachricht konnte nicht gesendet werden.");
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
