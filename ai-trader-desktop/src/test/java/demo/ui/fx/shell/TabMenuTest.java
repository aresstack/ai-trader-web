package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.DemoDesk;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.shell.Hand.middle;
import static demo.ui.fx.shell.Hand.point;
import static org.junit.jupiter.api.Assertions.*;

/** What can be done with a tab without pulling it: by a right click, in the menu of its window and with the keys. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TabMenuTest {
    private static final KeyCode[] APART = {KeyCode.CONTROL, KeyCode.SHIFT, KeyCode.R}, LEFT = {KeyCode.CONTROL, KeyCode.SHIFT, KeyCode.PAGE_UP},
            RIGHT = {KeyCode.CONTROL, KeyCode.SHIFT, KeyCode.PAGE_DOWN};
    @TempDir Path home;
    private DemoDesk desk;
    private Hand hand;

    @BeforeEach void open() throws Exception {
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
        hand = new Hand(desk);
    }

    @AfterEach void shut() throws Exception {
        if (hand != null) hand.rest();
        desk.close();
    }

    // ── Menus ───────────────────────────────────────────────────

    /** The menu that is open, a line for each separator, with the keys it says. */
    private static List<String> menu() throws Exception {
        return onFx(() -> Window.getWindows().stream().filter(window -> window instanceof ContextMenu && window.isShowing()).map(ContextMenu.class::cast)
                .flatMap(menu -> menu.getItems().stream()).map(TabMenuTest::line).toList());
    }

    private static String line(MenuItem item) {
        return item instanceof SeparatorMenuItem ? "-" : item.getText() + (item.getAccelerator() == null ? "" : " (" + item.getAccelerator().getDisplayText() + ")");
    }

    private static void choose(String text) throws Exception {
        onFx(() -> {
            ContextMenu menu = Window.getWindows().stream().filter(window -> window instanceof ContextMenu && window.isShowing()).map(ContextMenu.class::cast).findFirst().orElseThrow();
            menu.getItems().stream().filter(item -> text.equals(item.getText())).findFirst().orElseThrow().fire();
            menu.hide();
            return null;
        });
        Thread.sleep(300);
    }

    /** What the menu of a window says about its tabs. */
    private List<MenuItem> ofWindow(String panel) throws Exception {
        return onFx(() -> desk.frame(panel).options().stream().filter(item -> Objects.requireNonNullElse(item.getText(), "").contains("verschieben")).toList());
    }

    private static List<String> lines(List<MenuItem> items) {
        return items.stream().map(TabMenuTest::line).toList();
    }

    @Test void aRightClickTakesATabOutAndTheMenuOfItsWindowPutsItBack() throws Exception {
        String company = hand.company("DEMO-ARVX");
        hand.rightClick(middle(hand.in(company, "#tab-analysts")));
        assertEquals(List.of("In eigenes Fenster verschieben", "Nach links verschieben", "Nach rechts verschieben"), menu());
        choose("In eigenes Fenster verschieben");
        String analysts = hand.newest();
        assertEquals("[ANALYSTS]", hand.tabs(analysts));
        assertEquals("[PROFILE] BALANCE FORECAST DIVIDENDS FIGURES", hand.tabs(company));

        assertEquals(List.of("„Profil“ in eigenes Fenster verschieben (Strg+Umschalt+R)"), lines(ofWindow(company)));
        List<MenuItem> back = ofWindow(analysts);
        assertEquals(List.of("Als Reiter in „Unternehmen“ verschieben (Strg+Umschalt+R)"), lines(back));
        onFx(() -> {
            back.getFirst().fire();
            return null;
        });
        await("it is a tab again", () -> "PROFILE BALANCE FORECAST DIVIDENDS [ANALYSTS] FIGURES".equals(hand.tabs(company)));
        assertEquals("zu", hand.tabs(analysts));
        await("the window shows it", () -> hand.in(company, "#tab-analysts") != null);

        // At the left end there is no place further left, and the keys are about the tab in front.
        hand.rightClick(middle(hand.in(company, "#tab-profile")));
        assertEquals(List.of("In eigenes Fenster verschieben", "Nach rechts verschieben"), menu());
        choose("Nach rechts verschieben");
        assertEquals("BALANCE PROFILE FORECAST DIVIDENDS [ANALYSTS] FIGURES", hand.tabs(company));
        hand.rightClick(middle(hand.in(company, "#tab-analysts")));
        assertEquals("In eigenes Fenster verschieben (Strg+Umschalt+R)", menu().getFirst());
        choose("Nach links verschieben");
        assertEquals("BALANCE PROFILE FORECAST [ANALYSTS] DIVIDENDS FIGURES", hand.tabs(company));
    }

    /** Where the names of the tabs do not fit beside each other, a list stands in for them. */
    @Test void onTheListOfANarrowWindowItIsAboutTheTabInFront() throws Exception {
        String company = hand.company("DEMO-ARVX");
        desk.run(new WorkspaceCommand.MoveTool(company, "RIGHT_BOTTOM", 0));
        desk.run(new WorkspaceCommand.ResizeTools("RIGHT", 270.0, null));
        await("a list takes the place of the tabs", () -> onFx(() -> hand.in(company, "#company-tabs").isVisible()));
        hand.rightClick(middle(hand.in(company, "#company-tabs")));
        assertEquals(List.of("In eigenes Fenster verschieben (Strg+Umschalt+R)", "Nach rechts verschieben (Strg+Umschalt+Bild ab)"), menu());
        choose("In eigenes Fenster verschieben");
        assertEquals("[PROFILE]", hand.tabs(hand.newest()));
    }

    @Test void twoWindowsOfTheSameNameGoByTheirWholeTitles() throws Exception {
        hand.size(1900, 1000);
        String first = hand.company("DEMO-ARVX"), second = hand.company("DEMO-QNDL");
        String its = desk.run(new WorkspaceCommand.TakeOutTab(first, "ANALYSTS")), other = desk.run(new WorkspaceCommand.TakeOutTab(second, "ANALYSTS"));
        await("both have a window of their own", () -> onFx(() -> desk.frame(its) != null && desk.frame(other) != null));
        desk.run(new WorkspaceCommand.MaximizePanel(first, true));
        await("there is room for the row", () -> onFx(() -> desk.frame(first).getWidth() > 900));
        Thread.sleep(400);
        hand.rightClick(middle(hand.in(first, "#tab-figures")));
        String mine = desk.instrument("DEMO-ARVX").name(), foreign = desk.instrument("DEMO-QNDL").name();
        assertEquals(List.of("In eigenes Fenster verschieben", "In „" + mine + " – Analysten“ verschieben", "In „" + foreign + " – Analysten“ verschieben",
                "Nach links verschieben"), menu(), "the one about the same share first");
        choose("In „" + mine + " – Analysten“ verschieben");
        assertEquals("ANALYSTS [FIGURES]", hand.tabs(its));
    }

    @Test void aSearchKeepsItsOtherEntriesAndTheKeysWinOverItsTable() throws Exception {
        hand.size(1900, 1000);
        String warrants = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.WARRANTS, desk.instrument("DEMO-ARVX"), null));
        desk.run(new WorkspaceCommand.MaximizePanel(warrants, true));
        desk.run(new WorkspaceCommand.OpenTab(warrants));
        desk.run(WorkspaceCommand.AssignInstrument.of(warrants, desk.instrument("DEMO-QNDL"), null));
        List<String> ids = hand.state().panel(warrants).orElseThrow().tabNames();
        await("its hits are there", () -> hand.in(warrants, ".table-view") instanceof TableView<?> table && onFx(() -> table.getItems().size() > 5));
        Thread.sleep(500);
        hand.click(point(hand.in(warrants, ".table-view"), 0.3, 0.3));
        TableView<?> table = (TableView<?>) hand.in(warrants, ".table-view");
        assertTrue(onFx(table::isFocused), "the table has the keyboard");
        hand.keys(desk.stage(), LEFT);
        assertEquals("[" + ids.get(1) + "] " + ids.get(0), hand.tabs(warrants));

        hand.rightClick(middle(hand.in(warrants, "#tab-" + ids.get(1))));
        List<String> entries = menu();
        List<String> last = entries.subList(entries.lastIndexOf("In eigenes Fenster verschieben (Strg+Umschalt+R)") - 1, entries.size());
        assertEquals(List.of("-", "In eigenes Fenster verschieben (Strg+Umschalt+R)", "Nach rechts verschieben (Strg+Umschalt+Bild ab)", "-", "Reiter schließen", "Andere schließen"), last);
        assertTrue(entries.size() > last.size(), "the colours come first");
        choose("In eigenes Fenster verschieben");
        String second = hand.newest();
        assertEquals("[" + ids.get(1) + "]", hand.tabs(second));
        assertEquals(List.of("Als Reiter in „Optionsscheine“ verschieben (Strg+Umschalt+R)"), lines(ofWindow(second)));
    }

    // ── Keys ────────────────────────────────────────────────────

    @Test void theKeysMoveTheTabOfTheWindowTheUserWorksIn() throws Exception {
        String company = hand.company("DEMO-ARVX"), chart = hand.state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).findFirst().orElseThrow().panelId();
        hand.click(middle(hand.in(company, "#tab-profile")));
        hand.keys(desk.stage(), RIGHT);
        assertEquals("BALANCE [PROFILE] FORECAST DIVIDENDS ANALYSTS FIGURES", hand.tabs(company));
        hand.keys(desk.stage(), LEFT);
        hand.keys(desk.stage(), LEFT);
        assertEquals(Hand.ALL, hand.tabs(company), "it stays at the end of the row");

        // One key, both ways.
        hand.keys(desk.stage(), APART);
        String profile = hand.newest();
        assertEquals("[PROFILE]", hand.tabs(profile));
        assertEquals("[BALANCE] FORECAST DIVIDENDS ANALYSTS FIGURES", hand.tabs(company));
        hand.keys(desk.stage(), APART);
        assertEquals("zu", hand.tabs(profile));
        assertEquals(Hand.ALL, hand.tabs(company));

        // A window without tabs says so, and nothing happens.
        var before = hand.state().panels();
        hand.click(hand.bar(chart));
        hand.keys(desk.stage(), APART);
        hand.keys(desk.stage(), LEFT);
        assertEquals(before.stream().map(panel -> panel.panelId() + panel.tabNames()).toList(), hand.state().panels().stream().map(panel -> panel.panelId() + panel.tabNames()).toList());
    }

    @Test void inAWindowBesideTheProgramTheyWorkAsWell() throws Exception {
        String company = hand.company("DEMO-ARVX");
        desk.run(new WorkspaceCommand.UndockPanel(company, true));
        await("it stands beside the program", () -> hand.outside().size() == 1);
        Thread.sleep(500);
        Stage first = hand.outside().getFirst();
        hand.keys(first, RIGHT);
        assertEquals("BALANCE [PROFILE] FORECAST DIVIDENDS ANALYSTS FIGURES", hand.tabs(company));
        hand.keys(first, APART);
        String profile = hand.newest();
        assertEquals("[PROFILE]", hand.tabs(profile));
        await("it stays outside", () -> hand.outside().size() == 2);
        Stage second = hand.outside().stream().filter(stage -> stage != first).findFirst().orElseThrow();
        assertTrue(onFx(() -> second.getX() >= first.getX() + first.getWidth() - 1 || second.getX() + second.getWidth() <= first.getX() + 1
                || Math.abs(second.getX() - first.getX()) > 20 && Math.abs(second.getY() - first.getY()) > 20), "beside it, or so that both can be grabbed");
        hand.keys(second, APART);
        await("and back", () -> hand.outside().size() == 1);
        assertEquals(Hand.ALL, hand.tabs(company), "in its usual place");
    }
}
