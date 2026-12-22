package com.aresstack.aitrader.domain.trading;

/** How well one data path is proven; reported per path, never for the system as a whole. */
public enum Verification {
    LIVE_PROVEN("Live belegt"),
    FIXTURE_ONLY("nur Fixture"),
    UNVERIFIED("unverifiziert"),
    MISSING("fehlt");

    private final String label;

    Verification(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
