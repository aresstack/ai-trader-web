package demo.ui.fx.research.briefing;

import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;

/**
 * How far a value lies from the usual one: in the middle it is usual, left of it lower, right of it higher. The
 * ends stand for half and double the usual value.
 */
final class LevelBar extends Region {
    private static final double DOT = 5;
    private final Region track = new Region();
    private final Region middle = new Region();
    private final Circle dot = new Circle(DOT);
    private double place = 0.5;

    LevelBar() {
        getStyleClass().add("level-bar");
        track.getStyleClass().add("track");
        middle.getStyleClass().add("middle");
        dot.getStyleClass().add("mark");
        dot.setManaged(false);
        getChildren().addAll(track, middle, dot);
        setMinSize(50, 2 * DOT + 2);
        setPrefSize(90, 2 * DOT + 2);
        setMaxHeight(2 * DOT + 2);
    }

    /** @param ratio the value divided by the usual one */
    void show(double ratio) {
        double steps = Double.isNaN(ratio) || ratio <= 0 ? 0 : Math.log(ratio) / Math.log(2);
        place = 0.5 + Math.max(-1, Math.min(1, steps)) / 2;
        requestLayout();
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), y = snapPositionY(getHeight() / 2);
        track.resizeRelocate(0, y - 2, width, 4);
        middle.resizeRelocate(snapPositionX(width / 2) - 1, y - 5, 2, 10);
        dot.setCenterX(DOT + (width - 2 * DOT) * place);
        dot.setCenterY(y);
    }
}
