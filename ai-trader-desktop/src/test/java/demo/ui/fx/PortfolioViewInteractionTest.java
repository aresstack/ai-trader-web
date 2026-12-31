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
        CountDownLatch switched = new CountDownLatch(1);
        CountDownLatch subscriptions = new CountDownLatch(4);
        java.util.List<java.util.function.Consumer<List<AccountCash>>> cashCallbacks =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.List<java.util.function.Consumer<Throwable>> cashErrors =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        AccountDataPort provider = new AccountDataPort() {
            @Override public List<AccountId> accounts() { return Arrays.asList(new AccountId("SYNTHETIC_1234"), new AccountId("SYNTHETIC_9876")); }
            @Override public AccountPortfolio portfolio(AccountId account) {
                return new AccountPortfolio(BigDecimal.valueOf(account.value().endsWith("9876") ? 75 : 50), "EUR", Collections.emptyList());
            }
            @Override public List<AccountCash> cash(AccountId account) {
                return Arrays.asList(new AccountCash("EUR", BigDecimal.valueOf(account.value().endsWith("9876") ? 200 : 100)));
            }
            @Override public com.aresstack.aitrader.application.port.Subscription subscribePortfolio(
                    AccountId account, java.util.function.Consumer<AccountPortfolio> onValue,
                    java.util.function.Consumer<Throwable> onError) {
                subscriptions.countDown();
                return () -> { };
            }
            @Override public com.aresstack.aitrader.application.port.Subscription subscribeCash(
                    AccountId account, java.util.function.Consumer<List<AccountCash>> onValue,
                    java.util.function.Consumer<Throwable> onError) {
                cashCallbacks.add(onValue);
                cashErrors.add(onError);
                subscriptions.countDown();
                return () -> { };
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
        demo.ui.fx.account.AccountOverviewController[] overview =
                new demo.ui.fx.account.AccountOverviewController[1];
        demo.ui.fx.header.FxStatusBar[] bar = new demo.ui.fx.header.FxStatusBar[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                overview[0] = new demo.ui.fx.account.AccountOverviewController(provider, connection[0]);
                view[0] = new PortfolioView(overview[0]);
                bar[0] = new demo.ui.fx.header.FxStatusBar(connection[0], overview[0]);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(new javafx.scene.layout.VBox(view[0], bar[0]), 900, 600));
                stage[0].show();
                Label status = (Label) view[0].lookup("#portfolio-status");
                status.textProperty().addListener((observable, oldValue, value) -> {
                    if (value.isEmpty() && overview[0].portfolioProperty().get() != null) {
                        AccountId selected = overview[0].selectedProperty().get();
                        if (selected != null && selected.value().endsWith("9876")) switched.countDown();
                        else displayed.countDown();
                    }
                });
                connection[0].connect();
                return null;
            });
            assertTrue(displayed.await(60, TimeUnit.SECONDS));
            onFx(() -> {
                assertTrue(((Label) view[0].lookup("#portfolio-net-value")).getText().contains("50,00 EUR"));
                assertTrue(((Label) view[0].lookup("#portfolio-cash")).getText().contains("100,00 EUR"));
                Label account = (Label) bar[0].lookup("#status-account");
                assertEquals("SYNTHETIC_1234", account.getText(), "the icon replaces the caption, the value stays readable");
                assertNotNull(account.getGraphic(), "account icon");
                assertEquals("Depot wechseln", account.getTooltip().getText(), "the tooltip explains the icon");
                assertEquals("Positionswert", ((Label) bar[0].lookup("#status-position-value")).getTooltip().getText());
                assertTrue(((Label) bar[0].lookup("#status-cash")).getTooltip().getText().startsWith("Verfügbares Guthaben"));
                assertTrue(((Label) bar[0].lookup("#status-position-value")).getText().contains("50,00 EUR"));
                assertTrue(((Label) bar[0].lookup("#status-cash")).getText().contains("100,00 EUR"));
                ((javafx.scene.control.ComboBox<?>) view[0].lookup("#portfolio-accounts"))
                        .getSelectionModel().select(1);
                return null;
            });
            assertTrue(switched.await(60, TimeUnit.SECONDS));
            assertTrue(subscriptions.await(60, TimeUnit.SECONDS));
            cashCallbacks.get(0).accept(Arrays.asList(new AccountCash("EUR", BigDecimal.valueOf(9999))));
            onFx(() -> {
                assertTrue(((Label) view[0].lookup("#portfolio-net-value")).getText().contains("75,00 EUR"));
                assertEquals("SYNTHETIC_9876", ((Label) bar[0].lookup("#status-account")).getText());
                assertTrue(((Label) bar[0].lookup("#status-cash")).getText().contains("200,00 EUR"));
                return null;
            });
            cashCallbacks.get(1).accept(Arrays.asList(new AccountCash("EUR", BigDecimal.valueOf(201))));
            onFx(() -> {
                assertTrue(((Label) bar[0].lookup("#status-cash")).getText().contains("201,00 EUR"));
                return null;
            });
            cashErrors.get(1).accept(new IllegalStateException("PRIVATE_DETAILS"));
            onFx(() -> {
                assertFalse(((Label) bar[0].lookup("#status-cash")).getText().contains("201"));
                assertFalse(((Label) view[0].lookup("#portfolio-status")).getText().contains("PRIVATE_DETAILS"));
                view[0].close();
                overview[0].close();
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
        return task.get(60, TimeUnit.SECONDS);
    }
}
