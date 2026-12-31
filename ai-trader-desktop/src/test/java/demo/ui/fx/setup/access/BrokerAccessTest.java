package demo.ui.fx.setup.access;

import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.Watched;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.access.AccessState.Kind;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The login at the broker among the other accesses: its own state, and what a check finds while it stands. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class BrokerAccessTest {
    private final AtomicBoolean connected = new AtomicBoolean();
    private final AtomicBoolean quotes = new AtomicBoolean(true);
    private final DataSources sources = new DataSources(Clock.systemUTC());
    private ConnectionController broker;

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            broker.close();
            return null;
        });
    }

    @Test void theLoginIsOneStepAndAFailedCheckDoesNotEndIt() throws Exception {
        sources.add(SourceCatalog.COMDIRECT, null, () -> {
            if (quotes.get()) sources.answered(BrokerAccess.ID, Watched.QUOTES, 1, Duration.ZERO);
            else sources.failed(BrokerAccess.ID, Watched.QUOTES, "comdirect schickt gerade keine Kurse", null, Duration.ZERO);
        });
        BrokerAccess access = onFx(() -> {
            broker = new ConnectionController(new Session());
            return new BrokerAccess(broker, sources);
        });
        assertEquals("nicht angemeldet", access.state().text());
        assertEquals("nicht angemeldet", access.check().text(), "a check never begins a login");
        assertEquals("Anmelden", access.step().orElseThrow().name());

        access.take(access.step().orElseThrow());
        await("logged in", () -> access.state().text().equals("angemeldet"));
        assertTrue(access.step().isEmpty());

        quotes.set(false);
        assertEquals(AccessState.of(Kind.SILENT, "comdirect schickt gerade keine Kurse"), access.check());
        quotes.set(true);
        assertEquals("angemeldet", access.check().text(), "the next check finds it well again");
    }

    private final class Session implements BrokerSessionPort {
        @Override public boolean isConnected() {
            return connected.get();
        }

        @Override public void connect() {
            connected.set(true);
        }

        @Override public void close() {
            connected.set(false);
        }
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        for (int attempt = 0; attempt < 200; attempt++) {
            if (onFx(condition)) return;
            Thread.sleep(50);
        }
        fail(what);
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
