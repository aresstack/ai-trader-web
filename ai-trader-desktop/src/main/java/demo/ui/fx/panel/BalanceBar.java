package demo.ui.fx.panel;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** How two sides share a whole, e.g. buyers and sellers: a thin bar with the share of each at its end. */
final class BalanceBar extends HBox {
    private final String leftName, rightName;
    private final Label left = new Label(), right = new Label();
    private final Region part = new Region();
    private final Tooltip tip = new Tooltip();
    private double share = Double.NaN;

    BalanceBar(String leftName, String rightName) {
        super(6);
        this.leftName = leftName;
        this.rightName = rightName;
        getStyleClass().add("balance-bar");
        setAlignment(Pos.CENTER);
        part.getStyleClass().add("balance-part");
        Region track = new Region() {
            {
                getChildren().add(part);
            }

            @Override protected void layoutChildren() {
                part.resizeRelocate(0, 0, Double.isNaN(share) ? 0 : snapSizeX(getWidth() * share), getHeight());
            }
        };
        track.getStyleClass().add("balance-track");
        track.setMinWidth(24);
        HBox.setHgrow(track, Priority.ALWAYS);
        for (Label label : new Label[] {left, right}) {
            label.getStyleClass().add("caption");
            label.setMinWidth(Region.USE_PREF_SIZE);
        }
        getChildren().addAll(left, track, right);
        Tooltip.install(this, tip);
        managedProperty().bind(visibleProperty());
        clear();
    }

    /** Nothing to weigh: the bar leaves. */
    void clear() {
        share = Double.NaN;
        setVisible(false);
    }

    /** @param leftShare what the left side has of the whole, 0 to 1 */
    void show(double leftShare, String explained) {
        share = Math.max(0, Math.min(1, leftShare));
        long percent = Math.round(share * 100);
        left.setText(leftName + " " + percent + " %");
        right.setText(rightName + " " + (100 - percent) + " %");
        tip.setText(explained);
        setVisible(true);
        part.getParent().requestLayout();
    }

    /** What the left side has of the whole; not a number while there is nothing. */
    double share() {
        return share;
    }
}
