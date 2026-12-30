package demo.ui.fx.world;

import com.aresstack.aitrader.domain.world.GeoPoint;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * What stands on the countries themselves: how many events run there, what the index did, or the signs of the industries.
 *
 * <p>Which countries have room for their sign, and which of them for all of its icons, is decided by the zoom alone and
 * not anew with every turn: while the globe turns no sign changes its form. The more important country has the first
 * choice; closer up there is room for the others. A sign under a panel, or behind the rim, is left out until it comes free.
 */
final class GlobeSigns {
    /**
     * @param code  ISO code of the country it stands on
     * @param text  a few characters; empty for icons alone
     * @param icons paths of its icons, the most important first; where there is little room only the first one is shown
     * @param look  style class that gives it its colours: count, up, down, flat or icons
     */
    record Sign(String code, String text, List<String> icons, String look) {
        static Sign count(String code, int count) {
            return new Sign(code, String.valueOf(count), List.of(), "count");
        }
    }

    private static final double ICON = 13;
    /** So far apart two signs stand at least. */
    private static final double GAP = 4;

    private enum Form { NONE, SMALL, WHOLE }

    /** The sign of one country with its label on the globe. */
    private static final class Mark {
        private final Label label = new Label();
        private final double latitude, longitude;
        private final double[] direction;
        private Sign sign;
        private Form form = Form.NONE;
        private double small, whole, height;

        private Mark(double[] anchor) {
            latitude = anchor[0];
            longitude = anchor[1];
            direction = GlobeGeometry.direction(latitude, longitude);
            label.getStyleClass().add("globe-badge");
            label.setManaged(false);
            label.setVisible(false);
        }

        private boolean wear(Sign wanted) {
            if (wanted.equals(sign)) return false;
            if (sign != null) label.getStyleClass().remove(sign.look());
            label.getStyleClass().add(wanted.look());
            label.setText(wanted.text());
            if (sign == null || !wanted.icons().equals(sign.icons())) {
                HBox icons = new HBox(3);
                for (String icon : wanted.icons()) icons.getChildren().add(Icons.of(icon, ICON));
                label.setGraphic(wanted.icons().isEmpty() ? null : icons);
            }
            sign = wanted;
            return true;
        }

        /** Shows all of its icons or only the first. */
        private void all(boolean wanted) {
            if (!(label.getGraphic() instanceof HBox icons)) return;
            for (int icon = 1; icon < icons.getChildren().size(); icon++) {
                Node child = icons.getChildren().get(icon);
                child.setVisible(wanted);
                child.setManaged(wanted);
            }
        }

        private void measure() {
            label.applyCss();
            all(true);
            whole = label.prefWidth(-1);
            all(false);
            small = label.prefWidth(-1);
            height = label.prefHeight(-1);
        }

        private double width() {
            return form == Form.WHOLE ? whole : small;
        }
    }

    private final Pane layer;
    private final WorldShapes shapes;
    /** By country, the most important first. */
    private final Map<String, Mark> marks = new HashMap<>();
    private List<Mark> order = List.of();
    private double fittedFor = Double.NaN;

    GlobeSigns(Pane layer, WorldShapes shapes) {
        this.layer = layer;
        this.shapes = shapes;
    }

    /**
     * Shows these signs, the most important first. A country that keeps its sign keeps its label and its place; only what
     * differs is touched, so nothing disappears for a moment.
     *
     * @return whether anything changed, so the signs have to be placed anew
     */
    boolean show(List<Sign> signs) {
        List<Mark> next = new ArrayList<>();
        Map<String, Mark> kept = new HashMap<>();
        boolean changed = false;
        for (Sign sign : signs) {
            if (kept.containsKey(sign.code())) continue;
            Mark mark = marks.get(sign.code());
            if (mark == null) {
                WorldShapes.Country country = shapes.byKey(sign.code()).orElse(null);
                if (country == null) continue;
                mark = new Mark(country.anchor());
                layer.getChildren().add(mark.label);
                changed = true;
            }
            changed |= mark.wear(sign);
            kept.put(sign.code(), mark);
            next.add(mark);
        }
        for (Map.Entry<String, Mark> entry : marks.entrySet()) {
            if (kept.containsKey(entry.getKey())) continue;
            layer.getChildren().remove(entry.getValue().label);
            changed = true;
        }
        changed |= !next.equals(order);
        marks.clear();
        marks.putAll(kept);
        order = next;
        if (changed) fittedFor = Double.NaN;
        return changed;
    }

