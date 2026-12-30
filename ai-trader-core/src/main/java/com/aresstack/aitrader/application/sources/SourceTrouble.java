package com.aresstack.aitrader.application.sources;

/**
 * A source that could not be asked or that refused, together with what would help. Unlike any other failure
 * it names a step the user can take, so the window can offer it instead of only reporting the refusal.
 */
public class SourceTrouble extends IllegalStateException {
    private final SourceNeed.Kind help;
    private final boolean asked;

    /** @param asked false when nothing was sent because something is missing on this side */
    public SourceTrouble(SourceNeed.Kind help, boolean asked, String message) {
        super(message);
        this.help = help == null ? SourceNeed.Kind.NOTHING : help;
        this.asked = asked;
    }

    /** The source was asked and refused. */
    public static SourceTrouble refused(SourceNeed.Kind help, String message) {
        return new SourceTrouble(help, true, message);
    }

    /** Nothing was sent: the source waits for the user. */
    public static SourceTrouble waiting(SourceNeed.Kind help, String message) {
        return new SourceTrouble(help, false, message);
    }

    public SourceNeed.Kind help() {
        return help;
    }

    public boolean asked() {
        return asked;
    }
}
