package com.aresstack.aitrader.application.defaults;

import com.aresstack.aitrader.application.defaults.ListingRule.Purpose;
import com.aresstack.aitrader.application.port.SelectionPolicyStore;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SelectionPolicyTest {
    private static Instrument instrument(String id, String type, String issuer, String... exchanges) {
        return new Instrument(id, id, "", "", "", "", null, List.of(exchanges), "", type, issuer);
    }

    private static Listing listing(String instrumentId, String exchange) {
        return new Listing(new ListingId(instrumentId + "." + exchange), instrumentId, exchange, exchange, "EUR", null);
    }

    @Test void appliesPriorityOrderAndOnlyAvailableVenues() {
        SelectionPolicy policy = SelectionPolicy.defaults("FRA")
                .withRules(List.of(
                        ListingRule.forType("Aktie", "FRA"),
                        ListingRule.forType("Optionsschein", "STU"),
                        ListingRule.forIssuer("Bank X", "LIVE"),
                        new ListingRule("Optionsschein", "Bank X", "GAT", Purpose.TRADING)));
        Instrument share = instrument("SHARE", "Aktie", "", "ETR", "FRA");
        List<Listing> shareListings = List.of(listing("SHARE", "ETR"), listing("SHARE", "FRA"));
        assertEquals("FRA", policy.chooseListing(share, shareListings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());

        Instrument warrant = instrument("WRT", "Optionsschein", "Bank X", "STU", "LIVE", "GAT");
        List<Listing> warrantListings = List.of(listing("WRT", "STU"), listing("WRT", "LIVE"), listing("WRT", "GAT"));
        assertEquals("GAT", policy.chooseListing(warrant, warrantListings, Purpose.TRADING, null).orElseThrow().exchangeId(),
                "type+issuer rule for trading beats the issuer rule");
        assertEquals("LIVE", policy.chooseListing(warrant, warrantListings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId(),
                "trading-only rule does not apply to market data; issuer rule wins over type rule");
        assertEquals("STU", policy.chooseListing(warrant, List.of(listing("WRT", "STU")), Purpose.MARKET_DATA, null)
                .orElseThrow().exchangeId(), "unavailable venues are skipped");

        Instrument unknown = instrument("X", "", "", "ETR", "MUN");
        assertEquals("ETR", policy.chooseListing(unknown, List.of(listing("X", "ETR"), listing("X", "MUN")),
                Purpose.MARKET_DATA, null).orElseThrow().exchangeId(), "no rule, global FRA unavailable: first listing");
        assertEquals("MUN", policy.withPerspectiveExchange("p1", "MUN").chooseListing(unknown,
                List.of(listing("X", "ETR"), listing("X", "MUN")), Purpose.MARKET_DATA, "p1").orElseThrow().exchangeId());
        assertTrue(policy.chooseListing(share, List.of(), Purpose.MARKET_DATA, null).isEmpty());
    }

    @Test void rememberedChoiceBeatsRulesAndCanBeDisabled() {
        SelectionPolicy policy = SelectionPolicy.defaults("FRA");
        Instrument share = instrument("SHARE", "Aktie", "", "ETR", "FRA");
        List<Listing> listings = List.of(listing("SHARE", "ETR"), listing("SHARE", "FRA"));
        SelectionPolicy remembered = policy.remember("SHARE", "ETR");
        assertEquals("ETR", remembered.chooseListing(share, listings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());
        assertSame(remembered, remembered.remember("SHARE", "ETR"), "unchanged policy is reused");
        SelectionPolicy disabled = policy.withRememberManualChoice(false).remember("SHARE", "ETR");
        assertEquals("FRA", disabled.chooseListing(share, listings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());
    }

    @Test void chartVenuePreselectionPicksTheFirstLiquidVenueAndCanBeSwitchedOff() {
        SelectionPolicy policy = SelectionPolicy.defaults("FRA");
        assertTrue(policy.preselectChartVenue(), "on by default");
        List<Listing> listings = List.of(listing("SHARE", "FRA"), listing("SHARE", "TDG"), listing("SHARE", "XTR"));
        assertEquals("XTR", policy.chartListing(listings).orElseThrow().exchangeId(), "Xetra first");
        assertEquals("TDG", policy.chartListing(List.of(listing("SHARE", "FRA"), listing("SHARE", "TDG"))).orElseThrow().exchangeId());
        assertTrue(policy.chartListing(List.of(listing("SHARE", "FRA"), listing("SHARE", "DUS"))).isEmpty(), "none of them: the chart keeps its venue");
        assertTrue(policy.withChartVenuePreselection(false, null).chartListing(listings).isEmpty(), "switched off");
        SelectionPolicy own = policy.withChartVenuePreselection(true, List.of("TDG"));
        assertEquals("TDG", own.chartListing(listings).orElseThrow().exchangeId(), "own order");
        assertEquals(SelectionPolicy.DEFAULT_CHART_EXCHANGES, policy.withChartVenuePreselection(true, List.of()).chartExchanges(), "empty order means the default");
        assertEquals(List.of("TDG"), own.withGlobalExchange("MUN").chartExchanges(), "other changes keep the chart venues");
    }

    @Test void chartDefaultsFollowInstrumentType() {
        SelectionPolicy policy = SelectionPolicy.defaults("FRA");
        assertEquals(ChartStyle.CANDLESTICK, policy.chartDefaults(instrument("DAX", "Index", "", "IX")).style());
        var fund = policy.chartDefaults(instrument("ETF", "Fonds", "", "ETR"));
        assertEquals(ChartStyle.MOUNTAIN, fund.style(), "the rule still decides the style");
        assertEquals(ChartRange.TODAY, fund.range(), "every new chart starts with today in one-minute candles");
        assertEquals(AggregationPeriod.ONE_MINUTE, fund.period());
        var stored = new SelectionPolicy(List.of(), "FRA", java.util.Map.of(), true, java.util.Map.of(),
                List.of(new ChartRule("Index", ChartRange.FIVE_DAYS, AggregationPeriod.FIFTEEN_MINUTES, ChartStyle.LINE)), null);
        var index = stored.chartDefaults(instrument("DAX", "Index", "", "IX"));
        assertEquals(ChartRange.TODAY, index.range(), "also against a rule an earlier version stored");
        assertEquals(AggregationPeriod.ONE_MINUTE, index.period());
        assertEquals(ChartStyle.LINE, index.style());
        assertEquals(ChartStyle.CANDLESTICK, policy.chartDefaults(instrument("X", "", "", "FRA")).style());
        assertEquals(ChartStyle.CANDLESTICK, policy.chartDefaults(null).style());
    }

    @Test void defaultsHolderPersistsChangesAndSurvivesBrokenStore() {
        AtomicReference<SelectionPolicy> saved = new AtomicReference<>();
        SelectionPolicyStore store = new SelectionPolicyStore() {
            @Override public Optional<SelectionPolicy> load() { throw new IllegalStateException("corrupt"); }
            @Override public void save(SelectionPolicy policy) { saved.set(policy); }
        };
        Defaults defaults = new Defaults(store, SelectionPolicy.defaults("FRA"));
        assertEquals("FRA", defaults.policy().globalExchange());
        defaults.rememberManualChoice("SHARE", "ETR");
        assertEquals(Map.of("SHARE", "ETR"), saved.get().remembered());
        Instrument share = instrument("SHARE", "Aktie", "", "ETR", "FRA");
        assertEquals("ETR", defaults.choose(share, List.of(listing("SHARE", "FRA"), listing("SHARE", "ETR")))
                .orElseThrow().exchangeId());
    }
}
