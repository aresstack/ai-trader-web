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

    @Test void thePreferredVenueComesBeforeTheRulesButAfterAChoiceByHand() {
        SelectionPolicy rules = SelectionPolicy.defaults("FRA");
        SelectionPolicy policy = rules.withPreferredExchange("TDG");
        Instrument share = instrument("SHARE", "Aktie", "", "XTR", "FRA", "TDG");
        List<Listing> listings = List.of(listing("SHARE", "XTR"), listing("SHARE", "FRA"), listing("SHARE", "TDG"));
        assertEquals("FRA", rules.chooseListing(share, listings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId(), "nothing set: the rule for shares");
        assertEquals("TDG", policy.chooseListing(share, listings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());
        assertEquals("TDG", policy.chooseListing(share, listings, Purpose.TRADING, null).orElseThrow().exchangeId(), "an order as well");
        assertEquals("FRA", policy.chooseListing(share, listings.subList(0, 2), Purpose.MARKET_DATA, null).orElseThrow().exchangeId(),
                "not listed there: the rules decide");
        assertEquals("XTR", policy.remember("SHARE", "XTR").chooseListing(share, listings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());
        assertEquals("FRA", policy.withPreferredExchange("").chooseListing(share, listings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());
        assertEquals("TDG", policy.withGlobalExchange("MUN").withRules(List.of()).withPerspectiveExchange("p", "MUN").remember("OTHER", "FRA")
                .withChartVenuePreselection(true, null).withRememberManualChoice(false).preferredExchange(), "other changes keep it");
    }

    @Test void aRuleMeetsTheExchangeUnderTheCodeTheBrokerUses() {
        SelectionPolicy policy = SelectionPolicy.defaults("FRA");
        Instrument fund = instrument("ETF", "Fonds", "", "FRA", "XTR");
        assertEquals("XTR", policy.chooseListing(fund, List.of(listing("ETF", "FRA"), listing("ETF", "XTR")), Purpose.MARKET_DATA, null)
                .orElseThrow().exchangeId(), "ETR in the rule is Xetra");
        Instrument warrant = instrument("WRT", "Optionsschein", "", "FRA", "STG");
        assertEquals("STG", policy.chooseListing(warrant, List.of(listing("WRT", "FRA"), listing("WRT", "STG")), Purpose.MARKET_DATA, null)
                .orElseThrow().exchangeId(), "STU in the rule is Stuttgart");
    }

    /** The DAX is only listed at "IX"; there is nothing to choose and nothing to ask, whatever is set. */
    @Test void theOnlyVenueIsTakenByItself() {
        Instrument index = instrument("INDEX", "Index", "", "IX");
        List<Listing> only = List.of(listing("INDEX", "IX"));
        SelectionPolicy policy = SelectionPolicy.defaults("FRA").withPreferredExchange("TDG");
        assertEquals("IX", policy.chooseListing(index, only, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());
        assertEquals("IX", policy.withRules(List.of()).chooseListing(index, only, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());
        assertTrue(policy.chartListing(index, only).isEmpty(), "the chart keeps it");
    }

    @Test void aChartFollowsThePreferredVenueBeforeItsOwnOrder() {
        List<Listing> listings = List.of(listing("SHARE", "XTR"), listing("SHARE", "TDG"), listing("SHARE", "STG"));
        SelectionPolicy policy = SelectionPolicy.defaults("FRA").withPreferredExchange("STG");
        assertEquals("STG", policy.chartListing(null, listings).orElseThrow().exchangeId());
        assertTrue(policy.chartListing(null, listings.subList(0, 2)).isEmpty(), "not listed there: the venues are compared");
        assertTrue(policy.withChartVenuePreselection(false, null).chartListing(null, listings).isEmpty(), "switched off: the chart keeps the venue it was given");
    }

    @Test void aChartKeepsWhatWasChosenByHandAndPrefersNoVenueByItself() {
        SelectionPolicy policy = SelectionPolicy.defaults("FRA");
        assertTrue(policy.preselectChartVenue(), "on by default");
        List<Listing> listings = List.of(listing("SHARE", "FRA"), listing("SHARE", "TDG"), listing("SHARE", "XTR"));
        assertTrue(policy.chartListing(null, listings).isEmpty(), "no blanket Xetra: the venues are compared instead");
        Instrument share = instrument("SHARE", "Aktie", "");
        assertEquals("FRA", policy.withPreferredExchange("XTR").remember("SHARE", "FRA").chartListing(share, listings).orElseThrow().exchangeId(), "chosen by hand");
        SelectionPolicy own = policy.withChartVenuePreselection(true, List.of("TDG"));
        assertEquals("TDG", own.chartListing(null, listings).orElseThrow().exchangeId(), "own order");
        assertTrue(own.withChartVenuePreselection(false, null).chartListing(null, listings).isEmpty(), "switched off");
        assertEquals(List.of(), policy.withChartVenuePreselection(true, List.of()).chartExchanges(), "an empty order leaves it to the trading");
        assertEquals(List.of("TDG"), own.withGlobalExchange("MUN").chartExchanges(), "other changes keep the chart venues");
    }

    @Test void theIssuerComesBeforeTheRuleForWarrants() {
        SelectionPolicy policy = SelectionPolicy.defaults("FRA");
        Listing issuer = new Listing(new ListingId("WRT.EMI"), "WRT", "EMI", "Morgan Stanley", "EUR", null);
        List<Listing> listings = List.of(listing("WRT", "STG"), issuer);
        Instrument warrant = instrument("WRT", "Optionsschein", "");
        assertEquals(issuer, policy.chooseListing(warrant, listings, Purpose.MARKET_DATA, null).orElseThrow());
        assertEquals("STG", policy.remember("WRT", "STG").chooseListing(warrant, listings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());
        assertEquals("STG", policy.withPreferredExchange("STU").chooseListing(warrant, listings, Purpose.MARKET_DATA, null).orElseThrow().exchangeId());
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
