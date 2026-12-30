package com.aresstack.aitrader.analysis.pattern;

/** How much a shape may differ from the textbook and still count as the pattern: a ready set of all tolerances. */
public enum PatternStrictness {
    /** The bare definitions: every candle and every four swing points that fit them, whatever stands around. */
    LOOSE("loose", "Locker"),
    /** The same definitions where they mean something: large enough to be seen, at the end of a move, cleanly shaped. */
    NORMAL("normal", "Normal"),
    /** Only clear examples. */
    STRICT("strict", "Streng");

    private final String id;
    private final String label;

    PatternStrictness(String id, String label) {
        this.id = id;
        this.label = label;
    }

    /** Stable key for settings. */
    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    /** The one with this id; the normal one for anything unknown. */
    public static PatternStrictness byId(String id) {
        for (PatternStrictness strictness : values()) if (strictness.id.equals(id)) return strictness;
        return NORMAL;
    }
}
