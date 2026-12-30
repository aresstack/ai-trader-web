package demo.ui.fx.ui;

import javafx.scene.layout.Region;

/** Where a value lies between its lowest and its highest, e.g. the price within today's range: a thin track with a mark. */
public final class RangeBar extends Region {
    private static final double TRACK = 4, MARK_WIDTH = 4, MARK_HEIGHT = 12;
    private final Region track = new Region();
    private final Region mark = new Region();
    private double share = Double.NaN;

    public RangeBar() {
        getStyleClass().add("range-bar");
        track.getStyleClass().add("range-track");
        mark.getStyleClass().add("range-mark");
        getChildren().addAll(track, mark);
        setMinSize(40, MARK_HEIGHT);
        setPrefHeight(MARK_HEIGHT);
        mark.setVisible(false);
    }

    /** Without a range, or outside of any sense, there is only the empty track. */
    public void set(double low, double value, double high) {
        double next = high > low ? Math.max(0, Math.min(1, (value - low) / (high - low))) : Double.NaN;
        if (Double.compare(next, share) == 0) return;
        share = next;
        mark.setVisible(!Double.isNaN(share));
        requestLayout();
    }

    public void clear() {
        set(0, 0, 0);
    }

    /** 0 is the lowest, 1 the highest; not a number without a range. */
    public double share() {
        return share;
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), height = getHeight();
        track.resizeRelocate(0, snapPositionY((height - TRACK) / 2), width, TRACK);
        if (!Double.isNaN(share)) {
            mark.resizeRelocate(snapPositionX((width - MARK_WIDTH) * share), snapPositionY((height - MARK_HEIGHT) / 2), MARK_WIDTH, MARK_HEIGHT);
        }
    }
}
