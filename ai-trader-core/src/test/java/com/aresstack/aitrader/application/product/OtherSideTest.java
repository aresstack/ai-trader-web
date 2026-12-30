package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import static com.aresstack.aitrader.application.product.ProductWorld.*;
import static org.junit.jupiter.api.Assertions.*;

class OtherSideTest {
    private final ProductWorld world = new ProductWorld();
    private final Semaphore changed = new Semaphore(0);
    private OtherSide other;

    @AfterEach void close() {
        if (other != null) other.close();
    }

    /** Turns to a security and waits until its other side is known. */
    private void show(Instrument instrument, int products) throws InterruptedException {
        world.tradedNow();
        if (other == null) other = new OtherSide(world.service, world.situations(), Holdings.of(world.data), euros(), changed::release);
        changed.drainPermits();
        other.show(instrument);
        // Told once with what is known at once and once with the prices.
        assertTrue(changed.tryAcquire(2 * products, 5, TimeUnit.SECONDS));
    }

    private static CurrencyRates euros() {
        CurrencyRates none = CurrencyRates.none();
        return new CurrencyRates() {
            @Override public Optional<ExchangeRate> rate(String from, String to) {
                return from.equals(to) ? none.rate(from, to) : Optional.of(new ExchangeRate(from, to, new BigDecimal(from.equals("EUR") ? "1.25" : "0.8"),
                        ExchangeRate.Kind.QUOTED, LocalDate.of(2026, 3, 2), NOW, "Test", DataQuality.LIVE));
            }

            @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
                return rate(from, to);
            }

            @Override public String missing(String from, String to) {
                return "";
            }

            @Override public Subscription onChange(Runnable listener) {
                return () -> { };
            }
        };
    }

    private static BigDecimal price(String text) {
        return new BigDecimal(text);
    }

    @Test void thePriceOfAWarrantIsSaidInPricesOfItsShare() throws InterruptedException {
        world.curve = straight(world.links.get("DEMO-W").terms().orElseThrow());
        show(WARRANT, 1);
        assertEquals("Aktie dann bei etwa 95,00 $", other.words(price("1.50"), "EUR"));
        assertEquals("Aktie dann bei etwa 95,00 $", other.words(price("1.875"), "USD"), "stated in dollars");
        assertEquals("", other.words(price("5000"), "EUR"), "it never gets there");
        assertEquals("", other.words(null, "EUR"));
    }

    @Test void thePriceOfAShareIsSaidInPricesOfTheProductsHeldOnIt() throws InterruptedException {
        world.curve = straight(world.links.get("DEMO-W").terms().orElseThrow());
        world.holds("DEMO-W", "300", "1.10");
        show(SHARE, 1);
        assertEquals("Call dann etwa 1,50 €", other.words(price("95"), "USD"));
        assertEquals("Call dann etwa 1,50 €", other.words(price("76"), "EUR"), "the same price in Germany");
        assertEquals("Call dann wertlos", other.words(price("70"), "USD"));

        // A second one of the same kind: now both need their strike, and the more valuable one comes first.
        Instrument second = product("DEMO-V", "Demo Call 2", "DEMOV1");
        world.links.put("DEMO-V", call(second, "120"));
        world.holds("DEMO-V", "900", "1.00");
        show(SHARE, 2);
        assertEquals("Call 120,00 $ dann etwa 1,50 €, Call 110,00 $ etwa 1,50 €", other.words(price("95"), "USD"));
    }

    @Test void whereNothingIsHeldOrNothingCanBeWorkedOutThereAreNoWords() throws InterruptedException {
        world.links.put("DEMO-T", link(product("DEMO-T", "Demo Turbo", "DEMOT1"), terms(product("DEMO-T", "Demo Turbo", "DEMOT1"), ProductType.TURBO_LONG, "90", "90", null)));
        show(WARRANT, 1);
        assertEquals("", other.words(price("1.50"), "EUR"), "no curve");
        other.show(SHARE);
        assertEquals("", other.words(price("95"), "USD"), "nobody holds a product on it");
        other.show(null);
        assertEquals("", other.words(price("95"), "USD"));
        world.links.put("DEMO-W", ProductLink.searching(WARRANT));
        show(WARRANT, 1);
        assertEquals("", other.words(price("1.50"), "EUR"), "its share is still looked for");
    }

    @Test void whoTurnsAwayHearsNoMore() throws InterruptedException {
        world.curve = straight(world.links.get("DEMO-W").terms().orElseThrow());
        show(WARRANT, 1);
        other.show(null);
        for (int i = 0; i < 100 && !world.streams.isEmpty(); i++) Thread.sleep(20);
        assertTrue(world.streams.isEmpty(), "the quotes are given back");
    }
}
