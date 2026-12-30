package demo.ui.fx.shortcut;

import com.aresstack.aitrader.application.shortcut.KeyChord;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Translation between the toolkit-free {@link KeyChord} and JavaFX key types. */
public final class FxKeys {
    private FxKeys() {
    }

    public static Optional<KeyCode> code(KeyChord chord) {
        for (KeyCode code : KeyCode.values()) {
            if (code.getName().equalsIgnoreCase(chord.key())) return Optional.of(code);
        }
        return Optional.empty();
    }

    public static Optional<KeyCombination> combination(KeyChord chord) {
        return code(chord).map(code -> {
            List<KeyCombination.Modifier> modifiers = new ArrayList<>();
            if (chord.ctrl()) modifiers.add(KeyCombination.CONTROL_DOWN);
            if (chord.alt()) modifiers.add(KeyCombination.ALT_DOWN);
            if (chord.shift()) modifiers.add(KeyCombination.SHIFT_DOWN);
            if (chord.meta()) modifiers.add(KeyCombination.META_DOWN);
            return new KeyCodeCombination(code, modifiers.toArray(KeyCombination.Modifier[]::new));
        });
    }

    /** For the edge of a menu entry: the same keys, written as on a German keyboard, "Strg+Umschalt+K". */
    static Optional<KeyCombination> shown(KeyChord chord) {
        return combination(chord).map(keys -> new KeyCombination() {
            @Override public boolean match(KeyEvent event) {
                return keys.match(event);
            }

            @Override public String getDisplayText() {
                return chord.display();
            }
        });
    }

    /** The chord of a key press, or empty while only modifiers are held. */
    public static Optional<KeyChord> chord(KeyEvent event) {
        KeyCode code = event.getCode();
        if (code == null || code.isModifierKey() || code == KeyCode.UNDEFINED) return Optional.empty();
        return Optional.of(new KeyChord(event.isControlDown(), event.isAltDown(), event.isShiftDown(),
                event.isMetaDown(), code.getName()));
    }
}
