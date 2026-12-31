package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * A price worth an alarm, offered so that nobody has to look it up: the last low and high of the chart, the next
 * round mark, five percent either way, what was paid.
 *
 * @param label what the price is, e.g. "Letztes Tief"
 * @param above whether it lies above the price now
 */
public record AlertPreset(String label, BigDecimal price, boolean above) {
    /** So many days on each side have to stay above a low before it counts as one. */
    private static final int AROUND = 3;
    /** Nearer than this share of the price is as good as there already, or as good as the one offered before. */
    private static final double NEAR = 0.004;
    /** A low or high further away says nothing about today. */
    private static final double FAR = 0.3;
    /** A round number further away than this is none the price is heading for. */
    private static final double WITHIN = 0.15;

    /**
     * What to offer around a price, the most telling first on each side.
     *
     * @param now  the price now
     * @param days daily candles of the last months, the oldest first; may be empty
     * @param paid what the user has paid on average, or null
     */
    public static List<AlertPreset> around(BigDecimal now, List<Candle> days, BigDecimal paid) {
        List<AlertPreset> offers = new ArrayList<>();
        if (now == null || now.signum() <= 0) return offers;
        add(offers, now, "Einstand", paid);
        add(offers, now, "Letztes Hoch", turn(days, now, true));
        add(offers, now, "Letztes Tief", turn(days, now, false));
        add(offers, now, "Runde Marke", round(now, true));
        add(offers, now, "Runde Marke", round(now, false));
        add(offers, now, "+5 %", share(now, "1.05"));
        add(offers, now, "−5 %", share(now, "0.95"));
        return List.copyOf(offers);
    }

    private static void add(List<AlertPreset> offers, BigDecimal now, String label, BigDecimal price) {
        if (price == null || price.signum() <= 0) return;
        double way = Math.abs(price.doubleValue() / now.doubleValue() - 1);
        if (way < NEAR || way > FAR) return;
        for (AlertPreset other : offers) {
            if (Math.abs(other.price.subtract(price).doubleValue()) < NEAR * now.doubleValue()) return;
        }
        offers.add(new AlertPreset(label, plain(price), price.compareTo(now) > 0));
    }

    /** The latest day whose high no day around it has passed and that lies above the price; for lows the other way round. */
    private static BigDecimal turn(List<Candle> days, BigDecimal now, boolean high) {
        for (int i = days.size() - 1 - AROUND; i >= AROUND; i--) {
            BigDecimal extreme = extreme(days.get(i), high);
            if (high ? extreme.compareTo(now) <= 0 : extreme.compareTo(now) >= 0) continue;
            boolean turns = true;
            for (int j = i - AROUND; j <= i + AROUND && turns; j++) {
                int beside = extreme(days.get(j), high).compareTo(extreme);
                turns = high ? beside <= 0 : beside >= 0;
            }
            if (turns) return extreme;
        }
        return null;
    }

    private static BigDecimal extreme(Candle day, boolean high) {
        return high ? day.high() : day.low();
    }

    /**
     * The next number people look at: 100 and 110 around 101, 45 and 50 around 48.20, 24,000 and 25,000 around 24,300.
     * The more zeros the better, then a five at the end, then the nearer one.
     */
    public static BigDecimal round(BigDecimal now, boolean up) {
        BigDecimal from = now.multiply(BigDecimal.valueOf(up ? 1 + NEAR : 1 - NEAR));
        BigDecimal to = now.multiply(BigDecimal.valueOf(up ? 1 + WITHIN : 1 - WITHIN));
        for (BigDecimal unit = BigDecimal.ONE.movePointRight(now.precision() - now.scale()); ; unit = unit.movePointLeft(1)) {
            long first = from.divide(unit, 0, up ? RoundingMode.CEILING : RoundingMode.FLOOR).longValue();
            long last = to.divide(unit, 0, up ? RoundingMode.FLOOR : RoundingMode.CEILING).longValue();
            if (up ? first > last : first < last) continue;
            long five = up ? Math.ceilDiv(first, 5) * 5 : Math.floorDiv(first, 5) * 5;
            boolean ends = up ? five <= last : five >= last;
            return unit.multiply(BigDecimal.valueOf(ends && five > 0 ? five : first));
        }
    }

    private static BigDecimal share(BigDecimal now, String factor) {
        return now.multiply(new BigDecimal(factor)).round(new MathContext(4, RoundingMode.HALF_UP));
    }

    /** With two decimals at least, and no more than the price has. */
    private static BigDecimal plain(BigDecimal price) {
        return price.setScale(Math.max(2, Math.min(4, Math.max(0, price.stripTrailingZeros().scale()))), RoundingMode.HALF_UP);
    }
}
