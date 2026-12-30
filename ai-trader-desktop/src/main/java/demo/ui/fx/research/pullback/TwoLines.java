package demo.ui.fx.research.pullback;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

/** Two texts one below the other in a table row; where the room does not suffice, each is cut by itself. The second may be missing. */
final class TwoLines extends Region {
    final Label first = new Label();
    final Label second = new Label();
    private final boolean right;
    private boolean onlyFirst;
    private boolean whole;
    private double most = Double.MAX_VALUE;

    /** @param right for figures, which end at the right edge */
    TwoLines(boolean right) {
        this.right = right;
        getStyleClass().add("two-lines");
        first.getStyleClass().add("first-line");
        second.getStyleClass().add("second-line");
        for (Label label : new Label[] {first, second}) label.setAlignment(right ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        getChildren().addAll(first, second);
    }

    TwoLines show(String above, String below) {
        first.setText(above);
        second.setText(below);
        second.setVisible(!below.isEmpty());
        requestLayout();
        return this;
    }

    /** The second text takes what room there is, however long it is. */
    void asksForFirst() {
        onlyFirst = true;
    }

    /** A first text that does not fit goes on in the second line, whose own text then stays away: a name is worth more than what stands below it. */
    TwoLines keepsFirstWhole() {
        whole = true;
        first.setWrapText(true);
        return this;
    }

    /** Long texts are happy with this width and are read as a whole elsewhere. */
    void asksAtMost(double width) {
        most = width;
    }

    @Override protected double computePrefWidth(double height) {
        return Math.min(most, Math.ceil(Math.max(first.prefWidth(-1), !second.getText().isEmpty() && !onlyFirst ? second.prefWidth(-1) : 0)));
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computeMaxWidth(double height) {
        return Double.MAX_VALUE;
    }

    @Override protected double computePrefHeight(double width) {
        return first.prefHeight(-1) + (second.isVisible() ? second.prefHeight(-1) : 0);
    }

    @Override protected void layoutChildren() {
        if (whole && getWidth() > 0) {
            boolean goesOn = first.prefWidth(-1) > getWidth() + 0.5;
            second.setVisible(!goesOn && !second.getText().isEmpty());
            if (goesOn) {
                double both = Math.min(getHeight(), first.prefHeight(getWidth()));
                first.resizeRelocate(0, snapPositionY((getHeight() - both) / 2), getWidth(), both);
                return;
            }
        }
        double above = first.prefHeight(-1), below = second.isVisible() ? second.prefHeight(-1) : 0;
        double top = snapPositionY(Math.max(0, (getHeight() - above - below) / 2));
        first.resizeRelocate(0, top, getWidth(), above);
        second.resizeRelocate(0, top + above, getWidth(), below);
    }
}
