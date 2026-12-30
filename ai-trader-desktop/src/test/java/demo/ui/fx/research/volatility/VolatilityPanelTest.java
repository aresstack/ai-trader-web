package demo.ui.fx.research.volatility;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.stream.Stream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The volatility window in the running program: it opens at the side and follows the chart. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class VolatilityPanelTest {
    private static String text(String id) throws Exception {
        return onFx(() -> DemoDesk.control(id, Label.class).map(Label::getText).orElse(""));
    }

    private static void figures(String what) throws Exception {
        await("both figures of " + what, () -> text("volatility-expected").endsWith("%") && text("volatility-actual").endsWith("%"));
    }

    private static boolean noted(Path home) throws Exception {
        try (Stream<Path> files = Files.walk(home)) {
            return files.anyMatch(file -> file.endsWith(Path.of("volatility", "expected.json")));
        }
    }

    private static void look(DemoDesk desk, Instrument instrument) throws Exception {
        desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, null));
    }

    @Test void itFollowsTheChartFromShareToIndexToWarrant(@TempDir Path home) throws Exception {
        DemoBroker market = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(Instant.parse("2026-03-02T11:30:00Z"), ZoneOffset.UTC)));
        market.connect();
        DemoDesk desk = DemoDesk.open(home);
        Theme before = ThemeManager.get().theme();
        try {
            Instrument share = desk.instrument("DEMO-ARVX");
            look(desk, share);
            desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.VOLATILITY));
            figures("the share");
            await("the curve", () -> onFx(() -> DemoDesk.control("volatility-curve", VolatilityCurve.class).filter(curve -> !curve.empty()).isPresent()));
            assertTrue(text("volatility-headline").endsWith("."), text("volatility-headline"));
            assertTrue(text("volatility-day").startsWith("±"), text("volatility-day"));
            assertEquals("", text("volatility-own"));
            onFx(() -> { ThemeManager.get().preview(Theme.DARK); return null; });
            desk.shot("volatility-share-dark.png");
            onFx(() -> { ThemeManager.get().preview(Theme.METAL); return null; });
            desk.shot("volatility-share-metal.png");

            assertFalse(noted(home), "New York sleeps, so nothing is written down for the American share");
            look(desk, desk.instrument("DEMO-A"));
            await("what is expected today is kept", () -> noted(home));
            figures("the German share");
            desk.shot("volatility-share-german.png");

            look(desk, desk.instrument("DEMO-IX"));
            await("the index in the title", () -> text("volatility-day").endsWith("Pkt."));
            figures("the index");
            desk.shot("volatility-index.png");

            Instrument call = market.derivatives().example("DEMO-ARVX", ProductType.CLASSIC_CALL).orElseThrow();
            look(desk, call);
            await("the warrant's own figure", () -> text("volatility-own").endsWith("%"));
            Thread.sleep(3000);
            desk.shot("volatility-warrant.png");
            desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.TRADE_PLAN));
            onFx(() -> { desk.stage().setWidth(1366); desk.stage().setHeight(768); return null; });
            Thread.sleep(1500);
            desk.shot("volatility-small.png");
            onFx(() -> {
                Label amount = DemoDesk.control("volatility-day", Label.class).orElseThrow();
                assertTrue(amount.isVisible() && amount.getHeight() > 8, "the last line is still there in half a column");
                return null;
            });

            String answer = desk.call("statistics_volatility", Map.of("isin", share.isin()));
            assertTrue(answer.contains("Erwartet: ") && answer.contains("Emittenten") && answer.contains("Tatsächlich in den letzten 20 Handelstagen"), answer);
        } finally {
            onFx(() -> { ThemeManager.get().preview(before); return null; });
            desk.close();
        }
    }
}
