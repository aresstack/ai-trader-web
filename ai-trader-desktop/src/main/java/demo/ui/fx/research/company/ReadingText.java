package demo.ui.fx.research.company;

import javafx.geometry.Orientation;
import javafx.scene.Parent;
import javafx.scene.control.TextArea;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import javafx.scene.text.TextBoundsType;

/** A longer text that can be marked and copied. It is as high as it needs, so the window rolls and not the text. */
final class ReadingText extends Region {
    private final TextArea area = new TextArea();
    /** Lays the same words out to learn how high they become. */
    private final Text measure = new Text();

    ReadingText() {
        getStyleClass().add("reading-text");
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(1);
        measure.setManaged(false);
        measure.setVisible(false);
        // The field counts the room between two lines, a text by itself does not.
        measure.setBoundsType(TextBoundsType.LOGICAL_VERTICAL_CENTER);
        area.fontProperty().addListener(changed -> requestLayout());
        // The wheel belongs to the window below.
        area.addEventFilter(ScrollEvent.SCROLL, event -> {
            Parent below = getParent();
            if (below != null) below.fireEvent(event.copyFor(below, below));
            event.consume();
        });
        getChildren().addAll(measure, area);
    }

    void show(String text) {
        if (text.equals(area.getText())) return;
        area.setText(text);
        measure.setText(text);
        requestLayout();
    }

    String text() {
        return area.getText();
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefHeight(double width) {
        double wide = width < 0 ? getWidth() : width;
        measure.setFont(area.getFont());
        measure.setWrappingWidth(Math.max(40, wide));
        return Math.ceil(measure.getLayoutBounds().getHeight()) + 2;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return 320;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected void layoutChildren() {
        area.resizeRelocate(0, 0, getWidth(), getHeight());
    }
}
