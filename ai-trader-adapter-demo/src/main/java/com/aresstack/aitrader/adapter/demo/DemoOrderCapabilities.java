package com.aresstack.aitrader.adapter.demo;

import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft.Restriction;
import com.aresstack.aitrader.domain.OrderDraft.Type;
import com.aresstack.aitrader.domain.OrderDraft.Validity;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Synthetic venue profiles for UI development and tests. They mirror the kinds of differences
 * real venues show (exchange with every form, off-exchange venue without stops, venue with
 * end-of-month validity only) but are not the rules of any real venue.
 */
public final class DemoOrderCapabilities implements OrderCapabilitiesPort {
    private static final String NOTE = "Synthetische Demo-Fähigkeiten, keine Regeln eines echten Handelsplatzes.";
    private static final List<OrderCapabilities.PriceStep> TICKS = List.of(
            new OrderCapabilities.PriceStep(BigDecimal.ZERO, new BigDecimal("0.001")),
            new OrderCapabilities.PriceStep(BigDecimal.ONE, new BigDecimal("0.01")),
            new OrderCapabilities.PriceStep(new BigDecimal("100"), new BigDecimal("0.05")));

    /** Every form: basic types, trailing stop, OCO, follow-up orders, IOC/FOK. */
    public static final OrderCapabilities EXCHANGE = new OrderCapabilities(OrderCapabilities.Source.SYNTHETIC, NOTE,
            Set.of(Type.values()), Set.of(Validity.GOOD_FOR_DAY, Validity.GOOD_TILL_DATE, Validity.GOOD_TILL_CANCELLED),
            Set.of(Restriction.IMMEDIATE_OR_CANCEL, Restriction.FILL_OR_KILL), BigDecimal.ONE, BigDecimal.ONE, TICKS,
            new OrderCapabilities.TrailingLimits(new BigDecimal("0.01"), new BigDecimal("1000"), new BigDecimal("0.01")),
            new OrderCapabilities.TrailingLimits(new BigDecimal("0.5"), new BigDecimal("50"), new BigDecimal("0.1")),
            true);

    /** Off-exchange venue: market and limit only, valid for the day or until a date. */
    public static final OrderCapabilities OFF_EXCHANGE = new OrderCapabilities(OrderCapabilities.Source.SYNTHETIC, NOTE,
            Set.of(Type.MARKET, Type.LIMIT), Set.of(Validity.GOOD_FOR_DAY, Validity.GOOD_TILL_DATE), Set.of(),
            BigDecimal.ONE, BigDecimal.ONE, TICKS, null, null, false);

    /** Regional exchange: stops and percent trailing stops, validity until end of month only. */
    public static final OrderCapabilities REGIONAL = new OrderCapabilities(OrderCapabilities.Source.SYNTHETIC, NOTE,
            Set.of(Type.MARKET, Type.LIMIT, Type.STOP, Type.STOP_LIMIT, Type.TRAILING_STOP),
            Set.of(Validity.GOOD_FOR_DAY, Validity.END_OF_MONTH), Set.of(), BigDecimal.ONE, BigDecimal.ONE, TICKS,
            null, new OrderCapabilities.TrailingLimits(BigDecimal.ONE, new BigDecimal("30"), new BigDecimal("0.5")),
            false);

    private final Map<String, OrderCapabilities> byExchange;

    public DemoOrderCapabilities() {
        this(Map.of("XETRA", EXCHANGE, "OTC", OFF_EXCHANGE, "REGIONAL", REGIONAL));
    }

    /** Profiles keyed by exchange id (case-insensitive); other venues stay unknown. */
    public DemoOrderCapabilities(Map<String, OrderCapabilities> byExchange) {
        this.byExchange = Map.copyOf(Objects.requireNonNull(byExchange, "byExchange"));
    }

    @Override public OrderCapabilities capabilities(Listing listing) {
        Objects.requireNonNull(listing, "listing");
        return byExchange.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(listing.exchangeId()))
                .map(Map.Entry::getValue).findFirst()
                .orElseGet(() -> OrderCapabilities.unknown("Für diesen Demo-Handelsplatz sind keine Fähigkeiten hinterlegt."));
    }
}
