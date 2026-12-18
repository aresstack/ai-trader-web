package com.aresstack.aitrader.adapter.tbmx;

import java.io.ByteArrayOutputStream;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.TimeUnit;

final class SocketInbox implements WebSocket.Listener {
    private static final String CLOSED = "\u0000";
    private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
    private final StringBuilder text = new StringBuilder();
    private final ByteArrayOutputStream binary = new ByteArrayOutputStream();
    private final long openedAt = System.nanoTime();
    private final TbmxConnectionLog log = new TbmxConnectionLog();
    private volatile boolean closed;
    private volatile String disconnectDetail = "";
    private String expectedEcho;
    private CompletableFuture<Boolean> echoReply;

    @Override public void onOpen(WebSocket socket) {
        socket.request(1);
    }

    @Override public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
        text.append(data);
        if (last) {
            dispatch(text.toString());
            text.setLength(0);
        }
        socket.request(1);
        return null;
    }

    @Override public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer data, boolean last) {
        byte[] chunk = new byte[data.remaining()];
        data.get(chunk);
        binary.writeBytes(chunk);
        if (last) {
            dispatch(binary.toString(StandardCharsets.UTF_8));
            binary.reset();
        }
        socket.request(1);
        return null;
    }

    TbmxConnectionLog log() {
        return log;
    }

    private synchronized void dispatch(String message) {
        if (closed) return;
        log.received(message);
        if (message.startsWith("echo ")) {
            if (message.equals(expectedEcho) && echoReply != null) echoReply.complete(true);
            return;
        }
        messages.add(message);
    }

    synchronized void prepareEcho(String message) {
        expectedEcho = message;
        echoReply = CompletableFuture.completedFuture(false);
        if (!closed) echoReply = new CompletableFuture<>();
    }

    boolean awaitEcho(Duration timeout) {
        CompletableFuture<Boolean> reply;
        synchronized (this) { reply = echoReply; }
        try {
            return reply != null && reply.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException failure) {
            return false;
        }
    }

    @Override public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
        log.closed(code, reason);
        fail("WebSocket geschlossen (Code " + code + ").");
        return null;
    }

    @Override public void onError(WebSocket socket, Throwable error) {
        log.error(error);
        fail("WebSocket-Transportfehler: " + error.getClass().getSimpleName() + ".");
    }

    boolean isClosed() { return closed; }
    String disconnectDetail() { return disconnectDetail; }

    String receive(long deadline) {
        try {
            long remaining = deadline - System.nanoTime();
            String message = remaining <= 0 ? null : messages.poll(remaining, TimeUnit.NANOSECONDS);
            if (message == null) throw new IllegalStateException("Zeitüberschreitung beim TBMX-Abruf.");
            if (CLOSED.equals(message)) throw new IllegalStateException(disconnectDetail);
            return message;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf abgebrochen.");
        }
    }

    String take() {
        try {
            String message = messages.take();
            if (CLOSED.equals(message)) throw new IllegalStateException(disconnectDetail);
            return message;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Empfang beendet.", interrupted);
        }
    }

    synchronized void fail(String detail) {
        if (closed) return;
        long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - openedAt);
        disconnectDetail = detail + " Verbindungsdauer: " + seconds + " s.";
        closed = true;
        if (echoReply != null) echoReply.complete(false);
        messages.clear();
        messages.offer(CLOSED);
        log.ended(disconnectDetail);
    }
}
