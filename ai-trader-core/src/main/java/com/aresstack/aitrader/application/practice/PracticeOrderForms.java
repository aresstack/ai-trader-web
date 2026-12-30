package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;

/** Order forms of a practice account: all of them, at every venue. */
public final class PracticeOrderForms implements OrderCapabilitiesPort {
    private static final OrderCapabilities ALL = new OrderCapabilities(OrderCapabilities.Source.CONFIRMED, "",
            EnumSet.allOf(OrderDraft.Type.class), EnumSet.allOf(OrderDraft.Validity.class),
            EnumSet.of(OrderDraft.Restriction.IMMEDIATE_OR_CANCEL, OrderDraft.Restriction.FILL_OR_KILL),
            BigDecimal.ONE, BigDecimal.ONE, List.of(), new OrderCapabilities.TrailingLimits(null, null, null),
            new OrderCapabilities.TrailingLimits(new BigDecimal("0.1"), new BigDecimal("90"), null), true);

    @Override public OrderCapabilities capabilities(Listing listing) {
        return ALL;
    }
}
