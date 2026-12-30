package demo.ui.fx;

import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.workspace.PanelGroup;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.UndoHistory;
import demo.ui.fx.research.ResearchPanels;
import demo.ui.fx.settings.SettingsPage;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The search in the title bar opens windows, runs commands and explains terms, in the assembled application. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProgramInTheSearchTest {
    @TempDir Path home;
    private DemoDesk desk;
    private FxPerspectives perspectives;
    private ProgramSearch program;

    @BeforeEach void start() throws Exception {
        desk = DemoDesk.open(home);
        perspectives = desk.application().workspaces();
        program = desk.services().find(ProgramSearch.class).orElseThrow();
        // The lessons are read beside the start of the program.
        await("the glossary is there", () -> !program.find("theta").isEmpty());
    }

    @AfterEach void stop() throws Exception {
        desk.close();
    }

    @Test void whatIsTypedAndEnteredHappens() throws Exception {
        assertTrue(onFx(() -> perspectives.active().state().panelOfKind(PanelKind.WHITEBOARD).isEmpty()));
        assertEquals("Whiteboard | Fenster", search("whiteboard").getFirst());
        enter();
        await("the whiteboard opens", () -> onFx(() -> perspectives.active().state().panelOfKind(PanelKind.WHITEBOARD).isPresent()));

        assertEquals("Fenster anordnen: Raster | Befehl", search("fenster raster").getFirst());
        enter();
        await("the windows stand in a grid", () -> onFx(() -> perspectives.history().newest().map(UndoHistory.Step::what).orElse("").contains("ordnet")));

        assertEquals("Analyse | Perspektive", search("analyse").getFirst());
        enter();
        await("the perspective changes", () -> onFx(() -> perspectives.activeId().equals("analysis")));

        assertEquals("Theta | Begriff", search("theta").getFirst());
        enter();
        await("the glossary opens", () -> onFx(() -> desk.stage().getScene().getRoot().lookupAll(".label").stream()
                .anyMatch(node -> node instanceof Label label && "Theta".equals(label.getText()) && node.isVisible())));
        desk.shot("search-term.png");
    }

    @Test void aSettingOpensItsPage() throws Exception {
        assertEquals("Tastenkombinationen | Einstellung", search("tastenkürzel").getFirst());
        // The settings wait for their end.
        Platform.runLater(this::pressEnter);
        await("the settings open", () -> onFx(() -> settings().isPresent()));
        assertEquals("Tastenkombinationen", onFx(() ->
                ((SettingsPage) ((ListView<?>) settings().orElseThrow().lookup(".settings-nav")).getSelectionModel().getSelectedItem()).title()));
        onFx(() -> {
            settings().orElseThrow().getScene().getWindow().hide();
            return null;
        });
    }

    /** Whatever the menu opens is found by its name, and no two entries of one kind are called the same. */
    @Test void everyWindowIsFoundByItsName() throws Exception {
        onFx(() -> {
            for (PanelGroup group : PanelGroup.values()) {
                for (PanelKind kind : group.kinds()) {
                    if (!ResearchPanels.offered(desk.context(), kind)) continue;
                    ProgramEntry first = program.find(kind.label()).getFirst().entry();
                    assertEquals("Fenster " + kind.label(), first.kind() + " " + first.title());
                }
            }
            return null;
        });
    }

    private Optional<DialogPane> settings() {
        return Window.getWindows().stream().filter(window -> window.isShowing() && window.getScene().getRoot() instanceof DialogPane)
                .map(window -> (DialogPane) window.getScene().getRoot()).filter(pane -> pane.getStyleClass().contains("settings-window")).findFirst();
    }

    /** Types into the search and gives back what it lists, each with what it is. */
    private List<String> search(String text) throws Exception {
        onFx(() -> {
            field().requestFocus();
            field().setText(text);
            return null;
        });
        await(text + " is found", () -> onFx(() -> !rows().isEmpty() && !status().equals("Suche läuft …")));
        return onFx(this::rows);
    }

    private void enter() throws Exception {
        onFx(() -> {
            pressEnter();
            return null;
        });
    }

    private void pressEnter() {
        Event.fireEvent(field(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
    }

    private TextField field() {
        return (TextField) desk.stage().getScene().lookup("#global-search");
    }

    private Optional<Parent> popup() {
        return Window.getWindows().stream().filter(Window::isShowing).map(window -> window.getScene().getRoot().lookup(".search-popup"))
                .filter(Parent.class::isInstance).map(Parent.class::cast).findFirst();
    }

    private String status() {
        return popup().map(popup -> ((Label) popup.lookup(".caption")).getText()).orElse("");
    }

    private List<String> rows() {
        return popup().stream().flatMap(popup -> popup.lookupAll(".search-hit").stream()).map(node -> (ListCell<?>) node)
                .filter(cell -> !cell.isEmpty()).sorted(Comparator.comparingInt(ListCell::getIndex)).map(cell -> {
                    Node kind = cell.lookup(".search-hit-kind");
                    return ((Label) cell.lookupAll(".label").stream().filter(label -> label.getStyleClass().size() == 1).findFirst().orElseThrow()).getText()
                            + (kind == null ? "" : " | " + ((Label) kind).getText());
                }).toList();
    }
}
