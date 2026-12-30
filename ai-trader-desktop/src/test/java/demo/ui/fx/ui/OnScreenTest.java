package demo.ui.fx.ui;

import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whether anybody can see a node depends on everything around it, wherever it is moved. */
class OnScreenTest {
    private final Pane node = new Pane();
    private final StackPane window = new StackPane(node);
    private final StackPane front = new StackPane(window);
    private final StackPane back = new StackPane();
    private final StackPane root = new StackPane(back, front);
    private final List<Boolean> told = new ArrayList<>();

    @Test void whatIsAroundItCanHideIt() {
        assertFalse(OnScreen.seen(node), "without a window nobody sees it");
        assertFalse(OnScreen.hidden(node), "but nothing hides it either");
        new Scene(root);
        assertTrue(OnScreen.seen(node));
        front.setVisible(false);
        assertTrue(OnScreen.hidden(node));
        assertFalse(OnScreen.seen(node));
    }

    @Test void tellsEveryTimeItComesAndGoes() {
        new Scene(root);
        OnScreen watched = OnScreen.follow(node, told::add);
        front.setVisible(false);
        window.setVisible(false);
        assertEquals(List.of(false), told, "hidden twice is hidden once");
        front.setVisible(true);
        assertEquals(List.of(false), told, "its own window is still folded");
        window.setVisible(true);
        assertEquals(List.of(false, true), told);
        watched.close();
        front.setVisible(false);
        assertEquals(List.of(false, true), told, "nothing more after the end");
    }

    @Test void followsItToAnotherPlace() {
        new Scene(root);
        back.setVisible(false);
        OnScreen.follow(node, told::add);
        front.getChildren().remove(window);
        assertEquals(List.of(false), told, "taken out of the window");
        back.getChildren().add(window);
        assertEquals(List.of(false), told, "its new place is in the background");
        front.setVisible(false);
        front.setVisible(true);
        assertEquals(List.of(false), told, "the old place has nothing to do with it any more");
        back.setVisible(true);
        assertEquals(List.of(false, true), told);
    }
}
