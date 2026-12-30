package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * What the idea sources say about a share somebody holds already: news, figures, insiders, the world. The rules for positions
 * look at the price alone; whether to keep something is easier to decide with the rest beside it.
 */
final class HoldingVoices {
    /** So many statements are added on each side, the strongest first. */
    static final int MOST = 4;

    private record Voice(IdeaReason reason, double weight) {
    }

    private HoldingVoices() {
    }

    /**
     * @param said what the sources found about the share, whether it would carry an idea or not
     * @param has  what the advice says in its own words already
     */
    static PositionAdvice with(PositionAdvice advice, Collection<Candidate> said, Predicate<IdeaReason> has, Function<String, SourceWeight> weights) {
        List<Voice> up = new ArrayList<>(), down = new ArrayList<>();
        for (Candidate one : said) {
            SourceWeight weight = weights.apply(one.source());
            if (weight.off()) continue;
            boolean rising = one.direction() == IdeaDirection.RISING;
            for (IdeaReason reason : one.reasons()) if (!has.test(reason)) (rising ? up : down).add(new Voice(reason, reason.points() * weight.factor()));
            for (IdeaReason reason : one.objections()) if (!has.test(reason)) (rising ? down : up).add(new Voice(reason, reason.points() * weight.factor()));
        }
        boolean gains = advice.position().needs() == null || advice.position().needs().rising();
        return advice.with(joined(advice.reasons(), strongest(gains ? up : down)), joined(advice.objections(), strongest(gains ? down : up)));
    }

    /** The advice with what the sources said last time, as long as they have not been asked again. */
    static PositionAdvice remembered(PositionAdvice advice, Collection<PositionAdvice> before, Set<String> sources) {
        return before.stream().filter(known -> same(known, advice)).findFirst().map(known -> advice.with(joined(advice.reasons(), of(known.reasons(), sources)),
                joined(advice.objections(), of(known.objections(), sources)))).orElse(advice);
    }

    private static boolean same(PositionAdvice one, PositionAdvice other) {
        return one.position().security().same(other.position().security()) && one.position().product().equals(other.position().product())
                && one.position().depot().equals(other.position().depot());
    }

    private static List<IdeaReason> of(List<IdeaReason> reasons, Set<String> sources) {
        return reasons.stream().filter(reason -> sources.contains(reason.source())).toList();
    }

    private static List<IdeaReason> strongest(List<Voice> voices) {
        return voices.stream().sorted(Comparator.comparingDouble(Voice::weight).reversed()).map(Voice::reason).distinct().limit(MOST).toList();
    }

    private static List<IdeaReason> joined(List<IdeaReason> own, List<IdeaReason> more) {
        return Stream.concat(own.stream(), more.stream()).toList();
    }
}
