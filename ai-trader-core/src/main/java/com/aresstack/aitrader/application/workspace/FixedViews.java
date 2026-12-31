package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.List;

/**
 * The settings of a window whose tabs are views of one and the same instrument, such as "Unternehmen". Each view is there
 * once and has a fixed name. It stands in the window or in another one it was taken out to, and always shows the
 * instrument of the window it stands in. A tab with an instrument and a link of its own, which the user opens and closes,
 * is a {@link PanelTab} instead.
 *
 * <p>Whoever moves tabs ({@link TabMoves}), stores them or draws their row knows a view by its name only. So the tabs of
 * another kind of window can be taken out as soon as its settings are such ones.
 */
public interface FixedViews {
    /** Every view such a window has, in the order in which they stand in a new one. */
    List<String> allViews();

    /** The views that stand in this window, from left to right; at least one. */
    List<String> views();

    /** The view in front, one of {@link #views()}. */
    String view();

    /** What the user reads on the tab of a view. */
    String label(String view);

    /**
     * The same settings with other views in the window.
     *
     * @param front the one in front; the first one when it is not among them
     */
    PanelSettings withViews(List<String> views, String front);

    /** Whether every view stands in this window. */
    default boolean whole() {
        return views().containsAll(allViews());
    }

    /**
     * The views with one more. Without a place of its own it goes behind the nearest one it follows in a new window, so that
     * one that was taken out finds its way back.
     *
     * @param index its place among the others; negative for none
     */
    default List<String> viewsWith(String view, int index) {
        List<String> updated = new ArrayList<>(views());
        updated.remove(view);
        List<String> usual = allViews();
        int place = index;
        for (int before = usual.indexOf(view) - 1; before >= 0 && place < 0; before--) {
            int at = updated.indexOf(usual.get(before));
            if (at >= 0) place = at + 1;
        }
        updated.add(Math.clamp(place, 0, updated.size()), view);
        return updated;
    }
}
