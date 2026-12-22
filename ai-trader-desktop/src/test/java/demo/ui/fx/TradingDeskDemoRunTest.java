package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.DemoTradingData;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.trading.FxHarness;
import demo.ui.fx.trading.TradingPanels;
import demo.ui.fx.trading.TradingTestDesk;
import javafx.scene.Parent;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static demo.ui.fx.trading.FxHarness.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The windows on the desk exactly as the application assembles it in demo mode: real cost
 * planning, derivatives, strategies, plans, history and evaluation over the deterministic demo
 * data. Every window opens, loads by itself and closes without an error.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TradingDeskDemoRunTest {
    @TempDir Path home;

    @Test void everyWindowRunsOnTheAssembledDemoDesk() throws Exception {
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
        TradingData data = DemoTradingData.create(environment);
        TradingDesk desk = TradingDeskAssembly.create(environment, home.resolve("trading"), data);
        List<Throwable> uncaught = new CopyOnWriteArrayList<>();
        try (FxHarness fx = FxHarness.create(home, desk, Map.of(TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING),
                TradingTestDesk.PRODUCT, List.of(TradingFixtures.PRODUCT_LISTING)))) {
            onFx(() -> {
                Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> uncaught.add(error));
                return null;
            });
            fx.focus(TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING);
            for (PanelKind kind : List.of(PanelKind.TRADE_PLAN, PanelKind.PRODUCT_COMPARISON, PanelKind.POSITIONS,
                    PanelKind.STRATEGIES, PanelKind.EVALUATION)) {
                WorkspacePanel panel = onFx(() -> TradingPanels.create(new PanelState("demo-" + kind.name(), kind, null, null, 0, 0, false),
                        fx.context, fx.workspace));
                Parent root = onFx(() -> new StackPane(panel.node()));
                fx.show(root, Theme.DARK, 1100, 760);
                Thread.sleep(600);
                onFx(() -> {
                    assertFalse(panel.title().getValue().isBlank(), kind.name());
                    UiPreview.write(root, "trading-demo-" + kind.name().toLowerCase().replace('_', '-') + ".png");
                    panel.close();
                    return null;
                });
            }
            onFx(() -> null);
        } finally {
            data.close();
        }
        assertEquals(List.of(), uncaught.stream().map(Throwable::toString).toList());
    }
}
