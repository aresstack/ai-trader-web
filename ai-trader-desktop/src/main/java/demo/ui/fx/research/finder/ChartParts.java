package demo.ui.fx.research.finder;

import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.control.Label;
import javafx.scene.shape.Line;

/** What the small painted charts of the search have in common: sharp lines, texts that stay inside, and round steps for a scale. */
final class ChartParts {
    /** Height of a line of small text. */
    static final double TEXT = 15;

    private ChartParts() {
    }

    /** A text inside a chart; the chart places it and gets its mouse events. */
    static Label text(String style) {
        Label label = new Label();
        label.getStyleClass().add(style);
        label.setMouseTransparent(true);
        label.setManaged(false);
        return label;
    }

    /** A level or upright line lies on whole pixels, so that it is thin and sharp. */
    static void line(Line line, double x1, double y1, double x2, double y2) {
        boolean level = y1 == y2, upright = x1 == x2;
        line.setStartX(upright ? Math.floor(x1) + 0.5 : x1);
        line.setEndX(upright ? Math.floor(x2) + 0.5 : x2);
        line.setStartY(level ? Math.floor(y1) + 0.5 : y1);
        line.setEndY(level ? Math.floor(y2) + 0.5 : y2);
    }

    /** Puts a text there, moved inside a chart of this size where it would stick out. */
    static void place(Label label, double x, double y, double width, double height) {
        double wide = Math.ceil(label.prefWidth(-1));
        label.resizeRelocate(Math.round(Math.max(0, Math.min(width - wide, x))), Math.round(Math.max(0, Math.min(height - TEXT, y))), wide, TEXT);
    }

    static Bounds box(double x, double y, double width, double height) {
        return new BoundingBox(x, y, Math.max(1, width), Math.max(1, height));
    }

    /** The smallest round step (1, 2, 2.5, 5, 10 …) that divides a reach into at most so many parts. */
    static double step(double reach, double most) {
        double rough = reach / Math.max(1, most), power = Math.pow(10, Math.floor(Math.log10(rough)));
        for (double nice : new double[] {1, 2, 2.5, 5}) if (nice * power >= rough * (1 - 1e-9)) return nice * power;
        return 10 * power;
    }
}
