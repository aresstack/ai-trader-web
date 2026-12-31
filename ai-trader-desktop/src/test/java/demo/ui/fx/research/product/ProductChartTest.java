package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.InstrumentActions.Target;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.stage.Popup;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** From a product to the share behind it and back, in the running program, with the marks of the product in the share's chart. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductChartTest {
    @TempDir Path home;

    private DemoDesk desk;
    private String window;

    private FxWorkspace workspace() {
        return desk.services().find(ActiveDesk.class).orElseThrow().get();
    }

    /** What the chart window is about. */
    private String shown() throws Exception {
        return onFx(() -> workspace().state().selectionOf(window).map(selection -> selection.instrument().id()).orElse(""));
    }

    private Node panel() {
        return panel(window);
    }

    private Node panel(String id) {
        return desk.stage().getScene().lookup("#instrument-panel-" + id);
    }

    private static CandleChart chart(Node node) {
        if (node instanceof CandleChart chart) return chart;
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) {
            CandleChart found = chart(child);
            if (found != null) return found;
        }
        return null;
    }

    private List<String> lines() throws Exception {
        return lines(window);
    }

    private List<String> lines(String id) throws Exception {
        return onFx(() -> chart(panel(id)).priceLines().stream().map(PriceLines.Shown::line).map(PriceLines.Line::label).toList());
    }

    private List<MenuItem> menu(Instrument instrument) {
        return desk.services().find(InstrumentActions.class).orElseThrow().items(new Target(instrument, null, null, PanelKind.CHART, chart(panel())));
    }

    private static MenuItem entry(List<? extends MenuItem> items, String start) {
        return items.stream().filter(item -> item.getText() != null && item.getText().startsWith(start)).findFirst()
                .orElseThrow(() -> new AssertionError(start + " is missing in " + items.stream().map(MenuItem::getText).toList()));
    }

    private void click(Instrument instrument, String... path) throws Exception {
        onFx(() -> {
            MenuItem item = entry(menu(instrument), path[0]);
            for (int k = 1; k < path.length; k++) item = entry(((Menu) item).getItems(), path[k]);
            if (item instanceof CheckMenuItem check) check.setSelected(!check.isSelected());
            item.fire();
            return null;
        });
    }

    private static HistoricalChartView view(Node node) {
        for (Node parent = chart(node); parent != null; parent = parent.getParent()) if (parent instanceof HistoricalChartView view) return view;
        return null;
    }

    private List<String> venues() throws Exception {
        return onFx(() -> view(panel()).venueItems().stream().map(MenuItem::getText).toList());
    }

    /** What was chosen is what the chart shows, with the venues of the warrant and its issuer among them; those of the share only after a click. */
    @Test void aChartBeginsWithTheWarrantAtItsIssuer() throws Exception {
        desk = DemoDesk.open(home);
        try {
            Instrument held = desk.context().trading().data().instrument(new InstrumentRef("DEMO-DC1", "", "", "")).orElseThrow();
            window = workspace().execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, held, null)).get(60, TimeUnit.SECONDS).reference();
            await("the venues of the warrant", () -> onFx(() -> panel() != null && chart(panel()) != null && view(panel()).listing() != null) && venues().size() > 1);
            assertEquals("DEMO-DC1", onFx(() -> view(panel()).listing().instrumentId()));
            assertEquals("DEMO-LT", onFx(() -> view(panel()).listing().exchangeId()), "the issuer quotes it");
            List<String> own = venues();
            assertTrue(own.stream().anyMatch(line -> line.contains("DEMO-LT")), own.toString());
            assertTrue(own.stream().noneMatch(line -> line.startsWith("Börsen von")), own.toString());

            onFx(() -> {
                ((javafx.scene.control.Button) desk.stage().getScene().lookup("#product-swap-" + window)).fire();
                return null;
            });
            await("the share", () -> onFx(() -> view(panel()).listing() != null && view(panel()).listing().instrumentId().equals("DEMO-A")) && venues().size() > 2);
            assertEquals("Börsen von Demo Industrie AG", venues().getFirst());
            assertTrue(onFx(() -> view(panel()).venueItems().getFirst().isDisable()));
        } finally {
            desk.close();
        }
    }

    @Test void theProductStandsInTheChartOfItsShare() throws Exception {
        desk = DemoDesk.open(home);
        try {
            Instrument share = desk.instrument("DEMO-A");
            Instrument held = desk.context().trading().data().instrument(new InstrumentRef("DEMO-DC1", "", "", "")).orElseThrow();
            window = workspace().execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, held, null)).get(60, TimeUnit.SECONDS).reference();
            await("the chart window", () -> onFx(() -> panel() != null && chart(panel()) != null));
            await("the underlying", () -> onFx(() -> menu(held).getFirst().getText().startsWith("Zur Aktie")));
            assertEquals("Zur Aktie Demo Industrie AG", onFx(() -> menu(held).getFirst().getText()));

            // In its window the share has the marks of this product alone.
            workspace().execute(WorkspaceCommand.ConfigureChart.productPrices(window, true)).get(60, TimeUnit.SECONDS);
            await("its own prices", () -> lines().stream().noneMatch(line -> line.contains("Basispreis")));
            click(held, "Zur Aktie");
            await("the marks", () -> lines().contains("Gewinnschwelle am 19.06."));
            assertTrue(lines().containsAll(List.of("Basispreis", "Höchstbetrag")), lines().toString());
            assertTrue(lines().stream().noneMatch(line -> line.startsWith("DEMO0")), lines().toString());
            assertEquals("DEMO-DC1", shown(), "the window still belongs to the product");

            // Another one joins it with a tick; then each says whose mark it is.
            click(share, "Marken im Chart", "Turbo Long");
            await("both", () -> lines().contains("DEMO01: Gewinnschwelle am 19.06.") && lines().contains("DEMO04: Gewinnschwelle"));
            assertTrue(lines().containsAll(List.of("DEMO01: Basispreis", "DEMO01: Höchstbetrag", "DEMO04: Knock-out")), lines().toString());
            for (Theme theme : List.of(Theme.METAL, Theme.DARK)) onFx(() -> {
                ThemeManager.get().preview(theme);
                desk.stage().getScene().getRoot().applyCss();
                desk.stage().getScene().getRoot().layout();
                UiPreview.write(panel(), "product-chart-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
                return null;
            });

            click(share, "Marken im Chart", "Turbo Long");
            await("the only one needs no number", () -> lines().contains("Basispreis") && lines().stream().noneMatch(line -> line.contains("Knock-out")));
            assertTrue(onFx(() -> !((CheckMenuItem) entry(((Menu) entry(menu(share), "Marken im Chart")).getItems(), "Turbo Long")).isSelected()));

            // And back.
            click(share, "Deine Scheine", "Discount-Call 78,00 €, bis 19.06.2026 (DEMO01)");
            await("the product again", () -> lines().stream().noneMatch(line -> line.contains("Basispreis")));
            assertEquals("DEMO-DC1", shown());

            // In a list it is chosen like a row, for all windows that follow.
            onFx(() -> {
                Target row = new Target(held, null, null, PanelKind.WATCHLIST, desk.stage().getScene().getRoot());
                entry(desk.services().find(InstrumentActions.class).orElseThrow().items(row), "Zur Aktie").fire();
                return null;
            });
            await("the share everywhere", () -> onFx(() -> workspace().selection(WorkspaceState.DEFAULT_GROUP).orElseThrow().instrument().id().equals("DEMO-A")));
            assertEquals("DEMO-DC1", shown(), "a window with a security of its own keeps it");
            // The window of the share shows whatever the depot holds, told apart by its number.
            String other = onFx(() -> workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).map(PanelState::panelId)
                    .filter(id -> !id.equals(window)).findFirst().orElseThrow());
            await("all of them", () -> lines(other).containsAll(List.of("DEMO01: Basispreis", "DEMO01: Gewinnschwelle am 19.06.", "DEMO04: Knock-out")));

            theCardTellsHowItStands(held);
            click(share, "Marken im Chart", "Turbo Long");
        } finally {
            desk.close();
        }
        assertTrue(Files.readString(home.resolve("research/product/settings.json")).contains("DEMO04"), "remembered for the next start");
    }

    private void theCardTellsHowItStands(Instrument held) throws Exception {
        onFx(() -> {
            InstrumentActions.show(desk.services(), new Target(held, null, null, PanelKind.CHART, chart(panel())), desk.stage().getX() + 300, desk.stage().getY() + 200);
            return null;
        });
        onFx(() -> {
            ContextMenu menu = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).findFirst().orElseThrow();
            entry(menu.getItems(), "Lage des Scheins").fire();
            menu.hide();
            return null;
        });
        await("the card", () -> onFx(() -> card() != null && card().situation() != null && card().situation().gap().isEmpty()));
        onFx(() -> {
            assertTrue(((Label) card().lookup("#product-sentence")).getText().startsWith("Die Aktie darf bis 19.\u00a0Juni"));
            UiPreview.write(card(), "product-card.png");
            card().getScene().getWindow().hide();
            return null;
        });
        assertNull(onFx(ProductChartTest::card));
    }

    private static ProductView card() {
        return Window.getWindows().stream().filter(window -> window instanceof Popup popup && !popup.getContent().isEmpty() && popup.getContent().getFirst() instanceof ProductView)
                .map(window -> (ProductView) ((Popup) window).getContent().getFirst()).findFirst().orElse(null);
    }
}
