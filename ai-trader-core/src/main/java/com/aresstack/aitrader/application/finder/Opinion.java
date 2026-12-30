package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * What somebody thinks a share will do, as far as they said it. Everything left open follows what they usually trade
 * and what the price usually does, so half a sentence is enough: "it rises", or "it rises by 10 % in three months".
 * An {@link Expectation} comes of it as soon as the price is known.
 *
 * @param target  {@code null} for a move the price often makes until then
 * @param days    calendar days until the target; 0 for the usual holding time
 * @param stop    {@code null} for half the usual move on the other side, {@link Level#NONE} for no stop
 * @param stake   {@code null} for the one in "Mein Handel"
 * @param maxLoss {@code null} for the one in "Mein Handel"
 */
public record Opinion(View view, Level target, int days, Level stop, Money stake, Money maxLoss) {
    /**
     * A price, or a distance from the present price in percent; exactly one of the two is there.
     */
    public record Level(BigDecimal price, BigDecimal percent) {
        /** No level at all. */
        public static final Level NONE = new Level(null, null);

        public static Level at(BigDecimal price) {
            return new Level(Objects.requireNonNull(price, "price"), null);
        }

        /** @param percent e.g. 10 for a price a tenth higher */
        public static Level away(BigDecimal percent) {
            return new Level(null, Objects.requireNonNull(percent, "percent"));
        }

        /** The price it means now; {@code null} for {@link #NONE}. */
        public BigDecimal from(BigDecimal now) {
            if (percent == null) return price;
            BigDecimal level = now.multiply(BigDecimal.ONE.add(percent.movePointLeft(2)));
            return level.setScale(level.compareTo(BigDecimal.TEN) < 0 ? 4 : 2, RoundingMode.HALF_UP);
        }

        private Level mirrored() {
            return percent == null ? null : away(percent.negate());
        }
    }

    public Opinion {
        Objects.requireNonNull(view, "view");
        if (days < 0) throw new IllegalArgumentException("Der Tag muss in der Zukunft liegen.");
        if (Level.NONE.equals(target)) target = null;
    }

    /** Nothing is said but the direction. */
    public static Opinion usual(View view) {
        return new Opinion(view, null, 0, null, null, null);
    }

    /** Every part of it is said. */
    public static Opinion of(Expectation expectation) {
        return new Opinion(expectation.view(), Level.at(expectation.target()), expectation.days(),
                expectation.stop() == null ? Level.NONE : Level.at(expectation.stop()), expectation.stake(), expectation.maxLoss());
    }

    /** The other direction: distances change sides, prices that no longer fit are open again. */
    public Opinion withView(View other) {
        if (other == view) return this;
        boolean mirror = other != View.SIDEWAYS && view != View.SIDEWAYS;
        Level aim = mirror && target != null ? target.mirrored() : null;
        Level limit = Level.NONE.equals(stop) ? stop : stop != null && mirror ? stop.mirrored() : null;
        return new Opinion(other, aim, days, limit, stake, maxLoss);
    }

    /**
     * Aims at a level. Where it lies says whether the share rises or falls; the present price itself means that nothing
     * much happens.
     */
    public Opinion aimingAt(Level level, BigDecimal now) {
        int side = level.from(now).compareTo(now);
        Opinion turned = withView(side > 0 ? View.RISES : side < 0 ? View.FALLS : View.SIDEWAYS);
        return new Opinion(turned.view(), side == 0 ? null : level, days, turned.stop(), stake, maxLoss);
    }

    /** Aims at what the price often reaches until then. */
    public Opinion aimingUsually() {
        return new Opinion(view, null, days, stop, stake, maxLoss);
    }

    public Opinion withDays(int other) {
        return new Opinion(view, target, other, stop, stake, maxLoss);
    }

    /** @param other {@code null} for the usual one, {@link Level#NONE} for none */
    public Opinion withStop(Level other) {
        return new Opinion(view, target, days, other, stake, maxLoss);
    }

    /** Every price in another currency; empty when one cannot be converted. Distances stay what they are. */
    public Optional<Opinion> converted(UnaryOperator<BigDecimal> rate) {
        Level aim = target, limit = stop;
        if (aim != null && aim.price() != null) {
            BigDecimal price = rate.apply(aim.price());
            if (price == null) return Optional.empty();
            aim = Level.at(price);
        }
        if (limit != null && limit.price() != null) {
            BigDecimal price = rate.apply(limit.price());
            if (price == null) return Optional.empty();
            limit = Level.at(price);
        }
        return Optional.of(new Opinion(view, aim, days, limit, stake, maxLoss));
    }

    /**
     * The whole expectation at a price. Unless every part of it was said, a level the price has passed in the meantime
     * counts as left open.
     *
     * @param now              present price of the underlying
     * @param annualVolatility as a fraction, e.g. 0.3; zero or less when unknown
     */
    public Expectation at(TraderProfile profile, BigDecimal now, double annualVolatility) {
        Optional<Expectation> said = exact();
        if (said.isPresent()) return said.get();
        Expectation usual = UsualExpectation.of(profile, now, annualVolatility, view, days == 0 ? UsualExpectation.days(profile.horizon()) : days);
        BigDecimal aim = view == View.SIDEWAYS || target == null || !beyond(target.from(now), now, true) ? usual.target() : target.from(now);
        BigDecimal limit = stop == null || stop.from(now) != null && !beyond(stop.from(now), now, false) ? usual.stop() : stop.from(now);
        return new Expectation(view, aim, usual.days(), stake == null ? usual.stake() : stake, maxLoss == null ? stake == null ? usual.maxLoss() : null : maxLoss, limit);
    }

    /** Whether a level lies on the side of the present price where the target, or else the stop, belongs. */
    private boolean beyond(BigDecimal level, BigDecimal now, boolean ahead) {
        int side = level.compareTo(now);
        return level.signum() > 0 && (view == View.FALLS == ahead ? side < 0 : side > 0);
    }

    /** What was said when nothing was left open; empty otherwise. */
    public Optional<Expectation> exact() {
        boolean whole = target != null && target.price() != null && days > 0 && stop != null && stop.percent() == null && stake != null;
        return whole ? Optional.of(new Expectation(view, target.price(), days, stake, maxLoss, stop.price())) : Optional.empty();
    }
}
