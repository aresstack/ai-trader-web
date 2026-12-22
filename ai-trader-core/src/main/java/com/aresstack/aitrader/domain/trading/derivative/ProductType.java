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

    /**
     * The product group a fee tariff names for this kind: {@code "WARRANT"}, {@code "CERTIFICATE"}
     * or {@code "SHARE"}; empty for an unknown kind, so a tariff that depends on the group answers
     * "unknown" instead of a guessed fee. Every fee request uses this one mapping.
     */
    public String tariffGroup() {
        return switch (this) {
            case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT -> "WARRANT";
            case TURBO_LONG, TURBO_SHORT, OTHER_CERTIFICATE -> "CERTIFICATE";
            case UNDERLYING -> "SHARE";
            case UNKNOWN -> "";
        };
    }

    /**
     * The tariff group read from a provider's category text, e.g. "Optionsschein"; empty when the
     * text does not tell. Used when a product has no terms yet.
     */
    public static String tariffGroupOf(String categoryText) {
        String type = categoryText == null ? "" : categoryText.toLowerCase(java.util.Locale.ROOT);
        if (type.contains("optionsschein") || type.contains("warrant")) return "WARRANT";
        if (type.contains("zertifikat") || type.contains("certificate") || type.contains("knock")) return "CERTIFICATE";
        if (type.contains("aktie") || type.contains("share") || type.contains("stock")) return "SHARE";
        return "";
    }
}
