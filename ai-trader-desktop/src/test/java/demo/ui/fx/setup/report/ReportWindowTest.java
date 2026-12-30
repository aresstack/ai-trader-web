package demo.ui.fx.setup.report;

import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.settings.MemoryPreferences;
import demo.ui.fx.setup.report.WindowPicture.Cover;
import demo.ui.fx.setup.report.WindowPicture.Why;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.prefs.Preferences;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The report as the user makes it: look at everything, take out what is not to go along, save. Every name and number is invented. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ReportWindowTest {
    static {
        MemoryPreferences.use();
    }

    private static final PersonalData DATA = new PersonalData(new PersonalData.Known(List.of("7000123456"),
            List.of(new Instrument("DEMO-A", "Demo Industrie AG", "", "EUR")), "", "", "", List.of()));
    @TempDir Path folder;
    private final Preferences store = Preferences.userRoot().node("report-window-test");
    private final StringProperty said = new SimpleStringProperty("");
    private final AtomicInteger closed = new AtomicInteger();
    private Stage main;
    private ReportWindow window;
    private List<WindowPicture> pictures;

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @BeforeEach void aProgramWithOneWindow() throws Exception {
        onFx(() -> {
            main = new Stage();
            main.setScene(new Scene(new VBox(12, new Label("Depot 7000123456"), new Label("Demo Industrie AG"), new Label("Watchlist")), 500, 300));
            main.show();
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (window != null) window.dialog().close();
            main.close();
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
    }

    private void open(ReportWindow.Crash crash) throws Exception {
        open(folder, crash);
    }

    private void open(Path target, ReportWindow.Crash crash) throws Exception {
        onFx(() -> {
            pictures = WindowPictures.take(main, DATA);
            window = new ReportWindow(main, pictures, DATA, new ReportWindow.Place(target, Clock.fixed(Instant.parse("2026-03-02T14:05:00Z"), ZoneOffset.UTC),
                    task -> Thread.ofPlatform().daemon().start(task)), said, store);
            window.open(new ReportWindow.Texts() {
                @Override public List<String> state() {
                    return List.of("Fenster: Chart, Demo Industrie AG", "Verbindung: Depot 7000123456 verbunden");
                }

                @Override public List<String> log() {
                    return List.of("2026-03-02 14:03:07 Kurse abonniert", "2026-03-02 14:03:09 Suche nach Geburtstagsgeschenk", "2026-03-02 14:04:00 Fehler im Chart von Demo Industrie AG");
                }

                @Override public ReportWindow.Crash crash() {
                    return crash;
                }
            }, closed::incrementAndGet);
            return null;
        });
        await("the texts are read", () -> onFx(() -> !save().isDisabled()));
    }

    private static Button save() {
        return control("report-save", Button.class).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static ListView<Object> parts() {
        return control("report-parts", ListView.class).orElseThrow();
    }

    private static ListCell<?> part(String name) {
        return parts().lookupAll(".list-cell").stream().map(ListCell.class::cast).filter(cell -> name.equals(cell.getText())).findFirst().orElseThrow();
    }

    private static List<String> names() {
        return parts().lookupAll(".list-cell").stream().map(ListCell.class::cast).filter(cell -> cell.getText() != null && !cell.getText().isEmpty())
                .sorted(java.util.Comparator.comparingInt(ListCell::getIndex)).map(ListCell::getText).toList();
    }

    /** Shows a part, as a click on its name does. */
    private static void look(String name) throws Exception {
        onFx(() -> {
            parts().getSelectionModel().select(part(name).getIndex());
            parts().getScene().getRoot().layout();
            return null;
        });
        Thread.sleep(200);
    }

    private Map<String, byte[]> saved() throws Exception {
        press("report-save");
        await("the file is there", () -> onFx(() -> control("report-file", Hyperlink.class).isPresent()));
        return ReportFileTest.unpacked(folder.resolve("AiTrader-Bericht-2026-03-02-1405.zip"));
    }

    private static List<String> lines(byte[] text) {
        return new String(text, StandardCharsets.UTF_8).lines().toList();
    }

    @Test void whatIsShownGoesIntoTheFileWithoutWhatIsPersonal() throws Exception {
        open(new ReportWindow.Crash("Absturz, gestern 14:03", List.of("# A fatal error has been detected")));
        assertEquals(List.of("Hauptfenster", "Zustand", "Protokoll", "Absturz, gestern 14:03"), onFx(ReportWindowTest::names));
        onFx(() -> {
            control("report-words", TextArea.class).orElseThrow().setText("Der Chart bleibt leer.\nIch habe Kerzen erwartet.\n");
            return null;
        });
        pictures(Theme.METAL, "");
        look("Zustand");
        pictures(Theme.METAL, "-state");
        pictures(Theme.DARK, "-state");
        // Readable in both: the words are not drawn in black on a dark ground.
        assertTrue(onFx(() -> ((javafx.scene.paint.Color) ((javafx.scene.text.Text) save().getScene().getRoot().lookup(".report-lines Text")).getFill()).getBrightness()) > 0.7);
        Map<String, byte[]> inside = saved();
        assertEquals(List.of("beschreibung.txt", "bild-1.png", "zustand.txt", "protokoll.txt", "absturz.txt"), List.copyOf(inside.keySet()));
        assertEquals(List.of("Der Chart bleibt leer.", "Ich habe Kerzen erwartet."), lines(inside.get("beschreibung.txt")));
        assertEquals(List.of("Fenster: Chart, Wertpapier 1", "Verbindung: Depot [Konto] verbunden"), lines(inside.get("zustand.txt")));
        assertEquals(List.of("# A fatal error has been detected"), lines(inside.get("absturz.txt")));
        assertEquals("AiTrader-Bericht-2026-03-02-1405.zip", onFx(() -> Clipboard.getSystemClipboard().getFiles().getFirst().getName()));
        assertEquals("Schließen", onFx(() -> control("report-close", Button.class).orElseThrow().getText()));
        // A saved report is done with, the next one begins empty.
        press("report-close");
        await("it is closed", () -> closed.get() == 1);
        assertEquals("", said.get());
    }

    private static void pictures(Theme theme, String what) throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(theme);
            Node root = save().getScene().getRoot();
            root.applyCss();
            UiPreview.write(root, "report" + what + "-" + theme.name().toLowerCase() + ".png");
            return null;
        });
    }

    @Test void theUserDecidesWhatStaysOut() throws Exception {
        open(null);
        assertEquals(List.of("Hauptfenster", "Zustand", "Protokoll"), onFx(ReportWindowTest::names));
        onFx(() -> {
            ((CheckBox) part("Hauptfenster").getGraphic()).fire();
            control("report-veiled", CheckBox.class).orElseThrow().fire();
            return null;
        });
        look("Protokoll");
        onFx(() -> {
            @SuppressWarnings("unchecked") ListView<Object> log = (ListView<Object>) save().getScene().getRoot().lookup(".report-lines");
            log.getSelectionModel().clearAndSelect(1);
            log.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DELETE, false, false, false, false));
            return null;
        });
        Map<String, byte[]> inside = saved();
        assertEquals(List.of("zustand.txt", "protokoll.txt"), List.copyOf(inside.keySet()));
        assertEquals("Fenster: Chart, Demo Industrie AG", lines(inside.get("zustand.txt")).getFirst());
        assertEquals(List.of("2026-03-02 14:03:07 Kurse abonniert", "2026-03-02 14:04:00 Fehler im Chart von Demo Industrie AG"), lines(inside.get("protokoll.txt")));
    }

    @Test void nothingAtAllCannotBeSaved() throws Exception {
        open(null);
        onFx(() -> {
            for (String name : names()) ((CheckBox) part(name).getGraphic()).fire();
            assertTrue(save().isDisabled());
            control("report-words", TextArea.class).orElseThrow().setText("Nur so viel");
            assertFalse(save().isDisabled());
            return null;
        });
        assertEquals(List.of("beschreibung.txt"), List.copyOf(saved().keySet()));
    }

    @Test void theMouseCoversAndUncovers() throws Exception {
        open(null);
        Thread.sleep(200);
        onFx(() -> {
            PicturePreview preview = (PicturePreview) save().getScene().getRoot().lookup(".report-picture");
            WindowPicture picture = pictures.getFirst();
            Rectangle2D account = picture.covers().stream().filter(cover -> cover.why() == Why.PRIVATE).findFirst().orElseThrow().area();
            assertEquals(2, picture.covers().size());
            double scale = Math.min(1, Math.min(preview.getWidth() / picture.width(), preview.getHeight() / picture.height()));
            double left = Math.round((preview.getWidth() - picture.width() * scale) / 2), top = Math.round((preview.getHeight() - picture.height() * scale) / 2);
            double x = left + (account.getMinX() + account.getWidth() / 2) * scale, y = top + (account.getMinY() + account.getHeight() / 2) * scale;
            mouse(preview, MouseEvent.MOUSE_PRESSED, x, y);
            mouse(preview, MouseEvent.MOUSE_RELEASED, x, y);
            assertEquals(List.of(Why.SECURITY), picture.covers().stream().map(Cover::why).toList());
            mouse(preview, MouseEvent.MOUSE_PRESSED, left + 100 * scale, top + 150 * scale);
            mouse(preview, MouseEvent.MOUSE_DRAGGED, left + 180 * scale, top + 180 * scale);
            mouse(preview, MouseEvent.MOUSE_RELEASED, left + 200 * scale, top + 200 * scale);
            Cover chosen = picture.covers().getLast();
            assertEquals(Why.CHOSEN, chosen.why());
            assertEquals(100, chosen.area().getMinX(), 1);
            assertEquals(150, chosen.area().getMinY(), 1);
            assertEquals(100, chosen.area().getWidth(), 1);
            assertEquals(50, chosen.area().getHeight(), 1);
            return null;
        });
        byte[] picture = saved().get("bild-1.png");
        assertEquals(WindowPicture.GREY.getRGB(), javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(picture)).getRGB(150, 175));
    }

    /** @param x in the node's own coordinates, as y */
    private static void mouse(Node node, EventType<MouseEvent> type, double x, double y) {
        Point2D at = node.localToScene(x, y);
        node.fireEvent(new MouseEvent(type, at.getX(), at.getY(), at.getX(), at.getY(), MouseButton.PRIMARY, 1, false, false, false, false, type != MouseEvent.MOUSE_RELEASED, false, false, true, false, false, null));
    }

    @Test void whatWasWrittenStaysUntilItIsSaved() throws Exception {
        open(null);
        onFx(() -> {
            control("report-words", TextArea.class).orElseThrow().setText("Noch nicht fertig");
            return null;
        });
        press("report-close");
        await("it is closed", () -> closed.get() == 1);
        open(null);
        assertEquals("Noch nicht fertig", onFx(() -> control("report-words", TextArea.class).orElseThrow().getText()));
    }

    @Test void aFolderThatCannotBeWrittenIsNamed() throws Exception {
        Path file = java.nio.file.Files.writeString(folder.resolve("occupied"), "no folder");
        open(file, null);
        press("report-save");
        await("the failure is told", () -> onFx(() -> save().getScene().getRoot().lookup(".report-failure") != null));
        assertEquals("Die Datei lässt sich nicht anlegen: " + file, onFx(() -> ((Label) save().getScene().getRoot().lookup(".report-failure")).getText()));
        assertFalse(onFx(() -> save().isDisabled()), "it can be tried again");
    }

    @Test void aLogNobodyCanReadIsSaidSo() throws Exception {
        onFx(() -> {
            pictures = List.of();
            window = new ReportWindow(main, pictures, DATA, new ReportWindow.Place(folder, Clock.fixed(Instant.parse("2026-03-02T14:05:00Z"), ZoneOffset.UTC),
                    task -> Thread.ofPlatform().daemon().start(task)), said, store);
            window.open(new ReportWindow.Texts() {
                @Override public List<String> state() {
                    return List.of("-");
                }

                @Override public List<String> log() throws IOException {
                    throw new IOException("locked");
                }

                @Override public ReportWindow.Crash crash() {
                    return null;
                }
            }, closed::incrementAndGet);
            return null;
        });
        await("the texts are read", () -> onFx(() -> !save().isDisabled()));
        assertEquals(List.of("Das Protokoll lässt sich nicht lesen."), lines(saved().get("protokoll.txt")));
    }
}
