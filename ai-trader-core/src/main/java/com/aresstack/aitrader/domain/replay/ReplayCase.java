package com.aresstack.aitrader.domain.replay;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * One moment in the past and what followed. The user is asked at the close of the day
 * {@code moment}; everything after it is the answer. Whoever shows a case therefore never gets
 * this record: {@link ReplaySession} hands out what can be seen, and only that.
 *
 * @param from    first day that is shown
 * @param moment  the day asked about
 * @param end     the last day of the case
 * @param bought  for {@link ReplayExercise#SELLING}: the day the share was bought; otherwise -1
 * @param level   a price to look at, in the course's own currency, e.g. the old high; NaN without one
 * @param span    how many days up to the moment are asked about, marked in the chart; 0 for none
 * @param choices the answers offered; empty where the user trades instead
 * @param answer  id of the right one; empty where there are none
 * @param hint    what the answer is recognised by, a sentence for the explanation afterwards; may be empty
 * @param expected what the textbook expects to follow the right answer: 1 rising, -1 falling prices, 0 neither
 * @param offers  the warrants to choose from; empty in all other exercises
 */
public record ReplayCase(ReplayExercise exercise, ReplayCourse course, int from, int moment, int end, int bought,
                         double level, int span, List<ReplayChoice> choices, String answer, String hint, int expected, List<ReplayOffer> offers) {
    /** Days before the moment that are handed out, enough for the slowest of the usual averages. */
    public static final int HISTORY = 260;
    /** A case needs at least this much of a past to be judged at all. */
    public static final int SHORTEST_HISTORY = 120;

    public ReplayCase {
        Objects.requireNonNull(exercise, "exercise");
        Objects.requireNonNull(course, "course");
        choices = choices == null ? List.of() : List.copyOf(choices);
        offers = offers == null ? List.of() : List.copyOf(offers);
        answer = answer == null ? "" : answer;
        hint = hint == null ? "" : hint;
        if (from < 0 || moment < from || end <= moment || end >= course.size()) {
            throw new IllegalArgumentException("No such stretch: " + from + ", " + moment + ", " + end + " of " + course.size());
        }
        if (exercise.play() == ReplayExercise.Play.HOLD && (bought < from || bought >= moment)) {
            throw new IllegalArgumentException("Bought outside the visible past: " + bought);
        }
        if (exercise.play() == ReplayExercise.Play.NAME || exercise.play() == ReplayExercise.Play.PICK) {
            String right = answer;
            if (choices.stream().noneMatch(choice -> choice.id().equals(right))) throw new IllegalArgumentException("The right answer is not offered: " + right);
        }
    }

    /** A case of a trading exercise, without marks. */
    public static ReplayCase trade(ReplayExercise exercise, ReplayCourse course, int moment) {
        return trade(exercise, course, moment, Double.NaN);
    }

    public static ReplayCase trade(ReplayExercise exercise, ReplayCourse course, int moment, double level) {
        return new ReplayCase(exercise, course, Math.max(0, moment - HISTORY), moment, moment + exercise.days(), -1, level, 0,
                List.of(), "", "", 0, List.of());
    }

    /** A share bought some days ago. */
    public static ReplayCase holding(ReplayCourse course, int bought, int moment) {
        return new ReplayCase(ReplayExercise.SELLING, course, Math.max(0, moment - HISTORY), moment,
                moment + ReplayExercise.SELLING.days(), bought, Double.NaN, 0, List.of(), "", "", 0, List.of());
    }

    /** A question with several answers. */
    public static ReplayCase question(ReplayExercise exercise, ReplayCourse course, int moment, int span, List<ReplayChoice> choices,
                                      String answer, String hint, int expected) {
        return new ReplayCase(exercise, course, Math.max(0, moment - HISTORY), moment, moment + exercise.days(), -1, Double.NaN, span,
                choices, answer, hint, expected, List.of());
    }

    /**
     * A choice between warrants on the share.
     *
     * @param planned trading days the user wants to hold one; the case ends with them
     * @param answer  id of the one that keeps the rules of thumb
     */
    public static ReplayCase warrants(ReplayCourse course, int moment, int planned, List<ReplayOffer> offers, String answer) {
        return new ReplayCase(ReplayExercise.WARRANT, course, Math.max(0, moment - HISTORY), moment, moment + planned, -1, Double.NaN, 0,
                offers.stream().map(offer -> new ReplayChoice(offer.id(), offer.id().toUpperCase(Locale.ROOT))).toList(), answer, "", 1, offers);
    }

    /** Whether the course is long enough around this day for a case of the exercise. */
    public static boolean fits(ReplayExercise exercise, ReplayCourse course, int moment) {
        return moment >= SHORTEST_HISTORY && moment + exercise.days() < course.size();
    }

    public LocalDate day() {
        return course.bar(moment).day();
    }

    /** Names the case for the results on disk. */
    public String key() {
        return course.id() + "@" + day();
    }

    /** What holding from the moment to the last day would have brought, in percent and without fees. */
    public double heldChange() {
        return (course.bar(end).close() / course.bar(moment).close() - 1) * 100;
    }

    /**
     * How the case came out, for a fair mixture: the right answer, or whether simply holding the
     * share would have paid.
     */
    public String outcome() {
        return exercise.play() == ReplayExercise.Play.NAME ? answer : heldChange() > 0 ? "up" : "down";
    }

    /**
     * Whether it went the way people hope for: the price rose, or went on as the textbook expects it, or the warrant that
     * fits did better than the others on average.
     */
    public boolean wentWell() {
        if (exercise.play() == ReplayExercise.Play.PICK) {
            double fits = 0, others = 0;
            for (OfferCourse offer : OfferCourse.of(this, CourseFigures.of(course.bars()), ReplayCosts.USUAL)) {
                if (offer.id().equals(answer)) fits = offer.percent();
                else others += offer.percent() / (offers.size() - 1);
            }
            return fits > others;
        }
        return exercise.trades() ? heldChange() > 0 : expected != 0 && heldChange() > 0 == expected > 0;
    }

    /** The same case with what is known to have happened meanwhile. */
    public ReplayCase withHappenings(List<ReplayHappening> known) {
        return new ReplayCase(exercise, course.withHappenings(known), from, moment, end, bought, level, span, choices, answer, hint, expected, offers);
    }
}
