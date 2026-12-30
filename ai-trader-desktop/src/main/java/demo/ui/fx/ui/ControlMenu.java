package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Pane;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A control as entries of a menu, for a place that has no room to show it: a button as a command, a switch with
 * its tick, a choice as a submenu of its values. The entries work the control itself, so whatever it does and
 * remembers stays the same. They show its state of now; ask again whenever the menu opens.
 */
public final class ControlMenu {
    private ControlMenu() {
    }

    /** Whether a menu can stand in for the control; for a text or a figure it cannot. */
    public static boolean knows(Node control) {
        return control instanceof ToggleSwitch || control instanceof ComboBox || control instanceof ChoiceBox || control instanceof ValueChip
                || control instanceof ButtonBase && !(control instanceof MenuButton)
                || control instanceof Pane box && box.getChildren().stream().anyMatch(ControlMenu::knows);
    }

    public static List<MenuItem> items(Node control) {
        List<MenuItem> items = new ArrayList<>();
        add(control, items);
        return items;
    }

    private static void add(Node control, List<MenuItem> items) {
        if (!control.isManaged()) return;
        switch (control) {
            case ToggleSwitch toggle -> items.add(tick(toggle.text(), toggle.isSelected(), toggle, () -> toggle.setSelected(!toggle.isSelected())));
            case NotedComboBox<?> choice -> items.add(noted(choice));
            case ComboBox<?> choice -> items.add(choice(choice));
            case ChoiceBox<?> choice -> items.add(choice(choice));
            case ValueChip chip -> {
                Menu menu = new Menu(name(chip) + ": " + chip.getText());
                menu.getItems().setAll(chip.items());
                menu.setDisable(chip.isDisabled());
                items.add(menu);
            }
            case CheckBox box -> items.add(tick(name(box), box.isSelected(), box, box::fire));
            case ToggleButton button -> items.add(tick(name(button), button.isSelected(), button, button::fire));
            case MenuButton ignored -> { }
            case ButtonBase button -> {
                MenuItem item = new MenuItem(name(button));
                if (button instanceof IconButton icon) item.setGraphic(Icons.of(icon.icon(), 14));
                item.setDisable(button.isDisabled());
                item.setOnAction(event -> button.fire());
                items.add(item);
            }
            case Pane box -> box.getChildren().forEach(child -> add(child, items));
            default -> { }
        }
    }

    private static MenuItem tick(String text, boolean on, Node control, Runnable change) {
        CheckMenuItem item = new CheckMenuItem(text);
        item.setSelected(on);
        item.setDisable(control.isDisabled());
        item.setOnAction(event -> change.run());
        return item;
    }

    private static <T> Menu choice(ComboBox<T> choice) {
        return values(name(choice), choice.getItems(), choice.getValue(), choice.getConverter(), choice, choice::setValue);
    }

    /** While the values are on screen each says what the choice knows about it. */
    private static <T> MenuItem noted(NotedComboBox<T> choice) {
        Menu menu = choice((ComboBox<T>) choice);
        List<T> values = List.copyOf(choice.getItems());
        ChangeListener<Object> write = (observable, before, now) -> {
            for (int k = 0; k < values.size(); k++) {
                String words = choice.note(values.get(k)).words();
                // Two spaces end the name, so an advisor finds the entry by its name alone.
                menu.getItems().get(k).setText(words(values.get(k), choice.getConverter()) + (words.isEmpty() ? "" : "  ·  " + words));
            }
        };
        menu.setOnShowing(event -> {
            choice.notesProperty().addListener(write);
            choice.inMenu(true);
            write.changed(null, null, null);
        });
        menu.setOnHidden(event -> {
            choice.notesProperty().removeListener(write);
            choice.inMenu(false);
        });
        return menu;
    }

    private static <T> MenuItem choice(ChoiceBox<T> choice) {
        return values(name(choice), choice.getItems(), choice.getValue(), choice.getConverter(), choice, choice::setValue);
    }

    private static <T> Menu values(String name, List<T> values, T chosen, StringConverter<T> words, Control control, Consumer<T> choose) {
        Menu menu = new Menu(chosen == null ? name : name + ": " + words(chosen, words));
        for (T value : values) {
            RadioMenuItem item = new RadioMenuItem(words(value, words));
            item.setSelected(value.equals(chosen));
            item.setOnAction(event -> choose.accept(value));
            menu.getItems().add(item);
        }
        menu.setDisable(control.isDisabled() || values.isEmpty());
        return menu;
    }

    private static <T> String words(T value, StringConverter<T> words) {
        return words == null ? String.valueOf(value) : words.toString(value);
    }

    /** What the control is called: a choice only shows its value and says in its tooltip what it chooses. */
    private static String name(Control control) {
        String spoken = control.getAccessibleText();
        if (spoken != null && !spoken.isBlank()) return spoken.strip();
        if (control instanceof ButtonBase button && !(control instanceof ValueChip) && button.getText() != null && !button.getText().isBlank()) {
            return button.getText().strip();
        }
        String tip = control.getTooltip() == null ? null : control.getTooltip().getText();
        return tip == null || tip.isBlank() ? "Auswahl" : tip.lines().findFirst().orElse("").strip();
    }
}
