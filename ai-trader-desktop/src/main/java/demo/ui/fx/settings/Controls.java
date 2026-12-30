package demo.ui.fx.settings;

import javafx.scene.control.ComboBox;
import javafx.scene.control.Spinner;
import javafx.util.StringConverter;

import java.util.function.Function;

/** The controls the settings pages have in common, so that they behave alike. */
final class Controls {
    private Controls() {
    }

    /** A number between two bounds; a typed number counts as soon as the field is left, not only after Enter. */
    static Spinner<Integer> number(int low, int high, int value, int step) {
        Spinner<Integer> spinner = new Spinner<>(low, high, Math.max(low, Math.min(high, value)), step);
        spinner.setEditable(true);
        spinner.setPrefWidth(String.valueOf(high).length() > 2 ? 90 : 72);
        spinner.setMinWidth(spinner.getPrefWidth());
        spinner.focusedProperty().addListener((observable, before, focused) -> {
            if (!focused) commit(spinner);
        });
        return spinner;
    }

    /** Takes over what stands in the field; anything that is no number falls back to the last value. */
    static int commit(Spinner<Integer> spinner) {
        try {
            // The factory keeps the value inside its bounds.
            spinner.getValueFactory().setValue(Integer.parseInt(spinner.getEditor().getText().strip()));
        } catch (NumberFormatException e) {
            // Below, the last value is written back.
        }
        spinner.getEditor().setText(String.valueOf(spinner.getValue()));
        return spinner.getValue();
    }

    /** Shows the entries of a choice by their names. */
    static <T> void named(ComboBox<T> choice, Function<T, String> name) {
        choice.setConverter(new StringConverter<>() {
            @Override public String toString(T value) {
                return value == null ? "" : name.apply(value);
            }

            @Override public T fromString(String text) {
                return null;
            }
        });
    }
}
