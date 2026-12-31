package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.present.Stagehand;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.TableView;
import javafx.scene.control.skin.TableColumnHeader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The hands advisors and lessons work the windows with, against the assembled application in demo mode. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class StagehandTest {
    @TempDir Path home;
    private DemoDesk desk;

    @BeforeEach void start() throws Exception {
        desk = DemoDesk.open(home);
    }

    @AfterEach void stop() throws Exception {
        desk.close();
    }

    /** What a lesson does: open, look up, set, and find out beforehand what would not work. */
    @Test void aLessonUsesTheSameHandsWithoutATool() throws Exception {
        Stagehand hands = Stagehand.get();
        String chart = hands.open("chart", "Demo Bank AG");
        assertEquals(Optional.of(chart), hands.window(chart));
        String second = hands.open("chart", "Demo Industrie AG");
        assertEquals(Optional.of(second), hands.window("chart"), "of several charts the one in front");
        assertEquals(chart, hands.open("chart", "Demo Bank AG"), "the same chart is not opened twice");
        assertEquals(Optional.of(chart), hands.window("chart"));
        String before = hands.value(chart, "Zeitraum").orElseThrow(), beside = hands.value(second, "Zeitraum").orElseThrow();
        hands.set("chart", "Zeitraum", "6 Monate");
        await("the chart in front shows six months", () -> hands.value(chart, "Zeitraum").equals(Optional.of("6 Monate")));
        assertEquals(Optional.of(beside), hands.value(second, "Zeitraum"), "the other chart stays as it is");
        hands.set(chart, "Zeitraum", before);

        hands.open("world", "");
        hands.open("order", "");
        hands.unpoint();
        assertEquals(Optional.empty(), hands.missing(chart, "Chart-Einstellungen > Intervall"));
        assertEquals(Optional.empty(), hands.missing(chart, "Chart-Einstellungen > Zeitraum"));
        assertEquals(Optional.empty(), hands.missing(chart, "Indikatoren"));
        assertEquals(Optional.empty(), hands.missing("programm", "Perspektive"));
        assertEquals(Optional.empty(), hands.missing("main", "Watchlist"));
        assertEquals(Optional.empty(), hands.missingSetting(chart, "Zeitraum", "1 Jahr"));
        assertEquals(Optional.empty(), hands.missingButton("world", "Jetzt"));
        assertFalse(onFx(() -> Spotlight.get().showing()), "looking for something frames nothing");
        for (Optional<String> reason : List.of(hands.missing(chart, "Zeitmaschine"), hands.missing(chart, "Chart-Einstellungen > Zeitmaschine"),
                hands.missing("lab", "Start"), hands.missingSetting(chart, "Zeitraum", "100 Jahre"), hands.missingSetting(chart, "Farbe", null),
                hands.missingSetting("order", "Menge", "10"), hands.missingButton("order", "Senden"), hands.missingButton("world", "Schließen"))) {
            assertTrue(reason.isPresent());
        }

        assertTrue(hands.select("news", "1", "").startsWith("Ausgewählt: Zeile 1"));
        assertTrue(hands.selected("news", "").isPresent());
        assertEquals(Optional.empty(), hands.selected("lab", ""), "nothing is chosen in a window that is closed");
        assertThrows(IllegalArgumentException.class, () -> hands.select("order", "1", ""));
        assertThrows(IllegalStateException.class, () -> onFx(() -> hands.open("news", "")), "never on the JavaFX thread");
    }

    /** In windows as narrow as the side column: a card further down, and a column of a table that is scrolled sideways. */
    @Test void whatIsScrolledOutOfSightComesIntoIt() throws Exception {
        Stagehand hands = Stagehand.get();
        String positions = hands.open("positions", null);
        hands.point(positions, "Stopp setzen", "");
        seenInFull("the button on a card below the edge");
        hands.point(positions, "Zeile 1", "");
        seenInFull("the first card again");

        String depot = hands.open("portfolio", null);
        for (String column : List.of("Gewinnschwelle", "Währung", "Menge")) {
            hands.point(depot, column, "");
            await(column + " can be read in full", () -> onFx(() -> {
                Node table = Spotlight.get().target();
                for (Node node : table.lookupAll(".column-header")) {
                    if (!(node instanceof TableColumnHeader header) || header.getTableColumn() == null || !column.equals(header.getTableColumn().getText())) continue;
                    Bounds head = header.localToScene(header.getLayoutBounds()), whole = table.localToScene(table.getLayoutBounds());
                    // The first column keeps its place at the left edge and hides what is behind it.
                    double left = ((TableView<?>) table).getVisibleLeafColumn(0).getWidth();
                    return head.getMinX() >= whole.getMinX() + left - 1 && head.getMaxX() <= whole.getMaxX() + 1;
                }
                return false;
            }));
        }
        hands.unpoint();
    }

    private static void seenInFull(String what) throws Exception {
        await(what + " is seen in full", () -> onFx(() -> {
            Bounds frame = Spotlight.get().bounds(), wanted = Spotlight.get().wanted();
            return frame != null && wanted != null && frame.contains(wanted);
        }));
    }

    @Test void anAdvisorArrangesWindowsAndPressesWhatItMay() throws Exception {
        String program = desk.call("view_read", Map.of("panel", "programm"));
        assertTrue(program.contains("Perspektive = ") && program.contains("Knöpfe, die der Nutzer drückt"), program);
        assertTrue(desk.call("view_point", Map.of("panel", "programm", "target", "Perspektive")).startsWith("Hervorgehoben: "));
        assertThrows(IllegalArgumentException.class, () -> desk.call("view_press", Map.of("panel", "programm", "button", "Schließen")));

        // A window is maximised, put back and closed again.
        String opened = desk.call("view_open", Map.of("kind", "event_calendar"));
        String calendar = opened.split(" ")[1];
        desk.call("view_window", Map.of("panel", calendar, "action", "maximieren"));
        assertTrue(onFx(() -> desk.application().workspaces().active().state().panel(calendar).orElseThrow().maximized()));
        desk.call("view_window", Map.of("panel", calendar, "action", "wiederherstellen"));
        assertFalse(onFx(() -> desk.application().workspaces().active().state().panel(calendar).orElseThrow().maximized()));

        // The globe hands its buttons for the day over; "Schließen" of the frame it does not.
        desk.call("view_open", Map.of("kind", "world"));
        String day = desk.call("view_press", Map.of("panel", "world", "button", "Einen Tag voraus"));
        assertTrue(day.contains("ist gedrückt"), day);
        assertTrue(desk.call("view_read", Map.of("panel", "world")).contains("Zeitpunkt in Tagen ab heute = 1"));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> desk.call("view_press", Map.of("panel", "world", "button", "Schließen")));
        assertTrue(refused.getMessage().contains("Drücken darfst du"), refused.getMessage());
        assertThrows(IllegalArgumentException.class, () -> desk.call("view_point", Map.of("panel", "world", "target", "Schließen > Ja")));
        assertTrue(onFx(() -> desk.application().workspaces().active().state().panelOfKind(PanelKind.WORLD).isPresent()), "pointing closes no window");

        assertTrue(desk.call("view_window", Map.of("panel", calendar, "action", "schließen")).contains("geschlossen"));
        assertTrue(onFx(() -> desk.application().workspaces().active().state().panel(calendar).isEmpty()));

        // A perspective is a choice of the program.
        String before = onFx(() -> desk.application().workspaces().active().state().name());
        assertTrue(desk.call("view_open", Map.of("kind", "Weltlage")).startsWith("Die Perspektive „Weltlage“")
                || desk.call("view_open", Map.of("kind", "Depot")).startsWith("Fenster "));
        desk.call("view_set", Map.of("panel", "programm", "setting", "Perspektive", "value", before));
        await("back in the first perspective", () -> onFx(() -> desk.application().workspaces().active().state().name().equals(before)));
    }

    @Test void anAdvisorTakesATabOutAndLaysItBack() throws Exception {
        String company = Stagehand.get().open("company", "DEMO-ARVX");
        String out = desk.call("view_window", Map.of("panel", company, "action", "herauslösen", "tab", "Analysten"));
        String analysts = onFx(() -> desk.application().workspaces().active().state().panels().getLast().panelId());
        assertEquals("Der Reiter „Analysten“ steht jetzt in einem eigenen Fenster, " + analysts + ".", out);
        String list = desk.call("view_list", Map.of());
        assertTrue(list.contains("  " + analysts + " · analysts · Analysten · Arvenix Systems"), list);
        assertTrue(list.contains("  " + company + " · company · Unternehmen, Reiter Profil (daneben Bilanz, Prognose, Dividende, Kennzahlen)"), list);

        // What cannot be done is said with what can.
        assertTrue(refused(company, "herauslösen", "Analysten").contains("Es gibt: Profil, Bilanz, Prognose, Dividende, Kennzahlen."));
        assertEquals("Der einzige Reiter hat schon ein eigenes Fenster.", refused(analysts, "herauslösen", ""));
        assertEquals("Dieses Fenster hat keine Reiter.", refused("news", "herauslösen", ""));
        assertTrue(refused(company, "zerlegen", "").contains("herauslösen, zurücklegen"));

        assertEquals("Der Reiter „Analysten“ steht jetzt im Fenster „Unternehmen“, " + company + ". Sein eigenes Fenster, " + analysts + ", ist damit geschlossen.",
                desk.call("view_window", Map.of("panel", analysts, "action", "zurücklegen")));
        assertTrue(desk.call("view_read", Map.of("panel", company)).contains("Reiter = Analysten"));
        assertEquals("Es ist kein anderes Fenster offen, in das dieser Reiter passt.", refused(company, "zurücklegen", "Bilanz"));
    }

    private String refused(String panel, String action, String tab) {
        return assertThrows(RuntimeException.class, () -> desk.call("view_window", Map.of("panel", panel, "action", action, "tab", tab))).getMessage();
    }
}
