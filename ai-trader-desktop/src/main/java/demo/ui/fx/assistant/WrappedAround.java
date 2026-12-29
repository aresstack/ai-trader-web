package demo.ui.fx.assistant;

import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;

/**
 * A text that flows around a small picture at its beginning, as in a newspaper: the first lines stand beside the
 * picture, everything after them uses the full width. So an answer needs no column of its own for the picture of
 * who gave it.
 */
public final class WrappedAround extends Region {
    private static final double GAP = 8;

    private final Node picture;
    private final double pictureSize;
    /** The lines beside the picture. */
    private final Text beside = new Text();
    /** Everything after them, at full width. */
    private final Text below = new Text();
    private final Text measure = new Text("Äg");
    /** Behind the letters: the stretch that is marked, e.g. the sentence being read aloud. */
    private final javafx.scene.shape.Path besideMark = new javafx.scene.shape.Path(), belowMark = new javafx.scene.shape.Path();
    private int from = -1, to = -1;
    /** Where in the text the part below the picture begins. */
    private int split;
    private String text = "";
    private double arrangedFor = -1;

    /** @param pictureSize edge length of the square the picture fills */
    public WrappedAround(Node picture, double pictureSize) {
        this.picture = picture;
        this.pictureSize = pictureSize;
        for (Text each : new Text[] {beside, below, measure}) {
            each.setTextOrigin(VPos.TOP);
            each.getStyleClass().add("advisor-answer-text");
        }
        measure.setVisible(false);
        measure.setManaged(false);
        for (javafx.scene.shape.Path each : new javafx.scene.shape.Path[] {besideMark, belowMark}) {
            each.getStyleClass().add("advisor-reading-now");
            each.setStroke(null);
            each.setManaged(false);
            each.setMouseTransparent(true);
        }
        getChildren().addAll(besideMark, belowMark, picture, beside, below, measure);
        setMinWidth(0);
    }

    public void setText(String value) {
        text = value == null ? "" : value;
        arrangedFor = -1;
        requestLayout();
    }

    public String getText() {
        return text;
    }

    /** Marks the letters from {@code begin} up to {@code end}; a negative begin takes the mark away. */
    public void mark(int begin, int end) {
        from = begin;
        to = end;
        requestLayout();
    }

    public boolean marked() {
        return from >= 0 && to > from && from < text.length();
    }

    /** The index of the letter under this point of the scene, or -1 beside the text. */
    public int charAt(double sceneX, double sceneY) {
        for (Text part : new Text[] {below, beside}) {
            if (part.getText().isEmpty()) continue;
            Point2D point = part.sceneToLocal(sceneX, sceneY);
            if (point == null || !part.getLayoutBounds().contains(point)) continue;
            int index = Math.min(part.getText().length() - 1, part.hitTest(point).getCharIndex());
            return part == below ? split + index : index;
        }
        return -1;
    }

    private static void shape(javafx.scene.shape.Path mark, Text part, int begin, int end) {
        mark.setLayoutX(part.getLayoutX());
        mark.setLayoutY(part.getLayoutY());
        int length = part.getText().length();
        int first = Math.max(0, begin), last = Math.min(length, end);
        if (first < last) mark.getElements().setAll(part.rangeShape(first, last));
        else mark.getElements().clear();
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    /** Divides the text into the part beside the picture and the part below it, for this width. */
    private void arrange(double width) {
        if (width == arrangedFor) return;
        arrangedFor = width;
        double besideWidth = Math.max(40, width - pictureSize - GAP);
        beside.setWrappingWidth(besideWidth);
        beside.setText(text);
        below.setText("");
        split = text.length();
        below.setWrappingWidth(Math.max(40, width));
        double line = measure.getLayoutBounds().getHeight();
        if (line <= 0) return;
        // As many lines as it takes to pass the picture.
        int lines = Math.max(1, (int) Math.ceil(pictureSize / line));
        if (beside.getLayoutBounds().getHeight() <= lines * line + 1) return;
        int next = beside.hitTest(new Point2D(0.5, lines * line + line / 2)).getCharIndex();
        if (next <= 0 || next >= text.length()) return;
        beside.setText(text.substring(0, next).stripTrailing());
        below.setText(text.substring(next));
        split = next;
    }

    @Override protected double computePrefWidth(double height) {
        return 320;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefHeight(double width) {
        if (width < 0) width = Math.max(getWidth(), 320);
        arrange(width);
        double first = Math.max(pictureSize, beside.getLayoutBounds().getHeight());
        return first + (below.getText().isEmpty() ? 0 : below.getLayoutBounds().getHeight());
    }

    @Override protected void layoutChildren() {
        arrange(getWidth());
        picture.relocate(0, 1);
        beside.relocate(pictureSize + GAP, 0);
        below.relocate(0, Math.max(pictureSize, beside.getLayoutBounds().getHeight()));
        boolean any = marked();
        shape(besideMark, beside, any ? from : -1, any ? to : -1);
        shape(belowMark, below, any ? from - split : -1, any ? to - split : -1);
    }
}
