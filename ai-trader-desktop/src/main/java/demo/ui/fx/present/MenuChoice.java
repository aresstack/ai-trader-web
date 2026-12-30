package demo.ui.fx.present;

import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The entries of a menu that are a choice, as far as they can be chosen right now: one out of several, or any number of
 * them, e.g. the columns of a table. An entry is switched on by its name and off by its name with "aus" behind it, so that
 * nobody who wants to see one more column takes the others away. On the JavaFX thread.
 */
final class MenuChoice {
    /** What is said when nothing is chosen. */
    static final String NOTHING = "nichts";
    private static final String ONLY = "nur ";

    private final List<MenuItem> items;

    MenuChoice(List<MenuItem> entries) {
        items = entries.stream().filter(item -> (item instanceof RadioMenuItem || item instanceof CheckMenuItem) && !item.isDisable()).toList();
    }

    boolean isEmpty() {
        return items.isEmpty();
    }

    /** Whether entries are switched on and off one by one instead of one taking the place of another. */
    boolean several() {
        return items.stream().anyMatch(CheckMenuItem.class::isInstance);
    }

    List<String> options() {
        return items.stream().map(Press::textOf).toList();
    }

    /** What is chosen now, "nichts" when nothing is. */
    String value() {
        List<String> chosen = items.stream().filter(MenuChoice::on).map(Press::textOf).toList();
        return chosen.isEmpty() ? NOTHING : String.join(", ", chosen);
    }

    /**
     * Finds out what to choose and leaves the menu as it is until the answer is run.
     *
     * @param name   what the choice is called, for the message
     * @param wanted one entry; where several can be on, also some of them apart by commas, each with "aus" to take it away,
     *               or "nur …" for these and no others
     * @throws IllegalArgumentException with the entries in its message when there is no such entry
     */
    Runnable ready(String name, String wanted) {
        Map<MenuItem, Boolean> changes = changes(name, wanted);
        return () -> changes.forEach(MenuChoice::turn);
    }

    /** Whether everything is chosen already that {@link #ready} would choose. */
    boolean stands(String name, String wanted) {
        return changes(name, wanted).entrySet().stream().allMatch(change -> on(change.getKey()) == change.getValue());
    }

    private Map<MenuItem, Boolean> changes(String name, String wanted) {
        String text = wanted.strip();
        Map<MenuItem, Boolean> changes = new LinkedHashMap<>();
        if (!several()) {
            int index = Setting.match(options(), text);
            if (index < 0) throw unknown(name, text);
            changes.put(items.get(index), true);
            return changes;
        }
        boolean nothing = text.equalsIgnoreCase(NOTHING) || text.equalsIgnoreCase(Setting.EMPTY);
        boolean only = text.toLowerCase(Locale.ROOT).startsWith(ONLY);
        if (nothing || only) {
            for (MenuItem item : items) if (item instanceof CheckMenuItem) changes.put(item, false);
        }
        if (!nothing) read(name, only ? text.substring(ONLY.length()) : text, changes);
        return changes;
    }

    /** One entry, or several apart by commas; a name may hold a comma itself. */
    private void read(String name, String text, Map<MenuItem, Boolean> changes) {
        if (one(text, changes)) return;
        List<String> parts = new ArrayList<>(List.of(text.split("\\s*[,;]\\s*")));
        parts.removeIf(String::isBlank);
        if (parts.size() < 2) throw unknown(name, text);
        for (String part : parts) if (!one(part, changes)) throw unknown(name, part);
    }

    private boolean one(String text, Map<MenuItem, Boolean> changes) {
        List<String> options = options();
        int index = Setting.exact(options, text);
        String bare = text.strip();
        boolean on = true;
        if (index < 0) {
            String lower = bare.toLowerCase(Locale.ROOT);
            if (lower.startsWith("ohne ")) {
                bare = bare.substring(5);
                on = false;
            } else if (lower.matches(".*[\\s=:](aus|weg|nein)")) {
                bare = bare.replaceFirst("(?i)\\s*[\\s=:]\\s*(aus|weg|nein)$", "");
                on = false;
            } else bare = bare.replaceFirst("(?i)\\s*[\\s=:]\\s*(an|ein|dazu|ja)$", "");
            index = Setting.match(options, bare);
        }
        if (index < 0) return false;
        MenuItem item = items.get(index);
        if (!on && item instanceof RadioMenuItem) throw new IllegalArgumentException("„" + Press.textOf(item) + "“ geht nur aus, indem du etwas anderes wählst.");
        changes.put(item, on);
        return true;
    }

    private IllegalArgumentException unknown(String name, String wanted) {
        return new IllegalArgumentException("„" + name + "“ kennt „" + wanted + "“ nicht. Zur Wahl: " + String.join(", ", options()) + ".");
    }

    private static boolean on(MenuItem item) {
        return item instanceof RadioMenuItem radio ? radio.isSelected() : item instanceof CheckMenuItem check && check.isSelected();
    }

    /** As a click on the entry would; one that stands so already is left alone. */
    private static void turn(MenuItem item, boolean on) {
        if (item instanceof RadioMenuItem radio) radio.setSelected(true);
        else if (item instanceof CheckMenuItem check) {
            if (check.isSelected() == on) return;
            check.setSelected(on);
        }
        item.fire();
    }
}
