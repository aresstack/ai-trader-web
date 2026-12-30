package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.RefusedIdea;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.TrackRecord;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * An idea of the last days, looked at with what is known today: news that came in since, figures that are due, a rule that was measured on
 * more prices. The book keeps it as it was written; the list says what holds now, and an idea the rules would no longer propose leaves it.
 */
final class StandingIdea {
    private StandingIdea() {
    }

    /**
     * @param idea  as it was last shown, or as the book has it
     * @param found everything the sources say about the security in this run
     * @param early whether it came up on a fraction of the cases that are measured by now; then its rule has to find it again, and nothing of
     *              what was said at that time counts
     * @return the idea as it reads today, or why it is none any more
     */
    static IdeaSelection.Decision today(TradeIdea idea, List<Candidate> found, IdeaStock stock, IdeaSelection.Context context, boolean early) {
        String leading = idea.leadSource();
        SourceWeight weight = context.weights().apply(leading);
        if (weight.off()) return no(idea, "Quelle abgeschaltet", context.sourceName().apply(leading) + ": " + weight.why());
        List<Candidate> now = found.stream().filter(one -> one.direction() == idea.direction() && one.role() != Candidate.Role.WATCH).toList();
        Candidate again = now.stream().filter(one -> one.role() == Candidate.Role.LEAD && one.source().equals(leading)).findFirst().orElse(null);
        if (again == null && early) return no(idea, "Hat sich nicht bestätigt", "An mehr Kursen gemessen findet die Regel die Aktie nicht mehr");
        Set<String> speaking = new HashSet<>(now.stream().map(Candidate::source).toList());
        List<Candidate> parts = new ArrayList<>();
        parts.add(again != null ? lead(idea, again.reasons(), again.objections(), again.dates(), again.record())
                : lead(idea, of(idea.reasons(), leading), speaking.contains(leading) ? List.of() : of(idea.objections(), leading), List.of(), idea.record()));
        for (Candidate one : now) if (one != again) parts.add(support(idea, one.source(), one.reasons(), one.objections(), one.dates()));
        // A source with nothing to say today said something true then; it may also just not have read its news yet after a start.
        if (!early) {
            for (String source : sources(idea)) {
                if (!source.equals(leading) && !speaking.contains(source)) parts.add(support(idea, source, of(idea.reasons(), source), of(idea.objections(), source), List.of()));
            }
        }
        IdeaSelection.Decision today = IdeaSelection.stands(IdeaSelection.drafts(parts).getFirst(), stock, context.over(idea.horizon()));
        return today.idea() == null ? IdeaSelection.Decision.no(today.refused().of(idea), null) : IdeaSelection.Decision.yes(idea.saying(today.idea()));
    }

    private static IdeaSelection.Decision no(TradeIdea idea, String rule, String reason) {
        return IdeaSelection.Decision.no(new RefusedIdea(idea.security(), rule, reason, idea.sources(), idea.id()), null);
    }

    /** Everybody who said something about it, without what the selection adds by itself. */
    private static Set<String> sources(TradeIdea idea) {
        Set<String> all = new LinkedHashSet<>();
        Stream.concat(idea.reasons().stream(), idea.objections().stream()).map(IdeaReason::source).filter(source -> !IdeaSelection.OWN_WORDS.contains(source)).forEach(all::add);
        return all;
    }

    private static List<IdeaReason> of(List<IdeaReason> reasons, String source) {
        return reasons.stream().filter(reason -> reason.source().equals(source)).toList();
    }

    private static Candidate lead(TradeIdea idea, List<IdeaReason> reasons, List<IdeaReason> objections, List<IdeaDate> dates, TrackRecord record) {
        return new Candidate(idea.leadSource(), idea.security(), idea.direction(), Candidate.Role.LEAD, idea.horizon(), idea.levels(), idea.lapses(),
                reasons.isEmpty() ? idea.reasons().subList(0, 1) : reasons, objections, dates, record, null);
    }

    private static Candidate support(TradeIdea idea, String source, List<IdeaReason> reasons, List<IdeaReason> objections, List<IdeaDate> dates) {
        return new Candidate(source, idea.security(), idea.direction(), Candidate.Role.SUPPORT, idea.horizon(), null, "", reasons, objections, dates, null, null);
    }
}
