package com.aresstack.aitrader.domain.news;

/** How an entry relates to the comdirect feed after the comparison. */
public enum NewsExclusivity {
    /** Only carried by comdirect. */
    COMDIRECT_ONLY("comdirect"),
    /** Carried by comdirect and by the additional source. */
    SHARED("beide Quellen"),
    /** Only in the additional source, and the comdirect feed covered the same time. */
    ADDITIONAL("zusätzlich"),
    /** Only in the additional source, but the comdirect feed could not be compared for that time. */
    UNVERIFIED("Abgleich unvollständig");

    private final String label;

    NewsExclusivity(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
