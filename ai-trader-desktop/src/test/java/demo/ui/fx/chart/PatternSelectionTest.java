package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The pattern selection of a chart window: default, change, report as settings, restore. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PatternSelectionTest {
    @Test void theSelectionIsPartOfTheChartSettings() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, null, List::of);
        List<PanelSettings.ChartSettings> reported = new ArrayList<>();
        onFx(() -> {
            HistoricalChartView view = new HistoricalChartView(overview, new ConnectionController(broker));
            view.setOnSettingsChanged(reported::add);
            Stage stage = new Stage();
            Scene scene = new Scene(view, 900, 420);
            Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.show();
            assertNotNull(view.lookup("#chart-patterns"), "the pattern button sits in the price row");
            // A new chart looks for the default selection and stores nothing about it.
            assertEquals(EnumSet.copyOf(PatternKind.defaults()), view.patterns());
            assertNull(view.settings().patterns());
            // A choice is reported with the pattern ids.
            view.setPatterns(EnumSet.of(PatternKind.HAMMER, PatternKind.DOUBLE_TOP));
            assertEquals(List.of("double-top", "hammer"), reported.getLast().patterns());
            // Switching everything off is a choice too, not the default.
            view.setPatterns(EnumSet.noneOf(PatternKind.class));
            assertEquals(List.of(), reported.getLast().patterns());
            assertTrue(view.patterns().isEmpty());
            // Restoring: stored ids, an id that no longer exists, and no entry at all.
            PanelSettings.ChartSettings base = new PanelSettings.ChartSettings(ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY,
                    ChartStyle.CANDLESTICK, true, List.of(), List.of());
            int before = reported.size();
            view.applySettings(base.withPatterns(List.of("triangle", "gone-pattern", "doji")));
            assertEquals(EnumSet.of(PatternKind.TRIANGLE, PatternKind.DOJI), view.patterns());
            assertEquals(before, reported.size(), "applying settings is not a change by the user");
            view.applySettings(base);
            assertEquals(EnumSet.copyOf(PatternKind.defaults()), view.patterns());
            // The filter by state: nothing stored while all are drawn, reported when chosen, restored by its id.
            assertNull(view.settings().patternFilter());
            view.setPatternFilter(PatternLayer.Filter.CONFIRMED);
            assertEquals("confirmed", reported.getLast().patternFilter());
            before = reported.size();
            view.applySettings(base.withPatternFilter("open"));
            assertEquals("open", view.settings().patternFilter());
            assertEquals(before, reported.size());
            view.applySettings(base.withPatternFilter("gone"));
            assertNull(view.settings().patternFilter());
            // The lines at rest: left out by default, also for settings stored before there was a choice.
            assertEquals(0, view.settings().patternLines());
            view.setPatternLines(30);
            assertEquals(30, reported.getLast().patternLines());
            view.applySettings(base);
            assertEquals(0, view.settings().patternLines());
            view.close();
            stage.close();
            return null;
        });
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
