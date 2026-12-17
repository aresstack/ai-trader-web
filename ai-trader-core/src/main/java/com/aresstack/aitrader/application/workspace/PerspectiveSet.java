package com.aresstack.aitrader.application.workspace;

import java.util.List;

/** Everything the store persists: open perspectives in tab order and the active one. */
public record PerspectiveSet(List<WorkspaceConfiguration> perspectives, String activeId) {
    public PerspectiveSet {
        perspectives = List.copyOf(perspectives == null ? List.of() : perspectives);
    }

    public static PerspectiveSet empty() {
        return new PerspectiveSet(List.of(), null);
    }
}
