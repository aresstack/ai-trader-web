package demo.ui.fx.connection;

import com.aresstack.aitrader.application.port.BrokerSessionPort;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.util.Duration;

public final class ConnectionController implements AutoCloseable {
    public enum State { DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING }

    private final BrokerSessionPort session;
    private final ReadOnlyObjectWrapper<State> state = new ReadOnlyObjectWrapper<>(State.DISCONNECTED);
    private final ReadOnlyStringWrapper message = new ReadOnlyStringWrapper("");
    private final Timeline monitor = new Timeline(new KeyFrame(Duration.seconds(1), event -> checkConnection()));
    private static final System.Logger LOG = System.getLogger(ConnectionController.class.getName());
    private final ReadOnlyObjectWrapper<java.time.Instant> connectedSince = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<java.time.Instant> disconnectedAt = new ReadOnlyObjectWrapper<>();
    private Task<Void> activeTask;
    private boolean closed;

    public ConnectionController(BrokerSessionPort session) {
        this.session = session;
        monitor.setCycleCount(Timeline.INDEFINITE);
        monitor.play();
    }

    public ReadOnlyObjectProperty<State> stateProperty() { return state.getReadOnlyProperty(); }
    public ReadOnlyStringProperty messageProperty() { return message.getReadOnlyProperty(); }
    public State state() { return state.get(); }

    /** Start of the current or last session; null before the first connection. */
    public ReadOnlyObjectProperty<java.time.Instant> connectedSinceProperty() { return connectedSince.getReadOnlyProperty(); }

    /** End of the last session; null while connected or before the first connection. */
    public ReadOnlyObjectProperty<java.time.Instant> disconnectedAtProperty() { return disconnectedAt.getReadOnlyProperty(); }

    public void connect() {
        if (closed || state() != State.DISCONNECTED) return;
        execute(State.CONNECTING, "Anmeldung abschließen und gegebenenfalls photoTAN am Handy freigeben. Im Headless-Modus erscheint kein Browserfenster.", session::connect);
    }

    public void disconnect() {
        if (closed || state() != State.CONNECTED) return;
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
        transition(session.isConnected() ? State.CONNECTED : State.DISCONNECTED, detail);
    }

    /** Record session start and end for the status timer and the diagnostic log. */
    private void transition(State next, String detail) {
        State previous = state();
        if (next == State.CONNECTED && previous != State.CONNECTED) {
            connectedSince.set(java.time.Instant.now());
            disconnectedAt.set(null);
            LOG.log(System.Logger.Level.INFO, "Connected at {0}", connectedSince.get());
        } else if (next == State.DISCONNECTED && connectedSince.get() != null && disconnectedAt.get() == null) {
            disconnectedAt.set(java.time.Instant.now());
            LOG.log(System.Logger.Level.INFO, "Disconnected at {0} after {1}; detail: {2}", disconnectedAt.get(),
                    java.time.Duration.between(connectedSince.get(), disconnectedAt.get()), detail == null ? "" : detail);
        } else if (next == State.DISCONNECTED) {
            LOG.log(System.Logger.Level.INFO, "Not connected; detail: {0}", detail == null ? "" : detail);
        }
        state.set(next);
    }

    private void checkConnection() {
        if (closed || activeTask != null) return;
        if (state() == State.CONNECTED && !session.isConnected()) {
            String detail = session.disconnectDetail();
            message.set((detail.isBlank() ? "Verbindung unterbrochen." : detail)
                    + " Zum erneuten Anmelden klicken.");
            transition(State.DISCONNECTED, detail.isBlank() ? "Verbindung unterbrochen." : detail);
        }
    }

    @Override public void close() {
        closed = true;
        monitor.stop();
        if (activeTask != null) activeTask.cancel(true);
        session.close();
    }
}
