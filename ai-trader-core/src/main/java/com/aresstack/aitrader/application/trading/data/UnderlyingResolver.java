package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.util.Optional;

/** Resolves the underlying of a product from what is known about it; never guesses a unique one. */
@FunctionalInterface
public interface UnderlyingResolver {
    /**
     * @param instrument the broker's master data of the product, when it could be found
     * @param sheet      the provider's master data page of the product, when it could be read
     */
    UnderlyingLink resolve(InstrumentRef product, Optional<Instrument> instrument, Optional<ProductSheet> sheet);
}
