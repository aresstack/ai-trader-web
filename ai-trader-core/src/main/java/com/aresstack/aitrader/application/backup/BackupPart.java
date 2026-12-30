package com.aresstack.aitrader.application.backup;

/**
 * The user's own data by kind, in the words and the order a preview names them. A kind is also the smallest
 * thing that can be brought back on its own.
 */
public enum BackupPart {
    WATCHLISTS("Watchlists"),
    DRAWINGS("Zeichnungen"),
    ALERTS("Kursalarme"),
    PRACTICE("Übungskonto"),
    JOURNAL("Tagebuch"),
    IDEAS("Ideen, Notizen und Analysen"),
    TRADING("Handelspläne und Auswertungen"),
    CONVERSATIONS("Gespräche mit den Beratern"),
    SCHOOL("Trading-Schule"),
    /** Figures and ratings of companies as they were read over time; nobody delivers the earlier ones again. */
    COMPANIES("Gesammelte Firmendaten"),
    WINDOWS("Angaben in einzelnen Fenstern"),
    SETTINGS("Einstellungen und Arbeitsflächen");

    private final String label;

    BackupPart(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
