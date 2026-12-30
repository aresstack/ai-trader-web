package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.InsiderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.ActiveDesk;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An alarm is set where the user is: in the chart with two clicks, everywhere else in the small strip. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AlertInputTest {
    @TempDir Path home;
    private DemoDesk program;
    private Robot robot;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        if (program != null) program.close();
    }

    private AlertDesk desk() {
        return program.services().find(AlertDesk.class).orElseThrow();
    }

    private AlertActions actions() {
        return program.services().find(AlertActions.class).orElseThrow();
    }

    /** What the user has set, without the one the program brings along. */
    private List<AlertView> set() {
        return desk().views().stream().filter(view -> view.alert().instrument() != null || !view.alert().text().contains("Order")).toList();
    }

    private void open() throws Exception {
        program = DemoDesk.open(home);
        robot = onFx(Robot::new);
    }

    private CandleChart chart() throws Exception {
        return onFx(() -> find(program.stage().getScene().getRoot(), CandleChart.class).orElseThrow());
    }

    private static <T extends Node> Optional<T> find(Node node, Class<T> type) {
        if (type.isInstance(node) && node.isVisible()) return Optional.of(type.cast(node));
        if (!(node instanceof Parent parent) || !node.isVisible()) return Optional.empty();
        return parent.getChildrenUnmodifiable().stream().map(child -> find(child, type)).flatMap(Optional::stream).findFirst();
    }

    private void rightClick(Node node, double x, double y) throws Exception {
        onFx(() -> {
            Point2D at = node.localToScreen(x, y);
            robot.mouseMove(at);
            return null;
        });
        Thread.sleep(80);
        onFx(() -> { robot.mousePress(MouseButton.SECONDARY); return null; });
        Thread.sleep(50);
        onFx(() -> { robot.mouseRelease(MouseButton.SECONDARY); return null; });
        await("the menu", () -> onFx(() -> menu() != null));
    }

    private static ContextMenu menu() {
        for (Window window : Window.getWindows()) if (window instanceof ContextMenu menu && menu.isShowing()) return menu;
        return null;
    }

    private static MenuItem item(String start) {
        return menu().getItems().stream().filter(item -> item.getText() != null && item.getText().startsWith(start)).findFirst().orElseThrow();
    }

    private static void choose(String start) throws Exception {
        onFx(() -> {
            ContextMenu shown = menu();
            item(start).fire();
            shown.hide();
            return null;
        });
    }

    private AlertInput strip() throws Exception {
        await("the strip is there", () -> onFx(() -> actions().showing() != null));
        return onFx(() -> actions().showing());
    }

    private static TextField field(AlertInput strip, String name) {
        return (TextField) strip.lookup("#alert-" + name);
    }

    private static String hint(AlertInput strip) {
        return ((Label) strip.lookup("#alert-hint")).getText();
    }

    private static List<Button> offers(AlertInput strip) {
        return strip.lookupAll(".alert-offer").stream().map(Button.class::cast).toList();
    }

    @SuppressWarnings("unchecked")
    private static String side(AlertInput strip) {
        return String.valueOf(((ComboBox<Object>) strip.lookup("#alert-side")).getValue());
    }

    private void kind(AlertInput strip, String label) throws Exception {
        onFx(() -> {
            MenuButton kinds = (MenuButton) strip.lookup("#alert-kind");
            kinds.show();
            return null;
        });
        onFx(() -> {
            MenuButton kinds = (MenuButton) strip.lookup("#alert-kind");
            MenuItem found = kinds.getItems().stream().flatMap(item -> item instanceof Menu menu ? menu.getItems().stream() : java.util.stream.Stream.of(item))
                    .filter(item -> label.equals(item.getText())).findFirst().orElseThrow();
            found.fire();
            kinds.hide();
            return null;
        });
    }

    private void picture(String name) throws Exception {
        Thread.sleep(350);
        onFx(() -> {
            UiPreview.screen(name);
            return null;
        });
    }

    @Test void twoClicksInTheChartSetAnAlarmWhoseLineCanBeDragged() throws Exception {
        open();
        CandleChart chart = chart();
        await("the chart is drawn", () -> onFx(() -> chart.projection() != null));
        rightClick(chart, 300, 150);
        assertTrue(onFx(() -> item("Alarm bei ").getText()).endsWith("€"), onFx(() -> item("Alarm bei ").getText()));
        picture("alert-menu.png");
        double clicked = onFx(() -> chart.projection().price(150));
        choose("Alarm bei ");
        assertEquals(1, set().size());
        Alert alert = set().getFirst().alert();
        BigDecimal mark = ((PriceCondition) alert.condition()).price();
        assertEquals(clicked, mark.doubleValue(), 0.02, "the price under the mouse");
        await("its line is in the chart", () -> onFx(() -> chart.priceLineTag(alert.id()) != null));
        picture("alert-line.png");

        // The line is taken by its tag and let go further down.
        Point2D tag = onFx(() -> {
            var bounds = chart.localToScreen(chart.priceLineTag(alert.id()));
            return new Point2D(bounds.getCenterX(), bounds.getCenterY());
        });
        onFx(() -> { robot.mouseMove(tag); return null; });
        Thread.sleep(80);
        onFx(() -> { robot.mousePress(MouseButton.PRIMARY); return null; });
        for (int step = 1; step <= 8; step++) {
            int at = step;
            onFx(() -> { robot.mouseMove(tag.getX(), tag.getY() + 10 * at); return null; });
            Thread.sleep(25);
        }
        onFx(() -> { robot.mouseRelease(MouseButton.PRIMARY); return null; });
        await("the alarm has moved with it", () -> desk().find(alert.id()).map(moved -> ((PriceCondition) moved.condition()).price().compareTo(mark) < 0).orElse(false));

        // A right click on the line offers what can be done with this very alarm.
        onFx(() -> { robot.mouseMove(tag.getX(), tag.getY() + 80); return null; });
        var line = onFx(() -> chart.priceLineTag(alert.id()));
        rightClick(chart, line.getCenterX(), line.getCenterY());
        choose("Alarm bei " + AlertText.price(((PriceCondition) desk().find(alert.id()).orElseThrow().condition()).price(), "EUR") + " löschen");
        assertTrue(set().isEmpty());
        await("and the line is gone", () -> onFx(() -> chart.priceLineTag(alert.id()) == null));
    }

    @Test void theStripProposesAPriceAndFollowsWhatIsTyped() throws Exception {
        open();
        Instrument share = program.instrument("DEMO-T1");
        onFx(() -> {
            actions().open(program.stage().getScene().getRoot(), 500, 250, share, null, null);
            return null;
        });
        AlertInput strip = strip();
        await("a price is proposed", () -> onFx(() -> !field(strip, "price").getText().isBlank()));
        assertTrue(onFx(() -> offers(strip).size()) >= 4, "" + onFx(() -> offers(strip).stream().map(Labeled::getText).toList()));
        assertEquals("fällt unter", onFx(() -> side(strip)), "below the price now");
        assertTrue(onFx(() -> hint(strip)).startsWith("Noch "), onFx(() -> hint(strip)));
        picture("alert-strip.png");
        onFx(() -> {
            ThemeManager.get().preview(Theme.DARK);
            return null;
        });
        picture("alert-strip-dark.png");

        // Typed by hand, with the keyboard only: the side follows the price, Enter sets the alarm.
        BigDecimal above = program.price(share).multiply(new BigDecimal("1.03")).setScale(1, java.math.RoundingMode.HALF_UP);
        type(above.toPlainString().replace('.', ','));
        assertEquals("steigt über", onFx(() -> side(strip)));
        onFx(() -> { robot.keyPress(KeyCode.ENTER); robot.keyRelease(KeyCode.ENTER); return null; });
        await("it is set", () -> set().size() == 1);
        assertEquals(PriceCondition.above(above), set().getFirst().alert().condition());
        await("the strip is gone", () -> onFx(() -> actions().showing() == null));
        assertTrue(set().getFirst().alert().listing() != null, "with the venue whose price was shown");

        // The next one shows what is there already and takes it away with one click.
        onFx(() -> {
            actions().open(program.stage().getScene().getRoot(), 500, 250, share, null, null);
            return null;
        });
        AlertInput next = strip();
        await("the other alarm is listed", () -> onFx(() -> next.lookup(".alert-other") != null));
        picture("alert-strip-others.png");
        onFx(() -> {
            ((Button) next.lookup(".alert-other").lookup(".icon-button")).fire();
            return null;
        });
        assertTrue(set().isEmpty());
    }

    @Test void theWatchlistShowsTheNearestAlarmAndAClickSetsOne() throws Exception {
        open();
        // In a narrow column the watchlist has two lines per value; the columns belong to its table.
        demo.ui.fx.present.Stagehand.get().set("watchlist", "Ansicht", "Tabelle");
        await("the table", () -> onFx(() -> program.stage().getScene().getRoot().lookup("#watchlist-entries") instanceof TreeTableView<?>));
        TreeTableView<?> table = onFx(() -> (TreeTableView<?>) program.stage().getScene().getRoot().lookup("#watchlist-entries"));
        onFx(() -> {
            table.getColumns().stream().filter(column -> column.getUserData() == QuoteColumn.ALERT).findFirst()
                    .ifPresent(column -> TableColumns.on(table).choose(true, column));
            // As wide as whoever wants more than name and price makes the list.
            Parent parent = table.getParent();
            while (!(parent instanceof SplitPane split && split.getOrientation() == Orientation.HORIZONTAL)) parent = parent.getParent();
            ((SplitPane) parent).setDividerPosition(0, 0.3);
            return null;
        });
        Instrument share = program.instrument("DEMO-A");
        BigDecimal near = program.price(share).multiply(new BigDecimal("0.98")).setScale(1, java.math.RoundingMode.HALF_UP);
        desk().add(AlertRequest.below(share, null, near));
        desk().add(AlertRequest.below(share, null, near.subtract(BigDecimal.TWO)));
        String said = "unter " + AlertText.price(near) + " +1";
        await("the nearest of the two is in the list", () -> onFx(() -> cell(table, said).isPresent()));
        picture("alert-column.png");

        // A click into the empty cell of another security opens the strip for that one.
        TreeTableCell<?, ?> empty = onFx(() -> cell(table, "").orElseThrow());
        String name = onFx(() -> empty.getTableRow().lookupAll(".tree-table-cell").stream().map(cell -> ((Labeled) cell).getText())
                .filter(text -> text != null && text.startsWith("Demo")).findFirst().orElseThrow());
        onFx(() -> {
            robot.mouseMove(empty.localToScreen(empty.getWidth() / 2, empty.getHeight() / 2));
            return null;
        });
        Thread.sleep(80);
        onFx(() -> { robot.mouseClick(MouseButton.PRIMARY); return null; });
        AlertInput strip = strip();
        assertEquals(name, onFx(() -> ((MenuButton) strip.lookup("#alert-subject")).getText()));
        await("a price is proposed", () -> onFx(() -> !field(strip, "price").getText().isBlank()));
        onFx(() -> { robot.keyPress(KeyCode.ENTER); robot.keyRelease(KeyCode.ENTER); return null; });
        await("it is set and stands in the cell", () -> onFx(() -> set().size() == 3 && empty.getText() != null && !empty.getText().isEmpty()));
    }

    /** The cell of the column "Alarm" with this text. */
    private static Optional<TreeTableCell<?, ?>> cell(TreeTableView<?> table, String text) {
        return table.lookupAll(".tree-table-cell").stream().filter(TreeTableCell.class::isInstance).<TreeTableCell<?, ?>>map(cell -> (TreeTableCell<?, ?>) cell)
                .filter(cell -> cell.getTableColumn() != null && cell.getTableColumn().getUserData() == QuoteColumn.ALERT && text.equals(cell.getText())).findFirst();
    }

    private void type(String text) throws Exception {
        for (char one : text.toCharArray()) {
            KeyCode key = one == ',' ? KeyCode.COMMA : KeyCode.getKeyCode(String.valueOf(one));
            onFx(() -> { robot.keyPress(key); robot.keyRelease(key); return null; });
            Thread.sleep(30);
        }
        Thread.sleep(120);
    }

    /** Looked up in the title bar, a security gets its alarm at once; no window opens for it. */
    @Test void aHitOfTheSearchGetsAnAlarmWithoutBeingOpened() throws Exception {
        open();
        TextField search = onFx(() -> DemoDesk.control("global-search", TextField.class).orElseThrow());
        onFx(() -> {
            search.requestFocus();
            search.setText("Demo Chemie");
            return null;
        });
        await("the search has found it", () -> onFx(() -> hit("Demo Chemie AG").isPresent()));
        int windows = windows();
        rightClick(onFx(() -> hit("Demo Chemie AG").orElseThrow()), 60, 12);
        picture("alert-search-menu.png");
        choose("Alarm …");
        AlertInput strip = strip();
        assertEquals("Demo Chemie AG", onFx(() -> ((MenuButton) strip.lookup("#alert-subject")).getText()));
        assertEquals("", onFx(search::getText), "the search is over");
        assertTrue(onFx(() -> hit("Demo Chemie AG").isEmpty()));
        await("a price is proposed", () -> onFx(() -> !field(strip, "price").getText().isBlank()));
        picture("alert-search-strip.png");
        onFx(() -> { robot.keyPress(KeyCode.ENTER); robot.keyRelease(KeyCode.ENTER); return null; });
        await("it is set", () -> desk().alerts(program.instrument("DEMO-C")).size() == 1);
        assertEquals(windows, windows());
    }

    private int windows() throws Exception {
        return onFx(() -> program.services().find(ActiveDesk.class).orElseThrow().get().state().panels().size());
    }

    private static Optional<Node> hit(String name) {
        return Window.getWindows().stream().filter(window -> window.isShowing() && window.getScene() != null)
                .flatMap(window -> window.getScene().getRoot().lookupAll(".search-hit").stream())
                .filter(cell -> cell.lookupAll(".label").stream().anyMatch(label -> name.equals(((Labeled) label).getText()))).findFirst();
    }

    /** Where a window is all about one thing, an alarm for just this takes one click, and another one takes it away. */
    @Test void aWindowOffersTheAlarmForWhatItIsAbout() throws Exception {
        open();
        Instrument share = program.instrument("DEMO-A");
        assertEquals(List.of("Alarm …"), alarms(share, PanelKind.WATCHLIST));
        assertEquals(List.of("Alarm …", "Alarm bei Insiderkauf"), alarms(share, PanelKind.INSIDER_TRADES));
        assertEquals(List.of("Alarm …", "Alarm bei neuer Analystenbewertung"), alarms(share, PanelKind.ANALYSTS));
        assertEquals(List.of("Alarm …", "[Alarm bei neuer Analystenbewertung (ohne ISIN nicht möglich)]"), alarms(program.instrument("DEMO-T1"), PanelKind.ANALYSTS));

        onFx(() -> { actions().on(share, AlertOccasion.INSIDER_PURCHASE).fire(); return null; });
        assertEquals("Insiderkauf", desk().alerts(share).getFirst().text());
        assertTrue(desk().alerts(share).getFirst().repeating(), "every purchase is news");
        assertTrue(onFx(() -> ((CheckMenuItem) actions().on(share, AlertOccasion.INSIDER_PURCHASE)).isSelected()));
        assertFalse(onFx(() -> ((CheckMenuItem) actions().on(share, AlertOccasion.ANALYST_RATING)).isSelected()));
        onFx(() -> { actions().on(share, AlertOccasion.INSIDER_PURCHASE).fire(); return null; });
        assertTrue(desk().alerts(share).isEmpty());

        // What an advisor has proposed is agreed to, not set a second time.
        desk().propose(AlertRequest.of(share, null, new InsiderCondition(InsiderCondition.Trade.BUY)).by("Berater"));
        assertFalse(onFx(() -> ((CheckMenuItem) actions().on(share, AlertOccasion.INSIDER_PURCHASE)).isSelected()));
        onFx(() -> { actions().on(share, AlertOccasion.INSIDER_PURCHASE).fire(); return null; });
        assertEquals(1, desk().alerts(share).size());
        assertFalse(desk().alerts(share).getFirst().proposed());
    }

    /** The entries about alarms in the common menu of a window of this kind; what cannot be chosen in brackets. */
    private List<String> alarms(Instrument instrument, PanelKind window) throws Exception {
        InstrumentActions menus = program.services().find(InstrumentActions.class).orElseThrow();
        return onFx(() -> menus.items(new InstrumentActions.Target(instrument, null, null, window, program.stage().getScene().getRoot())).stream()
                .filter(item -> item.getText() != null && item.getText().startsWith("Alarm")).map(item -> item.isDisable() ? "[" + item.getText() + "]" : item.getText()).toList());
    }

    @Test void anotherKindAsksForItsOwnSettingsAndAnAlarmIsChangedInTheSameStrip() throws Exception {
        open();
        Instrument share = program.instrument("DEMO-A");
        onFx(() -> {
            actions().open(program.stage().getScene().getRoot(), 500, 250, share, null, null);
            return null;
        });
        AlertInput strip = strip();
        await("a price is proposed", () -> onFx(() -> !field(strip, "price").getText().isBlank()));
        assertTrue(onFx(() -> offers(strip).stream().map(Labeled::getText).noneMatch(offer -> offer.startsWith("in ") || offer.startsWith("morgen"))),
                "a price is no time of day");
        kind(strip, "Uhrzeit");
        onFx(() -> {
            offers(strip).stream().filter(offer -> offer.getText().equals("in 1 Stunde")).findFirst().orElseThrow().fire();
            return null;
        });
        assertEquals("in 1 Stunde", onFx(() -> field(strip, "when").getText()));
        assertFalse(onFx(() -> strip.lookup("#alert-set").isDisabled()));
        picture("alert-strip-time.png");
        kind(strip, "Veränderung");
        onFx(() -> { field(strip, "percent").setText("3"); return null; });
        await("yesterday's close is known", () -> onFx(() -> hint(strip).startsWith("Bei ")));
        picture("alert-strip-percent.png");
        kind(strip, "Nachricht");
        onFx(() -> { field(strip, "words").setText("Gewinnwarnung, Prognose"); return null; });
        picture("alert-strip-news.png");
        assertEquals("Jedes Mal", onFx(() -> ((MenuButton) strip.lookup("#alert-times")).getText()), "news are meant for every time");
        onFx(() -> { ((Button) strip.lookup("#alert-set")).fire(); return null; });
        assertEquals(1, set().size());
        Alert news = set().getFirst().alert();
        assertEquals(new NewsCondition(List.of("Gewinnwarnung", "Prognose")), news.condition());
        assertTrue(news.repeating());

        onFx(() -> {
            actions().change(program.stage().getScene().getRoot(), 500, 250, news);
            return null;
        });
        AlertInput change = strip();
        assertEquals("Gewinnwarnung, Prognose", onFx(() -> field(change, "words").getText()));
        onFx(() -> {
            field(change, "words").setText("Übernahme");
            field(change, "note").setText("Gerücht prüfen");
            return null;
        });
        picture("alert-strip-change.png");
        onFx(() -> { ((Button) change.lookup("#alert-set")).fire(); return null; });
        assertEquals(1, set().size(), "changed, not set a second time");
        Alert changed = set().getFirst().alert();
        assertEquals(news.id(), changed.id());
        assertEquals("Gerücht prüfen", changed.note());
        assertEquals(new NewsCondition(List.of("Übernahme")), changed.condition());
        assertFalse(changed.unseen());
    }
}
