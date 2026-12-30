package demo.ui.fx;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView.Row;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Single trades in the running program: a click on one draws its price into the chart beside it, what is chosen is kept, and a
 * warrant leads to the trades of the share it follows.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TradesInTheProgramTest {
    @TempDir Path home;

    @Test void aTradeStandsInTheChartAndAWarrantLeadsToItsShare() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            desk.application().workspaces().execute(new WorkspaceCommand.CreatePerspective("Einzelwert", PerspectiveTemplates.VENUES_ID)).get(10, TimeUnit.SECONDS);
            FxWorkspace workspace = onFx(() -> desk.application().workspaces().active());
            Instrument share = desk.context().overview().search("Demo Industrie AG").getFirst();
            select(workspace, share, null);
            await("the trades", () -> onFx(() -> rows().size() > 20));
            assertTrue(onFx(() -> text("flow-pieces")).endsWith(" Stück"), () -> text("flow-pieces"));
            assertTrue(onFx(() -> text("trades-count")).contains(" Umsätze, "), () -> text("trades-count"));
            // An advisor reads the same trades without the window.
            String told = desk.call("venue_trades", Map.of("security", "Demo Industrie AG"));
            String all = onFx(() -> text("trades-count")).replace(" Umsätze, ", " Umsätze mit ");
            assertTrue(told.contains("\nUmsätze bei Demo Xetra.") && told.contains("\nHeute: " + all + " für "), told);
            assertTrue(told.contains("\nGroß heißt hier: ab ") && told.contains(" waren auffällig groß, "), told);

            onFx(() -> {
                control("trades-filter", MenuButton.class).orElseThrow().getItems().stream().filter(item -> "Ab 100 Stück".equals(item.getText())).findFirst().orElseThrow().fire();
                return null;
            });
            await("the larger ones alone", () -> onFx(() -> !rows().isEmpty() && rows().stream().allMatch(row -> row.size().intValue() >= 100)));
            assertTrue(onFx(() -> workspace.state().panels().stream().filter(panel -> panel.kind() == PanelKind.TIME_AND_SALES)
                    .anyMatch(panel -> panel.settings() instanceof PanelSettings.TimeAndSalesSettings kept && kept.filter().minimum().intValue() == 100)), "the choice is part of the workspace");

            PriceLines lines = desk.services().find(PriceLines.class).orElseThrow();
            Listing shown = onFx(() -> workspace.selection(WorkspaceState.DEFAULT_GROUP).orElseThrow().listing());
            Row row = onFx(() -> {
                table().getSelectionModel().select(1);
                return table().getSelectionModel().getSelectedItem();
            });
            assertTrue(lines.lines(share, shown).stream().anyMatch(line -> line.line().price().compareTo(row.price()) == 0 && line.line().label().startsWith("Umsatz ")));
            Thread.sleep(400);
            desk.shot("trades-program.png");

            // The issuer of a warrant tells nobody what it sells. The share it follows is one click away.
            Instrument warrant = desk.context().overview().search("Demo Discount-Call 1").getFirst();
            Listing issuer = desk.context().overview().listings(warrant).stream().filter(listing -> listing.venue().equals("Demo Emittent")).findFirst().orElseThrow();
            select(workspace, warrant, issuer);
            await("the issuer's price", () -> onFx(() -> text("trades-words").startsWith("Der Emittent stellt gerade Kurse")));
            assertTrue(lines.lines(share, shown).stream().noneMatch(line -> line.line().label().startsWith("Umsatz ")), "the mark leaves with the security");
            await("the way to the share", () -> onFx(() -> way() != null));
            desk.shot("trades-program-warrant.png");
            String silent = desk.call("venue_trades", Map.of("security", "DEMO01", "venue", "Emittent"));
            assertTrue(silent.contains("Was der Emittent verkauft, veröffentlicht er nicht.") && silent.endsWith("venue_trades mit security=DEMOA1 (Demo Industrie AG)."), silent);
            onFx(() -> {
                way().fire();
                return null;
            });
            await("a window of its own about the share", () -> onFx(() -> workspace.state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.TIME_AND_SALES && panel.group() == null
                    && workspace.selection(panel.selectionGroup()).filter(selection -> selection.instrument().id().equals(share.id())).isPresent())));
        }
    }

    private static void select(FxWorkspace workspace, Instrument instrument, Listing listing) throws Exception {
        workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, listing)).get(10, TimeUnit.SECONDS);
    }

    private static String text(String id) {
        return control(id, Label.class).map(Label::getText).orElse("");
    }

    @SuppressWarnings("unchecked") private static TableView<Row> table() {
        return control("trades", TableView.class).orElseThrow();
    }

    private static List<Row> rows() {
        return control("trades", TableView.class).map(found -> List.copyOf(table().getItems())).orElse(List.of());
    }

    /** The button in the middle of the window, or null while it is not there. */
    private static Button way() {
        Node words = control("trades-words", Label.class).orElse(null);
        for (Node step = words; step != null; step = step.getParent()) {
            for (Node found : step.lookupAll(".empty-action")) {
                if (found instanceof Button button && button.isVisible() && button.getText().equals("Umsätze von Demo Industrie zeigen")) return button;
            }
        }
        return null;
    }
}
