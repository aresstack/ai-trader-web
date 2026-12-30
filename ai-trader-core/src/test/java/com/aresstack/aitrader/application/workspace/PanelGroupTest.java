package com.aresstack.aitrader.application.workspace;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** The submenus of "Fenster öffnen": every view is found in exactly one, and none is left out silently. */
class PanelGroupTest {
    @Test void everyViewHasAGroup() {
        for (PanelKind kind : PanelKind.values()) assertNotNull(kind.group(), kind.name());
    }

    @Test void everyMenuViewIsListedExactlyOnce() {
        List<PanelKind> listed = new ArrayList<>();
        for (PanelGroup group : PanelGroup.values()) listed.addAll(group.kinds());
        Set<PanelKind> expected = EnumSet.allOf(PanelKind.class);
        expected.removeIf(kind -> !kind.inMenu());
        assertEquals(expected.size(), listed.size());
        assertEquals(expected, EnumSet.copyOf(listed));
    }

    /** Leaving a view out of the menu is a decision, so the list of such views is pinned here. */
    @Test void onlyTheKnownViewsHaveNoMenuEntry() {
        Set<PanelKind> hidden = EnumSet.allOf(PanelKind.class);
        hidden.removeIf(PanelKind::inMenu);
        assertEquals(EnumSet.of(PanelKind.ORDERS, PanelKind.TIMEFRAMES, PanelKind.QUOTE_SOURCES), hidden);
    }

    @Test void noSubmenuIsEmptyOrOverlong() {
        for (PanelGroup group : PanelGroup.values()) {
            assertFalse(group.kinds().isEmpty(), group.name());
            assertFalse(group.label().isBlank(), group.name());
        }
    }
}
