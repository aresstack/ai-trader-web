package demo.ui.fx.sound;

import java.util.Optional;

/**
 * The sounds an indicator of a chart can be given, as it is given a colour. Each is one instrument that plays
 * three notes: rising and bright when the signal says "up", falling and darker when it says "down", so that
 * the two are told apart within every sound.
 */
public enum IndicatorSound {
    HARP("harfe", "Harfe", 46),
    CHIME("glockenspiel", "Glockenspiel", 9),
    PIANO("klavier", "Klavier", 0),
    MARIMBA("marimba", "Marimba", 12),
    FLUTE("floete", "Flöte", 73),
    STRINGS("streicher", "Gezupfte Streicher", 45),
    HORN("horn", "Horn", 60);

    /** Rising, the notes of a major chord. */
    static final int[] UP = {72, 76, 79};
    /** Falling, the notes of a minor chord, a little lower. */
    static final int[] DOWN = {67, 63, 60};

    private final String id;
    private final String label;
    private final int program;

    IndicatorSound(String id, String label, int program) {
        this.id = id;
        this.label = label;
        this.program = program;
    }

    /** The name under which the choice is stored. */
    public String id() {
        return id;
    }

    /** The name the user reads. */
    public String label() {
        return label;
    }

    /** The instrument, as the synthesizer numbers it. */
    int program() {
        return program;
    }

    public static Optional<IndicatorSound> parse(String id) {
        for (IndicatorSound sound : values()) if (sound.id.equalsIgnoreCase(id)) return Optional.of(sound);
        return Optional.empty();
    }
}
