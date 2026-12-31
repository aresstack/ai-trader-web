package demo.ui.fx.present;

import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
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
 * open it to show an entry. With {@link #choose} the menu holds one choice, which an advisor also reads and sets.
 * With {@link #read} a label that has room for a short form only tells the whole of it, and {@link #name} says what a
 * row of buttons chooses.</p>
 *
 * <p>With {@link #pick} a list says what picking a row does, which takes the user a double click, and with
 * {@link #refuses} a field says why it does not take what was typed.</p>
 */
public final class AdvisorMay {
    private static final String PRESS = "aitrader.advisor.may-press";
    private static final String MENU = "aitrader.advisor.opens-menu";
    private static final String CHOICE = "aitrader.advisor.chooses";
    private static final String PICK = "aitrader.advisor.picks";
    private static final String PICKED = "aitrader.advisor.picked";
    private static final String WORDS = "aitrader.advisor.words";
    private static final String NAME = "aitrader.advisor.name";
    private static final String REFUSAL = "aitrader.advisor.refusal";
    private static final String WHOLE = "aitrader.advisor.whole";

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

    /**
     * The label shows a shortened text, e.g. a name in a narrow list; an advisor reads and finds this one instead. On a
     * button that shows a value it says what the button is for. Null for its own.
     */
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

    /** The whole text of a label, whatever it has room for. */
    public static String words(Labeled label) {
        return label.hasProperties() && label.getProperties().get(WORDS) instanceof String whole ? whole : label.getText();
    }

    /**
     * Says that pressing this button opens a menu in which one entry is chosen, and does nothing else. The button's
     * accessible text names what is chosen there.
     */
    public static <B extends ButtonBase> B choose(B button, Supplier<List<MenuItem>> entries) {
        button.getProperties().put(CHOICE, Boolean.TRUE);
        return open(button, entries);
    }

    /**
     * What picking a row of this list does, for the user a double click or Enter: handing the security to the linked
     * windows. It is done after an advisor or a lesson has selected a row.
     */
    public static void pick(Control list, Runnable does) {
        list.getProperties().put(PICK, does);
        list.getProperties().put(PICKED, 0);
    }

    /** The user has picked a row of this list; a lesson may be waiting for that. */
    public static void picked(Control list) {
        if (picks(list) >= 0) list.getProperties().put(PICKED, picks(list) + 1);
    }

    /**
     * Why a field does not take what stands in it, e.g. "Der Tag muss in der Zukunft liegen."; blank while it does. Without
     * this an advisor only sees that the field is marked as wrong ({@code refused}, {@code invalid} or {@code wrong}, as a
     * style class or pseudo-class).
     */
    public static void refuses(Control field, Supplier<String> reason) {
        field.getProperties().put(REFUSAL, reason);
    }

    /**
     * What a field means together with what stands beside it, e.g. "225 $ (+10 %)" for a field with "225" before a choice
     * between "$" and "%". Without this an advisor and a lesson only read the bare number.
     */
    public static void means(Control field, Supplier<String> whole) {
        field.getProperties().put(WHOLE, whole);
    }

    /** See {@link #means}; null for a field whose text says it all. */
    static String meaning(Node field) {
        return field.hasProperties() && field.getProperties().get(WHOLE) instanceof Supplier<?> whole ? String.valueOf(whole.get()) : null;
    }

    /** What a field says of an entry it does not take, blank while it takes it; null when it tells nothing of that kind. */
    static String refusal(Node field) {
        return field.hasProperties() && field.getProperties().get(REFUSAL) instanceof Supplier<?> reason ? String.valueOf(reason.get()) : null;
    }

    /** A row of this list was selected in the user's place. */
    static void pickSelected(Control list) {
        if (!list.hasProperties() || !(list.getProperties().get(PICK) instanceof Runnable does)) return;
        picked(list);
        does.run();
    }

    /** How often a row of this list was picked; -1 for a list in which selecting a row is all there is to do. */
    static int picks(Control list) {
        return list.hasProperties() && list.getProperties().get(PICKED) instanceof Integer times ? times : -1;
    }

    /** The menu in which something is chosen as it would stand there now, or null for any other control. */
    static List<MenuItem> choice(Node node) {
        return node.hasProperties() && Boolean.TRUE.equals(node.getProperties().get(CHOICE)) ? menu(node) : null;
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
