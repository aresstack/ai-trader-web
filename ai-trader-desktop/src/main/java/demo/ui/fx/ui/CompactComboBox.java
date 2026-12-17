package demo.ui.fx.ui;

import javafx.scene.control.ComboBox;
import javafx.scene.layout.Region;
import javafx.util.StringConverter;

import java.util.function.Function;

/** Combo box at control height that never truncates its current value. */
public class CompactComboBox<T> extends ComboBox<T> {
    public CompactComboBox() {
        getStyleClass().add("compact-combo");
        setFocusTraversable(false);
        setMinHeight(Ui.CONTROL_HEIGHT);
        setPrefHeight(Ui.CONTROL_HEIGHT);
        setMaxHeight(Ui.CONTROL_HEIGHT);
        setMinWidth(Region.USE_PREF_SIZE);
    }

    public CompactComboBox(Function<T, String> label) {
        this();
        setLabel(label);
    }

    /** Render values through a label function; parsing is never needed for a read-only combo. */
    public final void setLabel(Function<T, String> label) {
        setConverter(new StringConverter<>() {
            @Override public String toString(T value) {
                return value == null ? "" : label.apply(value);
            }

            @Override public T fromString(String text) {
                return null;
            }
        });
    }
}
