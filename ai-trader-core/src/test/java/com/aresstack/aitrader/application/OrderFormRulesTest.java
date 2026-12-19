package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderDraft.Restriction;
import com.aresstack.aitrader.domain.OrderDraft.Type;
import com.aresstack.aitrader.domain.OrderDraft.Validity;
import com.aresstack.aitrader.domain.TrailingOffset;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static com.aresstack.aitrader.application.OrderFormRules.Violation.*;
import static org.junit.jupiter.api.Assertions.*;

class OrderFormRulesTest {
    private final OrderFormRules rules = new OrderFormRules();
    private final Listing listing = new Listing(new ListingId("SYN.EX"), "SYN", "EX", "Test", "EUR", BigDecimal.ONE);
    private final Listing otherVenue = new Listing(new ListingId("SYN.OTC"), "SYN", "OTC", "OTC", "EUR", BigDecimal.ONE);
    private final List<OrderCapabilities.PriceStep> ticks = List.of(
            new OrderCapabilities.PriceStep(BigDecimal.ZERO, new BigDecimal("0.01")),
            new OrderCapabilities.PriceStep(new BigDecimal("100"), new BigDecimal("0.05")));
    private final OrderCapabilities exchange = new OrderCapabilities(OrderCapabilities.Source.CONFIRMED, "",
            Set.of(Type.values()), Set.of(Validity.GOOD_FOR_DAY, Validity.GOOD_TILL_DATE),
            Set.of(Restriction.IMMEDIATE_OR_CANCEL), new BigDecimal("5"), new BigDecimal("5"), ticks,
            new OrderCapabilities.TrailingLimits(new BigDecimal("0.10"), new BigDecimal("10"), new BigDecimal("0.05")),
            null, true);
    private final OrderCapabilities offExchange = new OrderCapabilities(OrderCapabilities.Source.CONFIRMED, "",
            Set.of(Type.MARKET, Type.LIMIT), Set.of(Validity.GOOD_FOR_DAY), Set.of(), null, null, List.of(),
            null, null, false);
    private final OrderCapabilities unknown = OrderCapabilities.unknown("nicht verifiziert");

    @Test void offersOnlyWhatTheVenueSupports() {
        var all = rules.options(exchange);
        assertTrue(all.confirmed());
        assertEquals(List.of(Type.values()), all.types());
        assertEquals(List.of(TrailingOffset.Unit.ABSOLUTE), all.trailingUnits());
        assertEquals(List.of(Restriction.NONE, Restriction.IMMEDIATE_OR_CANCEL), all.restrictions());
        assertTrue(all.followUp());

        var otc = rules.options(offExchange);
        assertEquals(List.of(Type.MARKET, Type.LIMIT), otc.types());
        assertFalse(otc.offers(Type.STOP));
        assertFalse(otc.offers(Type.TRAILING_STOP));
        assertFalse(otc.offers(Type.OCO));
        assertEquals(List.of(Validity.GOOD_FOR_DAY), otc.validities());
        assertEquals(List.of(Restriction.NONE), otc.restrictions());
        assertTrue(otc.trailingUnits().isEmpty());
        assertFalse(otc.followUp());
    }

    @Test void venueWithoutOfferedTypesOffersNothing() {
        var none = new OrderCapabilities(OrderCapabilities.Source.CONFIRMED, "", Set.of(), Set.of(), Set.of(),
                null, null, List.of(), null, null, true);
        var options = rules.options(none);
        assertTrue(options.types().isEmpty());
        assertFalse(options.followUp(), "follow-up needs an order type to attach to");
    }

