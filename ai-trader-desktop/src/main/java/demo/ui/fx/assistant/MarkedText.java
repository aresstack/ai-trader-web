package demo.ui.fx.assistant;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.layout.Region;
import javafx.scene.shape.Path;
import javafx.scene.text.Text;

/**
 * A wrapped text of which one stretch can be marked, e.g. the sentence that is being read aloud: the mark lies
 * behind the letters, so nothing moves when it wanders on. Also says which letter lies under a point, for
 * choosing a sentence with the mouse.
 */
public final class MarkedText extends Region {
    private final Text text = new Text();
    private final Path mark = new Path();
    private int from = -1, to = -1;

    /** @param textStyle the style class of the letters */
    public MarkedText(String textStyle) {
        text.setTextOrigin(VPos.TOP);
        text.getStyleClass().add(textStyle);
        mark.getStyleClass().add("advisor-reading-now");
        mark.setStroke(null);
        mark.setManaged(false);
        mark.setMouseTransparent(true);
        getChildren().addAll(mark, text);
        setMinWidth(0);
    }

    public void setText(String value) {
        text.setText(value == null ? "" : value);
        requestLayout();
    }

    public String getText() {
        return text.getText();
    }

    /** Marks the letters from {@code begin} up to {@code end}; a negative begin takes the mark away. */
    public void mark(int begin, int end) {
        from = begin;
        to = end;
        requestLayout();
    }

    /** Whether a stretch is marked right now. */
    public boolean marked() {
        return from >= 0 && to > from && from < text.getText().length();
    }

    /** The index of the letter under this point of the scene, or -1 beside the text. */
    public int charAt(double sceneX, double sceneY) {
        Point2D point = text.sceneToLocal(sceneX, sceneY);
        if (point == null || !text.getLayoutBounds().contains(point) || text.getText().isEmpty()) return -1;
        return Math.min(text.getText().length() - 1, text.hitTest(point).getCharIndex());
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefWidth(double height) {
        return 320;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefHeight(double width) {
        Insets inside = getInsets();
        double room = (width < 0 ? Math.max(getWidth(), 320) : width) - inside.getLeft() - inside.getRight();
        text.setWrappingWidth(Math.max(1, room));
        return text.getLayoutBounds().getHeight() + inside.getTop() + inside.getBottom();
    }

    @Override protected void layoutChildren() {
        Insets inside = getInsets();
        text.setWrappingWidth(Math.max(1, getWidth() - inside.getLeft() - inside.getRight()));
        text.relocate(inside.getLeft(), inside.getTop());
        mark.setLayoutX(text.getLayoutX());
        mark.setLayoutY(text.getLayoutY());
        if (marked()) mark.getElements().setAll(text.rangeShape(from, Math.min(to, text.getText().length())));
        else mark.getElements().clear();
    }
}