    /**
     * Puts the signs where their countries are at this moment.
     *
     * @param pixelsPerDegree at the middle of the globe; decides which signs there is room for
     * @param restyled        a sign got another style or text since the last time
     * @param screen          where a direction from the middle of the earth is on the screen; null behind the rim
     * @param taken           what is taken already, as {minX, minY, width, height}; the signs placed are added
     */
    void place(double pixelsPerDegree, boolean restyled, UnaryOperator<double[]> screen, List<double[]> taken) {
        if (restyled || fittedFor != pixelsPerDegree) fit(pixelsPerDegree, restyled || Double.isNaN(fittedFor));
        for (Mark mark : order) {
            double[] point = mark.form == Form.NONE ? null : screen.apply(mark.direction);
            if (point == null) {
                mark.label.setVisible(false);
                continue;
            }
            double width = mark.width(), height = mark.height;
            double x = point[0] - width / 2, y = point[1] - height / 2;
            // A sign under a panel would be read as part of the panel; towards the rim the signs come closer together.
            boolean free = taken.stream().noneMatch(box -> x + width > box[0] && box[0] + box[2] > x && y + height > box[1] && box[1] + box[3] > y);
            mark.label.setVisible(free);
            if (!free) continue;
            taken.add(new double[] {x, y, width, height});
            mark.label.resizeRelocate(x, y, width, height);
        }
    }

    /** Gives every country the largest form there is room for, the more important ones first; first a small one for as many as possible. */
    private void fit(double pixelsPerDegree, boolean measure) {
        fittedFor = pixelsPerDegree;
        for (Mark mark : order) {
            if (measure) mark.measure();
            mark.form = Form.NONE;
        }
        for (Mark mark : order) if (free(mark, mark.small, pixelsPerDegree)) mark.form = Form.SMALL;
        for (Mark mark : order) {
            if (mark.form == Form.SMALL && mark.whole > mark.small && free(mark, mark.whole, pixelsPerDegree)) mark.form = Form.WHOLE;
            mark.all(mark.form == Form.WHOLE);
        }
    }

    /** Whether a sign of this width covers none of those that have a form already, seen from straight above. */
    private boolean free(Mark mark, double width, double pixelsPerDegree) {
        for (Mark other : order) {
            if (other == mark || other.form == Form.NONE) continue;
            double across = Math.abs(GeoPoint.normalizeLongitude(mark.longitude - other.longitude))
                    * Math.cos(Math.toRadians((mark.latitude + other.latitude) / 2)) * pixelsPerDegree;
            double down = Math.abs(mark.latitude - other.latitude) * pixelsPerDegree;
            if (across < (width + other.width()) / 2 + GAP && down < (mark.height + other.height) / 2 + GAP) return false;
        }
        return true;
    }

    // ── For tests ───────────────────────────────────────────────

    /** The signs asked for, the most important first. */
    List<Sign> shown() {
        return order.stream().map(mark -> mark.sign).toList();
    }

    /** How many icons of a country's sign are to be seen; 0 when there is no room for it. */
    int icons(String code) {
        Mark mark = marks.get(code);
        return mark == null || mark.form == Form.NONE ? 0 : mark.form == Form.WHOLE ? mark.sign.icons().size() : Math.min(1, mark.sign.icons().size());
    }
}
