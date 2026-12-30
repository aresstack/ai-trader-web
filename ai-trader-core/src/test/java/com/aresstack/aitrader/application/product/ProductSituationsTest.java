package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static com.aresstack.aitrader.application.product.ProductWorld.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductSituationsTest {
    private final ProductWorld world = new ProductWorld();

    @Test void theOpenHomeMarketIsTakenAsItIs() {
        world.tradedNow();
        ProductSituation now = world.situations().now(WARRANT);
        assertEquals(new BigDecimal("1.20"), now.prices().bid());
        assertEquals(new BigDecimal("100"), now.prices().underlying());
        assertEquals(NOW.minusSeconds(20), now.prices().at());
        assertEquals(new BigDecimal("1.10"), world.valued.getFirst().fxRate().value());
        assertEquals(List.of("STU", "NAS"), world.read, "no other venue is asked");
        assertEquals(0.1, now.strike().orElseThrow().move().doubleValue(), 1e-9);
    }

    @Test void inTheMorningTheGermanVenueKnowsMoreThanLastNightsClose() {
        world.tradedNow();
        world.quotes.put("NAS", quote(HOME, null, null, "100", DataQuality.LIVE, NOW.minus(Duration.ofHours(11))));
        world.quotes.put("GAT", quote(GERMANY, "95.9", "96.1", "96", DataQuality.LIVE, NOW.minusSeconds(5)));
        world.rates.put("EURUSD", new BigDecimal("1.25"));
        ProductSituations situations = world.situations();
        assertEquals(120, situations.now(WARRANT).prices().underlying().doubleValue(), 0.01, "96 euros in dollars");
        int asked = world.read.size();
        assertEquals(120, situations.now(WARRANT).prices().underlying().doubleValue(), 0.01);
        assertEquals(asked + 2, world.read.size(), "the other venues are not asked again within a minute");
        assertFalse(world.read.contains("page"), "a venue knows the price, so nobody opens the page of the product");
    }

    @Test void thePageOfTheProductIsReadWhenNoVenueKnowsAnyPrice() {
        world.tradedNow();
        world.quotes.remove("NAS");
        assertEquals("Für Demo Corp gibt es gerade keinen Kurs.", world.situations().now(WARRANT).gap());
        assertEquals(List.of("STU", "NAS", "NAS", "GAT", "page"), world.read.stream().sorted(java.util.Comparator.comparing((String venue) -> List.of("STU", "NAS", "GAT", "page").indexOf(venue))).toList(),
                "every venue once more, and the page last");
        assertEquals("page", world.read.getLast());
    }

    @Test void aVenueSomebodyRememberedWithoutItsCurrencyIsTheSameVenue() {
        world.tradedNow();
        Listing remembered = new Listing(GERMANY.id(), "DEMO-A", "GAT", "Gettex", "", new BigDecimal("1.0"));
        world.links.computeIfPresent("DEMO-W", (id, link) -> link.to(SHARE, Optional.of(GERMANY)));
        world.quotes.put("GAT", quote(remembered, "95.9", "96.1", "96", DataQuality.LIVE, NOW.minusSeconds(5)));
        assertEquals(105.6, world.situations().now(WARRANT).prices().underlying().doubleValue(), 0.01, "euros all the same");
    }

    @Test void aProductThatHasRunOutNeedsNoPrices() throws InterruptedException {
        world.tradedNow();
        world.links.put("DEMO-W", link(WARRANT, terms(WARRANT, ProductType.CLASSIC_CALL, "110", null, LocalDate.of(2026, 2, 20))));
        assertEquals("Das Papier ist ausgelaufen.", world.situations().now(WARRANT).gap());
        BlockingQueue<ProductSituation> heard = new LinkedBlockingQueue<>();
        world.situations().follow(WARRANT, heard::add);
        assertEquals("Das Papier ist ausgelaufen.", next(heard).gap());
        assertEquals(List.of(), world.read);
        assertEquals(Map.of(), world.streams);
    }

    @Test void whenNobodyKnowsMoreTheOldPriceCounts() {
        world.tradedNow();
        world.quotes.put("NAS", quote(HOME, null, null, "100", DataQuality.STALE, NOW.minus(Duration.ofDays(20))));
        assertEquals(100, world.situations().now(WARRANT).prices().underlying().doubleValue(), 1e-9);
    }

    @Test void whatIsMissingIsSaid() {
        ProductSituations situations = world.situations();
        assertEquals("Für das Papier gibt es gerade keinen Kurs.", situations.now(WARRANT).gap());
        world.quotes.put("STU", quote(WARRANT_VENUE, "1.20", "1.22", null, DataQuality.LIVE, NOW));
        assertEquals("Für Demo Corp gibt es gerade keinen Kurs.", situations.now(WARRANT).gap());
        world.tradedNow();
        assertEquals("Das Papier lässt sich nicht berechnen.", situations.now(WARRANT).gap());
        world.rates.clear();
        assertEquals("Der Wechselkurs für USD fehlt gerade.", situations.now(WARRANT).gap());
        world.links.computeIfPresent("DEMO-W", (id, link) -> link.unanswered());
        assertEquals("Der Basiswert ist nicht bekannt.", situations.now(WARRANT).gap());
        assertFalse(situations.now(SHARE).link().product());
    }

    @Test void aLastPriceStandsInForAMissingBid() {
        world.tradedNow();
        world.quotes.put("STU", quote(WARRANT_VENUE, null, null, "1.18", DataQuality.LIVE, NOW));
        assertEquals(new BigDecimal("1.18"), world.situations().now(WARRANT).prices().bid());
        world.quotes.put("STU", quote(WARRANT_VENUE, null, "1.25", "1.50", DataQuality.LIVE, NOW));
        assertNull(world.situations().now(WARRANT).prices().bid(), "an old trade above the ask is no bid");
    }

    @Test void whatTheUserHoldsIsFoundInTheDepot() {
        world.holds("DEMO-A", "10", "1");
        world.holds("DEMO-W", "300", "1.10");
        world.tradedNow();
        ProductSituation held = world.situations().now(WARRANT);
        assertEquals(new BigDecimal("300"), held.holding().orElseThrow().quantity());
        assertEquals(0, new BigDecimal("30").compareTo(held.profit().orElseThrow().amount()));
        assertEquals(Optional.empty(), world.situations().now(WARRANT, null).holding());
    }

    @Test void followersHearAtOnceAndAfterEveryChange() throws InterruptedException {
        BlockingQueue<ProductSituation> heard = new LinkedBlockingQueue<>();
        ProductLink complete = world.links.get("DEMO-W");
        world.links.put("DEMO-W", ProductLink.searching(WARRANT));
        Subscription following = world.situations().follow(WARRANT, heard::add);
        assertEquals("Der Basiswert wird noch gesucht.", next(heard).gap());
        assertEquals(Map.of(), world.streams, "nothing to follow yet");

        world.tradedNow();
        world.linked.accept(ProductLink.itself(SHARE));
        world.found(complete);
        ProductSituation found = next(heard);
        assertEquals(new BigDecimal("100"), found.prices().underlying());
        assertEquals(new BigDecimal("1.20"), found.prices().bid());

        world.streams.get("STU").accept(quote(WARRANT_VENUE, "1.30", "1.32", null, DataQuality.LIVE, NOW));
        world.streams.get("NAS").accept(quote(HOME, "101.9", "102.1", "102", DataQuality.LIVE, NOW));
        ProductSituation moved = next(heard);
        assertEquals(new BigDecimal("1.30"), moved.prices().bid());
        assertEquals(new BigDecimal("102"), moved.prices().underlying(), "both changes in one answer");
        assertNull(heard.poll(200, TimeUnit.MILLISECONDS));

        world.holds("DEMO-W", "10", null);
        assertTrue(next(heard).holding().isPresent());

        following.close();
        assertEquals(Map.of(), world.streams);
        world.account.accept(world.state());
        world.linked.accept(complete);
        assertNull(heard.poll(1300, TimeUnit.MILLISECONDS));
    }

    @Test void whileOtherVenuesAreAskedTheFollowerHearsWhatIsKnownAlready() throws InterruptedException {
        world.tradedNow();
        world.quotes.put("NAS", quote(HOME, null, null, "100", DataQuality.LIVE, NOW.minus(Duration.ofHours(11))));
        world.quotes.put("GAT", quote(GERMANY, "95.9", "96.1", "96", DataQuality.LIVE, NOW.minusSeconds(5)));
        CountDownLatch answers = new CountDownLatch(1);
        world.slow.put("GAT", answers);
        BlockingQueue<ProductSituation> heard = new LinkedBlockingQueue<>();
        world.holds("DEMO-W", "10", null);
        Subscription following = world.situations(Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofSeconds(5)).follow(WARRANT, heard::add);
        ProductSituation first = next(heard);
        assertTrue(first.isLoading());
        assertEquals("Die Kurse werden geladen.", first.gap());
        assertEquals("Der Schein läuft noch 109 Tage.", ProductText.sentence(first));
        assertTrue(first.holding().isPresent());
        answers.countDown();
        ProductSituation complete = next(heard);
        assertFalse(complete.isLoading());
        assertEquals(105.6, complete.prices().underlying().doubleValue(), 0.01, "96 euros in dollars");
        following.close();
    }

    @Test void quotesThatArriveAtOnceAreToldWithoutAnythingBefore() throws InterruptedException {
        world.tradedNow();
        BlockingQueue<ProductSituation> heard = new LinkedBlockingQueue<>();
        Subscription following = world.situations(Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofSeconds(5)).follow(WARRANT, heard::add);
        assertEquals(new BigDecimal("1.20"), next(heard).prices().bid());
        assertNull(heard.poll(600, TimeUnit.MILLISECONDS), "and nobody is told afterwards that they are loading");
        following.close();
    }

    @Test void aSilentVenueIsWaitedForOnlySoLong() throws InterruptedException {
        BlockingQueue<ProductSituation> heard = new LinkedBlockingQueue<>();
        world.quotes.put("STU", quote(WARRANT_VENUE, "1.20", "1.22", null, DataQuality.LIVE, NOW));
        Subscription following = world.situations(Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMillis(700)).follow(WARRANT, heard::add);
        assertTrue(next(heard).isLoading());
        ProductSituation late = next(heard);
        assertFalse(late.isLoading());
        assertEquals("Für Demo Corp gibt es gerade keinen Kurs.", late.gap());
        assertEquals(new BigDecimal("1.20"), late.prices().bid());
        world.streams.get("NAS").accept(quote(HOME, "101.9", "102.1", "102", DataQuality.LIVE, NOW));
        assertEquals(new BigDecimal("102"), next(heard).prices().underlying(), "a late quote still counts");
        following.close();
    }

    @Test void aVenueThatWasNotFoundWithoutAConnectionIsLookedForAgain() throws InterruptedException {
        world.tradedNow();
        world.connected = false;
        Instant[] now = {NOW};
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return now[0]; }
        };
        BlockingQueue<ProductSituation> heard = new LinkedBlockingQueue<>();
        Subscription following = world.situations(clock).follow(WARRANT, heard::add);
        assertEquals("Für das Papier gibt es gerade keinen Kurs.", next(heard).gap());
        world.connected = true;
        world.streams.get("NAS").accept(quote(HOME, "101.9", "102.1", "102", DataQuality.LIVE, NOW));
        assertNull(next(heard).prices().bid(), "not with every price");
        now[0] = NOW.plusSeconds(11);
        world.streams.get("NAS").accept(quote(HOME, "102.9", "103.1", "103", DataQuality.LIVE, now[0]));
        ProductSituation found = next(heard);
        // Usually told once more without its price; a quick search is done by then.
        if (found.prices().bid() == null) found = next(heard);
        assertEquals(new BigDecimal("1.20"), found.prices().bid(), "found meanwhile");
        following.close();
    }

    private static ProductSituation next(BlockingQueue<ProductSituation> heard) throws InterruptedException {
        ProductSituation situation = heard.poll(5, TimeUnit.SECONDS);
        assertNotNull(situation);
        return situation;
    }
}
