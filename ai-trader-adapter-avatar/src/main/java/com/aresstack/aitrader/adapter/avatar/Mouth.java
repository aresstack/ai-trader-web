package com.aresstack.aitrader.adapter.avatar;

/** The shapes a mouth takes while speaking; each stands for a group of sounds that look alike. */
public enum Mouth {
    /** Wide open, as in "Vater". */
    AA("viseme_AA"),
    /** Spread, as in "Sie" and "See". */
    EE("viseme_EE"),
    /** Rounded, as in "Boot" and "Buch". */
    OO("viseme_OO"),
    /** Lower lip at the teeth, as in "Frau" and "Wasser". */
    FV("viseme_FV"),
    /** Lips closed, as in "Mama", "Bahn" and "Post". */
    MBP("viseme_MBP"),
    /** Slightly open and relaxed, as the unstressed e in "bitte" and most consonants in passing. */
    UH("viseme_UH");

    private final String shape;

    Mouth(String shape) {
        this.shape = shape;
    }

    /** The name of the shape in the figure's file. */
    public String shape() {
        return shape;
    }
}
