package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.sound.LongTermCharacter;

/**
 * The instrument of the lead voice, given by the long course of the share: five warm colours that the ear
 * tells apart by how they are struck and how they fade, none of them from the family of a side role. No
 * instrument judges; a falling share sounds as warm as a rising one.
 */
public enum LeadInstrument {
    NYLON_GUITAR("Nylongitarre", 24, false, 200),
    MARIMBA("Marimba", 12, false, 200),
    ACCORDION("Akkordeon", 21, true, 200),
    /** Its soft attack blurs fast steps: at most four notes a second in the overture. */
    FRENCH_HORN("Waldhorn", 60, true, 250),
    ELECTRIC_PIANO("E-Piano", 4, false, 200);

    private final String label;
    private final int program;
    private final boolean sustained;
    private final int overtureStep;

    LeadInstrument(String label, int program, boolean sustained, int overtureStep) {
        this.label = label;
        this.program = program;
        this.sustained = sustained;
        this.overtureStep = overtureStep;
    }

    /** Name for the user. */
    public String label() {
        return label;
    }

    /** General MIDI program, counted from 0. */
    public int program() {
        return program;
    }

    /** Whether a held note keeps sounding; such a note is let go after two seconds at the latest. */
    public boolean sustained() {
        return sustained;
    }

    /** Milliseconds from one note of the overture to the next. */
    public int overtureStep() {
        return overtureStep;
    }

    /**
     * Six kinds of course, five colours: valley and recovery is recognised as a course of its own and shares
     * the horn with the lasting fall it came out of; the running trend gives it the major scale.
     */
    public static LeadInstrument of(LongTermCharacter.Kind kind) {
        return switch (kind) {
            case STEADY_RISE -> NYLON_GUITAR;
            case PENDULUM -> MARIMBA;
            case STEEP_RISE -> ACCORDION;
            case DECAY, RECOVERY -> FRENCH_HORN;
            case NEUTRAL -> ELECTRIC_PIANO;
        };
    }
}
