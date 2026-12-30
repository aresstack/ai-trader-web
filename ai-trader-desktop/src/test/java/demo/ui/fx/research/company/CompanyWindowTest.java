package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.analysts.RatingColumn;
import com.aresstack.aitrader.application.analysts.RatingLimits;
import com.aresstack.aitrader.application.analysts.RatingWeight;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The window "Unternehmen" in the running program, used with the mouse, with the keyboard and by an advisor. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CompanyWindowTest {
    private static final PseudoClass OPEN = PseudoClass.getPseudoClass("open"), CHOSEN = PseudoClass.getPseudoClass("chosen");
    @TempDir static Path home;
    private static DemoDesk desk;

    private final List<String> opened = new ArrayList<>();

    @BeforeAll static void start() throws Exception {
        // Half an hour after New York has opened.
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
    }

    @AfterAll static void stop() throws Exception {
        desk.close();
    }

    @AfterEach void shut() throws Exception {
        for (String panel : opened) if (state(panel) != null) desk.run(new WorkspaceCommand.ClosePanel(panel));
    }

    // ── The user ──────────────────────────────────────────────

    /** Opens an entry of the menu for a security, large enough for everything to stand beside each other. */
    private String open(PanelKind entry, String security) throws Exception {
        String panel = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(entry, desk.instrument(security), null));
        opened.add(panel);
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        return panel;
    }

    private static PanelState state(String panel) throws Exception {
        return onFx(() -> desk.workspace().state().panel(panel).orElse(null));
    }

    private static CompanyTab remembered(String panel) throws Exception {
        return ((PanelSettings.CompanySettings) state(panel).settings()).tab();
    }

    private static Parent window(String panel) {
        return (Parent) desk.stage().getScene().getRoot().lookup("#company-" + panel);
    }

    /** Waits until a part of the window is on screen and says this. */
    private static Node part(String panel, String id, String text) throws Exception {
        await(id + " says " + text, () -> onFx(() -> window(panel) != null && window(panel).lookup("#" + id) != null
                && texts(window(panel).lookup("#" + id)).stream().anyMatch(line -> line.contains(text))));
        return onFx(() -> window(panel).lookup("#" + id));
    }

    private static List<String> texts(Node node) {
        List<String> texts = new ArrayList<>();
        if (node == null || !node.isVisible()) return texts;
        if (node instanceof Labeled label && label.getText() != null && !label.getText().isBlank()) texts.add(label.getText());
        if (node instanceof TextArea area) texts.add(area.getText());
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) texts.addAll(texts(child));
        return texts;
    }

    private static List<Node> rows(Node list) {
        return ((Parent) list).getChildrenUnmodifiable().stream().filter(row -> row.lookup(".fold-line") != null).toList();
    }

    private static Node row(Node list, String text) {
        return rows(list).stream().filter(row -> texts(row).stream().anyMatch(line -> line.contains(text))).findFirst().orElseThrow(() -> new AssertionError("no row " + text));
    }

    private static List<Node> open(Node list) {
        return rows(list).stream().filter(row -> row.getPseudoClassStates().contains(OPEN)).toList();
    }

    private static void click(Node node) throws Exception {
        onFx(() -> {
            for (Node at = node; at != null; at = at.getParent()) {
                if (at instanceof ButtonBase button) {
                    button.fire();
                    return null;
                }
                if (at.getOnMouseClicked() == null) continue;
                at.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 3, 3, 3, 3, MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, true, false, true, null));
                return null;
            }
            return fail("nothing to click at " + node);
        });
    }

    private static void click(Node list, String row) throws Exception {
        click(onFx(() -> row(list, row).lookup(".fold-line")));
    }

    private static void key(Node node, KeyCode code) throws Exception {
        onFx(() -> {
            Event.fireEvent(node, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
            return null;
        });
    }

    private static void turn(String panel, CompanyTab tab) throws Exception {
        click(onFx(() -> window(panel).lookup("#tab-" + tab.name().toLowerCase(java.util.Locale.ROOT))));
    }

    /** The houses in the order they stand in, with what a column says about each. */
    private static List<String> houses(Node list) throws Exception {
        return onFx(() -> rows(list).stream().map(row -> ((Labeled) row.lookup(".list-name")).getText()).toList());
    }

    /** The reason is read whole: its last line lies inside the field, which does not roll. */
    private static void whole(Node list, String row) throws Exception {
        await("the whole reason", () -> onFx(() -> {
            Region field = (Region) row(list, row).lookup(".reading-text");
            Node words = field == null ? null : field.lookup(".text-area .text");
            return words != null && field.getHeight() > 0
                    && field.sceneToLocal(words.localToScene(words.getLayoutBounds())).getMaxY() <= field.getHeight() + 0.5;
        }));
    }

    /** The texts of the window that cannot be read whole, and those that stand outside at a side. */
    private static List<String> cut(String panel) throws Exception {
        return onFx(() -> {
            List<String> cut = new ArrayList<>();
            cut(window(panel), window(panel).localToScene(window(panel).getLayoutBounds()), cut);
            return cut;
        });
    }

    private static void cut(Node node, Bounds seen, List<String> cut) {
        if (!node.isVisible()) return;
        if (node instanceof Labeled label && label.getText() != null && !label.getText().isBlank() && label.getWidth() > 0) {
            if (label.lookup(".text") instanceof Text words && words.getText().length() < label.getText().length()) cut.add(label.getText());
            Bounds at = label.localToScene(label.getLayoutBounds());
            if (at.getMinX() < seen.getMinX() - 0.5 || at.getMaxX() > seen.getMaxX() + 0.5) cut.add("outside: " + label.getText());
        }
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) cut(child, seen, cut);
    }

    // ── What the user sees and does ───────────────────────────

    @Test void everythingAboutACompanyStandsInSixTabs() throws Exception {
        String panel = open(PanelKind.COMPANY, "DEMO-ARVX");
        part(panel, "company-profile", "Bürosoftware");
        assertEquals(List.of("Profil", "Bilanz", "Prognose", "Dividende", "Analysten", "Kennzahlen"),
                onFx(() -> Arrays.stream(CompanyTab.values()).map(tab -> ((ToggleButton) window(panel).lookup("#tab-" + tab.name().toLowerCase(java.util.Locale.ROOT)))).filter(Node::isVisible)
                        .map(Labeled::getText).toList()));

        turn(panel, CompanyTab.BALANCE);
        Node figures = part(panel, "company-balance-table", "Umsatz");
        assertEquals(CompanyTab.BALANCE, remembered(panel), "the window remembers its tab");
        click(figures, "KGV");
        assertTrue(onFx(() -> texts(open(figures).getFirst())).stream().anyMatch(text -> text.contains("wie viele Jahresgewinne die Aktie kostet")), "the figure is explained");
        click(figures, "Umsatz");
        assertEquals(List.of("Umsatz"), onFx(() -> open(figures).stream().map(row -> texts(row.lookup(".list-name")).getFirst()).toList()), "one row is open at a time");
        click(figures, "Umsatz");
        assertTrue(onFx(() -> open(figures)).isEmpty());

        turn(panel, CompanyTab.FORECAST);
        part(panel, "company-forecast", "erwartet");
        part(panel, "company-forecast", "vor 3 Monaten");
        part(panel, "company-revisions-table", "Umsatz");
        turn(panel, CompanyTab.DIVIDENDS);
        part(panel, "company-dividends", "Rendite");
        turn(panel, CompanyTab.FIGURES);
        Node spans = part(panel, "company-spans-table", "1 Woche");
        assertTrue(onFx(() -> texts(window(panel))).containsAll(List.of("Veränderung", "Tief", "Hoch", "Schwankung", "Beta")), onFx(() -> texts(window(panel))).toString());
        click(spans, "1 Jahr");
        assertEquals(1, onFx(() -> open(spans).size()));
        desk.shot("company-figures.png");
    }

    @Test void anEntryOfTheMenuLeadsToItsTab() throws Exception {
        String analysts = open(PanelKind.ANALYSTS, "DEMO-ARVX");
        part(analysts, "analyst-ratings", "Musterbank");
        assertEquals(CompanyTab.ANALYSTS, remembered(analysts));
        assertEquals(PanelKind.COMPANY, state(analysts).kind());
        assertEquals(PanelKind.ANALYSTS, state(analysts).entry(), "help and tours speak of the tab in front");
        String figures = open(PanelKind.FUNDAMENTAL_CHART, "DEMO-ARVX");
        part(figures, "company-figures", "1 Woche");
        assertNotEquals(analysts, figures, "two tabs of one company stand beside each other in two windows");
        assertEquals(CompanyTab.ANALYSTS, remembered(analysts));
    }

    @Test void ratingsAreSortedByEveryColumnAndTheOrderIsKept() throws Exception {
        String panel = open(PanelKind.ANALYSTS, "DEMO-ARVX");
        Node list = part(panel, "analyst-ratings", "Musterbank");
        assertEquals(List.of("Demo Research Nord", "Demo Research Süd", "Bankhaus Beispiel", "Musterbank", "Analyse-Kontor Demo", "Probe Securities", "Beispiel Capital", "Erfunden & Partner"),
                houses(list), "the newest first");
        click(onFx(() -> window(panel).lookup("#sort-hit_rate")));
        List<String> best = houses(list);
        assertEquals("Analyse-Kontor Demo", best.getFirst(), "83 % of six forecasts: the number stands beside it, the order knows only the rate");
        assertEquals("Beispiel Capital", best.getLast(), "nobody counts its forecasts");
        click(onFx(() -> window(panel).lookup("#sort-hit_rate")));
        assertEquals("Erfunden & Partner", houses(list).getFirst(), "the other way round");
        assertEquals("Beispiel Capital", houses(list).getLast(), "without a rate it stays at the end");
        click(onFx(() -> window(panel).lookup("#sort-house")));
        assertEquals("Analyse-Kontor Demo", houses(list).getFirst());

        // The next window, and the next start, begin with the order chosen last.
        String next = open(PanelKind.ANALYSTS, "DEMO-LMOD");
        assertEquals("Analyse-Kontor Demo", houses(part(next, "analyst-ratings", "Musterbank")).getFirst());
        await("the order is stored", () -> Files.readString(home.resolve("research").resolve("briefing").resolve("ratings.json")).contains("\"" + RatingColumn.HOUSE + "\""));
        click(onFx(() -> window(next).lookup("#sort-date")));
        assertEquals("Demo Research Nord", houses(onFx(() -> window(next).lookup("#analyst-ratings"))).getFirst());
    }

    @Test void aRatingOpensBelowItselfWithTheReasonBehindIt() throws Exception {
        String panel = open(PanelKind.ANALYSTS, "DEMO-ARVX");
        Node list = part(panel, "analyst-ratings", "Musterbank");
        click(list, "Musterbank");
        await("the reason", () -> onFx(() -> texts(row(list, "Musterbank")).stream().anyMatch(text -> text.contains("Firma, Haus und Begründung sind frei erfunden."))));
        List<String> details = onFx(() -> texts(row(list, "Musterbank")));
        assertTrue(details.containsAll(List.of("Quelle", "Musterbank Research", "Trefferquote", "55 % von 131 Prognosen", "Weitere Analysen von Musterbank")), details.toString());
        assertTrue(details.contains("Hinweis zu Interessenkonflikten"), "within reach, but not in the way: " + details);
        assertTrue(details.stream().noneMatch(text -> text.contains("hält in dieser Demo keine Aktien")), details.toString());
        whole(list, "Musterbank");
        click(onFx(() -> row(list, "Musterbank").lookupAll(".clickable").stream().filter(node -> texts(node).contains("Hinweis zu Interessenkonflikten")).findFirst().orElseThrow()));
        assertTrue(onFx(() -> texts(row(list, "Musterbank"))).stream().anyMatch(text -> text.contains("hält in dieser Demo keine Aktien")));
        List<Node> others = onFx(() -> List.copyOf(row(list, "Musterbank").lookupAll(".other-call")));
        assertTrue(!others.isEmpty() && others.size() <= 5, others.toString());
        desk.shot("company-rating.png");

        // Another order moves the open row, and a second one shuts the first.
        click(onFx(() -> window(panel).lookup("#sort-house")));
        assertEquals("Musterbank", onFx(() -> ((Labeled) open(list).getFirst().lookup(".list-name")).getText()));
        click(onFx(() -> window(panel).lookup("#sort-date")));
        click(list, "Bankhaus Beispiel");
        assertEquals(1, onFx(() -> open(list).size()));

        // A click on another share of this house shows it here, everything shut.
        await("its reason", () -> onFx(() -> !row(list, "Bankhaus Beispiel").lookupAll(".other-call").isEmpty()));
        Node call = onFx(() -> row(list, "Bankhaus Beispiel").lookup(".other-call"));
        String other = onFx(() -> texts(call).stream().filter(text -> text.matches("[A-ZÄÖÜ][a-z]+ [A-Z].*")).findFirst().orElseThrow());
        String before = onFx(() -> desk.workspace().instrument(desk.workspace().state().panel(panel).orElseThrow().selectionGroup()).orElseThrow().name());
        assertNotEquals(before, other);
        click(call);
        await("the other share", () -> onFx(() -> desk.workspace().instrument(desk.workspace().state().panel(panel).orElseThrow().selectionGroup()).orElseThrow().name().equals(other)));
        Node there = part(panel, "analyst-ratings", "Musterbank");
        await("everything is shut", () -> onFx(() -> !rows(there).isEmpty() && open(there).isEmpty()));
    }

    @Test void theKeyboardDoesWhatTheMouseDoes() throws Exception {
        String panel = open(PanelKind.ANALYSTS, "DEMO-ARVX");
        Node list = part(panel, "analyst-ratings", "Musterbank");
        onFx(() -> {
            list.requestFocus();
            return null;
        });
        key(list, KeyCode.DOWN);
        key(list, KeyCode.DOWN);
        assertTrue(onFx(() -> row(list, "Demo Research Süd").getPseudoClassStates().contains(CHOSEN)));
        assertTrue(onFx(() -> open(list)).isEmpty(), "choosing alone opens nothing");
        key(list, KeyCode.ENTER);
        assertEquals(1, onFx(() -> open(list).size()));
        key(list, KeyCode.SPACE);
        assertTrue(onFx(() -> open(list)).isEmpty());
        key(list, KeyCode.RIGHT);
        key(list, KeyCode.RIGHT);
        assertEquals(1, onFx(() -> open(list).size()), "right opens and never shuts");
        key(list, KeyCode.LEFT);
        assertTrue(onFx(() -> open(list)).isEmpty());
        key(list, KeyCode.RIGHT);
        key(list, KeyCode.ESCAPE);
        assertTrue(onFx(() -> open(list)).isEmpty());
        key(list, KeyCode.UP);
        assertTrue(onFx(() -> row(list, "Demo Research Nord").getPseudoClassStates().contains(CHOSEN)));
    }

    @Test void oldAndHardlyProvenRatingsArePalerAsFarAsTheUserWants() throws Exception {
        String panel = open(PanelKind.ANALYSTS, "DEMO-ARVX");
        Node list = part(panel, "analyst-ratings", "Musterbank");
        RatingWeight weight = desk.services().find(RatingWeight.class).orElseThrow();
        assertEquals(RatingLimits.USUAL, weight.limits());
        try {
            assertEquals(List.of("Analyse-Kontor Demo", "Erfunden & Partner"), pale(list), "six forecasts only, and more than half a year old");
            weight.change(new RatingLimits(0, 0));
            await("nothing is pale", () -> pale(list).isEmpty());
            weight.change(new RatingLimits(3, 0));
            await("half a year is old", () -> pale(list).equals(List.of("Beispiel Capital", "Erfunden & Partner")));
        } finally {
            weight.change(RatingLimits.USUAL);
        }
        assertEquals("Demo Research Nord", houses(list).getFirst(), "being pale moves no row");
    }

    private static List<String> pale(Node list) throws Exception {
        return onFx(() -> rows(list).stream().filter(row -> row.lookup(".rating-line.pale") != null).map(row -> ((Labeled) row.lookup(".list-name")).getText()).sorted().toList());
    }

    @Test void aNarrowWindowNeedsNoColumns() throws Exception {
        String panel = open(PanelKind.ANALYSTS, "DEMO-ARVX");
        desk.run(new WorkspaceCommand.MaximizePanel(panel, false));
        desk.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(20, 20, 345, 520)));
        Node list = part(panel, "analyst-ratings", "Musterbank");
        await("one menu instead of six names", () -> onFx(() -> window(panel).lookup("#company-tabs").isVisible() && !window(panel).lookup("#tab-profile").isVisible()));
        await("a menu for the order", () -> onFx(() -> window(panel).lookup("#analyst-sorting") != null && window(panel).lookup("#analyst-sorting").getParent().isVisible()
                && !window(panel).lookup("#sort-date").getParent().isVisible()));
        Node line = onFx(() -> row(list, "Demo Research Nord").lookup(".rating-line"));
        await("two lines", () -> onFx(() -> line.getBoundsInParent().getHeight() > 36));
        // Nothing is cut: every text of the line has the room it needs.
        List<String> cut = onFx(() -> line.lookupAll(".label").stream().filter(Node::isVisible).map(Labeled.class::cast)
                .filter(label -> label.getWidth() + 0.5 < Math.min(label.prefWidth(-1), label.minWidth(-1))).map(Labeled::getText).toList());
        assertEquals(List.of(), cut);
        sort(panel, RatingColumn.HIT_RATE);
        assertEquals("Analyse-Kontor Demo", houses(list).getFirst());
        desk.shot("company-narrow.png");
        sort(panel, RatingColumn.DATE);
        assertEquals("Demo Research Nord", houses(list).getFirst());
        click(list, "Musterbank");
        whole(list, "Musterbank");
    }

    @Test void nothingIsCutInTheNarrowColumnAtTheSide() throws Exception {
        String panel = open(PanelKind.COMPANY, "DEMO-LMOD");
        desk.run(new WorkspaceCommand.MaximizePanel(panel, false));
        desk.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(20, 20, 320, 620)));
        Map<CompanyTab, String> says = Map.of(CompanyTab.PROFILE, "Mitarbeiter", CompanyTab.BALANCE, "Umsatz", CompanyTab.FORECAST, "Umsatz",
                CompanyTab.DIVIDENDS, "Dividende", CompanyTab.ANALYSTS, "Musterbank", CompanyTab.FIGURES, "1 Woche");
        Map<CompanyTab, List<String>> cut = new EnumMap<>(CompanyTab.class);
        for (CompanyTab tab : CompanyTab.values()) {
            desk.call("view_set", Map.of("panel", panel, "setting", "Reiter", "value", tab.label()));
            await(tab.label(), () -> onFx(() -> texts(window(panel)).stream().anyMatch(text -> text.contains(says.get(tab)))));
            Thread.sleep(300);
            desk.shot("company-side-" + tab.name().toLowerCase(java.util.Locale.ROOT) + ".png");
            if (!cut(panel).isEmpty()) cut.put(tab, cut(panel));
        }
        assertEquals(Map.of(), cut);
    }

    /** Chooses an order in the menu that a narrow window has instead of the names of the columns. */
    private static void sort(String panel, RatingColumn column) throws Exception {
        onFx(() -> {
            ChoiceMenu<?> sorting = (ChoiceMenu<?>) window(panel).lookup("#analyst-sorting");
            sorting.getItems().stream().filter(item -> item.getText().contains(column.label())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    @Test void anIndexAndAFundShowTheirPricesOnly() throws Exception {
        String index = open(PanelKind.COMPANY, "DEMO-IX");
        part(index, "company-figures", "1 Woche");
        assertTrue(onFx(() -> window(index).lookup("#tab-balance").isDisabled()));
        assertTrue(onFx(() -> ((ToggleButton) window(index).lookup("#tab-figures")).isSelected()));
        assertTrue(onFx(() -> texts(window(index))).stream().anyMatch(text -> text.contains("Index")), onFx(() -> texts(window(index))).toString());
        assertEquals(CompanyTab.PROFILE, remembered(index), "with the next share the tab the user wanted is back");
        String fund = open(PanelKind.ANALYSTS, "DEMO-ETF1");
        part(fund, "company-figures", "1 Woche");
        assertEquals(CompanyTab.ANALYSTS, remembered(fund));
        assertTrue(onFx(() -> window(fund).lookup("#tab-analysts").isDisabled()));
    }

    @Test void aWarrantShowsTheCompanyBehindIt() throws Exception {
        String panel = open(PanelKind.COMPANY, "DEMO-TL1");
        try {
            await("the company", () -> onFx(() -> window(panel) != null && window(panel).lookup("#company-profile") != null
                    && texts(window(panel).lookup("#company-profile")).size() > 5));
        } finally {
            desk.shot("company-warrant.png");
        }
        assertFalse(onFx(() -> window(panel).lookup("#tab-balance").isDisabled()));
    }

    @Test void anAdvisorReadsTheTabAndPointsIntoTheOthers() throws Exception {
        String panel = open(PanelKind.COMPANY, "DEMO-ARVX");
        part(panel, "company-profile", "Bürosoftware");
        String read = desk.call("view_read", Map.of("panel", panel));
        assertTrue(read.contains("Im Reiter Profil") && read.contains("Reiter = Profil"), read);
        await("the figures are there", () -> desk.call("view_point", Map.of("panel", panel, "target", "KGV")).startsWith("Hervorgehoben: "));
        assertEquals(CompanyTab.BALANCE, remembered(panel), "the row stands in another tab, which comes to the front");
        Thread.sleep(400);
        onFx(() -> {
            Node row = Spotlight.get().target(), view = row;
            while (!(view instanceof ScrollPane)) view = view.getParent();
            Bounds frame = Spotlight.get().bounds(), whole = row.localToScene(row.getLayoutBounds()), seen = view.localToScene(view.getLayoutBounds());
            assertNotNull(frame, "the row is framed");
            assertEquals(Math.min(whole.getMaxY(), seen.getMaxY()), frame.getMaxY() - 3, 1.5, "down to its end, however far the list is scrolled");
            return null;
        });
        desk.shot("company-pointed.png");
        String set = desk.call("view_set", Map.of("panel", panel, "setting", "Reiter", "value", "Analysten"));
        part(panel, "analyst-ratings", "Musterbank");
        assertEquals(CompanyTab.ANALYSTS, remembered(panel), set);
        String ratings = desk.call("view_read", Map.of("panel", panel));
        assertTrue(ratings.contains("Musterbank") && ratings.contains("Trefferquote 55 % von 131 Prognosen"), ratings);
        StringBuilder all = new StringBuilder();
        for (CompanyTab tab : CompanyTab.values()) {
            desk.call("view_set", Map.of("panel", panel, "setting", "Reiter", "value", tab.label()));
            all.append(desk.call("view_read", Map.of("panel", panel))).append("\n\n");
        }
        Files.writeString(Path.of("build", "ui-preview", "company-read.txt").toAbsolutePath(), all);
        desk.call("view_point_end", Map.of());
    }
}
