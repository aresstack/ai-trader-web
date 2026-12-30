package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentCode;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The short sign in a window's title where the provider names no symbol. */
class CommonSignTest {
    private final InstrumentSearchPort search = new RankedInstrumentSearch(text -> List.of(), InstrumentDirectory::bundled);
    private final MarketOverview overview = new MarketOverview(search, instrument -> List.of(), null, listing -> null, List::of);

    private String code(String isin, String name, String symbol) {
        return InstrumentCode.of(overview.asKnown(new Instrument(isin, name, "", "", isin, "", null, List.of("IX"), symbol, "Index")));
    }

    @Test void anIndexGoesByItsShortNameAndItsIndicationByItsNumber() {
        assertEquals("DAX", code("DE0008469008", "GERMANY DAX(TR)", ""));
        assertEquals("GVEDAX", code("DE000GVEDAX4", "GERMANY DAX Indikation", ""));
        assertEquals("MDAX", code("DE0008467416", "GERMANY MDAX(TR)", ""));
        assertEquals("TECDAX", code("DE0007203275", "GERMANY TECDAX(TR)", ""));
    }

    @Test void theProvidersSymbolComesFirstAndAnUnknownPaperKeepsItsNumber() {
        assertEquals("XDAX", code("DE0008469008", "GERMANY DAX(TR)", "XDAX"));
        assertEquals("DEMO01", code("DE000DEMO015", "Demo Turbo", ""));
    }
}
