package com.aresstack.aitrader.application.workspace;

import java.util.Optional;

/**
 * The lasting links between windows: windows with the same colour show the same instrument, in every
 * perspective and whichever window has the focus. The first four are the groups of the old ProTrader.
 */
public enum ColourGroup {
    YELLOW("GELB", "Gelb"),
    RED("ROT", "Rot"),
    BLUE("BLAU", "Blau"),
    GREEN("GRUEN", "Grün"),
    ORANGE("ORANGE", "Orange"),
    VIOLET("VIOLETT", "Violett"),
    TURQUOISE("TUERKIS", "Türkis"),
    PINK("ROSA", "Rosa");

    private final String id;
    private final String label;

    ColourGroup(String id, String label) {
        this.id = id;
        this.label = label;
    }

    /** The selection group the windows of this colour are linked to; stored files use the same name. */
    public String id() {
        return id;
    }

    /** The colour as the user reads it. */
    public String label() {
        return label;
    }

    /**
     * A selection group by its name of today: before the colours there were the groups B and C, which stored
     * files and assistants may still name. Anything else, also null, stays as it is.
     */
    public static String current(String group) {
        return "B".equals(group) ? YELLOW.id : "C".equals(group) ? RED.id : group;
    }

    /** The colour a selection group stands for; empty for any other group and for null. */
    public static Optional<ColourGroup> of(String group) {
        for (ColourGroup colour : values()) {
            if (colour.id.equals(group)) return Optional.of(colour);
        }
        return Optional.empty();
    }
}
