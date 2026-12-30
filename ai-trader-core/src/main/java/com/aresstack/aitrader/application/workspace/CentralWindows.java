package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.workspace.WorkspaceEvent.PanelMoved;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Applies {@link WindowPlaces} to the windows of one perspective: which of them stand in the central
 * area, which still need a place, and what changes for the others.
 */
final class CentralWindows {
    /** The central area as it was last seen on screen, with the gap the user wants between windows. */
    record Area(double width, double height, double gap) {
        /** Stands in until a perspective was on screen: about what a full HD screen leaves in the middle. */
        static final Area USUAL = new Area(1240, 900, 0);

        WindowPlaces places() {
            return new WindowPlaces(width, height, gap);
        }
    }

    private CentralWindows() {
    }

    /** In the area and visible: not parked in the status bar, not in a window of its own, and placed. */
    private static List<WindowPlaces.Window> standing(WorkspaceState state) {
        return state.panels().stream()
                .filter(panel -> state.inCenter(panel.panelId()) && !panel.minimized() && !panel.undocked() && panel.bounds() != null)
                .map(panel -> new WindowPlaces.Window(panel.panelId(), panel.kind(), panel.bounds())).toList();
    }

    /** So many points of a window, in each direction, tell how much of it can be seen. */
    private static final int POINTS = 5;

    /**
     * Whether the user sees the window: it is on screen, and those in front of it leave at least half of it free. Of a
     * window of its own nobody knows what lies in front of it; it counts as seen.
     */
    static boolean inSight(WorkspaceState state, PanelState panel, Area area) {
        if (!state.onScreen(panel)) return false;
        PanelBounds place = place(state, panel, area);
        if (place == null) return true;
        List<PanelState> windows = state.fromBackToFront();
        List<PanelBounds> inFront = windows.subList(windows.indexOf(panel) + 1, windows.size()).stream().filter(state::onScreen)
                .map(window -> place(state, window, area)).filter(Objects::nonNull).toList();
        int free = 0;
        for (int column = 0; column < POINTS; column++) {
            for (int row = 0; row < POINTS; row++) {
                double x = place.x() + place.width() * (column + 0.5) / POINTS, y = place.y() + place.height() * (row + 0.5) / POINTS;
                if (inFront.stream().noneMatch(window -> x > window.x() && x < window.right() && y > window.y() && y < window.bottom())) free++;
            }
        }
        return 2 * free > POINTS * POINTS;
    }

    /** Where the window stands in the area right now; null for one that is not in it or has no place yet. */
    private static PanelBounds place(WorkspaceState state, PanelState panel, Area area) {
        if (!state.inCenter(panel.panelId()) || panel.undocked()) return null;
        if (panel.maximized()) return new PanelBounds(0, 0, area.width(), area.height());
        return panel.bounds() == null ? null : panel.bounds().in(area.width(), area.height(), area.gap());
    }

    /** Give every window of the centre that has no place yet one, in the order they were opened. */
    static WorkspaceState placeNew(WorkspaceState state, Area area, List<WorkspaceEvent> events) {
        WorkspaceState next = state;
        for (PanelState panel : state.panels()) {
            if (panel.bounds() != null || panel.minimized() || panel.undocked() || !next.inCenter(panel.panelId())) continue;
            next = withoutMaximized(next, panel.panelId(), events);
            next = move(next, area.places().open(standing(next), panel.panelId(), panel.kind()), events);
        }
        return next;
    }

    /**
     * Maximized windows go back to their places: they would lie under the window that comes in, or over a new order.
     *
     * @param except the window that comes in, or null
     */
    static WorkspaceState withoutMaximized(WorkspaceState state, String except, List<WorkspaceEvent> events) {
        WorkspaceState next = state;
        for (PanelState panel : state.panels()) {
            if (!panel.maximized() || panel.panelId().equals(except) || !state.inCenter(panel.panelId()) || panel.minimized()
                    || panel.undocked()) continue;
            PanelState restored = panel.withMaximized(false);
            next = next.withPanel(restored);
            events.add(new PanelMoved(next.version(), restored));
        }
        return next;
    }

    /** Places in pixels of an unknown area become places in this one, so that these windows follow its size as well. */
    static WorkspaceState measure(WorkspaceState state, Area area, List<WorkspaceEvent> events) {
        Map<String, PanelBounds> places = new java.util.LinkedHashMap<>();
        for (PanelState panel : state.panels()) {
            if (panel.bounds() == null || panel.bounds().measured() || !state.inCenter(panel.panelId())) continue;
            places.put(panel.panelId(), panel.bounds().in(area.width(), area.height()));
        }
        return move(state, places, events);
    }

    /** A window left the area: its neighbours take over the room it had. */
    static WorkspaceState closeGap(WorkspaceState state, PanelState gone, Area area, List<WorkspaceEvent> events) {
        if (gone.bounds() == null || gone.minimized() || gone.undocked()) return state;
        return move(state, area.places().closed(standing(state), gone.bounds()), events);
    }

    /**
     * A window comes back into the area. It keeps the place it had before when that is still free;
     * otherwise it is treated as a new one.
     */
    static WorkspaceState bringBack(WorkspaceState state, String panelId, Area area, List<WorkspaceEvent> events) {
        PanelState panel = state.panel(panelId).orElseThrow();
        WorkspaceState next = withoutMaximized(state, panelId, events);
        if (panel.bounds() != null) {
            PanelBounds before = panel.bounds().in(area.width(), area.height(), area.gap());
            boolean taken = standing(next).stream().filter(window -> !window.id().equals(panelId))
                    .anyMatch(window -> window.place().in(area.width(), area.height(), area.gap()).overlaps(before));
            if (taken) next = next.withPanel(panel.withBounds(null));
        }
        return placeNew(next, area, events);
    }

    /** Put all windows of the area in order; the main one comes first, the others as one reads them. */
    static WorkspaceState arrange(WorkspaceState state, WindowPlaces.Arrangement arrangement, String mainPanelId, Area area,
                                  List<WorkspaceEvent> events) {
        WorkspaceState next = withoutMaximized(state, null, events);
        WindowPlaces places = area.places();
        List<WindowPlaces.Window> windows = new ArrayList<>(places.reading(standing(next)));
        windows.sort(Comparator.comparing((WindowPlaces.Window window) -> !window.id().equals(mainPanelId)));
        return move(next, places.arrange(arrangement, windows), events);
    }

    private static WorkspaceState move(WorkspaceState state, Map<String, PanelBounds> places, List<WorkspaceEvent> events) {
        WorkspaceState next = state;
        for (Map.Entry<String, PanelBounds> place : places.entrySet()) {
            PanelState panel = next.panel(place.getKey()).orElseThrow();
            if (place.getValue().equals(panel.bounds())) continue;
            PanelState moved = panel.withBounds(place.getValue());
            next = next.withPanel(moved);
            events.add(new PanelMoved(next.version(), moved));
        }
        return next;
    }
}
