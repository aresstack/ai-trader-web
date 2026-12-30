package com.aresstack.aitrader.domain.pullback;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Everything known about one fall: what the line of the list says, and what one needs to decide
 * whether it deserves a second look.
 *
 * @param days    daily bars for the chart, oldest first
 * @param trend   where the price stands; null when there is not enough history
 * @param plan    entry zone, stop and what to wait for; null when nothing sensible can be said
 * @param points  arguments for and against, the heaviest first
 * @param notes   what could not be found out, as short sentences
 * @param changes change of the price over each span in percent, as far as the prices reach back
 */
public record PullbackCase(Pullback pullback, List<PullbackDay> days, PullbackTrend trend, PullbackPlan plan, List<PullbackPoint> points,
                           List<String> notes, Map<PullbackSpan, Double> changes, Instant at) {
    public PullbackCase {
        Objects.requireNonNull(pullback, "pullback");
        Objects.requireNonNull(at, "at");
        days = days == null ? List.of() : List.copyOf(days);
        points = points == null ? List.of() : List.copyOf(points);
        notes = notes == null ? List.of() : List.copyOf(notes);
        Map<PullbackSpan, Double> inOrder = new EnumMap<>(PullbackSpan.class);
        if (changes != null) inOrder.putAll(changes);
        changes = Collections.unmodifiableMap(inOrder);
    }

    public PullbackCase(Pullback pullback, List<PullbackDay> days, PullbackTrend trend, PullbackPlan plan, List<PullbackPoint> points,
                        List<String> notes, Instant at) {
        this(pullback, days, trend, plan, points, notes, Map.of(), at);
    }

    public List<PullbackPoint> pros() {
        return points.stream().filter(PullbackPoint::speaksFor).toList();
    }

    public List<PullbackPoint> contras() {
        return points.stream().filter(point -> !point.speaksFor()).toList();
    }

    public PullbackCase with(Pullback changed) {
        return new PullbackCase(changed, days, trend, plan, points, notes, changes, at);
    }
}
