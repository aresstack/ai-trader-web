package demo.ui.fx.research.alerts;

import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;

import java.util.List;

/**
 * The way of a price over the last weeks in the height of a table row, with the mark of the alarm as a line in it: one
 * sees whether the price runs towards it or away. Without a colour of its own, for it says nothing about up and down.
 */
final class AlertCourse extends Region {
    /** @param mark the price the alarm goes off at, or null when it waits for no price */
    record Course(List<Double> prices, Double mark) {
        static final Course NONE = new Course(List.of(), null);

        Course {
            prices = List.copyOf(prices);
        }
    }

    private static final double INSET = 2.5;
    private final Path way = new Path();
    private final Line mark = new Line();
    private final Circle end = new Circle(1.8);
    private Course course = Course.NONE;

    AlertCourse() {
        getStyleClass().add("alert-course");
        way.getStyleClass().add("way");
        mark.getStyleClass().add("mark");
        end.getStyleClass().add("end");
        way.setManaged(false);
        mark.setManaged(false);
        end.setManaged(false);
        getChildren().addAll(mark, way, end);
        setMouseTransparent(true);
        setMinSize(30, 10);
        setPrefSize(88, 18);
        setMaxHeight(18);
        show(Course.NONE);
    }

    void show(Course shown) {
        course = shown == null ? Course.NONE : shown;
        requestLayout();
    }

    @Override protected void layoutChildren() {
        List<Double> prices = course.prices();
        double width = getWidth() - 2 * INSET, height = getHeight() - 2 * INSET;
        boolean drawn = prices.size() > 1 && width > 0 && height > 0;
        way.setVisible(drawn);
        end.setVisible(drawn);
        mark.setVisible(drawn && course.mark() != null);
        if (!drawn) return;
        double low = prices.stream().mapToDouble(Double::doubleValue).min().orElse(0), high = prices.stream().mapToDouble(Double::doubleValue).max().orElse(0);
        if (course.mark() != null) {
            low = Math.min(low, course.mark());
            high = Math.max(high, course.mark());
        }
        double from = low, scale = high > low ? height / (high - low) : 0;
        way.getElements().clear();
        double x = 0, y = 0;
        for (int i = 0; i < prices.size(); i++) {
            x = INSET + width * i / (prices.size() - 1);
            y = scale == 0 ? INSET + height / 2 : INSET + height - (prices.get(i) - from) * scale;
            way.getElements().add(i == 0 ? new MoveTo(x, y) : new LineTo(x, y));
        }
        end.setCenterX(x);
        end.setCenterY(y);
        if (course.mark() == null) return;
        // On the middle of a pixel row the line stays one pixel thin.
        double at = Math.floor(scale == 0 ? INSET + height / 2 : INSET + height - (course.mark() - from) * scale) + 0.5;
        mark.setStartX(INSET);
        mark.setEndX(INSET + width);
        mark.setStartY(at);
        mark.setEndY(at);
    }
}
