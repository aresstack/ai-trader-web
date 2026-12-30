package demo.ui.fx.ui;

import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;

/**
 * A row that never squeezes or cuts its controls: where the window is too narrow for all of them,
 * whole controls leave the row, in the order they were handed to {@link #givesWay}, and come back
 * in the opposite order when there is room again. Everything else keeps its preferred width.
 *
 * <p>A control that gives way sits in a slot. The row only decides about the slot, so the owner
 * of the control stays free to show or hide the control itself for its own reasons.
 */
public class FitRow extends HBox {
    private final List<Slot> slots = new ArrayList<>();
    private final List<javafx.scene.layout.Region> shrinking = new ArrayList<>();
    private final List<javafx.scene.layout.Region> holding = new ArrayList<>();

    public FitRow(double spacing) {
        super(spacing);
        setMinWidth(0);
    }

    /**
     * Wrap a control that may leave the row; the first one handed over leaves first. The returned
     * slot takes the control's place among the children, of this row or of a box inside it.
     *
     * @param gap the spacing the slot's parent puts next to it, which is saved as well when it leaves
     */
    public Node givesWay(Node content, double gap) {
        Slot slot = new Slot(content, gap);
        slots.add(slot);
        content.managedProperty().addListener((observable, before, managed) -> requestLayout());
        return slot;
    }

    /**
     * A control that may narrow down to nothing instead of leaving, e.g. a long caption. Of several,
     * the first one handed over narrows first; a later one keeps its width as long as there is room.
     */
    public void shrinks(javafx.scene.layout.Region content) {
        shrinking.add(content);
    }

    /**
     * A control that narrows like {@link #shrinks} but only once every control that can leave has
     * left: it is worth more than they are, e.g. the legend of a chart.
     */
    public void shrinksLast(javafx.scene.layout.Region content) {
        shrinking.add(content);
        holding.add(content);
    }

    /** Whether the control is in the row right now; for tests. */
    public boolean shows(Node content) {
        for (Slot slot : slots) {
            if (slot.content == content) return slot.isManaged();
        }
        return content.isManaged();
    }

    @Override protected void layoutChildren() {
        fit();
        super.layoutChildren();
    }

    private void fit() {
        // The width everything would need, from the row as it is plus what is out at the moment.
        double needed = prefWidth(-1);
        for (javafx.scene.layout.Region region : shrinking) {
            if (!region.isManaged()) continue;
            needed -= region.prefWidth(-1);
            // A control narrowed to nothing gave its gap back as well (see below); count as if it had not.
            if (HBox.getMargin(region) != null) needed += getSpacing();
        }
        List<Slot> counted = slots.stream().filter(this::holds).toList();
        for (Slot slot : counted) {
            if (!slot.wanted()) {
                if (slot.isManaged()) needed -= slot.width();
            } else if (!slot.isManaged()) {
                needed += slot.width();
            }
        }
        double available = getWidth();
        // What narrows last keeps its whole width while the others decide whether they stay.
        double held = 0;
        for (javafx.scene.layout.Region region : holding) {
            if (region.isManaged()) held += region.prefWidth(-1);
        }
        for (Slot slot : counted) {
            boolean show = slot.wanted() && needed + held <= available + 0.5;
            if (slot.wanted() && !show) needed -= slot.width();
            if (slot.isManaged() != show) {
                slot.setManaged(show);
                slot.setVisible(show);
            }
        }
        // What is left over goes to the controls that narrow, the last one first.
        double spare = Math.max(0, available - needed);
        for (int k = shrinking.size() - 1; k >= 0; k--) {
            javafx.scene.layout.Region region = shrinking.get(k);
            if (!region.isManaged()) continue;
            // Rounded up: a text that gets a part of a pixel less than it needs is cut.
            double width = k == 0 ? 0 : Math.floor(Math.min(Math.ceil(region.prefWidth(-1)), spare));
            spare -= width;
            if (region.getMinWidth() != width) region.setMinWidth(width);
            // With no room left at all, a later control takes none either: not even the gap beside it.
            boolean gone = k > 0 && width == 0 && needed > available + 0.5;
            if (gone != (HBox.getMargin(region) != null)) {
                HBox.setMargin(region, gone ? new javafx.geometry.Insets(0, -getSpacing(), 0, 0) : null);
            }
        }
    }

    /** A slot in a box that is out of the row itself takes no room, so there is nothing to win by its leaving. */
    private boolean holds(Slot slot) {
        for (Node at = slot.getParent(); at != null; at = at.getParent()) {
            if (at == this) return true;
            if (!at.isManaged()) return false;
        }
        return false;
    }

    private static final class Slot extends StackPane {
        private final Node content;
        private final double gap;

        Slot(Node content, double gap) {
            super(content);
            this.content = content;
            this.gap = gap;
            setMinWidth(USE_PREF_SIZE);
        }

        boolean wanted() {
            return content.isManaged();
        }

        double width() {
            return prefWidth(-1) + gap;
        }
    }
}
