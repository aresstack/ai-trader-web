package com.aresstack.aitrader.application.workspace;

import java.util.Objects;
import java.util.Optional;

/**
 * One open panel window in the central area.
 *
 * @param group  selection group the panel follows; null for an unlinked panel
 * @param row    cascade order used until the user placed the window (bounds == null)
 * @param bounds last position and size set by the user; null means "cascade"
 * @param minimized the window is parked in the status bar; bounds and maximized stay for the restore
 */
public record PanelState(String panelId, PanelKind kind, String group, PanelSettings settings,
                         int row, int column, boolean undocked, PanelBounds bounds, boolean maximized,
                         boolean minimized) {
    public PanelState {
        Objects.requireNonNull(panelId, "panelId");
        Objects.requireNonNull(kind, "kind");
        group = group == null || group.isBlank() ? null : group;
        settings = settings == null ? PanelSettings.defaultsFor(kind) : settings;
        row = Math.max(0, row);
        column = Math.max(0, column);
    }

    public PanelState(String panelId, PanelKind kind, String group, PanelSettings settings,
                      int row, int column, boolean undocked) {
        this(panelId, kind, group, settings, row, column, undocked, null, false, false);
    }

    public PanelState(String panelId, PanelKind kind, String group, PanelSettings settings,
                      int row, int column, boolean undocked, PanelBounds bounds, boolean maximized) {
        this(panelId, kind, group, settings, row, column, undocked, bounds, maximized, false);
    }

    /** Prefix of the private selection group an independent chart follows. */
    public static final String PRIVATE_GROUP_PREFIX = "panel:";

    /** The private group of a panel: a selection nobody else follows, so the window stands alone. */
    public static String privateGroup(String panelId) {
        return PRIVATE_GROUP_PREFIX + panelId;
    }

    /** True when the panel follows its own private group, i.e. an independent chart window. */
    public boolean independent() {
        return group != null && group.equals(privateGroup(panelId));
    }

    /** True when the panel follows a shared group such as A, B or C. */
    public boolean linked() {
        return group != null && !independent();
    }

    public Optional<String> groupIfLinked() {
        return Optional.ofNullable(group);
    }

    public Optional<PanelBounds> boundsIfPlaced() {
        return Optional.ofNullable(bounds);
    }

    public PanelState withSettings(PanelSettings value) {
        return new PanelState(panelId, kind, group, value, row, column, undocked, bounds, maximized, minimized);
    }

    public PanelState withUndocked(boolean value) {
        return new PanelState(panelId, kind, group, settings, row, column, value, bounds, maximized, minimized);
    }

    public PanelState withGroup(String value) {
        return new PanelState(panelId, kind, value, settings, row, column, undocked, bounds, maximized, minimized);
    }

    public PanelState withBounds(PanelBounds value) {
        return new PanelState(panelId, kind, group, settings, row, column, undocked, value, maximized, minimized);
    }

    public PanelState withMaximized(boolean value) {
        return new PanelState(panelId, kind, group, settings, row, column, undocked, bounds, value, minimized);
    }

    public PanelState withMinimized(boolean value) {
        return new PanelState(panelId, kind, group, settings, row, column, undocked, bounds, maximized, value);
    }
}
