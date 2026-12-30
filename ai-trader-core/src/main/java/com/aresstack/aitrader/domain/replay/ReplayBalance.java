package com.aresstack.aitrader.domain.replay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import static com.aresstack.aitrader.domain.replay.ReplayWords.percent;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signed;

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
 * @param strength    what the player does well; empty while the cases do not say
 * @param weakness    what costs the player most; empty likewise
 */
public record ReplayBalance(int cases, double right, double chanceRight, int trades, double mean, double chance, double always,
                            double alwaysRight, double risk, Optional<String> strength, Optional<String> weakness) {
    /** A habit needs this many cases on each side it compares. */
    private static final int ENOUGH = 4;

    /** Something noticed: how much it weighs, above zero for a strength and below for a weakness. */
    private record Habit(double weight, String sentence) { }

    public static ReplayBalance of(List<ReplayRecord> records) {
        List<ReplayRecord> trades = records.stream().filter(record -> record.exercise().trades()).toList();
        List<Habit> habits = habits(records, trades);
        return new ReplayBalance(records.size(), share(records, record -> record.result().right()), mean(records, record -> record.result().chanceRight()),
                trades.size(), mean(trades, record -> record.result().percent()), mean(trades, record -> record.result().chance()),
                mean(trades, record -> record.result().held()), share(trades, record -> record.result().held() > 0),
                mean(trades.stream().filter(record -> record.result().bought()).toList(), record -> record.result().risk()),
                habits.stream().filter(habit -> habit.weight() > 0).max(Comparator.comparingDouble(Habit::weight)).map(Habit::sentence),
                habits.stream().filter(habit -> habit.weight() < 0).min(Comparator.comparingDouble(Habit::weight)).map(Habit::sentence));
    }

    /** Only the cases of one exercise. */
    public static ReplayBalance of(List<ReplayRecord> records, ReplayExercise exercise) {
        return of(records.stream().filter(record -> record.exercise() == exercise).toList());
    }

    private static List<Habit> habits(List<ReplayRecord> records, List<ReplayRecord> trades) {
        List<Habit> habits = new ArrayList<>();
        holding(trades).ifPresent(habits::add);
        leaving(trades).ifPresent(habits::add);
        stops(trades).ifPresent(habits::add);
        lowered(trades).ifPresent(habits::add);
        givingBack(trades).ifPresent(habits::add);
        waiting(trades).ifPresent(habits::add);
        habits.addAll(exercises(records));
        return habits;
    }

    /** Winners sold early and losers held on to, or the other way round. */
    private static Optional<Habit> holding(List<ReplayRecord> trades) {
        List<ReplayRecord> own = trades.stream().filter(record -> record.result().bought() && record.exercise().play() != ReplayExercise.Play.STOP).toList();
        List<ReplayRecord> winners = own.stream().filter(record -> record.result().percent() > 0).toList();
        List<ReplayRecord> losers = own.stream().filter(record -> record.result().percent() <= 0).toList();
        if (winners.size() < ENOUGH || losers.size() < ENOUGH) return Optional.empty();
        double won = mean(winners, record -> record.result().holdingDays()), lost = mean(losers, record -> record.result().holdingDays());
        if (lost >= won * 1.4 && lost - won >= 2) {
            return Optional.of(new Habit(-lost / Math.max(1, won), "Du verkaufst Gewinner im Schnitt nach " + ReplayWords.days(round(won)) + ", Verlierer erst nach "
                    + round(lost) + "."));
        }
        if (won >= lost * 1.4 && won - lost >= 2) {
            return Optional.of(new Habit(won / Math.max(1, lost), "Du gibst Gewinnern Zeit und trennst dich von Verlierern: im Schnitt nach "
                    + round(won) + " und nach " + ReplayWords.days(round(lost)) + "."));
        }
        return Optional.empty();
    }

    /** Whether the shares left alone were the right ones. */
    private static Optional<Habit> leaving(List<ReplayRecord> trades) {
        List<ReplayRecord> left = trades.stream().filter(record -> !record.result().bought()).toList();
        if (left.size() < ENOUGH) return Optional.empty();
        long fell = left.stream().filter(record -> record.result().held() <= 0).count();
        double share = fell / (double) left.size();
        double missed = mean(left, record -> record.result().held());
        if (share >= 0.65) return Optional.of(new Habit(share * 2, "Du lässt die richtigen Aktien liegen: " + fell + " von " + left.size() + " brachten danach nichts."));
        if (share <= 0.4 && missed > 1) {
            return Optional.of(new Habit(-(1 - share) * 2, "Du lässt gute Gelegenheiten aus: " + (left.size() - fell) + " von " + left.size()
                    + " ausgelassenen Aktien stiegen danach, im Schnitt aller um " + percent(missed) + "."));
        }
        return Optional.empty();
    }

    /** Stops that were reached before the price turned, or that saved money. */
    private static Optional<Habit> stops(List<ReplayRecord> trades) {
        List<ReplayRecord> stopped = trades.stream().filter(record -> record.result().ending() == ReplayResult.Ending.STOPPED).toList();
        if (stopped.size() < ENOUGH) return Optional.empty();
        long early = stopped.stream().filter(record -> record.result().exit() * (1 + record.result().afterwards() / 100) > record.result().entry()).count();
        long saved = stopped.stream().filter(record -> record.result().afterwards() < 0).count();
        if (early / (double) stopped.size() >= 0.5) {
            return Optional.of(new Habit(-2.2 * early / stopped.size(), "Deine Stopps sitzen oft zu eng: Nach " + early + " von " + stopped.size()
                    + " stand der Kurs am Ende doch über deinem Kauf."));
        }
        if (saved / (double) stopped.size() >= 0.65) {
            return Optional.of(new Habit(2.0 * saved / stopped.size(), "Deine Stopps sparen dir Geld: Nach " + saved + " von " + stopped.size() + " fiel der Kurs weiter."));
        }
        return Optional.empty();
    }

    /** A stop pulled down while the price came closer. */
    private static Optional<Habit> lowered(List<ReplayRecord> trades) {
        List<ReplayRecord> loosened = trades.stream().filter(record -> record.result().stopLowered()).toList();
        if (loosened.size() < 3) return Optional.empty();
        double cost = mean(loosened, record -> record.result().percent());
        return cost >= 0 ? Optional.empty() : Optional.of(new Habit(-1.9 - loosened.size() / 10.0, "Du hast " + loosened.size()
                + "-mal den Stopp nach unten geschoben, das endete im Schnitt bei " + signed(cost) + "."));
    }

    /** How much of a gain is left when the user sells. */
    private static Optional<Habit> givingBack(List<ReplayRecord> trades) {
        List<ReplayRecord> ahead = trades.stream().filter(record -> record.result().bought() && record.exercise().play() != ReplayExercise.Play.STOP
                && record.result().best() >= 5).toList();
        if (ahead.size() < ENOUGH) return Optional.empty();
        double best = mean(ahead, record -> record.result().best());
        double kept = mean(ahead, record -> (record.result().exit() / record.result().entry() - 1) * 100);
        if (kept <= best * 0.35) {
            return Optional.of(new Habit(-1.8, "Du gibst Gewinne wieder her: Von " + percent(best) + " zwischendurch bleiben dir im Schnitt "
                    + (kept <= 0 ? "nichts" : percent(kept)) + "."));
        }
        if (kept >= best * 0.7) {
            return Optional.of(new Habit(1.8, "Du verkaufst nahe am Hoch: Von " + percent(best) + " zwischendurch bleiben dir im Schnitt " + percent(kept) + "."));
        }
        return Optional.empty();
    }

    /** Buying at once against buying after some days. */
    private static Optional<Habit> waiting(List<ReplayRecord> trades) {
        List<ReplayRecord> bought = trades.stream().filter(record -> record.exercise().play() == ReplayExercise.Play.TRADE && record.result().bought()).toList();
        List<ReplayRecord> atOnce = bought.stream().filter(record -> record.result().entryDay() == 0).toList();
        List<ReplayRecord> later = bought.stream().filter(record -> record.result().entryDay() > 0).toList();
        if (atOnce.size() < ENOUGH || later.size() < ENOUGH) return Optional.empty();
        double now = mean(atOnce, record -> record.result().percent()), then = mean(later, record -> record.result().percent());
        if (then - now >= 2) {
            return Optional.of(new Habit(1.5, "Abwarten zahlt sich bei dir aus: " + signed(then) + " im Schnitt, wenn du erst zusiehst, sonst " + signed(now) + "."));
        }
        if (now - then >= 2) {
            return Optional.of(new Habit(-1.5, "Du wartest oft zu lange: " + signed(then) + " im Schnitt, wenn du erst zusiehst, " + signed(now) + ", wenn du gleich kaufst."));
        }
        return Optional.empty();
    }

    /** The exercise the player is best at and the one that is hardest, measured against chance. */
    private static List<Habit> exercises(List<ReplayRecord> records) {
        Map<ReplayExercise, List<ReplayRecord>> by = new EnumMap<>(ReplayExercise.class);
        for (ReplayRecord record : records) by.computeIfAbsent(record.exercise(), key -> new ArrayList<>()).add(record);
        List<Habit> habits = new ArrayList<>();
        // With one exercise alone there is nothing to compare it with.
        if (by.size() > 1) by.forEach((exercise, own) -> {
            if (own.size() < 5) return;
            long right = own.stream().filter(record -> record.result().right()).count();
            double ahead = right / (double) own.size() - mean(own, record -> record.result().chanceRight());
            String figures = right + " von " + own.size() + " richtig";
            if (ahead >= 0.12) habits.add(new Habit(1 + ahead, "Am sichersten bist du bei „" + exercise.title() + "“: " + figures + "."));
            if (ahead <= -0.05) habits.add(new Habit(-1 + ahead, "Am meisten Übung lohnt „" + exercise.title() + "“: " + figures + "."));
        });
        return habits;
    }

    private static int round(double days) {
        return (int) Math.max(1, Math.round(days));
    }

    private static double share(List<ReplayRecord> records, Predicate<ReplayRecord> test) {
        return records.isEmpty() ? 0 : records.stream().filter(test).count() / (double) records.size();
    }

    private static double mean(List<ReplayRecord> records, java.util.function.ToDoubleFunction<ReplayRecord> value) {
        return records.stream().mapToDouble(value).average().orElse(0);
    }
}
