package com.aresstack.aitrader.adapter.tbmx;

import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class TbmxHeartbeat implements AutoCloseable {
    private final WebSocket socket;
    private final SocketInbox inbox;
    private final Consumer<String> send;
    private final Duration interval;
    private final Duration timeout;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("tbmx-heartbeat").factory());

    TbmxHeartbeat(WebSocket socket, SocketInbox inbox, Consumer<String> send,
                  Duration interval, Duration timeout) {
        this.socket = socket;
        this.inbox = inbox;
        this.send = send;
        this.interval = interval;
        this.timeout = timeout;
    }

    void start() {
        scheduler.scheduleWithFixedDelay(this::probe, interval.toMillis(), interval.toMillis(),
                TimeUnit.MILLISECONDS);
    }

    private void probe() {
        if (inbox.isClosed() || socket.isInputClosed() || socket.isOutputClosed()) {
            close();
            return;
        }
        try {
            String message = "echo " + TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
            inbox.prepareEcho(message);
            long started = System.nanoTime();
            send.accept(message);
            boolean answered = inbox.awaitEcho(timeout);
            long roundTrip = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            if (!inbox.isClosed()) inbox.log().heartbeat(answered, roundTrip);
            if (!answered) {
                if (!Thread.currentThread().isInterrupted() && !inbox.isClosed()) {
                    fail("Keine Antwort auf TBMX-Latenzprobe.");
                }
            }
        } catch (RuntimeException failure) {
            if (!Thread.currentThread().isInterrupted() && !inbox.isClosed()) {
                fail("TBMX-Latenzprobe konnte nicht gesendet werden.");
            }
        }
    }

    private void fail(String detail) {
        inbox.fail(com.aresstack.aitrader.application.port.DisconnectReason.TRANSPORT_ERROR, detail);
        socket.abort();
        close();
    }

    @Override public void close() {
        scheduler.shutdownNow();
    }
}
