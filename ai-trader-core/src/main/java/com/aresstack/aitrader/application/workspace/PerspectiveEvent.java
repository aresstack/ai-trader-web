package com.aresstack.aitrader.application.workspace;

import java.util.List;

/** Changes to the set of perspectives; per-perspective changes travel as {@link WorkspaceEvent}. */
public sealed interface PerspectiveEvent {
    record Opened(WorkspaceConfiguration perspective, int index) implements PerspectiveEvent { }

    record Closed(String perspectiveId) implements PerspectiveEvent { }

    record Renamed(String perspectiveId, String name) implements PerspectiveEvent { }

    record Reordered(List<String> perspectiveIds) implements PerspectiveEvent { }

    record Activated(String perspectiveId, String previousId) implements PerspectiveEvent { }
}
