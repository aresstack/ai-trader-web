package com.aresstack.aitrader.adapter.demo.trading.cost;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.application.trading.cost.VenueComparison;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.VenueProceeds;
import com.aresstack.aitrader.domain.trading.cost.VenueProceeds.Coverage;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.n;
import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.price;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Venues compared by what the needed quantity actually brings after fees. */
class VenueComparisonTest {
    private static final Listing STUTTGART = TradingFixtures.PRODUCT_LISTING;
    private static final Listing OTHER = listing("DEMO-FRA", "Demo Frankfurt");
    private static final Listing THIRD = listing("DEMO-DIR", "Demo Direkt");
    private static final Listing FOURTH = listing("DEMO-X4", "Demo Vier");

    private static Listing listing(String exchange, String name) {
        return new Listing(new ListingId("DEMO-DC1." + exchange), "DEMO-DC1", exchange, name, "EUR", BigDecimal.ONE);
    }

    private static QuoteSnapshot quote(Listing listing, String bid, String size) {
        return new QuoteSnapshot(listing, price(bid), price("9.99"), price(bid), size == null ? null : price(size), price("5000"));
    }

    /** The demo tariff plus a flat 9.90 EUR at the second venue and 1 % at the third; the fourth has no rule. */
    private static CostPlanning costs() {
        List<FeeRule> rules = new ArrayList<>(TradingFixtures.tariff().rules());
        rules.add(rule("fra", "DEMO-FRA", FeeSchedule.fixed("9.90")));
        rules.add(rule("dir", "Demo Direkt", new FeeSchedule(null, n("1"), null, null)));
        return TariffCostPlanning.on(new FeeTariff("demo-venues", TradingFixtures.ZONE, rules, "Demo", true));
    }

    private static FeeRule rule(String id, String venue, FeeSchedule schedule) {
        return new FeeRule(id, TradingFixtures.BROKER, "", venue, "", "", OrderDraft.Side.SELL, null, TradingFixtures.TARIFF_FROM, null, "EUR",
                null, null, FeeRule.Basis.ORDER_VOLUME, schedule, BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Demo", TradingFixtures.NOW);
    }

    private static List<VenueProceeds> compare(String quantity, QuoteSnapshot... quotes) {
        return VenueComparison.forSale(costs(), List.of(quotes), n(quantity), TradingFixtures.ISSUER, TradingFixtures.PRODUCT_GROUP, TradingFixtures.NOW);
    }

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, n(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    @Test void theHigherBidLosesWhenItsFeeEatsTheDifference() {
        // 500 pieces: 2.11 less 9.90 EUR is 1,045.10; 2.10 free of charge is 1,050.
        List<VenueProceeds> rows = compare("500", quote(OTHER, "2.11", "5000"), quote(STUTTGART, "2.10", "5000"));
        assertEquals(STUTTGART, rows.get(0).listing());
        same("1050", rows.get(0).netProceeds().orElseThrow().amount());
        same("1045.10", rows.get(1).netProceeds().orElseThrow().amount());
        assertEquals(Optional.of(1), rows.get(0).rank());
        assertEquals(Optional.of(2), rows.get(1).rank());
        assertEquals(STUTTGART, VenueComparison.best(rows).orElseThrow().listing());
    }

    @Test void theFeeDependsOnTheVolumeAtEachVenue() {
        // 400 pieces at 2.10 are 840 EUR and cost 3.90 at the first venue; 1 % of 836 at the third is 8.36.
        List<VenueProceeds> rows = compare("400", quote(STUTTGART, "2.10", "5000"), quote(THIRD, "2.09", "5000"));
        same("836.10", rows.get(0).netProceeds().orElseThrow().amount());
        same("827.64", rows.get(1).netProceeds().orElseThrow().amount());
        assertEquals("dir", rows.get(1).fee().ruleId(), "a rule may name the venue by its name");
    }

    @Test void aVenueThatDoesNotTakeTheWholeQuantityNeverRanksFirst() {
        List<VenueProceeds> rows = compare("500", quote(OTHER, "2.30", "200"), quote(STUTTGART, "2.10", "500"), quote(THIRD, "2.20", null));
        assertEquals(List.of(STUTTGART, THIRD, OTHER), rows.stream().map(VenueProceeds::listing).toList());
        assertEquals(Coverage.FULL, rows.get(0).coverage());
        assertEquals(Coverage.SIZE_UNKNOWN, rows.get(1).coverage());
        assertEquals(Optional.of(2), rows.get(1).rank());
        VenueProceeds partial = rows.get(2);
        assertEquals(Coverage.PARTIAL, partial.coverage());
        same("200", partial.coveredQuantity().orElseThrow());
        assertTrue(partial.rank().isEmpty());
        assertFalse(partial.confirmed());
        assertTrue(partial.findings().stream().anyMatch(finding -> finding.message().contains("300")));
        assertEquals(STUTTGART, VenueComparison.best(rows).orElseThrow().listing());
    }

    @Test void unknownFeeOrMissingBidIsShownButNotCompared() {
        QuoteSnapshot stale = new QuoteSnapshot(THIRD, price("2.50").withQuality(DataQuality.STALE), null, null, price("5000"), null);
        List<VenueProceeds> rows = compare("500", stale, quote(FOURTH, "2.40", "5000"), quote(STUTTGART, "2.10", "5000"),
                QuoteSnapshot.unavailable(OTHER, "Demo"));
        assertEquals(STUTTGART, rows.get(0).listing());
        VenueProceeds unpriced = rows.get(1);
        assertEquals(FOURTH, unpriced.listing());
        same("1200", unpriced.grossProceeds().orElseThrow().amount());
        assertTrue(unpriced.netProceeds().isEmpty(), "an unknown fee is not a free sale");
        assertTrue(unpriced.rank().isEmpty());
        assertEquals(Coverage.NO_BID, rows.get(2).coverage());
        assertEquals(Coverage.NO_BID, rows.get(3).coverage());
        assertTrue(rows.get(2).grossProceeds().isEmpty());

        List<VenueProceeds> none = compare("500", quote(FOURTH, "2.40", "5000"));
        assertTrue(VenueComparison.best(none).isEmpty());
    }
}
