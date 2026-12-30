package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * What a fall is made of, as bars on one scale: so much came from the market, so much from the sector, the rest from
 * the company itself. A fall reaches to the left, a rise to the right; the longest bar is the answer.
 */
final class PartBars extends Region {
    private static final double ROW = 21, BAR = 9, GAP = 8, SIDE = 0.04;
    /** Tiny moves stay tiny: the scale never gets finer than this many percentage points. */
    private static final double FINEST = 1;

    /** @param lost false for a part that is no loss, e.g. a paid dividend; it is drawn without a price colour */
    private record Part(String name, String tooltip, double points, boolean lost) {
    }

    private final Region zero = new Region();
    private final List<Label> names = new ArrayList<>(), values = new ArrayList<>();
    private final List<Region> bars = new ArrayList<>();
    private List<Part> parts = List.of();

    PartBars() {
        getStyleClass().add("part-bars");
        zero.getStyleClass().add("zero");
        setMinWidth(150);
    }

    /** @param adjustment dividend or split within the span; null when there is none */
    void show(PullbackParts found, PriceAdjustment adjustment) {
        List<Part> next = new ArrayList<>();
        if (adjustment != null) next.add(new Part(adjustment.kind().label(), PullbackText.adjustment(adjustment), adjustment.percent(), false));
        if (found != null) {
            next.add(new Part("Markt", found.marketName() + ". Diese Aktie bewegt sich üblicherweise " + factor(found.beta()) + " so stark wie der Markt.", found.market(), true));
            if (found.sector() != null) {
                next.add(new Part("Branche" + (found.sectorName().isEmpty() ? "" : " " + found.sectorName()), "Was vergleichbare Aktien über den Markt hinaus verloren oder gewonnen haben", found.sector(), true));
            }
            next.add(new Part("Firma selbst", "Was sich weder mit dem Markt noch mit der Branche erklären lässt", found.company(), true));
        }
        if (next.equals(parts)) return;
        parts = List.copyOf(next);
        names.clear();
        values.clear();
        bars.clear();
        double most = parts.stream().mapToDouble(part -> Math.abs(part.points())).max().orElse(0);
        for (Part part : parts) {
            Label name = PullbackUi.tip(new Label(part.name()), part.tooltip());
            Label value = new Label(PullbackText.points(part.points()));
            Region bar = new Region();
            bar.getStyleClass().addAll("bar", !part.lost() ? "neutral" : part.points() > 0 ? "up" : "down");
            bar.setVisible(Math.abs(part.points()) >= 0.05);
            if (Math.abs(part.points()) == most) {
                name.getStyleClass().add("main");
                value.getStyleClass().add("main");
            }
            names.add(name);
            values.add(value);
            bars.add(bar);
        }
        getChildren().setAll(bars);
        getChildren().add(zero);
        getChildren().addAll(names);
        getChildren().addAll(values);
        zero.setVisible(!parts.isEmpty());
        requestLayout();
    }

    boolean empty() {
        return parts.isEmpty();
    }

    /** "etwa halb", "etwa 1,3-mal". */
    private static String factor(double beta) {
        if (Math.abs(beta - 1) < 0.1) return "etwa genau";
        return "etwa " + PullbackText.price(beta).replaceFirst(",?0+$", "") + "-mal";
    }

    private static double widest(List<Label> labels) {
        return labels.stream().mapToDouble(label -> Math.ceil(label.prefWidth(-1))).max().orElse(0);
    }

    @Override protected void layoutChildren() {
        if (parts.isEmpty()) return;
        double width = getWidth(), value = widest(values);
        double name = Math.min(widest(names), Math.max(60, (width - value - 2 * GAP) * 0.5));
        double left = name + GAP, room = Math.max(10, width - left - value - GAP);
        double most = Math.max(FINEST, parts.stream().mapToDouble(part -> Math.abs(part.points())).max().orElse(0));
        double lowest = parts.stream().mapToDouble(Part::points).min().orElse(0), highest = parts.stream().mapToDouble(Part::points).max().orElse(0);
        // The zero line leaves each side the room its longest bar needs.
        double toLeft = Math.max(SIDE, -lowest / most), toRight = Math.max(SIDE, highest / most);
        double centre = left + room * toLeft / (toLeft + toRight), unit = room / (toLeft + toRight) / most;
        for (int i = 0; i < parts.size(); i++) {
            double y = i * ROW, points = parts.get(i).points();
            place(names.get(i), 0, y, name);
            double text = Math.ceil(values.get(i).prefWidth(-1));
            place(values.get(i), width - text, y, text);
            double length = Math.max(2, Math.abs(points) * unit);
            bars.get(i).resizeRelocate(snapPositionX(points < 0 ? centre - length : centre), snapPositionY(y + (ROW - BAR) / 2), snapSizeX(length), BAR);
        }
        zero.resizeRelocate(snapPositionX(centre) - 0.5, 1, 1, parts.size() * ROW - 2);
    }

    private void place(Label label, double x, double y, double width) {
        double height = label.prefHeight(-1);
        label.resizeRelocate(snapPositionX(x), snapPositionY(y + (ROW - height) / 2), width, height);
    }

    @Override protected double computePrefHeight(double width) {
        return parts.size() * ROW;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return widest(names) + widest(values) + 2 * GAP + 140;
    }
}
