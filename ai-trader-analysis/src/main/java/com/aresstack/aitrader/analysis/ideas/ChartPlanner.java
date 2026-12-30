package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaPlanner;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.PriceLevels;

import java.util.Optional;

/**
 * Stop and target from the course alone: the stop beyond the last low, but never closer than the price moves on an
 * ordinary day nor further than the holding time justifies; the target at an earlier high worth the risk, or at a
 * multiple of the risk where no such high is in the way.
 */
public final class ChartPlanner implements IdeaPlanner {
    /** Without an earlier high the target is this many times the risk away. */
    private static final double FREE = 2.5;
    private static final double MOST = 4;

    /** @param limit day of the low or high behind the stop, or -1 when the usual movement decided */
    record Reach(double stop, double target, int limit, int goal) {
    }

    @Override public Optional<Plan> plan(IdeaStock stock, IdeaDirection direction, Horizon horizon) {
        Course course = Course.of(stock);
        int last = course.last();
        Reach reach = reach(course, last, direction, horizon);
        if (reach == null) return Optional.empty();
        double price = course.close[last];
        String currency = stock.security().currency();
        boolean rising = direction == IdeaDirection.RISING;
        String mark = IdeaText.price(reach.stop(), currency);
        String lapses = "Schließt die Aktie " + (rising ? "unter " : "über ") + mark + ", "
                + (reach.limit() < 0 ? "bewegt sie sich stärker als üblich gegen die Idee."
                : "ist das " + (rising ? "Tief" : "Hoch") + " vom " + IdeaText.day(course.day(reach.limit()), course.day(last)) + " gebrochen.");
        return Optional.of(new Plan(PriceLevels.of(price, reach.stop(), reach.target()), lapses));
    }

    /** Stop and target as they could be set at the close of a day; {@code null} when the history is too short. */
    static Reach reach(Course course, int index, IdeaDirection direction, Horizon horizon) {
        int swing = switch (horizon) {
            case DAYS -> 8;
            case WEEKS -> 20;
            case MONTHS -> 45;
        };
        double least = horizon == Horizon.DAYS ? 1 : horizon == Horizon.WEEKS ? 1.5 : 2;
        double most = horizon == Horizon.DAYS ? 2 : horizon == Horizon.WEEKS ? 3 : 4.5;
        double range = index < 0 ? Double.NaN : course.atr[index];
        if (index < swing || !(range > 0)) return null;
        boolean rising = direction == IdeaDirection.RISING;
        double price = course.close[index];
        int limit = rising ? course.lowest(index - swing + 1, index) : course.highest(index - swing + 1, index);
        double distance = rising ? price - (course.low[limit] - 0.25 * range) : course.high[limit] + 0.25 * range - price;
        if (distance < least * range || distance > most * range) {
            distance = Math.max(least * range, Math.min(most * range, distance));
            limit = -1;
        }
        double stop = rising ? price - distance : price + distance;
        if (stop <= 0) return null;
        int goal = goal(course, index, rising, distance);
        double target = goal < 0 ? free(price, rising, distance) : rising ? course.high[goal] : course.low[goal];
        return target <= 0 ? null : new Reach(stop, target, limit, goal);
    }

    /** The nearest earlier high (for falling prices low) that is worth a risk of {@code distance}; -1 when there is none. */
    static int goal(Course course, int index, boolean rising, double distance) {
        double price = course.close[index];
        for (int span : new int[] {40, 120, 250}) {
            if (index < span) break;
            int goal = rising ? course.highest(index - span + 1, index) : course.lowest(index - span + 1, index);
            double ratio = (rising ? course.high[goal] - price : price - course.low[goal]) / distance;
            if (ratio >= 2 && ratio <= MOST) return goal;
        }
        return -1;
    }

    /** The target where no earlier high is worth the risk. */
    static double free(double price, boolean rising, double distance) {
        return rising ? price + FREE * distance : price - FREE * distance;
    }
}
