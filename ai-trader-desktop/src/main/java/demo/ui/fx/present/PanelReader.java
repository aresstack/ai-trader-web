package demo.ui.fx.present;

import javafx.event.ActionEvent;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.scene.text.Text;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Reads and operates any window through what it is built of, so a window needs no code of its own for an
 * advisor to work with it: its tables and lists become rows of text, and the controls that choose what they
 * show (drop-downs, text fields, switches, tabs) can be set by their name. Plain buttons are deliberately not
 * among them: a button does something, and nothing here presses one.
 *
 * <p>The texts are the ones on screen where a row is on screen, so an advisor talks about what the user sees.
 * All methods are called on the JavaFX thread.</p>
 */
public final class PanelReader {
    /** A table, list or tree of the window. */
    public static final class Grid {
        private final String name;
        private final Control control;

        private Grid(String name, Control control) {
            this.name = name;
            this.control = control;
        }

        public String name() {
            return name;
        }

        public Control control() {
            return control;
        }

        public List<String> columns() {
            List<String> names = new ArrayList<>();
            for (TableColumnBase<?, ?> column : leaves()) names.add(header(column));
            return names;
        }

        public int rows() {
            if (control instanceof TableView<?> table) return table.getItems().size();
            if (control instanceof ListView<?> list) return list.getItems().size();
            if (control instanceof TreeTableView<?> tree) return tree.getExpandedItemCount();
            if (control instanceof TreeView<?> tree) return tree.getExpandedItemCount();
            return 0;
        }

        /** The texts of one row, one per column; a list or tree has one column. */
        public List<String> row(int index) {
            IndexedCell<?> shown = rendered(index);
            List<String> texts = new ArrayList<>();
            if (control instanceof TableView<?> table) {
                for (TableColumnBase<?, ?> column : leaves()) {
                    String text = shown == null ? null : cellText(shown, column);
                    if (text == null) text = plain(((TableColumn<?, ?>) column).getCellData(index));
                    texts.add(text);
                }
            } else if (control instanceof TreeTableView<?> tree) {
                for (TableColumnBase<?, ?> column : leaves()) {
                    String text = shown == null ? null : cellText(shown, column);
                    if (text == null) text = plain(((TreeTableColumn<?, ?>) column).getCellData(index));
                    texts.add(text);
                }
            } else if (control instanceof ListView<?> list) {
                String text = shown == null ? "" : textOf(shown);
                texts.add(text.isEmpty() ? plain(list.getItems().get(index)) : text);
            } else if (control instanceof TreeView<?> tree) {
                String text = shown == null ? "" : textOf(shown);
                TreeItem<?> item = tree.getTreeItem(index);
                texts.add(text.isEmpty() ? plain(item == null ? null : item.getValue()) : text);
            }
            return texts;
        }

        /** The first row from {@code from} on whose texts contain the words, case ignored; -1 when none does. */
        public int find(String words, int from) {
            String needle = words.toLowerCase(Locale.ROOT).strip();
            for (int i = Math.max(0, from); i < rows(); i++) {
                if (String.join(" ", row(i)).toLowerCase(Locale.ROOT).contains(needle)) return i;
            }
            return -1;
        }

        /** Scrolls a row into view when it is not, and says where it is from then on. */
        public Presentable.Spot spot(int index) {
            if (rendered(index) == null) {
                if (control instanceof TableView<?> table) table.scrollTo(index);
                else if (control instanceof ListView<?> list) list.scrollTo(index);
                else if (control instanceof TreeTableView<?> tree) tree.scrollTo(index);
                else if (control instanceof TreeView<?> tree) tree.scrollTo(index);
            }
            Supplier<Bounds> area = () -> {
                IndexedCell<?> cell = rendered(index);
                if (cell == null || cell.getScene() == null) return null;
                Bounds row = control.sceneToLocal(cell.localToScene(cell.getBoundsInLocal()));
                Bounds whole = control.getLayoutBounds();
                // A row half scrolled out is framed only as far as the table reaches.
                double top = Math.max(row.getMinY(), whole.getMinY());
                double bottom = Math.min(row.getMaxY(), whole.getMaxY());
                if (bottom - top < 4) return null;
                return new javafx.geometry.BoundingBox(whole.getMinX() + 1, top, whole.getWidth() - 2, bottom - top);
            };
            return new Presentable.Spot(control, area);
        }

