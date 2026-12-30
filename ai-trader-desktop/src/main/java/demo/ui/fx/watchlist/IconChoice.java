package demo.ui.fx.watchlist;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.Ui;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.MenuButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * One choice out of a few behind a picture: in a narrow window only the picture stands in the toolbar, in a wide one the
 * chosen entry beside it. Its menu may hold a second choice below a line, see {@link #and}.
 */
final class IconChoice<T> extends MenuButton {
    private final Map<T, RadioMenuItem> items = new LinkedHashMap<>();
    private final ToggleGroup group = new ToggleGroup();
    private final String purpose;
    private Consumer<T> onChosen = value -> { };
    private boolean worded;

    /** @param purpose what is chosen here, for the tooltip */
    IconChoice(String purpose, String icon) {
        this.purpose = purpose;
        getStyleClass().add("icon-choice");
        setFocusTraversable(false);
        setMinHeight(Ui.CONTROL_HEIGHT);
        setPrefHeight(Ui.CONTROL_HEIGHT);
        setMaxHeight(Ui.CONTROL_HEIGHT);
        setMinWidth(Region.USE_PREF_SIZE);
        setTooltip(new Tooltip(purpose));
        // The tooltip also says what is chosen; the name by which a lesson or an advisor finds the choice stays the same.
        setAccessibleText(purpose);
        icon(icon);
        worded(false);
    }

    void icon(String path) {
        setGraphic(Icons.of(path, Ui.ICON_SIZE));
    }

    IconChoice<T> add(T value, String label) {
        RadioMenuItem item = new RadioMenuItem(label);
        item.setToggleGroup(group);
        item.setOnAction(event -> {
            show(value);
            onChosen.accept(value);
        });
        items.put(value, item);
        getItems().add(item);
        return this;
    }

    /**
     * Tooltips for the entries, looked up whenever the menu opens.
     *
     * @param not why an entry cannot be chosen right now; null for one that can
     */
    void explain(Function<T, String> about, Function<T, String> not) {
        setOnShowing(event -> items.forEach((value, item) -> {
            String why = item.isSelected() ? null : not.apply(value);
            item.setDisable(why != null);
            MenuTips.tip(item, why == null ? about.apply(value) : why);
        }));
    }

    /** A second question in the same menu, e.g. what the small lines show below how the rows are laid out. */
    <S> Map<S, RadioMenuItem> and(Map<S, String> labels, Consumer<S> chosen) {
        getItems().add(new SeparatorMenuItem());
        ToggleGroup second = new ToggleGroup();
        Map<S, RadioMenuItem> more = new LinkedHashMap<>();
        labels.forEach((value, label) -> {
            RadioMenuItem item = new RadioMenuItem(label);
            item.setToggleGroup(second);
            item.setOnAction(event -> chosen.accept(value));
            more.put(value, item);
            getItems().add(item);
        });
        return more;
    }

    /** Called when the user chooses an entry. */
    void setOnChosen(Consumer<T> handler) {
        onChosen = handler;
    }

    /** Show a choice without telling anybody. */
    void show(T value) {
        RadioMenuItem item = items.get(value);
        if (item != null) {
            item.setSelected(true);
            say(item.getText());
        }
    }

    /** What is in effect is none of the entries, e.g. the order of a column. */
    void showOther(String label) {
        group.selectToggle(null);
        say(label);
    }

    private void say(String label) {
        setText(label);
        getTooltip().setText(purpose + ": " + label);
    }

    /** Whether there is room for the chosen entry beside the picture. */
    void worded(boolean words) {
        worded = words;
        setContentDisplay(words ? ContentDisplay.LEFT : ContentDisplay.GRAPHIC_ONLY);
        getStyleClass().remove("picture-only");
        if (!words) getStyleClass().add("picture-only");
    }

    boolean worded() {
        return worded;
    }
}
