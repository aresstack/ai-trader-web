package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.position.PositionRange;
import demo.ui.fx.ui.RangeBar;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.math.BigDecimal;

/** Where the price stands between the stop on the left and the target on the right; gone while one of them is missing. */
final class PositionBar extends HBox {
    private final Label stop = new Label();
    private final RangeBar bar = new RangeBar();
    private final Label target = new Label();
    private final Tooltip tip = PlanPriceField.tip(" .");

    PositionBar() {
        super(7);
        getStyleClass().add("position-bar");
        setAlignment(Pos.CENTER_LEFT);
        for (Label end : new Label[] {stop, target}) {
            end.getStyleClass().add("caption");
            end.setMinWidth(Region.USE_PREF_SIZE);
        }
        HBox.setHgrow(bar, Priority.ALWAYS);
        getChildren().addAll(stop, bar, target);
        Tooltip.install(this, tip);
        show(null);
    }

    void show(PositionRange range) {
        boolean whole = range != null && range.stop() != null && range.target() != null && range.now() != null;
        setVisible(whole);
        setManaged(whole);
        if (!whole) return;
        // A put gains while the price falls: its target lies below, and still on the right.
        double way = range.rising() ? 1 : -1;
        bar.set(way * number(range.stop().price()), way * number(range.now()), way * number(range.target().price()));
        stop.setText("Stopp " + PositionWords.price(range.stop().price(), range));
        target.setText("Ziel " + PositionWords.price(range.target().price(), range));
        tip.setText("Jetzt " + PositionWords.price(range.now(), range) + ". Stopp " + PositionWords.origin(range.stop()) + ", Ziel " + PositionWords.origin(range.target()) + ".");
    }

    private static double number(BigDecimal price) {
        return price.doubleValue();
    }
}
