package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The answer in plain words for a warrant on an American share, with invented venues, prices and fees. */
class VenueAnswerTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday: New York opens at 15:30 here. */
    private static final Instant MORNING = Instant.parse("2026-01-14T10:00:00Z"), EVENING = Instant.parse("2026-01-14T17:00:00Z"),
            NIGHT = Instant.parse("2026-01-14T22:30:00Z");
    private static final Instrument STOCK = new Instrument("DEMO-S", "Demo Beispiel Inc.", "", "USD", "US0000000000", "DEMOS1", BigDecimal.ONE,
            List.of(), "DBI", "Aktie");
    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Call", "", "EUR", "", "DEMOW1", BigDecimal.ONE, List.of(), "",
            "Optionsschein", "Musterbank AG");
    private static final ProductLink LINK = ProductLink.searching(WARRANT).to(STOCK, Optional.empty());
    private static final Listing PARTNER = venue("OTC", "Musterbank"), STUTTGART = venue("STU", "Stuttgart"), TRADEGATE = venue("TDG", "Tradegate");

    private static Listing venue(String exchange, String name) {
        return new Listing(new ListingId("DEMO-W." + exchange), "DEMO-W", exchange, name, "EUR", BigDecimal.ONE);
    }

    private static VenueQuote quote(Listing listing, String bid, String ask, String size, Instant time, Instant now) {
        BigDecimal pieces = new BigDecimal(size);
        return new VenueQuote(listing, Optional.of(new MarketDataSnapshot(listing, "realtime", Optional.empty(),
                bid == null ? Optional.empty() : Optional.of(new Quote(new BigDecimal(bid), pieces, time)),
                ask == null ? Optional.empty() : Optional.of(new Quote(new BigDecimal(ask), pieces, time)),
                null, null, null, null, null, now)), Freshness.WAITING, Optional.empty()).at(now, Duration.ofMinutes(15));
    }

    private static FeeRule rule(String venue, String fee) {
        return new FeeRule("r" + venue, "", "", venue, "", "", null, null, LocalDate.of(2026, 1, 1), null, "EUR", null, null, FeeRule.Basis.ORDER_VOLUME,
                new FeeSchedule(new BigDecimal(fee), null, null, null), BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Beispiel", MORNING);
    }

    private static final CostPlanning FEES = TariffCostPlanning.on(new FeeTariff("beispiel", BERLIN, List.of(rule("OTC", "0"), rule("STU", "4.90"),
            rule("TDG", "4.90")), "Beispiel", true));

    private static VenueAnswer answer(CostPlanning costs, Side side, ListingId chosen, SpreadMemory memory, Instant now, VenueQuote... rows) {
        VenueOffers.Answer answer = new VenueOffers(costs, CurrencyRates.none()).compare(new ExchangeBoard(WARRANT, List.of(rows), now),
                VenueOffers.Order.of(LINK, side, new BigDecimal("500")));
        return VenueAnswer.of(answer, chosen, LINK, HomeExchange.of(LINK.subject(), List.of(), now), memory, BERLIN);
    }

    @Test void theAnswerNamesVenueAmountAndWhatBelongsToIt() {
        VenueAnswer buy = answer(FEES, Side.BUY, null, SpreadMemory.fresh(), EVENING, quote(PARTNER, "3.85", "3.88", "10000", EVENING, EVENING),
                quote(STUTTGART, "3.84", "3.88", "10000", EVENING, EVENING), quote(TRADEGATE, "3.80", "3.95", "10000", EVENING, EVENING));
        assertEquals("Am günstigsten bei", buy.lead());
        assertEquals("Musterbank", buy.offer().orElseThrow().listing().venue());
        assertTrue(buy.offer().orElseThrow().direct());
        assertEquals("1.940,00 €", buy.amount());
        assertEquals(List.of("500 Stück zu 3,88 €, gebührenfrei", "4,90 € günstiger als bei Stuttgart", "Spanne 3 Cent (0,78 %)"), buy.facts());
        assertEquals("", buy.hint());

        assertEquals("Am günstigsten bei Musterbank (Direkthandel): 1.940,00 €. 500 Stück zu 3,88 €, gebührenfrei; 4,90 € günstiger als bei Stuttgart; Spanne 3 Cent (0,78 %).",
                buy.told());

        // The user sits at Tradegate: that is what he can save.
        VenueAnswer here = answer(FEES, Side.BUY, TRADEGATE.id(), SpreadMemory.fresh(), EVENING, quote(PARTNER, "3.85", "3.88", "10000", EVENING, EVENING),
                quote(STUTTGART, "3.84", "3.88", "10000", EVENING, EVENING), quote(TRADEGATE, "3.80", "3.95", "10000", EVENING, EVENING));
        assertEquals("39,90 € günstiger als bei Tradegate", here.facts().get(1));

        VenueAnswer sell = answer(FEES, Side.SELL, null, SpreadMemory.fresh(), EVENING, quote(PARTNER, "3.80", "3.88", "10000", EVENING, EVENING),
                quote(STUTTGART, "3.84", "3.88", "10000", EVENING, EVENING));
        assertEquals("Am meisten bringt", sell.lead());
        assertEquals("1.915,10 €", sell.amount());
        assertEquals("500 Stück zu 3,84 € nach Abzug von 4,90 € Gebühr", sell.facts().getFirst());
        assertEquals("15,10 € mehr als bei Musterbank", sell.facts().get(1));
    }

    @Test void anUnknownFeeIsSaidAndNotLeftOut() {
        VenueAnswer buy = answer(CostPlanning.unavailable("kein Tarif"), Side.BUY, null, SpreadMemory.fresh(), EVENING,
                quote(PARTNER, "3.85", "3.88", "10000", EVENING, EVENING));
        assertEquals("1.940,00 €", buy.amount());
        assertEquals("500 Stück zu 3,88 €, Gebühr noch offen", buy.facts().getFirst());
    }

    @Test void whatStandsInTheWayIsAHint() {
        assertEquals("New York öffnet erst um 15:30. Bis dahin ist die Spanne meist größer.", answer(FEES, Side.BUY, null, SpreadMemory.fresh(), MORNING,
                quote(PARTNER, "3.80", "3.89", "10000", MORNING, MORNING)).hint());
        assertEquals("Zu diesem Kurs liegen dort nur 200 Stück, der Rest kann teurer werden.", answer(FEES, Side.BUY, null, SpreadMemory.fresh(), EVENING,
                quote(STUTTGART, "3.80", "3.89", "200", EVENING, EVENING)).hint());
        // The issuer's own price is hours old while Stuttgart goes on.
        VenueAnswer without = answer(FEES, Side.BUY, null, SpreadMemory.fresh(), EVENING,
                quote(PARTNER, "3.80", "3.89", "10000", EVENING.minusSeconds(7200), EVENING), quote(STUTTGART, "3.80", "3.89", "10000", EVENING, EVENING));
        assertEquals("Der Emittent stellt gerade keine Kurse.", without.hint());
        assertTrue(without.told().endsWith(". Der Emittent stellt gerade keine Kurse."), without.told());
    }

    @Test void atNightTheLastPricesAreNoOfferButAreShown() {
        Instant late = Instant.parse("2026-01-14T20:58:00Z");
        VenueAnswer night = answer(FEES, Side.BUY, null, SpreadMemory.fresh(), NIGHT, quote(TRADEGATE, "3.80", "3.89", "10000", late, NIGHT),
                quote(venue("GTX", "gettex"), "3.80", "3.90", "10000", late, NIGHT));
        assertEquals("Zuletzt am günstigsten bei", night.lead());
        assertTrue(night.facts().contains("Kurs von 21:58"), night.facts()::toString);
        assertEquals("Gerade hat kein Handelsplatz geöffnet. Tradegate öffnet morgen um 07:30.", night.hint());
    }

    @Test void withoutAPriceTheReasonIsSaid() {
        // Sold out: the issuer takes the warrant back but does not sell it any more.
        VenueAnswer sold = answer(FEES, Side.BUY, null, SpreadMemory.fresh(), EVENING, quote(PARTNER, "3.80", null, "10000", EVENING, EVENING));
        assertEquals("Gerade wird nur zurückgekauft: Verkaufen geht, Kaufen nicht.", sold.lead());
        assertEquals(sold.lead(), sold.told());
        assertEquals("Kurse werden geladen …", answer(FEES, Side.BUY, null, SpreadMemory.fresh(), EVENING,
                new VenueQuote(PARTNER, Optional.empty(), Freshness.WAITING, Optional.empty())).lead());
        Instrument index = new Instrument("DEMO-I", "Demo Index", "", "Pkt", "", "", null, List.of("IX"), "", "Index");
        VenueOffers.Answer none = new VenueOffers(FEES, CurrencyRates.none()).compare(new ExchangeBoard(index, List.of(), EVENING),
                VenueOffers.Order.of(index, Side.BUY, BigDecimal.ONE));
        assertEquals("Einen Index kann man nicht kaufen, nur Produkte darauf.",
                VenueAnswer.of(none, null, ProductLink.itself(index), Optional.empty(), SpreadMemory.fresh(), BERLIN).lead());
    }
}
