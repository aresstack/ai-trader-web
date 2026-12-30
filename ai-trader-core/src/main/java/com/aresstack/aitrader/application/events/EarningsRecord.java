package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.time.Instant;
import java.util.List;
import java.util.OptionalDouble;

/**
 * The last reports of one company and what usually follows them.
 *
 * @param reports newest first, at most {@link ReportReactions#MOST}
 * @param gap     why reports or moves are missing, in words for the user; empty when nothing is
 */
public record EarningsRecord(EventSubject subject, List<PastReport> reports, String gap, Instant readAt) {
    /** With fewer reports an average would be an anecdote. */
    static final int USUAL_MINIMUM = 3;

    public EarningsRecord {
        reports = reports == null ? List.of() : List.copyOf(reports);
        gap = gap == null ? "" : gap;
    }

    private List<Double> moves() {
        return reports.stream().map(PastReport::reaction).filter(OptionalDouble::isPresent).map(OptionalDouble::getAsDouble).toList();
    }

    /** The size of move to reckon with, whichever way: the middle one of the last reports, so that one crash does not decide. */
    public OptionalDouble usual() {
        List<Double> sizes = moves().stream().map(Math::abs).sorted().toList();
        if (sizes.size() < USUAL_MINIMUM) return OptionalDouble.empty();
        int middle = sizes.size() / 2;
        return OptionalDouble.of(sizes.size() % 2 == 1 ? sizes.get(middle) : (sizes.get(middle - 1) + sizes.get(middle)) / 2);
    }

    /** The largest move of the last reports, with its sign. */
    public OptionalDouble largest() {
        return moves().stream().max(java.util.Comparator.comparingDouble(Math::abs)).map(OptionalDouble::of).orElse(OptionalDouble.empty());
    }

    public OptionalDouble last() {
        return reports.isEmpty() ? OptionalDouble.empty() : reports.get(0).reaction();
    }

    /**
     * The part of the day at which the company reports, when its last reports leave no doubt: at least three with a known
     * time and at most one of them at another one. {@link MarketPhase#UNKNOWN} otherwise.
     */
    public MarketPhase usualPhase() {
        List<MarketPhase> phases = reports.stream().map(PastReport::phase).filter(phase -> phase != MarketPhase.UNKNOWN).toList();
        for (MarketPhase phase : MarketPhase.values()) {
            long same = phases.stream().filter(phase::equals).count();
            if (same >= USUAL_MINIMUM && phases.size() - same <= 1) return phase;
        }
        return MarketPhase.UNKNOWN;
    }

    public long rises() {
        return moves().stream().filter(percent -> percent > 0).count();
    }

    public long beats() {
        return reports.stream().filter(report -> report.surprise() == ReportReactions.Surprise.BETTER).count();
    }

    private long judged() {
        return reports.stream().filter(report -> report.surprise() != ReportReactions.Surprise.UNKNOWN).count();
    }

    /**
     * What to expect: "Der Kurs bewegt sich nach Zahlen meist um 6 %, zuletzt um −9 %. Nach 5 der letzten 8
     * Berichte ging es aufwärts." Empty when too few reports are known.
     */
    public String sentence() {
        if (usual().isEmpty()) return "";
        int count = moves().size();
        StringBuilder text = new StringBuilder("Der Kurs bewegt sich nach Zahlen meist um ").append(BriefingText.percent(usual().getAsDouble()));
        last().ifPresent(percent -> text.append(", zuletzt um ").append(BriefingText.signed(percent)));
        text.append(". Nach ").append(rises()).append(" der letzten ").append(count).append(" Berichte ging es aufwärts.");
        if (judged() >= USUAL_MINIMUM) text.append(" Die Erwartung wurde ").append(beats()).append(" von ").append(judged()).append(" Mal übertroffen.");
        return text.toString();
    }

    /** The same for a narrow place: "üblich ±6 %, zuletzt −9 %"; empty when too few reports are known. */
    public String shortText() {
        if (usual().isEmpty()) return "";
        return "üblich ±" + BriefingText.percent(usual().getAsDouble()) + (last().isEmpty() ? "" : ", zuletzt " + BriefingText.signed(last().getAsDouble()));
    }
}
