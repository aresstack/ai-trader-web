package demo.ui.fx.chart;

import javafx.scene.paint.Color;

/** The colours of the theme a chart is painted in, for its layers. */
public record ChartColours(boolean dark, Color background, Color text, Color axis, Color grid, Color up, Color down, Color line, Color box) {
}
