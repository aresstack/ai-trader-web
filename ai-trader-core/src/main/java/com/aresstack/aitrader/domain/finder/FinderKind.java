package com.aresstack.aitrader.domain.finder;

/** The two derivative finders a provider may offer; product types within them come from the provider's form. */
public enum FinderKind {
    WARRANTS("Optionsscheine"),
    CERTIFICATES("Zertifikate");

    private final String label;

    FinderKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
