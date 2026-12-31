package demo.ui.fx;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.profiles.IndicatorProfile;
import com.aresstack.aitrader.application.profiles.IndicatorProfiles;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.domain.ChartRange;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.JsonIndicatorProfileStore;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class IndicatorProfileInteractionTest {
    @Test void appliesAndSavesProfilesFromTheIndicatorPopup(@TempDir Path directory) throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        List<Throwable> uncaught = new CopyOnWriteArrayList<>();
        MarketOverview overview = new MarketOverview(query -> Collections.emptyList(),
                instrument -> Collections.emptyList(), null, listing -> null, Collections::emptyList);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        Path file = directory.resolve("indicator-profiles.json");
        IndicatorProfiles profiles = new IndicatorProfiles(new JsonIndicatorProfileStore(file));
        List<IndicatorSpec> trend = List.of(IndicatorSpec.of(IndicatorType.SMA).with("period", 50), IndicatorSpec.of(IndicatorType.RSI));
        IndicatorProfile saved = profiles.create("Trend", trend.stream().map(IndicatorSpec::toOverlay).toList());
        List<PanelSettings.ChartSettings> reported = new CopyOnWriteArrayList<>();
        HistoricalChartView[] view = new HistoricalChartView[1];
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new HistoricalChartView(overview, connection[0]);
                view[0].applySettings(PanelSettings.ChartSettings.defaults().withRange(ChartRange.ONE_YEAR));
                view[0].setIndicatorProfiles(profiles);
                view[0].setOnSettingsChanged(reported::add);
                Thread.currentThread().setUncaughtExceptionHandler((thread, failure) -> uncaught.add(failure));
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 600));
                stage[0].show();
                return null;
            });
            onFx(() -> {
                Button button = (Button) view[0].lookup("#chart-indicators");
                assertNotNull(button);
                assertTrue(button.isVisible() && !button.isDisabled(), "button usable: " + button.isVisible() + button.isDisabled());
                button.fire();
                return null;
            });
            assertTrue(uncaught.isEmpty(), () -> uncaught.toString() + uncaught.get(0).getStackTrace()[0]);
            Node popup = onFx(() -> popupRoot(stage[0]));
            onFx(() -> {
                @SuppressWarnings("unchecked")
                ComboBox<IndicatorProfile> choice = (ComboBox<IndicatorProfile>) popup.lookup("#indicator-profile-choice");
                choice.setValue(choice.getItems().get(0));
                return null;
            });
            assertEquals(trend, onFx(() -> view[0].indicators()), "profile applied in order with parameters");
            PanelSettings.ChartSettings last = reported.get(reported.size() - 1);
            assertEquals(ChartRange.ONE_YEAR, last.range(), "chart range untouched");
            assertEquals(saved.indicators(), last.overlays());

            // Change a parameter and save as a new profile through the inline editor.
            onFx(() -> {
                ((Button) popup.lookup("#indicator-profile-save")).fire();
                ((TextField) popup.lookup("#indicator-profile-name")).setText("Oszillator");
                ((Button) popup.lookup("#indicator-profile-confirm")).fire();
                return null;
            });
            IndicatorProfiles restarted = new IndicatorProfiles(new JsonIndicatorProfileStore(file));
            assertEquals(List.of("Trend", "Oszillator"), restarted.all().stream().map(IndicatorProfile::name).toList());
            assertEquals(saved.indicators(), restarted.all().get(1).indicators());
            onFx(() -> { view[0].close(); stage[0].close(); connection[0].close(); return null; });
        } finally {
            Platform.exit();
        }
    }

    private static Node popupRoot(Stage owner) {
        return javafx.stage.Window.getWindows().stream()
                .filter(window -> window instanceof javafx.stage.Popup && window.isShowing())
                .map(window -> window.getScene().getRoot()).findFirst()
                .orElseThrow(() -> new AssertionError("popup not shown: " + javafx.stage.Window.getWindows()));
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
