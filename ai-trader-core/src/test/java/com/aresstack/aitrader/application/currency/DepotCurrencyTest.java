package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.currency.CurrencySplitTest.MAY;
import static com.aresstack.aitrader.application.currency.CurrencySplitTest.RATES;
import static com.aresstack.aitrader.application.currency.CurrencySplitTest.bought;
import static com.aresstack.aitrader.application.currency.CurrencySplitTest.cents;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One dollar cost 0.80 euros in May and is 0.625 now, see {@link CurrencySplitTest}. */
class DepotCurrencyTest {
    private static final AccountId DEPOT = new AccountId("DEMO-DEPOT");
    private static final Instrument US_SHARE = instrument("US00DEMO0017", "Demo Inc.", "Aktie");
    private static final Instrument GERMAN_SHARE = instrument("DE000DEMO0A1", "Demo AG", "Aktie");
    private static final Instrument WARRANT = instrument("DE000DEMO0W5", "Call Demo Inc.", "Optionsschein");
    private static final DepotCurrency.Purchases IN_MAY = (account, position) -> List.of(bought(MAY, "10", "800"));

    @Test void aUsShareBoughtInEurosMovesWithTheDollar() {
        DepotCurrency depot = new DepotCurrency(RATES, ProductLinks::none, IN_MAY);

        DepotCurrency.Share share = depot.of(DEPOT, position(US_SHARE, "10", "80", "750"));
        assertEquals("USD", share.foreign());
        assertEquals("-175.00", cents(share.effect().orElseThrow().exchange().amount()), "1,000 dollars from 0.80 to 0.625");
        assertEquals("125.00", cents(share.effect().orElseThrow().price().amount()), "the price made up for most of it");
        assertEquals("", share.missing());

        DepotCurrency.Share home = depot.of(DEPOT, position(GERMAN_SHARE, "10", "80", "750"));
        assertFalse(home.concerned());
        assertEquals("", home.missing());
        assertTrue(home.effect().isEmpty());
    }

    @Test void aProductMovesWithTheCurrencyBehindItUnlessItIsHedged() {
        assertEquals("USD", warrant(terms("USD", false)).foreign());
        assertEquals("-175.00", cents(warrant(terms("USD", false)).effect().orElseThrow().exchange().amount()));
        assertEquals("USD", warrant(terms("Pkt", false)).foreign(), "index points count in the currency at home there");
        assertFalse(warrant(terms("EUR", false)).concerned());
        assertFalse(warrant(terms("USD", true)).concerned(), "hedged");
        assertEquals("", warrant(terms("USD", true)).missing());
        assertTrue(warrant(null).missing().startsWith("Zu diesem Produkt ist noch nicht bekannt"), warrant(null).missing());
    }

    private static DepotCurrency.Share warrant(DerivativeTerms terms) {
        ProductLink link = ProductLink.searching(WARRANT).to(US_SHARE, Optional.empty());
        ProductLink known = terms == null ? link : link.withTerms(terms, Optional.empty(), null);
        return new DepotCurrency(RATES, () -> links(known), IN_MAY).of(DEPOT, position(WARRANT, "10", "80", "750"));
    }

    @Test void whatIsMissingIsSaidAndNotGuessed() {
        PositionValuation position = position(US_SHARE, "10", "80", "750");

        assertTrue(new DepotCurrency(RATES, ProductLinks::none, (account, any) -> List.of()).of(DEPOT, position).missing().startsWith("Der Kauftag ist nicht bekannt."));
        DepotCurrency.Share noRate = new DepotCurrency(CurrencyRates.none(), ProductLinks::none, IN_MAY).of(DEPOT, position);
        assertEquals(CurrencyRates.none().missing("USD", "EUR"), noRate.missing());
        assertTrue(noRate.concerned());
        assertTrue(noRate.effect().isEmpty());
        DepotCurrency.Share noValue = new DepotCurrency(RATES, ProductLinks::none, IN_MAY).of(DEPOT, position(US_SHARE, "10", "80", null));
        assertEquals("Einstand oder Wert der Position ist nicht bekannt.", noValue.missing());
    }

    @Test void aDepotAddsUpWhatIsKnownAndCountsTheRest() {
        DepotCurrency depot = new DepotCurrency(RATES, ProductLinks::none, (account, position) -> position.position().quantity().intValue() == 7 ? List.of()
                : List.of(bought(MAY, "10", "800")));
        List<PositionValuation> positions = List.of(position(US_SHARE, "10", "80", "750"), position(US_SHARE, "20", "40", "900"),
                position(GERMAN_SHARE, "10", "80", "750"), position(US_SHARE, "7", "80", "600"));

        DepotCurrency.Sum sum = depot.sum(DEPOT, positions).orElseThrow();
        assertEquals("-350.00", cents(sum.exchange().amount()));
        assertEquals(1, sum.open());
        assertTrue(depot.sum(DEPOT, positions.subList(2, 4)).isEmpty(), "nothing known is not zero");
    }

