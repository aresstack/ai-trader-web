package demo.ui.fx.setup.report;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.WindowPicture.Cover;
import demo.ui.fx.setup.report.WindowPicture.Why;
import demo.ui.fx.window.DockWidget;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What of a window can still be read in the picture that goes into a report. Every name and number is invented. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WindowPicturesTest {
    private static final PersonalData DATA = new PersonalData(new PersonalData.Known(List.of("7000123456"),
            List.of(new Instrument("DEMO-A", "Demo Industrie AG", "", "EUR"), new Instrument("DEMO-B", "Call Demo Chemie 145 September 2027", "", "EUR")),
            "", "", "", List.of(new BigDecimal("1750"))));
    private Stage stage;

    @BeforeAll static void startToolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (stage != null) stage.close();
            return null;
        });
    }

    private WindowPicture picture(Callable<Pane> window) throws Exception {
        onFx(() -> {
            stage = new Stage();
            stage.setScene(new Scene(window.call(), 600, 400));
            stage.show();
            return null;
        });
        // The rows of a table are there after the first pulse.
        Thread.sleep(300);
        return onFx(() -> WindowPictures.take(stage, DATA).getFirst());
    }

    /** Why the middle of a part is covered, null where it can be read. */
    private static Why cover(WindowPicture picture, Node part) {
        Bounds place = part.localToScene(part.getLayoutBounds());
        return picture.covers().stream().filter(cover -> cover.area().contains(place.getCenterX(), place.getCenterY())).map(Cover::why).findFirst().orElse(null);
    }

    private static TableView<String[]> table(List<String> columns, String[]... rows) {
        TableView<String[]> table = new TableView<>(FXCollections.observableArrayList(rows));
        for (int i = 0; i < columns.size(); i++) {
            int column = i;
            TableColumn<String[], String> shown = new TableColumn<>(columns.get(i));
            shown.setPrefWidth(160);
            shown.setCellValueFactory(row -> new SimpleStringProperty(row.getValue()[column]));
            table.getColumns().add(shown);
        }
        return table;
    }

    /** The cells something is written in. */
    private static List<TableCell<?, ?>> cells(TableView<?> table) {
        List<TableCell<?, ?>> cells = new ArrayList<>();
        for (Node found : table.lookupAll(".table-cell")) if (found instanceof TableCell<?, ?> cell && cell.getText() != null && !cell.getText().isEmpty()) cells.add(cell);
        return cells;
    }

    @Test void inAnOrdinaryWindowOnlyWhatIsRecognisedIsCovered() throws Exception {
        Label account = new Label("Depot 7000123456"), name = new Label("Demo Industrie AG"), price = new Label("97,02 €"), heading = new Label("Watchlist"),
                stake = new Label("1.750 € · Risiko 40 €");
        WindowPicture picture = picture(() -> new VBox(10, account, name, price, heading, stake));
        assertEquals("Hauptfenster", picture.title());
        assertEquals(Why.PRIVATE, cover(picture, account));
        assertEquals(Why.SECURITY, cover(picture, name));
        assertEquals(Why.MONEY, cover(picture, stake), "what the user puts into one trade");
        assertNull(cover(picture, price));
        assertNull(cover(picture, heading));
    }

    @Test void inTheWindowsAboutMoneyEveryNumberAndEveryRowIsCovered() throws Exception {
        TableView<String[]> positions = table(List.of("Instrument", "Wert"), new String[] {"Unbekannter Schein", "1.760,00"}, new String[] {"Noch einer", "354,50"});
        Label heading = new Label("Positionswert"), value = new Label("6.948,30 EUR");
        TitledPane more = new TitledPane("2 weitere", new Label("Ohne Zahl"));
        TextField thought = new TextField("Die Zahlen waren gut");
        VBox depot = new VBox(6, heading, value, positions, more, thought);
        depot.getProperties().put(PanelKind.class, PanelKind.PORTFOLIO);
        WindowPicture picture = picture(() -> depot);
        assertNull(cover(picture, heading));
        assertEquals(Why.MONEY, cover(picture, value));
        List<TableCell<?, ?>> cells = cells(positions);
        assertEquals(4, cells.size());
        for (TableCell<?, ?> cell : cells) assertEquals(cell.getText().contains(",") ? Why.MONEY : Why.SECURITY, cover(picture, cell.lookup(".text")), cell.getText());
        assertEquals(Why.PRIVATE, cover(picture, thought), "what the user thinks of it");
        // The part below a heading is judged by itself.
        assertNull(cover(picture, more.getContent()));
    }

    /** Shown again when the user wants securities to be seen, unlike amounts and notes. */
    @Test void inTheWindowsAboutMoneyANameWithFiguresIsNoAmountAndANoteNoName() throws Exception {
        TableView<String[]> orders = table(List.of("Auftrag"), new String[] {"Call Demo Chemie 145 September 2027"}, new String[] {"Call Demo Chemie 145 September 2027: 12"},
                new String[] {"Call Demo Chemie 150 September 2027"});
        TextField name = new TextField("Demo Industrie AG"), thought = new TextField("Demo Industrie AG war billig");
        VBox window = new VBox(6, orders, name, thought);
        window.getProperties().put(PanelKind.class, PanelKind.ORDERS);
        WindowPicture picture = picture(() -> window);
        assertEquals(List.of(Why.SECURITY, Why.MONEY, Why.MONEY), cells(orders).stream().map(cell -> cover(picture, cell.lookup(".text"))).toList());
        assertEquals(Why.SECURITY, cover(picture, name));
        assertEquals(Why.PRIVATE, cover(picture, thought));
    }

    @Test void aNameTheWindowHasShortenedIsRecognised() throws Exception {
        Label name = new Label("Demo Ind."), other = new Label("Dt. Demo");
        AdvisorMay.read(name, "Demo Industrie AG");
        WindowPicture picture = picture(() -> new VBox(10, name, other));
        assertEquals(Why.SECURITY, cover(picture, name));
        assertNull(cover(picture, other));
    }

    @Test void aConversationIsCoveredWordByWord() throws Exception {
        Label said = new Label("Kannst du mir das erklären?"), beside = new Label("Berater");
        TextField typed = new TextField("Ich überlege noch");
        VBox talk = new VBox(6, said, typed);
        WindowPicture picture = picture(() -> {
            Confidential.mark(talk);
            return new VBox(6, beside, talk);
        });
        assertEquals(Why.PRIVATE, cover(picture, said));
        assertEquals(Why.PRIVATE, cover(picture, typed));
        assertNull(cover(picture, beside));
    }

    @Test void oneColumnOfATableMayConcernTheUserAlone() throws Exception {
        TableView<String[]> table = table(List.of("Name", "Wofür"), new String[] {"Zölle", "Du hältst Chipwerte"}, new String[] {"Zinsen", "Für den Kredit"});
        Confidential.mark(table.getColumns().getLast());
        WindowPicture picture = picture(() -> new VBox(table));
        List<TableCell<?, ?>> cells = cells(table);
        assertEquals(4, cells.size());
        for (TableCell<?, ?> cell : cells) assertEquals(cell.getText().contains(" ") ? Why.PRIVATE : null, cover(picture, cell.lookup(".text")), cell.getText());
    }

    @Test void whatConcernsTheUserOnlyAtTimesIsReadableOtherwise() throws Exception {
        Label held = new Label("Der Schein verliert jeden Tag"), other = new Label("Dieser auch"), never = new Label("Und der");
        Confidential.mark(true, held, other);
        Confidential.mark(false, other, never);
        WindowPicture picture = picture(() -> new VBox(10, held, other, never));
        assertEquals(Why.PRIVATE, cover(picture, held));
        assertNull(cover(picture, other));
        assertNull(cover(picture, never));
    }

    @Test void whatFollowsFromTheUsersStakeIsCoveredOnceTheUserHasSetIt() throws Exception {
        Label pieces = new Label("120 Stück");
        TextField amount = new TextField("1.750");
        TableView<String[]> table = table(List.of("Name", "Kosten"), new String[] {"Stuttgart", "1.748,20 €"});
        Confidential.stake(pieces);
        Confidential.stake(table.getColumns().getLast());
        VBox window = new VBox(10, pieces, amount, table);
        WindowPicture own = picture(() -> window);
        List<TableCell<?, ?>> cells = cells(table);
        assertEquals(Why.PRIVATE, cover(own, pieces));
        assertEquals(Why.MONEY, cover(own, amount), "its unit stands beside the field");
        assertNull(cover(own, cells.getFirst().lookup(".text")));
        assertEquals(Why.PRIVATE, cover(own, cells.getLast().lookup(".text")));
        // The amount the program proposes to everybody is no secret.
        WindowPicture usual = onFx(() -> WindowPictures.take(stage, new PersonalData(new PersonalData.Known(List.of(), List.of(), "", "", "", List.of())))).getFirst();
        for (Node part : List.of(pieces, amount, cells.getLast().lookup(".text"))) assertNull(cover(usual, part));
    }

    @Test void whatIsPaintedIsCoveredWhereItsOwnerSays() throws Exception {
        Canvas chart = new Canvas(400, 200);
        Confidential.painted(chart, () -> List.of(new BoundingBox(300, 20, 90, 15)));
        Confidential.names(chart, () -> List.of(new BoundingBox(10, 20, 60, 15)));
        chart.relocate(50, 60);
        WindowPicture picture = picture(() -> new Pane(chart));
        assertEquals(List.of(new Cover(new Rectangle2D(349, 80, 92, 15), Why.MONEY), new Cover(new Rectangle2D(59, 80, 62, 15), Why.SECURITY)), List.copyOf(picture.covers()));
    }

    @Test void whatCannotBeSeenCoversNothing() throws Exception {
        Label below = new Label("Depot 7000123456"), hidden = new Label("Depot 7000123456");
        hidden.setVisible(false);
        VBox content = new VBox(500, new Label("Oben"), below);
        ScrollPane scrolled = new ScrollPane(content);
        scrolled.setPrefHeight(100);
        scrolled.setMaxHeight(100);
        assertEquals(List.of(), List.copyOf(picture(() -> new VBox(hidden, scrolled)).covers()));
    }

    @Test void aWindowInFrontIsNotCoveredByTheOneBehind() throws Exception {
        Label behind = new Label("Depot 7000123456 und noch viel mehr Worte dahinter"), front = new Label("Kurse");
        DockWidget one = new DockWidget("Hinten", behind), other = new DockWidget("Vorn", front);
        WindowPicture picture = picture(() -> {
            one.resizeRelocate(20, 20, 400, 200);
            other.resizeRelocate(120, 30, 400, 200);
            Pane middle = new Pane(one, other);
            one.setPrefSize(400, 200);
            other.setPrefSize(400, 200);
            return middle;
        });
        assertTrue(!picture.covers().isEmpty(), "its beginning looks out at the left");
        for (Cover cover : picture.covers()) assertTrue(cover.area().getMaxX() <= 120, cover.toString());
    }

    @Test void noticesLieOnEverything() throws Exception {
        Label behind = new Label("Depot 7000123456"), words = new Label("Alles gut");
        VBox notice = new VBox(words);
        notice.getStyleClass().add("notice-card");
        notice.setPrefSize(300, 100);
        assertEquals(List.of(), List.copyOf(picture(() -> new Pane(behind, notice)).covers()));
    }

    @Test void inTheFileNothingIsLeftBelowACover() throws Exception {
        Label account = new Label("Depot 7000123456"), name = new Label("Demo Industrie AG");
        WindowPicture picture = picture(() -> new VBox(10, account, name));
        Bounds first = account.localToScene(account.getLayoutBounds()), second = name.localToScene(name.getLayoutBounds());
        BufferedImage hidden = read(picture.written(true)), shown = read(picture.written(false));
        assertEquals(600, hidden.getWidth());
        assertEquals(1, colours(hidden, first));
        assertEquals(1, colours(hidden, second));
        assertEquals(WindowPicture.GREY.getRGB(), hidden.getRGB((int) first.getCenterX(), (int) first.getCenterY()));
        assertEquals(1, colours(shown, first), "the account stays covered whatever is done with securities");
        assertNotEquals(1, colours(shown, second));
    }

    private static BufferedImage read(WindowPicture.Written picture) throws Exception {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        picture.to(file);
        return ImageIO.read(new ByteArrayInputStream(file.toByteArray()));
    }

    /** How many colours the words of a label are written in, its edges left out. */
    private static long colours(BufferedImage image, Bounds place) {
        java.util.Set<Integer> found = new java.util.HashSet<>();
        for (int x = (int) place.getMinX() + 1; x < place.getMaxX() - 1; x++)
            for (int y = (int) place.getMinY() + 1; y < place.getMaxY() - 1; y++) found.add(image.getRGB(x, y));
        return found.size();
    }

    @Test void aCoverIsCutAroundWhatLiesAbove() {
        Rectangle2D area = new Rectangle2D(0, 0, 100, 40);
        assertEquals(List.of(area), WindowPicture.without(area, new Rectangle2D(200, 0, 10, 10)));
        assertEquals(List.of(), WindowPicture.without(area, new Rectangle2D(-5, -5, 200, 100)));
        double left = WindowPicture.without(area, new Rectangle2D(20, 10, 50, 10)).stream().mapToDouble(part -> part.getWidth() * part.getHeight()).sum();
        assertEquals(100 * 40 - 50 * 10, left);
    }
}
