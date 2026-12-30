package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WindowPlaces;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.watchlist.WatchRow;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.TableRow;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Chain and code in the title of the windows, used with the real mouse and keys, by an advisor, and over a restart. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LinkedWindowsTest {
    private static final String BANK = "Demo Bank AG", INDUSTRY = "Demo Industrie AG", CHEMISTRY = "Demo Chemie AG";
    /** Not deleted: a program just closed may still write its caches for a moment. */
    @TempDir(cleanup = CleanupMode.NEVER) Path home;
    private DemoDesk desk;
    private Robot robot;

    @AfterEach void stop() throws Exception {
        if (desk != null) desk.close();
    }

    @Test void theUserChoosesInTheTitleWithMouseAndKeys() throws Exception {
        start();
        String first = of(PanelKind.CHART), analysts = open(PanelKind.ANALYSTS);
        assertTrue(chain(first).startsWith("Verknüpft"), "the chart the program starts with is linked like the rest");
        pick(BANK);
        await("the linked chart and the side window show what was picked in a list", () -> BANK.equals(shown(first)) && BANK.equals(shown(analysts)));

        String chart = Stagehand.get().open("chart", INDUSTRY);
        assertTrue(chain(chart).startsWith("Unverknüpft"), "a chart opened for an instrument keeps it");
        await("the linked windows follow it", () -> INDUSTRY.equals(shown(first)) && INDUSTRY.equals(shown(analysts)));

        // The code turns into the search field and comes back: with Escape, and with a click on something else.
        click(code(chart));
        assertTrue(visible(field(chart)) && !visible(code(chart)));
        type("demo ch");
        press(KeyCode.ESCAPE);
        await("the code is back", () -> visible(code(chart)) && !visible(field(chart)));
        click(code(chart));
        type("demo ch");
        click("#global-search");
        await("the code is back", () -> visible(code(chart)) && !visible(field(chart)));
        assertEquals(INDUSTRY, shown(chart), "only a choice changes the window");

        // In the side window the same; it is unlinked by the choice and as the one with the focus leads the others.
        click(code(analysts));
        type("demo chemie");
        await("the hits are there", () -> onFx(() -> Window.getWindows().stream().filter(Window::isShowing).count() > 1));
        press(KeyCode.ENTER);
        await("the best hit is chosen", () -> CHEMISTRY.equals(shown(analysts)));
        assertTrue(chain(analysts).startsWith("Unverknüpft"));
        assertEquals(INDUSTRY, shown(chart));
        await("the linked chart follows the side window", () -> CHEMISTRY.equals(shown(first)));

        // With the keys alone: Enter on the chain opens its menu, the arrows and Enter choose in it.
        focus("#window-link-" + analysts);
        press(KeyCode.ENTER);
        await("the menu of the chain is open", () -> onFx(() -> menu() != null));
        List<String> ways = onFx(() -> menu().getItems().stream().map(item -> item.getText() == null ? "" : item.getText()).filter(text -> !text.isEmpty()).toList());
        assertEquals("Verknüpft mit dem aktiven Fenster", ways.getFirst());
        assertEquals("Unverknüpft – " + CHEMISTRY, ways.getLast(), "the crossed-out chain names the instrument");
        assertEquals(ColourGroup.values().length + 2, ways.size());
        press(KeyCode.DOWN);
        press(KeyCode.ENTER);
        await("the entry below the first, which is marked when a menu opens for the first time", () -> chain(analysts).startsWith("Gruppe Gelb"));
        press(KeyCode.ENTER);
        await("the menu opens again", () -> onFx(() -> menu() != null));
        press(KeyCode.DOWN);
        press(KeyCode.ENTER);
        await("the first entry is the plain chain", () -> chain(analysts).startsWith("Verknüpft"));
        focus(code(chart));
        onFx(() -> {
            robot.keyPress(KeyCode.CONTROL);
            robot.keyType(KeyCode.C);
            robot.keyRelease(KeyCode.CONTROL);
            return null;
        });
        String isin = instrument(chart).isin();
        assertEquals(12, isin.length());
        await("the full ISIN is copied", () -> isin.equals(onFx(() -> Clipboard.getSystemClipboard().getString())));
        press(KeyCode.ENTER);
        await("Enter opens the search", () -> visible(field(chart)));
    }

    /** Crossed out means that the chart does not follow. It leads the others all the same, warrants and certificates as well. */
    @Test void aClickIntoAChartOfItsOwnReachesEveryLinkedWindow() throws Exception {
        start();
        String other = Stagehand.get().open("chart", BANK), chart = Stagehand.get().open("chart", INDUSTRY);
        List<String> linked = List.of(open(PanelKind.WARRANTS), open(PanelKind.CERTIFICATES), open(PanelKind.ANALYSTS));
        desk.run(new WorkspaceCommand.ArrangeWindows(WindowPlaces.Arrangement.GRID));
        Thread.sleep(500);
        for (String window : linked) assertTrue(visible("#window-link-" + window) && chain(window).startsWith("Verknüpft"), window);

        pick(CHEMISTRY);
        await("what was picked in a list is in all of them", () -> all(linked, CHEMISTRY));
        click("#instrument-panel-" + chart);
        await("the chart leads", () -> all(linked, INDUSTRY));
        pick(CHEMISTRY);
        await("the next pick", () -> all(linked, CHEMISTRY));
        click("#instrument-panel-" + chart);
        await("it leads again although it was the active window all along", () -> all(linked, INDUSTRY));
        click("#instrument-panel-" + other);
        await("the other chart", () -> all(linked, BANK));
        String code = onFx(() -> ((Labeled) node(code(other))).getText());
        for (String window : linked) assertEquals(code, onFx(() -> ((Labeled) node(code(window))).getText()), "the title says the same as the chart");
        assertEquals(INDUSTRY, shown(chart), "a chart of its own never follows");
    }

    /** One chart in front of the other, as a user has them who opened both with the search. */
    @Test void linkingTheChartInFrontChangesNothing() throws Exception {
        start();
        String behind = Stagehand.get().open("chart", BANK), chart = Stagehand.get().open("chart", INDUSTRY), analysts = open(PanelKind.ANALYSTS);
        pick(CHEMISTRY);
        await("the side window shows what was picked", () -> CHEMISTRY.equals(shown(analysts)));
        click("#window-link-" + chart);
        await("the menu of the chain is open", () -> onFx(() -> menu() != null));
        click(onFx(() -> menu().getItems().getFirst().getStyleableNode()));
        await("the chart is linked", () -> chain(chart).startsWith("Verknüpft"));
        Thread.sleep(700);
        assertEquals(INDUSTRY, shown(chart), "neither the chart behind it nor the last pick takes its place");
        assertEquals(INDUSTRY, shown(analysts));

        pick(CHEMISTRY);
        await("from now on it follows", () -> CHEMISTRY.equals(shown(chart)) && CHEMISTRY.equals(shown(analysts)));
        desk.run(new WorkspaceCommand.FocusPanel(behind));
        await("the chart behind it as well, once the user turns to it", () -> BANK.equals(shown(chart)));
    }

    /** A window without a chain, such as the trade plan, is about what the user is at, not about the last line clicked in a list. */
    @Test void aWindowWithoutAChainFollowsTheUserAsWell() throws Exception {
        start();
        pick(CHEMISTRY);
        String chart = Stagehand.get().open("chart", INDUSTRY);
        // As from the menu "Fenster öffnen".
        String plan = desk.run(new WorkspaceCommand.OpenPanel(PanelKind.TRADE_PLAN, WorkspaceState.DEFAULT_GROUP, null, true));
        await("the plan is about the chart in front", () -> about(plan, INDUSTRY));
        String rules = desk.run(new WorkspaceCommand.OpenPanel(PanelKind.STRATEGIES, WorkspaceState.DEFAULT_GROUP, null, true));
        await("the strategies, which have a chain, too", () -> INDUSTRY.equals(shown(rules)));

        desk.run(WorkspaceCommand.AssignInstrument.of(plan, desk.context().overview().findInstruments(BANK).instruments().getFirst(), null));
        await("what another window hands to it", () -> about(plan, BANK));
        desk.run(WorkspaceCommand.AssignInstrument.of(chart, desk.context().overview().findInstruments(CHEMISTRY).instruments().getFirst(), null));
        await("both follow the chart, although its new security is the last one picked in a list", () -> CHEMISTRY.equals(shown(rules)) && about(plan, CHEMISTRY));
        pick(BANK);
        await("and the list", () -> BANK.equals(shown(rules)) && about(plan, BANK));
    }

    @Test void anAdvisorReadsAndSetsChainAndInstrument() throws Exception {
        start();
        String linked = of(PanelKind.CHART);
        Stagehand.get().select("watchlist", CHEMISTRY, "");
        await("a row chosen in the user's place reaches the linked windows as a click on it does", () -> CHEMISTRY.equals(shown(linked)));
        String chart = Stagehand.get().open("chart", BANK);
        String list = desk.call("view_list", Map.of());
        assertTrue(list.contains(chart + " · chart · Chart · " + BANK + " · unverknüpft"), list);
        assertTrue(list.contains(linked + " · chart · Chart · " + BANK + " · verknüpft mit dem aktiven Fenster"), list);
        String read = desk.call("view_read", Map.of("panel", chart));
        assertTrue(read.contains("Verknüpfung = Unverknüpft – " + BANK) && read.contains("Wertpapier = " + BANK), read);

        assertTrue(desk.call("view_set", Map.of("panel", chart, "setting", "Verknüpfung", "value", "Gelb")).contains("Gruppe Gelb"));
        await("yellow", () -> chain(chart).startsWith("Gruppe Gelb"));
        desk.call("view_set", Map.of("panel", linked, "setting", "Verknüpfung", "value", "Gelb"));
        String answer = desk.call("view_set", Map.of("panel", linked, "setting", "Wertpapier", "value", CHEMISTRY));
        assertTrue(answer.contains(CHEMISTRY), answer);
        await("the whole colour changes", () -> CHEMISTRY.equals(shown(chart)) && CHEMISTRY.equals(shown(linked)));
        assertTrue(desk.call("desk_state", Map.of()).contains("\"link\" : \"Gruppe Gelb\""));
        assertThrows(IllegalArgumentException.class, () -> desk.call("view_set", Map.of("panel", chart, "setting", "Instrument", "value", "gibt es nicht")));

        // What a lesson shows: the chain, a colour in its menu, and the code.
        assertTrue(desk.call("view_point", Map.of("panel", chart, "target", "Verknüpfung")).contains("Gruppe Gelb"));
        assertTrue(desk.call("view_point", Map.of("panel", chart, "target", "Verknüpfung > Gruppe Rot")).contains("Gruppe Rot"));
        assertTrue(Stagehand.get().missing(chart, "Wertpapier").isEmpty());
        assertTrue(desk.call("view_point", Map.of("panel", chart, "target", "Wertpapier")).contains(CHEMISTRY));
        assertTrue(desk.call("view_point", Map.of("panel", chart, "target", "Instrument")).contains(CHEMISTRY), "its name from before is still understood");
        assertTrue(onFx(() -> Spotlight.get().showing()));
        assertEquals("Gruppe Gelb", desk.call("view_list", Map.of()).lines().filter(line -> line.contains(chart + " · ")).findFirst().orElseThrow().split(" · ")[4]);
    }

    @Test void twoChartsOfOneInstrumentKeepTheirSpansOverARestart() throws Exception {
        start();
        Stagehand hands = Stagehand.get();
        String linked = of(PanelKind.CHART), chart = hands.open("chart", BANK);
        hands.set(chart, "Zeitraum", "1 Jahr");
        hands.set(linked, "Zeitraum", "1 Monat");
        await("both show the same instrument", () -> BANK.equals(shown(linked)));
        hands.set(chart, "Wertpapier", INDUSTRY);
        await("the linked chart follows", () -> INDUSTRY.equals(shown(linked)));
        assertEquals(Optional.of("1 Monat"), hands.value(linked, "Zeitraum"), "only the instrument is linked");
        String venue = venue(chart);

        desk.close();
        desk = DemoDesk.open(home, "2026-03-02T13:00:00Z");
        List<PanelState> charts = onFx(() -> state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).toList());
        assertEquals(2, charts.size());
        String again = charts.stream().filter(panel -> !panel.linked()).findFirst().orElseThrow().panelId();
        String follower = charts.stream().filter(PanelState::followsFocus).findFirst().orElseThrow().panelId();
        await("both have their instrument", () -> INDUSTRY.equals(shown(again)) && INDUSTRY.equals(shown(follower)));
        assertEquals(Optional.of("1 Jahr"), Stagehand.get().value(again, "Zeitraum"));
        assertEquals(Optional.of("1 Monat"), Stagehand.get().value(follower, "Zeitraum"));
        assertEquals(venue, venue(again));
    }

    /** One click only marks a row, so that the user can sort and drag in peace; the dotted frame says what the windows show. */
    @Test void aDoubleClickInAListReachesTheWindowsOfItsChain() throws Exception {
        start();
        String list = of(PanelKind.WATCHLIST), chart = of(PanelKind.CHART), analysts = open(PanelKind.ANALYSTS);
        pick(INDUSTRY);
        await("what the windows show wears the frame", () -> INDUSTRY.equals(shown(chart)) && List.of(INDUSTRY).equals(framed()));
        clickRow(CHEMISTRY, 1);
        press(KeyCode.DOWN);
        press(KeyCode.UP);
        Thread.sleep(500);
        assertEquals(INDUSTRY, shown(chart), "a click and the arrow keys only mark");
        assertEquals(List.of(INDUSTRY), framed());
        press(KeyCode.ENTER);
        await("Enter hands it on", () -> CHEMISTRY.equals(shown(chart)) && CHEMISTRY.equals(shown(analysts)) && List.of(CHEMISTRY).equals(framed()));
        clickRow(BANK, 2);
        await("and so does a double click", () -> BANK.equals(shown(chart)) && BANK.equals(shown(analysts)) && List.of(BANK).equals(framed()));

        // In a colour the list speaks to the windows of this colour only, and its frame says what these show.
        String yellow = Stagehand.get().open("chart", INDUSTRY);
        await("the frame goes along with the windows", () -> List.of(INDUSTRY).equals(framed()));
        for (String window : List.of(yellow, list)) desk.run(new WorkspaceCommand.LinkPanel(window, ColourGroup.YELLOW.id()));
        await("the chain in the title of the list", () -> chain(list).startsWith("Gruppe Gelb"));
        desk.run(new WorkspaceCommand.FocusPanel(chart));
        pick(BANK);
        await("the plain ones show the bank", () -> BANK.equals(shown(chart)) && BANK.equals(shown(analysts)));
        assertEquals(List.of(INDUSTRY), framed());
        clickRow(CHEMISTRY, 2);
        await("the yellow chart follows its list", () -> CHEMISTRY.equals(shown(yellow)) && List.of(CHEMISTRY).equals(framed()));
        Thread.sleep(500);
        assertEquals(BANK, shown(chart), "the plain ones do not");
        assertEquals(BANK, shown(analysts));

        // Without a chart that goes by the list one opens, and it goes on following.
        for (String window : List.of(chart, yellow)) desk.run(new WorkspaceCommand.ClosePanel(window));
        clickRow(BANK, 2);
        await("a yellow chart is there", () -> onFx(() -> state().panelOfKind(PanelKind.CHART)).isPresent() && BANK.equals(shown(of(PanelKind.CHART))));
        String opened = of(PanelKind.CHART);
        assertTrue(chain(opened).startsWith("Gruppe Gelb"));
        clickRow(CHEMISTRY, 2);
        await("the same one shows the next", () -> CHEMISTRY.equals(shown(opened)));
        assertEquals(1, onFx(() -> state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).count()));
    }

    /** Places and lines of business go from list to list and never to a window that shows one security. */
    @Test void whatAListIsNarrowedToStandsInItsTitleAndGoesWithOneClick() throws Exception {
        start();
        String chart = of(PanelKind.CHART), overview = open(PanelKind.INDICES), before = shown(chart);
        assertTrue(chain(overview).startsWith("Verknüpft"));
        onFx(() -> desk.workspace().showPlace(MarketScope.Place.country("DE", "Deutschland")));
        await("the title says so", () -> visible("#scope-place-" + overview));
        assertEquals("Deutschland", onFx(() -> ((Labeled) node("#scope-place-" + overview)).getText()));
        assertEquals(before, shown(chart), "a chart cannot go by a country");
        click("#scope-place-" + overview);
        await("one click shows everything again", () -> !visible("#scope-place-" + overview) && onFx(() -> desk.workspace().scope().everything()));

        // Chosen in the window itself, and still there after a restart.
        Stagehand.get().set(overview, "Branche", "Technologie");
        await("the title says so, too", () -> visible("#scope-branch-" + overview));
        MarketScope chosen = onFx(() -> desk.workspace().scope());
        assertEquals(Sector.TECHNOLOGY, chosen.branch().sector());
        desk.close();
        desk = DemoDesk.open(home, "2026-03-02T13:00:00Z");
        String again = of(PanelKind.INDICES);
        await("it is narrowed to the same", () -> chosen.equals(onFx(() -> desk.workspace().scope())) && visible("#scope-branch-" + again));
        assertEquals(before, shown(of(PanelKind.CHART)));
    }

    /** The news are a list and a window about one security at once: what the user chose last is what they show. */
    @Test void theNewsGoByThePlaceOrTheSecurityChosenLast() throws Exception {
        start();
        String news = open(PanelKind.NEWS), overview = open(PanelKind.INDICES), chart = of(PanelKind.CHART);
        pick(INDUSTRY);
        await("the news of the share", () -> "Dieser Wert".equals(text("#news-scope")) && heading().startsWith("Direkt zu Demo Industrie"));

        onFx(() -> desk.workspace().in(overview).showPlace(MarketScope.Place.country("US", "USA")));
        await("the news from there", () -> "Wichtiges".equals(text("#news-scope")) && visible("#scope-place-" + news));
        assertEquals("USA", text("#scope-place-" + news));
        assertEquals(INDUSTRY, shown(chart));

        // The same share once more is a choice as well, and its news do not name a place.
        pickIn(of(PanelKind.WATCHLIST), INDUSTRY);
        await("the news of the share again", () -> heading().startsWith("Direkt zu Demo Industrie") && !visible("#scope-place-" + news));
        assertTrue(visible("#scope-place-" + overview), "the other window stays with the place");

        // Chosen in the news, a region holds for the other windows; a company clicked there reaches the chart, and the list stays.
        Stagehand.get().set(news, "Themen, Regionen und Zeitraum", "an");
        Stagehand.get().set(news, "Nur bestimmte Regionen", "Deutschland");
        await("Germany everywhere", () -> "Deutschland".equals(text("#scope-place-" + overview)) && "Deutschland".equals(text("#scope-place-" + news)));
        await("its news", () -> onFx(() -> company(INDUSTRY)) != null);
        Labeled company = onFx(() -> company(INDUSTRY));
        String name = onFx(company::getText);
        click(company);
        await("the chart shows " + name, () -> shown(chart).startsWith(name));
        Thread.sleep(700);
        assertEquals("Wichtiges", text("#news-scope"));
        assertTrue(visible("#scope-place-" + news));

        pick(BANK);
        await("the next share", () -> heading().startsWith("Direkt zu Demo Bank"));
        onFx(() -> desk.workspace().in(overview).showPlace(MarketScope.Place.country("JP", "Japan")));
        await("Japan", () -> visible("#scope-place-" + news) && "Japan".equals(text("#news-regions")));
        click("#scope-place-" + news);
        await("one click on the place brings the share back", () -> heading().startsWith("Direkt zu Demo Bank") && !visible("#scope-place-" + overview));
    }

    /** What the news list says above its first story. */
    private String heading() throws Exception {
        return onFx(() -> node("#news-list").lookupAll(".story-caption").stream().filter(caption -> caption.isVisible() && caption instanceof Labeled)
                .min(Comparator.comparingDouble(caption -> caption.localToScene(0, 0).getY())).map(caption -> ((Labeled) caption).getText()).orElse(""));
    }

    /** A company named in the news list, but not this one. */
    private Labeled company(String except) {
        return node("#news-list").lookupAll(".story-value").stream().filter(Labeled.class::isInstance).map(Labeled.class::cast)
                .filter(tag -> tag.isVisible() && !tag.getText().isEmpty() && !except.startsWith(tag.getText())
                        && node("#news-list").localToScene(node("#news-list").getBoundsInLocal()).contains(tag.localToScene(tag.getBoundsInLocal())))
                .findFirst().orElse(null);
    }

    private String text(String selector) throws Exception {
        return onFx(() -> node(selector) instanceof Labeled labeled && labeled.isVisible() ? labeled.getText() : "");
    }

    // ── The desk ───────────────────────────────────────────────

    private void start() throws Exception {
        desk = DemoDesk.open(home);
        robot = onFx(() -> {
            desk.stage().setX(0);
            desk.stage().setY(0);
            desk.stage().toFront();
            desk.stage().requestFocus();
            return new Robot();
        });
        Thread.sleep(800);
    }

    /** As a click on a line of a list. */
    private void pick(String name) throws Exception {
        Instrument instrument = desk.context().overview().findInstruments(name).instruments().getFirst();
        // It is done before the next step of the test, or on a busy computer that one comes first.
        onFx(() -> desk.application().workspaces().active().execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument)))
                .get(20, TimeUnit.SECONDS);
    }

    /** As a double click on a line of this list. */
    private void pickIn(String panelId, String name) throws Exception {
        Instrument instrument = desk.context().overview().findInstruments(name).instruments().getFirst();
        onFx(() -> desk.workspace().in(panelId).pick(instrument, null)).get(20, TimeUnit.SECONDS);
    }

    private String open(PanelKind kind) {
        return Stagehand.get().open(kind.id(), "");
    }

    private WorkspaceState state() {
        return desk.application().workspaces().active().state();
    }

    private boolean all(List<String> windows, String name) throws Exception {
        for (String window : windows) if (!name.equals(shown(window))) return false;
        return true;
    }

    private String of(PanelKind kind) throws Exception {
        return onFx(() -> state().panelOfKind(kind).orElseThrow().panelId());
    }

    private Instrument instrument(String panelId) throws Exception {
        return onFx(() -> state().selectionOf(panelId).orElseThrow().instrument());
    }

    private String shown(String panelId) throws Exception {
        return onFx(() -> state().selectionOf(panelId).map(selection -> selection.instrument().name()).orElse(""));
    }

    /** Whether the title of a window names this security. */
    private static boolean about(String panelId, String name) {
        return Stagehand.get().read(panelId, 1, 1, "").lines().findFirst().orElse("").contains("„" + name);
    }

    private String venue(String panelId) throws Exception {
        return onFx(() -> state().selectionOf(panelId).orElseThrow().listing().exchangeId());
    }

    // ── What is on screen ──────────────────────────────────────

    private static String code(String panelId) {
        return "#instrument-code-" + panelId;
    }

    private static String field(String panelId) {
        return "#instrument-search-" + panelId;
    }

    private Node node(String selector) {
        return desk.stage().getScene().getRoot().lookup(selector);
    }

    private boolean visible(String selector) throws Exception {
        return onFx(() -> node(selector) != null && node(selector).isVisible());
    }

    private String chain(String panelId) throws Exception {
        return onFx(() -> node("#window-link-" + panelId).getAccessibleHelp());
    }

    private static ContextMenu menu() {
        return Window.getWindows().stream().filter(window -> window instanceof ContextMenu && window.isShowing())
                .map(ContextMenu.class::cast).findFirst().orElse(null);
    }

    /** The rows of the watchlist that are on screen. */
    private List<IndexedCell<?>> rows() {
        List<IndexedCell<?>> rows = new ArrayList<>();
        for (Node node : node(".watchlist").lookupAll(".cell")) {
            if (node instanceof IndexedCell<?> cell && cell.isVisible() && cell.getItem() instanceof WatchRow row && !row.isHead()
                    && (cell instanceof ListCell<?> || cell instanceof TableRow<?>)) rows.add(cell);
        }
        return rows;
    }

    private static String name(IndexedCell<?> cell) {
        return ((WatchRow) cell.getItem()).entry().instrumentName();
    }

    private List<String> framed() throws Exception {
        return onFx(() -> rows().stream().filter(cell -> cell.getPseudoClassStates().contains(PseudoClass.getPseudoClass("picked"))).map(LinkedWindowsTest::name).toList());
    }

    private void clickRow(String name, int times) throws Exception {
        onFx(() -> {
            IndexedCell<?> cell = rows().stream().filter(row -> name.equals(name(row))).findFirst().orElseThrow(() -> new AssertionError(name + " in " + rows().stream().map(LinkedWindowsTest::name).toList()));
            Bounds bounds = cell.localToScreen(cell.getBoundsInLocal());
            // On the price: below the name there may be a hint, and a click on that leads somewhere.
            robot.mouseMove(bounds.getMaxX() - 24, bounds.getCenterY());
            return null;
        });
        // A pause, or two of these calls in a row are one double click.
        Thread.sleep(700);
        for (int i = 0; i < times; i++) {
            onFx(() -> {
                robot.mousePress(MouseButton.PRIMARY);
                robot.mouseRelease(MouseButton.PRIMARY);
                return null;
            });
        }
        Thread.sleep(200);
    }

    private void click(String selector) throws Exception {
        Node node = onFx(() -> node(selector));
        assertNotNull(node, selector);
        click(node);
    }

    private void click(Node node) throws Exception {
        onFx(() -> {
            Bounds bounds = node.localToScreen(node.getBoundsInLocal());
            robot.mouseMove(bounds.getCenterX(), bounds.getCenterY());
            return null;
        });
        Thread.sleep(150);
        onFx(() -> {
            robot.mousePress(MouseButton.PRIMARY);
            robot.mouseRelease(MouseButton.PRIMARY);
            return null;
        });
        Thread.sleep(300);
    }

    private void focus(String selector) throws Exception {
        onFx(() -> {
            node(selector).requestFocus();
            return null;
        });
        Thread.sleep(100);
    }

    private void type(String text) throws Exception {
        for (char letter : text.toCharArray()) press(letter == ' ' ? KeyCode.SPACE : KeyCode.getKeyCode(String.valueOf(Character.toUpperCase(letter))));
    }

    private void press(KeyCode key) throws Exception {
        onFx(() -> {
            robot.keyType(key);
            return null;
        });
        Thread.sleep(40);
    }
}
