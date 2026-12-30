package demo.ui.fx.ui;

import javafx.collections.ListChangeListener;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A price that keeps rising stays green without the node being touched; every touch makes JavaFX look up all style rules again. */
class StyleSwitchTest {
    private final Region node = new Region();
    private int changes;

    StyleSwitchTest() {
        node.getStyleClass().addAll("figure", "strong");
        node.getStyleClass().addListener((ListChangeListener<String>) change -> changes++);
    }

    @Test void theSameChoiceAgainTouchesNothing() {
        StyleSwitch.choose(node, "price-up", "price-up", "price-down");
        assertEquals(List.of("figure", "strong", "price-up"), node.getStyleClass());
        assertEquals(1, changes);
        StyleSwitch.choose(node, "price-up", "price-up", "price-down");
        assertEquals(1, changes);
    }

    @Test void anotherChoiceIsOneChange() {
        StyleSwitch.choose(node, "price-up", "price-up", "price-down");
        StyleSwitch.choose(node, "price-down", "price-up", "price-down");
        assertEquals(List.of("figure", "strong", "price-down"), node.getStyleClass());
        assertEquals(2, changes);
        StyleSwitch.choose(node, (String) null, "price-up", "price-down");
        assertEquals(List.of("figure", "strong"), node.getStyleClass());
        assertEquals(3, changes);
        StyleSwitch.choose(node, (String) null, "price-up", "price-down");
        assertEquals(3, changes);
    }

    @Test void severalOfAGroupAndOneThatIsOnOrOff() {
        StyleSwitch.choose(node, List.of("price-up", "tick-up"), "price-up", "price-down", "tick-up", "tick-down");
        assertEquals(List.of("figure", "strong", "price-up", "tick-up"), node.getStyleClass());
        assertEquals(1, changes);
        StyleSwitch.choose(node, List.of("price-up"), "price-up", "price-down", "tick-up", "tick-down");
        assertEquals(List.of("figure", "strong", "price-up"), node.getStyleClass());
        StyleSwitch.set(node, "muted", true);
        StyleSwitch.set(node, "muted", true);
        assertEquals(List.of("figure", "strong", "price-up", "muted"), node.getStyleClass());
        assertEquals(3, changes);
        StyleSwitch.set(node, "muted", false);
        assertEquals(List.of("figure", "strong", "price-up"), node.getStyleClass());
    }
}
