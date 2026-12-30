package com.aresstack.aitrader.application.sources;

/**
 * What a source waits for before it can deliver, or what would help after a refusal.
 *
 * @param text the reason in words for the user; empty for {@link #NOTHING}
 */
public record SourceNeed(Kind kind, String text) {
    /** What only the user can do about it; the window offers exactly this step. */
    public enum Kind {
        NOTHING(""),
        /** The user switched the source off; that is a choice, not a fault. */
        SWITCHED_OFF("wieder einschalten"),
        /** An access key is missing or was refused. */
        KEY("Schlüssel eintragen"),
        /** KeePass holds the key, but is not open or not paired. */
        KEEPASS("KeePass öffnen"),
        /** The broker's login. */
        LOGIN("bei comdirect anmelden"),
        /** The contact line the SEC asks for. */
        CONTACT("Kontaktangabe eintragen"),
        /** An address or a selection that has to be set up. */
        SETUP("einrichten");

        private final String step;

        Kind(String step) {
            this.step = step;
        }

        /** The step in the user's words; empty when there is none. */
        public String step() {
            return step;
        }
    }

    public static final SourceNeed NOTHING = new SourceNeed(Kind.NOTHING, "");

    public SourceNeed {
        kind = kind == null ? Kind.NOTHING : kind;
        text = text == null ? "" : text.strip();
    }

    public boolean missing() {
        return kind != Kind.NOTHING;
    }
}
