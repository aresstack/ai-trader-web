package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.DemoLiveTrading;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.livetrading.LiveTrading;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.QuoteAcceptancePort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.livetrading.AcceptanceResult;
import com.aresstack.aitrader.domain.livetrading.BankApproval;
import com.aresstack.aitrader.domain.livetrading.BankChallenge;
import com.aresstack.aitrader.domain.livetrading.TradeQuote;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic quotes and a recording acceptance port; nothing reaches a broker. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LiveTradingTicketTest {
    @Test void requestsQuoteAndAcceptsOnlyAfterPreviewConfirmationAndApproval() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Listing listing = new Listing(new ListingId("SYN.LT"), "SYN", "LT", "LiveTrading", "EUR", BigDecimal.ONE);
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { return null; }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot,
                                                    Consumer<Throwable> onError) { return () -> { }; }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(),
                null, marketData, List::of);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        List<String> calls = new ArrayList<>();
        QuoteAcceptancePort acceptance = new QuoteAcceptancePort() {
            @Override public boolean available() { return true; }
            @Override public BankChallenge requestApproval(TradeQuote quote) {
                calls.add("challenge");
                return new BankChallenge("C1", quote.quoteId(), "photoTAN", "Synthetische Freigabe eingeben");
            }
            @Override public AcceptanceResult accept(TradeQuote quote, BankChallenge challenge, BankApproval approval) {
                calls.add("accept");
                return new AcceptanceResult.Accepted("SYN-1");
            }
        };
        LiveTrading trading = new LiveTrading(new DemoLiveTrading(Clock.systemUTC(), Duration.ofSeconds(60)),
                acceptance, Clock.systemUTC(), Duration.ofSeconds(5));
        OrderPreparationView[] view = new OrderPreparationView[1];
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new OrderPreparationView(overview, connection[0], FXCollections.observableArrayList());
                view[0].attachLiveTrading(trading);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 800));
                stage[0].show();
                view[0].openEntry(new WatchlistEntry("Synthetic AG", listing));
                ((TitledPane) view[0].lookup("#livetrading")).setExpanded(true);
                ((TextField) view[0].lookup("#order-quantity")).setText("10");
                return null;
            });
            awaitTrue(() -> !button(view[0], "#livetrading-request").isDisable());
            onFx(() -> { button(view[0], "#livetrading-request").fire(); return null; });
            awaitTrue(() -> label(view[0], "#livetrading-state").getText().startsWith("Handelbar"));
            onFx(() -> {
                assertTrue(label(view[0], "#livetrading-quote").getText().contains("Kauf 10 Stk. zu"));
                assertTrue(calls.isEmpty(), "a quote request must not reach the acceptance port");
                button(view[0], "#livetrading-accept").fire();
                assertTrue(label(view[0], "#livetrading-preview").getText().startsWith("Verbindliche Annahme"));
                assertTrue(calls.isEmpty(), "the preview must not reach the acceptance port");
                view[0].applyCss();
                view[0].layout();
                UiPreview.write(view[0], "livetrading.png");
                lookupText(view[0], "Verbindlich bestätigen").fire();
                return null;
            });
            awaitTrue(() -> calls.contains("challenge"));
            awaitTrue(() -> view[0].lookup(".password-field").isVisible());
            onFx(() -> {
                assertEquals(List.of("challenge"), calls);
                ((PasswordField) view[0].lookup(".password-field")).setText("123456");
                lookupText(view[0], "Freigeben").fire();
                return null;
            });
            awaitTrue(() -> label(view[0], "#livetrading-state").getText().startsWith("Angenommen"));
            onFx(() -> {
                assertEquals(List.of("challenge", "accept"), calls);
                assertTrue(button(view[0], "#livetrading-request").isDisable());
                return null;
            });
        } finally {
            onFx(() -> {
                if (view[0] != null) view[0].close();
                if (connection[0] != null) connection[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            Platform.exit();
        }
    }

    private static Button button(Node root, String id) {
        return (Button) root.lookup(id);
    }

    private static Label label(Node root, String id) {
        return (Label) root.lookup(id);
    }

    private static Button lookupText(Node root, String text) {
        return root.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(50);
        }
        fail("Condition not met within timeout.");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
