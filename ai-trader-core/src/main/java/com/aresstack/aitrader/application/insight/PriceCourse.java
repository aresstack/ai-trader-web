package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Hypothesis.Direction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What the price of a security did since a hypothesis was worded: from the last close on or before that day to the newest
 * one. It looks back at observed prices; it forecasts nothing and proves no cause.
 *
 * @param currency as the source names it; may be empty
 * @param points   the close it is measured from and every one after it, oldest first
 * @param late     the closes begin only after that day, so it is measured from the first there is
 */
public record PriceCourse(Hypothesis.Security security, String currency, List<Point> points, boolean late) {
    /** The closes of so many days before the start are needed as well, so that a weekend and holidays do not hide it. */
    public static final int BEFORE = 12;

    /** One trading day. */
    public record Point(LocalDate day, BigDecimal close) {
    }

    public PriceCourse {
        points = List.copyOf(points);
        if (points.size() < 2) throw new IllegalArgumentException("Ein Verlauf braucht zwei Tage.");
        currency = currency == null ? "" : currency;
    }

    /** @param closes oldest first; empty when there is no close after the day yet */
    public static Optional<PriceCourse> since(LocalDate day, Hypothesis.Security security, String currency, List<Point> closes) {
        int start = -1;
        for (int index = 0; index < closes.size() && !closes.get(index).day().isAfter(day); index++) start = index;
        boolean late = start < 0;
        List<Point> points = closes.subList(Math.max(0, start), closes.size());
        if (points.size() < 2 || points.getFirst().close().signum() <= 0) return Optional.empty();
        return Optional.of(new PriceCourse(security, currency, points, late));
    }

    public Point start() {
        return points.getFirst();
    }

    public Point end() {
        return points.getLast();
    }

    /** Trading days since the start. */
    public int sessions() {
        return points.size() - 1;
    }

    /** The change up to a day of the course, in percent. */
    public double change(Point at) {
        return (at.close().doubleValue() / start().close().doubleValue() - 1) * 100;
    }

    public double change() {
        return change(end());
    }

    /** The furthest the price stood on the wrong side of its start, in percent of it and without a sign; 0 when it never did. */
    public double against(Direction direction) {
        double worst = 0;
        for (Point point : points) worst = Math.max(worst, direction == Direction.RISING ? -change(point) : direction == Direction.FALLING ? change(point) : 0);
        return worst;
    }

    /** Whether the price went the way the hypothesis expects; empty when it expects none, and when the price stands where it began. */
    public Optional<Boolean> asExpected(Direction direction) {
        double change = change();
        return direction == Direction.OPEN || change == 0 ? Optional.empty() : Optional.of(direction == Direction.RISING == change > 0);
    }
}