    // ── What the bank's depot was bought for, from the imported trades ──────────

    @Test void importedTradesCountWhenTheyExplainEveryPiece() {
        Deque<Runnable> background = new ArrayDeque<>();
        List<PositionGroup> stored = new ArrayList<>(List.of(group("A", US_SHARE, buy("1", LocalDate.of(2026, 5, 11), "6", "480"), buy("2", LocalDate.of(2026, 6, 8), "4", "400"))));
        ImportedPurchases purchases = new ImportedPurchases(() -> List.copyOf(stored), background::add, Clock.fixed(Instant.parse("2026-07-06T16:00:00Z"), ZoneOffset.UTC));
        AtomicInteger told = new AtomicInteger();
        purchases.onChange(told::incrementAndGet);
        PositionValuation ten = position(US_SHARE, "10", "88", "900");

        assertTrue(purchases.of(DEPOT, ten).isEmpty(), "the disk is not read on the thread that asks");
        assertEquals(1, background.size());
        background.poll().run();
        assertEquals(1, told.get());
        assertEquals(List.of(bought(MAY, "6", "480"), bought(LocalDate.of(2026, 6, 8), "4", "400")), purchases.of(DEPOT, ten));
        assertTrue(purchases.of(DEPOT, position(US_SHARE, "11", "88", "900")).isEmpty(), "one piece came from somewhere else");
        assertTrue(purchases.of(DEPOT, position(GERMAN_SHARE, "10", "88", "900")).isEmpty());
        assertTrue(background.isEmpty(), "asked once a minute, not for every row");
    }

    @Test void theAccountWhoseImportFitsExplainsThePosition() {
        List<PositionGroup> two = List.of(group("A", US_SHARE, buy("1", LocalDate.of(2026, 5, 11), "6", "480")), group("B", US_SHARE, buy("2", LocalDate.of(2026, 6, 8), "4", "400")));
        ImportedPurchases purchases = new ImportedPurchases(() -> two, Runnable::run, Clock.systemUTC());

        assertEquals(List.of(bought(LocalDate.of(2026, 6, 8), "4", "400")), purchases.of(DEPOT, position(US_SHARE, "4", "100", "400")));
        assertEquals(2, purchases.of(DEPOT, position(US_SHARE, "10", "88", "900")).size());
        assertTrue(purchases.of(DEPOT, position(US_SHARE, "5", "88", "900")).isEmpty());
    }

    @Test void twoDepotsWithTheSamePiecesAreToldApartByTheirNames() {
        List<PositionGroup> two = List.of(group("Demo-Depot", US_SHARE, buy("1", LocalDate.of(2026, 5, 11), "4", "480")), group("Demo-Depot 2", US_SHARE, buy("2", LocalDate.of(2026, 6, 8), "4", "400")));
        ImportedPurchases purchases = new ImportedPurchases(() -> two, Runnable::run, Clock.systemUTC());
        PositionValuation four = position(US_SHARE, "4", "100", "400");

        assertEquals(List.of(bought(MAY, "4", "480")), purchases.of(DEPOT, four), "the bank writes DEMO-DEPOT");
        assertEquals(List.of(bought(LocalDate.of(2026, 6, 8), "4", "400")), purchases.of(new AccountId("DEMO-DEPOT-2"), four));
        assertTrue(purchases.of(new AccountId("OTHER"), four).isEmpty(), "nobody knows whose purchases these are");
        assertTrue(purchases.of(null, four).isEmpty());
    }

    @Test void aDepotTheImportNamesIsNotExplainedByAnotherOne() {
        PositionGroup sold = new PositionGroup("G-SOLD", "DEMO-DEPOT", InstrumentRef.ofWkn(GERMAN_SHARE.wkn(), GERMAN_SHARE.name()), null, List.of(), List.of(), List.of(),
                BigDecimal.ZERO, Money.zero("EUR"), null, List.of(), List.of());
        PositionGroup other = group("DEMO-DEPOT-2", US_SHARE, buy("1", LocalDate.of(2026, 5, 11), "4", "480"));
        PositionGroup unnamed = group("", US_SHARE, buy("2", LocalDate.of(2026, 6, 8), "4", "400"));
        List<PositionGroup> read = new ArrayList<>(List.of(sold, other));
        PositionValuation four = position(US_SHARE, "4", "100", "400");

        assertTrue(new ImportedPurchases(() -> read, Runnable::run, Clock.systemUTC()).of(DEPOT, four).isEmpty(), "its own files say nothing of these pieces");
        read.add(unnamed);
        assertEquals(List.of(bought(LocalDate.of(2026, 6, 8), "4", "400")), new ImportedPurchases(() -> read, Runnable::run, Clock.systemUTC()).of(DEPOT, four),
                "a file without a depot may be its own");
        read.add(group("DEMO-DEPOT", US_SHARE, buy("3", LocalDate.of(2026, 5, 11), "6", "480")));
        assertEquals(2, new ImportedPurchases(() -> read, Runnable::run, Clock.systemUTC()).of(DEPOT, position(US_SHARE, "10", "88", "900")).size());
    }

