package demo.ui.fx.connection;

import com.aresstack.aitrader.application.SessionRecovery;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.DisconnectReason;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.util.Duration;

/**
 * Connection state for the desktop. A transport failure moves to {@link State#RECONNECTING}: the
 * views keep their data marked as stale and the session is resumed with the existing login after
 * the delays of {@link SessionRecovery}. On success the state returns to CONNECTED exactly once, and
 * the views subscribe again. An expired login, a session ended by the server, or exhausted attempts
 * end in DISCONNECTED; a new login then needs the user's click. Orders are never repeated.
 */
public final class ConnectionController implements AutoCloseable {
    public enum State { DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING, DISCONNECTING }

    private final BrokerSessionPort session;
    private final SessionRecovery recovery;
    private final ReadOnlyObjectWrapper<State> state = new ReadOnlyObjectWrapper<>(State.DISCONNECTED);
    private final ReadOnlyStringWrapper message = new ReadOnlyStringWrapper("");
    private final Timeline monitor = new Timeline(new KeyFrame(Duration.seconds(1), event -> checkConnection()));
    private static final System.Logger LOG = System.getLogger(ConnectionController.class.getName());
    private final ReadOnlyObjectWrapper<java.time.Instant> connectedSince = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<java.time.Instant> disconnectedAt = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<DisconnectReason> lastReason = new ReadOnlyObjectWrapper<>(DisconnectReason.NONE);
    private final ReadOnlyIntegerWrapper interruptions = new ReadOnlyIntegerWrapper();
    private java.time.Instant lostAt;
    private Task<?> activeTask;
    private PauseTransition pendingAttempt;
    private boolean closed;

    public ConnectionController(BrokerSessionPort session) {
        this(session, SessionRecovery.standard());
    }

    public ConnectionController(BrokerSessionPort session, SessionRecovery recovery) {
        this.session = session;
        this.recovery = recovery;
        monitor.setCycleCount(Timeline.INDEFINITE);
        monitor.play();
    }

    public ReadOnlyObjectProperty<State> stateProperty() { return state.getReadOnlyProperty(); }
    public ReadOnlyStringProperty messageProperty() { return message.getReadOnlyProperty(); }
    public State state() { return state.get(); }

    /** True while the session is being resumed: shown data is from before the loss and may be outdated. */
    public boolean isRecovering() { return state() == State.RECONNECTING; }

    /**
     * True when the transport is gone or being resumed. Stream errors that arrive then are
     * consequences of the loss, possibly before the monitor has noticed it: views keep their data
     * instead of showing the error, and the next state change decides what happens.
     */
    public boolean isLinkDown() { return isRecovering() || (state() == State.CONNECTED && !session.isConnected()); }

    /** Start of the current login session, kept across resumed transports; null before the first connection. */
    public ReadOnlyObjectProperty<java.time.Instant> connectedSinceProperty() { return connectedSince.getReadOnlyProperty(); }

    /** End of the last session; null while connected or resuming, or before the first connection. */
    public ReadOnlyObjectProperty<java.time.Instant> disconnectedAtProperty() { return disconnectedAt.getReadOnlyProperty(); }

    /** Cause of the last loss; NONE before the first one. */
    public ReadOnlyObjectProperty<DisconnectReason> lastReasonProperty() { return lastReason.getReadOnlyProperty(); }

    /** Transport losses that were resumed within the current login session. */
    public ReadOnlyIntegerProperty interruptionsProperty() { return interruptions.getReadOnlyProperty(); }

    public void connect() {
        if (closed || state() != State.DISCONNECTED) return;
        execute(State.CONNECTING, "Anmeldung abschließen und gegebenenfalls photoTAN am Handy freigeben. Im Headless-Modus erscheint kein Browserfenster.", session::connect);
    }

    /** Deliberate disconnect; also cancels a running recovery. */
    public void disconnect() {
        if (closed) return;
        if (state() == State.RECONNECTING) {
            cancelAttempt();
            LOG.log(System.Logger.Level.INFO, "Recovery cancelled by the user");
        } else if (state() != State.CONNECTED) {
            return;
        }
        execute(State.DISCONNECTING, "Verbindung wird geschlossen.", session::close);
    }

    private void execute(State pending, String description, Runnable operation) {
        LOG.log(System.Logger.Level.INFO, "Connection {0} requested", pending);
        message.set(description);
        state.set(pending);
        Task<Void> task = new Task<>() {
            @Override protected Void call() {
                operation.run();
                return null;
            }
        };
        activeTask = task;
        task.setOnSucceeded(event -> finish(task, ""));
        task.setOnFailed(event -> finish(task, task.getException().getMessage()));
        Thread.ofVirtual().name("broker-session").start(task);
    }

    private void finish(Task<Void> task, String detail) {
        if (closed || activeTask != task) return;
        activeTask = null;
        message.set(detail == null ? "Verbindung fehlgeschlagen." : detail);
        if (session.isConnected()) {
            recovery.connected();
            interruptions.set(0);
        }
        transition(session.isConnected() ? State.CONNECTED : State.DISCONNECTED, detail);
    }

