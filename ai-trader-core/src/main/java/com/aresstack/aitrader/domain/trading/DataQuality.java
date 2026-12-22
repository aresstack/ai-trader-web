package com.aresstack.aitrader.domain.trading;

/** How far one value can be trusted; shown per field, never guessed. */
public enum DataQuality {
    /** Delivered by the broker in real time. */
    LIVE("Echtzeit"),
    /** Delivered by the provider with a known delay. */
    DELAYED("verzögert"),
    /** Was current once; the source has not confirmed it since. */
    STALE("veraltet"),
    /** Entered by the user, e.g. a cost figure from a broker document. */
    MANUAL("manuell erfasst"),
    /** Calculated by a model; never a broker price. */
    MODEL("Modellwert"),
    /** Produced by a simulation or a replay. */
    SIMULATED("simuliert"),
    /** Synthetic demo or test data. */
    FIXTURE("Demo-Daten"),
    /** No value could be obtained. */
    UNAVAILABLE("nicht verfügbar");

    private final String label;

    DataQuality(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Whether a value of this quality may confirm a signal or carry a new draft. */
    public boolean fresh() {
        return this == LIVE || this == DELAYED || this == SIMULATED || this == FIXTURE;
    }

    /** Whether the value came from a market or the broker at all, as opposed to a model or a person. */
    public boolean observed() {
        return this == LIVE || this == DELAYED || this == STALE;
    }
}
