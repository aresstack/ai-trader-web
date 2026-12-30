package demo.ui.fx.settings;

import com.aresstack.aitrader.application.shortcut.KeyChord;
import com.aresstack.aitrader.application.shortcut.ShortcutAction;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import demo.ui.fx.shortcut.FxKeys;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Tastenkombinationen": one row per command with a field that records the next key press, a button to remove
 * the binding and one to restore the default. Conflicts and unusable combinations are marked while editing and
 * keep the settings from being saved.
 */
final class ShortcutsPage extends SettingsPage {
    /** A keyboard with its keys and the space bar. */
    private static final String KEYBOARD = "M2.5 6.5 H21.5 V17.5 H2.5 Z M6 10 H6.01 M9 10 H9.01 M12 10 H12.01 M15 10 H15.01 M18 10 H18.01 M8 14 H16";
    /** More problems than these are counted, not listed; the fields show all of them. */
    private static final int LISTED_PROBLEMS = 3;

    private final Shortcuts shortcuts;
    private final Map<String, KeyChord> edited = new LinkedHashMap<>();
    private final Map<String, TextField> fields = new LinkedHashMap<>();

    ShortcutsPage(Shortcuts shortcuts) {
        super("shortcuts", "Tastenkombinationen", KEYBOARD);
        this.shortcuts = shortcuts;
        Button reset = new Button("Alle auf Standard zurücksetzen");
        reset.setId("shortcut-reset-all");
        reset.setOnAction(event -> {
            edited.clear();
            edited.putAll(shortcuts.defaults());
            refresh();
        });
        section("Belegung").help("Feld anklicken und die gewünschte Tastenkombination drücken. Entf oder Rücktaste entfernt die "
                + "Belegung. Kombinationen brauchen Strg, Alt oder eine Funktionstaste, damit Eingaben in Textfeldern nichts "
                + "auslösen. Orders lassen sich bewusst nicht per Tastenkombination senden.").buttons(reset);
        SettingsSection section = null;
        String category = null;
        for (ShortcutAction action : shortcuts.actions()) {
            if (section == null || !action.category().equals(category)) {
                category = action.category();
                section = section(category);
            }
            section.entry(new Label(action.label()), field(action), clearButton(action), defaultButton(action));
        }
        edited.putAll(shortcuts.bindings());
        refresh();
    }

    @Override protected boolean longList() {
        return true;
    }

    /** Problems of the edited assignment; empty when it can be saved. */
    List<String> problems() {
        return shortcuts.problems(edited);
    }

    @Override protected boolean told() {
        return true;
    }

    /** Saves and applies at once; throws with the readable problems if not possible. */
    @Override protected void save() {
        shortcuts.apply(edited);
    }

    /** Assigns a chord as if it had been pressed in the field of the action; {@code null} removes it. */
    void assign(String actionId, KeyChord chord) {
        if (chord == null) edited.remove(actionId);
        else edited.put(actionId, chord);
        refresh();
    }

    TextField field(String actionId) {
        return fields.get(actionId);
    }

    private TextField field(ShortcutAction action) {
        TextField field = new TextField();
        field.setEditable(false);
        field.setId("shortcut-" + action.id().replace('.', '-'));
        field.setPromptText("nicht belegt");
        field.setPrefWidth(150);
        field.getStyleClass().add("shortcut-field");
        // Record the press itself; Tab and Shift+Tab keep moving the focus, Escape closes the window.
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
        String text = String.join("\n", current.subList(0, Math.min(LISTED_PROBLEMS, current.size())));
        problem(current.size() > LISTED_PROBLEMS ? text + "\nund " + (current.size() - LISTED_PROBLEMS) + " weitere" : text);
    }
}
