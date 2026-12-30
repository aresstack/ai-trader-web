package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.ReplayBar;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayMarket;
import com.aresstack.aitrader.domain.replay.ReplayWords;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

/**
 * Draws the cases of a round. It looks through a random sample of courses for every day that fits
 * the exercise, counts how those days came out, and mixes the round in the same proportions: good
 * and bad endings are as frequent as they really were. Courses of the user's own price store come
 * first; without enough of them the invented ones are used, never both in one round.
 */
public final class RoundMaker {
    /** Shares looked through for a round, and how many must have something to offer. */
    private static final int SAMPLE = 60, ENOUGH = 24;
    /** So many entries are tried at most; most of a fresh installation's have no prices yet. */
    private static final int TRIES = 180;
    /** No more cases than this from the same three months, or half a round would be one crash. */
    private static final int PER_QUARTER = 3;
    /** The other shares' mean says something from here on. */
    private static final int MARKET = 8;
    private static final int BEFORE = 20;

    /** @param market what the other shares did meanwhile; null when unknown */
    public record Drawn(ReplayCase given, ReplayMarket market) {
    }

    /**
     * How often such days really went well.
     *
     * @param found    comparable days in the sample
     * @param share    share of them after which the price rose, or went on as the textbook expects, or in which the warrant
     *                 that fits did better than the others; 0 to 1
     * @param invented true when the sample was invented
     */
    public record Experience(int found, double share, boolean invented) {
        /** "Von 1.407 ähnlichen Fällen stand der Kurs 40 Tage später bei 58 % höher.": what usually becomes of them. */
        public String sentence(ReplayExercise exercise) {
            String cases = String.format(Locale.GERMANY, "%,d", found), part = ReplayWords.percent(share * 100);
            return switch (exercise.play()) {
                case NAME -> "In " + part + " von " + cases + " ähnlichen Fällen ging es so weiter, wie das Lehrbuch es erwartet.";
                case PICK -> "In " + part + " von " + cases + " ähnlichen Fällen stand der passende Schein am Ende besser da als die beiden anderen im Schnitt.";
                default -> "Von " + cases + " ähnlichen Fällen stand der Kurs " + exercise.days() + " Tage später bei " + part + " höher.";
            };
        }
    }

    public record Round(List<Drawn> cases, Experience experience) {
    }

    private final ReplayLibrary stored;
    private final ReplayLibrary invented;
    private final Map<ReplayExercise, CaseFinder> finders = new HashMap<>();
    private final RandomGenerator random;

    public RoundMaker(ReplayLibrary stored, ReplayLibrary invented, List<CaseFinder> finders, RandomGenerator random) {
        this.stored = stored;
        this.invented = invented;
        for (CaseFinder finder : finders) this.finders.put(finder.exercise(), finder);
        this.random = random;
    }

    /** The exercises there is a finder for. */
    public Set<ReplayExercise> exercises() {
        return Collections.unmodifiableSet(finders.keySet());
    }

    /**
     * @param played cases the user knows already, by {@link ReplayCase#key()}
     * @return the cases in a random order; fewer than wanted only when there is nothing else
     */
    public Round draw(ReplayExercise exercise, int count, Set<String> played) {
        Round round = draw(stored, exercise, count, played, ENOUGH);
        return round.cases().size() >= count ? round : draw(invented, exercise, count, played, 1);
    }

    private Round draw(ReplayLibrary library, ReplayExercise exercise, int count, Set<String> played, int enough) {
        CaseFinder finder = finders.get(exercise);
        List<ReplayLibrary.Entry> entries = new ArrayList<>(library.entries());
        if (finder == null || entries.size() < enough) return new Round(List.of(), new Experience(0, 0, false));
        shuffle(entries);
        List<ReplayCourse> courses = new ArrayList<>();
        List<ReplayCase> pool = new ArrayList<>();
        for (int i = 0; i < entries.size() && i < TRIES && courses.size() < SAMPLE; i++) {
            // Nothing found in the first third: there will not be enough either way.
            if (i >= TRIES / 3 && courses.size() < i / 10) break;
            library.course(entries.get(i)).ifPresent(course -> {
                courses.add(course);
                pool.addAll(finder.find(course, random));
            });
        }
        if (courses.size() < enough || pool.isEmpty()) return new Round(List.of(), new Experience(0, 0, false));
        List<Drawn> drawn = pick(pool, count, played).stream().map(chosen -> finished(library, chosen, courses)).toList();
        // Sideways nothing is expected to follow, so there is nothing to count.
        List<ReplayCase> telling = pool.stream().filter(each -> exercise.trades() || each.expected() != 0).toList();
        double share = telling.stream().filter(ReplayCase::wentWell).count() / (double) Math.max(1, telling.size());
        return new Round(drawn, new Experience(telling.size(), share, courses.get(0).invented()));
    }

    private Drawn finished(ReplayLibrary library, ReplayCase chosen, List<ReplayCourse> courses) {
        LocalDate from = chosen.day().minusDays(14), to = chosen.course().bar(chosen.end()).day();
        return new Drawn(chosen.withHappenings(library.happenings(chosen.course(), from, to)), market(chosen, courses));
    }

