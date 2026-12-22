package com.aresstack.aitrader.adapter.demo.trading.marketdata;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataAggregation;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.application.trading.marketdata.PriceSourceTable;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequest;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;
import com.aresstack.aitrader.domain.trading.marketdata.PriceUse;
import com.aresstack.aitrader.domain.trading.marketdata.SourceRating;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoPriceSourcesTest {
    private static ConsolidatedPrice picture() {
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
        TradingData none = TradingData.unavailable(TradingMode.DEMO, "ohne Demo-Handelsplätze");
        MarketDataAggregation service = MarketDataModule.create(environment, none,
                List.of(new DemoPriceSources(none, environment.clock())), Map.of());
        return service.consolidate(UnderlyingRequest.of(TradingFixtures.UNDERLYING_ID, TradingFixtures.UNDERLYING));
    }

    @Test void withoutAVenueTheIndicationRaisesAlertsButNothingCarriesAnOrder() {
        ConsolidatedPrice price = picture();

        assertEquals(3, price.ratings().size());
        SourceRating alert = price.best(PriceUse.ALERT).orElseThrow();
        assertEquals(PriceKind.ISSUER_INDICATION, alert.candidate().kind());
        assertEquals(DataQuality.MODEL, price.price(PriceUse.ALERT).quality());
        assertTrue(price.best(PriceUse.ORDER).isEmpty());
        assertFalse(price.orderReady());
        assertTrue(price.ratings().stream().noneMatch(rating -> rating.candidate().tradable()));
        assertTrue(Finding.contains(price.findings(), ConsolidatedPrice.SOURCE_LAGGING));
    }

    @Test void tableNamesGradeAndSuitabilityPerSource() {
        List<PriceSourceTable.Row> rows = PriceSourceTable.rows(picture());

        assertEquals("B", rows.get(0).grade());
        assertEquals("100,04", rows.get(0).price());
        assertEquals("C", rows.get(1).grade());
        assertEquals("D", rows.get(2).grade());
        assertTrue(rows.stream().allMatch(row -> row.tradable().equals("nein") && row.order().equals("–")));
        assertEquals("✓", rows.get(2).analysis());
        assertEquals("–", rows.get(2).alert());
        assertTrue(PriceSourceTable.selection(picture()).get(2).endsWith("keine geeignete Quelle"));
    }
}
