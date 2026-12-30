package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Verdict;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.shape.ArcTo;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;

import java.util.ArrayList;
import java.util.List;

/**
 * The average price move after a signal beside the one of comparable shares, a pair of bars for every number
 * of trading days, all on one scale. The thin line across the bar's end is the range the move lies in with
 * 95 % certainty: where it reaches down to the other bar's end the difference may be chance. A bar is pale
 * as long as its difference is not measurable.
 *
 * <p>The columns are as wide as the ones of the table below, so its figures stand under their bars.
 */
final class OutcomeBars extends Region {
    private static final double BAR = 14, GAP = 2, ROUND = 3, INSET = 3, CAP = 3;

    private final double column;
    private final Line zero = new Line();
    private List<Outcome> outcomes = List.of();

    OutcomeBars(double column, double height) {
        this.column = column;
        getStyleClass().add("evidence-bars");
        zero.getStyleClass().add("zero");
        zero.setManaged(false);
        setMouseTransparent(true);
        setMinHeight(height);
        setPrefHeight(height);
        setMaxHeight(height);
    }

    void show(List<Outcome> outcomes) {
        this.outcomes = List.copyOf(outcomes);
        requestLayout();
    }

    @Override protected double computePrefWidth(double height) {
        return column * Math.max(1, outcomes.size());
    }

    /** Lowest and highest value of all bars and ranges; the zero line always belongs to it. */
    static double[] range(List<Outcome> outcomes) {
        double low = 0, high = 0;
        for (Outcome outcome : outcomes) {
            if (!outcome.enough()) continue;
            low = Math.min(low, Math.min(Math.min(outcome.mean(), outcome.usualMean()), outcome.usualMean() + outcome.low()));
            high = Math.max(high, Math.max(Math.max(outcome.mean(), outcome.usualMean()), outcome.usualMean() + outcome.high()));
        }
        return new double[]{low, high};
    }

    @Override protected void layoutChildren() {
        double[] range = range(outcomes);
        double height = getHeight() - 2 * INSET;
        double scale = range[1] > range[0] ? height / (range[1] - range[0]) : 0;
        double floor = Math.round(INSET + (range[1] > range[0] ? range[1] * scale : height)) + 0.5;
        List<Node> shapes = new ArrayList<>();
        zero.setStartX(0);
        zero.setEndX(column * outcomes.size());
        zero.setStartY(floor);
        zero.setEndY(floor);
        shapes.add(zero);
        for (int i = 0; i < outcomes.size(); i++) {
            Outcome outcome = outcomes.get(i);
            if (!outcome.enough()) continue;
            double left = Math.round(i * column + (column - 2 * BAR - GAP) / 2);
            Path signal = bar(left, floor, floor - outcome.mean() * scale);
            signal.getStyleClass().add("signal");
            boolean measurable = outcome.verdict() == Verdict.BETTER
                    || outcome.verdict() == Verdict.WORSE;
            if (!measurable) signal.getStyleClass().add("unsure");
            Path usual = bar(left + BAR + GAP, floor, floor - outcome.usualMean() * scale);
            usual.getStyleClass().add("usual");
            double middle = left + BAR / 2;
            double top = floor - (outcome.usualMean() + outcome.high()) * scale;
            double bottom = floor - (outcome.usualMean() + outcome.low()) * scale;
            Path certain = new Path(new MoveTo(middle - CAP, top), new LineTo(middle + CAP, top), new MoveTo(middle, top), new LineTo(middle, bottom),
                    new MoveTo(middle - CAP, bottom), new LineTo(middle + CAP, bottom));
            certain.getStyleClass().add("range");
            shapes.addAll(List.of(signal, usual, certain));
        }
        for (Node shape : shapes) shape.setManaged(false);
        getChildren().setAll(shapes);
    }

    /** Square where it stands on the zero line, round at the other end, upwards or downwards. */
    private static Path bar(double x, double floor, double end) {
        double round = Math.min(ROUND, Math.abs(end - floor));
        boolean up = end < floor;
        double shoulder = up ? end + round : end - round;
        return new Path(new MoveTo(x, floor), new LineTo(x, shoulder), new ArcTo(round, round, 0, x + round, end, false, up),
                new LineTo(x + BAR - round, end), new ArcTo(round, round, 0, x + BAR, shoulder, false, up), new LineTo(x + BAR, floor), new ClosePath());
    }
}
