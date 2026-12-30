package com.aresstack.aitrader.domain.replay;

import java.util.Objects;

/** One of the answers an exercise offers. */
public record ReplayChoice(String id, String label) {
    public ReplayChoice {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
    }
}
