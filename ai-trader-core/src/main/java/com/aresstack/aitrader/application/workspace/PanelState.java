package com.aresstack.aitrader.application.workspace;

import java.util.Objects;
import java.util.Optional;

/**
 * One open panel.
 *
 * @param group selection group the panel follows; null for an unlinked panel
 * @param row   zero-based row in the workspace grid
 * @param column zero-based column within the row
 */
public record PanelState(String panelId, PanelKind kind, String group, PanelSettings settings,
                         int row, int column, boolean undocked) {
    public PanelState {
        Objects.requireNonNull(panelId, "panelId");
        Objects.requireNonNull(kind, "kind");
        group = group == null || group.isBlank() ? null : group;
        settings = settings == null ? PanelSettings.defaultsFor(kind) : settings;
        row = Math.max(0, row);
        column = Math.max(0, column);
    }

    public boolean linked() {
        return group != null;
    }

    public Optional<String> groupIfLinked() {
        return Optional.ofNullable(group);
    }

    public PanelState withSettings(PanelSettings value) {
        return new PanelState(panelId, kind, group, value, row, column, undocked);
    }

    public PanelState withUndocked(boolean value) {
        return new PanelState(panelId, kind, group, settings, row, column, value);
    }

    public PanelState withGroup(String value) {
        return new PanelState(panelId, kind, value, settings, row, column, undocked);
    }
}
