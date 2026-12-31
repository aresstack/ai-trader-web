package com.aresstack.aitrader.application.workspace;

import java.util.Objects;

/** Where a window goes that is made of a tab, see {@link WorkspaceCommand.TakeOutTab}. */
public sealed interface WindowPlace {
    /**
     * The desk chooses: in the middle where there is room, and without any the window the tab comes from gives a part of its
     * own. A tab out of a window beside the main window goes beside it as well.
     */
    record Free() implements WindowPlace { }

    /** In the middle where there is room, also for a tab that was not in the main window. */
    record Middle() implements WindowPlace { }

    /**
     * In the middle beside an open window, which gives half of its place for it. If that is too little for two, the others
     * make room as well; and where there is none at this side, as {@link Middle}.
     */
    record Beside(String panelId, WindowPlaces.Side side) implements WindowPlace {
        public Beside {
            Objects.requireNonNull(panelId, "panelId");
            Objects.requireNonNull(side, "side");
        }
    }

    /** At the side, at this place among the windows of a slot. */
    record Slot(String slot, int index) implements WindowPlace {
        public Slot {
            if (!ToolArrangement.SLOTS.contains(slot)) throw new IllegalArgumentException("Unknown slot: " + slot);
        }
    }

    /**
     * Outside of the main window, e.g. on another screen.
     *
     * @param place where on the screens; null for a place the desk chooses
     */
    record Outside(WindowPlacement place) implements WindowPlace { }
}
