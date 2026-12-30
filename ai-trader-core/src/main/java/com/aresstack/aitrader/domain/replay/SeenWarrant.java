package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.finder.ProductRules.Rule;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One of the warrants a case offers, as an issuer's list shows it on the day asked about: everything a buyer can know.
 *
 * @param id          "a", "b" or "c", also the id of the answer
 * @param strike      converted like all prices, so that 100 is the price of the share on this day
 * @param days        trading days it still has
 * @param bid         what the issuer pays for one, in euros
 * @param ask         what one costs, in euros
 * @param delta       how much of a move of the share it follows, 0 to 1
 * @param omega       by how many percent it moves with one percent of the share
 * @param fluctuation the fluctuation its price is reckoned with, in percent a year
 */
public record SeenWarrant(String id, double strike, int days, double bid, double ask, double delta, double omega, double fluctuation) {
    /** "A", as the list, the picture and the advisor call it. */
    public String name() {
        return id.toUpperCase(Locale.ROOT);
    }

    public int weeks() {
        return ReplayWords.weeks(days);
    }

    /** What buying and selling at once costs, in percent of the price. */
    public double spread() {
        return (ask - bid) / ask * 100;
    }

    /**
     * The rules of thumb it breaks, the one that weighs most first; the limits are those of {@link ProductRules}.
     *
     * @param planned trading days it is to be held
     * @param offered all warrants of the list, this one among them: they tell what fluctuation usually costs
     */
    public List<Rule> broken(int planned, List<SeenWarrant> offered) {
        List<Rule> broken = new ArrayList<>();
        double usual = offered.stream().mapToDouble(SeenWarrant::fluctuation).sorted().skip(offered.size() / 2).findFirst().orElse(fluctuation);
        if (days < ProductRules.TERM_PER_HOLDING_TIME * planned) broken.add(Rule.TERM);
        if (delta < ProductRules.LOWEST_DELTA - 0.005 || delta > ProductRules.HIGHEST_DELTA + 0.005) broken.add(Rule.DELTA);
        if (fluctuation > usual * ProductRules.DEAREST_VOLATILITY) broken.add(Rule.VOLATILITY);
        if (spread() / 100 > ProductRules.WIDEST_SPREAD + 1e-9) broken.add(Rule.SPREAD);
        if (ask < ProductRules.LOWEST_PRICE.doubleValue()) broken.add(Rule.PRICE);
        return broken;
    }
}
