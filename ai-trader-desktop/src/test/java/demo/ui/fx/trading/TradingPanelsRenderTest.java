package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.panel.WorkspacePanel;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every window of the trading system opens, lays out and closes without an error: once on a desk
 * whose services are all missing (it must say so instead of showing numbers) and once on the
 * fixtures with an instrument in focus.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TradingPanelsRenderTest {
    private static final List<PanelKind> KINDS = List.of(PanelKind.TRADE_PLAN, PanelKind.PRODUCT_COMPARISON, PanelKind.POSITIONS,
            PanelKind.STRATEGIES, PanelKind.EVALUATION);

    @TempDir Path home;

    @Test void everyWindowOpensWithoutAnyService() throws Exception {
        renderAll(TradingDesk.unavailable(), "none");
    }

    @Test void everyWindowOpensOnTheFixtures() throws Exception {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        data.holdReferencePosition("1000");
        renderAll(TradingTestDesk.desk(data, new FixtureCostPlanning(TradingFixtures.tariff()), new TradingTestDesk.Plans()), "fixtures");
    }

    private void renderAll(TradingDesk desk, String name) throws Exception {
        List<Throwable> uncaught = new CopyOnWriteArrayList<>();
        try (FxHarness fx = FxHarness.create(home, desk, Map.of(TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING),
                TradingTestDesk.PRODUCT, List.of(TradingFixtures.PRODUCT_LISTING)))) {
            onFx(() -> {
                Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> uncaught.add(error));
                return null;
            });
            fx.focus(TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING);
            for (PanelKind kind : KINDS) {
                WorkspacePanel panel = onFx(() -> TradingPanels.create(new PanelState("p-" + kind.name(), kind, null, null, 0, 0, false),
                        fx.context, fx.workspace));
                Parent root = onFx(() -> new StackPane(panel.node()));
                fx.show(root, Theme.DARK, 1100, 760);
                Thread.sleep(400);
                onFx(() -> {
                    assertFalse(panel.needsInstrument(), kind.name());
                    assertFalse(panel.title().getValue().isBlank(), kind.name());
                    assertTrue(root.getLayoutBounds().getWidth() > 0, kind.name());
                    UiPreview.write(root, "trading-" + kind.name().toLowerCase().replace('_', '-') + "-" + name + ".png");
                    panel.close();
                    return null;
                });
            }
            onFx(() -> null);
        }
        assertEquals(List.of(), uncaught.stream().map(Throwable::toString).toList());
    }
}
