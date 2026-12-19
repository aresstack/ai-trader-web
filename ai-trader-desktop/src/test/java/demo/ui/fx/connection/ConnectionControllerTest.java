package demo.ui.fx.connection;

import com.aresstack.aitrader.application.SessionRecovery;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.DisconnectReason;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

/** Simulated connection losses against the controller's state machine, with a fake broker session. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ConnectionControllerTest {
    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(started::countDown);
        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    @AfterAll
    static void stopToolkit() {
        Platform.exit();
    }

    @Test
    void transportLossIsResumedAndReportsConnectedExactlyOnce() throws Exception {
        FakeSession session = new FakeSession();
        session.resumeSucceeds.set(true);
        ConnectionController controller = fx(() -> controller(session));
        List<ConnectionController.State> states = new CopyOnWriteArrayList<>();
        fx(() -> { controller.stateProperty().addListener((o, a, b) -> states.add(b)); controller.connect(); return null; });
        await(() -> fxGet(controller::state) == ConnectionController.State.CONNECTED);
        var since = fxGet(() -> controller.connectedSinceProperty().get());

        session.drop(DisconnectReason.TRANSPORT_ERROR);
        await(() -> session.resumes.get() == 1 && fxGet(controller::state) == ConnectionController.State.CONNECTED);
        assertEquals(List.of(ConnectionController.State.CONNECTING, ConnectionController.State.CONNECTED,
                ConnectionController.State.RECONNECTING, ConnectionController.State.CONNECTED), states);
        assertEquals(since, fxGet(() -> controller.connectedSinceProperty().get()), "timer keeps the login session");
        assertEquals(1, fxGet(() -> controller.interruptionsProperty().get()));
        assertEquals(1, session.logins.get(), "no new login for a transport failure");
        assertEquals(0, session.closes.get());
        fx(() -> { controller.close(); return null; });
    }

    @Test
    void expiredLoginIsNotRetriedAndReleasesTheSession() throws Exception {
        FakeSession session = new FakeSession();
        ConnectionController controller = fx(() -> controller(session));
        fx(() -> { controller.connect(); return null; });
        await(() -> fxGet(controller::state) == ConnectionController.State.CONNECTED);

        session.drop(DisconnectReason.AUTHENTICATION_EXPIRED);
        await(() -> fxGet(controller::state) == ConnectionController.State.DISCONNECTED);
        assertEquals(0, session.resumes.get());
        assertEquals(1, session.closes.get(), "keep-alive and transport are released");
        assertEquals(1, session.logins.get(), "a new login waits for the user");
        assertEquals(DisconnectReason.AUTHENTICATION_EXPIRED, fxGet(() -> controller.lastReasonProperty().get()));
        assertTrue(fxGet(() -> controller.messageProperty().get()).contains("Anmeldung abgelaufen"));
        assertNotNull(fxGet(() -> controller.disconnectedAtProperty().get()));
        fx(() -> { controller.close(); return null; });
    }

    @Test
    void failingResumeGivesUpAfterTheBudget() throws Exception {
        FakeSession session = new FakeSession();
        ConnectionController controller = fx(() -> controller(session));
        fx(() -> { controller.connect(); return null; });
        await(() -> fxGet(controller::state) == ConnectionController.State.CONNECTED);

        session.drop(DisconnectReason.TRANSPORT_ERROR);
        await(() -> fxGet(controller::state) == ConnectionController.State.DISCONNECTED);
        assertEquals(2, session.resumes.get());
        assertEquals(1, session.closes.get());
        fx(() -> { controller.close(); return null; });
    }

    @Test
    void userCanCancelTheRecovery() throws Exception {
        FakeSession session = new FakeSession();
        ConnectionController controller = fx(() -> new ConnectionController(session,
                new SessionRecovery(List.of(Duration.ofSeconds(30)))));
        fx(() -> { controller.connect(); return null; });
        await(() -> fxGet(controller::state) == ConnectionController.State.CONNECTED);
        session.drop(DisconnectReason.TRANSPORT_ERROR);
        await(() -> fxGet(controller::state) == ConnectionController.State.RECONNECTING);
        fx(() -> { controller.disconnect(); return null; });
        await(() -> fxGet(controller::state) == ConnectionController.State.DISCONNECTED);
        assertEquals(0, session.resumes.get());
        fx(() -> { controller.close(); return null; });
    }

    private static ConnectionController controller(FakeSession session) {
        return new ConnectionController(session, new SessionRecovery(List.of(Duration.ofMillis(20), Duration.ofMillis(20))));
    }

    private static <T> T fx(java.util.concurrent.Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private static <T> T fxGet(java.util.function.Supplier<T> value) {
        try {
            return fx(value::get);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(25);
        assertTrue(condition.getAsBoolean());
    }

    private static final class FakeSession implements BrokerSessionPort {
        final AtomicBoolean connected = new AtomicBoolean();
        final AtomicBoolean resumeSucceeds = new AtomicBoolean();
        final AtomicReference<DisconnectReason> reason = new AtomicReference<>(DisconnectReason.NONE);
        final AtomicInteger logins = new AtomicInteger();
        final AtomicInteger resumes = new AtomicInteger();
        final AtomicInteger closes = new AtomicInteger();

        void drop(DisconnectReason cause) {
            reason.set(cause);
            connected.set(false);
        }

        @Override public void connect() {
            logins.incrementAndGet();
            reason.set(DisconnectReason.NONE);
            connected.set(true);
        }

        @Override public boolean isConnected() { return connected.get(); }
        @Override public DisconnectReason disconnectReason() { return reason.get(); }
        @Override public String disconnectDetail() { return reason.get().text() + "."; }

        @Override public boolean resume() {
            resumes.incrementAndGet();
            if (!resumeSucceeds.get()) return false;
            reason.set(DisconnectReason.NONE);
            connected.set(true);
            return true;
        }

        @Override public void close() {
            closes.incrementAndGet();
            if (connected.getAndSet(false)) reason.set(DisconnectReason.USER_REQUESTED);
        }
    }
}
