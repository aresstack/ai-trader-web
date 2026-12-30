package demo.ui.fx.present;

import demo.ui.fx.ui.ValueChip;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;

import java.util.ArrayList;
import java.util.List;

/**
 * A button, a link or a menu of commands: something that does something when pressed. An advisor names it and
 * points at it; it presses only what the window handed over ({@link AdvisorMay}). Lives for one look at the
 * window; on the JavaFX thread.
 */
public final class Press {
    /** So many entries of a menu are named; the rest is counted. */
    private static final int MOST_ENTRIES = 14;
    /** So many of a submenu, which is read in full once it was opened. */
    private static final int MOST_INSIDE = 6;
    /** Behind the name of what cannot be pressed at the moment. */
    static final String GREYED = " (ausgegraut)";

    private final ButtonBase node;
    private final String help;
    private PanelReader.Named name = new PanelReader.Named("", "", "");

    Press(ButtonBase node, String help) {
        this.node = node;
        this.help = help == null ? "" : help;
    }

    void name(PanelReader.Named name) {
        this.name = name;
    }

    void name(String name) {
        this.name = new PanelReader.Named(name, "", name);
    }

    public String name() {
        return name.whole();
    }

    /** The name with what tells it apart from others called the same kept separate. */
    PanelReader.Named named() {
        return name;
    }

    public Node node() {
        return node;
    }

    /** What the program explains about it when the mouse rests on it; empty when it says nothing. */
    public String help() {
        return help;
    }

    /** What it is, in the user's words. */
    public String kind() {
        return opensMenu() ? "Menü" : node instanceof Hyperlink ? "Link" : "Knopf";
    }

    /** Whether pressing it only opens a menu. */
    boolean opensMenu() {
        return node instanceof MenuButton || node instanceof ValueChip || AdvisorMay.opensMenu(node);
    }

    /** The commands behind a menu, as they stand there now. */
    public List<String> entries() {
        return entries(items());
    }

    /** What is in the menu behind it as far as that is known before it opens. */
    List<MenuItem> items() {
        if (node instanceof MenuButton menu) return menu.getItems();
        if (node instanceof ValueChip chip) return chip.items();
        List<MenuItem> behind = AdvisorMay.menu(node);
        return behind == null ? List.of() : behind;
    }

    /** Whether an advisor may press it. */
    public boolean allowed() {
        return AdvisorMay.pressed(node);
    }

    public boolean ready() {
        return !node.isDisabled();
    }

    /**
     * Presses it as the user would.
     *
     * @throws IllegalArgumentException when the window did not hand it over or it is greyed out right now
     */
    public void press() {
        if (!allowed()) throw new IllegalArgumentException("„" + name() + "“ drückt nur der Nutzer selbst. Zeig ihm den Knopf mit view_point.");
        if (!ready()) throw new IllegalArgumentException("„" + name() + "“ ist gerade ausgegraut.");
        node.fire();
    }

    /** The entries of a menu by name, submenus with what is in them. */
    static List<String> entries(List<MenuItem> items) {
        return entries(items, false, MOST_ENTRIES);
    }

    /** The commands of a menu: what is a choice there is read as a setting. */
    static List<String> commands(List<MenuItem> items) {
        return entries(items, true, MOST_ENTRIES);
    }

    private static List<String> entries(List<MenuItem> items, boolean commands, int most) {
        List<String> names = new ArrayList<>();
        int left = 0;
        for (MenuItem item : items) {
            if (item instanceof SeparatorMenuItem || !item.isVisible()) continue;
            if (commands && (item instanceof RadioMenuItem || item instanceof CheckMenuItem)) continue;
            if (commands && item instanceof Menu menu && !new MenuChoice(menu.getItems()).isEmpty()) continue;
            String text = textOf(item);
            // An entry such as "…" stands in for what is only known once the menu opens.
            if (text.codePoints().noneMatch(Character::isLetterOrDigit)) continue;
            if (names.size() >= most) {
                left++;
                continue;
            }
            if (item instanceof Menu menu) {
                List<String> inside = entries(menu.getItems(), commands, MOST_INSIDE);
                names.add(text + (inside.isEmpty() ? " ▸" : " ▸ (" + String.join(", ", inside) + ")"));
            } else names.add(text + (item.isDisable() ? GREYED : ""));
        }
        if (left > 0) names.add("… " + left + " weitere");
        return names;
    }

    static String textOf(MenuItem item) {
        String text = item.getText();
        if ((text == null || text.isBlank()) && item.getGraphic() != null) text = PanelReader.textOf(item.getGraphic());
        // "Letzter  ·  Letzter Kurs": what stands apart behind the name explains it or is its shortcut.
        return text == null ? "" : text.replace('\n', ' ').strip().replaceFirst("\\s{2,}.*$", "");
    }
}
