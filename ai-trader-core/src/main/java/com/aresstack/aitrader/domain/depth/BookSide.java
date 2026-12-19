package com.aresstack.aitrader.domain.depth;

/** Side of the market order book: bids (Geld) or asks (Brief). */
public enum BookSide {
    BID("Geld"),
    ASK("Brief");

    private final String label;

    BookSide(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
