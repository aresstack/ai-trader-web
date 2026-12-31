package demo.ui.fx.world;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.world.WorldCountries;
import javafx.scene.Group;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Circle;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Where a company sells and where it buys: arcs over the globe from its home, the wider the more of its business goes that
 * way, each ending in a point with the country's name and part. What it buys comes along a dashed line.
 *
 * <p>The arcs are drawn flat over the scene and placed for every turn like the names of the cities. Only what lies behind
 * the globe is left out, so the way over the rim stays in sight.
 */
final class GlobeArcs {
    /**
     * A company on the globe.
     *
     * @param name what stands at its home
     * @param home ISO code of the country it is at home in
     */
    record Company(String name, String home, List<Way> ways) {
        static final Company NONE = new Company("", "", List.of());

        /** The share with the countries it is known to sell to and to buy from, the largest first. */
        static Company of(com.aresstack.aitrader.application.impact.Company share, List<Exposure> exposures, WorldCountries countries) {
            List<Way> ways = new ArrayList<>();
            String atHome = "";
            for (Exposure exposure : exposures) {
                String part = exposure.percent() == null ? "" : BriefingText.percent(exposure.percent());
                if (exposure.country().equals(share.home())) {
                    if (!exposure.supply() && !part.isEmpty()) atHome = " · " + countries.brief(share.home()) + " " + part;
                    continue;
                }
                if (ways.size() == MOST) break;
                ways.add(new Way(exposure.country(), countries.brief(exposure.country()) + (exposure.supply() ? ": Einkauf" : "") + (part.isEmpty() ? "" : " " + part),
                        exposure.percent() == null ? 0 : exposure.percent() / 100, exposure.supply()));
            }
            return new Company(share.name() + atHome, share.home(), ways);
        }

        /** Every country it has to do with, its home first. */
        Set<String> countries() {
            Set<String> codes = new LinkedHashSet<>();
            if (!home.isEmpty()) codes.add(home);
            ways.forEach(way -> codes.add(way.country()));
            return codes;
        }
    }

    /**
     * A country it does business with.
     *
     * @param country ISO code
     * @param text    what stands at the end of the arc
     * @param part    how much of the whole, from 0 to 1; 0 when only the link is known
     * @param bought  it buys there; otherwise it sells there
     */
    record Way(String country, String text, double part, boolean bought) {
    }

    /** More arcs than this would hide the globe they lie on. */
    private static final int MOST = 10;
    private static final int POINTS = 49;
    private static final double END = 3.5, HOME = 5;
    /** The height of an arc per radian it spans, and how far it bows aside: what is sold one way, what is bought the other. */
    private static final double RISE = 0.17, ASIDE = 0.07;

    /** One arc with its end. */
    private static final class Mark {
        private final double[][] points;
        private final double[] direction;
        private final Path glow = new Path(), line = new Path();
        private final Circle end = new Circle(END);
        private final Label text = new Label();

        private Mark(Way way, double[] from, double[] to) {
            double angle = Math.toRadians(GlobeGeometry.angle(from, to));
            points = GlobeGeometry.arc(from, to, POINTS, Math.max(0.02, angle * RISE), way.bought() ? -angle * ASIDE : angle * ASIDE);
            direction = to;
            double width = 1.4 + 3.6 * Math.sqrt(Math.max(0, Math.min(1, way.part())));
            line.setStrokeWidth(width);
            glow.setStrokeWidth(width + 5);
            line.getStyleClass().add("globe-arc");
            glow.getStyleClass().add("globe-arc-glow");
            end.getStyleClass().add("globe-arc-end");
            text.setText(way.text());
            text.getStyleClass().addAll("globe-label", "arc");
            if (way.bought()) for (var part : List.of(line, glow, end, text)) part.getStyleClass().add("bought");
            text.setManaged(false);
            text.setVisible(false);
        }
    }

    private final Pane layer;
    private final WorldShapes shapes;
    /** Below everything else that lies over the globe, so no name is crossed out. */
    private final Group lines = new Group();
    private final Circle house = new Circle(HOME);
    private final Label name = new Label();
    private Company shown = Company.NONE;
    private double[] home;
    private List<Mark> marks = List.of();

