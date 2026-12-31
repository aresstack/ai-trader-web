package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Which window the linked ones follow: the one with the focus, as long as it is on screen and has an
 * instrument of its own or a colour. Any such window can lead, in the centre and at the sides. When it is
 * closed, parked or hidden, the one worked in before takes over; of the windows nobody has worked in yet,
 * the topmost of the centre counts.
 *
 * <p>A window that is about something else at the moment, such as the important news, does not lead, whatever
 * instrument it keeps for later ({@link PanelState#aboutInstrument()}).
 *
 * <p>A list shows many instruments and never leads by itself. One picked in it does: the followers show it
 * until the user turns to a window that leads. The same holds for the instrument of a leading window that
 * follows from now on: linking it changes nothing, whichever window lies behind it.
 *
 * <p>The followers get a new instrument only when there is a reason: one was picked in a list, another window
 * got the focus, or its instrument changed. So a venue chosen in a follower stays, and after a start the
 * followers show what they showed before.
 *
 * <p>Kept in memory only, for every perspective on its own.
 */
final class ActiveWindows {
    /** What a leading window showed when its instrument went to the followers. */
    private record Lead(String panelId, Selection selection) {
    }

    private static final class Trail {
        /** Selection key worked with last; a new window starts with its instrument. */
        private String key;
        /** The windows the user worked in, the last one first. */
        private final List<String> windows = new ArrayList<>();
        private Lead handed;
        /** {@link #handed} only says what led after a start; the followers kept what was stored. */
        private boolean assumed;
        /**
         * No window leads. The followers show what was picked in a list, or what the window showed that led and
         * follows now; the user has not turned to a leading window since.
         */
        private boolean held;
    }

    private final Map<String, Trail> trails = new HashMap<>();

    /**
     * The user worked with an instrument.
     *
     * @param key     the selection key it is kept under; null when the window is about something else at the moment
     * @param panelId the window it happened in; null for lists, chat and tools
     */
    synchronized void worked(WorkspaceState state, String key, String panelId) {
        Trail trail = trail(state.perspectiveId());
        // A window without an instrument does not take the focus away from the last one that has one.
        if (key != null && state.selection(key).isPresent()) trail.key = key;
        PanelState panel = panelId == null ? null : state.panel(panelId).orElse(null);
        if (panel == null || !panel.kind().instrumentBound()) return;
        trail.windows.remove(panelId);
        trail.windows.addFirst(panelId);
        if (trail.assumed) trail.handed = null;
        trail.assumed = false;
        // A click into one of the followers changes nothing: they keep what they show.
        if (leads(state, panel) && state.selection(panel.selectionGroup()).isPresent()) trail.held = false;
    }

    /** A window follows from now on, or is about something else. If it was the one that led, none takes its place: its instrument stays. */
    synchronized void follows(String perspectiveId, String panelId) {
        Trail trail = trail(perspectiveId);
        if (trail.handed != null && trail.handed.panelId().equals(panelId)) trail.held = true;
    }

    /** A window that follows has brought the instrument itself, with a tab that had kept it: it holds like one picked in a list. */
    synchronized void brought(String perspectiveId) {
        Trail trail = trail(perspectiveId);
        trail.key = WorkspaceState.FOCUS_GROUP;
        trail.held = true;
    }

    /** The instrument came along from another perspective and is what the followers show now. */
    synchronized void arrived(String perspectiveId) {
        trail(perspectiveId).key = WorkspaceState.FOCUS_GROUP;
    }

    synchronized void forget(String perspectiveId) {
        trails.remove(perspectiveId);
    }

    /** The instrument in focus of a perspective: the one worked with last, else that of the leading window. */
    synchronized Optional<Selection> inFocus(WorkspaceState state) {
        Trail trail = trail(state.perspectiveId());
        return Optional.ofNullable(trail.key).flatMap(state::selection)
                .or(() -> leader(state, trail, Set.of()).flatMap(panel -> state.selection(panel.selectionGroup())))
                .or(() -> state.selection(WorkspaceState.FOCUS_GROUP))
                .or(() -> state.selection(WorkspaceState.DEFAULT_GROUP));
    }

    /**
     * The window the linked ones follow; empty while none leads, also because the last instrument was picked in
     * a list, or because the window that led is linked itself now.
     *
     * @param waiting selection keys whose stored instrument is not resolved yet: a window waiting for its
     *                instrument leads as soon as it is there
     */
    synchronized Optional<PanelState> leader(WorkspaceState state, Set<String> waiting) {
        Trail trail = trail(state.perspectiveId());
        return trail.held ? Optional.empty() : leader(state, trail, waiting);
    }

    /**
     * What the followers go by from now on.
     *
     * @param selection what they shall show; null when they show it already
     * @param panelId   the window it comes from; null when it was picked in a list
     */
    record HandOver(Selection selection, String panelId) {
    }

    /**
     * What the followers shall show from now on; empty while nothing changed for them.
     *
     * @param picked the user just picked an instrument in a list
     */
    synchronized Optional<HandOver> handOver(WorkspaceState state, boolean picked, Set<String> waiting) {
        Trail trail = trail(state.perspectiveId());
        if (picked) trail.held = true;
        Selection shown = state.selection(WorkspaceState.FOCUS_GROUP).orElse(null);
        boolean settled = shown != null || waiting.contains(WorkspaceState.FOCUS_GROUP);
        PanelState leader = leader(state, waiting).orElse(null);
        Selection leading = leader == null ? null : state.selection(leader.selectionGroup()).orElse(null);
        if (leading == null) {
            trail.handed = null;
            trail.assumed = false;
            boolean fill = leader == null && !settled;
            return picked || fill ? state.selection(WorkspaceState.DEFAULT_GROUP).map(selection -> handOver(selection, shown, null))
                    : Optional.empty();
        }
        Lead lead = new Lead(leader.panelId(), leading);
        if (lead.equals(trail.handed)) return Optional.empty();
        // After a start nobody has worked in a window yet; what was stored for the followers counts.
        trail.assumed = trail.handed == null && settled && !trail.windows.contains(leader.panelId());
        trail.handed = lead;
        return trail.assumed ? Optional.empty() : Optional.of(handOver(leading, shown, leader.panelId()));
    }

    private static HandOver handOver(Selection selection, Selection shown, String panelId) {
        return new HandOver(selection.equals(shown) ? null : selection, panelId);
    }

    private static Optional<PanelState> leader(WorkspaceState state, Trail trail, Set<String> waiting) {
        for (String panelId : trail.windows) {
            Optional<PanelState> panel = state.panel(panelId).filter(candidate -> leads(state, candidate)
                    && state.selection(candidate.selectionGroup()).isPresent());
            if (panel.isPresent()) return panel;
        }
        return state.fromBackToFront().stream().filter(panel -> state.inCenter(panel.panelId()) && leads(state, panel)
                        && (state.selection(panel.selectionGroup()).isPresent() || waiting.contains(panel.selectionGroup())))
                .reduce((first, last) -> last);
    }

    private static boolean leads(WorkspaceState state, PanelState panel) {
        return panel.kind().instrumentBound() && panel.aboutInstrument() && !panel.followsFocus() && state.onScreen(panel);
    }

    private Trail trail(String perspectiveId) {
        return trails.computeIfAbsent(perspectiveId, id -> new Trail());
    }
}
