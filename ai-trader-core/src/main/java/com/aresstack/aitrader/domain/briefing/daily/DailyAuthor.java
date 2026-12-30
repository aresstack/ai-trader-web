package com.aresstack.aitrader.domain.briefing.daily;

import java.util.List;

/**
 * Who worded a report and what that cost.
 *
 * @param model   the language model that was asked; empty when the program wrote the report alone
 * @param cents   what the question cost in US cents, 0 when nothing was asked or the model is free of charge
 * @param exact   true when the provider named the amount, false when it is an estimate
 * @param dropped sentences of the model that were thrown away, each with the reason
 * @param note    why the advisors did not word it although they should have; empty otherwise
 */
public record DailyAuthor(String model, double cents, boolean exact, List<String> dropped, String note) {
    public DailyAuthor {
        model = model == null ? "" : model.strip();
        dropped = dropped == null ? List.of() : List.copyOf(dropped);
        note = note == null ? "" : note.strip();
    }

    /** The program alone, from its data. */
    public static DailyAuthor program() {
        return program("");
    }

    /** @param note why the advisors did not word it; empty when nobody asked them to */
    public static DailyAuthor program(String note) {
        return new DailyAuthor("", 0, true, List.of(), note);
    }

    public boolean asked() {
        return !model.isEmpty();
    }
}
