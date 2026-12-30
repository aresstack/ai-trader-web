package com.aresstack.aitrader.domain.replay;

import java.time.LocalDate;
import java.util.Objects;

/** Something known to have happened to a company, in a few words: "Quartalszahlen", "Dividende 0,85 EUR". */
public record ReplayHappening(LocalDate day, String text) {
    public ReplayHappening {
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(text, "text");
    }
}
