package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.finder.ProductRules.Rule;

import java.util.List;
import java.util.Objects;

/**
 * What became of one of the offered warrants.
 *
 * @param broken   the rules of thumb it breaks, the one that weighs most first; empty for the one that fits
 * @param percents what was left of the amount when it was sold at the close of each day, the day asked about first, in
 *                 percent after fees and spread
 */
public record OfferCourse(String id, List<Rule> broken, List<Double> percents) {
    public OfferCourse {
        Objects.requireNonNull(id, "id");
        broken = List.copyOf(broken);
        percents = List.copyOf(percents);
    }

    /** What was left on the last day. */
    public double percent() {
        return percents.get(percents.size() - 1);
    }

    /** The courses of all warrants of a case. */
    static List<OfferCourse> of(ReplayCase given, CourseFigures figures, ReplayCosts costs) {
        List<SeenWarrant> offered = given.offers().stream().map(offer -> offer.seen(figures, given.moment())).toList();
        return given.offers().stream().map(offer -> new OfferCourse(offer.id(), offer.seen(figures, given.moment()).broken(given.end() - given.moment(), offered),
                offer.percents(figures, given.moment(), given.end(), costs))).toList();
    }
}