        /** Selects a row as one click on it would. */
        public void select(int index) {
            if (control instanceof TableView<?> table) table.getSelectionModel().clearAndSelect(index);
            else if (control instanceof ListView<?> list) list.getSelectionModel().clearAndSelect(index);
            else if (control instanceof TreeTableView<?> tree) tree.getSelectionModel().clearAndSelect(index);
            else if (control instanceof TreeView<?> tree) tree.getSelectionModel().clearAndSelect(index);
        }

        private List<TableColumnBase<?, ?>> leaves() {
            List<TableColumnBase<?, ?>> leaves = new ArrayList<>();
            if (control instanceof TableView<?> table) table.getVisibleLeafColumns().forEach(leaves::add);
            else if (control instanceof TreeTableView<?> tree) tree.getVisibleLeafColumns().forEach(leaves::add);
            return leaves;
        }

        /** The row as it is on screen, or null when it is scrolled out or the window is not shown. */
        private IndexedCell<?> rendered(int index) {
            String selector = control instanceof TableView ? ".table-row-cell" : control instanceof TreeTableView
                    ? ".tree-table-row-cell" : control instanceof ListView ? ".list-cell" : ".tree-cell";
            for (Node node : control.lookupAll(selector)) {
                if (node instanceof IndexedCell<?> cell && cell.getIndex() == index && !cell.isEmpty() && cell.isVisible()
                        && closest(cell) == control) {
                    return cell;
                }
            }
            return null;
        }

        /** The table a row belongs to: a list inside a table cell is not a row of the table. */
        private static Node closest(Node cell) {
            for (Node at = cell.getParent(); at != null; at = at.getParent()) {
                if (at instanceof TableView || at instanceof TreeTableView || at instanceof ListView || at instanceof TreeView) return at;
            }
            return null;
        }

        private static String cellText(IndexedCell<?> row, TableColumnBase<?, ?> column) {
            for (Node child : row.getChildrenUnmodifiable()) {
                if (child instanceof TableCell<?, ?> cell && cell.getTableColumn() == column) return textOf(cell);
                if (child instanceof TreeTableCell<?, ?> cell && cell.getTableColumn() == column) return textOf(cell);
            }
            return null;
        }
    }

    /** A control that chooses what the window shows. */
    public static final class Setting {
        private final String name;
        private final Node node;

        private Setting(String name, Node node) {
            this.name = name;
            this.node = node;
        }

        public String name() {
            return name;
        }

        public Node node() {
            return node;
        }

        /** What kind of control it is, in a word a model understands. */
        public String kind() {
            if (node instanceof TextField) return "text";
            if (node instanceof TabPane) return "tabs";
            if (node instanceof ComboBox || node instanceof ChoiceBox || node instanceof MenuButton) return "choice";
            return "switch";
        }

        public String value() {
            if (node instanceof TextField field) return field.getText() == null ? "" : field.getText();
            if (node instanceof ComboBox<?> combo) return label(combo, combo.getValue());
            if (node instanceof ChoiceBox<?> choice) return label(choice, choice.getValue());
            if (node instanceof TabPane tabs) {
                Tab tab = tabs.getSelectionModel().getSelectedItem();
                return tab == null ? "" : title(tab);
            }
            if (node instanceof MenuButton menu) {
                List<String> chosen = new ArrayList<>();
                for (MenuItem item : menu.getItems()) {
                    if (item instanceof RadioMenuItem radio && radio.isSelected()) chosen.add(radio.getText());
                    if (item instanceof CheckMenuItem check && check.isSelected()) chosen.add(check.getText());
                }
                return String.join(", ", chosen);
            }
            if (node instanceof ToggleButton toggle) return toggle.isSelected() ? "an" : "aus";
            if (node instanceof CheckBox check) return check.isSelected() ? "an" : "aus";
            if (node instanceof demo.ui.fx.ui.ToggleSwitch toggle) return toggle.isSelected() ? "an" : "aus";
            return "";
        }

