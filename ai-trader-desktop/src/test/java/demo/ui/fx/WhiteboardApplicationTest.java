package demo.ui.fx;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.whiteboard.BoardElement;
import com.aresstack.aitrader.application.whiteboard.Whiteboard;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.whiteboard.WhiteboardDesk;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The whiteboard in the assembled application in demo mode: a table of an advisor's answer becomes a picture and
 * the window opens by itself, an advisor draws with SVG and frames one of its elements, and the user draws,
 * moves, deletes and undoes with the mouse, on the same sheet, without the advisor touching the user's part.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WhiteboardApplicationTest {
    private static final List<List<String>> TABLE = List.of(List.of("Faktor", "Spricht für den DAX", "Spricht dagegen"),
            List.of("Zinsen", "Kredite billiger, Aktien attraktiver", "Inflation kann Zinsen wieder hochtreiben"),
            List.of("Gewinne", "Exportfirmen verdienen im Ausland gut", "Enttäuschende Quartalszahlen"),
            List.of("Energie", "Günstigere Energie entlastet die Industrie", "Preise bleiben schwankend"),
            List.of("Handel", "Ruhiger Welthandel hilft den Exporteuren", "Neue Zölle"));

    /** What a model may send: a whole document in its own size, with a thing or two a board does not take. */
    private static final String ADVISOR_SVG = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 450">
              <script>alert('nein')</script>
              <text id="titel" x="400" y="46" font-size="26" font-weight="bold" text-anchor="middle">Was den DAX bewegt</text>
              <circle id="dax" cx="400" cy="250" r="62" fill="#528bdb" fill-opacity="0.25" stroke="#528bdb" stroke-width="3"/>
              <text id="dax-wort" x="400" y="260" font-size="30" font-weight="bold" text-anchor="middle">DAX</text>
              <g font-size="17">
                <rect id="pro1" x="30" y="110" width="230" height="56" rx="10" fill="#35b88a" fill-opacity="0.22" stroke="#35b88a"/>
                <text id="pro1-wort" x="145" y="144" text-anchor="middle">Niedrige Zinsen</text>
                <rect id="pro2" x="30" y="222" width="230" height="56" rx="10" fill="#35b88a" fill-opacity="0.22" stroke="#35b88a"/>
                <text id="pro2-wort" x="145" y="256" text-anchor="middle">Steigende Gewinne</text>
                <rect id="pro3" x="30" y="334" width="230" height="56" rx="10" fill="#35b88a" fill-opacity="0.22" stroke="#35b88a"/>
                <text id="pro3-wort" x="145" y="368" text-anchor="middle">Günstigere Energie</text>
                <rect id="con1" x="540" y="166" width="230" height="56" rx="10" fill="#e06464" fill-opacity="0.22" stroke="#e06464"/>
                <text id="con1-wort" x="655" y="200" text-anchor="middle">Neue Zölle</text>
                <rect id="con2" x="540" y="278" width="230" height="56" rx="10" fill="#e06464" fill-opacity="0.22" stroke="#e06464"/>
                <text id="con2-wort" x="655" y="304" text-anchor="middle">Enttäuschende<tspan x="655" dy="1.2em">Quartalszahlen</tspan></text>
              </g>
              <g stroke="#35b88a" stroke-width="3" marker-end="url(#spitze)">
                <line id="pfeil1" x1="262" y1="140" x2="345" y2="212"/>
                <line id="pfeil2" x1="262" y1="250" x2="332" y2="250"/>
                <line id="pfeil3" x1="262" y1="360" x2="345" y2="290"/>
              </g>
              <g stroke="#e06464" stroke-width="3" marker-end="url(#spitze)">
                <line id="pfeil4" x1="538" y1="196" x2="462" y2="226"/>
                <line id="pfeil5" x1="538" y1="304" x2="462" y2="276"/>
              </g>
              <text id="legende-pro" x="145" y="92" font-size="18" font-weight="bold" text-anchor="middle" fill="#35b88a">hebt</text>
              <text id="legende-con" x="655" y="148" font-size="18" font-weight="bold" text-anchor="middle" fill="#e06464">drückt</text>
            </svg>""";

    @TempDir Path home;

    @Test void advisorsAndTheUserDrawOnOneSheet() throws Exception {
        Properties before = (Properties) System.getProperties().clone();
        System.setProperty(DemoMode.PROPERTY, "true");
        System.setProperty(DemoMode.TIME_PROPERTY, "2026-03-02T11:30:00Z");
        System.setProperty("aitrader.home", home.toString());
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        AiTraderApplication application = new AiTraderApplication();
        Stage stage = onFx(() -> {
            Stage created = new Stage();
            application.start(created);
            created.setWidth(1500);
            created.setHeight(900);
            return created;
        });
        try {
            await("the demo connects", () -> onFx(() -> application.context().connection().state() == ConnectionController.State.CONNECTED));
            DeskToolbox tools = application.toolbox();
            Whiteboard board = WhiteboardDesk.board();
            assertTrue(board.elements().isEmpty());
            assertTrue(onFx(() -> application.workspaces().active().state().panelOfKind(PanelKind.WHITEBOARD)).isEmpty());

            // The button on an advisor's table: the window opens at once, and with no model chosen the program
            // lays the table out itself.
            StringBuilder markdown = new StringBuilder("## Mögliche Treiber (nicht für heute belegt)\n\n");
            for (int row = 0; row < TABLE.size(); row++) {
                markdown.append("| ").append(String.join(" | ", TABLE.get(row))).append(" |\n");
                if (row == 0) markdown.append("|---|---|---|\n");
            }
            onFx(() -> {
                Node details = demo.ui.fx.assistant.AdvisorDetails.of(markdown.toString());
                ButtonBase button = (ButtonBase) details.lookup(".advisor-details-sketch");
                assertEquals("Auf dem Whiteboard anzeigen", button.getTooltip().getText());
                button.fire();
                return null;
            });
            await("the table is drawn", () -> !board.drawing() && !board.elements().isEmpty());
            await("the whiteboard opened by itself", () -> onFx(() -> surface(stage) != null));
            assertTrue(board.elements().stream().allMatch(element -> element.author() == BoardElement.Author.ADVISOR));
            assertEquals("Mögliche Treiber (nicht für heute belegt)", board.element("titel").orElseThrow().text());
            Thread.sleep(300);
            shot(stage, "whiteboard-table.png");

            // An advisor draws: a whole SVG document of its own size, with a script the board does not take.
            String drawn = call(tools, "whiteboard_draw", Map.of("svg", ADVISOR_SVG, "clear", true));
            assertTrue(drawn.contains("Gezeichnet: 20 Elemente") && drawn.contains("1 × script"), drawn);
            assertTrue(board.element("z0s0").isEmpty(), "the earlier picture went");
            Thread.sleep(300);
            String panel = onFx(() -> application.workspaces().active().state().panelOfKind(PanelKind.WHITEBOARD).orElseThrow().panelId());
            String read = call(tools, "view_read", Map.of("panel", panel));
            assertTrue(read.contains("Elemente auf dem Whiteboard") && read.contains("con1-wort — Text „Neue Zölle“, vom Berater"), read);
            assertFalse(read.contains("malt außerdem ein Bild"), read);
            String pointed = call(tools, "view_point", Map.of("panel", panel, "target", "con1"));
            assertTrue(pointed.startsWith("Hervorgehoben: Kasten"), pointed);
            Thread.sleep(300);
            assertNotNull(onFx(() -> Spotlight.get().bounds()), "the advisor's box is framed");
            shot(stage, "whiteboard-advisor-points.png");
            call(tools, "view_point_end", Map.of());

            // The user draws on the same sheet: freehand, an arrow, a box, a word.
            int advisors = board.elements().size();
            press(stage, "#whiteboard-tool-pen");
            stroke(stage, new double[][]{{1020, 470}, {1060, 430}, {1110, 470}, {1160, 430}, {1210, 470}});
            press(stage, "#whiteboard-tool-arrow");
            stroke(stage, new double[][]{{800, 800}, {800, 650}});
            press(stage, "#whiteboard-tool-box");
            stroke(stage, new double[][]{{640, 770}, {960, 860}});
            press(stage, "#whiteboard-tool-text");
            stroke(stage, new double[][]{{670, 815}});
            onFx(() -> {
                TextField field = (TextField) stage.getScene().lookup("#whiteboard-editor");
                field.setText("Und die EZB?");
                field.getOnAction().handle(new javafx.event.ActionEvent());
                return null;
            });
            await("the user's drawing is on the board", () -> board.elements().size() == advisors + 4);
            List<BoardElement> own = board.elements().subList(advisors, advisors + 4);
            assertEquals(List.of("path", "line", "rect", "text"), own.stream().map(BoardElement::tag).toList());
            assertTrue(own.stream().allMatch(element -> element.author() == BoardElement.Author.USER));
            assertEquals("Und die EZB?", own.get(3).text());
            assertEquals("arrow", own.get(1).attribute("marker-end"));
            Thread.sleep(300);
            shot(stage, "whiteboard-user-draws.png");

            // Select, move, delete, undo.
            String box = own.get(2).id();
            press(stage, "#whiteboard-tool-select");
            stroke(stage, new double[][]{{640, 800}, {700, 780}});
            await("the box moved", () -> board.element(box).map(element -> element.attribute("transform").startsWith("translate(60 -20)")).orElse(false));
            onFx(() -> {
                Node surface = surface(stage);
                javafx.event.Event.fireEvent(surface, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DELETE, false, false, false, false));
                return null;
            });
            await("the selected box is deleted", () -> board.element(box).isEmpty());
            onFx(() -> {
                ((ButtonBase) stage.getScene().lookup(".whiteboard .toolbar").lookupAll(".icon-button").stream()
                        .filter(node -> node instanceof ButtonBase button && button.getTooltip() != null
                                && button.getTooltip().getText().startsWith("Rückgängig")).findFirst().orElseThrow()).fire();
                return null;
            });
            await("undo brings it back", () -> board.element(box).isPresent());

            // The advisor wipes its own drawing; the user's stays, and so does it in the file.
            String erased = call(tools, "whiteboard_erase", Map.of("ids", "all"));
            assertTrue(erased.contains("Entfernt: 20"), erased);
            assertEquals(4, board.elements().size());
            assertTrue(call(tools, "whiteboard_read", Map.of()).contains("0 von Beratern und 4 vom Nutzer"));
            try (Stream<Path> files = Files.walk(home)) {
                Path file = files.filter(path -> path.getFileName().toString().equals("whiteboard.svg")).findFirst().orElseThrow();
                assertEquals(4, new Whiteboard(file).elements().size());
            }
            board.undo();
            Thread.sleep(300);
            shot(stage, "whiteboard-together.png");
            // The sheet's own ink follows the theme.
            onFx(() -> {
                Theme.DARK.apply(stage.getScene());
                return null;
            });
            Thread.sleep(300);
            shot(stage, "whiteboard-together-dark.png");
        } finally {
            onFx(() -> {
                Spotlight.get().clear();
                stage.close();
                application.stop();
                return null;
            });
            demo.ui.fx.research.news.MarketIntel.get().uninstall();
            System.setProperties(before);
        }
    }

    private static Node surface(Stage stage) {
        return stage.getScene().lookup(".whiteboard-surface");
    }

    private static void press(Stage stage, String button) throws Exception {
        onFx(() -> {
            ((ButtonBase) stage.getScene().lookup(button)).fire();
            return null;
        });
    }

    /** Presses at the first point, drags through the others and lets go; the points are in the sheet's units. */
    private static void stroke(Stage stage, double[][] points) throws Exception {
        onFx(() -> {
            Node surface = surface(stage);
            Node sheet = ((javafx.scene.Parent) surface).getChildrenUnmodifiable().get(0);
            for (int i = 0; i < points.length; i++) {
                Point2D scene = sheet.localToScene(points[i][0], points[i][1]);
                if (i == 0) javafx.event.Event.fireEvent(surface, mouse(MouseEvent.MOUSE_PRESSED, scene, true));
                else javafx.event.Event.fireEvent(surface, mouse(MouseEvent.MOUSE_DRAGGED, scene, true));
                if (i == points.length - 1) javafx.event.Event.fireEvent(surface, mouse(MouseEvent.MOUSE_RELEASED, scene, false));
            }
            return null;
        });
    }

    private static MouseEvent mouse(javafx.event.EventType<MouseEvent> type, Point2D scene, boolean down) {
        return new MouseEvent(type, scene.getX(), scene.getY(), scene.getX(), scene.getY(), MouseButton.PRIMARY, 1,
                false, false, false, false, down, false, false, false, false, false, null);
    }

    private static String call(DeskToolbox tools, String name, Map<String, Object> arguments) throws Exception {
        DeskToolResult result = tools.find(name).orElseThrow().handler().call(new HashMap<>(arguments));
        return ((DeskToolResult.Text) result).text();
    }

    private static void shot(Stage stage, String name) throws Exception {
        onFx(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            Spotlight.get().place();
            UiPreview.write(stage.getScene().getRoot(), name);
            return null;
        });
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("not in time: " + what);
            Thread.sleep(100);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(90, TimeUnit.SECONDS);
    }
}