    @Test void unknownCapabilitiesKeepBasicTypesUnconfirmedAndOfferNoExtendedForms() {
        var options = rules.options(unknown);
        assertFalse(options.confirmed());
        assertEquals(List.of(Type.MARKET, Type.LIMIT, Type.STOP, Type.STOP_LIMIT), options.types());
        assertEquals(List.of(Validity.GOOD_TILL_DATE), options.validities());
        assertTrue(options.trailingUnits().isEmpty());
        assertFalse(options.followUp());
        assertEquals("nicht verifiziert", options.note());

        assertEquals(List.of(), rules.validate(limit("10", "1"), unknown));
        assertEquals(List.of(), rules.validate(new OrderDraft(listing, OrderDraft.Side.BUY, Type.MARKET,
                BigDecimal.ONE, null, null, LocalDate.of(2027, 1, 8)), unknown));
        var trailing = OrderDraft.builder(listing, OrderDraft.Side.SELL, Type.TRAILING_STOP, BigDecimal.ONE)
                .trailingOffset(new TrailingOffset(BigDecimal.ONE, TrailingOffset.Unit.PERCENT)).build();
        assertEquals(List.of(new OrderFormRules.Finding(CAPABILITIES_UNKNOWN, false)), rules.validate(trailing, unknown));
        var day = OrderDraft.builder(listing, OrderDraft.Side.BUY, Type.MARKET, BigDecimal.ONE)
                .validity(Validity.GOOD_FOR_DAY).build();
        assertEquals(List.of(new OrderFormRules.Finding(CAPABILITIES_UNKNOWN, false)), rules.validate(day, unknown));
        var withFollowUp = limit("10", "1").toBuilder().followUp(stop("9", "1")).build();
        assertEquals(List.of(new OrderFormRules.Finding(CAPABILITIES_UNKNOWN, false),
                new OrderFormRules.Finding(CAPABILITIES_UNKNOWN, true)), rules.validate(withFollowUp, unknown));
    }

    @Test void rejectsUnsupportedTypeValidityAndRestriction() {
        var stop = stop("9", "1");
        assertEquals(List.of(finding(TYPE_NOT_SUPPORTED)), rules.validate(stop, offExchange));
        var gtc = OrderDraft.builder(listing, OrderDraft.Side.BUY, Type.MARKET, BigDecimal.TEN)
                .validity(Validity.GOOD_TILL_CANCELLED).build();
        assertEquals(List.of(finding(VALIDITY_NOT_SUPPORTED)), rules.validate(gtc, exchange));
        var fok = limit("10", "10").toBuilder().restriction(Restriction.FILL_OR_KILL).build();
        assertEquals(List.of(finding(RESTRICTION_NOT_SUPPORTED)), rules.validate(fok, exchange));
        var ioc = limit("10", "10").toBuilder().restriction(Restriction.IMMEDIATE_OR_CANCEL).build();
        assertEquals(List.of(), rules.validate(ioc, exchange));
    }

    @Test void checksMinimumQuantityStepAndPriceTicks() {
        assertEquals(List.of(finding(BELOW_MINIMUM_QUANTITY)), rules.validate(limit("10", "0.5").toBuilder().build(),
                withoutStep(exchange)));
        assertEquals(List.of(finding(QUANTITY_OFF_STEP)), rules.validate(limit("10", "7"), exchange));
        assertEquals(List.of(finding(LIMIT_OFF_TICK)), rules.validate(limit("10.005", "5"), exchange));
        assertEquals(List.of(), rules.validate(limit("99.99", "5"), exchange));
        assertEquals(List.of(finding(LIMIT_OFF_TICK)), rules.validate(limit("100.01", "5"), exchange));
        assertEquals(List.of(finding(STOP_OFF_TICK)), rules.validate(stop("100.02", "5"), exchange));
        assertEquals(List.of(), rules.validate(limit("10.005", "7"), offExchange), "no published ticks or steps");
    }

    @Test void checksTrailingUnitRangeAndStep() {
        assertEquals(List.of(), rules.validate(trailing("0.25", TrailingOffset.Unit.ABSOLUTE), exchange));
        assertEquals(List.of(finding(TRAILING_UNIT_NOT_SUPPORTED)),
                rules.validate(trailing("5", TrailingOffset.Unit.PERCENT), exchange));
        assertEquals(List.of(finding(TRAILING_OFFSET_OUT_OF_RANGE)),
                rules.validate(trailing("0.05", TrailingOffset.Unit.ABSOLUTE), exchange));
        assertEquals(List.of(finding(TRAILING_OFFSET_OUT_OF_RANGE)),
                rules.validate(trailing("12", TrailingOffset.Unit.ABSOLUTE), exchange));
        assertEquals(List.of(finding(TRAILING_OFFSET_OFF_STEP)),
                rules.validate(trailing("0.12", TrailingOffset.Unit.ABSOLUTE), exchange));
        assertEquals(List.of(finding(TYPE_NOT_SUPPORTED), finding(TRAILING_UNIT_NOT_SUPPORTED)),
                rules.validate(trailing("1", TrailingOffset.Unit.ABSOLUTE), offExchange));
    }

