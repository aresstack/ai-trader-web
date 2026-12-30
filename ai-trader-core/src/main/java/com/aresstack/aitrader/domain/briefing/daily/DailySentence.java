package com.aresstack.aitrader.domain.briefing.daily;

import java.util.List;

/**
 * One sentence of a report with the statements it rests on.
 *
 * @param facts ids of the {@link DailyFact statements} behind it; empty for a sentence that claims nothing
 */
public record DailySentence(String text, List<String> facts) {
    public DailySentence {
        text = text == null ? "" : text.strip();
        if (text.isEmpty()) throw new IllegalArgumentException("Ein Satz ohne Text.");
        facts = facts == null ? List.of() : List.copyOf(facts);
    }
}
