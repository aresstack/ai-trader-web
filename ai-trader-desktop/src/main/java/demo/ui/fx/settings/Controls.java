package demo.ui.fx.settings;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Spinner;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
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

    /**
     * Controls that stay beside each other in one row. Where the window is narrow, texts and choices become
     * narrower, buttons never.
     */
    static HBox beside(Region... controls) {
        HBox line = new HBox(8, controls);
        line.setAlignment(Pos.CENTER_LEFT);
        for (Region control : controls) control.setMinWidth(control instanceof Button ? Region.USE_PREF_SIZE : 60);
        return line;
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
