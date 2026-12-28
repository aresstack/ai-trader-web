package com.aresstack.aitrader.analysis.pattern;

import com.aresstack.aitrader.analysis.pattern.PatternMatch.Line;
import com.aresstack.aitrader.analysis.pattern.PatternMatch.LineRole;
import com.aresstack.aitrader.analysis.pattern.PatternMatch.Point;
import com.aresstack.aitrader.analysis.pattern.PatternMatch.Status;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Automatic trend detection. The trend is read from swing points the classic way: higher highs
 * and higher lows are an uptrend, lower highs and lower lows a downtrend, anything else is no
 * trend. A phase starts at the close that confirms the swing completing that picture. It ends
 * when the next swing no longer fits, or at once with a close below the last swing low of an
 * uptrend (above the last swing high of a downtrend).
 *
 * <p>Each phase is one match with a channel: the regression line of the closes over the phase
 * and two parallels through the farthest high and low. The running phase is
 * {@link Status#FORMING} and its channel reaches to the last candle; an ended phase is
 * {@link Status#EXPIRED} with the candle that ended it.
 */
public final class TrendChannels implements PatternDetector {
    private static final Set<PatternKind> KINDS = EnumSet.of(PatternKind.AUTO_TREND);

    @Override public Set<PatternKind> kinds() {
        return KINDS;
    }

    @Override public List<PatternMatch> detect(PatternSeries series, Set<PatternKind> wanted, PatternSettings settings) {
        List<PatternMatch> matches = new ArrayList<>();
        if (!wanted.contains(PatternKind.AUTO_TREND)) return matches;
        int size = series.size();
        List<SwingPoints.Swing> events = Pivots.events(series, Math.max(1, settings.trendStrength()));
        List<SwingPoints.Swing> pivots = new ArrayList<>();
        int direction = 0;
        int start = -1;
        int known = -1;
        int next = 0;
        // The swing whose break ends the running trend: the last swing low of an uptrend, the last swing high of a downtrend.
        double guard = Double.NaN;
        for (int i = 0; i < size; i++) {
            while (next < events.size() && events.get(next).confirmedIndex() == i) {
                SwingPoints.Swing event = events.get(next++);
                if (!Pivots.accept(pivots, event)) continue;
                int n = pivots.size();
                if (n < 4) continue;
                SwingPoints.Swing a = pivots.get(n - 1), b = pivots.get(n - 2), c = pivots.get(n - 3), d = pivots.get(n - 4);
                // A swing must beat the one before by a tenth of the last leg; less is a range, not a trend.
                double margin = 0.1 * Math.abs(a.price() - b.price());
                double stepA = a.price() - c.price();
                double stepB = b.price() - d.price();
                int now = stepA > margin && stepB > margin ? 1 : stepA < -margin && stepB < -margin ? -1 : 0;
                double level = (a.high() == (now < 0) ? a : b).price();
                // A swing confirmed after price already closed beyond that level starts no trend.
                if (now != 0 && series.valid(i) && (now > 0 ? series.close(i) < level : series.close(i) > level)) now = 0;
                if (now != 0) guard = level;
                if (now == direction) continue;
                if (direction != 0) matches.add(phase(series, direction, start, i, known, false));
                direction = now;
                start = d.index();
                known = i;
            }
            // A close beyond that swing breaks the trend at once, without waiting for the next swing.
            if (direction != 0 && series.valid(i) && i > known
                    && (direction > 0 ? series.close(i) < guard : series.close(i) > guard)) {
                matches.add(phase(series, direction, start, i, known, false));
                direction = 0;
            }
        }
        if (direction != 0) matches.add(phase(series, direction, start, size - 1, known, true));
        return matches;
    }

    private static PatternMatch phase(PatternSeries series, int direction, int start, int end, int known, boolean running) {
        // Least squares over the closes of the phase.
        double sumX = 0, sumY = 0, sumXY = 0, sumXX = 0;
        int count = 0;
        for (int i = start; i <= end; i++) {
            if (!series.valid(i)) continue;
            double x = i - start;
            double y = series.close(i);
            sumX += x;
            sumY += y;
            sumXY += x * y;
            sumXX += x * x;
            count++;
        }
        double denominator = count * sumXX - sumX * sumX;
        double slope = count < 2 || denominator == 0 ? 0 : (count * sumXY - sumX * sumY) / denominator;
        double intercept = count == 0 ? 0 : (sumY - slope * sumX) / count;
        double above = 0, below = 0;
        for (int i = start; i <= end; i++) {
            if (!series.valid(i)) continue;
            double middle = intercept + slope * (i - start);
            above = Math.max(above, series.high(i) - middle);
            below = Math.max(below, middle - series.low(i));
        }
        double first = intercept;
        double last = intercept + slope * (end - start);
        List<Line> lines = List.of(new Line(start, first + above, end, last + above, LineRole.BOUNDARY),
                new Line(start, first, end, last, LineRole.MIDDLE),
                new Line(start, first - below, end, last - below, LineRole.BOUNDARY));
        return new PatternMatch(PatternKind.AUTO_TREND, direction > 0 ? PatternDirection.BULLISH : PatternDirection.BEARISH,
                start, end, known, running ? Status.FORMING : Status.EXPIRED, running ? -1 : end, List.<Point>of(), lines,
                direction > 0 ? "Aufwärtstrend" : "Abwärtstrend");
    }
}
