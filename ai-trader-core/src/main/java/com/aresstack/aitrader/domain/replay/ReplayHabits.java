package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.replay.ReplayExercise.Play;
import com.aresstack.aitrader.domain.replay.ReplayResult.Ending;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

import static com.aresstack.aitrader.domain.replay.ReplayWords.percent;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signed;

/**
 * What stands out in the way somebody decides, each habit in a sentence with the figures it rests on. A habit needs some
 * cases on every side it compares before it is told; the sentence names how many, so everybody can see how much it is
 * worth. Whether a sale was good is judged by what the price did after it, never by how close it was to a high that only
 * was one because the user had sold.
 *
 * @param weight   how much it says: above zero for something done well, below for something that costs money
 * @param trains   the series in which it is practised
 */
record ReplayHabits(double weight, String sentence, ReplayExercise trains) {
    /** A habit needs this many cases on each side it compares. */
    private static final int ENOUGH = 4;
    /** So many cases of one sort are enough where a round has only few of them. */
    private static final int SOME = 3;
    /** Names told in one sentence at most. */
    private static final int NAMES = 3;
    /** Whoever sells after so many days on average has not given it a quarter of the time there was. */
    private static final int SOON = 10;

    static List<ReplayHabits> of(List<ReplayRecord> records) {
        List<ReplayRecord> trades = records.stream().filter(record -> record.exercise().trades()).toList();
        List<ReplayHabits> habits = new ArrayList<>();
        holding(trades).ifPresent(habits::add);
        selling(trades).ifPresent(habits::add);
        givingBack(trades).ifPresent(habits::add);
        keeping(trades).ifPresent(habits::add);
        buying(trades).ifPresent(habits::add);
        leaving(trades).ifPresent(habits::add);
        waiting(trades).ifPresent(habits::add);
        stops(trades).ifPresent(habits::add);
        distances(trades).ifPresent(habits::add);
        lowered(trades).ifPresent(habits::add);
        trends(records, habits);
        patterns(records, habits);
        warrants(records).ifPresent(habits::add);
        exercises(records, habits);
        return habits;
    }

    /** The one that costs most. */
    static Optional<ReplayHabits> weakness(List<ReplayHabits> habits) {
        return habits.stream().filter(habit -> habit.weight() < 0).min(Comparator.comparingDouble(ReplayHabits::weight));
    }

    /**
     * The one that helps most. Praise for the selling beside a weakness in selling would take back its words, and the
     * same holds for stops; then something else is praised, or nothing.
     */
    static Optional<ReplayHabits> strength(List<ReplayHabits> habits) {
        ReplayExercise taken = weakness(habits).map(ReplayHabits::trains).filter(trains -> trains == ReplayExercise.SELLING || trains == ReplayExercise.STOP).orElse(null);
        return habits.stream().filter(habit -> habit.weight() > 0 && habit.trains() != taken).max(Comparator.comparingDouble(ReplayHabits::weight));
    }

    // ---- buying and selling

    /** Winners sold early and losers held on to, or the other way round. */
    private static Optional<ReplayHabits> holding(List<ReplayRecord> trades) {
        List<ReplayRecord> own = trades.stream().filter(ReplayHabits::byHand).toList();
        List<ReplayRecord> winners = own.stream().filter(record -> record.result().percent() > 0).toList();
        List<ReplayRecord> losers = own.stream().filter(record -> record.result().percent() <= 0).toList();
        if (winners.size() < ENOUGH || losers.size() < ENOUGH) return Optional.empty();
        double won = mean(winners, ReplayHabits::days), lost = mean(losers, ReplayHabits::days);
        if (lost >= won * 1.4 && lost - won >= 2) {
            return habit(-lost / Math.max(1, won), ReplayExercise.SELLING, "Du verkaufst Gewinner im Schnitt nach " + ReplayWords.days(round(won))
                    + ", Verlierer erst nach " + round(lost) + ".");
        }
        if (won >= lost * 1.4 && won - lost >= 2) {
            return habit(won / Math.max(1, lost), ReplayExercise.SELLING, "Du gibst Gewinnern Zeit und trennst dich von Verlierern: im Schnitt nach "
                    + round(won) + " und nach " + ReplayWords.days(round(lost)) + ".");
        }
        return Optional.empty();
    }

