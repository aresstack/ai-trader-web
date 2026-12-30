package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a perspective shows that no instrument was chosen in yet. Without one its windows would stand
 * empty, and a chart without an instrument is not opened at all.
 */
public final class StartInstrument {
    /** The one everybody knows, for a first start with an empty watchlist. */
    public static final SelectionReference DAX = new SelectionReference("DE0008469008", "DAX", null);

    private StartInstrument() {
    }

    /** The instrument a perspective was left with: that of the focus, else the main one, else a window's own. */
    static Optional<SelectionReference> of(WorkspaceConfiguration configuration) {
        for (String group : List.of(WorkspaceState.FOCUS_GROUP, WorkspaceState.DEFAULT_GROUP)) {
            SelectionReference chosen = configuration.selections().get(group);
            if (chosen != null) return Optional.of(chosen);
        }
        return configuration.panels().stream().map(PanelConfiguration::selection).filter(Objects::nonNull).findFirst()
                .or(() -> configuration.selections().values().stream().findFirst());
    }

    /** The perspective with this instrument, unless it has one already. */
    static WorkspaceConfiguration in(WorkspaceConfiguration configuration, SelectionReference start) {
        if (start == null || of(configuration).isPresent()) return configuration;
        return new WorkspaceConfiguration(configuration.id(), configuration.name(), configuration.tools(), configuration.panels(),
                Map.of(WorkspaceState.DEFAULT_GROUP, start), configuration.scopes());
    }
}