    @Test void checksFollowUpSupportVenueAndRules() {
        var withStopLoss = limit("10", "5").toBuilder().followUp(stop("9", "5")).build();
        assertEquals(List.of(), rules.validate(withStopLoss, exchange));
        var otc = OrderDraft.builder(listing, OrderDraft.Side.BUY, Type.LIMIT, BigDecimal.ONE).limit(BigDecimal.TEN)
                .followUp(OrderDraft.builder(listing, OrderDraft.Side.SELL, Type.LIMIT, BigDecimal.ONE)
                        .limit(new BigDecimal("12")).build()).build();
        assertEquals(List.of(new OrderFormRules.Finding(FOLLOW_UP_NOT_SUPPORTED, true)), rules.validate(otc, offExchange));
        var badFollowUp = limit("10", "5").toBuilder().followUp(stop("9.001", "5")).build();
        assertEquals(List.of(new OrderFormRules.Finding(STOP_OFF_TICK, true)), rules.validate(badFollowUp, exchange));
        var elsewhere = limit("10", "5").toBuilder().followUp(OrderDraft.builder(otherVenue, OrderDraft.Side.SELL,
                Type.MARKET, new BigDecimal("5")).build()).build();
        assertEquals(List.of(new OrderFormRules.Finding(FOLLOW_UP_OTHER_VENUE, true)), rules.validate(elsewhere, exchange));
    }

    @Test void capabilitiesRejectInconsistentDefinitions() {
        assertThrows(IllegalArgumentException.class, () -> new OrderCapabilities(OrderCapabilities.Source.CONFIRMED, "",
                Set.of(Type.TRAILING_STOP), Set.of(), Set.of(), null, null, List.of(), null, null, false));
        assertThrows(IllegalArgumentException.class, () -> new OrderCapabilities(OrderCapabilities.Source.UNKNOWN, "",
                Set.of(Type.MARKET), Set.of(), Set.of(), null, null, List.of(), null, null, false));
        assertThrows(IllegalArgumentException.class, () -> new OrderCapabilities.TrailingLimits(BigDecimal.TEN, BigDecimal.ONE, null));
        assertEquals(new BigDecimal("0.05"), exchange.tickAt(new BigDecimal("100")).orElseThrow());
        assertTrue(offExchange.tickAt(BigDecimal.ONE).isEmpty());
    }

    private static OrderCapabilities withoutStep(OrderCapabilities value) {
        return new OrderCapabilities(value.source(), value.note(), value.types(), value.validities(),
                value.restrictions(), value.minimumQuantity(), null, value.priceSteps(), value.absoluteTrailing(),
                value.percentTrailing(), value.followUpOrders());
    }

    private static OrderFormRules.Finding finding(OrderFormRules.Violation violation) {
        return new OrderFormRules.Finding(violation, false);
    }

    private OrderDraft limit(String price, String quantity) {
        return OrderDraft.builder(listing, OrderDraft.Side.BUY, Type.LIMIT, new BigDecimal(quantity))
                .limit(new BigDecimal(price)).build();
    }

    private OrderDraft stop(String price, String quantity) {
        return OrderDraft.builder(listing, OrderDraft.Side.SELL, Type.STOP, new BigDecimal(quantity))
                .stop(new BigDecimal(price)).build();
    }

    private OrderDraft trailing(String amount, TrailingOffset.Unit unit) {
        return OrderDraft.builder(listing, OrderDraft.Side.SELL, Type.TRAILING_STOP, new BigDecimal("5"))
                .trailingOffset(new TrailingOffset(new BigDecimal(amount), unit)).build();
    }
}