        /** What can be chosen; empty for a text field, "an"/"aus" for a switch. */
        public List<String> options() {
            List<String> options = new ArrayList<>();
            if (node instanceof ComboBox<?> combo) combo.getItems().forEach(item -> options.add(label(combo, item)));
            else if (node instanceof ChoiceBox<?> choice) choice.getItems().forEach(item -> options.add(label(choice, item)));
            else if (node instanceof TabPane tabs) tabs.getTabs().forEach(tab -> options.add(title(tab)));
            else if (node instanceof MenuButton menu) {
                for (MenuItem item : menu.getItems()) {
                    if ((item instanceof RadioMenuItem || item instanceof CheckMenuItem) && !item.isDisable()) options.add(item.getText());
                }
            } else if (!(node instanceof TextField)) options.addAll(List.of("an", "aus"));
            return options;
        }

        /**
         * Sets the control as the user would.
         *
         * @throws IllegalArgumentException with the choices in its message when the value is none of them
         */
        @SuppressWarnings({"unchecked", "rawtypes"})
        public void set(String value) {
            String wanted = value == null ? "" : value.strip();
            if (node.isDisabled()) throw new IllegalArgumentException("„" + name + "“ ist gerade nicht wählbar.");
            if (node instanceof TextField field) {
                field.setText(wanted);
                field.fireEvent(new ActionEvent());
                return;
            }
            if (node instanceof ToggleButton || node instanceof CheckBox || node instanceof demo.ui.fx.ui.ToggleSwitch) {
                boolean on = switch (wanted.toLowerCase(Locale.ROOT)) {
                    case "an", "ein", "true", "ja", "on", "1" -> true;
                    case "aus", "false", "nein", "off", "0" -> false;
                    default -> throw new IllegalArgumentException("„" + name + "“ kennt nur an und aus.");
                };
                if (value().equals(on ? "an" : "aus")) return;
                if (node instanceof demo.ui.fx.ui.ToggleSwitch toggle) toggle.setSelected(on);
                else ((ButtonBase) node).fire();
                return;
            }
            int index = match(options(), wanted);
            if (index < 0) {
                throw new IllegalArgumentException("„" + name + "“ kennt „" + wanted + "“ nicht. Zur Wahl: "
                        + String.join(", ", options()) + ".");
            }
            if (node instanceof ComboBox combo) combo.getSelectionModel().select(index);
            else if (node instanceof ChoiceBox choice) choice.getSelectionModel().select(index);
            else if (node instanceof TabPane tabs) tabs.getSelectionModel().select(index);
            else if (node instanceof MenuButton menu) {
                String chosen = options().get(index);
                for (MenuItem item : menu.getItems()) {
                    if (!chosen.equals(item.getText()) || item.isDisable()) continue;
                    if (item instanceof RadioMenuItem radio) radio.setSelected(true);
                    else if (item instanceof CheckMenuItem check) check.setSelected(!check.isSelected());
                    else continue;
                    item.fire();
                    return;
                }
            }
        }

        /** The exact choice first, then the one that begins with the words, then one that contains them. */
        private static int match(List<String> options, String wanted) {
            String needle = wanted.toLowerCase(Locale.ROOT);
            for (int i = 0; i < options.size(); i++) if (options.get(i).equalsIgnoreCase(wanted)) return i;
            for (int i = 0; i < options.size(); i++) if (options.get(i).toLowerCase(Locale.ROOT).startsWith(needle)) return i;
            if (needle.length() < 2) return -1;
            for (int i = 0; i < options.size(); i++) if (options.get(i).toLowerCase(Locale.ROOT).contains(needle)) return i;
            return -1;
        }
    }

    private final List<Grid> grids = new ArrayList<>();
    private final List<Setting> settings = new ArrayList<>();
    /** The labels and texts outside tables and controls, in the order the window is built. */
    private final List<Node> words = new ArrayList<>();
    private boolean painted;

    /** Reads what the given nodes hold right now; e.g. a window's content and the controls in its header. */
    public PanelReader(List<Node> roots) {
        Map<String, Integer> names = new LinkedHashMap<>();
        for (Node root : roots) {
            if (root != null) walk(root, names);
        }
    }

    public List<Grid> grids() {
        return grids;
    }

    public List<Setting> settings() {
        return settings;
    }

