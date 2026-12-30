package demo.ui.fx.research.evidence;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

/** A text and a quieter one below it, in a row of a table. An upper text without enough room goes on in the place of the lower one. */
final class TwoTexts extends Region {
    private final Label above = new Label(), below = new Label();
    private final boolean right;

    /** @param right for figures, which end at the right edge and never go on in a second line */
    TwoTexts(boolean right) {
        this.right = right;
        getStyleClass().add("two-texts");
        above.getStyleClass().add("above");
        below.getStyleClass().add("below");
        above.setWrapText(!right);
        for (Label label : new Label[] {above, below}) label.setAlignment(right ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        getChildren().addAll(above, below);
    }

    void show(String upper, String lower) {
        above.setText(upper);
        below.setText(lower);
        requestLayout();
    }

    @Override protected double computePrefWidth(double height) {
        return Math.ceil(Math.max(above.prefWidth(-1), below.getText().isEmpty() ? 0 : below.prefWidth(-1)));
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computeMaxWidth(double height) {
        return Double.MAX_VALUE;
    }

    @Override protected double computePrefHeight(double width) {
        return above.prefHeight(-1) + (below.getText().isEmpty() ? 0 : below.prefHeight(-1));
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), height = getHeight();
        boolean goesOn = !right && above.prefWidth(-1) > width + 0.5;
        double upper = goesOn ? Math.min(height, above.prefHeight(width)) : above.prefHeight(-1);
        below.setVisible(!goesOn && !below.getText().isEmpty());
        double lower = below.isVisible() ? below.prefHeight(-1) : 0;
        double top = snapPositionY(Math.max(0, (height - upper - lower) / 2));
        above.resizeRelocate(0, top, width, upper);
        below.resizeRelocate(0, top + upper, width, lower);
    }
}
