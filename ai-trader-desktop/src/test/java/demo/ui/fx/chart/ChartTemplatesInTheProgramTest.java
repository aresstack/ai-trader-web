package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.application.chart.template.ChartTemplate;
import com.aresstack.aitrader.application.chart.template.ChartTemplate.Part;
import com.aresstack.aitrader.application.chart.template.ChartTemplates;
import com.aresstack.aitrader.application.chart.template.ChartedKind;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.paint.Paint;
import javafx.scene.shape.Circle;
import javafx.stage.Popup;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** In the running program: how a chart looks is kept under a name and given to others, and every kind of security may start with its own. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartTemplatesInTheProgramTest {
    @TempDir Path home;

    @AfterEach void back() throws Exception {
        fx(() -> ThemeManager.get().preview(Theme.METAL));
    }

    @Test void aLookIsSavedAndGivenToAnotherSecurity() throws Exception {
        String saved;
        try (DemoDesk program = DemoDesk.open(home)) {
            String panel = open(program, "Demo Automobil");
            HistoricalChartView view = view(program, panel);
            program.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(10, 10, 1000, 520)));

            // The menu of the chart settings: what is there to begin with, and the one that fits.
            assertEquals(List.of("Standard", "Am selben Tag", "Einige Tage", "Einige Wochen", "Mehrere Monate"), onFx(() -> names(view)));
            assertEquals("Standard", onFx(() -> shown(view)));
            fx(() -> entry(view, "Einige Wochen").fire());
            assertEquals(StarterTemplates.all().get(2).settings(), onFx(view::settings));
            await("the chart keeps it", () -> settings(program, panel).equals(StarterTemplates.all().get(2).settings()));
            assertEquals("Einige Wochen", onFx(() -> shown(view)));

            // The user makes it their own and saves it, without the period.
            fx(() -> view.setPatternLines(35));
            assertEquals("", onFx(() -> shown(view)), "it is no longer the one that came with the program");
            program.run(new WorkspaceCommand.ConfigureChart(panel, null, null, null, ChartStyle.LINE, null));
            fx(() -> entry(view, "Als Vorlage speichern …").fire());
            Parent row = onFx(ChartTemplatesInTheProgramTest::row);
            fx(() -> {
                ((TextField) row.lookup("#chart-template-name")).setText("Meine Linie");
                ((CheckBox) row.lookup("#chart-template-part-time")).setSelected(false);
                program.shot("chart-template-save.png");
                ((Button) row.lookup("#chart-template-confirm")).fire();
            });
            ChartTemplate mine = templates(program).all().getLast();
            assertEquals("Meine Linie", mine.name());
            assertEquals(Set.of(Part.INDICATORS, Part.LOOK), mine.parts());
            assertEquals("Meine Linie", onFx(() -> shown(view)));
            assertEquals("Kerzen", onFx(() -> StarterTemplates.all().get(2).settings().style().toString()));
            saved = mine.id();

            // Another chart of another security takes it, its period stays.
            String other = open(program, "Demo Chemie");
            HistoricalChartView second = view(program, other);
            fx(() -> entry(second, "Meine Linie").fire());
            await("the other chart keeps it", () -> settings(program, other).style() == ChartStyle.LINE);
            assertEquals(ChartRange.TODAY, settings(program, other).range());
            assertEquals(mine.settings().overlays(), settings(program, other).overlays());
            assertEquals(35, settings(program, other).patternLines());

            // An advisor reads which one it is and chooses another.
            assertTrue(program.call("view_read", Map.of("panel", other)).contains("Vorlage"), () -> "the advisor hears of it");
            program.call("view_set", Map.of("panel", other, "setting", "Vorlage", "value", "Standard"));
            await("the standard again", () -> settings(program, other).equals(ChartSettings.defaults()));
        }
        try (DemoDesk again = DemoDesk.open(home)) {
            assertEquals("Meine Linie", templates(again).find(saved).orElseThrow().name(), "it is there after the next start");
        }
    }

    @Test void theRowAmongTheIndicatorsFollowsTheChart() throws Exception {
        try (DemoDesk program = DemoDesk.open(home)) {
            String panel = open(program, "Demo Automobil");
            HistoricalChartView view = view(program, panel);
            program.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(10, 10, 1000, 520)));
            fx(() -> ((ButtonBase) view.lookup("#chart-indicators")).fire());
            Parent row = onFx(ChartTemplatesInTheProgramTest::row);
            @SuppressWarnings("unchecked") ComboBox<ChartTemplate> choice = onFx(() -> (ComboBox<ChartTemplate>) row.lookup("#chart-template-choice"));
            assertEquals("Standard", onFx(() -> choice.getValue().name()));
            assertEquals("Heute, 1 Minute · Kerzen · Volumen", onFx(() -> contents(row)));

            fx(() -> choice.setValue(choice.getItems().get(1)));
            List<IndicatorSpec> wanted = StarterTemplates.all().getFirst().settings().overlays().stream().map(overlay -> IndicatorSpec.fromOverlay(overlay).orElseThrow()).toList();
            assertEquals(wanted, onFx(() -> view.indicators().stream().filter(spec -> spec.type() != com.aresstack.aitrader.analysis.indicator.IndicatorType.VOLUME).toList()));
            // The list of active indicators above the row shows them, one can be taken out there, and the row says so.
            List<ButtonBase> remove = onFx(() -> all(row.getParent(), ButtonBase.class).filter(button -> "Indikator entfernen".equals(tip(button))).toList());
            assertEquals(wanted.size() + 1, remove.size(), "with the volume");
            fx(() -> remove.getLast().fire());
            assertEquals("Der Chart weicht davon ab.", onFx(() -> contents(row)));
            assertEquals("Am selben Tag", onFx(() -> choice.getValue().name()), "it stays the one that is looked after");
            program.shot("chart-template-row.png");
            fx(() -> ThemeManager.get().preview(Theme.DARK));
            program.shot("chart-template-row-dark.png");

            fx(() -> item(row, "Mit diesem Chart überschreiben").fire());
            assertEquals(wanted.subList(0, 1).stream().map(IndicatorSpec::toOverlay).toList(), templates(program).all().getFirst().settings().overlays());
            fx(() -> item(row, "Umbenennen …").fire());
            fx(() -> {
                ((TextField) row.lookup("#chart-template-name")).setText("Eng");
                ((Button) row.lookup("#chart-template-confirm")).fire();
            });
            assertEquals("Eng", onFx(() -> choice.getValue().name()));
            fx(() -> item(row, "Duplizieren").fire());
            assertEquals("Eng (Kopie)", onFx(() -> choice.getValue().name()));
            fx(() -> item(row, "Löschen …").fire());
            assertEquals(6, templates(program).all().size() + 1, "it asks first");
            fx(() -> ((Button) row.lookup("#chart-template-confirm")).fire());
            assertEquals(List.of("Eng", "Einige Tage", "Einige Wochen", "Mehrere Monate"), templates(program).all().stream().map(ChartTemplate::name).toList());
            assertEquals("Eng", onFx(() -> choice.getValue().name()), "the chart still looks like that one");

            // One chosen in the menu of the chart settings is the one the row speaks of, and its lines have the colours of the chart.
            fx(() -> entry(view, "Mehrere Monate").fire());
            fx(() -> ((ButtonBase) view.lookup("#chart-indicators")).fire());
            assertEquals("Mehrere Monate", onFx(() -> choice.getValue().name()));
            assertNotEquals("Der Chart weicht davon ab.", onFx(() -> contents(row)));
            List<Paint> dots = onFx(() -> all(row.getParent(), Circle.class).map(Circle::getFill).toList());
            assertEquals(3, dots.size(), "the volume and two averages");
            assertEquals(3, Set.copyOf(dots).size(), "each in its own colour");
        }
    }

    @Test void everyKindOfSecurityMayStartWithItsOwn() throws Exception {
        try (DemoDesk program = DemoDesk.open(home)) {
            ChartTemplate months = templates(program).all().getLast();
            assertEquals("Mehrere Monate", months.name());
            String panel = program.run(WorkspaceCommand.OpenPanel.fresh(PanelKind.CHART));
            show(program, "DEMO-G");
            HistoricalChartView view = view(program, panel);
            await("the share", () -> onFx(() -> view.instrument() != null && view.instrument().name().contains("Automobil")));

            // Nothing is chosen for any kind: the look goes along to the index and back.
            program.run(new WorkspaceCommand.ConfigureChart(panel, null, ChartRange.THREE_MONTHS, null, null, null));
            show(program, "DEMO-IX");
            await("the index", () -> onFx(() -> view.instrument() != null && view.instrument().isIndex()));
            assertEquals(ChartRange.THREE_MONTHS, onFx(view::settings).range());

            // From here on indexes start with the template, by the switch in the menu of the index's own chart.
            fx(() -> entry(view, "Mehrere Monate").fire());
            fx(() -> {
                CheckMenuItem start = (CheckMenuItem) entry(view, "Vorgabe für Indizes");
                assertFalse(start.isSelected());
                start.setSelected(true);
                start.fire();
            });
            assertEquals(months, templates(program).startOf(ChartedKind.INDEX));
            fx(() -> assertTrue(((CheckMenuItem) entry(view, "Vorgabe für Indizes")).isSelected()));

            show(program, "DEMO-G");
            await("the share as it was", () -> onFx(view::settings).range() == ChartRange.THREE_MONTHS);
            show(program, "DEMO-IX");
            await("the index as it was", () -> onFx(view::settings).equals(months.settings()));

            // A new window of an index starts with it, one of a share as always.
            assertEquals(months.settings(), settings(program, program.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, program.instrument("DEMO-IX"), null))));
            assertEquals(ChartSettings.defaults(), settings(program, program.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, program.instrument("DEMO-C"), null))));

            // A warrant has a look of its own, although the chart shows the share behind it.
            templates(program).setStart(ChartedKind.PRODUCT, templates(program).all().get(1).id());
            show(program, "DEMO-G");
            await("the share again", () -> onFx(view::settings).range() == ChartRange.THREE_MONTHS);
            program.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, program.instrument("DEMO-OC1")));
            await("the warrant", () -> onFx(view::settings).equals(templates(program).all().get(1).settings()));
            await("with the share in the chart", () -> onFx(() -> view.instrument() != null && view.instrument().name().contains("Chemie")));
            assertEquals(AggregationPeriod.FIFTEEN_MINUTES, settings(program, panel).period());
            fx(() -> assertTrue(((CheckMenuItem) entry(view, "Vorgabe für Optionsscheine und Zertifikate")).isSelected()));
        }
    }

    // ── What the tests click ───────────────────────────────────

    private static String open(DemoDesk program, String name) throws Exception {
        return program.call("view_open", Map.of("kind", "chart", "instrument", name)).split(" ")[1];
    }

    private static void show(DemoDesk program, String name) throws Exception {
        program.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, program.instrument(name)));
    }

    private static ChartTemplates templates(DemoDesk program) {
        return program.context().chartTemplates();
    }

    /** The windows hear of a command a moment after it is carried out. */
    private static ChartSettings settings(DemoDesk program, String panel) throws Exception {
        await("the window " + panel, () -> onFx(() -> program.workspace().state().panel(panel).isPresent()));
        return onFx(() -> (ChartSettings) program.workspace().state().panel(panel).orElseThrow().settings());
    }

    private static List<MenuItem> menu(HistoricalChartView view) {
        ((ButtonBase) view.lookup("#chart-settings")).fire();
        ContextMenu menu = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).filter(Window::isShowing).findFirst().orElseThrow();
        Menu entry = (Menu) menu.getItems().stream().filter(item -> "chart-template-menu".equals(item.getId())).findFirst().orElseThrow();
        menu.hide();
        return List.copyOf(entry.getItems());
    }

    private static MenuItem entry(HistoricalChartView view, String name) {
        return menu(view).stream().filter(item -> name.equals(item.getText())).findFirst().orElseThrow();
    }

    private static List<String> names(HistoricalChartView view) {
        return menu(view).stream().filter(RadioMenuItem.class::isInstance).map(MenuItem::getText).toList();
    }

    private static String shown(HistoricalChartView view) {
        return menu(view).stream().filter(item -> item instanceof RadioMenuItem radio && radio.isSelected()).map(MenuItem::getText).findFirst().orElse("");
    }

    private static MenuItem item(Parent row, String name) {
        ((ButtonBase) row.lookup("#chart-template-more")).fire();
        ContextMenu menu = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).filter(Window::isShowing).findFirst().orElseThrow();
        menu.hide();
        return menu.getItems().stream().filter(item -> name.equals(item.getText())).findFirst().orElseThrow();
    }

    private static Parent row() {
        return Window.getWindows().stream().filter(window -> window instanceof Popup && window.isShowing())
                .map(window -> window.getScene().getRoot().lookup("#chart-templates")).filter(Objects::nonNull).map(Parent.class::cast).findFirst().orElseThrow();
    }

    private static String contents(Parent row) {
        return ((Label) row.lookup("#chart-template-contents")).getText();
    }

    private static String tip(ButtonBase button) {
        return button.getTooltip() == null ? "" : button.getTooltip().getText();
    }

    private static HistoricalChartView view(DemoDesk program, String panel) throws Exception {
        return onFx(() -> all(program.stage().getScene().getRoot(), PanelHost.class).map(host -> host.widget(panel)).filter(Objects::nonNull)
                .flatMap(window -> all(window, HistoricalChartView.class)).findFirst().orElseThrow());
    }

    private static <T extends Node> Stream<T> all(Parent root, Class<T> kind) {
        return root.getChildrenUnmodifiable().stream().flatMap(child -> kind.isInstance(child) ? Stream.of(kind.cast(child))
                : child instanceof Parent parent ? all(parent, kind) : Stream.empty());
    }

    private interface Step {
        void run() throws Exception;
    }

    private static void fx(Step step) throws Exception {
        onFx((Callable<Void>) () -> {
            step.run();
            return null;
        });
    }
}
