package demo.ui.fx.present;

import demo.ui.fx.ui.InstrumentCodeLink;
import demo.ui.fx.ui.ToggleSwitch;
import demo.ui.fx.ui.ValueChip;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.DatePicker;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.util.StringConverter;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * A control that chooses what a window shows: a drop-down, a text or date field, a switch, a tab. Reads and sets
 * it as the user would. Lives for one look at the window; on the JavaFX thread.
 */
public final class Setting {
    /** What is said of a control that holds nothing. */
    static final String EMPTY = "leer";
    /** What the instrument in the title of a window is called, also while the search field stands in its place. */
    public static final String INSTRUMENT = "Instrument";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);

    private final Node node;
    private final String help;
    /** Other names it answers to: its tooltip, its prompt, its id. */
    private final List<String> aliases;
    private String name = "";

    Setting(Node node, String help, List<String> aliases) {
        this.node = node;
        this.help = help == null ? "" : help;
        this.aliases = List.copyOf(aliases);
    }

    void name(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    public Node node() {
        return node;
    }

    /** What the program explains about it when the mouse rests on it; empty when it says nothing. */
    public String help() {
        return help;
    }

    List<String> aliases() {
        return aliases;
    }

    /** What kind of control it is, in a word a model understands. */
    public String kind() {
        if (node instanceof TextInputControl || node instanceof InstrumentCodeLink) return "text";
        if (node instanceof DatePicker) return "date";
        if (node instanceof Slider || node instanceof Spinner) return "number";
        if (node instanceof TabPane) return "tabs";
        if (node instanceof ComboBox || node instanceof ChoiceBox || menu() != null) return "choice";
        return "switch";
    }

    /** The menu the choice is made in, as it stands there now; null for a control without one. */
    private List<MenuItem> menu() {
        List<MenuItem> told = AdvisorMay.choice(node);
        if (told != null) return told;
        if (node instanceof MenuButton button) return button.getItems();
        return node instanceof ValueChip chip ? chip.items() : null;
    }

    /** The button that opens the menu the choice is made in, to show the way to an entry; empty for a control without one. */
    Optional<Press> opener() {
        if (menu() == null) return Optional.empty();
        Press press = new Press((ButtonBase) node, help);
        press.name(name);
        return Optional.of(press);
    }

    public String value() {
        if (node instanceof TextInputControl field) return field.getText() == null ? "" : field.getText();
        if (node instanceof DatePicker picker) return picker.getValue() == null ? "" : DAY.format(picker.getValue());
        if (node instanceof ComboBox<?> combo) return label(combo, combo.getValue());
        if (node instanceof ChoiceBox<?> choice) return label(choice, choice.getValue());
        if (node instanceof Slider slider) return number(slider.getValue());
        if (node instanceof Spinner<?> spinner) return spinner.getEditor() != null && spinner.getEditor().getText() != null
                && !spinner.getEditor().getText().isBlank() ? spinner.getEditor().getText() : String.valueOf(spinner.getValue());
        if (node instanceof ValueChip chip) return chip.getText() == null ? "" : chip.getText();
        if (node instanceof TabPane tabs) {
            Tab tab = tabs.getSelectionModel().getSelectedItem();
            return tab == null ? "" : title(tab);
        }
        if (node instanceof InstrumentCodeLink code) return code.instrument() == null ? "" : code.instrument().name();
        if (menu() != null) {
            List<String> chosen = new ArrayList<>();
            for (MenuItem item : menu()) {
                if (item instanceof RadioMenuItem radio && radio.isSelected()) chosen.add(Press.textOf(radio));
                if (item instanceof CheckMenuItem check && check.isSelected()) chosen.add(Press.textOf(check));
            }
            return String.join(", ", chosen);
        }
        if (node instanceof TitledPane pane) return pane.isExpanded() ? "an" : "aus";
        if (node instanceof ToggleButton toggle) return toggle.isSelected() ? "an" : "aus";
        if (node instanceof CheckBox check) return check.isSelected() ? "an" : "aus";
        if (node instanceof ToggleSwitch toggle) return toggle.isSelected() ? "an" : "aus";
        return "";
    }

    /** What can be chosen; empty for a field to type into, "an"/"aus" for a switch. */
    public List<String> options() {
        List<String> options = new ArrayList<>();
        if (node instanceof ComboBox<?> combo) combo.getItems().forEach(item -> options.add(label(combo, item)));
        else if (node instanceof ChoiceBox<?> choice) choice.getItems().forEach(item -> options.add(label(choice, item)));
        else if (node instanceof TabPane tabs) tabs.getTabs().forEach(tab -> options.add(title(tab)));
        else if (menu() != null) options.addAll(choices(menu()));
        else if (kind().equals("switch")) options.addAll(List.of("an", "aus"));
        return options;
    }

    /** What may be typed in, for a number with its limits; empty when the kind of control says it all. */
    public String limits() {
        if (node instanceof Slider slider) return "Zahl von " + number(slider.getMin()) + " bis " + number(slider.getMax());
        if (node instanceof Spinner) return "Zahl";
        if (node instanceof DatePicker) return "Datum, z. B. 31.12.2026";
        if (node instanceof ComboBox<?> combo && combo.isEditable()) return "auch frei einzugeben";
        return "";
    }

    /**
     * Sets the control as the user would.
     *
     * @return what it stands on from now on
     * @throws IllegalArgumentException with the choices in its message when the value is none of them
     */
    public String set(String value) {
        // What is chosen behind a button takes effect a moment later; until then it still says what was before.
        List<String> behind = AdvisorMay.choice(node) == null ? List.of() : options();
        ready(value).run();
        return behind.isEmpty() ? value() : behind.get(match(behind, value.strip()));
    }

    /** As {@link #set} without setting anything: throws when it would. */
    void check(String value) {
        ready(value);
    }

    /** Finds out what to do for a value and leaves the control as it is. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Runnable ready(String value) {
        String wanted = value == null ? "" : value.strip();
        boolean empty = wanted.isEmpty() || wanted.equalsIgnoreCase(EMPTY);
        if (node.isDisabled()) throw new IllegalArgumentException("„" + name + "“ ist gerade nicht wählbar.");
        // Which instrument is meant takes a search, see Stagehand.
        if (node instanceof InstrumentCodeLink) return () -> {
            throw new IllegalStateException("Das Instrument eines Fensters wird gesucht, nicht hier gesetzt.");
        };
        if (node instanceof TextInputControl field) {
            return () -> {
                // An empty field is read as "leer", so the same word empties it.
                field.setText(empty ? "" : wanted);
                // As Enter would: a field that searches on Enter searches.
                field.fireEvent(new ActionEvent());
            };
        }
        if (node instanceof DatePicker picker) {
            LocalDate day = empty ? null : day(wanted);
            return () -> picker.setValue(day);
        }
        if (node instanceof Slider slider) {
            double number = numberOf(wanted);
            if (number < slider.getMin() || number > slider.getMax()) throw new IllegalArgumentException("„" + name + "“ geht von "
                    + number(slider.getMin()) + " bis " + number(slider.getMax()) + ".");
            return () -> slider.setValue(number);
        }
        if (node instanceof Spinner spinner) {
            try {
                Object number = spinner.getValueFactory().getConverter().fromString(wanted);
                return () -> spinner.getValueFactory().setValue(number);
            } catch (RuntimeException unreadable) {
                throw new IllegalArgumentException("„" + name + "“ nimmt „" + wanted + "“ nicht an.");
            }
        }
        if (kind().equals("switch")) {
            boolean on = switch (wanted.toLowerCase(Locale.ROOT)) {
                case "an", "ein", "true", "ja", "on", "1", "auf" -> true;
                case "aus", "false", "nein", "off", "0", "zu" -> false;
                default -> throw new IllegalArgumentException("„" + name + "“ kennt nur an und aus.");
            };
            if (value().equals(on ? "an" : "aus")) return () -> { };
            if (node instanceof ToggleSwitch toggle) return () -> toggle.setSelected(on);
            if (node instanceof TitledPane pane) return () -> pane.setExpanded(on);
            return ((ButtonBase) node)::fire;
        }
        List<String> options = options();
        int index = wanted.equalsIgnoreCase(EMPTY) && options.contains("") ? options.indexOf("") : match(options, wanted);
        if (index < 0 && node instanceof ComboBox combo && combo.isEditable()) {
            return () -> {
                combo.getEditor().setText(wanted);
                combo.setValue(combo.getConverter() == null ? wanted : combo.getConverter().fromString(wanted));
            };
        }
        if (index < 0) {
            throw new IllegalArgumentException("„" + name + "“ kennt „" + wanted + "“ nicht. Zur Wahl: "
                    + String.join(", ", options.stream().map(option -> option.isBlank() ? EMPTY : option).toList()) + ".");
        }
        if (node instanceof ComboBox combo) return () -> combo.getSelectionModel().select(index);
        if (node instanceof ChoiceBox choice) return () -> choice.getSelectionModel().select(index);
        if (node instanceof TabPane tabs) return () -> tabs.getSelectionModel().select(index);
        List<MenuItem> items = menu();
        return () -> choose(items, options.get(index));
    }

    /** The entries of a menu that are a choice, as far as they can be chosen right now. */
    static List<String> choices(List<MenuItem> items) {
        List<String> names = new ArrayList<>();
        for (MenuItem item : items) {
            if ((item instanceof RadioMenuItem || item instanceof CheckMenuItem) && !item.isDisable()) names.add(Press.textOf(item));
        }
        return names;
    }

    static void choose(List<MenuItem> items, String name) {
        for (MenuItem item : items) {
            if (!name.equals(Press.textOf(item)) || item.isDisable()) continue;
            if (item instanceof RadioMenuItem radio) radio.setSelected(true);
            else if (item instanceof CheckMenuItem check) check.setSelected(!check.isSelected());
            else continue;
            item.fire();
            return;
        }
    }

    /** The exact choice first, then the one that begins with the words, then one that contains them. */
    static int match(List<String> options, String wanted) {
        String needle = wanted.toLowerCase(Locale.ROOT);
        for (int i = 0; i < options.size(); i++) if (options.get(i).equalsIgnoreCase(wanted)) return i;
        if (needle.isEmpty()) return -1;
        for (int i = 0; i < options.size(); i++) if (options.get(i).toLowerCase(Locale.ROOT).startsWith(needle)) return i;
        if (needle.length() < 2) return -1;
        for (int i = 0; i < options.size(); i++) if (options.get(i).toLowerCase(Locale.ROOT).contains(needle)) return i;
        return -1;
    }

    private static LocalDate day(String text) {
        for (DateTimeFormatter format : Stream.of("d.M.yyyy", "yyyy-M-d", "d.M.yy", "d/M/yyyy").map(DateTimeFormatter::ofPattern).toList()) {
            try {
                return LocalDate.parse(text, format);
            } catch (DateTimeParseException other) {
                // The next way to write a day.
            }
        }
        throw new IllegalArgumentException("„" + text + "“ ist kein Datum. Schreib es wie 31.12.2026.");
    }

    private static double numberOf(String text) {
        String plain = text.contains(",") ? text.replace(".", "").replace(',', '.') : text;
        try {
            return Double.parseDouble(plain.replaceAll("[^0-9.+-]", ""));
        } catch (NumberFormatException none) {
            throw new IllegalArgumentException("„" + text + "“ ist keine Zahl.");
        }
    }

    private static String number(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value)
                : String.format(Locale.GERMANY, "%.2f", value).replaceFirst("0+$", "");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String label(Control control, Object value) {
        if (value == null) return "";
        StringConverter converter = control instanceof ComboBox<?> combo ? combo.getConverter()
                : control instanceof ChoiceBox<?> choice ? choice.getConverter() : null;
        String plain = String.valueOf(value);
        try {
            String text = converter == null ? null : converter.toString(value);
            if (text != null && !text.isBlank() && !text.equals(plain)) return text;
            // Entries drawn by cells of their own read differently from the value, e.g. "Teilgewinn" for PARTIAL_PROFIT.
            String drawn = control instanceof ComboBox<?> combo && combo.getCellFactory() != null ? drawn((ComboBox) combo, value) : "";
            if (!drawn.isBlank()) return drawn;
        } catch (RuntimeException unreadable) {
            // A converter or cell written for something else: the value's own words do.
        }
        return plain;
    }

    /** What an entry of a drop-down looks like in its list. */
    private static <T> String drawn(ComboBox<T> combo, T value) {
        ListView<T> list = new ListView<>(FXCollections.observableArrayList(value));
        ListCell<T> cell = combo.getCellFactory().call(list);
        cell.updateListView(list);
        cell.updateIndex(0);
        return PanelReader.textOf(cell);
    }

    static String title(Tab tab) {
        if (tab.getText() != null && !tab.getText().isBlank()) return tab.getText();
        String shown = tab.getGraphic() == null ? "" : PanelReader.textOf(tab.getGraphic());
        if (!shown.isBlank()) return shown;
        String tip = tab.getTooltip() == null ? "" : tab.getTooltip().getText();
        return tip == null || tip.isBlank() ? "Reiter ohne Namen" : tip.strip().split("\n", 2)[0];
    }
}
