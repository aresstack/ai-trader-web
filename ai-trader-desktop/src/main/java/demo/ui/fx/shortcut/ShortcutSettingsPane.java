package demo.ui.fx.shortcut;

import com.aresstack.aitrader.application.shortcut.KeyChord;
import com.aresstack.aitrader.application.shortcut.ShortcutAction;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Settings tab "Tastenkombinationen": one row per command with a field that records the next key
 * press, a button to remove and one to restore the default. Conflicts and unusable combinations
 * are shown while editing; {@link #commit()} saves them only when there are none.
 */
public final class ShortcutSettingsPane extends VBox {
    private final Shortcuts shortcuts;
    private final Map<String, KeyChord> edited = new LinkedHashMap<>();
    private final Map<String, TextField> fields = new LinkedHashMap<>();
    private final Label problems = new Label();

    public ShortcutSettingsPane(Shortcuts shortcuts) {
        super(10);
        this.shortcuts = shortcuts;
        setPadding(new Insets(12));
        getStyleClass().add("shortcut-settings");
        Label help = new Label("Feld anklicken und die gewünschte Tastenkombination drücken. Entf oder Rücktaste "
                + "entfernt die Belegung. Kombinationen brauchen Strg, Alt oder eine Funktionstaste, damit Eingaben "
                + "in Textfeldern nichts auslösen. Orders lassen sich bewusst nicht per Tastenkombination senden.");
        help.setWrapText(true);
        help.setMaxWidth(560);
        help.getStyleClass().add("caption");
        problems.setWrapText(true);
        problems.setMaxWidth(560);
        problems.getStyleClass().add("shortcut-problems");
        problems.setId("shortcut-problems");
        Button reset = new Button("Alle auf Standard zurücksetzen");
        reset.setId("shortcut-reset-all");
        reset.setOnAction(event -> {
            edited.clear();
            edited.putAll(shortcuts.defaults());
            refresh();
        });
        ScrollPane scroll = new ScrollPane(grid());
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(340);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().addAll(help, scroll, problems, new HBox(8, reset));
        edited.putAll(shortcuts.bindings());
        refresh();
    }

    /** The assignment as currently edited: action id to chord, bound actions only. */
    public Map<String, KeyChord> values() {
        return Map.copyOf(edited);
    }

    /** Problems of the edited assignment; empty when it can be saved. */
    public List<String> problems() {
        return shortcuts.problems(edited);
    }

    /** Save and apply at once; throws with the readable problems if not possible. */
    public void commit() {
        shortcuts.apply(edited);
    }

    /** Assign a chord as if it had been pressed in the field of the action; {@code null} removes it. */
    public void assign(String actionId, KeyChord chord) {
        if (chord == null) edited.remove(actionId);
        else edited.put(actionId, chord);
        refresh();
    }

    public TextField field(String actionId) {
        return fields.get(actionId);
    }

    private GridPane grid() {
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(4);
        ColumnConstraints label = new ColumnConstraints();
        label.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(label, new ColumnConstraints(170), new ColumnConstraints(), new ColumnConstraints());
        Label functionHeader = new Label("Funktion");
        Label bindingHeader = new Label("Tastaturbefehl");
        functionHeader.getStyleClass().add("caption");
        bindingHeader.getStyleClass().add("caption");
        grid.addRow(0, functionHeader, bindingHeader);
        int row = 1;
        String category = null;
        for (ShortcutAction action : shortcuts.actions()) {
            if (!action.category().equals(category)) {
                category = action.category();
                Label heading = new Label(category);
                heading.getStyleClass().add("shortcut-category");
                GridPane.setMargin(heading, new Insets(row == 1 ? 0 : 8, 0, 0, 0));
                grid.add(heading, 0, row++, 4, 1);
            }
            grid.addRow(row++, new Label(action.label()), field(action), clearButton(action), defaultButton(action));
        }
        return grid;
    }

    private TextField field(ShortcutAction action) {
        TextField field = new TextField();
        field.setEditable(false);
        field.setId("shortcut-" + action.id().replace('.', '-'));
        field.setPromptText("nicht belegt");
        field.getStyleClass().add("shortcut-field");
        // Record the press itself; Tab and Shift+Tab keep moving the focus, Escape closes the dialog.
        field.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            KeyCode code = event.getCode();
            boolean command = event.isControlDown() || event.isAltDown() || event.isMetaDown();
            boolean modified = command || event.isShiftDown();
            if (!command && code == KeyCode.TAB) return;
            if (!modified && code == KeyCode.ESCAPE) return;
            if (!modified && (code == KeyCode.DELETE || code == KeyCode.BACK_SPACE)) {
                assign(action.id(), null);
            } else {
                FxKeys.chord(event).ifPresent(chord -> assign(action.id(), chord));
            }
            event.consume();
        });
        field.addEventFilter(KeyEvent.KEY_TYPED, KeyEvent::consume);
        fields.put(action.id(), field);
        return field;
    }

    private Button clearButton(ShortcutAction action) {
        Button button = new Button("×");
        button.setTooltip(new Tooltip("Belegung entfernen"));
        button.setFocusTraversable(false);
        button.setOnAction(event -> assign(action.id(), null));
        return button;
    }

    private Button defaultButton(ShortcutAction action) {
        Button button = new Button("↺");
        KeyChord fallback = action.defaultBinding();
        button.setTooltip(new Tooltip(fallback == null ? "Standard: nicht belegt" : "Standard: " + fallback.display()));
        button.setFocusTraversable(false);
        button.setOnAction(event -> assign(action.id(), fallback));
        return button;
    }

    private void refresh() {
        Set<String> flagged = new HashSet<>();
        Shortcuts.conflicts(edited).forEach(conflict -> flagged.addAll(conflict.actionIds()));
        edited.forEach((id, chord) -> {
            if (chord.problem().isPresent()) flagged.add(id);
        });
        fields.forEach((id, field) -> {
            KeyChord chord = edited.get(id);
            field.setText(chord == null ? "" : chord.display());
            field.getStyleClass().remove("shortcut-conflict");
            if (flagged.contains(id)) field.getStyleClass().add("shortcut-conflict");
        });
        List<String> current = problems();
        problems.setText(String.join("\n", current));
        problems.setVisible(!current.isEmpty());
        problems.setManaged(!current.isEmpty());
        setAlignment(Pos.TOP_LEFT);
    }
}