    /** What the price did after the user had sold. */
    private static Optional<ReplayHabits> selling(List<ReplayRecord> trades) {
        List<ReplayRecord> sold = trades.stream().filter(record -> record.result().ending() == Ending.SOLD).toList();
        if (sold.size() < ENOUGH) return Optional.empty();
        long higher = count(sold, record -> record.result().afterwards() > 0);
        double share = higher / (double) sold.size(), after = mean(sold, record -> record.result().afterwards());
        if (share >= 0.6 && after >= 1.5) {
            return habit(-1.2 - share - Math.min(0.8, after / 20), ReplayExercise.SELLING, "Du verkaufst oft zu früh: Nach " + higher + " von " + sold.size()
                    + " Verkäufen stieg der Kurs weiter, im Schnitt aller Verkäufe um " + percent(after) + ".");
        }
        if (share <= 0.4 && after <= 0) {
            return habit(2 - share, ReplayExercise.SELLING, "Du verkaufst zur rechten Zeit: Nach " + (sold.size() - higher) + " von " + sold.size()
                    + " Verkäufen ging es nicht mehr höher.");
        }
        return Optional.empty();
    }

    /** How much of a gain is left when the user sells. */
    private static Optional<ReplayHabits> givingBack(List<ReplayRecord> trades) {
        List<ReplayRecord> ahead = trades.stream().filter(record -> byHand(record) && record.result().best() >= 5).toList();
        if (ahead.size() < ENOUGH) return Optional.empty();
        double best = mean(ahead, record -> record.result().best());
        double kept = mean(ahead, record -> (record.result().exit() / record.result().entry() - 1) * 100);
        if (kept <= best * 0.35) {
            return habit(-1.8, ReplayExercise.SELLING, "Du gibst Gewinne wieder her: Von " + percent(best) + " zwischendurch bleiben dir im Schnitt "
                    + (kept <= 0 ? "nichts" : percent(kept)) + ".");
        }
        // Whoever sells at the first gain is always close to the high so far; it only counts when the price went no further.
        if (kept >= best * 0.7 && mean(ahead, record -> record.result().afterwards()) <= 0) {
            return habit(1.8, ReplayExercise.SELLING, "Du verkaufst nahe am Hoch: Von " + percent(best) + " zwischendurch bleiben dir im Schnitt " + percent(kept) + ".");
        }
        return Optional.empty();
    }

    /** What the own decisions made beside somebody who buys and keeps it; says little about why, so it weighs least. */
    private static Optional<ReplayHabits> keeping(List<ReplayRecord> trades) {
        List<ReplayRecord> own = trades.stream().filter(record -> record.exercise().play() != Play.STOP).toList();
        if (own.size() < 2 * ENOUGH) return Optional.empty();
        double made = mean(own, record -> record.result().percent()), held = mean(own, record -> record.result().held());
        if (Math.abs(made - held) < 1) return Optional.empty();
        if (made > held) {
            return habit(0.8, most(own), "Deine Entscheidungen lohnen sich: " + signed(made) + " je Fall, einfach kaufen und halten hätte " + signed(held) + " gebracht.");
        }
        List<ReplayRecord> sold = own.stream().filter(record -> record.result().ending() == Ending.SOLD).toList();
        double days = mean(sold, ReplayHabits::days);
        return habit(-0.8, most(own), "Einfach kaufen und halten hätte mehr gebracht: " + signed(held) + " je Fall statt " + signed(made) + "."
                + (sold.size() >= ENOUGH && days <= SOON ? " Verkauft hast du im Schnitt schon nach " + ReplayWords.days(round(days)) + "." : ""));
    }

    /** Whether the purchases were worth it. */
    private static Optional<ReplayHabits> buying(List<ReplayRecord> trades) {
        List<ReplayRecord> bought = trades.stream().filter(record -> record.exercise().play() == Play.TRADE && record.result().bought()).toList();
        if (bought.size() < ENOUGH) return Optional.empty();
        List<ReplayRecord> lost = bought.stream().filter(record -> record.result().percent() <= 0).toList();
        double share = lost.size() / (double) bought.size();
        if (share >= 0.65) {
            return habit(-0.4 - share, most(lost), "Du greifst oft zu schnell zu: " + lost.size() + " von " + bought.size() + " Käufen endeten im Minus.");
        }
        if (share <= 0.35) {
            return habit(1.5 - share, most(bought), "Du kaufst die richtigen Aktien: " + (bought.size() - lost.size()) + " von " + bought.size() + " Käufen brachten Geld.");
        }
        return Optional.empty();
    }