    /** What the window says outside its tables: headings, figures, status lines; at most so many characters. */
    public String text(int most) {
        StringBuilder text = new StringBuilder();
        for (Node node : words) {
            String own = own(node);
            if (text.length() + own.length() > most) {
                text.append(" …");
                break;
            }
            if (text.length() > 0) text.append(" · ");
            text.append(own);
        }
        return text.toString();
    }

    /** The label or text that contains the words, the shortest such; for pointing at a figure or a heading. */
    public Optional<Node> word(String wanted) {
        String needle = wanted.toLowerCase(Locale.ROOT).strip();
        Node best = null;
        for (Node node : words) {
            String own = own(node);
            if (own.toLowerCase(Locale.ROOT).contains(needle) && (best == null || own.length() < own(best).length())) best = node;
        }
        return Optional.ofNullable(best);
    }

    /**
     * Whether the window paints a picture, e.g. a map or a chart. What is in a picture only the window itself
     * can say ({@link Presentable}); without that an advisor sees that there is one and no more.
     */
    public boolean painted() {
        return painted;
    }

    private static String own(Node node) {
        String text = node instanceof Labeled labeled ? labeled.getText() : ((Text) node).getText();
        return text == null ? "" : text.replace('\n', ' ').strip();
    }

    public Optional<Grid> grid(String name) {
        if (name == null || name.isBlank()) return grids.stream().findFirst();
        return grids.stream().filter(grid -> grid.name().equalsIgnoreCase(name.strip())).findFirst();
    }

    public Optional<Setting> setting(String name) {
        String wanted = name == null ? "" : name.strip();
        Optional<Setting> exact = settings.stream().filter(setting -> setting.name().equalsIgnoreCase(wanted)).findFirst();
        if (exact.isPresent() || wanted.length() < 3) return exact;
        List<Setting> partly = settings.stream().filter(setting -> setting.name().toLowerCase(Locale.ROOT)
                .contains(wanted.toLowerCase(Locale.ROOT))).toList();
        return partly.size() == 1 ? Optional.of(partly.get(0)) : Optional.empty();
    }

