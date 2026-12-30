package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The title bar of a window at every width: nothing sticks out, and what has no room is in its menu. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PanelHeaderTest {
    private final List<String> done = new ArrayList<>();
    private Stage stage;
    private Pane root;
    private PanelHeader bar;
    private Label code, price;
    private ComboBox<String> venue;
    private ToggleSwitch small;
    private IconButton refresh, maximize, minimize, close;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // another test of this run started the toolkit
        }
        onFx(() -> {
            bar = new PanelHeader("Time & Sales");
            refresh = button(Icons.REFRESH, "Aktualisieren");
            maximize = button(Icons.EXPAND, "Maximieren");
            minimize = button(Icons.MINIMIZE, "Minimieren");
            close = button(Icons.CLOSE, "Schließen");
            bar.addButton(refresh, PanelHeader.Stays.WITH_ROOM);
            bar.addButton(maximize, PanelHeader.Stays.WITH_ROOM);
            bar.addButton(minimize, PanelHeader.Stays.ALWAYS);
            bar.addButton(close, PanelHeader.Stays.ALWAYS);
            code = new Label("DEMO01");
            code.setMinWidth(Region.USE_PREF_SIZE);
            venue = new ComboBox<>(FXCollections.observableArrayList("Xetra", "Tradegate", "Stuttgart"));
            venue.setValue("Xetra");
            venue.setPrefWidth(150);
            venue.setTooltip(new Tooltip("Handelsplatz"));
            small = new ToggleSwitch("Kleinere Umsätze ausblenden", null);
            price = new Label("103,42 EUR");
            root = new Pane(bar);
            stage = new Stage();
            Scene scene = new Scene(root, 900, 200);
            demo.ui.fx.theme.ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            stage.close();
            return null;
        });
    }

    @Test void nothingSticksOutAtAnyWidthAndTheCodeTheMenuMinimizingAndClosingAlwaysStay() throws Exception {
        onFx(() -> {
            fill();
            size(900);
            for (double width = 900; width >= bar.leastWidth(); width -= 7) {
                size(width);
                List<Node> shown = shown();
                double end = 0;
                for (Node part : shown) {
                    Bounds place = part.getBoundsInParent();
                    assertTrue(place.getMinX() >= end - 0.5, width + ": " + part + " lies over its neighbour");
                    end = place.getMaxX();
                }
                assertTrue(end <= width, width + ": the bar ends at " + end);
                assertTrue(isShown(code) && isShown(minimize) && isShown(close) && isShown(options()), "missing at " + width);
                assertSame(minimize, shown.get(shown.size() - 2).lookup(".icon-button"), "minimizing stands beside closing at " + width);
                assertSame(close, shown.getLast().lookup(".icon-button"));
                assertTrue(code.getWidth() >= code.prefWidth(-1) - 0.5, "the code is cut at " + width);
            }
            return null;
        });
    }

    /** At the least width a window can get everything that always stays is there whole, and nothing else. */
    @Test void theLeastWidthIsWhatAlwaysStaysNeeds() throws Exception {
        onFx(() -> {
            fill();
            size(900);
            size(bar.leastWidth());
            assertEquals(List.of(options(), minimize, close), bar.lookupAll(".icon-button").stream().filter(this::isShown).toList());
            assertTrue(isShown(code) && code.getWidth() >= code.prefWidth(-1) - 0.5);
            assertFalse(isShown(price));
            bar.setTitleLead(null);
            size(bar.leastWidth());
            assertTrue(bar.titleLabel().getWidth() > 20, "a window without an instrument can still be told by its name");
            return null;
        });
    }

    /** The bar does not look crammed as long as a button of the window could make room. */
    @Test void theButtonsLeaveWhileThereIsStillSomeAir() throws Exception {
        onFx(() -> {
            fill();
            for (int width = 900; width >= 300; width--) {
                size(width);
                if (!isShown(maximize)) return null;
                double own = small.localToScene(small.getLayoutBounds()).getMaxX();
                assertTrue(firstButton() - own >= 20, width + ": the buttons touch the window's own controls");
            }
            throw new AssertionError("the buttons never left");
        });
    }

    /** A price cannot stand in a menu. It is in the card of the instrument's code while the bar has no room for it, and only then. */
    @Test void aFigureThatLeavesTheBarIsInTheCardOfTheCode() throws Exception {
        onFx(() -> {
            Label again = new Label("noch einmal");
            fill();
            PanelHeader.orInCard(price, () -> again);
            size(900);
            assertEquals(List.of(), PanelHeader.leftOut(code));
            size(bar.leastWidth());
            assertFalse(isShown(price));
            assertEquals(List.of(again), PanelHeader.leftOut(code));
            assertEquals(List.of(), PanelHeader.leftOut(root), "nothing for a code outside a title bar");
            assertTrue(bar.menuItems().stream().noneMatch(item -> "103,42 EUR".equals(item.getText())));
            return null;
        });
    }

    @Test void whatHasNoRoomLeavesInAFixedOrder() throws Exception {
        onFx(() -> {
            fill();
            List<Node> order = List.of(refresh, maximize, small, venue, price);
            int gone = 0;
            size(900);
            for (double width = 900; width >= bar.leastWidth(); width--) {
                size(width);
                int now = 0;
                while (now < order.size() && !isShown(order.get(now))) now++;
                for (Node later : order.subList(now, order.size())) assertTrue(isShown(later), width + ": out of order");
                assertTrue(now >= gone, width + ": something came back while the window got narrower");
                gone = now;
            }
            assertEquals(order.size(), gone, "at the least width only the code, the menu, minimizing and closing are left");
            size(900);
            order.forEach(node -> assertTrue(isShown(node), "with enough room everything is back"));
            return null;
        });
    }

    @Test void theMenuStandsInForWhatHasNoRoom() throws Exception {
        onFx(() -> {
            fill();
            size(900);
            assertEquals(List.of("Anheften"), texts(bar.menuItems()), "nothing stands there twice");

            size(210);
            assertFalse(isShown(venue) || isShown(small) || isShown(maximize));
            List<MenuItem> items = bar.menuItems();
            assertEquals(List.of("Handelsplatz: Xetra", "Kleinere Umsätze ausblenden", "-", "Aktualisieren", "Maximieren", "-", "Anheften"), texts(items));

            // The entries work the controls themselves, so whatever listens to those hears it.
            venue.valueProperty().addListener((observable, old, value) -> done.add(value));
            Menu places = (Menu) items.getFirst();
            assertEquals(List.of("Xetra", "Tradegate", "Stuttgart"), texts(places.getItems()));
            assertTrue(((RadioMenuItem) places.getItems().getFirst()).isSelected());
            fire(places.getItems().get(1));
            assertEquals("Tradegate", venue.getValue());
            assertFalse(((CheckMenuItem) items.get(1)).isSelected());
            fire(items.get(1));
            assertTrue(small.isSelected());
            fire(items.get(4));
            assertEquals(List.of("Tradegate", "Maximieren"), done);

            items = bar.menuItems();
            assertEquals("Handelsplatz: Tradegate", items.getFirst().getText());
            assertTrue(((CheckMenuItem) items.get(1)).isSelected(), "the menu shows the state of now");
            return null;
        });
    }

    @Test void theAdvisorsPointAtTheMenuForAControlThatHasNoRoom() throws Exception {
        onFx(() -> {
            fill();
            size(900);
            assertSame(venue, PanelHeader.whereToFind(venue));
            assertEquals(List.of(), PanelHeader.buttonsInMenu(bar));
            size(200);
            assertSame(options(), PanelHeader.whereToFind(venue));
            assertEquals(List.of("Aktualisieren", "Maximieren"), PanelHeader.buttonsInMenu(bar).stream().map(button -> ((IconButton) button).getTooltip().getText()).toList());
            assertEquals(List.of(), PanelHeader.buttonsInMenu(root), "only a title bar has a menu to look in");
            assertSame(close, PanelHeader.whereToFind(close));
            assertSame(root, PanelHeader.whereToFind(root), "anything outside a title bar is where it is");
            return null;
        });
    }

    @Test void aControlTheWindowsMenuListsAnywayIsNotListedTwice() throws Exception {
        onFx(() -> {
            bar.setContent(null, List.of(), List.of(PanelHeader.alsoInMenu(venue), small));
            size(160);
            assertFalse(isShown(venue) || isShown(small));
            assertEquals(List.of("Kleinere Umsätze ausblenden", "-", "Aktualisieren", "Maximieren"), texts(bar.menuItems()));
            return null;
        });
    }

    @Test void theMenuButtonIsOnlyThereWhenTheMenuHoldsSomething() throws Exception {
        onFx(() -> {
            // A side window without a menu of its own, as wide as it needs to be.
            bar.setContent(null, List.of(), List.of(venue));
            size(600);
            assertFalse(isShown(options()));
            assertEquals(List.of(), bar.menuItems());
            size(200);
            assertTrue(isShown(options()));
            assertFalse(bar.menuItems().isEmpty());
            size(600);
            assertFalse(isShown(options()));
            bar.setOptions(() -> List.of(new MenuItem("Anheften")));
            size(600);
            assertTrue(isShown(options()));
            return null;
        });
    }

    @Test void aControlItsOwnerHidesTakesNoRoomAndIsNotInTheMenu() throws Exception {
        onFx(() -> {
            fill();
            venue.setVisible(false);
            venue.setManaged(false);
            size(900);
            double without = small.localToScene(small.getLayoutBounds()).getMinX();
            size(200);
            assertFalse(texts(bar.menuItems()).stream().anyMatch(text -> text.startsWith("Handelsplatz")));
            venue.setVisible(true);
            venue.setManaged(true);
            size(900);
            assertTrue(isShown(venue));
            assertTrue(small.localToScene(small.getLayoutBounds()).getMinX() > without + 100);
            return null;
        });
    }

    @Test void inAWindowWithAMiddleTheNameIsCutBeforeTheMiddleIsTouched() throws Exception {
        onFx(() -> {
            Region cards = new Region();
            cards.setPrefSize(100, 24);
            bar.setTitle("Politikberater");
            bar.setContent(cards, List.of(), List.of(small));
            size(900);
            assertEquals(450, cards.getBoundsInParent().getCenterX(), 1);
            assertTrue(isShown(small));
            for (int width = 900; width >= 200; width -= 5) {
                size(width);
                Bounds middle = cards.getBoundsInParent(), name = bar.titleLabel().localToScene(bar.titleLabel().getLayoutBounds());
                assertEquals(100, middle.getWidth(), 0.5);
                assertTrue(name.getMaxX() <= middle.getMinX() + 0.5, width + ": the name lies under the middle");
                assertTrue(middle.getMaxX() <= firstButton(), width + ": the middle lies under the buttons");
            }
            assertFalse(isShown(small));
            return null;
        });
    }

    @Test void whatAWindowShowsBehindItsNameIsCutBeforeAControlLeaves() throws Exception {
        onFx(() -> {
            // As with a warrant in front: the window shows the share behind it and says so after its name.
            Warrant lead = new Warrant("DEMO01");
            lead.setMinWidth(Region.USE_PREF_SIZE);
            bar.setTitle("Kurse");
            bar.setTitleLead(lead);
            bar.setContent(null, List.of(), List.of(venue));
            lead.subject.set("Demo Chemie Aktiengesellschaft");
            size(900);
            Label name = bar.titleLabel();
            assertEquals("Kurse: Demo Chemie Aktiengesellschaft", name.getText());
            assertTrue(name.getWidth() >= name.prefWidth(-1) - 0.5);
            assertTrue(isShown(venue));
            int width = 900;
            while (isShown(venue)) size(--width);
            size(width + 1);
            assertTrue(name.getWidth() < name.prefWidth(-1) / 2, "the share was cut first: " + name.getWidth());
            assertTrue(name.getWidth() > 30, "the window's name was not: " + name.getWidth());
            return null;
        });
    }

    /** An instrument in front of a window that shows another one. */
    private static final class Warrant extends Label implements WindowTitle.Lead {
        private final StringProperty subject = new SimpleStringProperty("");

        Warrant(String code) {
            super(code);
        }

        @Override public ObservableValue<String> subject() {
            return subject;
        }

        @Override public ObservableValue<String> explanation() {
            return new SimpleStringProperty("");
        }
    }

    private double firstButton() {
        return bar.lookupAll(".icon-button").stream().filter(this::isShown).mapToDouble(node -> node.localToScene(node.getLayoutBounds()).getMinX())
                .min().orElseThrow();
    }

    /** As in Time & Sales: an instrument, a choice, a switch, a figure and the window's buttons. */
    private void fill() {
        bar.setTitleLead(code);
        bar.setContent(null, List.of(), List.of(price, venue, small));
        bar.setOptions(() -> List.of(new MenuItem("Anheften")));
    }

    private IconButton button(String icon, String name) {
        IconButton button = new IconButton(icon, name);
        button.setOnAction(event -> done.add(name));
        return button;
    }

    private void size(double width) {
        bar.resizeRelocate(0, 0, width, Ui.HEADER_HEIGHT);
        root.applyCss();
        bar.requestLayout();
        bar.layout();
    }

    private Node options() {
        return bar.lookupAll(".icon-button").stream().filter(node -> "Optionen".equals(((IconButton) node).getTooltip().getText())).findFirst().orElseThrow();
    }

    /** What the bar shows, from left to right. */
    private List<Node> shown() {
        return bar.getChildrenUnmodifiable().stream().filter(node -> node.isVisible() && node.getLayoutBounds().getWidth() > 0)
                .sorted(Comparator.comparingDouble(node -> node.getBoundsInParent().getMinX())).toList();
    }

    private boolean isShown(Node node) {
        for (Node at = node; at != bar; at = at.getParent()) if (!at.isVisible()) return false;
        return true;
    }

    private static List<String> texts(List<MenuItem> items) {
        return items.stream().map(item -> item instanceof SeparatorMenuItem ? "-" : item.getText()).toList();
    }

    private static void fire(MenuItem item) {
        if (item instanceof CheckMenuItem tick) tick.setSelected(!tick.isSelected());
        item.getOnAction().handle(new ActionEvent());
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
