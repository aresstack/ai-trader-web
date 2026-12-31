package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.alerts.sources.PositionAlarms;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms.Offer;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms.Position;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms.Purchase;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.alerts.Bench.DEMO;
import static com.aresstack.aitrader.application.alerts.Bench.VENUE;
import static com.aresstack.aitrader.application.alerts.Bench.of;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the program asks after a purchase, and what becomes of it. */
class PositionAlarmsTest {
    private static final AccountId PRACTICE = PracticeAccounts.numbered(1);
    private static final Instrument PRODUCT = new Instrument("demo-w", "Demo Schein 1", "Demo", "EUR", "DEMO00000007", "DEMO07", BigDecimal.ONE, List.of("DEMO"));

    private final Bench bench = new Bench();
    private final AlertDesk desk = bench.start();
    private ProductLink link;
    private BigDecimal price = of(100);
    private final PositionAlarms alarms = new PositionAlarms(desk, bench.market, this::links, listing -> Optional.ofNullable(price), () -> 20, bench.clock);

    private ProductLinks links() {
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) { return instrument.equals(PRODUCT) ? link : ProductLink.itself(instrument); }
            @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
    }

    private static ProductLink product(ProductType type, String barrier) {
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.of(PRODUCT), type, Optional.empty(), "EUR", "EUR", of(100), null,
                barrier == null ? null : new BigDecimal(barrier), new BigDecimal("0.1"), LocalDate.parse("2027-06-16"), LocalDate.parse("2027-06-23"), null,
                false, false, "Demo", Set.of(), "Demo", Instant.parse("2027-03-10T08:00:00Z"));
        return ProductLink.searching(PRODUCT).withTerms(terms, Optional.empty(), Instant.parse("2027-03-10T08:00:00Z")).to(DEMO, Optional.of(VENUE));
    }

    /** Ninety days around 100, each two up and two down; one at 118 and a later one at 94, on which it fell to 92. */
    private void past() {
        double[][] days = new double[90][];
        for (int i = 0; i < days.length; i++) {
            double close = i == 60 ? 118 : i == 82 ? 94 : 100;
            days[i] = new double[]{close, close + 2, close - 2, close};
        }
        bench.market.candles(AggregationPeriod.ONE_DAY, "2026-11-04T00:00", days);
    }

    private Purchase bought() {
        return new Purchase(PRACTICE, DEMO, VENUE, false, false);
    }

    @Test
    void aShareIsWatchedBelowItsLastLowAndAtItsLastHigh() {
        past();
        Offer offer = alarms.after(bought()).orElseThrow();
        assertEquals("Stopp und Ziel als Alarm?", offer.title());
        assertEquals(DEMO, offer.about());
        AlertRequest stop = offer.alarms().getFirst(), target = offer.alarms().getLast();
        assertEquals("Demo Industrie AG unter 90,86 € (−9,1 %) und über 120,00 € (+20 %)", offer.text());
        assertEquals("Stopp deiner Position im Übungskonto, unter dem Tief vom 26. Februar.", stop.note());
        assertEquals("Ziel deiner Position im Übungskonto, Hoch vom 27. Januar.", target.note());
        assertNull(stop.until());
        assertTrue(alarms.after(bought()).isEmpty(), "further pieces of the same position ask nothing again");
    }

    @Test
    void whoeverFollowedAnIdeaIsOfferedItsPrices() {
        past();
        link = product(ProductType.CLASSIC_CALL, null);
        alarms.follow((held, about, rising, currency) -> held.equals(PRODUCT) && about.equals(DEMO) && rising && currency.equals("EUR")
                ? Optional.of(new PositionAlarms.Intent(of(97), of(109), "wie in der Handelsidee")) : Optional.empty());
        Offer both = alarms.after(new Purchase(PRACTICE, PRODUCT, null, false, false)).orElseThrow();
        assertEquals("Demo Industrie AG unter 97,00 € (−3,0 %) und über 109,00 € (+9,0 %), wie in der Handelsidee", both.text());
        assertEquals("Stopp für Demo Schein 1 im Übungskonto, wie in der Handelsidee.", both.alarms().getFirst().note());

        // A price the course has passed already is none to wait for any more.
        price = of(96);
        Offer late = alarms.stopFor(PRACTICE, PRODUCT, null).orElseThrow();
        assertTrue(late.text().startsWith("Demo Industrie AG unter ") && !late.text().contains("97,00") && !late.text().contains("Handelsidee"), late.text());
        assertEquals("Demo Industrie AG über 109,00 € (+14 %), wie in der Handelsidee", alarms.targetFor(PRACTICE, PRODUCT, null).orElseThrow().text());
        price = of(100);
        assertEquals("Demo Industrie AG unter 90,86 € (−9,1 %) und über 120,00 € (+20 %)", alarms.after(bought()).orElseThrow().text(), "the share itself was bought for another reason");
    }

    @Test
    void whatWasSoldTakesItsAlarmsAlong() {
        past();
        List<Alert> set = desk.addAll(alarms.after(bought()).orElseThrow().alarms());
        assertEquals(Optional.of(new Position(PRACTICE, DEMO.id())), PositionAlarms.of(set.getFirst()));
        assertEquals(Optional.of(new Position(PRACTICE, DEMO.id())), PositionAlarms.of(set.getLast()));
        alarms.sold(new Position(null, DEMO.id()));
        assertEquals(2, desk.all().size(), "the depot of the bank is another place");
        bench.price(100);
        bench.price(90);
        alarms.sold(new Position(PRACTICE, DEMO.id()));
        assertEquals(List.of(set.getFirst().id()), desk.all().stream().map(Alert::id).toList(), "what has gone off waits to be seen");
        assertTrue(alarms.after(bought()).isPresent(), "bought again it is another position");
    }

    @Test
    void theDepotOfTheBankIsNamedNowhere() {
        past();
        Offer offer = alarms.after(new Purchase(null, DEMO, null, false, false)).orElseThrow();
        assertEquals("Stopp deiner Position, unter dem Tief vom 26. Februar.", offer.alarms().getFirst().note());
        Alert stop = desk.addAll(offer.alarms()).getFirst();
        assertEquals(Optional.of(new Position(null, DEMO.id())), PositionAlarms.of(stop));
        assertEquals(Set.of(new Position(null, DEMO.id())), alarms.known());
        assertTrue(PositionAlarms.of(desk.add(AlertRequest.below(DEMO, VENUE, of(80)).key("position:"))).isEmpty());
    }

    @Test
    void onlyWhatIsMissingIsOffered() {
        past();
        Offer target = alarms.after(new Purchase(PRACTICE, DEMO, VENUE, true, false)).orElseThrow();
        assertEquals("Ziel als Alarm?", target.title());
        assertEquals("Demo Industrie AG über 120,00 € (+20 %)", target.text());
        alarms.sold(new Position(PRACTICE, DEMO.id()));
        assertTrue(alarms.after(new Purchase(PRACTICE, DEMO, VENUE, true, true)).isEmpty(), "both go along as orders");
        bench.price(100);
        desk.add(AlertRequest.above(DEMO, VENUE, of(110)));
        assertEquals("Stopp als Alarm?", alarms.after(bought()).orElseThrow().title(), "above the price somebody watches already");
        alarms.sold(new Position(PRACTICE, DEMO.id()));
        desk.add(AlertRequest.below(DEMO, VENUE, of(70)));
        assertEquals("Stopp als Alarm?", alarms.after(bought()).orElseThrow().title(), "thirty percent below is no stop");
        alarms.sold(new Position(PRACTICE, DEMO.id()));
        desk.add(AlertRequest.below(DEMO, VENUE, of(95)));
        assertTrue(alarms.after(bought()).isEmpty());
    }

    @Test
    void aWarrantIsWatchedAtItsShareUntilItsLastDay() {
        past();
        link = product(ProductType.CLASSIC_CALL, null);
        Offer offer = alarms.after(new Purchase(PRACTICE, PRODUCT, null, false, false)).orElseThrow();
        assertEquals("Demo Industrie AG unter 90,86 € (−9,1 %) und über 120,00 € (+20 %)", offer.text());
        AlertRequest stop = offer.alarms().getFirst();
        assertEquals("Stopp für Demo Schein 1 im Übungskonto, unter dem Tief vom 26. Februar.", stop.note());
        assertEquals(Instant.parse("2027-06-16T22:00:00Z"), stop.until());
        assertEquals(Optional.of(new Position(PRACTICE, PRODUCT.id())), PositionAlarms.of(desk.add(stop)));
    }

    @Test
    void aPutLosesWhenItsShareRises() {
        past();
        link = product(ProductType.CLASSIC_PUT, null);
        Offer offer = alarms.after(new Purchase(PRACTICE, PRODUCT, null, false, false)).orElseThrow();
        assertEquals("Demo Industrie AG über 110,24 € (+10 %) und unter 81,15 € (−19 %)", offer.text());
        assertEquals("Stopp für Demo Schein 1 im Übungskonto.", offer.alarms().getFirst().note());
    }

    @Test
    void theStopOfAKnockOutComesBeforeItsBarrier() {
        past();
        link = product(ProductType.TURBO_LONG, "95");
        Offer offer = alarms.after(new Purchase(PRACTICE, PRODUCT, null, false, false)).orElseThrow();
        assertTrue(offer.text().startsWith("Demo Industrie AG unter 97,50 € (−2,5 %) und über "), offer.text());
        assertEquals("Stopp für Demo Schein 1 im Übungskonto, auf halbem Weg zur Barriere.", offer.alarms().getFirst().note());
        alarms.sold(new Position(PRACTICE, PRODUCT.id()));
        link = product(ProductType.TURBO_LONG, "70");
        assertTrue(alarms.after(new Purchase(PRACTICE, PRODUCT, null, false, false)).orElseThrow().text().startsWith("Demo Industrie AG unter 90,86 €"),
                "a barrier far away changes nothing");
    }

    @Test
    void whoeverAsksGetsOneSideAtATime() {
        past();
        alarms.after(bought());
        bench.price(100);
        desk.add(AlertRequest.below(DEMO, VENUE, of(95)));
        Offer stop = alarms.stopFor(PRACTICE, DEMO, VENUE).orElseThrow();
        assertEquals("Demo Industrie AG unter 90,86 € (−9,1 %)", stop.text(), "also when they were asked before and another alarm waits close by");
        assertEquals("Demo Industrie AG über 120,00 € (+20 %)", alarms.targetFor(PRACTICE, DEMO, VENUE).orElseThrow().text());
        alarms.set(stop);
        Alert set = desk.find("position:UEBUNG-1:demo-a:stop").orElseThrow();
        assertTrue(PositionAlarms.stop(set));
        price = null;
        assertTrue(alarms.stopFor(PRACTICE, DEMO, VENUE).isEmpty(), "without a price nobody can tell");
    }

    @Test
    void aPositionHasOneStop() {
        past();
        alarms.set(alarms.stopFor(null, DEMO, VENUE).orElseThrow());
        Alert moved = alarms.stopAt(null, DEMO, DEMO, VENUE, of(97), true, null);
        assertEquals(List.of(moved.id()), desk.all().stream().map(Alert::id).toList());
        assertEquals("Stopp deiner Position.", moved.note());
        Instant end = Instant.parse("2027-06-16T22:00:00Z");
        Alert put = alarms.stopAt(null, PRODUCT, DEMO, VENUE, of(104), false, end);
        assertEquals("Stopp für Demo Schein 1.", put.note());
        assertEquals(new PriceCondition(PriceCondition.Side.ABOVE, of(104), false), put.condition(), "on falling prices the stop lies above");
        assertEquals(end, put.until());
        assertEquals(2, desk.all().size(), "each position has its own");
    }

    @Test
    void nobodyIsAskedWhereNobodyKnows() {
        link = product(ProductType.UNKNOWN, null);
        assertTrue(alarms.after(new Purchase(PRACTICE, PRODUCT, null, false, false)).isEmpty(), "it may gain from falling prices");
        link = ProductLink.searching(PRODUCT).withTerms(product(ProductType.CLASSIC_CALL, null).terms().orElseThrow(), Optional.empty(), null);
        assertTrue(alarms.after(new Purchase(PRACTICE, PRODUCT, null, false, false)).isEmpty(), "nobody knows its share");
        price = null;
        assertTrue(alarms.after(bought()).isEmpty());
        price = of(100);
        bench.market.historyDead = true;
        assertEquals("Demo Industrie AG unter 95,00 € (−5,0 %) und über 112,50 € (+12 %)", alarms.after(bought()).orElseThrow().text(),
                "without a past it is a usual distance, and without a price nobody was asked");
    }
}
