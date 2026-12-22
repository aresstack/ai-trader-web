package com.aresstack.aitrader.domain.news;

/** Editorial kind of an external item as the source lists it. */
public enum NewsKind {
    NEWS("Nachricht"),
    BLOG("Blog");

    private final String label;

    NewsKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
