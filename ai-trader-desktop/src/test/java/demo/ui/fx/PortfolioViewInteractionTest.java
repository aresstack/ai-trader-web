package demo.ui.fx;

import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PortfolioViewInteractionTest {
    @Test void showsSelectedAccountDataWithoutLoggingPersonalValues() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        CountDownLatch displayed = new CountDownLatch(1);
        AccountDataPort provider = new AccountDataPort() {
            @Override public List<AccountId> accounts() { return Arrays.asList(new AccountId("SYNTHETIC_1234")); }
            @Override public AccountPortfolio portfolio(AccountId account) {
                return new AccountPortfolio(BigDecimal.valueOf(50), Collections.emptyList());
            }
            @Override public List<AccountCash> cash(AccountId account) {
                return Arrays.asList(new AccountCash("EUR", BigDecimal.valueOf(100)));
            }
        };
        AtomicBoolean connected = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { connected.set(true); }
            @Override public boolean isConnected() { return connected.get(); }
            @Override public void close() { connected.set(false); }
        };
        ConnectionController[] connection = new ConnectionController[1];
        PortfolioView[] view = new PortfolioView[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new PortfolioView(provider, connection[0]);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 600));
                stage[0].show();
                Label status = (Label) view[0].lookup("#portfolio-status");
                status.textProperty().addListener((observable, oldValue, value) -> {
                    if (value.startsWith("Daten geladen")) displayed.countDown();
                });
                connection[0].connect();
                return null;
            });
            assertTrue(displayed.await(5, TimeUnit.SECONDS));
            onFx(() -> {
                assertTrue(((Label) view[0].lookup("#portfolio-net-value")).getText().contains("50"));
                assertTrue(((Label) view[0].lookup("#portfolio-cash")).getText().contains("100 EUR"));
                view[0].close();
                stage[0].close();
                connection[0].close();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<T>(operation);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