    /** Whether the shares left alone were the right ones. */
    private static Optional<ReplayHabits> leaving(List<ReplayRecord> trades) {
        List<ReplayRecord> left = trades.stream().filter(record -> !record.result().bought()).toList();
        if (left.size() < ENOUGH) return Optional.empty();
        List<ReplayRecord> rose = left.stream().filter(record -> record.result().held() > 0).toList();
        int fell = left.size() - rose.size();
        double share = fell / (double) left.size(), missed = mean(left, record -> record.result().held());
        if (share >= 0.65) return habit(share * 2, most(left), "Du lässt die richtigen Aktien liegen: " + fell + " von " + left.size() + " brachten danach nichts.");
        if (share <= 0.4 && missed > 1) {
            return habit(-(1 - share) * 2, most(rose), "Du lässt gute Gelegenheiten aus: " + rose.size() + " von " + left.size()
                    + " ausgelassenen Aktien stiegen danach, im Schnitt aller um " + percent(missed) + ".");
        }
        return Optional.empty();
    }

    /** Buying at once against buying after some days. */
    private static Optional<ReplayHabits> waiting(List<ReplayRecord> trades) {
        List<ReplayRecord> bought = trades.stream().filter(record -> record.exercise().play() == Play.TRADE && record.result().bought()).toList();
        List<ReplayRecord> atOnce = bought.stream().filter(record -> record.result().entryDay() == 0).toList();
        List<ReplayRecord> later = bought.stream().filter(record -> record.result().entryDay() > 0).toList();
        if (atOnce.size() < ENOUGH || later.size() < ENOUGH) return Optional.empty();
        double now = mean(atOnce, record -> record.result().percent()), then = mean(later, record -> record.result().percent());
        if (then - now >= 2) {
            return habit(1.5, most(later), "Abwarten zahlt sich bei dir aus: " + signed(then) + " im Schnitt, wenn du erst zusiehst, sonst " + signed(now) + ".");
        }
        if (now - then >= 2) {
            return habit(-1.5, most(later), "Du wartest oft zu lange: " + signed(then) + " im Schnitt, wenn du erst zusiehst, " + signed(now) + ", wenn du gleich kaufst.");
        }
        return Optional.empty();
    }

    // ---- stops

    /** Stops that were reached before the price turned, or that saved money. */
    private static Optional<ReplayHabits> stops(List<ReplayRecord> trades) {
        List<ReplayRecord> stopped = trades.stream().filter(record -> record.result().ending() == Ending.STOPPED).toList();
        if (stopped.size() < ENOUGH) return Optional.empty();
        long early = count(stopped, record -> record.result().exit() * (1 + record.result().afterwards() / 100) > record.result().entry());
        long saved = count(stopped, record -> record.result().afterwards() < 0);
        if (early / (double) stopped.size() >= 0.5) {
            return habit(-2.2 * early / stopped.size(), ReplayExercise.STOP, "Deine Stopps sitzen oft zu eng: Nach " + early + " von " + stopped.size()
                    + " stand der Kurs am Ende doch über deinem Kauf.");
        }
        if (saved / (double) stopped.size() >= 0.65) {
            return habit(2.0 * saved / stopped.size(), ReplayExercise.STOP, "Deine Stopps sparen dir Geld: Nach " + saved + " von " + stopped.size() + " fiel der Kurs weiter.");
        }
        return Optional.empty();
    }

