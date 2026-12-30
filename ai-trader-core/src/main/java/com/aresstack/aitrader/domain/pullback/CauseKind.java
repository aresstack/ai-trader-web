package com.aresstack.aitrader.domain.pullback;

import java.util.Locale;
import java.util.Optional;

/** The kinds of reasons a price falls for. */
public enum CauseKind {
    EARNINGS("earnings", "Quartalszahlen", Reach.COMPANY),
    GUIDANCE("guidance", "Ausblick gesenkt", Reach.LASTING),
    DOWNGRADE("downgrade", "Analysten herabgestuft", Reach.COMPANY),
    LEGAL("legal", "Recht und Behörden", Reach.LASTING),
    POLITICS("politics", "Zölle und Politik", Reach.COMPANY),
    CAPITAL("capital", "Kapitalerhöhung", Reach.LASTING),
    DEAL("deal", "Übernahme geplatzt", Reach.COMPANY),
    MANAGEMENT("management", "Wechsel an der Spitze", Reach.COMPANY),
    INSIDER("insider", "Insiderverkäufe", Reach.COMPANY),
    SECTOR("sector", "Branche", Reach.PASSING),
    MARKET("market", "Gesamtmarkt", Reach.PASSING),
    DIVIDEND("dividend", "Dividende", Reach.NONE),
    SPLIT("split", "Aktiensplit", Reach.NONE),
    /** A report that fits the time of the fall but names no known kind of reason; it is shown, not interpreted. */
    REPORT("report", "Meldung", Reach.COMPANY);

    /** How far a reason goes into the business itself. */
    public enum Reach {
        /** The company is worth as much as before. */
        NONE,
        /** Others fell too; nothing happened at this company. */
        PASSING,
        /** News of this company. */
        COMPANY,
        /** It changes what the company earns or what a share is worth for longer. */
        LASTING
    }

    private final String id;
    private final String label;
    private final Reach reach;

    CauseKind(String id, String label, Reach reach) {
        this.id = id;
        this.label = label;
        this.reach = reach;
    }

    /** Stable key for files and tools. */
    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public Reach reach() {
        return reach;
    }

    public static Optional<CauseKind> of(String text) {
        String wanted = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        for (CauseKind kind : values()) if (kind.id.equals(wanted) || kind.label.toLowerCase(Locale.ROOT).equals(wanted)) return Optional.of(kind);
        return Optional.empty();
    }
}
