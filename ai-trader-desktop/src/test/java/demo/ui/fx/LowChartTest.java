package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSize;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Scene;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Several windows below each other make a chart as low as {@link PanelSize} allows; its rows must not run into the candles then. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LowChartTest {
    @Test void theRowsStayWholeInTheLowestWindow() throws Exception {
        FutureTask<List<Bounds>> rows = new FutureTask<>(() -> {
            BrokerSessionPort nobody = new BrokerSessionPort() {
                @Override public void connect() { }
                @Override public boolean isConnected() { return false; }
                @Override public void close() { }
            };
            try (ConnectionController connection = new ConnectionController(nobody)) {
                HistoricalChartView chart = new HistoricalChartView(new MarketOverview(query -> List.of(), instrument -> List.of(), null, listing -> null, List::of), connection);
                PanelSize least = PanelSize.of(PanelKind.CHART);
                Scene scene = new Scene(chart, least.leastWidth(), least.leastHeight() - Ui.HEADER_HEIGHT);
                ThemeManager.get().style(scene);
                chart.applyCss();
                chart.layout();
                List<Bounds> found = List.of(chart.getTop().getBoundsInParent(), chart.getCenter().getBoundsInParent(), chart.getBottom().getBoundsInParent(), chart.getLayoutBounds());
                chart.close();
                return found;
            }
        });
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            Platform.runLater(rows);
            List<Bounds> is = rows.get(60, TimeUnit.SECONDS);
            assertTrue(is.get(0).getMaxY() <= is.get(1).getMinY() + 0.5 && is.get(1).getMaxY() <= is.get(2).getMinY() + 0.5
                    && is.get(2).getMaxY() <= is.get(3).getHeight() + 0.5, is::toString);
        } finally {
            Platform.exit();
        }
    }
}
