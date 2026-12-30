package com.aresstack.aitrader.domain.replay;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * What the cases played so far say about the player: how often and how well, next to somebody who
 * decides by chance and somebody who always buys, and one strength and one weakness in a sentence.
 *
 * @param cases       how many cases were played
 * @param right       share of right decisions, 0 to 1
 * @param chanceRight the same for decisions by chance
 * @param trades      how many of the cases ended with money won, lost or left alone; the means below are theirs
 * @param mean        mean result in percent per case, cases left alone count as 0
 * @param chance      the same for decisions by chance
 * @param always      the same for somebody who buys every time and holds to the end
 * @param alwaysRight share of the cases in which that made money
 * @param risk        mean result as a multiple of what was risked, over the cases with a purchase; NaN without one
 * @param warrants    what the chosen warrants made; empty while none was chosen
 * @param strength    what the player does well; empty while the cases do not say
 * @param weakness    what costs the player most; empty likewise
 * @param practise    the series that trains the weakness; empty without one
 */
public record ReplayBalance(int cases, double right, double chanceRight, int trades, double mean, double chance, double always,
                            double alwaysRight, double risk, Optional<Warrants> warrants, Optional<String> strength, Optional<String> weakness,
                            Optional<ReplayExercise> practise) {
    /** Habits are those of so many latest cases, or somebody who has learned something would hear of old mistakes for months. */
    static final int LATELY = 100;

    /**
     * Mean results in percent of the cases in which a warrant was chosen. They move many times as much as shares, so they
     * are not mixed with those.
     *
     * @param mean          the user's
     * @param fitting       those of the ones that kept the rules
     * @param chance        what blind choice would have made
     * @param halved        share of the cases, 0 to 1, that cost the user more than half of the amount
     * @param fittingHalved the same with the ones that kept the rules
     */
    public record Warrants(int cases, double mean, double fitting, double chance, double halved, double fittingHalved) {
    }

    public static ReplayBalance of(List<ReplayRecord> records) {
        List<ReplayRecord> trades = records.stream().filter(record -> record.exercise().trades()).toList();
        List<ReplayRecord> chosen = records.stream().filter(record -> record.exercise().play() == ReplayExercise.Play.PICK).toList();
        List<ReplayHabits> habits = ReplayHabits.of(records.subList(Math.max(0, records.size() - LATELY), records.size()));
        Optional<ReplayHabits> strength = ReplayHabits.strength(habits), weakness = ReplayHabits.weakness(habits);
        return new ReplayBalance(records.size(), share(records, record -> record.result().right()), mean(records, record -> record.result().chanceRight()),
                trades.size(), mean(trades, record -> record.result().percent()), mean(trades, record -> record.result().chance()),
                mean(trades, record -> record.result().held()), share(trades, record -> record.result().held() > 0),
                mean(trades.stream().filter(record -> record.result().bought()).toList(), record -> record.result().risk()),
                chosen.isEmpty() ? Optional.empty() : Optional.of(new Warrants(chosen.size(), mean(chosen, record -> record.result().percent()),
                        mean(chosen, record -> record.result().held()), mean(chosen, record -> record.result().chance()),
                        share(chosen, record -> record.result().percent() < -50), share(chosen, record -> record.result().held() < -50))),
                strength.map(ReplayHabits::sentence), weakness.map(ReplayHabits::sentence), weakness.map(ReplayHabits::trains));
    }

    /** Only the cases of one exercise. */
    public static ReplayBalance of(List<ReplayRecord> records, ReplayExercise exercise) {
        return of(records.stream().filter(record -> record.exercise() == exercise).toList());
    }

    private static double share(List<ReplayRecord> records, Predicate<ReplayRecord> test) {
        return records.isEmpty() ? 0 : records.stream().filter(test).count() / (double) records.size();
    }

    private static double mean(List<ReplayRecord> records, java.util.function.ToDoubleFunction<ReplayRecord> value) {
        return records.stream().mapToDouble(value).average().orElse(0);
    }
}
