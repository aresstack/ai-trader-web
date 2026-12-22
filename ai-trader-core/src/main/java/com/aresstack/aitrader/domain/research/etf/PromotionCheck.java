package com.aresstack.aitrader.domain.research.etf;

import java.util.List;
import java.util.Optional;

/**
 * Whether a promotion covers one order, condition by condition. It applies only when every
 * condition is met; a condition that cannot be judged counts as not met and says why.
 *
 * @param special the promotion that was checked; empty when none lists the product
 */
public record PromotionCheck(Optional<EtfSpecial> special, List<Condition> conditions) {
    public enum Outcome { MET, NOT_MET, UNKNOWN }

    /** Stable names of the conditions, for tests and for the display order. */
    public static final String PARTICIPATION = "Teilnahme";
    public static final String EXECUTION = "Ausführungsart";
    public static final String SIDE = "Richtung";
    public static final String VENUE = "Handelsplatz";
    public static final String VOLUME = "Ordervolumen";
    public static final String DEPOT = "Depotmodell";
    public static final String PERIOD = "Aktionsfrist";
    public static final String VERIFIED = "Geprüft";

    public record Condition(String name, Outcome outcome, String detail) {
    }

    public PromotionCheck {
        special = special == null ? Optional.empty() : special;
        conditions = conditions == null ? List.of() : List.copyOf(conditions);
    }

    public static PromotionCheck none(String reason) {
        return new PromotionCheck(Optional.empty(), List.of(new Condition(PARTICIPATION, Outcome.NOT_MET, reason)));
    }

    public boolean applies() {
        return special.isPresent() && conditions.stream().allMatch(condition -> condition.outcome() == Outcome.MET);
    }

    public Optional<Condition> condition(String name) {
        return conditions.stream().filter(condition -> condition.name().equals(name)).findFirst();
    }

    /** The conditions that keep the promotion from applying. */
    public List<Condition> obstacles() {
        return conditions.stream().filter(condition -> condition.outcome() != Outcome.MET).toList();
    }

    /** One line for the user: the promotion's name when it applies, otherwise what stands in the way. */
    public String summary() {
        if (special.isEmpty()) return conditions.isEmpty() ? "Keine Aktion" : conditions.get(0).detail();
        if (applies()) return special.get().label() + " gilt";
        return special.get().label() + " gilt nicht: " + String.join("; ", obstacles().stream().map(Condition::detail).toList());
    }
}
