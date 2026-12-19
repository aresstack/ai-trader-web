package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Non-binding order draft. Nothing here is transmitted; which forms a venue accepts is decided
 * separately by {@link OrderCapabilities}. The draft only enforces combinations that are
 * contradictory on their own, independent of any venue.
 */
public final class OrderDraft {
    public enum Side { BUY, SELL }

    public enum Type {
        MARKET(false, false, false),
        LIMIT(true, false, false),
        STOP(false, true, false),
        STOP_LIMIT(true, true, false),
        /** Stop market whose stop follows the price at a fixed distance. */
        TRAILING_STOP(false, false, true),
        /** One-cancels-other: a limit and a stop order of which only one may execute. */
        OCO(true, true, false);

        private final boolean limit;
        private final boolean stop;
        private final boolean trailingOffset;

        Type(boolean limit, boolean stop, boolean trailingOffset) {
            this.limit = limit;
            this.stop = stop;
            this.trailingOffset = trailingOffset;
        }

        public boolean requiresLimit() { return limit; }
        public boolean requiresStop() { return stop; }
        public boolean requiresTrailingOffset() { return trailingOffset; }
        /** Types the established venues have long offered; everything else is an extended form. */
        public boolean basic() { return this == MARKET || this == LIMIT || this == STOP || this == STOP_LIMIT; }
    }

    /** How long the order remains valid; {@code null} on the draft leaves it to the broker's default. */
    public enum Validity { GOOD_FOR_DAY, GOOD_TILL_DATE, GOOD_TILL_CANCELLED, END_OF_MONTH }

    /** Execution restriction for orders that are matched immediately. */
    public enum Restriction { NONE, IMMEDIATE_OR_CANCEL, FILL_OR_KILL }

    private final Listing listing;
    private final Side side;
    private final Type type;
    private final BigDecimal quantity;
    private final BigDecimal limit;
    private final BigDecimal stop;
    private final TrailingOffset trailingOffset;
    private final Validity validity;
    private final LocalDate validUntil;
    private final Restriction restriction;
    private final OrderDraft followUp;

    public OrderDraft(Listing listing, Side side, Type type, BigDecimal quantity,
                      BigDecimal limit, BigDecimal stop, LocalDate validUntil) {
        this(builder(listing, side, type, quantity).limit(limit).stop(stop).validUntil(validUntil));
    }

    private OrderDraft(Builder builder) {
        this.listing = Objects.requireNonNull(builder.listing, "listing");
        this.side = Objects.requireNonNull(builder.side, "side");
        this.type = Objects.requireNonNull(builder.type, "type");
        this.quantity = positive(builder.quantity, "quantity");
        this.limit = type.requiresLimit() || builder.limit == null ? builder.limit : unexpected("Limit");
        this.stop = type.requiresStop() || builder.stop == null ? builder.stop : unexpected("Stop");
        this.trailingOffset = type.requiresTrailingOffset() || builder.trailingOffset == null
                ? builder.trailingOffset : unexpected("Trailing offset");
        this.validUntil = builder.validUntil;
        this.validity = builder.validity == null && validUntil != null ? Validity.GOOD_TILL_DATE : builder.validity;
        this.restriction = builder.restriction == null ? Restriction.NONE : builder.restriction;
        this.followUp = builder.followUp;
        if (type.requiresLimit() && this.limit == null) throw new IllegalArgumentException("Limit price is required.");
        if (type.requiresStop() && this.stop == null) throw new IllegalArgumentException("Stop price is required.");
        if (type.requiresTrailingOffset() && trailingOffset == null) {
            throw new IllegalArgumentException("Trailing offset is required.");
        }
        if (validity == Validity.GOOD_TILL_DATE && validUntil == null) {
            throw new IllegalArgumentException("Valid-until date is required.");
        }
        if (validity != Validity.GOOD_TILL_DATE && validUntil != null) {
            throw new IllegalArgumentException("Valid-until date only applies to good-till-date orders.");
        }
        if (type == Type.OCO) checkOcoPrices();
        if (restriction != Restriction.NONE && type != Type.MARKET && type != Type.LIMIT) {
            throw new IllegalArgumentException("Execution restrictions only apply to market and limit orders.");
        }
        if (followUp != null) checkFollowUp();
    }

    private static <T> T unexpected(String field) {
        throw new IllegalArgumentException(field + " does not apply to this order type.");
    }

    /** The limit takes the profit, the stop limits the loss: sell above/below, buy below/above. */
    private void checkOcoPrices() {
        int relation = limit.compareTo(stop);
        if (side == Side.SELL && relation <= 0) throw new IllegalArgumentException("OCO sell limit must be above the stop.");
        if (side == Side.BUY && relation >= 0) throw new IllegalArgumentException("OCO buy limit must be below the stop.");
    }

    private void checkFollowUp() {
        if (followUp.followUp != null) throw new IllegalArgumentException("A follow-up order cannot have its own follow-up.");
        if (!followUp.type.basic()) {
            throw new IllegalArgumentException("Follow-up orders support market, limit, stop and stop-limit only.");
        }
        if (!listing.instrumentId().equals(followUp.listing.instrumentId())) {
            throw new IllegalArgumentException("Follow-up order must refer to the same instrument.");
        }
    }

    private static BigDecimal positive(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0) throw new IllegalArgumentException(field + " must be positive.");
        return value;
    }

    public static Builder builder(Listing listing, Side side, Type type, BigDecimal quantity) {
        return new Builder(listing, side, type, quantity);
    }

    /** Copy of this draft that can be modified, e.g. when a form field changes. */
    public Builder toBuilder() {
        return builder(listing, side, type, quantity).limit(limit).stop(stop).trailingOffset(trailingOffset)
                .validity(validity).validUntil(validUntil).restriction(restriction).followUp(followUp);
    }

    public Listing listing() { return listing; }
    public Side side() { return side; }
    public Type type() { return type; }
    public BigDecimal quantity() { return quantity; }
    public BigDecimal limit() { return limit; }
    public BigDecimal stop() { return stop; }
    public TrailingOffset trailingOffset() { return trailingOffset; }
    /** Requested validity; {@code null} when the broker default applies. */
    public Validity validity() { return validity; }
    public LocalDate validUntil() { return validUntil; }
    public Restriction restriction() { return restriction; }
    /** Order that becomes active once this one has been executed; {@code null} when none. */
    public OrderDraft followUp() { return followUp; }

    public static final class Builder {
        private final Listing listing;
        private final Side side;
        private final Type type;
        private final BigDecimal quantity;
        private BigDecimal limit;
        private BigDecimal stop;
        private TrailingOffset trailingOffset;
        private Validity validity;
        private LocalDate validUntil;
        private Restriction restriction;
        private OrderDraft followUp;

        private Builder(Listing listing, Side side, Type type, BigDecimal quantity) {
            this.listing = listing;
            this.side = side;
            this.type = type;
            this.quantity = quantity;
        }

        public Builder limit(BigDecimal value) { limit = value; return this; }
        public Builder stop(BigDecimal value) { stop = value; return this; }
        public Builder trailingOffset(TrailingOffset value) { trailingOffset = value; return this; }
        public Builder validity(Validity value) { validity = value; return this; }
        public Builder validUntil(LocalDate value) { validUntil = value; return this; }
        public Builder restriction(Restriction value) { restriction = value; return this; }
        public Builder followUp(OrderDraft value) { followUp = value; return this; }
        public OrderDraft build() { return new OrderDraft(this); }
    }
}
