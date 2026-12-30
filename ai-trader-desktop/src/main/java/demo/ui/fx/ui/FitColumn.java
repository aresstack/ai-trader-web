package demo.ui.fx.ui;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Blocks one below the other, each as wide as the window and as high as it needs. Where the window is too low for all of them
 * nothing is cut off or scrolled: whole blocks leave, the least important ones first, and come back with the room. The upright
 * brother of {@link FitRow}. Where there is room to spare the blocks move apart a little.
 *
 * <p>A block sits in a slot. The column only decides about the slot, so the owner stays free to take a block out himself.
 */
public final class FitColumn extends Region {
    private final List<Slot> slots = new ArrayList<>();
    private final double air;

    public FitColumn() {
        this(0);
    }

    /** @param air the most that is left between two blocks where the window is higher than they need */
    public FitColumn(double air) {
        this.air = air;
        setMinSize(0, 0);
    }

    /** A block that always stays. */
    public FitColumn add(Node block) {
        return add(block, 0);
    }

    /** @param leaves the block with the highest number leaves first; 0 stays always */
    public FitColumn add(Node block, int leaves) {
        Slot slot = new Slot(block, leaves);
        slots.add(slot);
        getChildren().add(slot);
        block.managedProperty().addListener((observable, before, now) -> requestLayout());
        return this;
    }

    /** Whether the block is on screen right now. */
    public boolean shows(Node block) {
        return slots.stream().anyMatch(slot -> slot.block == block && slot.isVisible() && slot.wanted());
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected void layoutChildren() {
        double from = snappedLeftInset(), width = getWidth() - from - snappedRightInset();
        double top = snappedTopInset(), room = getHeight() - top - snappedBottomInset();
        double needed = slots.stream().filter(Slot::wanted).mapToDouble(slot -> slot.high(width)).sum();
        List<Slot> gone = new ArrayList<>(slots.stream().filter(slot -> !slot.wanted()).toList());
        for (Slot slot : slots.stream().filter(each -> each.wanted() && each.leaves > 0).sorted(Comparator.comparingInt((Slot each) -> each.leaves).reversed()).toList()) {
            if (needed <= room + 0.5) break;
            needed -= slot.high(width);
            gone.add(slot);
        }
        int gaps = Math.max(1, slots.size() - gone.size() - 1);
        double between = Math.floor(Math.max(0, Math.min(air, (room - needed) / gaps)));
        for (Slot slot : slots) {
            slot.setVisible(!gone.contains(slot));
            if (!slot.isVisible()) continue;
            double height = slot.high(width);
            slot.resizeRelocate(from, top, width, height);
            top += height + between;
        }
    }

    @Override protected double computePrefWidth(double height) {
        return snappedLeftInset() + slots.stream().filter(Slot::wanted).mapToDouble(slot -> slot.prefWidth(-1)).max().orElse(0) + snappedRightInset();
    }

    @Override protected double computePrefHeight(double width) {
        double inside = width < 0 ? -1 : width - snappedLeftInset() - snappedRightInset();
        return snappedTopInset() + slots.stream().filter(Slot::wanted).mapToDouble(slot -> slot.high(inside)).sum() + snappedBottomInset();
    }

    private static final class Slot extends StackPane {
        private final Node block;
        private final int leaves;

        Slot(Node block, int leaves) {
            super(block);
            this.block = block;
            this.leaves = leaves;
        }

        boolean wanted() {
            return block.isManaged();
        }

        double high(double width) {
            return Math.ceil(prefHeight(width));
        }
    }
}
