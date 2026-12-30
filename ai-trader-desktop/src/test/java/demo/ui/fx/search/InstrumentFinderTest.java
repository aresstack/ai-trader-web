package demo.ui.fx.search;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.search.InstrumentDirectory;
import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.search.RankedInstrumentSearch;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.setup.access.AccessState;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.FakeAccess;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The search used by the title bar and by the windows, operated with real key presses. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class InstrumentFinderTest {
    private static final Instrument DAX = instrument("DE0008469008", "GERMANY DAX(TR)", "846900", "Index");
    private static final Instrument MDAX = instrument("DE0008467416", "GERMANY MDAX(TR)", "846741", "Index");

    /** Answers like the broker: hits in any order, some without details, well-known instruments only by their number. */
    private final Map<String, InstrumentSearchResult> answers = new ConcurrentHashMap<>();
    private final Map<String, CountDownLatch> held = new ConcurrentHashMap<>();
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private final List<Instrument> missing = Collections.synchronizedList(new ArrayList<>());
    private final ExecutorService worker = Executors.newCachedThreadPool();
    private final List<String> chosen = Collections.synchronizedList(new ArrayList<>());
    private final FakeAccess login = new FakeAccess("comdirect", AccessState.Kind.WORKS);
    private int cancelled;
    private double width = 420;
    private TextField field;
    private Popup popup;
    private InstrumentFinder finder;
    private Stage stage;
    private Robot robot;

    private static Instrument instrument(String id, String name, String wkn, String type) {
        return new Instrument(id, name, "XTR, FRA", "", "", wkn, null, List.of("XTR", "FRA"), "", type);
    }

    private static Instrument demo(int number, String name, String type) {
        return instrument("DEMO" + number, name, "DEMO0" + number, type);
    }

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        InstrumentSearchPort broker = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) {
                return find(query).instruments();
            }

            @Override public InstrumentSearchResult find(String query) {
                asked.add(query);
                CountDownLatch latch = held.get(query);
                try {
                    if (latch != null) latch.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    throw new IllegalStateException(interrupted);
                }
                InstrumentSearchResult answer = answers.get(query);
                if (answer == null) throw new IllegalStateException("Keine TBMX-Verbindung.");
                return answer;
            }

            @Override public Optional<Instrument> resolve(String instrumentId) {
                return List.of(DAX, MDAX).stream().filter(instrument -> !missing.contains(instrument) && instrument.id().equals(instrumentId)).findFirst();
            }
        };
        answers.put("dax", new InstrumentSearchResult(List.of(demo(1, "WOLKENBAU N.V.", "Aktie"), demo(2, "DAXOR BEISPIEL CORP. DL-,01", "Aktie"),
                demo(3, "GERMANY PRIME IG/TRANSPORT SVS", "Index"), demo(4, "TURBO LONG DAX 24.100", "Strukturiertes Produkt"),
                demo(5, "GERMANY PRIME IG/INSURANCE", "Index"), demo(6, "GERMANY PRIME IG/MEDIA", "Index")), 10,
                List.of("DEMO7", "DEMO8", "DEMO9", "DEMO10"), 0));
        answers.put("daxor", InstrumentSearchResult.of(List.of(demo(11, "DAXOR BEISPIEL VORZÜGE", "Aktie"), demo(2, "DAXOR BEISPIEL CORP. DL-,01", "Aktie"))));
        answers.put("DEMO02", InstrumentSearchResult.of(List.of(demo(2, "DAXOR BEISPIEL CORP. DL-,01", "Aktie"))));
        answers.put("nichts", InstrumentSearchResult.of(List.of()));
        login.check();
        Accesses.use(login.alone());
        MarketOverview overview = new MarketOverview(new RankedInstrumentSearch(broker, InstrumentDirectory::bundled),
                instrument -> List.of(), null, null, List::of);
        fx(() -> {
            field = new TextField();
            finder = new InstrumentFinder(field, overview, worker, (shown, content) -> {
                popup = shown;
                content.setPrefWidth(width);
                var bounds = field.localToScreen(field.getBoundsInLocal());
                shown.show(field, bounds.getMinX(), bounds.getMaxY() + 4);
            }, (instrument, shift, alt) -> chosen.add(instrument.name() + (shift ? " Umschalt" : "") + (alt ? " Alt" : "")));
            finder.setOnCancelled(() -> cancelled++);
            stage = new Stage();
            stage.setScene(new Scene(new VBox(8, field, new Button("Etwas anderes")), 600, 420));
            ThemeManager.get().style(stage.getScene());
            stage.show();
            stage.toFront();
            stage.requestFocus();
            field.requestFocus();
            robot = new Robot();
            return null;
        });
        await(() -> stage.isFocused() && field.isFocused());
    }

    @AfterEach void close() throws Exception {
        held.values().forEach(CountDownLatch::countDown);
        fx(() -> {
            finder.hide();
            stage.close();
            return null;
        });
        worker.shutdownNow();
        Accesses.use(null);
    }

    @Test void theStandardDaxIsFirstAndEnterTakesIt() throws Exception {
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        assertEquals(List.of("GERMANY DAX(TR)", "GERMANY MDAX(TR)", "TURBO LONG DAX 24.100", "DAXOR BEISPIEL CORP. DL-,01"),
                fx(() -> finder.hits().stream().map(Instrument::name).limit(4).toList()));
        List<String> rows = fx(this::rows);
        assertEquals("DAX Performance-Index | Index · 846900 · GERMANY DAX(TR)", rows.get(0), "the name everybody knows, below it the broker's");
        assertEquals("DAXOR BEISPIEL CORP. DL-,01 | Aktie · DEMO02", rows.get(3));
        assertEquals("[Alle 8] Aktien 2 Indizes 5 Scheine 1 (Fonds 0) (Anleihen 0) (Weitere 0)", fx(this::tabs));
        assertEquals("4 weitere Treffer ohne Angaben vom Broker", fx(() -> status().getText()));
        assertTrue(fx(() -> status().getTooltip().getText()).startsWith("4 weitere Treffer fehlen, weil der Broker"));
        for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
            fx(() -> { ThemeManager.get().preview(theme); return null; });
            Thread.sleep(200);
            fx(() -> { UiPreview.write(popup.getScene().getRoot(), "search-hits-" + theme.name().toLowerCase() + ".png"); return null; });
        }
        fx(() -> { ThemeManager.get().preview(Theme.METAL); return null; });

        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("GERMANY DAX(TR)"), chosen);
        assertFalse(fx(finder::isShowing));
        assertEquals("", fx(field::getText));
    }

    /** The way most people do it: the short name and Enter in one go, long before any hit is listed. */
    @Test void daxAndEnterOpenTheDaxAtOnce() throws Exception {
        held.put("dax", new CountDownLatch(1));
        type("dax");
        press(KeyCode.ENTER);
        assertEquals(List.of(), chosen);
        held.get("dax").countDown();
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("GERMANY DAX(TR)"), chosen);
        assertFalse(fx(finder::isShowing));
        assertEquals("", fx(field::getText));
        assertEquals(List.of("dax"), asked, "asked for once");
    }

    /** The indication goes by the name "DAX", too; without the index itself nobody can tell whether it is meant. */
    @Test void theIndicationIsNotTakenForTheDax() throws Exception {
        missing.add(DAX);
        answers.put("dax", InstrumentSearchResult.of(List.of(demo(1, "WOLKENBAU N.V.", "Aktie"), instrument("DE000GVEDAX4", "DAX", "GVEDAX", "Index"))));
        type("dax");
        press(KeyCode.ENTER);
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        assertEquals("DAX", fx(() -> finder.hits().getFirst().name()));
        assertEquals(List.of(), chosen);
    }

    @Test void theKeyboardMovesThroughTheHitsAndStaysInTheField() throws Exception {
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        press(KeyCode.DOWN);
        press(KeyCode.DOWN);
        press(KeyCode.UP);
        press(KeyCode.UP);
        press(KeyCode.UP);
        press(KeyCode.DOWN);
        // Typing goes on while the hits are open.
        press(KeyCode.LEFT);
        assertTrue(fx(field::isFocused));
        assertEquals(2, fx(field::getCaretPosition));
        press(KeyCode.ALT, KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("GERMANY MDAX(TR) Alt"), chosen);

        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        for (int i = 0; i < 12; i++) press(KeyCode.DOWN);
        press(KeyCode.SHIFT, KeyCode.ENTER);
        await(() -> chosen.size() == 2);
        assertEquals("WOLKENBAU N.V. Umschalt", chosen.get(1), "the last hit, reached by scrolling");
    }

    @Test void aTabShowsOneKindAndLeavesTheKeyboardInTheField() throws Exception {
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        click("Indizes");
        assertEquals("Alle 8 Aktien 2 [Indizes 5] Scheine 1 (Fonds 0) (Anleihen 0) (Weitere 0)", fx(this::tabs));
        assertEquals("GERMANY DAX(TR)", fx(() -> finder.hits().getFirst().name()), "in the same order as before");
        assertEquals(5, fx(() -> finder.hits().size()));
        for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
            fx(() -> { ThemeManager.get().preview(theme); return null; });
            Thread.sleep(200);
            fx(() -> { UiPreview.write(popup.getScene().getRoot(), "search-tab-" + theme.name().toLowerCase() + ".png"); return null; });
        }
        fx(() -> { ThemeManager.get().preview(Theme.METAL); return null; });
        click("Fonds");
        assertEquals(5, fx(() -> finder.hits().size()), "there is nothing in it");
        click("Scheine");
        assertEquals(List.of("TURBO LONG DAX 24.100"), fx(() -> finder.hits().stream().map(Instrument::name).toList()));
        assertTrue(fx(() -> finder.isShowing() && field.isFocused()));
        assertEquals(List.of(), chosen);
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("TURBO LONG DAX 24.100"), chosen);

        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        assertTrue(fx(this::tabs).startsWith("[Alle 8]"), "every search starts with all of them");
    }

    @Test void aChosenTabStaysWhileTheTextChanges() throws Exception {
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        click("Scheine");
        type("or");
        await(() -> finder.hits().size() == 2);
        assertEquals("[Alle 2] Aktien 2 (Indizes 0) (Scheine 0) (Fonds 0) (Anleihen 0) (Weitere 0)", fx(this::tabs), "better all hits than none");
        press(KeyCode.BACK_SPACE);
        press(KeyCode.BACK_SPACE);
        // The index would be opened at once; but the user is looking for something else by now.
        press(KeyCode.ENTER);
        await(() -> finder.hits().size() == 1);
        assertEquals("Alle 8 Aktien 2 Indizes 5 [Scheine 1] (Fonds 0) (Anleihen 0) (Weitere 0)", fx(this::tabs));
        assertEquals(List.of(), chosen);
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("TURBO LONG DAX 24.100"), chosen);
    }

    /** The narrowest list is the one in the windows. */
    @Test void theTabsFitIntoTheListOfAWindow() throws Exception {
        width = 360;
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
            fx(() -> { ThemeManager.get().preview(theme); return null; });
            Thread.sleep(200);
            fx(() -> {
                Parent root = popup.getScene().getRoot();
                UiPreview.write(root, "search-tabs-narrow-" + theme.name().toLowerCase() + ".png");
                for (Node tab : root.lookupAll(".hit-tab")) {
                    assertTrue(tab.getLayoutBounds().getWidth() >= tab.prefWidth(-1), ((Label) tab).getText() + " is cut off");
                }
                return null;
            });
        }
        fx(() -> { ThemeManager.get().preview(Theme.METAL); return null; });
    }

    @Test void enterNeverTakesAHitOfAnotherText() throws Exception {
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        held.put("daxor", new CountDownLatch(1));
        type("or");
        assertTrue(fx(finder::isShowing));
        assertEquals("GERMANY DAX(TR)", fx(() -> finder.hits().getFirst().name()), "the hits for the first letters are still there");
        press(KeyCode.ENTER);
        assertEquals(List.of(), chosen);
        held.get("daxor").countDown();
        await(() -> finder.hits().size() == 2);
        assertEquals(List.of(), chosen, "two hits: the user decides");
        String best = fx(() -> finder.hits().getFirst().name());
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of(best), chosen);
    }

    @Test void aNumberIsTakenAtOnceButOnlyAfterEnter() throws Exception {
        type("DEMO02");
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("DAXOR BEISPIEL CORP. DL-,01"), chosen);
        assertFalse(fx(finder::isShowing));

        type("DEMO02");
        await(() -> finder.isShowing() && finder.hits().size() == 1);
        assertEquals(1, chosen.size(), "typing alone opens nothing");
        assertTrue(fx(this::tabs).startsWith("[Alle 1] Aktien 1"));
        assertFalse(fx(() -> status().isVisible()), "nothing is missing");
    }

    @Test void escapeEndsTheSearchAndALateAnswerChangesNothing() throws Exception {
        held.put("dax", new CountDownLatch(1));
        type("dax");
        await(() -> finder.isShowing() && status().getText().equals("Suche läuft …"));
        press(KeyCode.ESCAPE);
        await(() -> cancelled == 1);
        assertFalse(fx(finder::isShowing));
        assertEquals("", fx(field::getText));
        held.get("dax").countDown();
        Thread.sleep(500);
        assertFalse(fx(finder::isShowing));
        assertEquals(List.of(), chosen);
    }

    @Test void whatWentWrongIsSaidInPlace() throws Exception {
        type("nichts");
        await(() -> finder.isShowing() && status().getText().equals("Keine Treffer"));
        fx(() -> { field.selectAll(); return null; });
        type("unbekannt");
        await(() -> finder.isShowing() && status().getText().equals("Nicht verbunden"));
        assertNull(fx(() -> status().getTooltip()));
        // A press elsewhere closes the hits.
        fx(() -> { stage.getScene().lookup(".button").requestFocus(); return null; });
        await(() -> !finder.isShowing());
    }

    @Test void signedOutTheLoginIsOneClickAwayAndTheSearchGoesOnAfterIt() throws Exception {
        login.answers(AccessState.Kind.SIGNED_OUT);
        login.with("Anmelden", () -> {
            answers.put("unbekannt", answers.get("daxor"));
            login.becomes(AccessState.Kind.WORKS);
        });
        type("unbekannt");
        await(() -> finder.isShowing() && popup.getScene().getRoot().lookup("#access-hint-comdirect").getParent().isVisible());
        assertFalse(fx(() -> status().isVisible()), "said once, not twice");
        click(fx(() -> popup.getScene().getRoot().lookup("#access-hint-comdirect .hyperlink")));
        await(() -> !finder.hits().isEmpty());
        assertTrue(fx(finder::isShowing));
        assertEquals("unbekannt", fx(field::getText));
        assertFalse(fx(() -> popup.getScene().getRoot().lookup("#access-hint-comdirect").getParent().isVisible()));
    }

    // ── What can be done with a hit ────────────────────────────

    /** The right-click opens nothing and ends nothing; only what is chosen in the menu does. */
    @Test void aRightClickOffersWhatCanBeDoneWithAHit() throws Exception {
        InstrumentActions actions = new InstrumentActions();
        actions.register("alarm", 200, target -> {
            MenuItem alarm = new MenuItem("Alarm …");
            alarm.setOnAction(event -> chosen.add("Alarm auf " + target.instrument().name() + (target.owner() == field ? "" : ", geht mit den Treffern unter")));
            return List.of(alarm);
        });
        ResearchServices services = new ResearchServices();
        services.provide(InstrumentActions.class, actions);
        fx(() -> { finder.offerActions(services); return null; });
        offerTheProgram();
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());

        click(fx(() -> row("Marktübersicht")), MouseButton.SECONDARY);
        assertNull(fx(InstrumentFinderTest::menu), "a window is no security");
        click(fx(() -> row("DAX Performance-Index")), MouseButton.SECONDARY);
        await(() -> menu() != null);
        assertEquals(List.of("Chart öffnen", "Alarm …"), fx(() -> menu().getItems().stream().map(MenuItem::getText).filter(Objects::nonNull).toList()));
        assertTrue(fx(finder::isShowing));

        // Escape takes back the last step only, and the keyboard goes on as before.
        press(KeyCode.ESCAPE);
        await(() -> menu() == null);
        assertTrue(fx(finder::isShowing));
        assertEquals(0, cancelled);
        press(KeyCode.LEFT);
        assertEquals(2, fx(field::getCaretPosition));

        click(fx(() -> row("DAX Performance-Index")), MouseButton.SECONDARY);
        await(() -> menu() != null);
        click(fx(() -> entry("Alarm …")));
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("Alarm auf GERMANY DAX(TR)"), chosen);
        await(() -> !finder.isShowing());
        assertEquals("", fx(field::getText));
        assertEquals(1, cancelled, "whoever has chosen something is done with searching");

        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        click(fx(() -> row("DAX Performance-Index")), MouseButton.SECONDARY);
        await(() -> menu() != null);
        click(fx(() -> entry("Chart öffnen")));
        await(() -> chosen.size() == 2);
        assertEquals("GERMANY DAX(TR)", chosen.get(1));
    }

    /** Where a security is only to be chosen, e.g. for an alarm, there is nothing else to do with it. */
    @Test void withoutActionsThereIsNoMenu() throws Exception {
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        click(fx(() -> row("DAX Performance-Index")), MouseButton.SECONDARY);
        assertNull(fx(InstrumentFinderTest::menu));
        assertTrue(fx(finder::isShowing));
        assertEquals(List.of(), chosen);
    }

    private static ContextMenu menu() {
        return Window.getWindows().stream().filter(window -> window instanceof ContextMenu menu && menu.isShowing()).map(ContextMenu.class::cast).findFirst().orElse(null);
    }

    private static Node entry(String text) {
        return menu().getSkin().getNode().lookupAll(".menu-item").stream()
                .filter(item -> item.lookupAll(".label").stream().anyMatch(label -> text.equals(((Label) label).getText()))).findFirst().orElseThrow();
    }

    /** The hit whose first line says this. */
    private Node row(String name) {
        Parent root = popup.getScene().getRoot();
        root.applyCss();
        root.layout();
        return root.lookupAll(".search-hit").stream().filter(cell -> !((ListCell<?>) cell).isEmpty()
                && cell.lookupAll(".label").stream().anyMatch(label -> name.equals(((Label) label).getText()))).findFirst().orElseThrow();
    }

    // ── What the program itself offers ─────────────────────────

    /** Offers a window, a command and a term beside the securities, as the search in the title bar does. */
    private void offerTheProgram() throws Exception {
        List<ProgramEntry> entries = List.of(
                new ProgramEntry("Fenster", "Depot", "Was du hältst und was es wert ist.", List.of("Bestand"), () -> chosen.add("Depot offen")),
                new ProgramEntry("Fenster", "Marktübersicht", "Indizes mit ihren Mitgliedern.", List.of("DAX"), () -> chosen.add("Übersicht offen")),
                new ProgramEntry("Befehl", "Fenster anordnen", "Strg+1", List.of(), () -> chosen.add("angeordnet")));
        ProgramSearch program = new ProgramSearch();
        program.register("desk", 100, () -> entries);
        fx(() -> { finder.alsoFind(program, ProgramEntry::open); return null; });
        answers.put("depot", InstrumentSearchResult.of(List.of(demo(21, "DEPOTBANK BEISPIEL AG", "Aktie"), demo(22, "MUSTER DEPOT FONDS", "Fonds"))));
        answers.put("bestand", InstrumentSearchResult.of(List.of()));
        answers.put("anordnen", InstrumentSearchResult.of(List.of()));
    }

    @Test void theNameOfAWindowIsOnTopAndEnterOpensIt() throws Exception {
        offerTheProgram();
        type("depot");
        await(() -> finder.isShowing() && finder.hits().size() == 2);
        assertEquals(List.of("Depot | Was du hältst und was es wert ist.", "MUSTER DEPOT FONDS | Fonds · DEMO022", "DEPOTBANK BEISPIEL AG | Aktie · DEMO021"),
                fx(this::rows));
        assertEquals("[Alle 3] Aktien 1 (Indizes 0) (Scheine 0) Fonds 1 (Anleihen 0) (Weitere 0) Programm 1", fx(this::tabs));
        for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
            fx(() -> { ThemeManager.get().preview(theme); return null; });
            Thread.sleep(200);
            fx(() -> { UiPreview.write(popup.getScene().getRoot(), "search-program-" + theme.name().toLowerCase() + ".png"); return null; });
        }
        fx(() -> { ThemeManager.get().preview(Theme.METAL); return null; });
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("Depot offen"), chosen);
        assertFalse(fx(finder::isShowing));
        assertEquals("", fx(field::getText));
    }

    @Test void aSecurityThatIsMeantStaysBeforeTheProgram() throws Exception {
        offerTheProgram();
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        List<String> rows = fx(this::rows);
        assertTrue(rows.get(0).startsWith("DAX Performance-Index |"), rows.toString());
        assertTrue(rows.get(1).startsWith("Marktübersicht |"), rows.toString());
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        type("dax");
        press(KeyCode.ENTER);
        await(() -> chosen.size() == 2);
        assertEquals(List.of("GERMANY DAX(TR)", "GERMANY DAX(TR)"), chosen, "with the hits on screen and long before them");
    }

    @Test void theTabWithTheProgramShowsNothingElse() throws Exception {
        offerTheProgram();
        type("dax");
        await(() -> finder.isShowing() && !finder.hits().isEmpty());
        click("Programm");
        assertEquals(List.of("Marktübersicht | Indizes mit ihren Mitgliedern."), fx(this::rows));
        assertEquals(List.of(), fx(finder::hits), "no securities there");
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("Übersicht offen"), chosen);
    }

    /** Pressed in one go with the text, Enter opens only what nobody can doubt. */
    @Test void enterOpensAWindowAtOnceWhenNoSecurityIsCalledSo() throws Exception {
        offerTheProgram();
        type("depot");
        press(KeyCode.ENTER);
        await(() -> finder.isShowing() && finder.hits().size() == 2);
        assertEquals(List.of(), chosen, "two securities have the word in their names: the user decides");
        press(KeyCode.ESCAPE);

        // The only security is taken, although the program has something with a part of the word.
        answers.put("anordnen", InstrumentSearchResult.of(List.of(demo(23, "ANORDNEN BEISPIEL AG", "Aktie"))));
        type("anordnen");
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals("ANORDNEN BEISPIEL AG", chosen.removeFirst());

        answers.put("anordnen", InstrumentSearchResult.of(List.of()));
        answers.put("depot", InstrumentSearchResult.of(List.of()));
        type("depot");
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("Depot offen"), chosen);

        // Another word for it is no name; and a part of a name even less.
        type("bestand");
        press(KeyCode.ENTER);
        await(() -> finder.isShowing() && status().getText().equals("Kein Wertpapier gefunden"));
        assertEquals(1, chosen.size());
        press(KeyCode.ENTER);
        await(() -> chosen.size() == 2);
        type("anordnen");
        await(() -> finder.isShowing() && status().getText().equals("Kein Wertpapier gefunden"));
        assertEquals(List.of("Fenster anordnen | Strg+1"), fx(this::rows));
    }

    @Test void theProgramIsFoundWithoutAConnection() throws Exception {
        offerTheProgram();
        answers.remove("depot");
        type("depot");
        await(() -> finder.isShowing() && status().getText().equals("Nicht verbunden"));
        assertEquals(List.of("Depot | Was du hältst und was es wert ist."), fx(this::rows));
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        type("depot");
        press(KeyCode.ENTER);
        await(() -> chosen.size() == 2);
        assertEquals(List.of("Depot offen", "Depot offen"), chosen);
    }

    @Test void signedOutTheProgramIsFoundAndTheLoginStaysOneClickAway() throws Exception {
        offerTheProgram();
        answers.remove("depot");
        login.answers(AccessState.Kind.SIGNED_OUT);
        type("depot");
        await(() -> finder.isShowing() && popup.getScene().getRoot().lookup("#access-hint-comdirect").getParent().isVisible());
        assertEquals(List.of("Depot | Was du hältst und was es wert ist."), fx(this::rows));
        assertFalse(fx(() -> status().isVisible()));
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("Depot offen"), chosen);
    }

    /** While the broker is slow, Enter still means what will be found; a press on the row or the arrow keys mean the window. */
    @Test void aWindowCanBeChosenWhileTheSearchIsRunning() throws Exception {
        offerTheProgram();
        held.put("depot", new CountDownLatch(1));
        type("depot");
        await(() -> finder.isShowing() && status().getText().equals("Suche läuft …"));
        assertEquals(List.of("Depot | Was du hältst und was es wert ist."), fx(this::rows));
        press(KeyCode.ENTER);
        assertEquals(List.of(), chosen);
        press(KeyCode.DOWN);
        press(KeyCode.ENTER);
        await(() -> !chosen.isEmpty());
        assertEquals(List.of("Depot offen"), chosen);
        held.get("depot").countDown();
        Thread.sleep(300);
        assertFalse(fx(finder::isShowing), "the late answer changes nothing");
    }

    /** The tabs above the hits: the open one in square brackets, those that cannot be opened in round ones. */
    private String tabs() {
        return popup.getScene().getRoot().lookupAll(".hit-tab").stream().map(node -> (Label) node).map(tab -> {
            String text = tab.getText() + " " + ((Label) tab.getGraphic()).getText();
            List<String> states = tab.getPseudoClassStates().stream().map(PseudoClass::getPseudoClassName).toList();
            return states.contains("selected") ? "[" + text + "]" : states.contains("empty") ? "(" + text + ")" : text;
        }).collect(Collectors.joining(" "));
    }

    private void click(String tab) throws Exception {
        click(fx(() -> popup.getScene().getRoot().lookupAll(".hit-tab").stream().filter(found -> ((Label) found).getText().equals(tab)).findFirst().orElseThrow()));
    }

    private void click(Node node) throws Exception {
        click(node, MouseButton.PRIMARY);
    }

    private void click(Node node, MouseButton button) throws Exception {
        fx(() -> {
            Bounds bounds = node.localToScreen(node.getBoundsInLocal());
            robot.mouseMove(bounds.getCenterX(), bounds.getCenterY());
            return null;
        });
        for (boolean down : List.of(true, false)) {
            Thread.sleep(50);
            fx(() -> {
                if (down) robot.mousePress(button);
                else robot.mouseRelease(button);
                return null;
            });
        }
        Thread.sleep(100);
        fx(() -> null);
    }

    private Label status() {
        return (Label) popup.getScene().getRoot().lookup(".caption");
    }

    /** Name and second line of the visible hits, from top to bottom. */
    private List<String> rows() {
        Parent root = popup.getScene().getRoot();
        root.applyCss();
        root.layout();
        return root.lookupAll(".search-hit").stream().map(node -> (ListCell<?>) node).filter(cell -> !cell.isEmpty())
                .sorted(Comparator.comparingInt(ListCell::getIndex)).map(cell -> {
                    // What the program offers has a word about its kind beside its lines.
                    Parent shown = (Parent) cell.getGraphic();
                    List<Node> lines = List.copyOf((shown instanceof VBox ? shown : (Parent) shown.getChildrenUnmodifiable().getFirst())
                            .getChildrenUnmodifiable());
                    return ((Label) lines.get(0)).getText() + " | " + ((Label) lines.get(1)).getText();
                }).toList();
    }

    private void type(String text) throws Exception {
        for (char letter : text.toCharArray()) {
            KeyCode code = KeyCode.getKeyCode(String.valueOf(Character.toUpperCase(letter)));
            if (Character.isUpperCase(letter)) press(KeyCode.SHIFT, code);
            else press(code);
        }
    }

    /** Presses the keys one after the other and lets them go in the opposite order. */
    private void press(KeyCode... keys) throws Exception {
        for (KeyCode key : keys) fx(() -> { robot.keyPress(key); return null; });
        for (int i = keys.length - 1; i >= 0; i--) {
            KeyCode key = keys[i];
            fx(() -> { robot.keyRelease(key); return null; });
        }
        Thread.sleep(30);
        fx(() -> null);
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!fx(condition)) {
            assertTrue(System.nanoTime() < end, "nothing happened in time");
            Thread.sleep(20);
        }
    }

    private static <T> T fx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
