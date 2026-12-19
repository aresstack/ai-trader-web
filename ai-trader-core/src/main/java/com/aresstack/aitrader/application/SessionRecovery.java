package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.DisconnectReason;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Decides what follows a lost broker session. A transport failure is resumed with the existing
 * login after growing delays, a bounded number of times. An expired login, a session ended by the
 * server and a deliberate disconnect are never reconnected automatically: the user logs in again.
 * The class holds no threads and no UI; the caller schedules the attempts.
 */
public final class SessionRecovery {
    /** Next step after a loss or a failed attempt. */
    public sealed interface Decision permits Retry, LoginRequired, Stopped { }

    /** Try {@link com.aresstack.aitrader.application.port.BrokerSessionPort#resume()} after the delay. */
    public record Retry(int attempt, int maxAttempts, Duration delay, DisconnectReason reason) implements Decision { }

    /** Automatic recovery is not allowed or exhausted; a regular login with user approval is needed. */
    public record LoginRequired(DisconnectReason reason, String message) implements Decision { }

    /** The user disconnected; nothing to recover. */
    public record Stopped() implements Decision { }

    private final List<Duration> delays;
    private int attempts;

    public SessionRecovery(List<Duration> delays) {
        this.delays = List.copyOf(Objects.requireNonNull(delays, "delays"));
    }

    /** 2, 5, 15, 30 and 60 seconds: covers a network change or a short outage, then stops. */
    public static SessionRecovery standard() {
        return new SessionRecovery(List.of(Duration.ofSeconds(2), Duration.ofSeconds(5), Duration.ofSeconds(15),
                Duration.ofSeconds(30), Duration.ofSeconds(60)));
    }

    /** The connection was up and is gone now. */
    public synchronized Decision connectionLost(DisconnectReason reason) {
        attempts = 0;
        return next(reason);
    }

    /** An automatic attempt did not bring the session back; the reason may have changed meanwhile. */
    public synchronized Decision attemptFailed(DisconnectReason reason) {
        return next(reason);
    }

    /** The session is up again, by resume or by a new login. */
    public synchronized void connected() {
        attempts = 0;
    }

    public synchronized int attempts() {
        return attempts;
    }

    private Decision next(DisconnectReason reason) {
        DisconnectReason cause = reason == null || reason == DisconnectReason.NONE ? DisconnectReason.TRANSPORT_ERROR : reason;
        if (cause == DisconnectReason.USER_REQUESTED) return new Stopped();
        if (!cause.resumable()) return new LoginRequired(cause, loginMessage(cause));
        if (attempts >= delays.size()) {
            return new LoginRequired(cause, "Verbindung nach " + attempts + " Versuchen nicht wiederhergestellt. Bitte neu anmelden.");
        }
        Duration delay = delays.get(attempts++);
        return new Retry(attempts, delays.size(), delay, cause);
    }

    private static String loginMessage(DisconnectReason reason) {
        return switch (reason) {
            case AUTHENTICATION_EXPIRED -> "Anmeldung abgelaufen. Bitte neu anmelden.";
            case SERVER_CLOSED -> "Sitzung vom Server beendet. Bitte neu anmelden.";
            default -> reason.text() + ". Bitte neu anmelden.";
        };
    }
}
