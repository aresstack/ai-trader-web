package com.aresstack.aitrader.application.impact;

import java.util.List;

/**
 * A group of companies an event hits in the same way.
 *
 * @param code  fixed name in the tables, e.g. "airlines"
 * @param label as the user reads it, e.g. "Fluggesellschaften"
 * @param words parts of foreign industry labels that mean this group
 */
public record Industry(String code, String label, List<String> words) {
    public Industry {
        words = List.copyOf(words);
    }
}
