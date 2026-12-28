package com.aresstack.aitrader.application.workspace;

import java.util.Objects;
import java.util.Optional;

/**
 * One open panel window in the central area.
 *
 * <p>Every panel has its own instrument by default. An unlinked panel ({@code group == null})
 * keeps it under {@link #selectionGroup()}, a private key derived from its id; only an explicit
 * link to a shared group such as {@code "A"} makes several panels follow one selection.
 *
 * @param group  shared selection group the panel is explicitly linked to; null for an independent panel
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
        group = group == null || group.isBlank() || isOwnGroup(group) ? null : group;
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

    /** Prefix of the private selection key of an independent panel; never a shared group name. */
    public static final String OWN_GROUP_PREFIX = "@";

    /** Private selection key of the panel with this id. */
    public static String ownGroup(String panelId) {
        return OWN_GROUP_PREFIX + Objects.requireNonNull(panelId, "panelId");
    }

    /** Whether a selection key belongs to exactly one panel rather than to a shared group. */
    public static boolean isOwnGroup(String group) {
        return group != null && group.startsWith(OWN_GROUP_PREFIX);
    }

    public boolean linked() {
        return group != null;
    }

    /** Whether the panel follows the instrument of the focused central window (side slots). */
    public boolean followsFocus() {
        return WorkspaceState.FOCUS_GROUP.equals(group);
    }

    /**
     * Key under which this panel's instrument is kept: the linked group, or the panel's own key.
     * Panels, drops and assistants address the panel's instrument through this key only.
     */
    public String selectionGroup() {
        return group != null ? group : ownGroup(panelId);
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
