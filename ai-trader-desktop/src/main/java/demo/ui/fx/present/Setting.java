package demo.ui.fx.present;

import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.ui.InstrumentCodeLink;
import demo.ui.fx.ui.ToggleSwitch;
import demo.ui.fx.ui.ValueChip;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.DatePicker;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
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
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A control that chooses what a window shows: a drop-down, a text or date field, a switch, a tab, or a row of buttons of
 * which one is pressed. Reads and sets it as the user would. Lives for one look at the window; on the JavaFX thread.
 */
public final class Setting {
    /** What is said of a control that holds nothing. */
    static final String EMPTY = "leer";
    /** What the security in the title of a window is called, also while the search field stands in its place. */
    public static final String INSTRUMENT = "Wertpapier";
    /** The same in the words of a model or of a lesson from before. */
    private static final String INSTRUMENT_BEFORE = "Instrument";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);
    /** The marks by which the windows show that they do not take what stands in a field: a style class or a pseudo-class. */
    private static final List<String> REFUSED = List.of("refused", "invalid", "wrong");
    /** Something a field shows that is a number, perhaps with its unit. */
    private static final Pattern NUMBER = Pattern.compile("[+-]?[0-9][0-9.,]*\\s?[%€$]?");

    private final Node node;
    private final String help;
    /** Other names it answers to: its tooltip, its prompt, its id. */
    private final List<String> aliases;
    /** The buttons of which one is pressed at a time, each a setting that can also be named by itself; empty for any other control. */
    private final List<Setting> members;
    private String name = "";

    Setting(Node node, String help, List<String> aliases) {
        this.node = node;
        this.help = help == null ? "" : help;
        this.aliases = List.copyOf(aliases);
        this.members = List.of();
    }

    /** Whether this is a name of the security in the title of a window. */
    static boolean instrument(String name) {
        return INSTRUMENT.equalsIgnoreCase(name.strip()) || INSTRUMENT_BEFORE.equalsIgnoreCase(name.strip());
    }

    /** Buttons that belong together: pressing one lets go of the others. */
    Setting(List<Setting> members) {
        this.node = members.get(0).node;
        this.help = "";
        this.aliases = List.of();
        this.members = List.copyOf(members);
    }

    /**
     * A switch, a choice or a number that stands in no window of the desk, e.g. in the settings. Empty for everything else,
     * above all for a field to type into: what the user wrote there is not read.
     */
    public static Optional<Setting> readable(Node control) {
        boolean known = control instanceof CheckBox || control instanceof ToggleButton || control instanceof ToggleSwitch
                || control instanceof ComboBox<?> combo && !combo.isEditable() || control instanceof ChoiceBox || control instanceof Spinner
                || control instanceof Slider || control instanceof MenuButton;
        return known ? Optional.of(new Setting(control, "", List.of())) : Optional.empty();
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

    /** Where it is on screen; buttons that belong together are one area. */
    Presentable.Spot spot() {
        if (members.isEmpty()) return new Presentable.Spot(node, node::getLayoutBounds);
        Node around = node.getParent();
        while (around != null && !holdsAll(around)) around = around.getParent();
        if (around == null) return new Presentable.Spot(node, node::getLayoutBounds);
        Node whole = around;
        return new Presentable.Spot(whole, () -> {
            Bounds area = null;
            for (Setting member : members) {
                Bounds own = whole.sceneToLocal(member.node.localToScene(member.node.getLayoutBounds()));
                if (own == null) continue;
                area = area == null ? own : around(area, own);
            }
            return area;
        });
    }

    private boolean holdsAll(Node candidate) {
        return members.stream().allMatch(member -> {
            for (Node at = member.node; at != null; at = at.getParent()) if (at == candidate) return true;
            return false;
        });
    }

    private static Bounds around(Bounds one, Bounds other) {
        double left = Math.min(one.getMinX(), other.getMinX());
        double top = Math.min(one.getMinY(), other.getMinY());
        return new BoundingBox(left, top, Math.max(one.getMaxX(), other.getMaxX()) - left, Math.max(one.getMaxY(), other.getMaxY()) - top);
    }

    boolean disabled() {
        return members.isEmpty() ? node.isDisabled() : members.stream().allMatch(Setting::disabled);
    }

    /** Whether one types into it, so that it may show something else than what was given: a field, a number, a day. */
    boolean typed() {
        return List.of("text", "number", "date").contains(kind()) || node instanceof ComboBox<?> combo && combo.isEditable();
    }

    /** What it stands on, in words also when it holds nothing. */
    String shown() {
        return value().isBlank() ? EMPTY : value();
    }

    /**
     * Why the window does not take what stands here, in its own words, blank where it only marks the field; empty when
     * there is nothing wrong.
     */
    Optional<String> refusal() {
        String told = AdvisorMay.refusal(node);
        if (told != null) return told.isBlank() ? Optional.empty() : Optional.of(told);
        boolean marked = Stream.concat(node.getStyleClass().stream(), node.getPseudoClassStates().stream().map(PseudoClass::getPseudoClassName)).anyMatch(REFUSED::contains);
        return marked ? Optional.of("") : Optional.empty();
    }

    /** Whether several of the choices can be on at once, e.g. the columns of a table. */
    boolean several() {
        MenuChoice menu = menu();
        return menu != null && menu.several();
    }

    /** The menu the choice is made in, as it stands there now; null for a control without one. */
    private MenuChoice menu() {
        // A drop-down whose entries are not menu entries, e.g. check boxes, tells them itself.
        List<MenuItem> told = AdvisorMay.choice(node);
        List<MenuItem> items = told != null ? told : node instanceof MenuButton button ? button.getItems() : node instanceof ValueChip chip ? chip.items() : null;
        return items == null ? null : new MenuChoice(items);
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
        if (!members.isEmpty()) return "choice";
        if (node instanceof TextInputControl || node instanceof InstrumentCodeLink) return "text";
        if (node instanceof DatePicker) return "date";
        if (node instanceof Slider || node instanceof Spinner) return "number";
        if (node instanceof TabPane) return "tabs";
        if (node instanceof ComboBox || node instanceof ChoiceBox || menu() != null) return "choice";
        return "switch";
    }

    /** The button that opens the menu the choice is made in, to show the way to an entry; empty for a control without one. */
    Optional<Press> opener() {
        if (menu() == null) return Optional.empty();
        Press press = new Press((ButtonBase) node, help);
        press.name(name);
        return Optional.of(press);
    }

    public String value() {
        if (!members.isEmpty()) return members.stream().filter(member -> member.value().equals("an")).map(Setting::name).findFirst().orElse("");
        if (AdvisorMay.meaning(node) != null) return AdvisorMay.meaning(node);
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
        if (menu() != null) return menu().value();
        if (node instanceof TitledPane pane) return pane.isExpanded() ? "an" : "aus";
        if (node instanceof ToggleButton toggle) return toggle.isSelected() ? "an" : "aus";
        if (node instanceof CheckBox check) return check.isSelected() ? "an" : "aus";
        if (node instanceof ToggleSwitch toggle) return toggle.isSelected() ? "an" : "aus";
        return "";
    }

    /** What can be chosen; empty for a field to type into, "an"/"aus" for a switch. */
    public List<String> options() {
        List<String> options = new ArrayList<>();
        if (!members.isEmpty()) members.stream().filter(member -> !member.disabled()).forEach(member -> options.add(member.name()));
        else if (node instanceof ComboBox<?> combo) combo.getItems().forEach(item -> options.add(label(combo, item)));
        else if (node instanceof ChoiceBox<?> choice) choice.getItems().forEach(item -> options.add(label(choice, item)));
        else if (node instanceof TabPane tabs) tabs.getTabs().forEach(tab -> options.add(title(tab)));
        else if (menu() != null) options.addAll(menu().options());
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
        List<String> behind = AdvisorMay.choice(node) == null || several() ? List.of() : options();
        ready(value).run();
        return behind.isEmpty() ? value() : behind.get(match(behind, value.strip()));
    }

    /** As {@link #set} without setting anything: throws when it would. */
    void check(String value) {
        ready(value);
    }

    /** Whether it stands on this value already, read as {@link #set} reads it. */
    boolean stands(String value) {
        String wanted = value == null ? "" : value.strip(), now = value();
        boolean empty = wanted.isEmpty() || wanted.equalsIgnoreCase(EMPTY);
        if (node instanceof InstrumentCodeLink code) return empty ? code.instrument() == null : code.instrument() != null && means(code.instrument(), wanted);
        if (node instanceof DatePicker picker) return Objects.equals(picker.getValue(), empty ? null : day(wanted));
        if (members.isEmpty() && kind().equals("switch")) return now.equals(on(wanted) ? "an" : "aus");
        if (members.isEmpty() && menu() != null) return menu().stands(name, wanted);
        if (empty) return now.isBlank() || node instanceof ComboBox<?> combo && combo.getValue() == null;
        if (same(now, wanted)) return true;
        int index = match(options(), wanted);
        return index >= 0 && options().get(index).equals(now);
    }

    /** Whether two texts say the same, also as numbers: 0,5 and 0,50. */
    static boolean same(String one, String other) {
        String left = one.strip(), right = other.strip();
        if (left.equalsIgnoreCase(right)) return true;
        return NUMBER.matcher(left).matches() && NUMBER.matcher(right).matches() && Math.abs(numberOf(left) - numberOf(right)) < 1e-9;
    }

    private static boolean means(Instrument instrument, String wanted) {
        return instrument.name().toLowerCase(Locale.ROOT).contains(wanted.toLowerCase(Locale.ROOT))
                || Stream.of(instrument.isin(), instrument.wkn()).anyMatch(wanted::equalsIgnoreCase);
    }

    private boolean on(String wanted) {
        return switch (wanted.toLowerCase(Locale.ROOT)) {
            case "an", "ein", "true", "ja", "on", "1", "auf" -> true;
            case "aus", "false", "nein", "off", "0", "zu" -> false;
            default -> throw new IllegalArgumentException("„" + name + "“ kennt nur an und aus.");
        };
    }

    /** Finds out what to do for a value and leaves the control as it is. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Runnable ready(String value) {
        String wanted = value == null ? "" : value.strip();
        boolean empty = wanted.isEmpty() || wanted.equalsIgnoreCase(EMPTY);
        if (disabled()) throw new IllegalArgumentException("„" + name + "“ ist gerade nicht wählbar.");
        if (!members.isEmpty()) return pressed(wanted);
        // Which instrument is meant takes a search, see Stagehand.
        if (node instanceof InstrumentCodeLink) return () -> {
            throw new IllegalStateException("Das Wertpapier eines Fensters wird gesucht, nicht hier gesetzt.");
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
            boolean on = on(wanted);
            if (value().equals(on ? "an" : "aus")) return () -> { };
            if (node instanceof ToggleSwitch toggle) return () -> toggle.setSelected(on);
            if (node instanceof TitledPane pane) return () -> pane.setExpanded(on);
            return ((ButtonBase) node)::fire;
        }
        if (menu() != null) return menu().ready(name, wanted);
        List<String> options = options();
        int nothing = nothing(), index = empty && nothing >= 0 ? nothing : match(options, wanted);
        // What it says while nothing is chosen, though that is no entry of the list.
        if (index < 0 && node instanceof ComboBox<?> combo && !empty && wanted.equalsIgnoreCase(label(combo, null))) return () -> combo.setValue(null);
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
        int chosen = index;
        if (node instanceof ComboBox combo) return () -> combo.getSelectionModel().select(chosen);
        if (node instanceof ChoiceBox choice) return () -> choice.getSelectionModel().select(chosen);
        return () -> ((TabPane) node).getSelectionModel().select(chosen);
    }

    /** The entry of a drop-down that stands for nothing chosen, or -1. */
    private int nothing() {
        List<?> entries = node instanceof ComboBox<?> combo ? combo.getItems() : node instanceof ChoiceBox<?> choice ? choice.getItems() : List.of();
        for (int i = 0; i < entries.size(); i++) if (entries.get(i) == null || label((Control) node, entries.get(i)).isEmpty()) return i;
        return -1;
    }

    /** The one of the buttons that is meant is pressed; "leer" lets go of the one that is, where the window allows it. */
    private Runnable pressed(String wanted) {
        if (wanted.isEmpty() || wanted.equalsIgnoreCase(EMPTY)) {
            return () -> members.stream().filter(member -> member.value().equals("an")).findFirst().ifPresent(member -> ((ButtonBase) member.node).fire());
        }
        List<Setting> open = members.stream().filter(member -> !member.disabled()).toList();
        int index = match(open.stream().map(Setting::name).toList(), wanted);
        if (index < 0) throw new IllegalArgumentException("„" + name + "“ kennt „" + wanted + "“ nicht. Zur Wahl: " + String.join(", ", options()) + ".");
        return open.get(index).ready("an");
    }

    /** The place of exactly this choice, or -1. */
    static int exact(List<String> options, String wanted) {
        for (int i = 0; i < options.size(); i++) if (options.get(i).equalsIgnoreCase(wanted.strip())) return i;
        return -1;
    }

    /** The exact choice first, then the one that begins with the words, then one that contains them. */
    static int match(List<String> options, String wanted) {
        String needle = wanted.toLowerCase(Locale.ROOT);
        int exact = exact(options, wanted);
        if (exact >= 0) return exact;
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
        StringConverter converter = control instanceof ComboBox<?> combo ? combo.getConverter()
                : control instanceof ChoiceBox<?> choice ? choice.getConverter() : null;
        // Nothing chosen may have a name as well, e.g. "Standard des Brokers".
        String plain = value == null ? "" : String.valueOf(value);
        try {
            String text = converter == null ? null : converter.toString(value);
            if (value == null) return text == null ? "" : text;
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
