package com.aresstack.aitrader.application.workspace;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the tabs of a window keep for themselves while they change, see {@link PanelState#selectionGroups}. The same
 * rules hold for the instruments that are known and for the stored ones a perspective still waits for before the login.
 * So everything here works on a map from selection keys to either of them and gives back a changed copy.
 */
final class TabKeys {
    private TabKeys() {
    }

    /**
     * Another tab is in front, or tabs are gone. What the tab in front has is the window's; that of the tab it covers
     * goes to the key of that tab. One that goes by the other windows and has kept an instrument brings it to all of them.
     *
     * @param panels all windows of the perspective, the one with the tabs as it is afterwards
     */
    static <T> Map<String, T> changed(Map<String, T> kept, List<PanelState> panels, PanelState before, PanelState after) {
        Map<String, T> result = new LinkedHashMap<>(kept);
        String id = before.panelId(), shown = PanelState.ownGroup(id);
        if (!before.tab().equals(after.tab())) {
            T covered = result.remove(shown), brought = result.remove(PanelState.tabGroup(id, after.tab()));
            if (covered != null && !before.linked()) result.put(PanelState.tabGroup(id, before.tab()), covered);
            if (brought != null && !after.linked()) result.put(shown, brought);
            if (brought != null && after.followsFocus() && !brought.equals(result.get(WorkspaceState.FOCUS_GROUP))) {
                T usual = result.put(WorkspaceState.FOCUS_GROUP, brought);
                result = followed(result, panels, usual, id);
            }
        }
        for (PanelTab tab : before.tabs()) {
            if (after.tab(tab.id()).isEmpty()) result.remove(PanelState.tabGroup(id, tab.id()));
        }
        return result;
    }

    /**
     * The windows linked with each other show something else. Linked tabs behind the front go along, except in the
     * window it came from: there each of them keeps what it showed, so that turning them over changes none of them.
     *
     * @param before what the linked windows showed until now; null for nothing
     * @param source the window it came from; null when it was chosen in a list
     */
    static <T> Map<String, T> followed(Map<String, T> kept, List<PanelState> panels, T before, String source) {
        Map<String, T> result = new LinkedHashMap<>(kept);
        for (PanelState panel : panels) {
            for (PanelTab tab : panel.tabs()) {
                if (tab.id().equals(panel.tab()) || !tab.followsFocus()) continue;
                String key = PanelState.tabGroup(panel.panelId(), tab.id());
                if (!panel.panelId().equals(source)) result.remove(key);
                else if (before != null) result.putIfAbsent(key, before);
            }
        }
        return result;
    }

    /** A window is gone with everything it and its tabs had for themselves. */
    static <T> Map<String, T> without(Map<String, T> kept, String panelId) {
        Map<String, T> result = new LinkedHashMap<>(kept);
        result.keySet().removeIf(key -> PanelState.belongsTo(panelId, key));
        return result;
    }
}
