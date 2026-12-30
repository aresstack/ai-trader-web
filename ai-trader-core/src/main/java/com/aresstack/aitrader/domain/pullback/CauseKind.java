package com.aresstack.aitrader.domain.pullback;

import java.util.Locale;
import java.util.Optional;

/** The kinds of reasons a price falls for. */
public enum CauseKind {
    EARNINGS("earnings", "Quartalszahlen", Reach.COMPANY),
    GUIDANCE("guidance", "Ausblick gesenkt", Reach.LASTING),
    DOWNGRADE("downgrade", "Analysten herabgestuft", Reach.COMPANY),
    /** The company itself cannot pay, or says that it may soon not be able to. */
    INSOLVENCY("insolvency", "Insolvenz oder Geldnot", Reach.LASTING),
    /** Its own figures cannot be relied on: restated, delayed, refused by the auditor. */
    ACCOUNTS("accounts", "Zweifel an der Bilanz", Reach.LASTING),
    SHORT_SELLER("short_seller", "Leerverkäufer", Reach.COMPANY),
    /** A study that failed or an approval that was refused. */
    DRUG("drug", "Rückschlag bei Medikament", Reach.LASTING),
    ORDER_LOST("order_lost", "Auftrag oder Kunde verloren", Reach.LASTING),
    DIVIDEND_CUT("dividend_cut", "Dividende gekürzt", Reach.LASTING),
    WRITE_DOWN("write_down", "Abschreibung", Reach.COMPANY),
    LEGAL("legal", "Recht und Behörden", Reach.LASTING),
    POLITICS("politics", "Zölle und Politik", Reach.COMPANY),
    CAPITAL("capital", "Kapitalerhöhung", Reach.LASTING),
    DEAL("deal", "Übernahme geplatzt", Reach.COMPANY),
    /** It buys another company, which costs money or new shares. */
    PURCHASE("purchase", "Zukauf", Reach.COMPANY),
    MANAGEMENT("management", "Wechsel an der Spitze", Reach.COMPANY),
    INSIDER("insider", "Insiderverkäufe", Reach.COMPANY),
    /** An accident, a cyber attack, an outage, a strike, a halted production. */
    INCIDENT("incident", "Unfall oder Störung", Reach.COMPANY),
    /** A product, a delivery or a project comes later. */
    DELAY("delay", "Verzögerung", Reach.COMPANY),
    /** What a rival does or reports. */
    COMPETITION("competition", "Konkurrenz", Reach.COMPANY),
    INDEX_EXIT("index_exit", "Abstieg aus dem Index", Reach.COMPANY),
    /** A part of the company becomes a share of its own; what went with it is no loss. */
    SPIN_OFF("spin_off", "Abspaltung", Reach.COMPANY),
    SECTOR("sector", "Branche", Reach.PASSING),
    MARKET("market", "Gesamtmarkt", Reach.PASSING),
    /** The price without the dividend, on the day after it was earned. */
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

    /** Whether shareholders may lose everything over it; it must never be said of the wrong company. */
    public boolean grave() {
        return this == INSOLVENCY || this == ACCOUNTS;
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
