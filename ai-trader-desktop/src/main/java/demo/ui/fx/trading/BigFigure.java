package demo.ui.fx.trading;

import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** One large number with its meaning below: the two or three things a window is opened for. */
final class BigFigure extends VBox {
    private final Label value = new Label(TradingText.MISSING);
    private final Label caption = new Label();
    private final Tooltip tip = new Tooltip();

    BigFigure(String id, String meaning) {
        getStyleClass().add("big-figure");
        value.setId(id);
        value.getStyleClass().add("value-large");
        value.setMinWidth(Region.USE_PREF_SIZE);
        caption.setText(meaning);
        caption.getStyleClass().add("caption");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        tip.setWrapText(true);
        tip.setMaxWidth(360);
        getChildren().addAll(value, caption);
    }

    /** A plain number without a colour. */
    void show(String text, String explanation) {
        show(text, explanation, 0);
    }

    /** @param direction positive for a gain, negative for a loss, 0 for neither */
    void show(String text, String explanation, double direction) {
        value.setText(text == null || text.isBlank() ? TradingText.MISSING : text);
        value.getStyleClass().removeAll("price-up", "price-down");
        if (direction > 0) value.getStyleClass().add("price-up");
        else if (direction < 0) value.getStyleClass().add("price-down");
        if (explanation == null || explanation.isBlank()) {
            Tooltip.uninstall(this, tip);
        } else {
            tip.setText(explanation);
            Tooltip.install(this, tip);
        }
    }

    void meaning(String text) {
        caption.setText(text);
    }

    String text() {
        return value.getText();
    }
}
