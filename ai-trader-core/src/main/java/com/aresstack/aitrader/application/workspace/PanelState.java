package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.List;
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
 * @param undocked the window stands beside the main window, in a window of the system of its own
 * @param bounds last position and size set by the user; null means "cascade"
 * @param minimized the window is parked in the status bar; bounds and maximized stay for the restore
 * @param tabs   the tabs of a window that has some, from left to right, at least one; empty for every other window
 * @param tab    id of the tab in front, whose link is the window's; null for a window without tabs
 * @param outside where the window stands on the screens while it is undocked, or stood the last time; null when nobody knows
 */
public record PanelState(String panelId, PanelKind kind, String group, PanelSettings settings,
                         int row, int column, boolean undocked, PanelBounds bounds, boolean maximized,
                         boolean minimized, List<PanelTab> tabs, String tab, WindowPlacement outside) {
    /** Id of the tab a window opens with. */
    static final String FIRST_TAB = "1";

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
        tab = kind.tabbed() ? front(tabs, tab) : null;
        tabs = tab == null ? List.of() : linkedLike(group, tabs, tab);
    }

    public PanelState(String panelId, PanelKind kind, String group, PanelSettings settings,
                      int row, int column, boolean undocked) {
        this(panelId, kind, group, settings, row, column, undocked, null, false, false);
    }

    public PanelState(String panelId, PanelKind kind, String group, PanelSettings settings,
                      int row, int column, boolean undocked, PanelBounds bounds, boolean maximized) {
        this(panelId, kind, group, settings, row, column, undocked, bounds, maximized, false);
    }

    public PanelState(String panelId, PanelKind kind, String group, PanelSettings settings,
                      int row, int column, boolean undocked, PanelBounds bounds, boolean maximized, boolean minimized) {
        this(panelId, kind, group, settings, row, column, undocked, bounds, maximized, minimized, List.of(), null, null);
    }

    private static String front(List<PanelTab> tabs, String wanted) {
        if (tabs == null || tabs.isEmpty()) return FIRST_TAB;
        return tabs.stream().map(PanelTab::id).filter(id -> id.equals(wanted)).findFirst().orElse(tabs.getFirst().id());
    }

    /** The tab in front has the link of the window, whichever of the two was changed. */
    private static List<PanelTab> linkedLike(String group, List<PanelTab> tabs, String front) {
        if (tabs == null || tabs.isEmpty()) return List.of(new PanelTab(front, group));
        return tabs.stream().map(tab -> tab.id().equals(front) ? tab.withGroup(group) : tab).toList();
    }

    /** Prefix of the private selection key of an independent panel; never a shared group name. */
    public static final String OWN_GROUP_PREFIX = "@";
    /** Stands between the window and its tab in the key of a tab. */
    private static final String TAB = "#";

    /** Private selection key of the panel with this id. */
    public static String ownGroup(String panelId) {
        return OWN_GROUP_PREFIX + Objects.requireNonNull(panelId, "panelId");
    }

    /** Private selection key of a tab that is not in front; the one in front uses {@link #ownGroup}. */
    static String tabGroup(String panelId, String tabId) {
        return ownGroup(place(panelId, Objects.requireNonNull(tabId, "tabId")));
    }

    /** Whether a selection key belongs to exactly one panel rather than to a shared group. */
    public static boolean isOwnGroup(String group) {
        return group != null && group.startsWith(OWN_GROUP_PREFIX);
    }

    /** Whether a selection key belongs to a tab that is not in front. */
    static boolean isTabGroup(String group) {
        return isOwnGroup(group) && group.contains(TAB);
    }

    /** Whether a selection key is that of this panel or of one of its tabs. */
    static boolean belongsTo(String panelId, String group) {
        return group != null && (group.equals(ownGroup(panelId)) || group.startsWith(ownGroup(panelId) + TAB));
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
        return kind == entry.window() && CompanyTab.of(entry).map(tab -> tab.name().equals(frontTab())).orElse(true);
    }

    /** Whether the window can show what an entry means: the tab the entry leads to, if it leads to one, stands in this window. */
    public boolean offers(PanelKind entry) {
        return kind == entry.window() && CompanyTab.of(entry).map(tab -> tabNames().contains(tab.name())).orElse(true);
    }

    /** The entry that leads to what the window shows: that of the tab in front, where a tab has one, else the kind. */
    public PanelKind entry() {
        return settings instanceof PanelSettings.CompanySettings company ? company.tab().entry() : kind;
    }

    /** What the window is called: by its only view where the others stand elsewhere, otherwise by its kind. */
    public String label() {
        return onlyView() ? ((FixedViews) settings).label(frontTab()) : kind.label();
    }

    /** The entry whose icon and questions fit the window: that of its only view where the others stand elsewhere, otherwise its kind. */
    public PanelKind face() {
        return onlyView() ? entry() : kind;
    }

    private boolean onlyView() {
        return settings instanceof FixedViews views && views.views().size() == 1 && !views.whole();
    }

    /** How many of its views the window lacks, because they stand in others. */
    public int lacking() {
        return settings instanceof FixedViews views ? views.allViews().size() - views.views().size() : 0;
    }

    /**
     * The names of the tabs from left to right, by which a command says which one it means: the fixed views of the window or
     * the ids of its {@link #tabs}. Empty for a window without any.
     */
    public List<String> tabNames() {
        return settings instanceof FixedViews views ? views.views() : tabs.stream().map(PanelTab::id).toList();
    }

    /** The name of the tab in front; null for a window without tabs. */
    public String frontTab() {
        return settings instanceof FixedViews views ? views.view() : tab;
    }

    /** Whether a tab of another window can be put into this one: both are of one kind, and a view stands in a window only once. */
    public boolean takes(PanelState from, String name) {
        return kind == from.kind && !panelId.equals(from.panelId) && from.tabNames().contains(name)
                && !(settings instanceof FixedViews views && views.views().contains(name));
    }

    /** The tab with this id, if the window has it. */
    public Optional<PanelTab> tab(String tabId) {
        return tabs.stream().filter(each -> each.id().equals(tabId)).findFirst();
    }

    /**
     * The keys under which the instrument of a tab may be kept; the first one that holds something counts. A window
     * without tabs has one key, and so does the tab in front.
     */
    public List<String> selectionGroups(String tabId) {
        if (Objects.equals(tabId, tab)) return List.of(selectionGroup());
        String own = tabGroup(panelId, tabId), linkedTo = tab(tabId).map(PanelTab::group).orElse(null);
        return linkedTo == null ? List.of(own) : List.of(own, linkedTo);
    }

    /** The key a tab has for itself, wherever it stands: the one in front has that of the window. */
    String ownGroupOf(String tabId) {
        return Objects.equals(tabId, tab) ? ownGroup(panelId) : tabGroup(panelId, tabId);
    }

    /** Names a tab where otherwise a window is named, e.g. {@code warrants-7#2}. */
    public static String place(String panelId, String tabId) {
        return tabId == null ? panelId : panelId + TAB + tabId;
    }

    /**
     * Whether the window, or one of its tabs, belongs to this group.
     *
     * @param except the {@linkplain #place place} of a window or a tab that does not count, null for none. A window with
     *               tabs stands for the one in front
     */
    boolean wears(String group, String except) {
        if (group == null) return false;
        if (tabs.isEmpty()) return group.equals(this.group) && !panelId.equals(except);
        return tabs.stream().anyMatch(each -> group.equals(each.group()) && !place(panelId, each.id()).equals(except)
                && !(panelId.equals(except) && each.id().equals(tab)));
    }

    /** Whether an instrument kept under this private key is one the window or one of its tabs still has a use for. */
    boolean keeps(String key) {
        return ownGroup(panelId).equals(key) || tabs.stream().anyMatch(each -> !each.id().equals(tab) && tabGroup(panelId, each.id()).equals(key));
    }

    public Optional<String> groupIfLinked() {
        return Optional.ofNullable(group);
    }

    public Optional<PanelBounds> boundsIfPlaced() {
        return Optional.ofNullable(bounds);
    }

    /** Whether what the window is set to is about its instrument, unlike the news that matter to everybody. */
    public boolean aboutInstrument() {
        return settings.turnedToInstrument().equals(settings);
    }

    public PanelState withSettings(PanelSettings value) {
        return new PanelState(panelId, kind, group, value, row, column, undocked, bounds, maximized, minimized, tabs, tab, outside);
    }

    public PanelState withUndocked(boolean value) {
        return new PanelState(panelId, kind, group, settings, row, column, value, bounds, maximized, minimized, tabs, tab, outside);
    }

    public PanelState withOutside(WindowPlacement value) {
        return new PanelState(panelId, kind, group, settings, row, column, undocked, bounds, maximized, minimized, tabs, tab, value);
    }

    public PanelState withGroup(String value) {
        return new PanelState(panelId, kind, value, settings, row, column, undocked, bounds, maximized, minimized, tabs, tab, outside);
    }

    public PanelState withBounds(PanelBounds value) {
        return new PanelState(panelId, kind, group, settings, row, column, undocked, value, maximized, minimized, tabs, tab, outside);
    }

    public PanelState withMaximized(boolean value) {
        return new PanelState(panelId, kind, group, settings, row, column, undocked, bounds, value, minimized, tabs, tab, outside);
    }

    public PanelState withMinimized(boolean value) {
        return new PanelState(panelId, kind, group, settings, row, column, undocked, bounds, maximized, value, tabs, tab, outside);
    }

    /** The window with these tabs, and this one of them in front: its link becomes the window's. */
    PanelState withTabs(List<PanelTab> value, String front) {
        PanelTab shown = value.stream().filter(each -> each.id().equals(front)).findFirst().orElseThrow();
        return new PanelState(panelId, kind, shown.group(), settings, row, column, undocked, bounds, maximized, minimized, value, front, outside);
    }

    /** The window with the tabs it has in another state; its own link holds for the one in front. */
    PanelState withTabsOf(PanelState other) {
        return new PanelState(panelId, kind, group, settings, row, column, undocked, bounds, maximized, minimized, other.tabs(), other.tab(), outside);
    }

    /** The window with another link for one of its tabs, or for itself where it has none; the same one when it has no such tab. */
    PanelState linkedTo(String tabId, String value) {
        if (Objects.equals(tabId, tab)) return Objects.equals(value, group) ? this : withGroup(value);
        List<PanelTab> updated = new ArrayList<>(tabs);
        updated.replaceAll(each -> each.id().equals(tabId) ? each.withGroup(value) : each);
        return updated.equals(tabs) ? this : withTabs(updated, tab);
    }
}
