package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.List;

/**
 * The submenus of "Fenster öffnen". Every {@link PanelKind} names its group in its declaration, so a
 * new view cannot be added without deciding where it is found in the menu. The order of the
 * constants is the order of the submenus; within a group the views keep their declaration order.
 */
public enum PanelGroup {
    /** Prices of one instrument or a list of them: chart, quotes, venues, order book. */
    PRICES("Kurse und Charts"),
    /** The market as a whole: indexes, sectors, calendar, world. */
    MARKET("Markt"),
    /** What is known and said about one security, and tools that interpret it. */
    ANALYSIS("Analyse und Nachrichten"),
    /** Finding instruments: search, screeners, derivative finders. */
    FINDERS("Suche und Screener"),
    /** Orders, holdings, plans, strategies and their evaluation. */
    TRADING("Handel und Depot"),
    /** Learning the trade and the program: lessons, glossary, help. */
    LEARNING("Lernen und Hilfe");

    private final String label;

    PanelGroup(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The views this submenu offers, in declaration order; views without a menu entry are left out. */
    public List<PanelKind> kinds() {
        List<PanelKind> kinds = new ArrayList<>();
        for (PanelKind kind : PanelKind.values()) {
            if (kind.group() == this && kind.inMenu()) kinds.add(kind);
        }
        return List.copyOf(kinds);
    }
}
