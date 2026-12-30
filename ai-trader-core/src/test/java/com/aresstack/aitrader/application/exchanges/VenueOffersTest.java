package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.exchanges.VenueOffer.Standing;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Where an order costs the least, with invented venues, prices and fees. */
class VenueOffersTest {
    /** A Wednesday evening in winter: New York and the German evening venues trade, Xetra has closed. */
    private static final Instant EVENING = Instant.parse("2026-01-14T17:00:00Z");
    /** The same day before noon: New York is not open yet. */
    private static final Instant MORNING = Instant.parse("2026-01-14T10:00:00Z");
    private static final Instrument SHARE = new Instrument("DEMO-S", "Demo Beispiel Inc.", "", "USD", "US0000000000", "DEMOS1", BigDecimal.ONE,
            List.of(), "DBI", "Aktie");
    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Call", "", "EUR", "", "DEMOW1", BigDecimal.ONE,
            List.of(), "", "Optionsschein", "Musterbank AG");

    private static Listing venue(String exchange, String name, String currency) {
        return new Listing(new ListingId("DEMO." + exchange), "DEMO", exchange, name, currency, BigDecimal.ONE);
    }

    private static final Listing NEW_YORK = venue("NYSE", "New York", "USD"), TRADEGATE = venue("TDG", "Tradegate", "EUR"),
            XETRA = venue("ETR", "Xetra", "EUR"), STUTTGART = venue("STU", "Stuttgart", "EUR"), PARTNER = venue("X17", "LT Musterbank", "EUR");

    private static VenueQuote quote(Listing listing, String bid, String ask, String size, Instant time, Instant now) {
        return quote(listing, "realtime", bid, ask, size, time, now);
    }

    private static VenueQuote quote(Listing listing, String quality, String bid, String ask, String size, Instant time, Instant now) {
        BigDecimal pieces = size == null ? null : new BigDecimal(size);
        MarketDataSnapshot snapshot = new MarketDataSnapshot(listing, quality, Optional.empty(),
                bid == null ? Optional.empty() : Optional.of(new Quote(new BigDecimal(bid), pieces, time)),
                ask == null ? Optional.empty() : Optional.of(new Quote(new BigDecimal(ask), pieces, time)),
                null, null, null, null, null, now);
        return new VenueQuote(listing, Optional.of(snapshot), Freshness.WAITING, Optional.empty()).at(now, Duration.ofMinutes(15));
    }

    private static FeeRule rule(String id, String venue, String fixed, String percent) {
        return rule(id, venue, "EUR", fixed, percent);
    }

    private static FeeRule rule(String id, String venue, String currency, String fixed, String percent) {
        return new FeeRule(id, "", "", venue, "", "", null, null, LocalDate.of(2026, 1, 1), null, currency, null, null, FeeRule.Basis.ORDER_VOLUME,
                new FeeSchedule(new BigDecimal(fixed), percent == null ? null : new BigDecimal(percent), null, null), BigDecimal.ZERO,
                FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Beispiel", MORNING);
    }

    private static CostPlanning tariff(FeeRule... rules) {
        return TariffCostPlanning.on(new FeeTariff("beispiel", ZoneId.of("Europe/Berlin"), List.of(rules), "Beispiel", true));
    }

    /** One euro is 1.25 dollars. */
    private static final CurrencyRates RATES = new CurrencyRates() {
        @Override public Optional<ExchangeRate> rate(String from, String to) {
            if (from.equals(to)) return CurrencyRates.none().rate(from, to);
            return !from.equals("USD") || !to.equals("EUR") ? Optional.empty() : Optional.of(new ExchangeRate("USD", "EUR", new BigDecimal("0.8"),
                    ExchangeRate.Kind.QUOTED, LocalDate.of(2026, 1, 14), EVENING, "Beispiel", DataQuality.LIVE));
        }
        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) { return rate(from, to); }
        @Override public String missing(String from, String to) { return "kein Kurs"; }
        @Override public Subscription onChange(Runnable listener) { return () -> { }; }
    };

    private static VenueOffers.Answer buy(CostPlanning costs, CurrencyRates rates, Instrument instrument, String quantity, Instant now, VenueQuote... rows) {
        return new VenueOffers(costs, rates).compare(new ExchangeBoard(instrument, List.of(rows), now),
                VenueOffers.Order.of(instrument, Side.BUY, new BigDecimal(quantity)));
    }

    private static List<String> venues(VenueOffers.Answer answer) {
        return answer.rows().stream().map(row -> row.listing().venue()).toList();
    }

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    @Test void dollarsAndEurosAreComparedWithTheirFees() {
        // 10 pieces: 1,250 USD are 1,000 EUR plus 12.90 abroad; 1,003 EUR plus 4.90 at home are the cheaper ones.
        VenueOffers.Answer answer = buy(tariff(rule("home", "Tradegate", "4.90", null), rule("abroad", "NYSE", "12.90", null)), RATES, SHARE, "10", EVENING,
                quote(NEW_YORK, "124.90", "125.00", "500", EVENING, EVENING), quote(TRADEGATE, "99.90", "100.30", "500", EVENING, EVENING));
        assertEquals(List.of("Tradegate", "New York"), venues(answer));
        same("1007.90", answer.best().orElseThrow().value().orElseThrow().total().orElseThrow().amount());
        VenueOffer abroad = answer.rows().get(1);
        same("1012.90", abroad.value().orElseThrow().total().orElseThrow().amount());
        same("5", abroad.behind().orElseThrow().amount());
        assertEquals("USD", abroad.value().orElseThrow().volume().currency());
        assertTrue(abroad.value().orElseThrow().converted());
        assertEquals("EUR", answer.currency());
        assertFalse(answer.feesMissing());
        assertEquals(1, answer.rates(RATES).size(), "one rate for all venues in dollars, and none for euros");
        assertTrue(answer.rates(RATES).getFirst().startsWith("1 EUR = 1,2500 USD"), answer.rates(RATES)::toString);
    }

    /** A sum of money becomes the pieces it pays for at the best price; a number once found stays while it still fits. */
    @Test void aSumOfMoneyIsComparedByItsPieces() {
        VenueOffers offers = new VenueOffers(tariff(rule("all", "", "4.90", null)), RATES);
        ExchangeBoard board = new ExchangeBoard(SHARE, List.of(quote(TRADEGATE, "99.90", "100.30", "500", EVENING, EVENING), quote(STUTTGART, "99.90", "101.00", "500", EVENING, EVENING)), EVENING);
        OrderAmount thousand = OrderAmount.money(new BigDecimal(1000));
        same("9", offers.compare(board, ProductLink.itself(SHARE), Side.BUY, thousand, null).order().quantity());
        same("10", offers.compare(board, ProductLink.itself(SHARE), Side.BUY, thousand, BigDecimal.TEN).order().quantity());
        same("25", offers.compare(board, ProductLink.itself(SHARE), Side.SELL, OrderAmount.pieces(new BigDecimal(25)), null).order().quantity());
    }

    @Test void aFeeInDollarsIsMeantForOrdersInDollars() {
        // The tariff names 15 USD for orders abroad; the general rule in euros does not apply to them.
        VenueOffers.Answer answer = buy(tariff(rule("all", "", "4.90", null), rule("abroad", "NYSE", "USD", "15", null)), RATES, SHARE, "10", EVENING,
                quote(NEW_YORK, "124.90", "125.00", "500", EVENING, EVENING), quote(TRADEGATE, "99.90", "100.30", "500", EVENING, EVENING));
        same("1012.00", answer.rows().get(1).value().orElseThrow().total().orElseThrow().amount());
        same("12.00", answer.rows().get(1).value().orElseThrow().fee().total().orElseThrow().amount());
        same("1007.90", answer.best().orElseThrow().value().orElseThrow().total().orElseThrow().amount());
    }

    @Test void aSaleGoesWhereMostArrives() {
        VenueOffers offers = new VenueOffers(tariff(rule("a", "Tradegate", "4.90", null), rule("b", "Stuttgart", "9.90", null)), RATES);
        VenueOffers.Answer answer = offers.compare(new ExchangeBoard(SHARE, List.of(quote(STUTTGART, "100.40", "101", "500", EVENING, EVENING),
                quote(TRADEGATE, "100.00", "101", "500", EVENING, EVENING)), EVENING), VenueOffers.Order.of(SHARE, Side.SELL, BigDecimal.TEN));
        assertEquals("Tradegate", answer.best().orElseThrow().listing().venue(), "the higher bid loses to its fee");
        same("995.10", answer.best().orElseThrow().value().orElseThrow().total().orElseThrow().amount());
        same("1", answer.rows().get(1).behind().orElseThrow().amount());
    }

    @Test void whatCanBeHadNowComesBeforeAPriceThatLooksBetter() {
        CostPlanning costs = tariff(rule("all", "", "4.90", null));
        VenueOffers.Answer answer = buy(costs, RATES, SHARE, "100", EVENING,
                quote(XETRA, "95", "95.10", "900", EVENING.minusSeconds(1800), EVENING),
                quote(STUTTGART, "98", "98.10", "40", EVENING, EVENING),
                quote(venue("FRA", "Frankfurt", "EUR"), "delayed", "96", "96.10", "900", EVENING.minusSeconds(600), EVENING),
                quote(TRADEGATE, "100", "100.10", "900", EVENING, EVENING),
                quote(venue("MUN", "München", "EUR"), "97", null, "900", EVENING, EVENING));
        assertEquals(List.of("Tradegate", "Stuttgart", "Frankfurt", "Xetra", "München"), venues(answer));
        assertEquals(List.of(Standing.NOW, Standing.PARTLY, Standing.DELAYED, Standing.BEFORE, Standing.NONE),
                answer.rows().stream().map(VenueOffer::standing).toList());
        assertEquals(List.of(1, 2, 3, 4, 0), answer.rows().stream().map(VenueOffer::rank).toList());
        assertTrue(answer.rows().get(3).behind().isEmpty(), "yesterday's bargain is no difference");
        assertTrue(answer.rows().get(3).session().closed());
        assertEquals(Optional.of(new BigDecimal("40")), answer.rows().get(1).pieces());
    }

    @Test void beforeNewYorkOpensItsPriceIsOnlyTheLastOne() {
        VenueOffers.Answer answer = buy(tariff(rule("all", "", "4.90", null)), RATES, SHARE, "10", MORNING,
                quote(NEW_YORK, "118", "119", "500", MORNING, MORNING), quote(TRADEGATE, "99", "101", "500", MORNING, MORNING));
        VenueOffer abroad = answer.row(NEW_YORK.id()).orElseThrow();
        assertEquals(Standing.BEFORE, abroad.standing(), "prices before the session are not for the brokers here");
        assertEquals(Optional.of(Instant.parse("2026-01-14T14:30:00Z")), abroad.session().changes());
        assertEquals("Tradegate", answer.best().orElseThrow().listing().venue());
        assertEquals(Optional.of(Instant.parse("2026-01-14T21:00:00Z")), answer.best().orElseThrow().session().changes(), "until 22:00 in Berlin");
    }

    @Test void aVenueThatQuotesAfterItsHoursIsNotClosed() {
        Instant late = Instant.parse("2026-01-14T21:30:00Z");
        Listing longer = venue("LSX", "LS Exchange", "EUR");
        VenueOffers.Answer answer = buy(tariff(rule("all", "", "4.90", null)), RATES, SHARE, "10", late,
                quote(TRADEGATE, "99", "99.10", "500", late.minusSeconds(1801), late), quote(longer, "100", "100.40", "500", late, late));
        assertEquals("LS Exchange", answer.best().orElseThrow().listing().venue());
        assertEquals(Standing.NOW, answer.best().orElseThrow().standing());
        assertEquals(Standing.BEFORE, answer.rows().get(1).standing());
        // The last prices of the evening do not keep a venue open.
        Instant after = Instant.parse("2026-01-14T21:05:00Z");
        assertEquals(Standing.BEFORE, buy(tariff(), RATES, SHARE, "10", after,
                quote(TRADEGATE, "99", "99.10", "500", after.minusSeconds(301), after)).rows().getFirst().standing());
    }

    @Test void withoutAnyFeeThePriceDecidesAndTheGapIsSaid() {
        VenueOffers.Answer answer = buy(CostPlanning.unavailable("kein Tarif"), RATES, SHARE, "10", EVENING,
                quote(TRADEGATE, "100", "100.20", "500", EVENING, EVENING), quote(STUTTGART, "100", "100.10", null, EVENING, EVENING));
        assertTrue(answer.feesMissing());
        assertEquals("Stuttgart", answer.best().orElseThrow().listing().venue());
        assertEquals(Standing.NOW, answer.best().orElseThrow().standing(), "a venue that names no size is not held against it");
        assertTrue(answer.best().orElseThrow().pieces().isEmpty());
        assertTrue(answer.best().orElseThrow().value().orElseThrow().total().isEmpty(), "an unknown fee is not free");
        same("1", answer.rows().get(1).behind().orElseThrow().amount());
    }

    @Test void aVenueWithUnknownFeeStandsBehindTheKnownOnes() {
        VenueOffers.Answer answer = buy(tariff(rule("only", "Tradegate", "4.90", null)), RATES, SHARE, "10", EVENING,
                quote(STUTTGART, "100", "100.10", "500", EVENING, EVENING), quote(TRADEGATE, "100", "100.20", "500", EVENING, EVENING));
        assertEquals(List.of("Tradegate", "Stuttgart"), venues(answer));
        assertTrue(answer.rows().get(1).behind().isEmpty(), "its real cost is not known");
        assertFalse(answer.feesMissing());
    }

    @Test void withoutARateForeignPricesAreNotMixedIn() {
        VenueOffers.Answer mixed = buy(tariff(rule("all", "", "4.90", null)), CurrencyRates.none(), SHARE, "10", EVENING,
                quote(NEW_YORK, "80", "80.10", "500", EVENING, EVENING), quote(TRADEGATE, "100", "100.20", "500", EVENING, EVENING));
        assertEquals("Tradegate", mixed.best().orElseThrow().listing().venue());
        assertEquals(0, mixed.row(NEW_YORK.id()).orElseThrow().rank());
        assertEquals(List.of("kein Kurs"), mixed.rates(RATES), "and it can be said why");
        // With dollars alone the dollars are compared.
        VenueOffers.Answer alone = buy(tariff(rule("all", "", "4.90", null)), CurrencyRates.none(), SHARE, "10", EVENING,
                quote(NEW_YORK, "80", "80.10", "500", EVENING, EVENING), quote(venue("NAS", "Nasdaq", "USD"), "80", "80.05", "500", EVENING, EVENING));
        assertEquals("USD", alone.currency());
        assertEquals("Nasdaq", alone.best().orElseThrow().listing().venue());
        assertTrue(alone.feesMissing());
    }

    @Test void theIssuersOwnDeskIsRecognised() {
        VenueOffers.Answer answer = buy(tariff(rule("partner", "Musterbank", "0", null), rule("local", "Stuttgart", "4.90", null)), RATES, WARRANT, "1000",
                EVENING, quote(STUTTGART, "1.21", "1.22", "10000", EVENING, EVENING), quote(PARTNER, "1.21", "1.22", "10000", EVENING, EVENING));
        VenueOffer best = answer.best().orElseThrow();
        assertEquals("LT Musterbank", best.listing().venue());
        assertTrue(best.direct());
        assertFalse(answer.rows().get(1).direct());
        assertEquals(VenueSession.State.UNKNOWN, best.session().state(), "nobody publishes the issuer's hours; his prices tell");
        same("4.90", answer.rows().get(1).behind().orElseThrow().amount());

        assertTrue(VenueOffers.direct(venue("Y1", "Musterbank", "EUR"), "Musterbank AG"));
        assertTrue(VenueOffers.direct(venue("Y2", "Direkthandel", "EUR"), ""));
        assertFalse(VenueOffers.direct(venue("DUS", "Düsseldorf", "EUR"), "Musterbank Trinkhaus AG, Düsseldorf"));
        assertFalse(VenueOffers.direct(venue("XX", "Börse Frankfurt", "EUR"), "Beispielbank Frankfurt"));
    }

    /** The broker names no issuer for a warrant, only the partner among the venues. */
    @Test void aBankAmongTheVenuesIsThePartnerItself() {
        for (String name : List.of("Société Générale", "Commerzbank", "BNP Paribas", "LT Beispielbank", "Lang & Schwarz")) {
            assertTrue(VenueOffers.direct(venue("77", name, "EUR"), ""), name);
        }
        for (String name : List.of("Quotrix", "gettex", "Frankfurt", "Xetra", "Hamburg", "LS Exchange", "Tradegate", "Stuttgart")) {
            assertFalse(VenueOffers.direct(venue("77", name, "EUR"), ""), name);
        }
    }

    /** Outside its trading Xetra shows orders without a limit; the provider sends them as a price of zero. */
    @Test void ordersWithoutALimitAreNoPrice() {
        VenueQuote xetra = quote(XETRA, "0", "0", "300", EVENING, EVENING);
        assertTrue(xetra.bid().isEmpty());
        assertTrue(xetra.ask().isEmpty());
        assertTrue(xetra.unpriced(BookSide.BID));
        assertTrue(xetra.unpriced(BookSide.ASK));
        assertFalse(quote(TRADEGATE, "99", null, "300", EVENING, EVENING).unpriced(BookSide.BID));
        assertFalse(quote(TRADEGATE, "99", null, "300", EVENING, EVENING).unpriced(BookSide.ASK));

        ExchangeBoard board = new ExchangeBoard(SHARE, List.of(xetra, quote(TRADEGATE, "99", "99.10", "500", EVENING, EVENING),
                quote(STUTTGART, "99", "99.20", "500", EVENING, EVENING)), EVENING);
        assertEquals(Optional.of(TRADEGATE.id()), board.bestAsk("EUR").map(row -> row.listing().id()), "nothing is cheaper than nothing");
        VenueOffers.Answer answer = new VenueOffers(tariff(rule("all", "", "4.90", null)), RATES).compare(board, VenueOffers.Order.of(SHARE, Side.BUY, BigDecimal.TEN));
        assertEquals(Standing.NONE, answer.row(XETRA.id()).orElseThrow().standing());
    }

    /** The demo and some providers send Xetra's last prices again and again; its trading is over all the same. */
    @Test void xetraIsClosedWhenItsTradingEnds() {
        VenueOffers.Answer answer = buy(tariff(rule("all", "", "4.90", null)), RATES, SHARE, "10", EVENING,
                quote(XETRA, "95", "95.10", "900", EVENING, EVENING), quote(TRADEGATE, "100", "100.10", "900", EVENING, EVENING));
        assertEquals("Tradegate", answer.best().orElseThrow().listing().venue());
        assertEquals(Standing.BEFORE, answer.row(XETRA.id()).orElseThrow().standing());
    }

    @Test void onePieceIsPricedWhereItCanBeHad() {
        VenueOffers offers = new VenueOffers(tariff(), RATES);
        ExchangeBoard board = new ExchangeBoard(SHARE, List.of(quote(NEW_YORK, "124.90", "125.00", "500", EVENING, EVENING),
                quote(TRADEGATE, "99.90", "100.30", "500", EVENING, EVENING), quote(XETRA, "90", "90.10", "500", EVENING.minusSeconds(3600), EVENING)), EVENING);
        same("100", offers.piece(board, Side.BUY).orElseThrow().amount());
        same("99.92", offers.piece(board, Side.SELL).orElseThrow().amount());
        assertEquals("EUR", offers.piece(board, Side.BUY).orElseThrow().currency());
        ExchangeBoard night = new ExchangeBoard(SHARE, List.of(quote(XETRA, "90", "90.10", "500", EVENING.minusSeconds(3600), EVENING)), EVENING);
        same("90.1", offers.piece(night, Side.BUY).orElseThrow().amount());
        assertTrue(offers.piece(new ExchangeBoard(SHARE, List.of(), EVENING), Side.BUY).isEmpty());
    }

    @Test void theProductGroupFollowsTheBrokersCategory() {
        List<String> groups = new ArrayList<>();
        for (String type : List.of("Aktie", "Optionsschein", "Fonds", "ETF", "Mini-Future", "Strukturiertes Produkt", "Anleihe")) {
            groups.add(VenueOffers.productGroup(new Instrument("i", "n", "", "EUR", "", "", BigDecimal.ONE, List.of(), "", type)));
        }
        assertEquals(List.of("SHARE", "WARRANT", "ETF", "ETF", "CERTIFICATE", "CERTIFICATE", ""), groups);
    }

    @Test void theLastTradingDayOfTheYearEndsEarlyAtXetra() {
        Instant afternoon = Instant.parse("2026-12-30T14:00:00Z");
        VenueSession session = VenueSession.at(SHARE, XETRA, afternoon);
        assertTrue(session.closed());
        assertEquals(Optional.of(Instant.parse("2027-01-04T08:00:00Z")), session.changes(), "the next trading day is the Monday after New Year");
        assertEquals(VenueSession.State.OPEN, VenueSession.at(SHARE, XETRA, afternoon.minusSeconds(7200)).state());
    }
}
