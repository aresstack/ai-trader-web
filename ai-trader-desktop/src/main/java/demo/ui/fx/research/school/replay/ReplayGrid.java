package demo.ui.fx.research.school.replay;

import javafx.scene.Node;
import javafx.scene.layout.Pane;

import java.util.List;

/** Tiles of one size, as many beside each other as there is room for; a row is as high as its highest tile. A single column takes the whole width. */
class ReplayGrid extends Pane {
    private final double least, most, gap;

    /** @param least the narrowest a tile may be, {@code most} the widest */
    ReplayGrid(double least, double most, double gap) {
        this.least = least;
        this.most = most;
        this.gap = gap;
        setMinWidth(0);
    }

    private List<Node> tiles() {
        return getManagedChildren();
    }

    /** The narrowest a tile may be. */
    double least() {
        return least;
    }

    private int across(double width) {
        return (int) Math.max(1, Math.min(Math.max(1, tiles().size()), Math.floor((width + gap) / (least() + gap))));
    }

    private double tile(double width) {
        int across = across(width);
        return Math.floor(across == 1 ? width : Math.min(most, (width - gap * (across - 1)) / across));
    }

    private double height(double tile) {
        return Math.ceil(tiles().stream().mapToDouble(node -> node.prefHeight(tile)).max().orElse(0));
    }

    @Override protected double computePrefHeight(double width) {
        double wide = width < 0 ? getWidth() > 0 ? getWidth() : computePrefWidth(-1) : width;
        int across = across(wide), rows = (tiles().size() + across - 1) / across;
        return rows * height(tile(wide)) + gap * Math.max(0, rows - 1);
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return 3 * least + 2 * gap;
    }

    @Override public javafx.geometry.Orientation getContentBias() {
        return javafx.geometry.Orientation.HORIZONTAL;
    }

    @Override protected void layoutChildren() {
        int across = across(getWidth());
        double tile = tile(getWidth()), height = height(tile);
        for (int i = 0; i < tiles().size(); i++) {
            tiles().get(i).resizeRelocate(i % across * (tile + gap), i / across * (height + gap), tile, height);
        }
    }
}
