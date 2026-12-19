package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.workspace.PanelSettings.ColumnLayout;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class QuoteColumnTest {
    private final Listing listing = new Listing(new ListingId("SAP.ETR"), "SAP", "ETR", "Xetra", "EUR", null);
    private final WatchlistEntry entry = new WatchlistEntry("SAP SE", listing, "DAX", "DE0007164600", "716460");

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @Test void extractsAllValuesFromEntryAndSnapshot() {
        Instant bidTime = Instant.parse("2026-12-18T10:00:00Z");
        Instant lastTime = Instant.parse("2026-12-18T10:00:05Z");
        MarketDataSnapshot snapshot = new MarketDataSnapshot(listing, "realtime",
                Optional.of(new Quote(d("110"), d("50"), lastTime)), Optional.of(new Quote(d("99"), d("300"), bidTime)),
                Optional.of(new Quote(d("100"), d("200"), null)), Optional.of(d("100")), Optional.of(d("101")),
                Optional.of(d("112")), Optional.of(d("98")), Optional.of(d("123456")), Instant.now());
        assertEquals("716460", QuoteColumn.WKN.value(entry, snapshot));
        assertEquals("DE0007164600", QuoteColumn.ISIN.value(entry, snapshot));
        assertEquals("Xetra", QuoteColumn.VENUE.value(entry, snapshot));
        assertEquals(0, d("10").compareTo((BigDecimal) QuoteColumn.CHANGE.value(entry, snapshot)));
        assertEquals(0, d("10").compareTo((BigDecimal) QuoteColumn.CHANGE_PERCENT.value(entry, snapshot)));
        assertEquals(0, d("1").compareTo((BigDecimal) QuoteColumn.SPREAD.value(entry, snapshot)));
        assertEquals(d("300"), QuoteColumn.BID_SIZE.value(entry, snapshot));
        assertEquals(d("200"), QuoteColumn.ASK_SIZE.value(entry, snapshot));
        assertEquals(d("101"), QuoteColumn.OPEN.value(entry, snapshot));
        assertEquals(d("123456"), QuoteColumn.VOLUME.value(entry, snapshot));
        assertEquals(lastTime, QuoteColumn.TIME.value(entry, snapshot), "latest quote time");
        assertEquals("EUR", QuoteColumn.CURRENCY.value(entry, snapshot));
    }

    @Test void missingDataStaysEmpty() {
        assertNull(QuoteColumn.LAST.value(entry, null));
        assertNull(QuoteColumn.SPREAD.value(entry, null));
        MarketDataSnapshot onlyLast = new MarketDataSnapshot(listing, null, Optional.of(new Quote(d("5"), null, null)),
                null, null, Optional.of(BigDecimal.ZERO), null, null, null, null, Instant.now());
        assertNull(QuoteColumn.CHANGE_PERCENT.value(entry, onlyLast), "no division by a zero close");
        assertNull(QuoteColumn.TIME.value(entry, onlyLast));
        assertNull(QuoteColumn.WKN.value(new WatchlistEntry("X", listing), onlyLast));
    }

    @Test void missingValuesSortLast() {
        List<Object> values = new ArrayList<>(Arrays.asList(null, d("2"), d("-1"), null, d("10")));
        values.sort(QuoteColumn::compare);
        assertEquals(Arrays.asList(d("-1"), d("2"), d("10"), null, null), values);
        assertTrue(QuoteColumn.compare("abc", "ABD") < 0, "text ignores case");
        List<Object> descending = new ArrayList<>(Arrays.asList(null, d("2"), d("-1"), null, d("10")));
        descending.sort(QuoteColumn.order(false));
        assertEquals(Arrays.asList(d("10"), d("2"), d("-1"), null, null), descending, "missing values stay last descending");
        descending.sort(QuoteColumn.order(true));
        assertEquals(Arrays.asList(d("-1"), d("2"), d("10"), null, null), descending);
    }

    @Test void settingsKeepEveryColumnOnceAndTheNameVisible() {
        WatchlistSettings defaults = WatchlistSettings.defaults();
        assertEquals(QuoteColumn.values().length, defaults.columns().size());
        assertEquals(List.of(QuoteColumn.NAME, QuoteColumn.EXCHANGE, QuoteColumn.LAST, QuoteColumn.CHANGE_PERCENT),
                defaults.visibleColumns());

        WatchlistSettings stored = new WatchlistSettings("w", List.of(new ColumnLayout("bid", true, 70),
                new ColumnLayout("unknown", true, 10), new ColumnLayout("name", false, -3),
                new ColumnLayout("bid", false, 99)), "ask", false, List.of("DAX", "DAX"));
        assertEquals(List.of(QuoteColumn.BID, QuoteColumn.NAME), stored.visibleColumns(), "stored order wins");
        assertEquals(QuoteColumn.values().length, stored.columns().size(), "later columns follow, hidden");
        assertEquals(QuoteColumn.NAME.defaultWidth(), stored.columns().get(1).width());
        assertEquals("ask", stored.sortColumn());
        assertEquals(List.of("DAX"), stored.collapsedGroups());
        assertNull(new WatchlistSettings(null, null, "nonsense", true, null).sortColumn());

        WatchlistSettings changed = defaults.withColumnVisible(QuoteColumn.SPREAD, true).withGroupCollapsed("US", true);
        assertTrue(changed.visibleColumns().contains(QuoteColumn.SPREAD));
        assertEquals(List.of("US"), changed.collapsedGroups());
        assertEquals(List.of(), changed.withGroupCollapsed("US", false).collapsedGroups());
        assertTrue(defaults.withColumnVisible(QuoteColumn.NAME, false).visibleColumns().contains(QuoteColumn.NAME));
    }
}
