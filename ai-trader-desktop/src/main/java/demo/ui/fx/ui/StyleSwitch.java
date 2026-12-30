package demo.ui.fx.ui;

import javafx.css.Styleable;

import java.util.ArrayList;
import java.util.List;

/**
 * Style classes that come and go with a value, such as "price-up" and "price-down".
 *
 * <p>Taking a class off and putting it on again looks the same, but JavaFX looks up all rules for the node and everything
 * inside it, twice. A price that keeps rising would pay that with every quote. Here the node is only touched when
 * something really changes, and then once.
 */
public final class StyleSwitch {
    private StyleSwitch() {
    }

    /**
     * The node gets the chosen class and loses the others of the group.
     *
     * @param chosen one of the group; null for none of them
     */
    public static void choose(Styleable node, String chosen, String... group) {
        choose(node, chosen == null ? List.of() : List.of(chosen), group);
    }

    /** The node gets exactly these classes of the group. */
    public static void choose(Styleable node, List<String> chosen, String... group) {
        List<String> next = new ArrayList<>(node.getStyleClass());
        for (String each : group) if (!chosen.contains(each)) next.removeAll(List.of(each));
        for (String each : chosen) if (!next.contains(each)) next.add(each);
        if (!next.equals(node.getStyleClass())) node.getStyleClass().setAll(next);
    }

    /**
     * The colour of a move: "price-up" above zero, "price-down" below, neither at zero.
     *
     * @param move only its sign counts
     */
    public static void move(Styleable node, double move) {
        choose(node, move > 0 ? "price-up" : move < 0 ? "price-down" : null, "price-up", "price-down");
    }

    /** The node has this class, or it has not. */
    public static void set(Styleable node, String name, boolean on) {
        choose(node, on ? name : null, name);
    }
}