    /** Where the user puts a stop when nothing else is asked. */
    private static Optional<ReplayHabits> distances(List<ReplayRecord> trades) {
        List<ReplayRecord> placed = trades.stream().filter(record -> record.exercise().play() == Play.STOP).toList();
        if (placed.size() < ENOUGH) return Optional.empty();
        long wide = count(placed, record -> record.result().stopRange() > ReplaySession.WIDE_STOP), good = count(placed, record -> record.result().right());
        long tight = count(placed, record -> record.result().stopRange() < ReplaySession.TIGHT_STOP);
        if (tight / (double) placed.size() >= 0.5) {
            return habit(-0.9 - tight / (double) placed.size(), ReplayExercise.STOP, "Deine Stopps liegen oft zu nah am Kurs: " + tight + " von " + placed.size()
                    + " näher, als die Aktie an einem gewöhnlichen Tag schwankt.");
        }
        if (wide / (double) placed.size() >= 0.5) {
            return habit(-1 - wide / (double) placed.size(), ReplayExercise.STOP, "Deine Stopps liegen oft zu weit weg: " + wide + " von " + placed.size()
                    + " mehr als drei übliche Tagesschwankungen unter dem Kauf.");
        }
        if (good / (double) placed.size() >= 0.75) {
            return habit(0.8 + good / (double) placed.size(), ReplayExercise.STOP, "Deine Stopps sitzen: " + good + " von " + placed.size() + " hielten oder sparten dir Geld.");
        }
        return Optional.empty();
    }

    /** A stop pulled down while the price came closer. */
    private static Optional<ReplayHabits> lowered(List<ReplayRecord> trades) {
        List<ReplayRecord> loosened = trades.stream().filter(record -> record.result().stopLowered()).toList();
        if (loosened.size() < SOME) return Optional.empty();
        double cost = mean(loosened, record -> record.result().percent());
        return cost >= 0 ? Optional.empty() : habit(-1.9 - loosened.size() / 10.0, ReplayExercise.STOP, "Du hast " + loosened.size()
                + "-mal den Stopp nach unten geschoben, das endete im Schnitt bei " + signed(cost) + ".");
    }

    // ---- naming what one sees

    /** A trend seen where there is none, overlooked, or taken for its opposite. */
    private static void trends(List<ReplayRecord> records, List<ReplayHabits> habits) {
        List<ReplayRecord> asked = answered(records, ReplayExercise.TREND);
        List<ReplayRecord> flat = asked.stream().filter(record -> right(record, ReplayChoice.SIDEWAYS)).toList();
        List<ReplayRecord> moving = asked.stream().filter(record -> !right(record, ReplayChoice.SIDEWAYS)).toList();
        if (flat.size() >= SOME) {
            long known = count(flat, record -> record.answer().correct()), wrong = flat.size() - known;
            double share = wrong / (double) flat.size();
            if (share >= 0.5) habit(-1.2 - share, ReplayExercise.TREND, "Du siehst oft einen Trend, wo keiner ist: in " + wrong + " von " + flat.size() + " Seitwärtsphasen.").ifPresent(habits::add);
            if (share <= 0.2) habit(1.9 - share, ReplayExercise.TREND, "Du erkennst, wenn es keinen Trend gibt: " + known + " von " + flat.size() + ".").ifPresent(habits::add);
        }
        if (moving.size() < ENOUGH) return;
        long known = count(moving, record -> record.answer().correct()), missed = count(moving, record -> gave(record, ReplayChoice.SIDEWAYS)), turned = moving.size() - known - missed;
        if (turned >= 2 && turned >= missed && turned / (double) moving.size() >= 0.25) {
            habit(-1.3 - turned / (double) moving.size(), ReplayExercise.TREND, "Bei " + turned + " von " + moving.size() + " Trends hast du die falsche Richtung genannt.").ifPresent(habits::add);
        } else if (missed / (double) moving.size() >= 0.33) {
            habit(-1.1 - missed / (double) moving.size(), ReplayExercise.TREND, "Du übersiehst Trends: " + missed + " von " + moving.size() + " hast du für seitwärts gehalten.").ifPresent(habits::add);
        }
        if (known / (double) moving.size() >= 0.75) {
            habit(0.9 + known / (double) moving.size(), ReplayExercise.TREND, "Trends erkennst du sicher: " + known + " von " + moving.size() + ".").ifPresent(habits::add);
        }
    }

