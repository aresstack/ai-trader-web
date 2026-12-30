package demo.ui.fx.present;

import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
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
        assertTrue(text.contains("  Leise = aus · zur Wahl: an, aus"), text);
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
        assertEquals("Hervorgehoben: „Kurs“ in Zeile 2: 3,40. Die ganze Zeile: TEST Beta | 3,40", onFx(() -> look(true).point("Zeile 2 > Kurs", "")));
        Bounds cell = framed(table);
        assertTrue(cell.getWidth() < row.getWidth() / 2, "one cell, not the row: " + cell + " in " + row);
        assertTrue(onFx(() -> look(true).point("Zeile 1 > Im Chart ansehen", "")).startsWith("Hervorgehoben: „Im Chart ansehen“ in Zeile 1"));
        assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).point("Hebel", "")));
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
            many.getColumns().add(name);
            many.getColumns().add(longer);
            many.getColumns().add(change);
            many.getColumns().add(mark);
            demo.ui.fx.ui.TableColumns.of(many, null).always(name).fills(longer).optional(change, mark).install();
            for (int i = 1; i <= 200; i++) many.getItems().add(i);
            stage.getScene().setRoot(new StackPane(many));
            stage.setWidth(170);
            stage.setHeight(300);
            return null;
        });
        await("the columns without room are out", () -> onFx(() -> !look(true).reader().grids().get(0).columns().equals(List.of("Name", "Beschreibung", "Veränderung", "Signal"))));
        String text = onFx(() -> look(true).describe(3, 150, ""));
        assertTrue(text.contains("Spalten: Name | Beschreibung | Veränderung (gerade kein Platz) | Signal (gerade kein Platz)"), text);
        assertTrue(text.contains("  150: TEST 150 | Ein langer Text zum Wert Nummer 150 | +1,50 % | \n"), "An empty cell is empty: " + text);
        assertTrue(text.contains("  151: TEST 151 | Ein langer Text zum Wert Nummer 151 | +1,51 % | ungerade\n"), text);
        IllegalArgumentException noRoom = assertThrows(IllegalArgumentException.class, () -> onFx(() -> look(true).point("Veränderung", "")));
        assertTrue(noRoom.getMessage().contains("kein Platz"), noRoom.getMessage());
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
