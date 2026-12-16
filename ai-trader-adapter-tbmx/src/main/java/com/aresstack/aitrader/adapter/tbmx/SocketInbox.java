package com.aresstack.aitrader.adapter.tbmx;

import java.io.ByteArrayOutputStream;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

final class SocketInbox implements WebSocket.Listener {
    private static final String CLOSED = "\u0000";
    private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
    private final StringBuilder text = new StringBuilder();
    private final ByteArrayOutputStream binary = new ByteArrayOutputStream();
    private volatile boolean closed;

    @Override public void onOpen(WebSocket socket) {
        socket.request(1);
    }

    @Override public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
        text.append(data);
        if (last) {
            messages.add(text.toString());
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
            messages.add(binary.toString(StandardCharsets.UTF_8));
            binary.reset();
        }
        socket.request(1);
        return null;
    }

    @Override public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
        markClosed();
        return null;
    }

    @Override public void onError(WebSocket socket, Throwable error) {
        markClosed();
    }

    boolean isClosed() { return closed; }

    String receive(long deadline) {
        try {
            long remaining = deadline - System.nanoTime();
            String message = remaining <= 0 ? null : messages.poll(remaining, TimeUnit.NANOSECONDS);
            if (message == null) throw new IllegalStateException("Zeitüberschreitung beim TBMX-Abruf.");
            if (CLOSED.equals(message)) throw new IllegalStateException("WebSocket wurde geschlossen.");
            return message;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf abgebrochen.");
        }
    }

    private void markClosed() {
        closed = true;
        messages.offer(CLOSED);
    }
}
