package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import demo.ui.fx.connection.ConnectionController;
import javafx.beans.value.ChangeListener;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Keeps the alarms awake while the program runs: looks at them every few seconds and says when the broker is there. */
final class AlertWatch implements AutoCloseable {
    private static final long SECONDS = 2;
    private static final System.Logger LOG = System.getLogger(AlertWatch.class.getName());

    private final AlertDesk desk;
    private final AlertNotices notices;
    private final Runnable afterwards;
    private final ConnectionController connection;
    private final ChangeListener<ConnectionController.State> follow;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "alerts");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * @param afterwards done after every look: what follows prices without being told
     * @param connection the connection to the broker, or null when there is none to follow
     */
    AlertWatch(AlertDesk desk, AlertNotices notices, Runnable afterwards, ConnectionController connection) {
        this.desk = desk;
        this.notices = notices;
        this.afterwards = afterwards;
        this.connection = connection;
        follow = (observable, before, state) -> desk.connected(state == ConnectionController.State.CONNECTED);
        if (connection != null) {
            desk.connected(connection.state() == ConnectionController.State.CONNECTED);
            connection.stateProperty().addListener(follow);
        }
    }

    /** @param ready done on a worker once the kept alarms are there */
    void start(Runnable ready) {
        desk.start(() -> {
            notices.remind();
            ready.run();
        });
        timer.scheduleWithFixedDelay(this::look, SECONDS, SECONDS, TimeUnit.SECONDS);
    }

    private void look() {
        try {
            desk.tick();
            afterwards.run();
        } catch (RuntimeException failure) {
            // The next look may go well; a timer that throws would never look again.
            LOG.log(System.Logger.Level.WARNING, "Alarme nicht geprüft", failure);
        }
    }

    @Override public void close() {
        timer.shutdownNow();
        if (connection != null) connection.stateProperty().removeListener(follow);
        notices.close();
        desk.close();
    }
}