    // ---- the mixture

    private List<ReplayCase> pick(List<ReplayCase> pool, int count, Set<String> played) {
        Map<String, List<ReplayCase>> outcomes = new LinkedHashMap<>();
        List<ReplayCase> shuffled = new ArrayList<>(pool);
        shuffle(shuffled);
        for (ReplayCase each : shuffled) outcomes.computeIfAbsent(each.outcome(), key -> new ArrayList<>()).add(each);
        Map<String, Integer> quotas = quotas(outcomes, count);
        List<ReplayCase> chosen = new ArrayList<>();
        Set<String> courses = new HashSet<>();
        Map<String, Integer> quarters = new HashMap<>();
        Predicate<ReplayCase> fresh = each -> !played.contains(each.key());
        Predicate<ReplayCase> otherShare = each -> !courses.contains(each.course().id());
        Predicate<ReplayCase> otherTime = each -> quarters.getOrDefault(quarter(each), 0) < PER_QUARTER;
        // The rules are given up one by one when the pool is small.
        List<Predicate<ReplayCase>> rules = List.of(fresh.and(otherShare).and(otherTime), fresh.and(otherShare), fresh, each -> true);
        for (Predicate<ReplayCase> rule : rules) {
            outcomes.forEach((outcome, cases) -> {
                for (ReplayCase each : cases) {
                    if (quotas.get(outcome) <= 0) break;
                    if (chosen.contains(each) || !rule.test(each)) continue;
                    chosen.add(each);
                    courses.add(each.course().id());
                    quarters.merge(quarter(each), 1, Integer::sum);
                    quotas.merge(outcome, -1, Integer::sum);
                }
            });
        }
        shuffle(chosen);
        return chosen;
    }

    /**
     * How many cases of each outcome: its share of the pool, with chance deciding about the
     * fractions. Where the outcome is a name to be recognised the frequent ones are held back, or
     * half a round would ask about triangles.
     */
    private Map<String, Integer> quotas(Map<String, List<ReplayCase>> outcomes, int count) {
        Map<String, Double> weights = new LinkedHashMap<>();
        outcomes.forEach((outcome, cases) -> weights.put(outcome,
                cases.get(0).exercise().play() == ReplayExercise.Play.NAME ? Math.sqrt(cases.size()) : cases.size()));
        double all = weights.values().stream().mapToDouble(Double::doubleValue).sum();
        Map<String, Integer> quotas = new LinkedHashMap<>();
        Map<String, Double> rests = new LinkedHashMap<>();
        int left = count;
        for (Map.Entry<String, Double> weight : weights.entrySet()) {
            double wanted = weight.getValue() * count / all;
            quotas.put(weight.getKey(), (int) wanted);
            rests.put(weight.getKey(), wanted - (int) wanted);
            left -= (int) wanted;
        }
        for (; left > 0; left--) {
            double sum = rests.values().stream().mapToDouble(Double::doubleValue).sum();
            double point = random.nextDouble() * sum;
            String hit = null;
            for (Map.Entry<String, Double> rest : rests.entrySet()) {
                if (rest.getValue() <= 0) continue;
                hit = rest.getKey();
                point -= rest.getValue();
                if (point <= 0) break;
            }
            if (hit == null) hit = quotas.keySet().iterator().next();
            quotas.merge(hit, 1, Integer::sum);
            rests.put(hit, 0.0);
        }
        return quotas;
    }

    private static String quarter(ReplayCase given) {
        return given.day().getYear() + "/" + (given.day().getMonthValue() - 1) / 3;
    }

    private void shuffle(List<?> list) {
        Collections.shuffle(list, new Random(random.nextLong()));
    }

    // ---- the other shares

    private static ReplayMarket market(ReplayCase given, List<ReplayCourse> courses) {
        LocalDate day = given.day(), end = given.course().bar(given.end()).day();
        double before = 0, after = 0;
        int shares = 0;
        for (ReplayCourse course : courses) {
            if (course.id().equals(given.course().id())) continue;
            int at = index(course, day), last = index(course, end);
            if (at < BEFORE || last <= at) continue;
            double close = course.bar(at).close();
            before += close / course.bar(at - BEFORE).close() - 1;
            after += course.bar(last).close() / close - 1;
            shares++;
        }
        return shares < MARKET ? null : new ReplayMarket(before / shares * 100, after / shares * 100, shares);
    }

    /** The last trading day up to this date; -1 when the course has none within a week of it. */
    private static int index(ReplayCourse course, LocalDate day) {
        List<ReplayBar> bars = course.bars();
        int low = 0, high = bars.size() - 1, found = -1;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            if (bars.get(middle).day().isAfter(day)) {
                high = middle - 1;
            } else {
                found = middle;
                low = middle + 1;
            }
        }
        return found >= 0 && bars.get(found).day().isBefore(day.minusDays(7)) ? -1 : found;
    }
}
