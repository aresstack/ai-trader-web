package demo.ui.fx.timeframe;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ToggleIconButton;
import javafx.beans.property.BooleanProperty;

/**
 * Turns a chart window into the multi-timeframe view and back. It stands beside the volume, and at the same place in
 * both views, so that a second click where the mouse is leads back.
 */
public final class TimeframeSwitch extends ToggleIconButton {
    /** What the view is called wherever the program names it. */
    public static final String NAME = "Multi-Timeframe-Ansicht";
    /** Several courses that end at one price, as the view draws them. */
    private static final String ICON = "M3 4 C10 4 11 12 18.5 12 M3 12 H18.5 M3 20 C10 20 11 12 18.5 12 "
            + "M21 12 A1.25 1.25 0 1 1 18.5 12 A1.25 1.25 0 1 1 21 12 Z";
    /** As large as the symbols of the legend it stands in. */
    private static final double SYMBOL = 18;

    /** @param on whether the window shows the view; the switch follows it and changes it */
    public TimeframeSwitch(BooleanProperty on) {
        super(ICON, NAME + "\nAlle Zeiträume dieses Werts in einem Bild");
        setGraphic(Icons.of(ICON, SYMBOL));
        setId("chart-timeframes");
        setAccessibleText(NAME);
        selectedProperty().bindBidirectional(on);
    }
}
