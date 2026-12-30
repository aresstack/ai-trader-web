package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Invented daily prices of a whole market, as unruly as real ones: calm and wild times, shares that
 * follow the market more or less and move on their own as well. No past price says anything about the
 * next one, so whatever a signal seems to be worth here is chance, unless an effect is planted.
 */
final class InventedMarket {
    private final long seed;
    private final Situation.Market home;
    private final List<LocalDate> sessions = new ArrayList<>();
    private final double[] moves;
    private final double[] wildness;
    /** What a share gains on top on each of the ten days after losing at least 5 % in one. */
    private final double planted;

    InventedMarket(long seed, Situation.Market home, int days, double planted) {
        this.seed = seed;
        this.home = home;
        this.planted = planted;
        Random random = new Random(seed);
        LocalDate day = LocalDate.of(2016, 1, 4);
        while (sessions.size() < days) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) sessions.add(day);
            day = day.plusDays(1);
        }
        moves = new double[days];
        wildness = new double[days];
        double variance = 1e-4;
        for (int i = 0; i < days; i++) {
            wildness[i] = Math.sqrt(variance);
            double shock = wildness[i] * random.nextGaussian();
            moves[i] = 0.0004 + shock;
            variance = 2e-6 + 0.09 * shock * shock + 0.89 * variance;
        }
    }

    List<DailyBar> bars(int number) {
        Random random = new Random(seed * 1000 + number);
        double follows = 0.5 + 1.1 * random.nextDouble();
        double own = 0.008 + 0.017 * random.nextDouble();
        double restless = 1;
        double close = 20 + 200 * random.nextDouble();
        int rebound = 0;
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < moves.length; i++) {
            restless = 1 + 0.98 * (restless - 1) + 0.05 * random.nextGaussian();
            double scale = own * Math.max(0.4, Math.min(3, restless));
            double overnight = follows * moves[i] * 0.3 + scale * 0.5 * jumpy(random);
            double during = follows * moves[i] * 0.7 + scale * 0.85 * jumpy(random) + (rebound > 0 ? planted : 0);
            double open = close * Math.exp(overnight);
            double next = open * Math.exp(during);
            double range = 0.6 * scale + 0.4 * follows * wildness[i];
            double high = Math.max(open, next) * (1 + range * Math.abs(random.nextGaussian()));
            double low = Math.min(open, next) * (1 - Math.min(0.5, range * Math.abs(random.nextGaussian())));
            double volume = 1e6 * Math.exp(0.35 * random.nextGaussian() + 12 * Math.abs(overnight + during));
            bars.add(new DailyBar(sessions.get(i), price(open), price(high), price(low), price(next), BigDecimal.valueOf((long) volume)));
            rebound = next / close - 1 <= -0.05 ? 10 : rebound - 1;
            close = next;
        }
        return bars;
    }

    PriceHistory share(int number) {
        return PriceHistory.of("DEMO-" + home.id() + number, "Beispiel " + number, home, bars(number), LocalDate.MAX, List.of());
    }

    /** Large moves more often than the normal distribution has them, with a spread of one. */
    private static double jumpy(Random random) {
        double sum = 0;
        for (int k = 0; k < 5; k++) {
            double value = random.nextGaussian();
            sum += value * value;
        }
        return random.nextGaussian() / Math.sqrt(sum / 5) * Math.sqrt(3.0 / 5);
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }
}
