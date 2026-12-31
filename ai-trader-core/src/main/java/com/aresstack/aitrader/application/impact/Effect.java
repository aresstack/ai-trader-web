package com.aresstack.aitrader.application.impact;

/** What an event means for a business. */
public enum Effect {
    HELPS("Rückenwind", "gewinnt"), HURTS("Gegenwind", "leidet"),
    /** Some of it helps, some of it hurts. */
    MIXED("gemischt", "gemischt"),
    /** The reports name the company, but no rule says what it means for it. */
    OPEN("offen", "offen");

    private final String label;
    private final String verb;

    Effect(String label, String verb) {
        this.label = label;
        this.verb = verb;
    }

    /** "Rückenwind", "Gegenwind", "gemischt", "offen". */
    public String label() {
        return label;
    }

    /** "gewinnt", "leidet", "gemischt", "offen". */
    public String verb() {
        return verb;
    }

    /** Tells it apart without a colour; those belong to prices. */
    public String arrow() {
        return switch (this) {
            case HELPS -> "↗";
            case HURTS -> "↘";
            case MIXED -> "↔";
            case OPEN -> "–";
        };
    }

    /** The effect when the event goes the other way. */
    public Effect opposite() {
        return this == HELPS ? HURTS : this == HURTS ? HELPS : this;
    }

    static Effect of(String sign) {
        return switch (sign) {
            case "+" -> HELPS;
            case "-" -> HURTS;
            case "±" -> MIXED;
            default -> throw new IllegalArgumentException("Unbekannte Wirkung: " + sign);
        };
    }
}
