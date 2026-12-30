package com.aresstack.aitrader.domain.ideas;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What the rules say about a position somebody already holds.
 *
 * @param sentence the advice with its reason in one sentence
 * @param stop     where the stop belongs by these rules, in the currency of the home market; {@code null} for none
 * @param price    newest known price of the security; {@code null} when there is none
 * @param session  day of that price; {@code null} when there is none
 */
public record PositionAdvice(HeldPosition position, Action action, String sentence, List<IdeaReason> reasons, List<IdeaReason> objections,
                             BigDecimal stop, BigDecimal price, LocalDate session, List<IdeaDate> dates) {
    /** Points from which on an objection is worth a look even where the price says nothing yet, e.g. a clearly bad piece of news. */
    private static final int WEIGHTY = 11;

    public enum Action {
        /** Said first because it cannot wait. */
        EXIT("Aussteigen"),
        TAKE_PARTIAL("Teilgewinn mitnehmen"),
        /** The share is worth keeping, the warrant is not: it runs out of time. */
        SWITCH("Schein wechseln"),
        TRAIL_STOP("Stopp nachziehen"),
        LET_RUN("Laufen lassen"),
        /** Without prices nothing is said rather than guessed. */
        UNKNOWN("Keine Aussage");

        private final String label;

        Action(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public PositionAdvice {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(action, "action");
        if (sentence == null || sentence.isBlank()) throw new IllegalArgumentException("An advice needs its sentence.");
        reasons = List.copyOf(reasons);
        objections = List.copyOf(objections);
        dates = dates == null ? List.of() : List.copyOf(dates);
    }

    /** The same advice with further reasons for keeping the position, and against it. */
    public PositionAdvice with(List<IdeaReason> more, List<IdeaReason> against) {
        return new PositionAdvice(position, action, sentence, more, against, stop, price, session, dates);
    }

    /** The strongest thing that speaks against keeping what the rules want to keep; empty when nothing weighs as much. */
    public Optional<IdeaReason> warning() {
        if (action != Action.LET_RUN && action != Action.TRAIL_STOP) return Optional.empty();
        return objections.stream().filter(objection -> objection.points() >= WEIGHTY).max(Comparator.comparingInt(IdeaReason::points));
    }

    /** What to do in a few words. */
    public String title() {
        return action == Action.TRAIL_STOP && position.stop() == null ? "Stopp setzen" : action.label();
    }

    /** Distance of the suggested stop from the price, in percent of the price; empty without one of them. */
    public Optional<Double> stopDistance() {
        if (stop == null || price == null || price.signum() == 0) return Optional.empty();
        return Optional.of(Math.abs(price.doubleValue() - stop.doubleValue()) / price.doubleValue() * 100);
    }
}
