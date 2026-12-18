package com.aresstack.aitrader.adapter.tbmx;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Diagnostic trail of one TBMX WebSocket session: open, close code and reason, transport
 * errors, heartbeats and the type and time of the last message in each direction. Written to
 * find out why sessions end; it never records credentials, headers or message payloads, only
 * the first token of a message (its type).
 */
final class TbmxConnectionLog {
    static final String LOGGER = "com.aresstack.aitrader.adapter.tbmx.connection";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    private final System.Logger logger;
    private final Instant openedAt = Instant.now();
    private volatile String lastSentType = "-";
    private volatile Instant lastSentAt;
    private volatile String lastReceivedType = "-";
    private volatile Instant lastReceivedAt;
    private volatile long sent;
    private volatile long received;
    private volatile boolean closed;

    TbmxConnectionLog() {
        this(System.getLogger(LOGGER));
    }

    TbmxConnectionLog(System.Logger logger) {
        this.logger = logger;
    }

    void opened(String endpoint) {
        logger.log(System.Logger.Level.INFO, "TBMX connection opened to {0}", endpoint);
    }

    void handshakeCompleted() {
        logger.log(System.Logger.Level.INFO, "TBMX handshake completed after {0} ms",
                Duration.between(openedAt, Instant.now()).toMillis());
    }

    void sent(String message) {
        sent++;
        lastSentType = type(message);
        lastSentAt = Instant.now();
        logger.log(System.Logger.Level.DEBUG, "TBMX sent {0}", lastSentType);
    }

    void received(String message) {
        received++;
        lastReceivedType = type(message);
        lastReceivedAt = Instant.now();
        logger.log(System.Logger.Level.TRACE, "TBMX received {0}", lastReceivedType);
    }

    void heartbeat(boolean answered, long roundTripMillis) {
        if (answered) logger.log(System.Logger.Level.INFO, "TBMX heartbeat answered in {0} ms", roundTripMillis);
        else logger.log(System.Logger.Level.WARNING, "TBMX heartbeat unanswered after {0} ms", roundTripMillis);
    }

    void closed(int code, String reason) {
        end("TBMX WebSocket closed by peer, code " + code + (reason == null || reason.isBlank() ? "" : ", reason \"" + reason + "\""));
    }

    void error(Throwable error) {
        end("TBMX transport error " + error.getClass().getSimpleName()
                + (error.getMessage() == null ? "" : ": " + error.getMessage()));
    }

    /** Closed by us or by a failed probe; {@code detail} is the user-facing reason. */
    void ended(String detail) {
        end("TBMX session ended: " + detail);
    }

    private void end(String headline) {
        if (closed) return;
        closed = true;
        logger.log(System.Logger.Level.INFO, "{0}; connected for {1}; {2} messages sent, last {3} at {4}; {5} received, last {6} at {7}",
                headline, duration(Duration.between(openedAt, Instant.now())), sent, lastSentType, time(lastSentAt),
                received, lastReceivedType, time(lastReceivedAt));
    }

    Instant openedAt() {
        return openedAt;
    }

    /** First token of a message, e.g. {@code connect}, {@code sub}, {@code echo}; payloads stay private. */
    static String type(String message) {
        if (message == null || message.isBlank()) return "(empty)";
        String trimmed = message.strip();
        int space = trimmed.indexOf(' ');
        String token = space < 0 ? trimmed : trimmed.substring(0, space);
        if (token.startsWith("{") || token.startsWith("[")) return "json";
        return token.length() > 24 ? token.substring(0, 24) + "…" : token;
    }

    static String duration(Duration value) {
        long seconds = Math.max(0, value.getSeconds());
        return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60);
    }

    private static String time(Instant instant) {
        return instant == null ? "-" : TIME.format(instant);
    }
}
