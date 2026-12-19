package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderCapabilities;

/**
 * Read-only source of the order forms a venue accepts. Implementations must never derive values
 * from guessed provider requests; return {@link OrderCapabilities#unknown(String)} instead.
 */
public interface OrderCapabilitiesPort {
    OrderCapabilities capabilities(Listing listing);

    /** Port for adapters without a confirmed capability contract. */
    static OrderCapabilitiesPort unknown(String reason) {
        OrderCapabilities unknown = OrderCapabilities.unknown(reason);
        return listing -> unknown;
    }
}
