package demo.ui.fx.ui;

import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Several choices out of a few, as a drop-down that names what is chosen. It stays open while the user ticks,
 * and at least one entry always stays chosen: the last tick cannot be taken away.
 *
 * <p>With {@link #narrowing()} it is a filter instead: nothing ticked means everything, and the user ticks what they
 * want to see rather than taking away all the rest. Entries of another kind, or ones that only turn up later, stand in
 * a submenu of their own ({@link #group}).
 */
public final class MultiChoiceMenu<T> extends MenuButton {
    private final Map<T, CheckBox> boxes = new LinkedHashMap<>();
    private final Map<String, Menu> groups = new LinkedHashMap<>();
    private final Map<String, Map<T, String>> grouped = new LinkedHashMap<>();
    /** Groups told while the list was open; they wait until it is closed. */
    private final Map<String, Map<T, String>> later = new LinkedHashMap<>();
    private final SeparatorMenuItem beforeGroups = new SeparatorMenuItem();
    private final String all;
    /** What was said to be chosen last, also as far as there is no entry for it yet. */
    private Set<T> wished = Set.of();
    /** What is chosen although no entry says so; empty for nothing. */
    private String other = "";
    private Consumer<Set<T>> onChosen = chosen -> { };
    private boolean setting;
    private boolean narrowing;

    /**
     * @param purpose what is chosen here, for the tooltip
     * @param all     the text when everything is chosen, for example "Alle Märkte"
     */
    public MultiChoiceMenu(String purpose, String all) {
        this.all = all;
        getStyleClass().add("choice-menu");
        setFocusTraversable(false);
        setMinHeight(Ui.CONTROL_HEIGHT);
        setPrefHeight(Ui.CONTROL_HEIGHT);
        setMaxHeight(Ui.CONTROL_HEIGHT);
        setMinWidth(Region.USE_PREF_SIZE);
        setTooltip(new Tooltip(purpose));
        showingProperty().addListener((observable, before, showing) -> {
            if (showing) return;
            Map<String, Map<T, String>> waiting = new LinkedHashMap<>(later);
            later.clear();
            waiting.forEach(this::group);
            tick(wished);
        });
    }

    /** Makes it a filter in which nothing ticked means everything; a first entry takes every tick away. Call it before {@link #add}. */
    public MultiChoiceMenu<T> narrowing() {
        narrowing = true;
        MenuItem everything = new MenuItem(all);
        everything.setOnAction(event -> clear());
        getItems().addAll(everything, new SeparatorMenuItem());
        refresh();
        return this;
    }

    private void clear() {
        if (chosen().isEmpty() && other.isEmpty()) return;
        other = "";
        wished = Set.of();
        tick(wished);
        onChosen.accept(Set.of());
    }

    /** A line between two kinds of entries. */
    public MultiChoiceMenu<T> divide() {
        getItems().add(new SeparatorMenuItem());
        return this;
    }

    public MultiChoiceMenu<T> add(T value, String label) {
        getItems().add(entry(value, label));
        refresh();
        return this;
    }

    private MenuItem entry(T value, String label) {
        CheckBox box = new CheckBox(label);
        box.setFocusTraversable(false);
        box.setMaxWidth(Double.MAX_VALUE);
        box.selectedProperty().addListener((observable, before, ticked) -> ticked(box, ticked));
        boxes.put(value, box);
        return new CustomMenuItem(box, false);
    }

    /**
     * The entries of a submenu at the end of the list, by value and label. Said again under the same title, they take the
     * place of the former ones, and what is chosen stays chosen as soon as there is an entry for it. An open list does
     * not change under the mouse; it takes them over when it is closed. Without entries there is no submenu.
     */
    public void group(String title, Map<T, String> entries) {
        if (isShowing()) {
            later.put(title, new LinkedHashMap<>(entries));
            return;
        }
        Map<T, String> before = grouped.getOrDefault(title, Map.of());
        if (new ArrayList<>(before.entrySet()).equals(new ArrayList<>(entries.entrySet()))) return;
        before.keySet().forEach(boxes::remove);
        grouped.put(title, new LinkedHashMap<>(entries));
        Menu menu = groups.computeIfAbsent(title, Menu::new);
        List<MenuItem> items = new ArrayList<>();
        entries.forEach((value, label) -> items.add(entry(value, label)));
        menu.getItems().setAll(items);
        List<MenuItem> submenus = groups.values().stream().filter(group -> !group.getItems().isEmpty()).map(MenuItem.class::cast).toList();
        getItems().removeAll(groups.values());
        getItems().remove(beforeGroups);
        if (!submenus.isEmpty() && !getItems().isEmpty()) getItems().add(beforeGroups);
        getItems().addAll(submenus);
        tick(wished);
    }

    /** Called when the user changes the choice, with everything now chosen, in the order of the list. */
    public void setOnChosen(Consumer<Set<T>> handler) {
        onChosen = handler;
    }

    public Set<T> chosen() {
        Set<T> result = new LinkedHashSet<>();
        boxes.forEach((value, box) -> {
            if (box.isSelected()) result.add(value);
        });
        return result;
    }

    /** Shows a choice without telling the listener. An open list does not change under the mouse; it takes it over when it is closed. */
    public void setChosen(Collection<T> values) {
        setChosen(values, "");
    }

    /**
     * The same where more can be chosen than there are entries, e.g. in another window: with none of them ticked the
     * drop-down is called after what is chosen.
     *
     * @param name what is chosen without an entry of its own; empty for nothing
     */
    public void setChosen(Collection<T> values, String name) {
        wished = new LinkedHashSet<>(values);
        other = name;
        if (!isShowing()) tick(wished);
    }

    private void tick(Set<T> values) {
        setting = true;
        boxes.forEach((value, box) -> box.setSelected(values.contains(value)));
        setting = false;
        refresh();
    }

    /** The same choice as plain menu entries for whoever reads and sets it without a mouse, e.g. an advisor. */
    public List<MenuItem> choices() {
        List<MenuItem> items = new ArrayList<>();
        if (narrowing) {
            CheckMenuItem everything = new CheckMenuItem(all);
            everything.setSelected(chosen().isEmpty() && other.isEmpty());
            everything.setOnAction(event -> clear());
            items.add(everything);
        }
        boxes.forEach((value, box) -> {
            String group = grouped.entrySet().stream().filter(entry -> entry.getValue().containsKey(value)).map(Map.Entry::getKey).findFirst().orElse("");
            CheckMenuItem item = new CheckMenuItem(box.getText() + (group.isEmpty() ? "" : " (" + group + ")"));
            item.setSelected(box.isSelected());
            item.setOnAction(event -> box.setSelected(item.isSelected()));
            items.add(item);
        });
        return items;
    }

    private void ticked(CheckBox box, boolean ticked) {
        if (setting) return;
        if (!ticked && !narrowing && chosen().isEmpty()) {
            setting = true;
            box.setSelected(true);
            setting = false;
            return;
        }
        wished = chosen();
        other = "";
        refresh();
        onChosen.accept(wished);
    }

    private void refresh() {
        List<String> names = new ArrayList<>();
        for (CheckBox box : boxes.values()) if (box.isSelected()) names.add(box.getText());
        if (narrowing) setText(names.isEmpty() ? other.isEmpty() ? all : other : names.size() <= 2 ? String.join(", ", names) : names.getFirst() + " +" + (names.size() - 1));
        else setText(names.size() == boxes.size() ? all : String.join(", ", names));
    }
}