    /** Record session start and end for the status timer and the diagnostic log. */
    private void transition(State next, String detail) {
        State previous = state();
        if (next == State.CONNECTED && previous == State.RECONNECTING) {
            LOG.log(System.Logger.Level.INFO, "Session resumed after {0}; interruptions in this login: {1}",
                    lostAt == null ? "?" : java.time.Duration.between(lostAt, java.time.Instant.now()), interruptions.get());
        } else if (next == State.CONNECTED && previous != State.CONNECTED) {
            connectedSince.set(java.time.Instant.now());
            disconnectedAt.set(null);
            LOG.log(System.Logger.Level.INFO, "Connected at {0}", connectedSince.get());
        } else if (next == State.DISCONNECTED && connectedSince.get() != null && disconnectedAt.get() == null) {
            disconnectedAt.set(lostAt != null && previous == State.RECONNECTING ? lostAt : java.time.Instant.now());
            LOG.log(System.Logger.Level.INFO, "Disconnected at {0} after {1}; reason: {2}; detail: {3}", disconnectedAt.get(),
                    java.time.Duration.between(connectedSince.get(), disconnectedAt.get()), lastReason.get(),
                    detail == null ? "" : detail);
        } else if (next == State.DISCONNECTED) {
            LOG.log(System.Logger.Level.INFO, "Not connected; detail: {0}", detail == null ? "" : detail);
        }
        if (next == State.CONNECTED) lostAt = null;
        state.set(next);
    }

    private void checkConnection() {
        if (closed || activeTask != null) return;
        if (state() == State.CONNECTED && !session.isConnected()) {
            DisconnectReason reason = session.disconnectReason();
            lastReason.set(reason);
            lostAt = java.time.Instant.now();
            String detail = session.disconnectDetail();
            LOG.log(System.Logger.Level.INFO, "Connection lost after {0}; reason: {1}; detail: {2}",
                    connectedSince.get() == null ? "?" : java.time.Duration.between(connectedSince.get(), lostAt), reason, detail);
            follow(recovery.connectionLost(reason), detail);
        }
    }

    private void follow(SessionRecovery.Decision decision, String detail) {
        switch (decision) {
            case SessionRecovery.Retry retry -> scheduleAttempt(retry);
            case SessionRecovery.LoginRequired login -> giveUp(login.message(), detail);
            case SessionRecovery.Stopped stopped -> giveUp("Verbindung getrennt.", detail);
        }
    }

    private void scheduleAttempt(SessionRecovery.Retry retry) {
        message.set("Verbindung unterbrochen (" + retry.reason().text() + "). Neuer Versuch in "
                + retry.delay().toSeconds() + " s (" + retry.attempt() + "/" + retry.maxAttempts()
                + "). Angezeigte Daten sind veraltet.");
        if (state() != State.RECONNECTING) state.set(State.RECONNECTING);
        LOG.log(System.Logger.Level.INFO, "Resume attempt {0}/{1} in {2}", retry.attempt(), retry.maxAttempts(), retry.delay());
        PauseTransition wait = new PauseTransition(Duration.millis(retry.delay().toMillis()));
        pendingAttempt = wait;
        wait.setOnFinished(event -> {
            if (pendingAttempt == wait) {
                pendingAttempt = null;
                attempt(retry);
            }
        });
        wait.play();
    }

    private void attempt(SessionRecovery.Retry retry) {
        if (closed || state() != State.RECONNECTING) return;
        message.set("Verbindung wird wiederhergestellt (Versuch " + retry.attempt() + "/" + retry.maxAttempts()
                + "). Angezeigte Daten sind veraltet.");
        Task<Boolean> task = new Task<>() {
            @Override protected Boolean call() { return session.resume(); }
        };
        activeTask = task;
        task.setOnSucceeded(event -> resumed(task, Boolean.TRUE.equals(task.getValue())));
        task.setOnFailed(event -> resumed(task, false));
        Thread.ofVirtual().name("broker-session-resume").start(task);
    }

    private void resumed(Task<Boolean> task, boolean success) {
        if (closed || activeTask != task) return;
        activeTask = null;
        if (state() != State.RECONNECTING) return;
        if (success && session.isConnected()) {
            recovery.connected();
            interruptions.set(interruptions.get() + 1);
            message.set("Verbindung wiederhergestellt.");
            transition(State.CONNECTED, "");
            return;
        }
        DisconnectReason reason = session.disconnectReason();
        lastReason.set(reason);
        follow(recovery.attemptFailed(reason), session.disconnectDetail());
    }

    /**
     * No automatic recovery: release the session and its background jobs (keep-alive, heartbeat),
     * keep the reason for the user, then show DISCONNECTED. A new login waits for the user's click.
     */
    private void giveUp(String text, String detail) {
        cancelAttempt();
        String shown = text + (detail == null || detail.isBlank() ? "" : " " + detail) + " Zum erneuten Anmelden klicken.";
        Task<Void> release = new Task<>() {
            @Override protected Void call() {
                session.close();
                return null;
            }
        };
        activeTask = release;
        release.setOnSucceeded(event -> released(release, shown, detail == null || detail.isBlank() ? text : detail));
        release.setOnFailed(event -> released(release, shown, detail == null || detail.isBlank() ? text : detail));
        Thread.ofVirtual().name("broker-session-release").start(release);
    }

    private void released(Task<Void> task, String shown, String detail) {
        if (closed || activeTask != task) return;
        activeTask = null;
        message.set(shown);
        transition(State.DISCONNECTED, detail);
    }

    private void cancelAttempt() {
        if (pendingAttempt != null) {
            pendingAttempt.stop();
            pendingAttempt = null;
        }
        if (activeTask != null) {
            activeTask.cancel(true);
            activeTask = null;
        }
    }

    @Override public void close() {
        closed = true;
        monitor.stop();
        cancelAttempt();
        session.close();
    }
}