    GlobeArcs(Pane layer, WorldShapes shapes) {
        this.layer = layer;
        this.shapes = shapes;
        lines.setManaged(false);
        layer.getChildren().add(lines);
        house.getStyleClass().add("globe-pin");
        house.setVisible(false);
        name.getStyleClass().addAll("globe-label", "pin");
        name.setManaged(false);
        name.setVisible(false);
    }

    /** @return whether anything changed, so they have to be placed anew */
    boolean show(Company company) {
        if (company.equals(shown)) return false;
        shown = company;
        for (Mark mark : marks) layer.getChildren().remove(mark.text);
        layer.getChildren().remove(name);
        lines.getChildren().clear();
        home = direction(company.home());
        List<Mark> next = new ArrayList<>();
        // The wide arcs are drawn first, so that a thin one crossing them stays in sight.
        List<Way> ways = company.ways().stream().sorted(Comparator.comparingDouble(Way::part).reversed()).toList();
        for (Way way : ways) {
            double[] to = direction(way.country());
            if (home == null || to == null || GlobeGeometry.angle(home, to) < 0.5) continue;
            Mark mark = new Mark(way, home, to);
            lines.getChildren().addAll(mark.glow, mark.line, mark.end);
            next.add(mark);
        }
        if (home != null) {
            name.setText(company.name());
            lines.getChildren().add(house);
            layer.getChildren().add(name);
        }
        next.forEach(mark -> layer.getChildren().add(mark.text));
        marks = next;
        return true;
    }

    /** The middle of a country; that of the euro area lies where the globe turns to for it. */
    private double[] direction(String code) {
        double[] middle = GlobeView.middle(shapes, code);
        return middle == null ? null : GlobeGeometry.direction(middle[0], middle[1]);
    }

    Company shown() {
        return shown;
    }

    /**
     * @param screen where a point given in radii of the globe is on the screen; null while the globe hides it
     * @param taken  what is taken already, as {minX, minY, width, height}; the names are added
     */
    void place(UnaryOperator<double[]> screen, double width, double height, List<double[]> taken) {
        for (Mark mark : marks) {
            List<PathElement> way = new ArrayList<>(POINTS);
            boolean drawing = false;
            for (double[] point : mark.points) {
                double[] at = screen.apply(point);
                if (at != null) way.add(drawing ? new LineTo(at[0], at[1]) : new MoveTo(at[0], at[1]));
                drawing = at != null;
            }
            mark.line.getElements().setAll(way);
            mark.glow.getElements().setAll(way);
        }
        double[] at = home == null ? null : screen.apply(home);
        house.setVisible(at != null);
        name.setVisible(false);
        if (at != null) {
            house.setCenterX(at[0]);
            house.setCenterY(at[1]);
            write(name, at, width, height, taken);
        }
        for (Mark mark : marks) {
            double[] end = screen.apply(mark.direction);
            mark.end.setVisible(end != null);
            mark.text.setVisible(false);
            if (end == null) continue;
            mark.end.setCenterX(end[0]);
            mark.end.setCenterY(end[1]);
            write(mark.text, end, width, height, taken);
        }
    }

    /** Puts a name beside a point, far enough from it that the number standing on the country itself stays free. */
    private static void write(Label text, double[] at, double width, double height, List<double[]> taken) {
        text.applyCss();
        double wide = text.prefWidth(-1), high = text.prefHeight(-1);
        double[][] places = {{at[0] + 13, at[1] - high / 2}, {at[0] - 13 - wide, at[1] - high / 2}, {at[0] - wide / 2, at[1] - high - 9}, {at[0] - wide / 2, at[1] + 9}};
        for (double[] place : places) {
            double x = place[0], y = place[1];
            if (x < 0 || y < 0 || x + wide > width || y + high > height) continue;
            if (taken.stream().anyMatch(box -> x + wide > box[0] && box[0] + box[2] > x && y + high > box[1] && box[1] + box[3] > y)) continue;
            taken.add(new double[] {x, y, wide, high});
            text.setVisible(true);
            text.resizeRelocate(x, y, wide, high);
            return;
        }
    }

    // ── For tests ───────────────────────────────────────────────

    /** The names at the ends that are to be seen right now. */
    List<String> named() {
        return marks.stream().filter(mark -> mark.text.isVisible()).map(mark -> mark.text.getText()).toList();
    }

    /** How many of the arcs are to be seen at least in part. */
    long drawn() {
        return marks.stream().filter(mark -> mark.line.getElements().size() > 1).count();
    }
}
