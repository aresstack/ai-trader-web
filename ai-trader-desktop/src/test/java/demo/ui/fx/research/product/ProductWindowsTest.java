package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.ui.WindowTitle;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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

    private static CandleChart chart(Node node) {
        if (node instanceof CandleChart chart) return chart;
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) {
            CandleChart found = chart(child);
            if (found != null) return found;
        }
        return null;
    }

    /** The marks of the warrant, which belong to the prices of the share. */
    private boolean marked() throws Exception {
        return marked("Basispreis");
    }

    private boolean marked(String text) throws Exception {
        return onFx(() -> chart(panel(PanelKind.CHART)).priceLines().stream().map(PriceLines.Shown::line).map(PriceLines.Line::label).anyMatch(label -> label.contains(text)));
    }

    /** Where the chart draws the strikes and the most a warrant is worth, from below. */
    private List<String> strikes() throws Exception {
        return onFx(() -> chart(panel(PanelKind.CHART)).priceLines().stream().map(PriceLines.Shown::line).filter(line -> line.kind() == PriceLines.Kind.STRIKE)
                .map(PriceLines.Line::price).sorted().map(BigDecimal::toPlainString).toList());
    }

    /** What an advisor reads in the window. */
    private String read(PanelKind kind) throws Exception {
        return desk.call("view_read", Map.of("panel", windows.get(kind)));
    }

    private void size(double width, double height) throws Exception {
        onFx(() -> {
            desk.stage().setWidth(width);
            desk.stage().setHeight(height);
            return null;
        });
    }

    private void open(PanelKind... kinds) throws Exception {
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
            desk.shot(name + "-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
        }
    }

    @Test void aWarrantBringsTheShareBehindIt() throws Exception {
        desk = DemoDesk.open(home);
        try {
            size(1920, 1080);
            open(PanelKind.CHART, PanelKind.QUOTE, PanelKind.NEWS, PanelKind.ANALYSTS, PanelKind.COMPANY, PanelKind.FUNDAMENTAL_CHART, PanelKind.INSIDER_TRADES);
            click(desk.instrument("DEMO-OC1"));
            for (PanelKind kind : windows.keySet()) {
                String label = kind.window().label();
                boolean own = kind == PanelKind.QUOTE || kind == PanelKind.CHART;
                await(kind + " shows it", () -> name(kind).equals(own ? label : label + ": Demo Chemie AG"));
                assertEquals("DEMO06", code(kind), "the window still belongs to the warrant");
            }
            String why = onFx(() -> title(PanelKind.ANALYSTS).name().getTooltip().getText());
            assertTrue(why.matches("Demo Chemie AG, Basiswert von Call .* \\(DEMO06\\)"), why);
            assertNull(onFx(() -> title(PanelKind.QUOTE).name().getTooltip()));
            await("the ratings of the share", () -> desk.call("view_read", Map.of("panel", windows.get(PanelKind.ANALYSTS))).contains("Musterbank"));
            assertTrue(desk.call("view_read", Map.of("panel", windows.get(PanelKind.NEWS))).contains("Nachrichten: Demo Chemie AG"), "an advisor reads it too");
            // The chart begins with the warrant that was chosen; its button leads to the share with the marks.
            assertFalse(marked());
            desk.call("view_press", Map.of("panel", windows.get(PanelKind.CHART), "button", "Kurs der Aktie zeigen"));
            await("the marks of the warrant", () -> name(PanelKind.CHART).equals("Chart: Demo Chemie AG") && marked());
            assertTrue(desk.call("view_list", Map.of()).contains("Unternehmen, Reiter Analysten · Demo Call (zeigt Demo Chemie AG)"), desk.call("view_list", Map.of()));
            both("product-windows");

            // Now the button names the share and leads back to the prices of the warrant.
            assertEquals("DMC", onFx(() -> swap().getText()));
            assertTrue(desk.call("view_read", Map.of("panel", windows.get(PanelKind.CHART))).contains("Kurs des Scheins zeigen"), "an advisor knows what the button is for");
            desk.call("view_press", Map.of("panel", windows.get(PanelKind.CHART), "button", "Kurs des Scheins zeigen"));
            await("the prices of the warrant", () -> name(PanelKind.CHART).equals("Chart") && !marked());
            onFx(() -> {
                assertEquals("", swap().getText());
                assertEquals("Kurs der Aktie zeigen", swap().getTooltip().getText());
                return null;
            });
            assertEquals("DEMO06", code(PanelKind.CHART));
            desk.shot("product-windows-own.png");
        } finally {
            desk.close();
        }

        // It stays that way until the user changes it back.
        desk = DemoDesk.open(home, "2026-03-02T13:00:00Z");
        try {
            // The windows opened above, not those the perspective brings along.
            windows.replaceAll((kind, before) -> desk.workspace().state().panels().stream().filter(panel -> panel.shows(kind))
                    .reduce((earlier, later) -> later).orElseThrow().panelId());
            await("the ratings of the share again", () -> name(PanelKind.ANALYSTS).equals("Unternehmen: Demo Chemie AG"));
            await("the prices of the warrant again", () -> onFx(() -> swap().isVisible() && !swap().isDisabled()));
            assertEquals("Chart", name(PanelKind.CHART));
            onFx(() -> {
                swap().fire();
                return null;
            });
            await("the share", () -> name(PanelKind.CHART).equals("Chart: Demo Chemie AG") && marked());

            // Another venue of the share is no other instrument for the window.
            assertEquals("Börsen von Demo Chemie AG", items().getFirst().getText(), "nobody takes them for venues of the warrant");
            String venue = otherVenue();
            await("the venue is taken", () -> venue.equals(chosenVenue()));
            assertEquals("DEMO06", code(PanelKind.CHART));
            assertEquals("Chart: Demo Chemie AG", name(PanelKind.CHART));

            // A share needs none of this.
            click(desk.instrument("DEMO-A"));
            for (PanelKind kind : windows.keySet()) await(kind + " is plain again", () -> name(kind).equals(kind.window().label()));
            assertFalse(onFx(() -> swap().isVisible()));
        } finally {
            desk.close();
        }
    }

    /** Chooses a venue in the settings of the chart that is not the one it shows; its name. */
    private String otherVenue() throws Exception {
        MenuItem other = venues().stream().filter(item -> !((RadioMenuItem) item).isSelected()).findFirst().orElseThrow();
        return onFx(() -> {
            other.fire();
            return other.getText();
        });
    }

    private String chosenVenue() throws Exception {
        return venues().stream().filter(item -> ((RadioMenuItem) item).isSelected()).map(MenuItem::getText).findFirst().orElse("");
    }

    private List<MenuItem> venues() throws Exception {
        return items().stream().filter(RadioMenuItem.class::isInstance).toList();
    }

    /** The chart shows the share from now on, as with its button. */
    private void toShare() throws Exception {
        desk.run(WorkspaceCommand.ConfigureChart.productPrices(windows.get(PanelKind.CHART), false));
    }

    private List<MenuItem> items() throws Exception {
        return onFx(() -> {
            ((Button) panel(PanelKind.CHART).lookup("#chart-settings")).fire();
            ContextMenu menu = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).findFirst().orElseThrow();
            List<MenuItem> items = List.copyOf(((Menu) menu.getItems().stream().filter(item -> "Handelsplatz".equals(item.getText())).findFirst().orElseThrow()).getItems());
            menu.hide();
            return items;
        });
    }

    @Test void aSecondWarrantOnTheShareChangesOnlyTheMarks() throws Exception {
        desk = DemoDesk.open(home);
        try {
            size(1920, 1080);
            // In the perspective of the start this window is high enough for the line about time and movement.
            windows.put(PanelKind.QUOTE, onFx(() -> desk.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.QUOTE).findFirst().orElseThrow().panelId()));
            click(desk.instrument("DEMO-DC1"));
            await("the time and the movement it needs, below its price", () -> need().startsWith("Die Aktie darf bis 19. Juni noch "));
            click(desk.instrument("DEMO-A"));
            await("a share needs nothing", () -> need().isEmpty());

            open(PanelKind.CHART, PanelKind.ANALYSTS);
            toShare();
            click(desk.instrument("DEMO-DC1"));
            await("the marks of the one held", () -> strikes().equals(List.of("78.00", "110.00")));
            await("ratings, which are found by the ISIN of the share", () -> read(PanelKind.ANALYSTS).contains("Musterbank"));
            click(desk.instrument("DEMO-DC2"));
            await("the marks of the one looked at and of no other", () -> strikes().equals(List.of("95.00", "110.00")));
            assertFalse(marked("DEMO0"), "one alone needs no number");
            assertEquals("Chart: Demo Industrie AG", name(PanelKind.CHART));

            // The multi-timeframe view in the same window has the prices of the share too.
            desk.run(new WorkspaceCommand.ConfigureChart(windows.get(PanelKind.CHART), null, null, null, null, null, null, true));
            await("the times compared", this::compared);
            both("product-windows-analysis");
            click(desk.instrument("DEMO-OC1"));
            await("the other share", () -> name(PanelKind.CHART).equals("Chart: Demo Chemie AG"));
            await("its times compared", this::compared);
        } finally {
            desk.close();
        }
    }

    /** What the quote window says about the time and the movement the warrant still needs. */
    private String need() throws Exception {
        return onFx(() -> panel(PanelKind.QUOTE).lookup("#product-sentence") instanceof Labeled sentence && Ui.inSight(sentence)
                ? sentence.getText().replace('\u00a0', ' ') : "");
    }

    private boolean compared() throws Exception {
        return read(PanelKind.CHART).matches("(?s).*Zeiträume im Vergleich.*1 Jahr: [+-]\\d.*");
    }

    @Test void whereSeveralSharesFitTheUserIsAskedOnce() throws Exception {
        desk = DemoDesk.open(home);
        try {
            size(1366, 768);
            open(PanelKind.ANALYSTS, PanelKind.NEWS);
            click(desk.instrument("DEMO-DC5"));
            String id = "#underlying-" + windows.get(PanelKind.ANALYSTS) + "-choice";
            await("the question", () -> onFx(() -> panel(PanelKind.ANALYSTS).lookup(id) instanceof ComboBox<?> choice && choice.isVisible() && choice.getItems().size() == 2));
            onFx(() -> {
                Node asks = panel(PanelKind.ANALYSTS).lookup("#instrument-empty-" + windows.get(PanelKind.ANALYSTS));
                assertTrue(asks.isVisible());
                assertTrue(((Parent) asks).getChildrenUnmodifiable().stream().filter(Labeled.class::isInstance).map(Labeled.class::cast)
                        .anyMatch(label -> label.isVisible() && label.getText().equals("Worauf bezieht sich der Schein?")));
                return null;
            });
            both("product-windows-question");
            String chosen = onFx(() -> {
                ComboBox<?> choice = (ComboBox<?>) panel(PanelKind.ANALYSTS).lookup(id);
                choice.getSelectionModel().select(1);
                return ((Instrument) choice.getItems().get(1)).name();
            });
            await("every window knows", () -> name(PanelKind.ANALYSTS).equals("Unternehmen: " + chosen) && name(PanelKind.NEWS).equals("Nachrichten: " + chosen));
            assertFalse(onFx(() -> panel(PanelKind.ANALYSTS).lookup(id).isVisible()));

            // On a small screen, with a window of the side column as well.
            open(PanelKind.CHART);
            toShare();
            click(desk.instrument("DEMO-OC1"));
            await("the share", () -> name(PanelKind.CHART).equals("Chart: Demo Chemie AG") && marked());
            both("product-windows-small");
        } finally {
            desk.close();
        }

        // Before the login the chart comes back with the share as well, not empty and not with the warrant.
        List<String> seen = new ArrayList<>();
        desk = DemoDesk.open(home, "2026-03-02T13:00:00Z", started -> {
            desk = started;
            chartsOfTheLastTime().forEach(id -> {
                windows.put(PanelKind.CHART, id);
                CandleChart chart = chart(panel(PanelKind.CHART));
                seen.add(title(PanelKind.CHART).name().getText() + ", " + swap().getText() + ", " + chart.visibleCandles().isEmpty() + ", "
                        + panel(PanelKind.CHART).lookup("#instrument-empty-" + id).isVisible());
            });
        });
        try {
            assertFalse(seen.isEmpty());
            assertEquals(Set.of("Chart: Demo Chemie AG, DMC, false, false"), Set.copyOf(seen));
            await("and stays so", () -> name(PanelKind.CHART).equals("Chart: Demo Chemie AG") && marked());
        } finally {
            desk.close();
        }
    }

    private List<String> chartsOfTheLastTime() {
        return desk.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART && panel.showsUnderlying()).map(PanelState::panelId).toList();
    }
}
