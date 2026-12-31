package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.practice.PracticeDesk;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A security offers the same in every list: practise, set an alarm, plan, watch, ask. Each window keeps what only it can do. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CommonMenuTest {
    @TempDir Path home;

    @Test void depotOrdersAndSearchOfferWhatEverySecurityOffers() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            onFx(() -> {
                practice.choose(practice.broker().ownAccounts().getFirst());
                return null;
            });
            desk.run(new WorkspaceCommand.ActivatePerspective("portfolio"));
            check("portfolio-positions", List.of("Im neuen Chart zeigen", "Nachrichten anzeigen", "—", "Order vorbereiten", "Verkauf vorbereiten (Positionsmenge)"),
                    List.of("Kennung kopieren"));

            desk.run(new WorkspaceCommand.ShowTool(PanelKind.ORDERS.id(), true));
            check("own-orders-table", List.of("Wertpapier auswählen", "Ändern…", "Streichen…"), List.of());

            desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.SEARCH, true));
            await("the search is there", () -> onFx(() -> control("search-query", TextField.class).isPresent()));
            onFx(() -> {
                control("search-query", TextField.class).orElseThrow().setText("Demo Chemie");
                control("search-query", TextField.class).orElseThrow().fireEvent(new javafx.event.ActionEvent());
                return null;
            });
            check("search-results", List.of("Chart öffnen"), List.of("Kennung kopieren", "Details kopieren"));
        }
    }

    /** Opens the menu of the first row twice, as the entries are put in anew each time. */
    private static void check(String table, List<String> before, List<String> after) throws Exception {
        await(table + " shows a row", () -> onFx(() -> row(table) != null));
        for (int opening = 0; opening < 2; opening++) {
            List<String> texts = onFx(() -> {
                TableRow<?> row = row(table);
                row.getContextMenu().show(row, 0, 0);
                List<String> shown = row.getContextMenu().getItems().stream().filter(MenuItem::isVisible)
                        .map(item -> item instanceof SeparatorMenuItem ? "—" : item.getText()).toList();
                row.getContextMenu().hide();
                return shown;
            });
            assertEquals(before, texts.subList(0, before.size()), texts::toString);
            assertEquals(after, texts.subList(texts.size() - after.size(), texts.size()), texts::toString);
            for (String common : List.of("Order", "Optionsscheine", "Im Übungskonto kaufen", "Alarm …", "Handelsplan", "Im Forschungslabor fragen", "Berater fragen")) {
                assertEquals(1, texts.stream().filter(text -> text.contains(common)).count(), common + " in " + table + ": " + texts);
            }
            if (table.equals("portfolio-positions")) assertTrue(texts.contains("Position überwachen"), texts::toString);
            List<String> named = texts.stream().filter(text -> !text.equals("—")).toList();
            assertEquals(named.stream().distinct().toList(), named, "nothing twice");
            for (int at = 0; at < texts.size(); at++) {
                boolean divider = texts.get(at).equals("—");
                assertFalse(divider && (at == 0 || at == texts.size() - 1 || texts.get(at - 1).equals("—")), texts::toString);
            }
            assertTrue(texts.size() > before.size() + after.size());
        }
    }

    private static TableRow<?> row(String table) {
        return control(table, TableView.class).map(found -> found.lookupAll(".table-row-cell").stream().map(node -> (TableRow<?>) node)
                .filter(row -> !row.isEmpty() && row.getContextMenu() != null).findFirst().orElse(null)).orElse(null);
    }
}
