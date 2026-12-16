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

    public void connect() {
        if (closed || state() != State.DISCONNECTED) return;
        execute(State.CONNECTING, "Anmeldung abschließen und gegebenenfalls photoTAN am Handy freigeben. Im Headless-Modus erscheint kein Browserfenster.", session::connect);
    }

    public void disconnect() {
        if (closed || state() != State.CONNECTED) return;
        execute(State.DISCONNECTING, "Verbindung wird geschlossen.", session::close);
    }

    private void execute(State pending, String description, Runnable operation) {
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
        state.set(session.isConnected() ? State.CONNECTED : State.DISCONNECTED);
    }

    private void checkConnection() {
        if (closed || activeTask != null) return;
        if (state() == State.CONNECTED && !session.isConnected()) {
            String detail = session.disconnectDetail();
            message.set((detail.isBlank() ? "Verbindung unterbrochen." : detail)
                    + " Zum erneuten Anmelden klicken.");
            state.set(State.DISCONNECTED);
        }
    }

    @Override public void close() {
        closed = true;
        monitor.stop();
        if (activeTask != null) activeTask.cancel(true);
        session.close();
    }
}
