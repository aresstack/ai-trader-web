package demo.ui.fx.present;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.window.DockPane;
import demo.ui.fx.window.DockWidget;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleRole;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an advisor reads, sets, presses and frames in a window it was told nothing about: a made-up search form. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PanelReaderTest {
    private Stage stage;
    private final List<String> done = new ArrayList<>();
    /** The entries of the menu "Optionen" at the window's frame. */
    private List<MenuItem> menu;
    private TextField target;
    private DatePicker from;
    private DatePicker to;
    private ComboBox<String> kind;
    private PasswordField secret;
    private Button search;
    private Button send;
    private MenuButton more;
    private TableView<String[]> table;

    @BeforeEach void aWindow() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        onFx(() -> {
            target = new TextField();
            from = new DatePicker();
            to = new DatePicker();
            kind = new ComboBox<>();
            secret = new PasswordField();
            search = AdvisorMay.press(new Button("Suchen"));
            send = new Button("Senden");
            more = new MenuButton("Mehr");
            table = new TableView<>();
            GridPane form = new GridPane();
            form.addRow(0, new Label("Kursziel:"), target);
            form.addRow(1, new Label("Laufzeit"), new HBox(from, new Label("bis"), to));
            kind.getItems().setAll("", "Call", "Put");
            form.addRow(2, new Label("Art"), kind);
            form.addRow(3, new Label("Kennwort"), secret);
            secret.setText("streng-geheim");
            search.setOnAction(event -> done.add("gesucht"));
            send.setOnAction(event -> done.add("gesendet"));
            CheckMenuItem quiet = new CheckMenuItem("Leise");
            Menu columns = new Menu("Spalten");
            columns.getItems().setAll(new RadioMenuItem("Kurz"), new RadioMenuItem("Lang"));
            more.getItems().setAll(new MenuItem("Drucken …"), new MenuItem("Speichern …  Strg+S"));
            table.getColumns().add(column("Name", 0));
            table.getColumns().add(column("Kurs", 1));
            TableColumn<String[], String> chart = column("", 0);
            chart.setCellFactory(unused -> new TableCell<>() {
                @Override protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    Label sign = new Label("▲");
                    sign.setTooltip(new Tooltip("Im Chart ansehen"));
                    setGraphic(empty ? null : sign);
                }
            });
            table.getColumns().add(chart);
            table.getItems().setAll(List.of(new String[] {"TEST Alpha", "1,20"}, new String[] {"TEST Beta", "3,40"}));
            VBox window = new VBox(8, form, new CheckBox("Nur mit Umsatz"), new HBox(8, search, send, more), table);
            stage = new Stage();
            stage.setScene(new Scene(new StackPane(window), 700, 500));
            stage.show();
            menu = new ArrayList<>(List.of(new MenuItem("Als CSV exportieren …"), quiet, columns));
            return null;
        });
        Thread.sleep(300);
    }

    @AfterEach void away() throws Exception {
        onFx(() -> {
            Spotlight.get().clear();
            stage.close();
            return null;
        });
    }

    @Test void readsAWindowByTheWordsOnIt() throws Exception {
        String text = onFx(() -> look(true).describe(10, 1, ""));

        assertTrue(text.contains("  Kursziel = leer · Textfeld"), text);
        assertTrue(text.contains("  Laufzeit = leer · Datum"), text);
        assertTrue(text.contains("  Laufzeit bis = leer · Datum"), text);
        assertTrue(text.contains("  Art = leer · zur Wahl: leer, Call, Put"), text);
        assertTrue(text.contains("  Nur mit Umsatz = aus · an/aus"), text);
        assertTrue(text.contains("  Leise = aus · an/aus"), text);
        assertTrue(text.contains("  Spalten = nichts · zur Wahl: Kurz, Lang"), text);
        assertTrue(text.contains("Knöpfe, die du drücken darfst (view_press): Suchen\n"), text);
        assertTrue(text.contains("Knöpfe, die der Nutzer drückt (zeigen mit view_point): Senden · Mehr (Menü: Drucken …, Speichern …)\n"), text);
        assertTrue(text.contains("Im Menü „Optionen“ am Fensterrahmen: Als CSV exportieren …\n"), text);
        assertTrue(text.contains("Tabelle (2 Zeilen) · Spalten: Name | Kurs · Knöpfe in jeder Zeile: Im Chart ansehen"), text);
        assertTrue(text.contains("  2: TEST Beta | 3,40"), text);
    }

    @Test void aNameWithoutRoomIsReadInFull() throws Exception {
        Label narrow = new Label("TEST Vers.");
        onFx(() -> {
            ((VBox) search.getParent().getParent()).getChildren().add(narrow);
            AdvisorMay.read(narrow, "TEST Versicherung AG");
            return null;
        });
        assertTrue(onFx(() -> look(true).describe(10, 1, "")).contains("TEST Versicherung AG"));
        onFx(() -> {
            AdvisorMay.read(narrow, null);
            return null;
        });
        String own = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(own.contains("TEST Vers.") && !own.contains("TEST Versicherung AG"), own);
    }

    @Test void whatIsTypedBlindIsNeitherReadNorSet() throws Exception {
        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertFalse(text.contains("streng-geheim") || text.contains("Kennwort ="), text);
        assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).set("Kennwort", "anders")));
        assertFalse(onFx(() -> PanelReader.textOf(stage.getScene().getRoot())).contains("streng-geheim"));
        assertEquals("streng-geheim", onFx(secret::getText));
    }

    @Test void setsWhatTheUserWouldSet() throws Exception {
        assertEquals("Kursziel steht jetzt auf „12,5“.", onFx(() -> look(true).set("kursziel", "12,5")));
        onFx(() -> look(true).set("Laufzeit bis", "31.12.2027"));
        assertEquals(LocalDate.of(2027, 12, 31), onFx(to::getValue));
        assertNull(onFx(from::getValue), "the other date stays as it was");
        onFx(() -> look(true).set("Art", "Put"));
        assertEquals("Put", onFx(kind::getValue));
        onFx(() -> look(true).set("Art", "leer"));
        assertEquals("", onFx(kind::getValue));
        onFx(() -> look(true).set("Kursziel", "leer"));
        assertEquals("", onFx(target::getText));
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).set("Art", "Aktie")));
        assertTrue(unknown.getMessage().contains("Zur Wahl: leer, Call, Put"), unknown.getMessage());
        IllegalArgumentException none = assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).set("Hebel", "5")));
        assertTrue(none.getMessage().contains("Es gibt: Spalten, Leise, Kursziel, Laufzeit, Laufzeit bis, Art, Nur mit Umsatz"), none.getMessage());
    }

    @Test void pressesOnlyWhatTheWindowHandedOver() throws Exception {
        onFx(() -> {
            look(true).reader().press("Suchen").orElseThrow().press();
            return null;
        });
        assertEquals(List.of("gesucht"), done);
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> onFx(() -> {
            look(true).reader().press("Senden").orElseThrow().press();
            return null;
        }));
        assertTrue(refused.getMessage().contains("drückt nur der Nutzer selbst"), refused.getMessage());
        onFx(() -> {
            search.setDisable(true);
            return null;
        });
        assertThrows(IllegalArgumentException.class, () -> onFx(() -> {
            look(true).reader().press("Suchen").orElseThrow().press();
            return null;
        }));
        assertEquals(List.of("gesucht"), done);
        // A window that is only shown names no button to press at all.
        String shown = onFx(() -> look(false).describe(10, 1, ""));
        assertFalse(shown.contains("view_press"), shown);
    }

    @Test void pointsAtFieldsButtonsRowsAndCells() throws Exception {
        assertTrue(onFx(() -> look(true).point("Kursziel", "")).startsWith("Hervorgehoben: die Einstellung „Kursziel“"));
        framed(target);
        assertEquals("Hervorgehoben: der Knopf „Senden“.", onFx(() -> look(true).point("Senden", "")));
        framed(send);
        assertEquals(List.of(), done, "pointing presses nothing");
        assertEquals("Hervorgehoben: Zeile 2 in Tabelle: TEST Beta | 3,40", onFx(() -> look(true).point("beta", "")));
        Bounds row = framed(table);
        Bounds headings = onFx(() -> {
            Node header = table.lookup(".column-header-background");
            return header.localToScene(header.getLayoutBounds());
        });
        assertTrue(row.getMinY() > headings.getMaxY(), "the row, not the headings above it: " + row + " under " + headings);
        assertEquals("Hervorgehoben: „Kurs“ in Zeile 2: 3,40. Die ganze Zeile: TEST Beta | 3,40", onFx(() -> look(true).point("Zeile 2 > Kurs", "")));
        Bounds cell = framed(table);
        assertTrue(cell.getWidth() < row.getWidth() / 2, "one cell, not the row: " + cell + " in " + row);
        assertTrue(onFx(() -> look(true).point("Zeile 1 > Im Chart ansehen", "")).startsWith("Hervorgehoben: „Im Chart ansehen“ in Zeile 1"));
        assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).point("Hebel", "")));
    }

    @Test void whatIsOnlyAChoiceIsShownWhereItIsChosen() throws Exception {
        String said = onFx(() -> look(true).point("Put", ""));
        assertTrue(said.startsWith("Hervorgehoben: die Einstellung „Art“") && said.endsWith("Dort steht „Put“ zur Wahl."), said);
        framed(kind);
        // A name the window does not have: the ones much like it are offered at once.
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).point("Höchstes Kursziel", "")));
        assertEquals("„Höchstes Kursziel“ finde ich in diesem Fenster nicht. Ähnlich heißen: Kursziel, Kurs. view_read zeigt, was es gibt.", unknown.getMessage());
    }

    @Test void theAnswerSaysWhatBecameOfAnEntry() throws Exception {
        onFx(() -> {
            target.setText("70");
            AdvisorMay.refuses(target, () -> target.getText().startsWith("7") ? "" : "Das ist zu weit weg.");
            return null;
        });
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).became("Kursziel", "900", "70", look(true).set("Kursziel", "900"))));
        assertEquals("„Kursziel“ nimmt „900“ nicht an: Das ist zu weit weg. Es steht wieder auf „70“.", refused.getMessage());
        assertEquals("70", onFx(target::getText));
        // The window may show more than was typed into it.
        String said = onFx(() -> look(true).set("Kursziel", "75"));
        onFx(() -> {
            target.setText("75 € (+7 %)");
            return null;
        });
        assertEquals("Kursziel steht jetzt auf „75 € (+7 %)“.", onFx(() -> look(true).became("Kursziel", "75", "70", said)));
        // Most windows only mark what they do not take.
        onFx(() -> {
            AdvisorMay.refuses(target, null);
            target.getStyleClass().add("invalid");
            return null;
        });
        refused = assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).became("Kursziel", "viel", "", "")));
        assertEquals("„Kursziel“ nimmt „viel“ nicht an. Es steht wieder auf „leer“.", refused.getMessage());
        assertEquals("Art steht jetzt auf „Put“.", onFx(() -> look(true).became("Art", "Put", "Call", look(true).set("Art", "Put"))));
    }

    @Test void whatLiesBehindAnotherWindowHasNoFrame() throws Exception {
        Label sought = new Label("Kursziel 70 €");
        DockPane desk = onFx(() -> {
            DockPane all = new DockPane();
            DockWidget front = new DockWidget("Vorn", new Label("TEST"));
            all.getChildren().setAll(new DockWidget("Hinten", new StackPane(sought)), front);
            stage.getScene().setRoot(new StackPane(all));
            all.getChildren().get(0).resizeRelocate(10, 10, 400, 300);
            front.resizeRelocate(420, 10, 200, 300);
            Spotlight.get().show(sought, sought::getLayoutBounds, null);
            return all;
        });
        Bounds whole = framed(sought);
        onFx(() -> {
            Node behind = desk.getChildren().get(0), front = desk.getChildren().get(1);
            front.resizeRelocate(0, 0, 500, 400);
            Spotlight.get().place();
            assertNull(Spotlight.get().bounds(), "hidden by the window above it");
            behind.toFront();
            Spotlight.get().place();
            assertEquals(whole, Spotlight.get().bounds(), "there again as soon as it can be seen");
            front.toFront();
            Bounds text = sought.localToScene(sought.getLayoutBounds());
            front.resizeRelocate(text.getCenterX(), 0, 400, 400);
            Spotlight.get().place();
            assertEquals(whole.getWidth() / 2, Spotlight.get().bounds().getWidth(), 6, "only the half that can be seen");
            return null;
        });
    }

    @Test void theFrameGoesRoundWhatWasScrolledTo() throws Exception {
        List<Label> lines = new ArrayList<>();
        ScrollPane sheet = onFx(() -> {
            VBox all = new VBox();
            for (int i = 0; i < 60; i++) lines.add(new Label("TEST " + i));
            all.getChildren().setAll(lines);
            ScrollPane pane = new ScrollPane(all);
            stage.getScene().setRoot(new StackPane(pane));
            pane.applyCss();
            pane.layout();
            pane.setVvalue(1);
            Spotlight.get().show(lines.get(59), lines.get(59)::getLayoutBounds, null);
            return pane;
        });
        Bounds last = framed(lines.get(59));
        onFx(() -> {
            Bounds line = lines.get(59).localToScene(lines.get(59).getLayoutBounds()), view = sheet.localToScene(sheet.getLayoutBounds());
            assertTrue(view.contains(line), "the end of the sheet is in sight: " + line + " in " + view);
            assertEquals(line.getHeight() + 6, last.getHeight(), 1.5, "the whole line is framed");
            // The first line is scrolled out, so the window scrolls to it.
            Spotlight.get().show(lines.get(0), lines.get(0)::getLayoutBounds, null);
            assertEquals(0, sheet.getVvalue(), 0.001);
            assertTrue(Spotlight.get().rolled() < 0, "and says that it was further up");
            assertNotNull(Spotlight.get().bounds(), "framed at once");
            // What the user scrolls to is theirs, and what is out of sight has no frame.
            sheet.fireEvent(wheel());
            sheet.setVvalue(1);
            Spotlight.get().place();
            assertEquals(1, sheet.getVvalue(), 0.001);
            assertNull(Spotlight.get().bounds());
            return null;
        });
    }

    private static ScrollEvent wheel() {
        return new ScrollEvent(ScrollEvent.SCROLL, 0, 0, 0, 0, false, false, false, false, false, false, 0, -40, 0, -40,
                ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null);
    }

    @Test void whatIsPointedAtComesIntoSight() throws Exception {
        VBox outer = new VBox(), inner = new VBox();
        Label sought = new Label("Kursziel 70 €");
        Region buttons = new Region();
        ScrollPane sheet = onFx(() -> {
            for (int i = 0; i < 40; i++) inner.getChildren().add(new Label("TEST innen " + i));
            inner.getChildren().add(30, sought);
            ScrollPane low = new ScrollPane(inner);
            low.setMinHeight(120);
            low.setMaxHeight(120);
            for (int i = 0; i < 60; i++) outer.getChildren().add(new Label("TEST außen " + i));
            outer.getChildren().add(50, low);
            ScrollPane pane = new ScrollPane(outer);
            // Buttons that stay in reach over the lower edge, as in the order window.
            buttons.setMinHeight(60);
            buttons.setMaxHeight(60);
            StackPane.setAlignment(buttons, javafx.geometry.Pos.BOTTOM_CENTER);
            stage.getScene().setRoot(new StackPane(pane, buttons));
            stage.setHeight(400);
            // The skins put what is in the panes into the window.
            for (int i = 0; i < 2; i++) {
                stage.getScene().getRoot().applyCss();
                stage.getScene().getRoot().layout();
            }
            Spotlight.get().show(sought, sought::getLayoutBounds, null);
            return pane;
        });
        await("framed in a pane within a pane", () -> onFx(() -> Spotlight.get().bounds() != null));
        Callable<Boolean> clear = () -> onFx(() -> {
            Bounds seen = Spotlight.get().bounds(), text = sought.localToScene(sought.getLayoutBounds());
            return seen != null && seen.contains(text) && text.getMaxY() <= buttons.localToScene(buttons.getLayoutBounds()).getMinY()
                    && text.getMinY() >= sheet.localToScene(sheet.getLayoutBounds()).getMinY();
        });
        await("whole, and not behind the buttons", clear);
        assertTrue(onFx(() -> Spotlight.get().rolled() > 0), "it was further down");
        // While the window is still being filled, what is pointed at stays in sight.
        onFx(() -> {
            for (int i = 0; i < 30; i++) outer.getChildren().add(0, new Label("TEST dazu " + i));
            return null;
        });
        await("in sight again", clear);
    }

    @Test void rowsScrolledOutAndColumnsWithoutRoomReadAsTheyWouldLook() throws Exception {
        onFx(() -> {
            TableView<Integer> many = new TableView<>();
            TableColumn<Integer, String> name = new TableColumn<>("Name");
            name.setCellValueFactory(row -> new SimpleStringProperty("TEST " + row.getValue()));
            TableColumn<Integer, Double> change = new TableColumn<>("Veränderung");
            change.setCellValueFactory(row -> new javafx.beans.property.SimpleObjectProperty<>(row.getValue() / 100.0));
            change.setCellFactory(unused -> new TableCell<>() {
                @Override protected void updateItem(Double item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : String.format(java.util.Locale.GERMANY, "%+.2f %%", item));
                }
            });
            TableColumn<Integer, String> longer = new TableColumn<>("Beschreibung");
            longer.setCellValueFactory(row -> new SimpleStringProperty("Ein langer Text zum Wert Nummer " + row.getValue()));
            // Its cells know the whole row and show a sign only for some of them.
            TableColumn<Integer, Mark> mark = new TableColumn<>("Signal");
            mark.setCellValueFactory(row -> new javafx.beans.property.SimpleObjectProperty<>(new Mark(row.getValue())));
            mark.setCellFactory(unused -> new TableCell<>() {
                @Override protected void updateItem(Mark item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null || item.number() % 2 == 0 ? null : "ungerade");
                }
            });
            // Here every cell gets the row's own value and leaves it to others to show it.
            TableColumn<Integer, Integer> hint = new TableColumn<>("Hinweis");
            hint.setCellValueFactory(row -> new javafx.beans.property.SimpleObjectProperty<>(row.getValue()));
            hint.setCellFactory(unused -> new TableCell<>() {
                @Override protected void updateItem(Integer item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null || item != 151 ? null : "auffällig");
                }
            });
            TableColumn<Integer, String> code = new TableColumn<>("Kennung");
            code.setCellValueFactory(row -> new SimpleStringProperty("K" + row.getValue()));
            many.getColumns().add(name);
            many.getColumns().add(longer);
            many.getColumns().add(change);
            many.getColumns().add(mark);
            many.getColumns().add(hint);
            many.getColumns().add(code);
            demo.ui.fx.ui.TableColumns.of(many, null).always(name).fills(longer).optional(change, mark, hint).offAtFirst(code).install();
            for (int i = 1; i <= 200; i++) many.getItems().add(i);
            stage.getScene().setRoot(new StackPane(many));
            stage.setWidth(170);
            stage.setHeight(300);
            return null;
        });
        await("the columns without room are out", () -> onFx(() -> !look(true).reader().grids().get(0).columns().equals(List.of("Name", "Beschreibung", "Veränderung", "Signal", "Hinweis"))));
        String text = onFx(() -> look(true).describe(3, 150, ""));
        assertTrue(text.contains("Spalten: Name | Beschreibung | Veränderung (gerade kein Platz) | Signal (gerade kein Platz) | Hinweis (gerade kein Platz)"), text);
        assertTrue(text.contains("  150: TEST 150 | Ein langer Text zum Wert Nummer 150 | +1,50 % |  | \n"), "An empty cell is empty: " + text);
        assertTrue(text.contains("  151: TEST 151 | Ein langer Text zum Wert Nummer 151 | +1,51 % | ungerade | auffällig\n"), text);
        // What is pointed at gets its room at the cost of the less important ones, as long as the frame is there.
        String said = onFx(() -> look(true).point("Veränderung", ""));
        assertTrue(said.startsWith("Hervorgehoben: die Spalte „Veränderung“"), said);
        await("the frame is around the column", () -> onFx(() -> Spotlight.get().bounds() != null));
        assertTrue(onFx(() -> look(true).describe(3, 1, "")).contains("Spalten: Name | Beschreibung | Veränderung | Signal (gerade kein Platz) | Hinweis (gerade kein Platz)"),
                onFx(() -> look(true).describe(3, 1, "")));
        // So does one the user has switched off, and whoever points at it learns that.
        said = onFx(() -> look(true).point("Kennung", ""));
        assertTrue(said.startsWith("Hervorgehoben: die Spalte „Kennung“") && said.contains("ausgeblendet"), said);
        await("the frame is around it", () -> onFx(() -> Spotlight.get().bounds() != null));
        onFx(() -> {
            Spotlight.get().clear();
            return null;
        });
        assertEquals(text, onFx(() -> look(true).describe(3, 150, "")), "Afterwards the window shows what it showed before");
        assertFalse(text.contains("Kennung"), "what the user has switched off is not told of by itself");
    }

    private record Mark(int number) {
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("not in time: " + what);
            Thread.sleep(50);
        }
    }

    @Test void nothingChosenReadsAsTheWindowCallsIt() throws Exception {
        ComboBox<Integer> validity = new ComboBox<>(), filter = new ComboBox<>();
        onFx(() -> {
            validity.setConverter(words(number -> number == null ? "Standard des Brokers" : number + " Tage"));
            validity.getItems().setAll(null, 30, 60);
            filter.setConverter(words(number -> number == null ? "Alle Branchen" : "Branche " + number));
            filter.getItems().setAll(1, 2);
            stage.getScene().setRoot(new VBox(new HBox(new Label("Gültigkeit"), validity), new HBox(new Label("Branche"), filter)));
            Look look = look(true);
            String text = look.describe(3, 1, "");
            assertTrue(text.contains("Gültigkeit = Standard des Brokers · zur Wahl: Standard des Brokers, 30 Tage, 60 Tage"), text);
            assertTrue(text.contains("Branche = Alle Branchen · zur Wahl: Branche 1, Branche 2"), text);
            Setting days = look.reader().setting("Gültigkeit").orElseThrow(), sector = look.reader().setting("Branche").orElseThrow();
            assertTrue(days.stands("leer") && days.stands("Standard des Brokers") && !days.stands("30 Tage"));
            assertEquals("30 Tage", days.set("30"));
            assertEquals("Standard des Brokers", days.set("leer"));
            assertEquals("60 Tage", days.set("60 Tage"));
            assertEquals("Standard des Brokers", days.set("standard des brokers"));
            assertEquals("Branche 2", sector.set("Branche 2"));
            assertEquals("Alle Branchen", sector.set("Alle Branchen"), "no entry of the list, and still what it stood on before");
            assertNull(filter.getValue());
            return null;
        });
    }

    private static javafx.util.StringConverter<Integer> words(java.util.function.Function<Integer, String> words) {
        return new javafx.util.StringConverter<>() {
            @Override public String toString(Integer value) {
                return words.apply(value);
            }

            @Override public Integer fromString(String text) {
                return null;
            }
        };
    }

    @Test void opensAMenuAndChoosesNothing() throws Exception {
        more.getItems().forEach(item -> item.setOnAction(event -> done.add(item.getText())));
        String said = onFx(() -> look(true).point("Mehr > Drucken", ""));
        assertTrue(said.startsWith("Geöffnet: das Menü „Mehr“, hervorgehoben darin: Drucken …"), said);
        assertTrue(onFx(more::isShowing));
        onFx(() -> {
            Spotlight.get().clear();
            return null;
        });
        assertFalse(onFx(more::isShowing), "the menu closes with the frame");
        String style = onFx(() -> more.getItems().get(0).getStyle());
        assertTrue(style == null || style.isEmpty(), "and the mark is gone: " + style);
        assertEquals(List.of(), done);
    }

    @Test void aSubmenuOpensBesideItsEntryAlsoWhenTheMenuWasMadeAnew() throws Exception {
        for (int i = 0; i < 3; i++) {
            MenuItem wanted = new MenuItem("Depot");
            onFx(() -> more.getItems().setAll(new MenuItem("Drucken …"), new Menu("Fenster", null, new MenuItem("Chart"), wanted)));
            String said = onFx(() -> look(true).point("Mehr > Fenster > Depot", ""));
            assertTrue(said.startsWith("Geöffnet: das Menü „Mehr“, hervorgehoben darin: Fenster › Depot"), said);
            assertTrue(onFx(() -> Window.getWindows().stream().anyMatch(window -> window instanceof ContextMenu open && open.isShowing() && open.getItems().contains(wanted))),
                    "the submenu is on the screen, time " + (i + 1));
            onFx(() -> {
                Spotlight.get().clear();
                return null;
            });
            assertFalse(onFx(() -> Window.getWindows().stream().anyMatch(ContextMenu.class::isInstance)), "and closes with the frame");
        }
    }

    @Test void anEntryOfAMenuIsFoundByItsNameAlone() throws Exception {
        String inWindow = onFx(() -> look(true).point("Drucken", ""));
        assertTrue(inWindow.startsWith("Geöffnet: das Menü „Mehr“, hervorgehoben darin: Drucken …"), inWindow);
        onFx(() -> more.getItems().setAll(new MenuItem("Drucken …"), new Menu("Fenster anordnen", null, new MenuItem("Nebeneinander"), new MenuItem("Raster"))));
        String deeper = onFx(() -> look(true).point("Nebeneinander", ""));
        assertTrue(deeper.startsWith("Geöffnet: das Menü „Mehr“, hervorgehoben darin: Fenster anordnen › Nebeneinander"), deeper);
        onFx(() -> {
            Spotlight.get().clear();
            return null;
        });
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).point("Untereinander", "")));
        assertTrue(unknown.getMessage().startsWith("„Untereinander“ finde ich in diesem Fenster nicht."), unknown.getMessage());
    }

    @Test void aRowOutOfSightShowsOneOfTheTwoFormsOfItsHeadline() throws Exception {
        ListView<String[]> stories = onFx(() -> {
            ListView<String[]> list = new ListView<>();
            list.setCellFactory(unused -> new ListCell<>() {
                @Override protected void updateItem(String[] item, boolean empty) {
                    super.updateItem(item, empty);
                    setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
                    setGraphic(empty || item == null ? null : new TwoForms(item[0]));
                }
            });
            for (int i = 1; i <= 80; i++) list.getItems().add(new String[] {"TEST Meldung " + i});
            stage.getScene().setRoot(new StackPane(list));
            return list;
        });
        onFx(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            return null;
        });
        List<String> rows = onFx(() -> {
            Grid grid = new PanelReader(List.of(stories)).grids().getFirst();
            return List.of(grid.row(0).getFirst(), grid.row(70).getFirst());
        });
        assertEquals(List.of("TEST Meldung 1", "TEST Meldung 71"), rows);
    }

    /** A headline over several lines where the row is narrow, in one line where it is wide. */
    private static final class TwoForms extends Region {
        private final Label high = new Label(), flat = new Label();

        TwoForms(String text) {
            high.setText(text);
            flat.setText(text);
            getChildren().addAll(high, flat);
        }

        @Override protected void layoutChildren() {
            high.setVisible(getWidth() < 300);
            flat.setVisible(getWidth() >= 300);
            for (Label label : List.of(high, flat)) label.resizeRelocate(0, 0, getWidth(), 20);
        }

        @Override protected double computePrefHeight(double width) {
            return 20;
        }
    }

    @Test void findsAnEntryThatJoinsTheMenuOfARowWhenItOpens() throws Exception {
        ResearchServices services = new ResearchServices();
        InstrumentActions common = new InstrumentActions();
        services.provide(InstrumentActions.class, common);
        common.register("alarm", 200, clicked -> List.of(new MenuItem("Alarm …")));
        onFx(() -> {
            table.setRowFactory(unused -> {
                TableRow<String[]> row = new TableRow<>();
                ContextMenu menu = new ContextMenu(new MenuItem("Entfernen"));
                InstrumentActions.attach(services, menu, () -> Optional.of(new InstrumentActions.Target(
                        new Instrument("TEST1", "TEST Alpha", "Xetra", "EUR"), null, null, PanelKind.WATCHLIST, table)));
                row.setContextMenu(menu);
                return row;
            });
            table.refresh();
            return null;
        });
        Thread.sleep(200);

        String said = onFx(() -> look(true).point("Zeile 1 > Rechtsklick > Alarm …", ""));
        assertTrue(said.startsWith("Geöffnet: Rechtsklick auf Zeile 1 in Tabelle, hervorgehoben darin: Alarm …"), said);
        assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).point("Zeile 1 > Rechtsklick > Verkaufen", "")));
    }

    @Test void aPictureIsPointedAtByItsDescription() throws Exception {
        Group portrait = new Group(new Canvas(20, 20));
        portrait.setAccessibleText("Handelsberater. Kauf und Verkauf");
        beside(portrait, new Label("Wer hilft wobei?"));
        assertEquals("Hervorgehoben: „Handelsberater. Kauf und Verkauf“.", onFx(() -> look(true).point("Handelsberater", "")));
        assertFalse(onFx(() -> look(true).describe(10, 1, "")).contains("Kauf und Verkauf"), "the text of the window stays what it shows");
        IconButton star = new IconButton(Icons.STAR, "Zu „Meine Werte“ hinzufügen");
        star.setAccessibleText("Stern: Zu „Meine Werte“ hinzufügen");
        beside(star, new Label("Kurs von gestern"));
        assertEquals("Hervorgehoben: „Stern: Zu „Meine Werte“ hinzufügen“.", onFx(() -> look(true).point("Stern:", "")));
        assertTrue(onFx(() -> look(true).point("Zu „Meine Werte“ hinzufügen", "")).startsWith("Hervorgehoben: der Knopf „Zu „Meine Werte“ hinzufügen“"),
                "a button keeps the name that says what it does");
    }

    @Test void cardsAreReadPointedAtAndChosenLikeRows() throws Exception {
        List<VBox> cards = onFx(() -> List.of(position("TEST Delta", "Läuft"), position("TEST Epsilon", "Aussteigen"), position("TEST Zeta", "Kein Stopp")));
        beside(cards.toArray(Node[]::new));

        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("Karten (3 Zeilen)\n  1: TEST Delta | Läuft\n  2: TEST Epsilon | Aussteigen\n  3: TEST Zeta | Kein Stopp\n"), text);
        assertEquals(text.indexOf("Aussteigen"), text.lastIndexOf("Aussteigen"), "what stands on a card is read once");
        assertTrue(onFx(() -> look(true).describe(10, 1, "epsilon")).contains("(3 Zeilen)\n  2: TEST Epsilon | Aussteigen\n"));

        assertEquals("Hervorgehoben: Karte 3: TEST Zeta | Kein Stopp", onFx(() -> look(true).point("Zeile 3", "")), "the table has only two rows");
        framed(cards.get(2));
        assertEquals("Hervorgehoben: Karte 1: TEST Delta | Läuft", onFx(() -> look(true).point("Zeile 1", "Karten")));
        framed(cards.get(0));
        onFx(() -> look(true).point("aussteigen", ""));
        framed(cards.get(1));
        assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).find("Zeile 4", "")));

        assertEquals("Ausgewählt: Karte 2: TEST Epsilon | Aussteigen", onFx(() -> look(true).select("TEST Epsilon", "")));
        assertEquals(List.of("TEST Epsilon gewählt"), done);
        assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(false).select("TEST Epsilon", "")));
        String said = onFx(() -> look(true).point("Karte 2 > Rechtsklick > Verkaufen …", ""));
        assertTrue(said.startsWith("Geöffnet: Rechtsklick auf Karte 2, hervorgehoben darin: Verkaufen …"), said);
        assertEquals(1, done.size(), "looking at its menu chooses nothing");
    }

    /** A row drawn as a card, as in the window that watches the positions. */
    private VBox position(String name, String state) {
        VBox card = new VBox(new HBox(8, new Label(name)), new Label(state));
        card.setAccessibleRole(AccessibleRole.LIST_ITEM);
        card.setOnMouseClicked(event -> done.add(name + " gewählt"));
        ContextMenu own = new ContextMenu(new MenuItem("Verkaufen …"));
        card.setOnContextMenuRequested(event -> own.show(card, event.getScreenX(), event.getScreenY()));
        return card;
    }

    @Test void theSecondFieldOfARangeIsCalledByTheCaptionOfTheFirst() throws Exception {
        beside(new HBox(new Label("Basispreis"), new TextField("90"), new Label("–"), new TextField("110"), new Label("EUR")),
                new HBox(new Label("Verkaufen"), new TextField(), new Label("in"), new TextField("5"), new Label("Tagen")));
        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("  Basispreis = 90 · Textfeld"), text);
        assertTrue(text.contains("  Basispreis bis = 110 · Textfeld"), text);
        assertTrue(text.contains("  Verkaufen in Tagen = 5 · Textfeld"), text);
    }

    @Test void buttonsOfWhichOneIsPressedAreOneSetting() throws Exception {
        ToggleGroup views = AdvisorMay.name(new ToggleGroup(), "Ansicht");
        ToggleGroup spans = new ToggleGroup();
        List<ToggleButton> pages = List.of(new ToggleButton("Profil"), new ToggleButton("Bilanz"), new ToggleButton("Prognose"));
        List<ToggleButton> days = List.of(new ToggleButton("Heute"), new ToggleButton("5 Tage"), new ToggleButton("1 Jahr"));
        onFx(() -> {
            pages.forEach(button -> button.setToggleGroup(views));
            days.forEach(button -> button.setToggleGroup(spans));
            pages.get(0).setSelected(true);
            pages.get(2).setDisable(true);
            return null;
        });
        HBox row = new HBox(pages.toArray(Node[]::new));
        beside(row, new HBox(days.toArray(Node[]::new)));

        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("  Ansicht = Profil · zur Wahl: Profil, Bilanz\n"), text);
        assertTrue(text.contains("  Zeitraum = leer · zur Wahl: Heute, 5 Tage, 1 Jahr\n"), text);
        assertFalse(text.contains("Bilanz = "), text);
        assertEquals("Profil", onFx(() -> look(true).values().get("Ansicht")));
        assertFalse(onFx(() -> look(true).values().containsKey("Bilanz")), "what is put back after a lesson is the choice, not its buttons");

        assertEquals("Ansicht steht jetzt auf „Bilanz“.", onFx(() -> look(true).set("Ansicht", "bilanz")));
        assertTrue(onFx(() -> pages.get(1).isSelected() && !pages.get(0).isSelected()));
        assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).set("Ansicht", "Prognose")), "greyed out it cannot be chosen");
        // A button is still meant by its own name.
        assertEquals("Profil steht jetzt auf „an“.", onFx(() -> look(true).set("Profil", "an")));
        assertEquals("aus", onFx(() -> look(true).valueOf("Bilanz")));
        assertEquals("Hervorgehoben: die Einstellung „Bilanz“ (steht auf „aus“).", onFx(() -> look(true).point("Bilanz", "")));
        double one = framed(pages.get(1)).getWidth();
        assertTrue(onFx(() -> look(true).point("Ansicht", "")).startsWith("Hervorgehoben: die Einstellung „Ansicht“ (steht auf „Profil“)."));
        double all = framed(pages.get(2)).getWidth();
        assertTrue(all > 2 * one && all < onFx(row::getWidth) + 40, "all of its buttons are framed and nothing else: " + one + ", " + all);
    }

    @Test void severalEntriesOfAMenuAreAddedAndTakenAwayOneByOne() throws Exception {
        MenuButton figures = new MenuButton("Kennzahlen");
        List<CheckMenuItem> entries = List.of(new CheckMenuItem("KGV"), new CheckMenuItem("Dividende, netto"), new CheckMenuItem("Umsatz (EUR)"));
        onFx(() -> {
            Menu inside = new Menu("Bewertung");
            inside.getItems().setAll(entries);
            entries.get(0).setSelected(true);
            entries.forEach(entry -> entry.setOnAction(event -> done.add(entry.getText() + "=" + entry.isSelected())));
            figures.getItems().add(inside);
            return null;
        });
        beside(figures);
        String name = "Kennzahlen: Bewertung";
        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("  " + name + " = KGV · mehrere zur Wahl: KGV, Dividende, netto, Umsatz (EUR)\n"), text);

        assertEquals(name + " steht jetzt auf „KGV, Umsatz (EUR)“.", onFx(() -> look(true).set(name, "Umsatz")));
        assertEquals(List.of("Umsatz (EUR)=true"), done);
        onFx(() -> look(true).set(name, "KGV"));
        assertEquals(List.of("Umsatz (EUR)=true"), done, "what is on already stays on");
        assertEquals(name + " steht jetzt auf „Umsatz (EUR)“.", onFx(() -> look(true).set(name, "KGV aus")));
        assertEquals(name + " steht jetzt auf „Dividende, netto“.", onFx(() -> look(true).set(name, "nur Dividende, netto")));
        assertEquals(name + " steht jetzt auf „KGV, Dividende, netto, Umsatz (EUR)“.", onFx(() -> look(true).set(name, "KGV, Umsatz")));
        assertEquals(name + " steht jetzt auf „nichts“.", onFx(() -> look(true).set(name, "nichts")));
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).set(name, "KGV, KBV")));
        assertTrue(unknown.getMessage().contains("kennt „KBV“ nicht"), unknown.getMessage());
        assertEquals("nichts", onFx(() -> look(true).valueOf(name)), "half of it is not done");
        assertTrue(onFx(() -> look(true).point(name, "")).startsWith("Geöffnet: das Menü „Kennzahlen“, hervorgehoben darin: Bewertung"));
    }

    @Test void columnsUnderACommonHeadingAreToldApart() throws Exception {
        TableView<String[]> book = new TableView<>();
        TableColumn<String[], String> bid = new TableColumn<>("Geld");
        bid.getColumns().add(column("Menge", 0));
        bid.getColumns().add(column("Kurs", 1));
        TableColumn<String[], String> ask = new TableColumn<>("Brief");
        ask.getColumns().add(column("Kurs", 2));
        ask.getColumns().add(column("Menge", 3));
        onFx(() -> {
            book.getColumns().add(bid);
            book.getColumns().add(ask);
            book.getItems().setAll(List.of(new String[][] {{"600", "63,34", "63,38", "300"}}));
            stage.getScene().setRoot(new StackPane(book));
            return null;
        });
        Thread.sleep(200);
        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("Spalten: Geld Menge | Geld Kurs | Brief Kurs | Brief Menge"), text);
        assertTrue(onFx(() -> look(true).point("Zeile 1 > Brief Kurs", "")).startsWith("Hervorgehoben: „Brief Kurs“ in Zeile 1: 63,38."));
        assertTrue(onFx(() -> look(true).point("Zeile 1 > Kurs", "")).startsWith("Hervorgehoben: „Kurs“ in Zeile 1: 63,34."));
    }

    @Test void theTableNamedWithATargetCountsForItsCellsAndColumnsToo() throws Exception {
        TableView<String[]> best = new TableView<>();
        best.setAccessibleText("Beste Werte");
        best.getColumns().add(column("Name", 0));
        best.getColumns().add(column("Kurs", 1));
        best.getItems().setAll(List.<String[]>of(new String[] {"TEST Gamma", "9,99"}));
        beside(best);
        assertTrue(onFx(() -> look(true).point("Zeile 1 > Kurs", "Tabelle")).startsWith("Hervorgehoben: „Kurs“ in Zeile 1: 1,20."));
        framed(table);
        assertTrue(onFx(() -> look(true).point("Zeile 1 > Kurs", "beste")).startsWith("Hervorgehoben: „Kurs“ in Zeile 1: 9,99."), "a part of its name is enough");
        framed(best);
        assertEquals("Hervorgehoben: die Spalte „Kurs“ in Tabelle.", onFx(() -> look(true).point("Kurs", "Tabelle")));
        framed(table);
        IllegalArgumentException none = assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).point("Zeile 1", "Verlierer")));
        assertTrue(none.getMessage().contains("Es gibt: Beste Werte, Tabelle."), none.getMessage());
    }

    @Test void aLinkThatShowsItsAddressIsNamedByItsSite() throws Exception {
        beside(new Hyperlink("https://www.example.com/aktien/XX00DEMOS019?a=1"));
        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("Quelle example.com") && !text.contains("https://"), text);
        assertTrue(onFx(() -> look(true).point("Quelle example.com", "")).startsWith("Hervorgehoben: der Link „Quelle example.com“."));
        Button source = new Button("↗");
        source.setTooltip(new Tooltip("https://zahlen.example.org/firma/DEMOA1"));
        beside(source);
        assertTrue(onFx(() -> look(true).describe(10, 1, "")).contains("Quelle zahlen.example.org"));
    }

    @Test void whatIsExplainedInBracketsIsNoPartOfAName() throws Exception {
        TableView<String[]> cases = new TableView<>();
        cases.setId("some-cases");
        cases.getColumns().add(column("Fall", 0));
        beside(new VBox(new Label("Szenarien des gewählten Produkts (bedingte Rechnungen, keine Prognose)"), cases));
        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("\nSzenarien des gewählten Produkts (0 Zeilen)") && !text.contains("some-cases"), text);
    }

    /** The rows of an order book stand on labels and are items as well: they are read once. What belongs to a kept figure stays with it. */
    @Test void whatThePictureSaysIsNotReadASecondTimeFromItsLabels() throws Exception {
        beside(new HBox(new Label("Geld"), new Label("63,34"), new Label("95")), new HBox(new Label("Geld"), new Label("63,3"), new Label("95")),
                new HBox(new Label("Spanne"), new Label("63,34"), new Label("0,06 %")), new HBox(new VBox(new Label("Stück"))));
        Presentable book = new Presentable() {
            @Override public String heading() {
                return "Orderbuch";
            }

            @Override public List<Item> items() {
                return List.of(new Item("BID-1", "Geld 63,34 €: 95 Stück"));
            }

            @Override public java.util.Optional<Spot> show(String id) {
                return java.util.Optional.empty();
            }

            @Override public void release() {
            }
        };
        String text = onFx(() -> new Look("Probe", true, new PanelReader(List.of(stage.getScene().getRoot())), null, book, menu).describe(10, 1, ""));
        assertTrue(text.contains("Geld · 63,3 · 95 · Spanne · 63,34 · 0,06 % · Stück") && !text.contains("Geld · 63,34"), text);
        assertTrue(text.contains("BID-1 — Geld 63,34 €: 95 Stück"), text);
        assertTrue(onFx(() -> look(true).describe(10, 1, "")).contains("Geld · 63,34 · 95 · Geld · 63,3 · 95"), text);
    }

    @Test void buttonsAlikeAreToldApartByTheHeadingTheyStandUnder() throws Exception {
        List<Node> cards = onFx(() -> List.of(card("Märkte"), card("Ideen"), card("Alarme")));
        beside(cards.toArray(Node[]::new));
        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("Karte verschieben (Märkte), (Ideen), (Alarme) (Menü: Nach vorn, Ausblenden)"), text);
        assertEquals("Karte verschieben (Ideen)", onFx(() -> look(true).reader().press("Karte verschieben (Ideen)").orElseThrow().name()));
        beside(card("Ideen"));
        text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("Karte verschieben (4×) (Menü: Nach vorn, Ausblenden)"), "two cards called the same are counted: " + text);
        assertTrue(onFx(() -> look(true).reader().press("Karte verschieben (Märkte)").isPresent() && look(true).reader().press("Karte verschieben 2").isPresent()));
    }

    /** A part of the window with its heading in a row with a button. */
    private static Node card(String title) {
        Label heading = new Label(title);
        heading.getStyleClass().add("card-title");
        MenuButton menu = new MenuButton("Karte verschieben");
        menu.getItems().setAll(new MenuItem("Nach vorn"), new MenuItem("Ausblenden"));
        return new VBox(new HBox(heading, menu), new Label("Inhalt"));
    }

    /** Words a cell draws itself are its text as well, for sorting; a sign that says how things are is read as such. */
    @Test void aCellIsReadOnceHoweverItIsDrawn() throws Exception {
        TableView<String[]> products = new TableView<>();
        TableColumn<String[], String> state = column("", 0), name = column("Produkt", 0);
        state.setCellFactory(unused -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                Button sign = new Button("", new HBox());
                sign.setTooltip(new Tooltip("Wird beobachtet\nKlick: ausschalten"));
                setGraphic(empty ? null : sign);
            }
        });
        name.setCellFactory(unused -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(item);
                setGraphic(empty ? null : new HBox(new Label("Call 62"), new Label("bis 18.09.")));
                setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
            }
        });
        onFx(() -> {
            products.getColumns().add(state);
            products.getColumns().add(name);
            products.getItems().setAll(List.<String[]>of(new String[] {"Call 62 bis 18.09."}));
            stage.getScene().setRoot(new StackPane(products));
            return null;
        });
        Thread.sleep(200);
        String text = onFx(() -> look(true).describe(10, 1, ""));
        assertTrue(text.contains("(1 Zeile) · Spalten: Zeichen | Produkt\n  1: Wird beobachtet | Call 62 bis 18.09.\n"), text);
        assertTrue(onFx(() -> look(true).point("Zeile 1 > Zeichen", "")).startsWith("Hervorgehoben: „Zeichen“ in Zeile 1"));
    }

    /** Puts these below the form. */
    private void beside(Node... more) throws Exception {
        onFx(() -> {
            ((VBox) search.getParent().getParent()).getChildren().addAll(1, List.of(more));
            return null;
        });
        Thread.sleep(200);
    }

    private Look look(boolean operable) {
        return new Look("Probe", operable, new PanelReader(List.of(stage.getScene().getRoot())), null, null, menu);
    }

    private Bounds framed(Node around) throws Exception {
        return onFx(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            Spotlight.get().place();
            Bounds frame = Spotlight.get().bounds();
            assertNotNull(frame);
            assertTrue(around.localToScene(around.getLayoutBounds()).intersects(frame), around + " is not framed: " + frame);
            return frame;
        });
    }

    private static TableColumn<String[], String> column(String heading, int index) {
        TableColumn<String[], String> column = new TableColumn<>(heading);
        column.setCellValueFactory(row -> new SimpleStringProperty(row.getValue()[index]));
        return column;
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            return task.get(30, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            throw failure.getCause() instanceof Exception cause ? cause : failure;
        }
    }
}