    /** Formations seen where there are none or overlooked, and the ones the user knows or mixes up. */
    private static void patterns(List<ReplayRecord> records, List<ReplayHabits> habits) {
        List<ReplayRecord> asked = answered(records, ReplayExercise.PATTERN);
        List<ReplayRecord> without = asked.stream().filter(record -> right(record, ReplayChoice.NONE)).toList();
        List<ReplayRecord> there = asked.stream().filter(record -> !right(record, ReplayChoice.NONE)).toList();
        if (without.size() >= SOME) {
            long wrong = count(without, record -> !record.answer().correct());
            double share = wrong / (double) without.size();
            if (share >= 0.5) habit(-1.2 - share, ReplayExercise.PATTERN, "Du siehst Muster, wo keine sind: in " + wrong + " von " + without.size() + " Abschnitten ohne eines.").ifPresent(habits::add);
        }
        if (there.size() < ENOUGH) return;
        long known = count(there, record -> record.answer().correct()), missed = count(there, record -> gave(record, ReplayChoice.NONE));
        if (missed / (double) there.size() >= 0.33) {
            habit(-1.1 - missed / (double) there.size(), ReplayExercise.PATTERN, "Du übersiehst Muster: Bei " + missed + " von " + there.size() + " hast du „" + ReplayChoice.NONE.label() + "“ gesagt.").ifPresent(habits::add);
        }
        List<String> safe = names(there, true), unsafe = names(there, false);
        if (there.size() - known >= 2 && !unsafe.isEmpty()) {
            habit(-1 - (there.size() - known) / (double) there.size() / 2, ReplayExercise.PATTERN, "Noch nicht sicher erkennst du: " + listed(unsafe) + ".").ifPresent(habits::add);
        }
        if (known / (double) there.size() >= 0.5 && safe.size() >= 2) {
            habit(1 + known / (double) there.size() / 2, ReplayExercise.PATTERN, "Diese Muster sitzen schon: " + listed(safe) + ".").ifPresent(habits::add);
        }
    }

    /** The formations named right more often than wrong, or the other way round; the clearest first. */
    private static List<String> names(List<ReplayRecord> there, boolean known) {
        Map<String, Integer> lead = new TreeMap<>();
        for (ReplayRecord record : there) lead.merge(record.answer().label(), record.answer().correct() == known ? 1 : -1, Integer::sum);
        return lead.entrySet().stream().filter(each -> each.getValue() > 0 && !each.getKey().isBlank())
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(NAMES).map(Map.Entry::getKey).toList();
    }

    private static String listed(List<String> names) {
        return names.size() < 2 ? String.join("", names) : String.join(", ", names.subList(0, names.size() - 1)) + " und " + names.getLast();
    }

    // ---- warrants, and the exercises beside each other

    /** The rule of thumb the user overlooks most when choosing a warrant, or that none is overlooked. */
    private static Optional<ReplayHabits> warrants(List<ReplayRecord> records) {
        List<ReplayRecord> chosen = records.stream().filter(record -> record.exercise().play() == Play.PICK).toList();
        if (chosen.size() < ENOUGH) return Optional.empty();
        long fitting = count(chosen, record -> record.result().right());
        if (fitting >= 0.7 * chosen.size()) {
            return habit(2.0 * fitting / chosen.size(), ReplayExercise.WARRANT, "Du suchst deine Scheine gut aus: " + fitting + " von " + chosen.size() + " passten zum Plan.");
        }
        Map<ProductRules.Rule, Integer> broken = new EnumMap<>(ProductRules.Rule.class);
        for (ReplayRecord record : chosen) if (record.result().broken() != null) broken.merge(record.result().broken(), 1, Integer::sum);
        List<Map.Entry<ProductRules.Rule, Integer>> often = broken.entrySet().stream()
                .sorted(Map.Entry.<ProductRules.Rule, Integer>comparingByValue().reversed()).limit(2).toList();
        if (often.size() == 2 && often.getFirst().getValue() < SOME) {
            int both = often.stream().mapToInt(Map.Entry::getValue).sum();
            return both < SOME ? Optional.empty() : habit(-1.1, ReplayExercise.WARRANT, "Achte noch mehr auf „" + often.get(0).getKey().label() + "“ und „"
                    + often.get(1).getKey().label() + "“: Daran lag es bei " + both + " von " + chosen.size() + " Scheinen.");
        }
        return often.stream().findFirst().filter(most -> most.getValue() >= SOME).flatMap(most -> {
            String share = most.getValue() + " von " + chosen.size();
            return habit(-1.4 - 1.5 * most.getValue() / chosen.size(), ReplayExercise.WARRANT, switch (most.getKey()) {
                case TERM -> "Du nimmst zu kurze Scheine: " + share + " liefen nicht einmal dreimal so lang, wie du sie halten wolltest.";
                case DELTA -> "Du greifst zu weit weg vom Kurs: Bei " + share + " Scheinen passte der Basispreis nicht.";
                case SPREAD -> "Du übersiehst die Spanne: " + share + " Scheinen kosteten schon beim Kauf mehr als "
                        + percent(ProductRules.WIDEST_SPREAD * 100) + ".";
                case VOLATILITY -> "Du bezahlst zu viel Schwankung: " + share + " Scheinen waren teurer als dasselbe Recht nebenan.";
                default -> "Du nimmst sehr billige Scheine: " + share + " kosteten unter " + ReplayWords.piece(ProductRules.LOWEST_PRICE.doubleValue()) + ".";
            });
        });
    }

