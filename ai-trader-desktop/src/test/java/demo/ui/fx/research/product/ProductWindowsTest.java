package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.WindowTitle;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** In the running demo: whoever clicks a warrant sees the news, the ratings, the figures and the chart of the share behind it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductWindowsTest {
    @TempDir Path home;

    private DemoDesk desk;
    private final Map<PanelKind, String> windows = new EnumMap<>(PanelKind.class);

    private Node panel(PanelKind kind) {
        return desk.stage().getScene().lookup("#instrument-panel-" + windows.get(kind));
    }

    /** What stands in the window's bar behind the code of its instrument. */
    private String name(PanelKind kind) throws Exception {
        return onFx(() -> title(kind) == null ? "" : title(kind).name().getText());
    }

    private WindowTitle title(PanelKind kind) {
        for (Parent at = panel(kind) == null ? null : panel(kind).getParent(); at != null; at = at.getParent()) {
            if (at.lookup(".window-title") instanceof WindowTitle title) return title;
        }
        return null;
    }

    private String code(PanelKind kind) throws Exception {
        return onFx(() -> ((Labeled) desk.stage().getScene().lookup("#instrument-code-" + windows.get(kind))).getText());
    }

    private Button swap() {
        return (Button) desk.stage().getScene().lookup("#product-swap-" + windows.get(PanelKind.CHART));
    }

    private Optional<String> venue() {
        return Stagehand.get().value(windows.get(PanelKind.CHART), "Handelsplatz");
    }

    private void open(PanelKind... kinds) throws Exception {
        onFx(() -> {
            desk.stage().setWidth(1920);
            desk.stage().setHeight(1080);
            return null;
        });
        for (PanelKind kind : kinds) windows.put(kind, desk.run(WorkspaceCommand.OpenPanel.fresh(kind)));
    }

    /** As a click on its row in the watchlist or the depot. */
    private void click(Instrument instrument) throws Exception {
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument));
    }

    private void both(String name) throws Exception {
        for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                return null;
            });
            Thread.sleep(300);
            desk.shot(name + "-" + theme.name().toLowerCase() + ".png");
        }
    }

    @Test void aWarrantBringsTheShareBehindIt() throws Exception {
        desk = DemoDesk.open(home);
        try {
            open(PanelKind.CHART, PanelKind.QUOTE, PanelKind.NEWS, PanelKind.ANALYSTS, PanelKind.COMPANY, PanelKind.FUNDAMENTAL_CHART, PanelKind.INSIDER_TRADES);
            click(desk.instrument("DEMO-OC1"));
            for (PanelKind kind : windows.keySet()) {
                String label = kind.label();
                await(kind + " shows it", () -> name(kind).equals(kind == PanelKind.QUOTE ? label : label + ": Demo Chemie AG"));
                assertEquals("DEMO06", code(kind), "the window still belongs to the warrant");
            }
            String why = onFx(() -> title(PanelKind.ANALYSTS).name().getTooltip().getText());
            assertTrue(why.matches("Demo Chemie AG, Basiswert von Call .* \\(DEMO06\\)"), why);
            assertNull(onFx(() -> title(PanelKind.QUOTE).name().getTooltip()));
            await("the ratings of the share", () -> desk.call("view_read", Map.of("panel", windows.get(PanelKind.ANALYSTS))).contains("Musterbank"));
            assertTrue(desk.call("view_read", Map.of("panel", windows.get(PanelKind.NEWS))).contains("Nachrichten: Demo Chemie AG"), "an advisor reads it too");
            both("product-windows");

            // The chart shows the share; its button names it and leads to the prices of the warrant and back.
            assertEquals("DMC", onFx(() -> swap().getText()));
            System.out.println(desk.call("view_read", Map.of("panel", windows.get(PanelKind.CHART))));
            Optional<String> home = venue();
            onFx(() -> {
                assertEquals("Kurs des Scheins zeigen", swap().getTooltip().getText());
                swap().fire();
                return null;
            });
            await("the prices of the warrant", () -> name(PanelKind.CHART).equals("Chart") && !venue().equals(home));
            onFx(() -> {
                assertEquals("", swap().getText());
                assertEquals("Kurs der Aktie zeigen", swap().getTooltip().getText());
                assertTrue(((PanelSettings.ChartSettings) desk.workspace().state().panel(windows.get(PanelKind.CHART)).orElseThrow().settings()).productPrices());
                return null;
            });
            desk.shot("product-windows-own.png");
            onFx(() -> {
                swap().fire();
                return null;
            });
            await("the share again", () -> name(PanelKind.CHART).equals("Chart: Demo Chemie AG") && venue().equals(home));

            // A share needs none of this.
            click(desk.instrument("DEMO-A"));
            for (PanelKind kind : windows.keySet()) await(kind + " is plain again", () -> name(kind).equals(kind.label()));
            assertFalse(onFx(() -> swap().isVisible()));
        } finally {
            desk.close();
        }
    }

    @Test void whereSeveralSharesFitTheUserIsAskedOnce() throws Exception {
        desk = DemoDesk.open(home);
        try {
            open(PanelKind.ANALYSTS, PanelKind.NEWS);
            click(desk.instrument("DEMO-DC5"));
            String id = "#underlying-" + windows.get(PanelKind.ANALYSTS) + "-choice";
            await("the question", () -> onFx(() -> panel(PanelKind.ANALYSTS).lookup(id) instanceof ComboBox<?> choice && choice.isVisible() && choice.getItems().size() == 2));
            both("product-windows-question");
            String chosen = onFx(() -> {
                ComboBox<?> choice = (ComboBox<?>) panel(PanelKind.ANALYSTS).lookup(id);
                choice.getSelectionModel().select(1);
                return ((Instrument) choice.getItems().get(1)).name();
            });
            await("every window knows", () -> name(PanelKind.ANALYSTS).equals("Analysten: " + chosen) && name(PanelKind.NEWS).equals("Nachrichten: " + chosen));
            assertFalse(onFx(() -> panel(PanelKind.ANALYSTS).lookup(id).isVisible()));
        } finally {
            desk.close();
        }
    }
}
