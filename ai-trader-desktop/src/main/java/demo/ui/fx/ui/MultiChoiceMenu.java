package demo.ui.fx.ui;

import javafx.scene.control.CheckBox;
import javafx.scene.control.CustomMenuItem;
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
 * want to see rather than taking away all the rest.
 */
public final class MultiChoiceMenu<T> extends MenuButton {
    private final Map<T, CheckBox> boxes = new LinkedHashMap<>();
    private final String all;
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
    }

    /** Makes it a filter in which nothing ticked means everything; a first entry takes every tick away. Call it before {@link #add}. */
    public MultiChoiceMenu<T> narrowing() {
        narrowing = true;
        MenuItem everything = new MenuItem(all);
        everything.setOnAction(event -> {
            if (chosen().isEmpty()) return;
            setChosen(List.of());
            onChosen.accept(Set.of());
        });
        getItems().addAll(everything, new SeparatorMenuItem());
        refresh();
        return this;
    }

    /** A line between two kinds of entries. */
    public MultiChoiceMenu<T> divide() {
        getItems().add(new SeparatorMenuItem());
        return this;
    }

    public MultiChoiceMenu<T> add(T value, String label) {
        CheckBox box = new CheckBox(label);
        box.setFocusTraversable(false);
        box.setMaxWidth(Double.MAX_VALUE);
        box.selectedProperty().addListener((observable, before, ticked) -> ticked(box, ticked));
        boxes.put(value, box);
        getItems().add(new CustomMenuItem(box, false));
        refresh();
        return this;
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

    /** Shows a choice without telling the listener. */
    public void setChosen(Collection<T> values) {
        setting = true;
        boxes.forEach((value, box) -> box.setSelected(values.contains(value)));
        setting = false;
        refresh();
    }

    private void ticked(CheckBox box, boolean ticked) {
        if (setting) return;
        if (!ticked && !narrowing && chosen().isEmpty()) {
            setting = true;
            box.setSelected(true);
            setting = false;
            return;
        }
        refresh();
        onChosen.accept(chosen());
    }

    private void refresh() {
        List<String> names = new ArrayList<>();
        for (CheckBox box : boxes.values()) if (box.isSelected()) names.add(box.getText());
        if (narrowing) setText(names.isEmpty() ? all : names.size() <= 2 ? String.join(", ", names) : names.getFirst() + " +" + (names.size() - 1));
        else setText(names.size() == boxes.size() ? all : String.join(", ", names));
    }
}
