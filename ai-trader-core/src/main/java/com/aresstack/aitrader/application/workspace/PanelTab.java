package com.aresstack.aitrader.application.workspace;

import java.util.Objects;
import java.util.Optional;

/**
 * One tab of a window that has some ({@link PanelKind#tabbed}), such as "Optionsscheine": each shows an instrument, and
 * each has a chain like a window. The tab in front is the window: its link and its instrument are the window's. One behind
 * it keeps an instrument of its own, goes by its colour, or by the other windows. A tab that goes by the others keeps what
 * it showed while its own window leads them, so it does not end up showing the same as the one in front.
 *
 * @param id    stays the same as long as the tab is there, also over a restart; it tells the tabs of one window apart
 * @param group see {@link PanelState#group}
 */
public record PanelTab(String id, String group) {
    public PanelTab {
        Objects.requireNonNull(id, "id");
        group = group == null || group.isBlank() || PanelState.isOwnGroup(group) ? null : group;
    }

    public boolean linked() {
        return group != null;
    }

    /** Whether the tab follows the window with the focus. */
    public boolean followsFocus() {
        return WorkspaceState.FOCUS_GROUP.equals(group);
    }

    /** The colour the tab belongs to, if any. */
    public Optional<ColourGroup> colour() {
        return ColourGroup.of(group);
    }

    PanelTab withGroup(String value) {
        return Objects.equals(value, group) ? this : new PanelTab(id, value);
    }
}
