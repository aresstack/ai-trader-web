package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.util.Duration;

/** An explanation on demand: a small i that shows its text while the mouse rests on it, or at once on a click. */
public final class InfoSign extends Label {
    public InfoSign(String text) {
        getStyleClass().add("info-sign");
        setGraphic(Icons.of(Icons.INFO, 14));
        setMinWidth(Region.USE_PREF_SIZE);
        setAccessibleText("Erklärung");
        setAccessibleHelp(text);
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(420);
        tip.setShowDuration(Duration.seconds(60));
        setTooltip(tip);
        // A press closes every tooltip; who clicks the sign wants to read it.
        setOnMouseClicked(event -> tip.show(this, event.getScreenX() + 10, event.getScreenY() + 10));
        setOnMouseExited(event -> tip.hide());
    }

    public String text() {
        return getTooltip().getText();
    }
}