    /** The exercise the player is best at and the one that is hardest, measured against chance. */
    private static void exercises(List<ReplayRecord> records, List<ReplayHabits> habits) {
        Map<ReplayExercise, List<ReplayRecord>> by = records.stream()
                .collect(Collectors.groupingBy(ReplayRecord::exercise, () -> new EnumMap<>(ReplayExercise.class), Collectors.toList()));
        by.values().removeIf(own -> own.size() < 5);
        // With one exercise alone there is nothing to compare it with.
        if (by.size() > 1) by.forEach((exercise, own) -> {
            long right = count(own, record -> record.result().right());
            double ahead = right / (double) own.size() - mean(own, record -> record.result().chanceRight());
            String figures = right + " von " + own.size() + " richtig";
            if (ahead >= 0.12) habit(1 + ahead, exercise, "Am sichersten bist du bei „" + exercise.title() + "“: " + figures + ".").ifPresent(habits::add);
            if (ahead <= -0.05) habit(-1 + ahead, exercise, "Am meisten Übung lohnt „" + exercise.title() + "“: " + figures + ".").ifPresent(habits::add);
        });
    }

    // ---- counting

    private static Optional<ReplayHabits> habit(double weight, ReplayExercise trains, String sentence) {
        return Optional.of(new ReplayHabits(weight, sentence, trains));
    }

    /** Whether the user decided when to sell. */
    private static boolean byHand(ReplayRecord record) {
        return record.result().bought() && record.exercise().play() != Play.STOP;
    }

    /** How long the user decided to keep it; what a case had bought before it began was not the user's doing. */
    private static int days(ReplayRecord record) {
        return record.result().exitDay() - Math.max(0, record.result().entryDay());
    }

    private static List<ReplayRecord> answered(List<ReplayRecord> records, ReplayExercise exercise) {
        return records.stream().filter(record -> record.exercise() == exercise && record.answer() != null).toList();
    }

    private static boolean right(ReplayRecord record, ReplayChoice choice) {
        return record.answer().right().equals(choice.id());
    }

    private static boolean gave(ReplayRecord record, ReplayChoice choice) {
        return record.answer().given().equals(choice.id());
    }

    /** The exercise most of these cases belong to. */
    private static ReplayExercise most(List<ReplayRecord> records) {
        return records.stream().collect(Collectors.groupingBy(ReplayRecord::exercise, () -> new EnumMap<>(ReplayExercise.class), Collectors.counting()))
                .entrySet().stream().max(Comparator.comparingLong(Map.Entry::getValue)).orElseThrow().getKey();
    }

    private static int round(double days) {
        return (int) Math.max(1, Math.round(days));
    }

    private static long count(List<ReplayRecord> records, Predicate<ReplayRecord> test) {
        return records.stream().filter(test).count();
    }

    private static double mean(List<ReplayRecord> records, ToDoubleFunction<ReplayRecord> value) {
        return records.stream().mapToDouble(value).average().orElse(0);
    }
}
