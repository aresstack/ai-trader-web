package com.aresstack.aitrader.domain.journal;

/** What kind of paper a trade was made with, as the journal tells them apart. */
public enum JournalProduct {
    SHARE("Aktien"), WARRANT("Optionsscheine"), CERTIFICATE("Zertifikate und Knock-outs"), FUND("Fonds und ETFs"), OTHER("Andere Papiere");

    private final String label;

    JournalProduct(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
