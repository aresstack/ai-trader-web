package com.aresstack.aitrader.domain.trading.derivative;

/**
 * Product kinds the system can tell apart. Only kinds with a verified model are ever valued. The
 * names are stored with trade plans; add new kinds, never rename one.
 */
public enum ProductType {
    CLASSIC_CALL("Call", true, false),
    CLASSIC_PUT("Put", false, false),
    /** Call with a cap: pays the difference between underlying and strike up to the cap. */
    DISCOUNT_CALL("Discount-Call", true, false),
    DISCOUNT_PUT("Discount-Put", false, false),
    /** Knock-out product, long: ends when the underlying touches the barrier. */
    TURBO_LONG("Turbo Long", true, true),
    TURBO_SHORT("Turbo Short", false, true),
    /** Multiplies every daily move by a constant factor. */
    FACTOR_LONG("Faktor Long", true, false),
    FACTOR_SHORT("Faktor Short", false, false),
    /** The underlying at a reduced price, with the payout limited by a cap. */
    DISCOUNT_CERTIFICATE("Discount-Zertifikat", true, false),
    /** The underlying plus a bonus as long as it never touches the barrier; often with a cap. */
    BONUS_CERTIFICATE("Bonus-Zertifikat", true, false),
    /** A bonus certificate for falling prices; the barrier lies above. */
    REVERSE_BONUS_CERTIFICATE("Reverse-Bonus-Zertifikat", false, false),
    /** Pays back early with a yield when the underlying stands high enough on an observation day. */
    EXPRESS_CERTIFICATE("Express-Zertifikat", true, false),
    /** A bond with a fixed coupon that pays back in shares when the underlying ends below the strike. */
    REVERSE_CONVERTIBLE("Aktienanleihe", true, false),
    /** Pays back at least the protected amount and takes part in rising prices. */
    CAPITAL_PROTECTION("Kapitalschutz-Zertifikat", true, false),
    /** Takes part in gains above the strike with more than one to one. */
    OUTPERFORMANCE_CERTIFICATE("Outperformance-Zertifikat", true, false),
    /** Takes part with leverage between strike and cap, one to one below and not at all above. */
    RANGE_CERTIFICATE("Bandbreiten-Zertifikat", true, false),
    /** Follows an index or another single underlying one to one. */
    INDEX_CERTIFICATE("Index-Zertifikat", true, false),
    /** Follows a basket of several shares one to one. */
    BASKET_CERTIFICATE("Basket-Zertifikat", true, false),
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

    /** Whether the product ends early at a barrier. A bonus certificate loses its bonus there, but lives on. */
    public boolean hasBarrier() {
        return barrier;
    }

    /** Whether the kind is a warrant whose payout a cap limits. */
    public boolean capped() {
        return this == DISCOUNT_CALL || this == DISCOUNT_PUT;
    }

    /** Whether the loss of a small move is a multiple of the underlying's: warrants, knock-out and factor products. */
    public boolean leveraged() {
        return switch (this) {
            case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT, TURBO_LONG, TURBO_SHORT, FACTOR_LONG, FACTOR_SHORT -> true;
            default -> false;
        };
    }

    /**
     * The product group a fee tariff names for this kind: {@code "WARRANT"}, {@code "KNOCK_OUT"}, {@code "CERTIFICATE"}
     * or {@code "SHARE"}; empty for an unknown kind, so a tariff that depends on the group answers
     * "unknown" instead of a guessed fee. Every fee request uses this one mapping. Knock-outs are a group of their own
     * because German law forbids banks to reduce their fees since June 2026.
     */
    public String tariffGroup() {
        return switch (this) {
            case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT -> "WARRANT";
            case TURBO_LONG, TURBO_SHORT -> "KNOCK_OUT";
            case FACTOR_LONG, FACTOR_SHORT, DISCOUNT_CERTIFICATE, BONUS_CERTIFICATE, REVERSE_BONUS_CERTIFICATE,
                 EXPRESS_CERTIFICATE, REVERSE_CONVERTIBLE, CAPITAL_PROTECTION, OUTPERFORMANCE_CERTIFICATE, RANGE_CERTIFICATE,
                 INDEX_CERTIFICATE, BASKET_CERTIFICATE, OTHER_CERTIFICATE -> "CERTIFICATE";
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
        if (type.contains("knock") || type.contains("turbo") || type.contains("mini-future") || type.contains("mini future")) return "KNOCK_OUT";
        if (type.contains("optionsschein") || type.contains("warrant")) return "WARRANT";
        if (type.contains("zertifikat") || type.contains("certificate") || type.contains("aktienanleihe")
                || type.contains("strukturiertes produkt")) return "CERTIFICATE";
        if (type.contains("aktie") || type.contains("share") || type.contains("stock")) return "SHARE";
        return "";
    }

    /** Whether a tariff group stands for products a bank issues on another security, not for the security itself. */
    public static boolean issued(String tariffGroup) {
        return tariffGroup.equals("WARRANT") || tariffGroup.equals("KNOCK_OUT") || tariffGroup.equals("CERTIFICATE");
    }

    /** The tariff group of a product: from its terms when they name its kind, otherwise from the provider's category text. */
    public static String tariffGroupOf(ProductType type, String categoryText) {
        return type == null || type == UNKNOWN ? tariffGroupOf(categoryText) : type.tariffGroup();
    }
}
