package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.alerts.AlertPreset;
import com.aresstack.aitrader.domain.alerts.AlertText;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A price worth waiting for, offered so that nobody has to look one up: where the value stood at its lowest, the next round mark
 * below, or a step that is more than its usual back and forth.
 *
 * @param label what the price is, e.g. "Jahrestief"
 */
public record WishOffer(String label, BigDecimal price) {
    /** More of them nobody compares. */
    private static final int MOST = 3;
    /** Nearer than this share of the price is as good as there already, or as good as another one. */
    private static final double NEAR = 0.004;
    /** Whoever waits for less than half the price waits for another world. */
    private static final double FAR = 0.5;
    /** The steps to choose from, in percent, and how many usual days a step has to be worth. */
    private static final int[] STEPS = {5, 10, 20, 30};
    private static final double DAYS = 2;

    /** What to wait for below the price of the moment, the nearest first; empty without a price. */
    public static List<WishOffer> below(Watched value) {
        BigDecimal now = value.last().filter(price -> price.signum() > 0).orElse(null);
        if (now == null) return List.of();
        List<WishOffer> offers = new ArrayList<>();
        WatchFigures figures = value.figures();
        // The first ones tell most about the value, so they stay when two say nearly the same.
        if (figures != null) figures.weeks().stream().min(Comparator.naturalOrder()).ifPresent(low -> offer(offers, now, "Vier-Wochen-Tief", low));
        value.year().ifPresent(year -> offer(offers, now, "Jahrestief", year.low()));
        offer(offers, now, "Runde Marke", AlertPreset.round(now, false));
        int step = step(value);
        offer(offers, now, "−" + step + " %", now.multiply(BigDecimal.valueOf(100 - step).movePointLeft(2)).round(new MathContext(4, RoundingMode.HALF_UP)));
        return offers.stream().limit(MOST).sorted(Comparator.comparing(WishOffer::price).reversed()).toList();
    }

    /** Five percent is much for a share and nothing for a warrant. */
    private static int step(Watched value) {
        double usual = value.figures() == null || value.figures().move() == null ? 0 : value.figures().move();
        for (int step : STEPS) if (step >= DAYS * usual) return step;
        return STEPS[STEPS.length - 1];
    }

    private static void offer(List<WishOffer> offers, BigDecimal now, String label, BigDecimal price) {
        double share = price.doubleValue() / now.doubleValue();
        if (share > 1 - NEAR || share < FAR) return;
        for (WishOffer other : offers) if (Math.abs(other.price.subtract(price).doubleValue()) < NEAR * now.doubleValue()) return;
        offers.add(new WishOffer(label, AlertText.rounded(price)));
    }
}
