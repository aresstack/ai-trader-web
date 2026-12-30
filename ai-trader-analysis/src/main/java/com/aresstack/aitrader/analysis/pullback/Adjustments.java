package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.pullback.PullbackCompanies.ExDividend;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;

import java.util.List;

/** Finds the part of a fall that nobody lost: a split within it, or a dividend that was paid out. */
final class Adjustments {
    /** Share of the dividend the opening must have been lower; otherwise the prices are already corrected for it. */
    private static final double VISIBLE = 0.5;

    private Adjustments() {
    }

    /** The larger one of what lies within the fall; null without any. */
    static PriceAdjustment of(PriceBars bars, Fall fall, List<ExDividend> dividends, String currency) {
        PriceAdjustment split = split(bars, fall);
        return split != null ? split : dividend(bars, fall, dividends, currency);
    }

    private static PriceAdjustment split(PriceBars bars, Fall fall) {
        for (PriceBars.Split split : bars.splits()) {
            if (split.index() <= fall.from() || split.index() > fall.to() || split.ratio() <= 1) continue;
            return new PriceAdjustment(PriceAdjustment.Kind.SPLIT, bars.day(split.index()), fall.raw() - fall.percent(), ratio(split.ratio()), false);
        }
        return null;
    }

    private static PriceAdjustment dividend(PriceBars bars, Fall fall, List<ExDividend> dividends, String currency) {
        double paid = 0;
        ExDividend largest = null;
        int at = -1;
        for (ExDividend dividend : dividends) {
            if (!dividend.currency().isBlank() && !currency.isBlank() && !dividend.currency().equalsIgnoreCase(currency)) continue;
            int day = bars.at(dividend.day());
            // The ex day itself has to be a trading day of the span.
            if (day <= fall.from() || day > fall.to() || !bars.day(day).equals(dividend.day())) continue;
            if (bars.close(day - 1) - bars.open(day) < dividend.amount() * VISIBLE) continue;
            paid += dividend.amount();
            if (largest == null || dividend.amount() > largest.amount()) {
                largest = dividend;
                at = day;
            }
        }
        if (largest == null) return null;
        double percent = -paid / bars.close(fall.from()) * 100;
        return new PriceAdjustment(PriceAdjustment.Kind.DIVIDEND, bars.day(at), percent, PullbackText.price(paid, currency) + " je Aktie", true);
    }

    /** "4 : 1", "3 : 2". */
    static String ratio(double ratio) {
        return ratio == 1.5 ? "3 : 2" : Math.round(ratio) + " : 1";
    }
}
