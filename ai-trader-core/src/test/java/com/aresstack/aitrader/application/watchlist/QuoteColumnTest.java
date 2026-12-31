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
        assertEquals(List.of(QuoteColumn.NAME, QuoteColumn.LINE, QuoteColumn.LAST, QuoteColumn.CHANGE_PERCENT), defaults.visibleColumns());

        WatchlistSettings stored = new WatchlistSettings("w", List.of(new ColumnLayout("bid", true, 70),
                new ColumnLayout("unknown", true, 10), new ColumnLayout("name", false, -3),
                new ColumnLayout("bid", false, 99)), "ask", false, List.of("DAX", "DAX"));
        assertEquals(List.of(QuoteColumn.BID, QuoteColumn.NAME, QuoteColumn.LINE), stored.visibleColumns(),
                "stored order wins, the line joins every list");
        assertEquals(QuoteColumn.values().length, stored.columns().size(), "other later columns follow, hidden");
        assertEquals(QuoteColumn.NAME.defaultWidth(), stored.columns().get(1).width());
        assertEquals("ask", stored.sortColumn());
        assertEquals(List.of("DAX"), stored.collapsedGroups());
        assertNull(new WatchlistSettings(null, null, "nonsense", true, null).sortColumn());
        assertNull(new WatchlistSettings(null, null, "line", true, null).sortColumn(), "a line has no order");
        assertEquals("move", new WatchlistSettings(null, null, "move", false, null).sortColumn());

        WatchlistSettings changed = defaults.withColumnVisible(QuoteColumn.SPREAD, true).withGroupCollapsed("US", true);
        assertTrue(changed.visibleColumns().contains(QuoteColumn.SPREAD));
        assertEquals(List.of("US"), changed.collapsedGroups());
        assertEquals(List.of(), changed.withGroupCollapsed("US", false).collapsedGroups());
    }

    @Test void whatTheUserWritesHimselfHasAColumnOnceThereIsSomethingInIt() {
        WatchlistSettings defaults = WatchlistSettings.defaults();
        assertEquals(List.of(QuoteColumn.NAME, QuoteColumn.LINE, QuoteColumn.LAST, QuoteColumn.CHANGE_PERCENT, QuoteColumn.NOTE),
                defaults.visibleColumns(column -> column == QuoteColumn.NOTE));
        assertFalse(defaults.withColumnVisible(QuoteColumn.NOTE, false).visibleColumns(column -> true).contains(QuoteColumn.NOTE), "nobody brings back what he has switched off");
        List<ColumnLayout> earlier = List.of(new ColumnLayout("name", true, 104), new ColumnLayout("line", true, 72), new ColumnLayout("last", true, 80));
        assertTrue(new WatchlistSettings("w", earlier, "name", true, List.of()).visibleColumns(column -> true).contains(QuoteColumn.WISH), "also in a layout that did not know it");
    }

    @Test void somethingAlwaysTellsWhichValueARowIsAbout() {
        WatchlistSettings defaults = WatchlistSettings.defaults();
        assertTrue(defaults.withColumnVisible(QuoteColumn.NAME, false).visibleColumns().contains(QuoteColumn.NAME), "nothing else would say it");
        WatchlistSettings numbers = defaults.withColumnVisible(QuoteColumn.WKN, true).withColumnVisible(QuoteColumn.NAME, false);
        assertEquals(List.of(QuoteColumn.WKN, QuoteColumn.LINE, QuoteColumn.LAST, QuoteColumn.CHANGE_PERCENT), numbers.visibleColumns());
        assertTrue(numbers.withColumnVisible(QuoteColumn.WKN, false).visibleColumns().contains(QuoteColumn.NAME), "the name returns with the last number");
        assertFalse(numbers.withColumnVisible(QuoteColumn.ISIN, true).withColumnVisible(QuoteColumn.WKN, false).visibleColumns().contains(QuoteColumn.NAME));
    }

    @Test void theFormerColumnOfTheHintLeavesStoredLayouts() {
        List<ColumnLayout> stored = List.of(new ColumnLayout("name", true, 104), new ColumnLayout("line", true, 72), new ColumnLayout("last", true, 80),
                new ColumnLayout("hint", true, 200), new ColumnLayout("change_percent", true, 60));
        WatchlistSettings settings = new WatchlistSettings("w", stored, "hint", true, List.of());
        assertEquals(List.of(QuoteColumn.NAME, QuoteColumn.LINE, QuoteColumn.LAST, QuoteColumn.CHANGE_PERCENT), settings.visibleColumns());
        assertTrue(settings.columns().stream().noneMatch(column -> column.id().equals("hint")));
        assertEquals("urgent", settings.sortColumn(), "who sorted by the hint wants the urgent ones first");
        assertFalse(settings.sortAscending());
    }

    @Test void theNumbersStandBesideTheNameInLayoutsOfThatTime() {
        List<ColumnLayout> untouched = List.of(new ColumnLayout("name", true, 104), new ColumnLayout("line", true, 72), new ColumnLayout("wkn", true, 64),
                new ColumnLayout("isin", false, 108), new ColumnLayout("last", true, 80), new ColumnLayout("hint", true, 128));
        WatchlistSettings settings = new WatchlistSettings("w", untouched, null, true, List.of());
        assertEquals(List.of(QuoteColumn.NAME, QuoteColumn.WKN, QuoteColumn.LINE, QuoteColumn.LAST), settings.visibleColumns());

        List<ColumnLayout> moved = List.of(new ColumnLayout("line", true, 72), new ColumnLayout("name", true, 104), new ColumnLayout("wkn", true, 64),
                new ColumnLayout("isin", false, 108), new ColumnLayout("last", true, 80), new ColumnLayout("hint", true, 128));
        assertEquals(List.of(QuoteColumn.LINE, QuoteColumn.NAME, QuoteColumn.WKN, QuoteColumn.LAST), new WatchlistSettings("w", moved, null, true, List.of()).visibleColumns());

        List<ColumnLayout> since = untouched.subList(0, 5);
        assertEquals(List.of(QuoteColumn.NAME, QuoteColumn.LINE, QuoteColumn.WKN, QuoteColumn.LAST),
                new WatchlistSettings("w", since, null, true, List.of()).visibleColumns(), "whoever puts the line there now wants it there");
    }

    @Test void aLayoutFromBeforeTheViewsGetsTheLineAtItsPlace() {
        List<ColumnLayout> old = List.of(new ColumnLayout("name", true, 104), new ColumnLayout("wkn", false, 64), new ColumnLayout("isin", false, 108),
                new ColumnLayout("exchange", true, 50), new ColumnLayout("venue", false, 96), new ColumnLayout("last", true, 80),
                new ColumnLayout("change", false, 64), new ColumnLayout("change_percent", true, 60), new ColumnLayout("bid", false, 80),
                new ColumnLayout("volume", true, 80));
        WatchlistSettings settings = new WatchlistSettings("w", old, null, true, List.of());
        assertEquals(List.of(QuoteColumn.NAME, QuoteColumn.LINE, QuoteColumn.LAST, QuoteColumn.CHANGE_PERCENT, QuoteColumn.VOLUME),
                settings.visibleColumns(), "the venue made room for the line, nobody had asked for it");
        WatchlistSettings chosen = settings.withColumnVisible(QuoteColumn.EXCHANGE, true).withColumnVisible(QuoteColumn.LINE, false);
        WatchlistSettings again = new WatchlistSettings("w", chosen.columns(), null, true, List.of());
        assertTrue(again.visibleColumns().contains(QuoteColumn.EXCHANGE), "a choice made since then stays");
        assertEquals("urgent", settings.sortColumn(), "unsorted was nobody's choice");
        assertFalse(settings.sortAscending());
        assertNull(again.sortColumn(), "now it is one");
        assertEquals("bid", new WatchlistSettings("w", old, "bid", true, List.of()).sortColumn());
        assertEquals(chosen.visibleColumns(), again.visibleColumns());
    }

    @Test void viewAndLineAreKeptWithEveryOtherChange() {
        WatchlistSettings settings = WatchlistSettings.defaults();
        assertEquals(WatchlistSettings.View.AUTOMATIC, settings.view());
        assertEquals(WatchlistSettings.Line.DAY, settings.line());
        WatchlistSettings chosen = settings.withView(WatchlistSettings.View.TILES).withLine(WatchlistSettings.Line.WEEKS)
                .withSort("name", true).withWatchlist("w").withGroupCollapsed("DAX", true).withColumnVisible(QuoteColumn.BID, true);
        assertEquals(WatchlistSettings.View.TILES, chosen.view());
        assertEquals(WatchlistSettings.Line.WEEKS, chosen.line());
        assertEquals(WatchlistSettings.View.AUTOMATIC, WatchlistSettings.View.parse("etwas anderes"));
        assertEquals(WatchlistSettings.View.LINES, WatchlistSettings.View.parse(WatchlistSettings.View.LINES.id()));
    }

    @Test void columnsReadWhatIsKnownAboutTheValue() {
        WatchlistEntry watched = entry.startingAt(java.time.LocalDate.of(2026, 12, 12), d("100"));
        MarketDataSnapshot snapshot = new MarketDataSnapshot(listing, "realtime", Optional.of(new Quote(d("104"), null, Instant.now())), null, null,
                Optional.of(d("106")), null, null, null, null, Instant.now());
        assertEquals(0, d("4").compareTo((BigDecimal) QuoteColumn.SINCE_ADDED.value(watched, snapshot)));
        assertNull(QuoteColumn.SINCE_ADDED.value(entry, snapshot), "nobody knows from when on");
        assertTrue(((BigDecimal) QuoteColumn.MOVE.value(watched, snapshot)).signum() > 0, "a fall is a move, too");
        assertNull(QuoteColumn.URGENT.value(watched, snapshot), "nothing to look at");
        assertNull(QuoteColumn.YEAR_RANGE.value(watched, snapshot));
    }
}
