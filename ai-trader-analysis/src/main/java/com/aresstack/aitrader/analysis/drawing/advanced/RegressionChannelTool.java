package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.AttributeOption;
import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.analytics.RegressionChannel;

import java.util.List;
import java.util.Optional;

/**
 * Linear regression channel over the closes between two points in time. The channel encloses
 * every close; the attribute {@code width=2sigma} narrows it to two standard deviations.
 * {@code extend=right} projects the channel to the right edge.
 */
public final class RegressionChannelTool implements DrawingTool {
    public static final String ID = "regression-channel";

    @Override public String id() { return ID; }

    @Override public String label() { return "Linearer Regressionskanal"; }

    @Override public String group() { return AdvancedDrawingTools.ANALYSIS; }

    @Override public String icon() { return "M3 14 L21 4 M3 20 L21 10 M3 17 L21 7 M7 15 H7.01 M12 10 H12.01 M17 11 H17.01"; }

    @Override public int anchorCount() { return 2; }

    @Override public boolean extendable() { return true; }

    /** Narrows the channel to two standard deviations. */
    public static final AttributeOption TWO_SIGMA = new AttributeOption("width", "2sigma", "Kanalbreite 2 Standardabweichungen");

    @Override public List<AttributeOption> options() { return List.of(TWO_SIGMA); }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Optional<RegressionChannel> fit = channel(drawing, projection);
        if (fit.isEmpty()) {
            Point a = Pixels.anchor(drawing, 0, projection);
            Point b = Pixels.anchor(drawing, 1, projection);
            return List.of(new Line(a.x(), a.y(), b.x(), b.y(), true));
        }
        RegressionChannel channel = fit.get();
        RegressionChannel.Width width = width(drawing);
        double from = channel.fromX();
        double to = drawing.attribute("extend").isEmpty() ? channel.toX()
                : Math.max(channel.toX(), projection.indexOfX(projection.right()));
        double x1 = projection.xOfIndex(from);
        double x2 = projection.xOfIndex(to);
        Line middle = new Line(x1, projection.y(channel.valueAt(from)), x2, projection.y(channel.valueAt(to)));
        Line upper = new Line(x1, projection.y(channel.upperAt(from, width)), x2, projection.y(channel.upperAt(to, width)));
        Line lower = new Line(x1, projection.y(channel.lowerAt(from, width)), x2, projection.y(channel.lowerAt(to, width)));
        DrawingShape.Area inside = new DrawingShape.Area(List.of(new Point(upper.x1(), upper.y1()),
                new Point(upper.x2(), upper.y2()), new Point(lower.x2(), lower.y2()), new Point(lower.x1(), lower.y1())));
        return List.of(inside, upper, lower, middle);
    }

    /** Handles sit on the regression line at the first and last candle used for the fit. */
    @Override public List<Point> handles(Drawing drawing, ChartProjection projection) {
        Optional<RegressionChannel> fit = channel(drawing, projection);
        if (fit.isEmpty()) return DrawingTool.super.handles(drawing, projection);
        RegressionChannel channel = fit.get();
        boolean ordered = projection.index(drawing.anchor(0).time()) <= projection.index(drawing.anchor(1).time());
        Point start = new Point(projection.xOfIndex(channel.fromX()), projection.y(channel.valueAt(channel.fromX())));
        Point end = new Point(projection.xOfIndex(channel.toX()), projection.y(channel.valueAt(channel.toX())));
        return ordered ? List.of(start, end) : List.of(end, start);
    }

    /** Only the time of an anchor matters; its price follows the regression line. */
    @Override public Drawing moveAnchor(Drawing drawing, int anchor, double x, double y, ChartProjection projection) {
        ChartPoint moved = projection.point(x, y);
        Drawing result = drawing.withAnchor(anchor, moved);
        return channel(result, projection)
                .map(channel -> result.withAnchor(anchor, moved.withPrice(channel.valueAt(Math.round(projection.index(moved.time()))))))
                .orElse(result);
    }

    /** The fitted channel over the candles between both anchors. */
    public static Optional<RegressionChannel> channel(Drawing drawing, ChartProjection projection) {
        int count = projection.candleCount();
        if (count < 2) return Optional.empty();
        int a = (int) Math.round(projection.index(drawing.anchor(0).time()));
        int b = (int) Math.round(projection.index(drawing.anchor(1).time()));
        if (Math.max(a, b) < 0 || Math.min(a, b) >= count) return Optional.empty();
        return RegressionChannel.fit(a, b, count, i -> projection.candle(i).close().doubleValue());
    }

    static RegressionChannel.Width width(Drawing drawing) {
        return TWO_SIGMA.isOn(drawing)
                ? RegressionChannel.Width.TWO_SIGMA : RegressionChannel.Width.MAX_DEVIATION;
    }
}
