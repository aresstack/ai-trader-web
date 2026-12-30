package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceStatus;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import javafx.event.Event;
import javafx.geometry.Point2D;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.ContextMenuEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window of the data sources in the running demo: every provider with its state, and the click that helps really does. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DataSourcesWindowTest {
    @TempDir Path home;
    private DemoDesk program;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        if (program != null) program.close();
    }

    private void open(double width, double height) throws Exception {
        program = DemoDesk.open(home);
        onFx(() -> {
            program.stage().setX(0);
            program.stage().setY(0);
            program.stage().setWidth(width);
            program.stage().setHeight(height);
            return null;
        });
        program.run(WorkspaceCommand.OpenPanel.of(PanelKind.DATA_SOURCES));
        await("the list is there", () -> onFx(() -> DemoDesk.control("data-sources-table", TableView.class).filter(table -> !table.getItems().isEmpty()).isPresent()));
        Thread.sleep(700);
    }

    @SuppressWarnings("unchecked")
    private static TableView<DataSourcesPanel.Row> table() {
        return (TableView<DataSourcesPanel.Row>) DemoDesk.control("data-sources-table", TableView.class).orElseThrow();
    }

    private static DataSourcesPanel.Seen seen(String id) throws Exception {
        return onFx(() -> table().getItems().stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow().seen());
    }

    private static TableRow<?> row(String id) {
        return table().lookupAll(".table-row-cell").stream().filter(node -> node instanceof TableRow<?> row && row.isVisible()
                && row.getItem() instanceof DataSourcesPanel.Row source && source.id().equals(id)).<TableRow<?>>map(node -> (TableRow<?>) node).findFirst().orElseThrow();
    }

    private static void go(String id, String step) throws Exception {
        Hyperlink link = onFx(() -> {
            table().scrollTo(table().getItems().stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow());
            table().layout();
            return (Hyperlink) row(id).lookup(".source-step");
        });
        assertEquals(step, onFx(link::getText));
        // Not waited for: some of them open a dialog.
        javafx.application.Platform.runLater(link::fire);
    }

    private String title() throws Exception {
        return onFx(() -> program.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.DATA_SOURCES).findFirst().orElseThrow().panelId());
    }

    private List<MenuItem> menu(String id) throws Exception {
        return onFx(() -> {
            TableRow<?> row = row(id);
            Point2D at = row.localToScreen(60, 10);
            Event.fireEvent(row, new ContextMenuEvent(row, row, ContextMenuEvent.CONTEXT_MENU_REQUESTED, 60, 10, at.getX(), at.getY(), false, null));
            return List.copyOf(row.getContextMenu().getItems());
        });
    }

    private void looks(String name) throws Exception {
        for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                return null;
            });
            Thread.sleep(400);
            program.shot("data-sources-" + name + "-" + theme.name().toLowerCase() + ".png");
        }
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
    }

    @Test void everyProviderStandsThereWithItsStateAndTheWayOn() throws Exception {
        open(1920, 1040);
        DataSources sources = program.services().find(DataSources.class).orElseThrow();
        assertEquals(sources.all().stream().map(status -> status.source().id()).toList(), onFx(() -> table().getItems().stream().map(DataSourcesPanel.Row::id).toList()));
        assertTrue(seen("sec-filings").text().startsWith("liefert · "), seen("sec-filings").text());
        assertTrue(seen("feeds").text().contains("HTTP 403"), seen("feeds").text());
        assertEquals("Schlüssel eintragen", seen("finnhub").step().text());
        looks("wide");
        String read = program.call("view_read", Map.of("panel", title()));
        assertTrue(read.contains("GDELT") && read.contains("Schlüssel eintragen") && read.contains("liefert nicht"), read);

        // What the instructions of the school point at is there under these names.
        for (String target : List.of("Stand", "Nächster Schritt", "Zugänge und Schlüssel")) {
            assertEquals(Optional.empty(), Stagehand.get().missing("data_sources", target), target);
        }

        // Switched on from its row, it delivers, and the row stays where it is.
        go("marketaux", "Einschalten");
        await("it delivers", () -> seen("marketaux").state() == SourceStatus.State.DELIVERS);
        assertEquals(null, seen("marketaux").step());

        // The way to the key is the line of the settings in which it is entered.
        go("finnhub", "Schlüssel eintragen");
        await("the line is there", () -> onFx(() -> DemoDesk.control("access-finnhub-field", javafx.scene.Node.class).isPresent()));
        Thread.sleep(700);
        onFx(() -> {
            UiPreview.screen("data-sources-key.png");
            Window.getWindows().stream().filter(window -> window != program.stage() && window.isShowing()).toList().forEach(Window::hide);
            return null;
        });
    }

    @Test void whatIsAskedShowsItUntilTheAnswerIsThere() throws Exception {
        open(1366, 728);
        looks("small");
        DataSources sources = program.services().find(DataSources.class).orElseThrow();
        CountDownLatch answer = new CountDownLatch(1);
        sources.add(SourceCatalog.GDELT, null, () -> {
            try {
                answer.await();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
            sources.answered("gdelt", "Nachrichten", 12, Duration.ofSeconds(1));
        });
        sources.failed("gdelt", "Nachrichten", "GDELT ist nicht erreichbar.", null, Duration.ofSeconds(1));
        await("it fails", () -> seen("gdelt").state() == SourceStatus.State.FAILED);
        go("gdelt", "Erneut prüfen");
        await("it is being asked", () -> seen("gdelt").state() == SourceStatus.State.ASKING);
        await("its sign turns", () -> onFx(() -> row("gdelt").lookup(".source-sign") instanceof ProgressIndicator));
        MenuItem again = menu("gdelt").getFirst();
        assertEquals("Jetzt prüfen", again.getText());
        assertTrue(again.isDisable());
        Thread.sleep(300);
        onFx(() -> {
            UiPreview.screen("data-sources-menu.png");
            row("gdelt").getContextMenu().hide();
            return null;
        });
        answer.countDown();
        await("it has answered", () -> seen("gdelt").state() == SourceStatus.State.DELIVERS);
        assertEquals("liefert · Nachrichten 12", seen("gdelt").text());
        assertFalse(menu("gdelt").getFirst().isDisable());
        onFx(() -> {
            row("gdelt").getContextMenu().hide();
            return null;
        });
    }
}
