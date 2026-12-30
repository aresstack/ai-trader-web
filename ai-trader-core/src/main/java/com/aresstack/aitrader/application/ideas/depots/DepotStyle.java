package com.aresstack.aitrader.application.ideas.depots;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import com.aresstack.aitrader.domain.ideas.TradeIdea;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What an advisor buys. All of them see the same ideas; each only buys what speaks to its own field, and of several the one that
 * does so most. An idea it has put forward itself it buys in any case.
 *
 * @param field    where a reason has to come from so that this advisor buys at all
 * @param weights  how much a reason or an objection of an origin counts for this advisor; what is missing counts little
 * @param measured whether a rule that has proven itself on old prices is a reason of its own
 * @param habit    what the advisor buys, in its own words
 */
record DepotStyle(String advisor, Set<ReasonOrigin> field, Map<ReasonOrigin, Double> weights, boolean measured, String habit) {
    private static final double LITTLE = 0.2;
    /** Points of a rule with a measured advantage that chance does not explain. */
    private static final int PROVEN = 30;

    private static final List<DepotStyle> ALL = List.of(
            new DepotStyle(Advisor.POLITICS, EnumSet.of(ReasonOrigin.NEWS, ReasonOrigin.SECTOR), Map.of(ReasonOrigin.NEWS, 1.5, ReasonOrigin.SECTOR, 1.0, ReasonOrigin.COMPANY, 0.4),
                    false, "Ich kaufe, wo Nachrichten, Politik oder die ganze Branche Rückenwind geben."),
            new DepotStyle(Advisor.TRADE, EnumSet.of(ReasonOrigin.CHART), Map.of(ReasonOrigin.CHART, 1.0, ReasonOrigin.SECTOR, 0.5),
                    false, "Ich kaufe, was im Chart überzeugt."),
            new DepotStyle(Advisor.RESEARCH, EnumSet.of(ReasonOrigin.COMPANY), Map.of(ReasonOrigin.COMPANY, 1.5, ReasonOrigin.SECTOR, 0.4),
                    true, "Ich kaufe, wo die Zahlen der Firma stimmen oder eine Regel sich an alten Kursen bewährt hat."));

    /** The three who invest, in the order of the staff. */
    static List<DepotStyle> all() {
        return ALL;
    }

    static Optional<DepotStyle> of(String advisor) {
        return ALL.stream().filter(style -> style.advisor().equals(advisor)).findFirst();
    }

    /** Why this advisor buys the idea: the reason that weighs most for it; empty when it does not buy. */
    Optional<IdeaReason> why(TradeIdea idea) {
        boolean own = idea.author().equals(advisor);
        Optional<IdeaReason> best = idea.reasons().stream().filter(reason -> own || field.contains(reason.origin())).max(Comparator.comparingDouble(this::counts));
        Optional<IdeaReason> proven = proven(idea);
        if (best.isEmpty() || proven.isEmpty()) return best.isPresent() ? best : proven;
        return counts(best.get()) >= proven.get().points() ? best : proven;
    }

    private Optional<IdeaReason> proven(TradeIdea idea) {
        TrackRecord record = idea.record();
        if (!measured || record == null || !record.proven()) return Optional.empty();
        return Optional.of(new IdeaReason(idea.leadSource(), ReasonOrigin.CHART, "Dieselbe Regel brachte an alten Kursen in " + IdeaText.number(record.cases(), 0)
                + " Fällen im Mittel " + IdeaText.percent(record.mean()) + " nach Kosten.", "Gemessen an Tageskursen", PROVEN));
    }

    /** How much an idea appeals to this advisor. Each further reason of the same origin counts half of the one before. */
    double points(TradeIdea idea) {
        double sum = proven(idea).map(reason -> (double) reason.points()).orElse(0.0);
        for (List<IdeaReason> same : idea.reasonsByOrigin().values()) {
            double part = 1;
            for (IdeaReason reason : same.stream().sorted(Comparator.comparingInt(IdeaReason::points).reversed()).toList()) {
                sum += counts(reason) * part;
                part /= 2;
            }
        }
        for (IdeaReason objection : idea.objections()) sum -= counts(objection);
        return sum;
    }

    private double counts(IdeaReason reason) {
        return reason.points() * weights.getOrDefault(reason.origin(), LITTLE);
    }
}
