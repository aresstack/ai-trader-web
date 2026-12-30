package com.aresstack.aitrader.application.workspace;

import java.util.List;

/**
 * Everything the store persists: open perspectives in tab order, the active one and what was
 * introduced to this user before.
 *
 * @param introduced ids of the built-in templates this user already got, whether or not the
 *                   perspective is still open. A template that is not listed yet is opened once at
 *                   the next start; one that the user closed is not brought back
 */
public record PerspectiveSet(List<WorkspaceConfiguration> perspectives, String activeId, List<String> introduced) {
    /** The templates that came with the application before introductions were recorded. */
    private static final List<String> FIRST = List.of("market", "analysis", "trading", "portfolio", "venues", "derivatives", "world");

    public PerspectiveSet {
        perspectives = List.copyOf(perspectives == null ? List.of() : perspectives);
        introduced = introduced == null ? FIRST : List.copyOf(introduced);
    }

    /** A set from before introductions were recorded: its owner knows the first templates and none after them. */
    public PerspectiveSet(List<WorkspaceConfiguration> perspectives, String activeId) {
        this(perspectives, activeId, null);
    }

    public static PerspectiveSet empty() {
        return new PerspectiveSet(List.of(), null, List.of());
    }
}
