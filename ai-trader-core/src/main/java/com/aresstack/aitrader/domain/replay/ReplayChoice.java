package com.aresstack.aitrader.domain.replay;

import java.util.Objects;

/** One of the answers an exercise offers. */
public record ReplayChoice(String id, String label) {
    /** What a price can do over a stretch of time. */
    public static final ReplayChoice UP = new ReplayChoice("aufwaerts", "Aufwärts"), SIDEWAYS = new ReplayChoice("seitwaerts", "Seitwärts"),
            DOWN = new ReplayChoice("abwaerts", "Abwärts");
    /** None of the formations on offer. */
    public static final ReplayChoice NONE = new ReplayChoice("keines", "Keines davon");

    public ReplayChoice {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
    }
}
