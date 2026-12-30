package demo.ui.fx.chart;

import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * The plain values at the price axis. A value that a coloured price would hide by half is left out; one next to a price
 * that stands there only for the mouse is covered for as long.
 */
final class PriceScale {
    /** Closer than this to the middle of a coloured price a value cannot be read any more. */
    private static final double NEAR = 15;

    /** A value and the height it belongs to. */
    record Value(double y, String text) {
    }

    private final List<Value> shown = new ArrayList<>();

    void clear() {
        shown.clear();
    }

    /**
     * Comes after every coloured price of the picture.
     *
     * @param x     where the values begin
     * @param taken middles of the coloured prices
     */
    void draw(GraphicsContext graphics, List<Value> values, double x, List<Double> taken, Color colour) {
        shown.clear();
        graphics.setFont(CandleChart.LABEL);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.setFill(colour);
        for (Value value : values) {
            if (hidden(value, taken)) continue;
            shown.add(value);
            graphics.fillText(value.text(), x, value.y());
        }
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /** Takes away what would look out from behind prices that are about to be painted on the layer above. */
    void cover(GraphicsContext graphics, double x, double width, List<Double> above, Color background) {
        graphics.setFill(background);
        for (Value value : shown) if (hidden(value, above)) graphics.fillRect(x, value.y() - 8, width, 16);
    }

    private static boolean hidden(Value value, List<Double> taken) {
        return taken.stream().anyMatch(middle -> Math.abs(middle - value.y()) < NEAR);
    }

    /** The values that can be read, from the picture as it was painted last; for tests. */
    List<Value> shown() {
        return List.copyOf(shown);
    }
}
