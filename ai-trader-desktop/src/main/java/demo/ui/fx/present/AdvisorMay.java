package demo.ui.fx.present;

import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleGroup;

import java.util.List;
import java.util.function.Supplier;

/**
 * What a window tells about its buttons so that an advisor can work with them.
 *
 * <p>By itself an advisor sees every button, names it and points at it, and the user presses it. A window hands
 * a button over with {@link #press} when pressing it only fetches, computes or turns a page, e.g. "Suchen", so
 * that an advisor can show a search from its criteria to its result. Never hand over a button that sends,
 * changes or cancels an order, deletes something of the user's or changes how the program works. In the order
 * window nothing can be pressed whatever is marked there ({@link Stagehand#operable}).</p>
 *
 * <p>With {@link #open} a window names the menu behind a button, so that an advisor can say what is in it and
 * open it to show an entry. With {@link #read} a label that has room for a short form only tells the whole of it, and
 * {@link #name} says what a row of buttons chooses.</p>
 */
public final class AdvisorMay {
    private static final String PRESS = "aitrader.advisor.may-press";
    private static final String MENU = "aitrader.advisor.opens-menu";
    private static final String WORDS = "aitrader.advisor.words";
    private static final String NAME = "aitrader.advisor.name";

    private AdvisorMay() {
    }

    /** Hands a harmless button over to the advisors; returns it, so it can be marked where it is built. */
    public static <B extends ButtonBase> B press(B button) {
        button.getProperties().put(PRESS, Boolean.TRUE);
        return button;
    }

    /** Says that pressing this button opens this menu and does nothing else. */
    public static <B extends ButtonBase> B open(B button, ContextMenu menu) {
        return open(button, menu::getItems);
    }

    /** As {@link #open(ButtonBase, ContextMenu)} for a menu that is filled when it opens: what it would hold now. */
    public static <B extends ButtonBase> B open(B button, Supplier<List<MenuItem>> entries) {
        button.getProperties().put(MENU, entries);
        return button;
    }

    /** The label shows a shortened text, e.g. a name in a narrow list; an advisor reads and finds this one instead. Null for its own. */
    public static void read(Labeled label, String whole) {
        if (whole != null) label.getProperties().put(WORDS, whole);
        else if (label.hasProperties()) label.getProperties().remove(WORDS);
    }

    /** What the user chooses with a row of buttons of which one is pressed, e.g. "Ansicht", where no label beside them says so. */
    public static ToggleGroup name(ToggleGroup buttons, String name) {
        buttons.getProperties().put(NAME, name);
        return buttons;
    }

    static String name(ToggleGroup buttons) {
        return buttons.getProperties().get(NAME) instanceof String name ? name : null;
    }

    static String words(Labeled label) {
        return label.hasProperties() && label.getProperties().get(WORDS) instanceof String whole ? whole : label.getText();
    }

    static boolean pressed(Node node) {
        return node.hasProperties() && Boolean.TRUE.equals(node.getProperties().get(PRESS));
    }

    /** What is in the menu a button opens as far as its window told, or null. */
    @SuppressWarnings("unchecked")
    static List<MenuItem> menu(Node node) {
        return node.hasProperties() && node.getProperties().get(MENU) instanceof Supplier<?> entries ? ((Supplier<List<MenuItem>>) entries).get() : null;
    }

    static boolean opensMenu(Node node) {
        return node.hasProperties() && node.getProperties().get(MENU) != null;
    }
}
