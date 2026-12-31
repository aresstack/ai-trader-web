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
        // Opening every feed anew takes a moment, which the window is not to wait for.
        follow = (observable, before, state) -> timer.execute(() -> connected(state == ConnectionController.State.CONNECTED));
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

    private void connected(boolean now) {
        try {
            desk.connected(now);
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Alarme nicht neu verbunden", failure);
        }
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
        if (connection != null) connection.stateProperty().removeListener(follow);
        timer.shutdownNow();
        notices.close();
        desk.close();
    }
}
