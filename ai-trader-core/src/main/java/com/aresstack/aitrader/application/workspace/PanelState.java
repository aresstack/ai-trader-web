package com.aresstack.aitrader.application.workspace;

import java.util.Objects;
import java.util.Optional;

/**
 * One open panel window, in the central area or a side slot.
 *
 * <p>A window that shows an instrument is in one of three states: it follows the window with the focus
 * ({@link WorkspaceState#FOCUS_GROUP}), it belongs to a colour ({@link ColourGroup}) and shows what the other
 * windows of that colour show, or it is unlinked ({@code group == null}) and has an instrument of its own.
 * That one is kept under {@link #ownGroup}, a private key derived from the panel's id, and is remembered
 * there while the window is linked.
 *
 * <p>A window with a list has the same three states. They say whom a pick in the list is meant for and with whom
 * the window shares the place and the line of business its list is narrowed to.
 *
 * @param group  shared selection group the panel is linked to; null for an unlinked panel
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
        boolean tabless = kind.window() == PanelKind.COMPANY && !(settings instanceof PanelSettings.CompanySettings);
        settings = settings == null || tabless ? PanelSettings.defaultsFor(kind) : settings;
        // An entry such as "Analysten" is a tab and never a window of its own.
        kind = kind.window();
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

    /** Whether the panel follows the window with the focus. */
    public boolean followsFocus() {
        return WorkspaceState.FOCUS_GROUP.equals(group);
    }

    /** The colour the panel belongs to, if any. */
    public Optional<ColourGroup> colour() {
        return ColourGroup.of(group);
    }

    /**
     * Key under which this panel's instrument is kept: the linked group, or the panel's own key.
     * Panels, drops and assistants address the panel's instrument through this key only.
     */
    public String selectionGroup() {
        return group != null ? group : ownGroup(panelId);
    }

    /**
     * Key under which a pick in this panel's list is kept: the one all lists with a plain chain share, which the
     * order ticket goes by too, or that of the panel's colour, or its own.
     */
    public String pickGroup() {
        return followsFocus() ? WorkspaceState.DEFAULT_GROUP : selectionGroup();
    }

    /**
     * Whether the window shows the share or index behind a warrant or a certificate while one is chosen. The
     * instrument of the window stays the product; only what the window tells about it changes.
     */
    public boolean showsUnderlying() {
        return kind.aboutUnderlying() || settings instanceof PanelSettings.ChartSettings chart && !chart.productPrices();
    }

    /** Whether this is the window an entry means: one of the kind, and on the tab the entry leads to, if it leads to one. */
    public boolean shows(PanelKind entry) {
        return kind == entry.window() && CompanyTab.of(entry)
                .map(tab -> settings instanceof PanelSettings.CompanySettings company && company.tab() == tab).orElse(true);
    }

    /** The entry that leads to what the window shows: that of the tab in front, where a tab has one, else the kind. */
    public PanelKind entry() {
        return settings instanceof PanelSettings.CompanySettings company ? company.tab().entry() : kind;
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
