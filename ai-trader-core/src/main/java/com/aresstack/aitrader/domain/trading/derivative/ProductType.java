package com.aresstack.aitrader.domain.trading.derivative;

/** Product kinds the system can tell apart. Only kinds with a verified model are ever valued. */
public enum ProductType {
    CLASSIC_CALL("Call", true, false),
    CLASSIC_PUT("Put", false, false),
    /** Call with a cap: pays the difference between underlying and strike up to the cap. */
    DISCOUNT_CALL("Discount-Call", true, false),
    DISCOUNT_PUT("Discount-Put", false, false),
    /** Knock-out product, long: ends when the underlying touches the barrier. */
    TURBO_LONG("Turbo Long", true, true),
    TURBO_SHORT("Turbo Short", false, true),
    /** The underlying itself, unlevered, for comparison with equal capital. */
    UNDERLYING("Basiswert", true, false),
    OTHER_CERTIFICATE("Zertifikat", true, false),
    UNKNOWN("unbekannt", true, false);

    private final String label;
    private final boolean gainsWhenUnderlyingRises;
    private final boolean barrier;

    ProductType(String label, boolean gainsWhenUnderlyingRises, boolean barrier) {
        this.label = label;
        this.gainsWhenUnderlyingRises = gainsWhenUnderlyingRises;
        this.barrier = barrier;
    }

    public String label() {
        return label;
    }

    public boolean gainsWhenUnderlyingRises() {
        return gainsWhenUnderlyingRises;
    }

    /** Whether the product ends early at a barrier. */
    public boolean hasBarrier() {
        return barrier;
    }

    public boolean capped() {
        return this == DISCOUNT_CALL || this == DISCOUNT_PUT;
    }
}