    private void walk(Node node, Map<String, Integer> names) {
        if (!node.isVisible()) return;
        if (node instanceof TableView || node instanceof ListView || node instanceof TreeTableView || node instanceof TreeView) {
            Control control = (Control) node;
            grids.add(new Grid(unique(names, firstNonBlank(control.getAccessibleText(), control.getId(),
                    node instanceof ListView ? "Liste" : node instanceof TreeView ? "Baum" : "Tabelle")), control));
            return;
        }
        if (node instanceof TextField field) {
            // The editor of a drop-down or spinner belongs to that control, not to the window.
            if (field.getParent() instanceof ComboBox || field.getStyleClass().contains("spinner-text-field")) return;
            settings.add(new Setting(unique(names, firstNonBlank(tip(field), field.getAccessibleText(), field.getPromptText(),
                    field.getId(), "Textfeld")), field));
            return;
        }
        if (node instanceof ComboBox || node instanceof ChoiceBox) {
            Control control = (Control) node;
            settings.add(new Setting(unique(names, firstNonBlank(tip(control), control.getAccessibleText(),
                    node instanceof ComboBox<?> combo ? combo.getPromptText() : null, control.getId(), "Auswahl")), control));
            return;
        }
        if (node instanceof MenuButton menu) {
            // Only a menu that holds a choice is a setting; a menu of commands is a row of buttons.
            if (menu.getItems().stream().anyMatch(item -> item instanceof RadioMenuItem || item instanceof CheckMenuItem)) {
                settings.add(new Setting(unique(names, firstNonBlank(tip(menu), menu.getAccessibleText(), menu.getId(), "Auswahl")), menu));
            }
            return;
        }
        if (node instanceof ToggleButton || node instanceof CheckBox || node instanceof RadioButton) {
            Labeled labeled = (Labeled) node;
            settings.add(new Setting(unique(names, firstNonBlank(labeled.getText(), tip(labeled), labeled.getAccessibleText(),
                    labeled.getId(), "Schalter")), labeled));
            return;
        }
        if (node instanceof demo.ui.fx.ui.ToggleSwitch toggle) {
            settings.add(new Setting(unique(names, firstNonBlank(textOf(toggle), toggle.getId(), "Schalter")), toggle));
            return;
        }
        if (node instanceof TabPane tabs && tabs.getTabs().size() > 1) {
            settings.add(new Setting(unique(names, firstNonBlank(tabs.getAccessibleText(), tabs.getId(), "Reiter")), tabs));
            // Only the chosen tab is on screen; the others are read after they were chosen.
            Tab chosen = tabs.getSelectionModel().getSelectedItem();
            if (chosen != null && chosen.getContent() != null) walk(chosen.getContent(), names);
            return;
        }
        if (node instanceof javafx.scene.canvas.Canvas canvas) {
            if (canvas.getWidth() >= 200 && canvas.getHeight() >= 120) painted = true;
            return;
        }
        if (node instanceof javafx.scene.SubScene) {
            painted = true;
            return;
        }
        if (node instanceof ButtonBase) return;
        if (node instanceof Labeled labeled) {
            if (labeled.getText() != null && !labeled.getText().isBlank()) words.add(labeled);
            if (labeled.getGraphic() != null) walk(labeled.getGraphic(), names);
            return;
        }
        if (node instanceof Text text) {
            if (text.getText() != null && !text.getText().isBlank()) words.add(text);
            return;
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) walk(child, names);
        }
    }

    private static String unique(Map<String, Integer> names, String name) {
        String clean = name.replace('\n', ' ').strip();
        int count = names.merge(clean.toLowerCase(Locale.ROOT), 1, Integer::sum);
        return count == 1 ? clean : clean + " " + count;
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) return candidate;
        }
        return "";
    }

    /** The first line of a control's tooltip: what it is for; the lines after it explain or name a shortcut. */
    private static String tip(Node node) {
        Tooltip tooltip = node instanceof Control control ? control.getTooltip() : null;
        if (tooltip == null && node.getProperties().get("javafx.scene.control.Tooltip") instanceof Tooltip installed) tooltip = installed;
        if (tooltip == null || tooltip.getText() == null) return null;
        String first = tooltip.getText().strip().split("\n", 2)[0].strip();
        return first.length() > 60 ? first.substring(0, 60).strip() : first;
    }

    private static String header(TableColumnBase<?, ?> column) {
        String text = column.getText();
        if ((text == null || text.isBlank()) && column.getGraphic() != null) text = textOf(column.getGraphic());
        return text == null || text.isBlank() ? "–" : text.replace('\n', ' ').strip();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String label(Control control, Object value) {
        if (value == null) return "";
        StringConverter converter = control instanceof ComboBox<?> combo ? combo.getConverter()
                : control instanceof ChoiceBox<?> choice ? choice.getConverter() : null;
        try {
            String text = converter == null ? null : converter.toString(value);
            if (text != null && !text.isBlank()) return text;
        } catch (RuntimeException unreadable) {
            // A converter written for another type: the value's own words do.
        }
        return String.valueOf(value);
    }

    private static String title(Tab tab) {
        if (tab.getText() != null && !tab.getText().isBlank()) return tab.getText();
        return tab.getGraphic() == null ? "" : textOf(tab.getGraphic());
    }

    private static String plain(Object value) {
        if (value == null) return "";
        if (value instanceof Node node) return textOf(node);
        return String.valueOf(value).replace('\n', ' ').strip();
    }

    /** Every word a node shows, left to right as it is built. */
    static String textOf(Node node) {
        StringBuilder words = new StringBuilder();
        collect(node, words);
        return words.toString().replace('\n', ' ').strip();
    }

    private static void collect(Node node, StringBuilder words) {
        if (!node.isVisible()) return;
        String own = null;
        if (node instanceof Labeled labeled) own = labeled.getText();
        else if (node instanceof Text text) own = text.getText();
        else if (node instanceof TextField field) own = field.getText();
        if (own != null && !own.isBlank()) {
            if (words.length() > 0) words.append(' ');
            words.append(own.strip());
        }
        if (node instanceof Labeled labeled) {
            // The text of a label is drawn by a Text node of its skin; only its graphic can add words.
            if (labeled.getGraphic() != null) collect(labeled.getGraphic(), words);
            return;
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) collect(child, words);
        }
    }
}
