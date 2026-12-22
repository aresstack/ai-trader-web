package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A run directly in a share asks the tariff with the product group the tariff uses for shares. */
class ReplayMarketGroupTest {
    @Test void theDemoShareIsPricedAsAShare() {
        assertEquals(TradingFixtures.SHARE_GROUP, ReplayMarket.masterGroup(DemoMarket.UNDERLYING.type()));
    }

    @Test void anUnknownKindStaysAsTheMasterDataNamesIt() {
        assertEquals("Fonds", ReplayMarket.masterGroup("Fonds"));
        assertEquals("", ReplayMarket.masterGroup(null));
    }
}
