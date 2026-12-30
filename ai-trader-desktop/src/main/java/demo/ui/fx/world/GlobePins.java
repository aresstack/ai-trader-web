package demo.ui.fx.world;

import com.aresstack.aitrader.domain.world.GeoPoint;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Circle;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Named spots on the globe that are no country, such as the strait somebody speaks of: a ring with the name beside it. They
 * are placed before everything else, because they are what is being looked for.
 */
final class GlobePins {
    record Pin(String name, GeoPoint at) {
    }

    private static final double RING = 6;

    private static final class Mark {
        private final Pin pin;
        private final double[] direction;
        private final Circle ring = new Circle(RING);
        private final Label name = new Label();

        private Mark(Pin pin) {
            this.pin = pin;
            direction = GlobeGeometry.direction(pin.at().latitude(), pin.at().longitude());
            ring.getStyleClass().add("globe-pin");
            ring.setManaged(false);
            ring.setVisible(false);
            name.setText(pin.name());
            name.getStyleClass().addAll("globe-label", "pin");
            name.setManaged(false);
            name.setVisible(false);
        }
    }

    private final Pane layer;
    private List<Mark> marks = List.of();

    GlobePins(Pane layer) {
        this.layer = layer;
    }

    /** @return whether anything changed, so they have to be placed anew */
    boolean show(List<Pin> wanted) {
        if (wanted.equals(shown())) return false;
        for (Mark mark : marks) layer.getChildren().removeAll(mark.ring, mark.name);
        List<Mark> next = new ArrayList<>();
        for (Pin pin : wanted) {
            Mark mark = new Mark(pin);
            layer.getChildren().addAll(mark.ring, mark.name);
            next.add(mark);
        }
        marks = next;
        return true;
    }

    /**
     * @param screen where a direction from the middle of the earth is on the screen; null behind the rim
     * @param taken  what is taken already, as {minX, minY, width, height}; ring and name are added
     */
    void place(UnaryOperator<double[]> screen, double width, double height, List<double[]> taken) {
        for (Mark mark : marks) {
            double[] point = screen.apply(mark.direction);
            mark.ring.setVisible(point != null);
            mark.name.setVisible(false);
            if (point == null) continue;
            mark.ring.setCenterX(point[0]);
            mark.ring.setCenterY(point[1]);
            mark.name.applyCss();
            double nameWidth = mark.name.prefWidth(-1), nameHeight = mark.name.prefHeight(-1);
            double[] place = GlobeGeometry.labelPlace(point[0], point[1], nameWidth, nameHeight, width, height, taken);
            taken.add(new double[] {point[0] - RING, point[1] - RING, 2 * RING, 2 * RING});
            if (place == null) continue;
            taken.add(place);
            mark.name.setVisible(true);
            mark.name.resizeRelocate(place[0], place[1], nameWidth, nameHeight);
        }
    }

    List<Pin> shown() {
        return marks.stream().map(mark -> mark.pin).toList();
    }
}
