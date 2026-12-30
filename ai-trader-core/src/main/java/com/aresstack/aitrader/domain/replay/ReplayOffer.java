package com.aresstack.aitrader.domain.replay;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A warrant a case offers, a right to buy the share at its strike. Nobody issued it: like those of {@link ReplayWarrant}
 * its prices come from the model of Black and Scholes and the fluctuation of the candles up to the day in question. The
 * user sees a {@link SeenWarrant} of it and, once the case is over, an {@link OfferCourse}.
 *
 * @param id        "a", "b" or "c", also the id of the answer
 * @param strike    converted like all prices, so that 100 is the price of the share on the day asked about
 * @param days      trading days it has on that day
 * @param surcharge how many times as much fluctuation as there was its issuer reckons with
 * @param spread    between buying and selling price, as a share of the value; rounding to whole cents comes on top
 * @param ratio     how many shares one warrant stands for
 */
public record ReplayOffer(String id, double strike, int days, double surcharge, double spread, double ratio) {
    public ReplayOffer {
        Objects.requireNonNull(id, "id");
        if (!(strike > 0) || days <= 0 || !(surcharge > 0) || spread < 0 || spread >= 1 || !(ratio > 0)) throw new IllegalArgumentException("No such warrant: " + id);
    }

    /**
     * The whole strike at which a warrant follows the share by about {@code delta} on this day.
     *
     * @param surcharge as that of the warrant
     */
    public static double strike(double delta, double surcharge, int days, CourseFigures figures, int moment) {
        double fluctuation = surcharge * ReplayWarrant.fluctuation(figures, moment), low = 20, high = 500;
        while (high - low > 0.1) {
            double middle = (low + high) / 2;
            if (ReplayWarrant.delta(100, middle, fluctuation, days) > delta) low = middle;
            else high = middle;
        }
        return Math.round(low);
    }

    /** What a list shows of it on the day asked about. */
    public SeenWarrant seen(CourseFigures figures, int moment) {
        double fluctuation = surcharge * ReplayWarrant.fluctuation(figures, moment), value = value(100, fluctuation, days);
        return new SeenWarrant(id, strike, days, bid(value), ask(value), ReplayWarrant.delta(100, strike, fluctuation, days),
                ReplayWarrant.omega(100, strike, fluctuation, days), fluctuation * 100);
    }

    /**
     * What was left of the amount when it was sold at the close of each day, the day asked about first, in percent after
     * fees. What its issuer charges beyond the usual fluctuation has shrunk to one half by the last day: somebody
     * who asks too much rarely pays as much when he buys it back.
     */
    List<Double> percents(CourseFigures figures, int moment, int end, ReplayCosts costs) {
        double factor = 100 / figures.close(moment), beyond = surcharge - ReplayWarrant.SURCHARGE;
        double paid = ask(value(100, surcharge * ReplayWarrant.fluctuation(figures, moment), days));
        List<Double> percents = new ArrayList<>(end - moment + 1);
        for (int i = moment; i <= end; i++) {
            double charged = surcharge - beyond / 2 * (i - moment) / (end - moment);
            double bid = bid(value(figures.close(i) * factor, charged * ReplayWarrant.fluctuation(figures, i), days - (i - moment)));
            // One that is worth nothing any more is not sold, so there is no second fee either.
            percents.add(bid <= 0 ? -100 : Math.max(-100, costs.result(paid, bid)));
        }
        return percents;
    }

    private double value(double share, double fluctuation, int left) {
        return ReplayWarrant.value(share, strike, fluctuation, left) * ratio;
    }

    private double ask(double value) {
        return Math.max(1, Math.ceil(value * (1 + spread / 2) * 100 - 1e-6)) / 100;
    }

    private double bid(double value) {
        return Math.max(0, Math.floor(value * (1 - spread / 2) * 100 + 1e-6)) / 100;
    }
}