    @Test void severalPurchasesAreNotWeighedInAnotherCurrency() {
        ImportedTrade dollars = buy("1", MAY, "6", Money.of("480", "USD"));
        ImportedTrade later = buy("2", LocalDate.of(2026, 6, 8), "4", Money.of("400", "USD"));

        assertTrue(new ImportedPurchases(() -> List.of(group("A", US_SHARE, dollars, later)), Runnable::run, Clock.systemUTC())
                .of(DEPOT, position(US_SHARE, "10", "88", "900")).isEmpty());
        assertEquals(List.of(bought(MAY, "6", "480")), new ImportedPurchases(() -> List.of(group("A", US_SHARE, dollars)), Runnable::run, Clock.systemUTC())
                .of(DEPOT, position(US_SHARE, "6", "80", "500")), "alone it needs no weight");
    }

    @Test void anUnreadableHistoryLeavesThePartOpen() {
        ImportedPurchases purchases = new ImportedPurchases(() -> {
            throw new IllegalStateException("locked");
        }, Runnable::run, Clock.systemUTC());
        assertTrue(purchases.of(DEPOT, position(US_SHARE, "4", "100", "400")).isEmpty());
    }

    private static ImportedTrade buy(String id, LocalDate day, String quantity, String cost) {
        return buy(id, day, quantity, Money.eur(cost));
    }

    private static ImportedTrade buy(String id, LocalDate day, String quantity, Money cost) {
        return new ImportedTrade(id, new ImportSource(ImportSource.Kind.TURNOVER_OVERVIEW, "demo.csv", "demo", "1", "UTF-8", Instant.EPOCH), 1, "", InstrumentRef.of(US_SHARE), OrderDraft.Side.BUY,
                new BigDecimal(quantity), null, cost, day, null, null, null, null, null, null, "");
    }

    private static PositionGroup group(String account, Instrument instrument, ImportedTrade... buys) {
        List<FifoLots.Lot> lots = new ArrayList<>();
        List<PositionGroup.Leg> legs = new ArrayList<>();
        for (ImportedTrade buy : buys) {
            lots.add(new FifoLots.Lot(buy.id(), null, buy.quantity(), buy.turnover().amount()));
            legs.add(new PositionGroup.Leg(buy, PositionGroup.Role.OPENING));
        }
        return new PositionGroup("G-" + account, account, InstrumentRef.ofWkn(instrument.wkn(), instrument.name()), null, legs, List.of(), lots,
                lots.stream().map(FifoLots.Lot::quantity).reduce(BigDecimal.ZERO, BigDecimal::add), Money.zero("EUR"), null, List.of(), List.of());
    }

    // ── Helpers ─────────────────────────────────────────────────

    private static Instrument instrument(String isin, String name, String type) {
        return new Instrument(isin, name, "", "EUR", isin, isin.substring(5, 11), BigDecimal.ONE, List.of(), "", type);
    }

    private static PositionValuation position(Instrument instrument, String quantity, String averageCost, String value) {
        Listing listing = new Listing(new ListingId(instrument.id() + "@TRADEGATE"), instrument.id(), "TRADEGATE", "Tradegate", "EUR", BigDecimal.ONE);
        AccountPosition held = new AccountPosition(instrument.id(), new BigDecimal(quantity), new BigDecimal(averageCost), value == null ? null : new BigDecimal(value));
        return new ValueAccountPositions().value(held, "EUR", instrument, listing, null, Instant.parse("2026-07-06T16:00:00Z"));
    }

    private static DerivativeTerms terms(String currency, boolean quanto) {
        return new DerivativeTerms(InstrumentRef.of(WARRANT), ProductType.CLASSIC_CALL, Optional.empty(), currency, "EUR", new BigDecimal("100"), null, null,
                new BigDecimal("0.1"), null, null, null, quanto, false, "", null, "Test", null);
    }

    private static ProductLinks links(ProductLink known) {
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) { return known; }
            @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
    }
}
