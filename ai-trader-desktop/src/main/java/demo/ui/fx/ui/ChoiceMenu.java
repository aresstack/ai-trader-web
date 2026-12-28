package demo.ui.fx.ui;

import javafx.scene.control.MenuButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One choice out of a few, as a drop-down that shows the current one. An entry whose data is
 * missing is greyed out and cannot be chosen. The user's wish is kept: while it is unavailable
 * the first available entry is in effect and shown, and the wish comes back by itself once its
 * data is there.
 */
public final class ChoiceMenu<T> extends MenuButton {
    private final Map<T, RadioMenuItem> items = new LinkedHashMap<>();
    private final ToggleGroup group = new ToggleGroup();
    private final String purpose;
    private T wanted;
    private Consumer<T> onChosen = value -> { };

    /** @param purpose what is chosen here, for the tooltip */
    public ChoiceMenu(String purpose) {
        this.purpose = purpose;
        getStyleClass().add("choice-menu");
        setFocusTraversable(false);
        setMinHeight(Ui.CONTROL_HEIGHT);
        setPrefHeight(Ui.CONTROL_HEIGHT);
        setMaxHeight(Ui.CONTROL_HEIGHT);
        setMinWidth(Region.USE_PREF_SIZE);
        setTooltip(new Tooltip(purpose));
    }

    public ChoiceMenu<T> add(T value, String label) {
        RadioMenuItem item = new RadioMenuItem(label);
        item.setToggleGroup(group);
        item.setOnAction(event -> {
            wanted = value;
            refresh();
            onChosen.accept(value());
        });
        items.put(value, item);
        getItems().add(item);
        if (wanted == null) wanted = value;
        refresh();
        return this;
    }

    /** Called when the user chooses an entry, with the value then in effect. */
    public void setOnChosen(Consumer<T> handler) {
        onChosen = handler;
    }

    /** Grey an entry out, with the reason in plain words behind its name, or make it available again. */
    public void setAvailable(T value, boolean available, String label, String reason) {
        RadioMenuItem item = items.get(value);
        if (item == null) return;
        item.setDisable(!available);
        item.setText(available || reason == null || reason.isBlank() ? label : label + " (" + reason + ")");
        refresh();
    }

    public boolean available(T value) {
        RadioMenuItem item = items.get(value);
        return item != null && !item.isDisable();
    }

    /** The user's wish, also while it is not available. */
    public T wanted() {
        return wanted;
    }

    /** Set the wish without telling the listener. */
    public void setWanted(T value) {
        if (!items.containsKey(value)) return;
        wanted = value;
        refresh();
    }

    /** The entry in effect: the wish when available, else the first available one. */
    public T value() {
        if (available(wanted)) return wanted;
        for (Map.Entry<T, RadioMenuItem> entry : items.entrySet()) if (!entry.getValue().isDisable()) return entry.getKey();
        return wanted;
    }

    private void refresh() {
        T value = value();
        RadioMenuItem item = items.get(value);
        if (item == null) return;
        item.setSelected(true);
        setText(item.getText());
        setTooltip(new Tooltip(value.equals(wanted) ? purpose
                : purpose + "\n„" + plain(items.get(wanted).getText()) + "“ ist gerade nicht verfügbar."));
    }

    private static String plain(String label) {
        int reason = label.indexOf(" (");
        return reason < 0 ? label : label.substring(0, reason);
    }
}
