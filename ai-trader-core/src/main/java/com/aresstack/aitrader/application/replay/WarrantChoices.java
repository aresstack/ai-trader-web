package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.finder.ProductRules.Rule;
import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayOffer;
import com.aresstack.aitrader.domain.replay.SeenWarrant;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.random.RandomGenerator;

/**
 * Days on which a rising share has given way and turned up again, with three warrants on it: one keeps every rule of
 * thumb ({@link ProductRules}) for the time it is to be held, the others break one each, and not by a hair. The three are
 * made up from what was known on that day; how long the user wants to stay changes from case to case, so the same
 * remaining life fits once and is too short the next time.
 */
final class WarrantChoices implements CaseFinder {
    /** Trading days one is to be held: two, four and eight weeks. */
    private static final int[] PLANS = {10, 20, 40};
    private static final int APART = 30;
    /** What speaks against the wrong ones; the first two happen most and cost most. */
    private static final List<Rule> FLAWS = List.of(Rule.TERM, Rule.TERM, Rule.TERM, Rule.DELTA, Rule.DELTA, Rule.DELTA, Rule.SPREAD, Rule.SPREAD,
            Rule.VOLATILITY, Rule.VOLATILITY);
    private static final double[] RATIOS = {0.1, 0.2, 0.5, 1};
    private static final int TRIES = 6;

    @Override public ReplayExercise exercise() {
        return ReplayExercise.WARRANT;
    }

    @Override public List<ReplayCase> find(ReplayCourse course, RandomGenerator random) {
        CourseFigures figures = CourseFigures.of(course.bars());
        List<ReplayCase> cases = new ArrayList<>();
        for (int i = ReplayCase.SHORTEST_HISTORY + random.nextInt(APART); i < course.size(); i++) {
            if (!turnedUp(figures, i) || !CaseFinder.sound(exercise(), course, figures, i)) continue;
            Optional<ReplayCase> found = offered(course, figures, i, PLANS[random.nextInt(PLANS.length)], random);
            if (found.isEmpty()) continue;
            cases.add(found.get());
            i += APART;
        }
        return cases;
    }

    /** Whether somebody might want to buy: a rising share that has come back a good bit and closed higher today. */
    private static boolean turnedUp(CourseFigures figures, int i) {
        double line = figures.average(i, 200), drop = 1 - figures.close(i) / figures.highest(i, 60);
        return figures.average(i, 50) > line && figures.close(i) > line * 0.98 && drop > 0.05 && drop < 0.25
                && figures.close(i) > figures.close(i - 1) && figures.closedAt(i) >= 0.5;
    }

    // ---- the warrants

    private Optional<ReplayCase> offered(ReplayCourse course, CourseFigures figures, int moment, int planned, RandomGenerator random) {
        for (int tries = 0; tries < TRIES; tries++) {
            ReplayOffer fitting = fitting(figures, moment, planned, random);
            Rule one = FLAWS.get(random.nextInt(FLAWS.size())), other = one;
            while (other == one) other = FLAWS.get(random.nextInt(FLAWS.size()));
            List<ReplayOffer> drawn = new ArrayList<>(List.of(fitting, flawed(fitting, one, figures, moment, planned, random), flawed(fitting, other, figures, moment, planned, random)));
            if (!asMeant(drawn, List.of(one, other), figures, moment, planned)) continue;
            Collections.shuffle(drawn, new Random(random.nextLong()));
            List<ReplayOffer> named = new ArrayList<>();
            String answer = "";
            for (int i = 0; i < drawn.size(); i++) {
                String id = String.valueOf((char) ('a' + i));
                if (drawn.get(i) == fitting) answer = id;
                named.add(named(drawn.get(i), id));
            }
            return Optional.of(ReplayCase.warrants(course, moment, planned, named, answer));
        }
        return Optional.empty();
    }

    /** Whether the first one keeps every rule and each other one breaks above all the rule it was made to break. */
    private static boolean asMeant(List<ReplayOffer> drawn, List<Rule> flaws, CourseFigures figures, int moment, int planned) {
        List<SeenWarrant> seen = drawn.stream().map(offer -> offer.seen(figures, moment)).toList();
        if (!seen.get(0).broken(planned, seen).isEmpty()) return false;
        for (int i = 0; i < flaws.size(); i++) {
            List<Rule> broken = seen.get(i + 1).broken(planned, seen);
            if (broken.isEmpty() || broken.get(0) != flaws.get(i)) return false;
        }
        return true;
    }

    private static ReplayOffer fitting(CourseFigures figures, int moment, int planned, RandomGenerator random) {
        int weeks = planned / 5, days = 5 * (ProductRules.TERM_PER_HOLDING_TIME * weeks + 1 + random.nextInt(weeks + 1));
        double surcharge = 1.06 + random.nextDouble() * 0.07;
        double strike = ReplayOffer.strike(0.54 + random.nextDouble() * 0.12, surcharge, days, figures, moment);
        ReplayOffer offer = null;
        for (double ratio : RATIOS) {
            offer = new ReplayOffer("a", strike, days, surcharge, 0.008 + random.nextDouble() * 0.008, ratio);
            // As many shares to one warrant as it takes for a price of the usual size.
            if (offer.seen(figures, moment).ask() >= 0.75) break;
        }
        return offer;
    }

    /** Another warrant that is like the fitting one but for a single flaw. */
    private static ReplayOffer flawed(ReplayOffer like, Rule flaw, CourseFigures figures, int moment, int planned, RandomGenerator random) {
        double surcharge = 1.06 + random.nextDouble() * 0.07, spread = 0.008 + random.nextDouble() * 0.008;
        return switch (flaw) {
            case TERM -> {
                int days = planned + 1 + random.nextInt(planned / 2);
                yield new ReplayOffer("b", ReplayOffer.strike(0.54 + random.nextDouble() * 0.12, surcharge, days, figures, moment), days, surcharge, spread, like.ratio());
            }
            case DELTA -> {
                int days = like.days() + 5 * random.nextInt(3);
                yield new ReplayOffer("b", ReplayOffer.strike(0.13 + random.nextDouble() * 0.12, surcharge, days, figures, moment), days, surcharge, spread, like.ratio());
            }
            // The same right from somebody else: only what it costs is different.
            case SPREAD -> new ReplayOffer("b", like.strike(), like.days(), surcharge, 0.06 + random.nextDouble() * 0.05, like.ratio());
            default -> new ReplayOffer("b", like.strike(), like.days(), surcharge * (1.4 + random.nextDouble() * 0.3), spread, like.ratio());
        };
    }

    private static ReplayOffer named(ReplayOffer offer, String id) {
        return new ReplayOffer(id, offer.strike(), offer.days(), offer.surcharge(), offer.spread(), offer.ratio());
    }
}
