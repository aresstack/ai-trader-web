package demo.ui.fx.sound;

/**
 * The instruments the melody can be played on. Each is a General MIDI program, counted from 0, so that every
 * sound bank has it.
 */
public enum MelodyInstrument {
    E_PIANO(4, "E-Piano", false),
    PIANO(0, "Klavier", false),
    VIBRAPHONE(11, "Vibraphon", false),
    MARIMBA(12, "Marimba", false),
    GUITAR(24, "Gitarre", false),
    HARP(46, "Harfe", false),
    CELLO(42, "Cello", true),
    CLARINET(71, "Klarinette", true),
    FLUTE(73, "Flöte", true);

    private final int program;
    private final String label;
    private final boolean sustained;

    MelodyInstrument(int program, String label, boolean sustained) {
        this.program = program;
        this.label = label;
        this.sustained = sustained;
    }

    /** The General MIDI program, counted from 0. */
    public int program() {
        return program;
    }

    /** The name for the user. */
    public String label() {
        return label;
    }

    /**
     * Whether a note sounds on for as long as it is held, as bowed and blown instruments do. Such a note is let
     * go early, so that no tone ever stands in the room; struck and plucked ones die away by themselves.
     */
    public boolean sustained() {
        return sustained;
    }
}
