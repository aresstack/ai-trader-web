package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.application.trading.data.FxSource;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedCurrencyRatesTest {
    private static final List<LocalDate> DAYS = List.of(LocalDate.of(2026, 6, 8), LocalDate.of(2026, 6, 9), LocalDate.of(2026, 6, 10));
    private static final ReferenceRateTable TABLE = ReferenceRateTable.of("Referenzkurs der EZB", DAYS,
            Map.of("USD", new double[] {1.10, 1.20, 1.25}, "GBP", new double[] {0.80, 0.80, 0.80}));

    private final MovingClock clock = new MovingClock(Instant.parse("2026-06-11T08:00:00Z"));
    private final Pairs pairs = new Pairs();
    private final SharedCurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(TABLE), clock, Runnable::run);

    @Test void withoutAConnectionTheReferenceRateCounts() {
        ExchangeRate rate = rates.rate("USD", "EUR").orElseThrow();

        assertEquals("0.8000", four(rate.value()));
        assertEquals(ExchangeRate.Kind.REFERENCE, rate.kind());
        assertEquals("1 EUR = 1,2500 USD, Referenzkurs der EZB vom 10.06.2026", rate.describe());
        assertEquals(DataQuality.DELAYED, rate.quality());
        assertEquals("80.00", rates.convert(Money.of("100", "USD"), "EUR").orElseThrow().toCents().amount().toPlainString());
    }

    @Test void aRunningPriceIsNewerThanTheReferenceRate() {
        pairs.quote("USD", "1.26");
        pairs.quote("GBP", "0.84");
        FxSource completed = rates.complete(pairs, () -> true);

        assertEquals("1.2600", four(rates.rate("EUR", "USD").orElseThrow().value()));
        assertEquals(ExchangeRate.Kind.QUOTED, rates.rate("EUR", "USD").orElseThrow().kind());
        assertEquals(DataQuality.LIVE, rates.rate("EUR", "USD").orElseThrow().quality());
        assertEquals("0.7937", four(rates.rate("USD", "EUR").orElseThrow().value()));
        // Only one of the two currencies runs: the pair is crossed from the reference rates of one day.
        assertEquals("1.5625", four(rates.rate("GBP", "USD").orElseThrow().value()));
        assertEquals(ExchangeRate.Kind.REFERENCE, rates.rate("GBP", "USD").orElseThrow().kind());
        // A calculation needed the running pound; from then on it runs for everybody.
        assertEquals("1.1905", four(completed.rate("GBP", "EUR").value()));
        assertEquals("1.5000", four(rates.rate("GBP", "USD").orElseThrow().value()));
        assertEquals(ExchangeRate.Kind.QUOTED, rates.rate("GBP", "USD").orElseThrow().kind());
    }

    @Test void asksTheConnectionSparingly() {
        pairs.quote("USD", "1.26");
        FxSource completed = rates.complete(pairs, () -> true);
        for (int i = 0; i < 20; i++) rates.rate("EUR", "USD");
        assertEquals(1, pairs.asked.size());

        clock.forward(Duration.ofSeconds(61));
        rates.rate("EUR", "USD");
        assertEquals(2, pairs.asked.size());

        for (int i = 0; i < 20; i++) rates.rate("EUR", "GBP");
        assertEquals(2, pairs.asked.size(), "another pair is not searched on the side");
        for (int i = 0; i < 20; i++) assertEquals("0.8000", four(completed.rate("EUR", "GBP").value()));
        assertEquals(3, pairs.asked.size(), "a pair the connection does not know is not searched again and again");
        clock.forward(SharedCurrencyRates.MISS_LIFETIME);
        completed.rate("EUR", "GBP");
        assertEquals(4, pairs.asked.size());
    }

    @Test void aPriceThatIsNotThePairIsLeftOut() {
        pairs.quote("USD", "0.80");
        FxSource completed = rates.complete(pairs, () -> true);

        assertEquals("1.2500", four(rates.rate("EUR", "USD").orElseThrow().value()), "the pair the wrong way round");
        assertEquals("1.2500", four(completed.rate("EUR", "USD").value()));
        assertEquals("Referenzkurs der EZB", completed.rate("EUR", "USD").source());
    }

    @Test void whoMayWaitGetsThePairItselfOrTheReferenceRate() {
        pairs.quote("USD", "1.26");
        FxSource completed = rates.complete(pairs, () -> true);

        assertEquals("1.2600", four(completed.rate("EUR", "USD").value()));
        assertEquals(1, pairs.asked.size());
        rates.rate("EUR", "USD");
        assertEquals(1, pairs.asked.size(), "the answer serves the others as well");
        Sourced<BigDecimal> pound = completed.rate("EUR", "GBP");
        assertEquals("0.8000", four(pound.value()));
        assertEquals("Referenzkurs der EZB vom 10.06.2026", pound.note());
        assertFalse(completed.rate("EUR", "XYZ").available());
        assertEquals("Für XYZ gibt es keinen Wechselkurs.", completed.rate("EUR", "XYZ").note());
    }

    @Test void aDisconnectedAccessIsNotSearched() {
        boolean[] connected = {false};
        pairs.quote("USD", "1.26");
        rates.complete(pairs, () -> connected[0]);
        assertEquals(ExchangeRate.Kind.REFERENCE, rates.rate("EUR", "USD").orElseThrow().kind());
        assertEquals(0, pairs.asked.size());

        connected[0] = true;
        assertEquals(ExchangeRate.Kind.QUOTED, rates.rate("EUR", "USD").orElseThrow().kind(), "asked at once after the login");
    }

    @Test void afterABreakTheNewerOneCounts() {
        pairs.quote("USD", "1.26");
        boolean[] connected = {true};
        rates.complete(pairs, () -> connected[0]);
        rates.rate("EUR", "USD");
        connected[0] = false;

        clock.forward(Duration.ofHours(1));
        assertEquals("1.2600", four(rates.rate("EUR", "USD").orElseThrow().value()));
        assertEquals(DataQuality.DELAYED, rates.rate("EUR", "USD").orElseThrow().quality());
        assertEquals("Kursquelle", rates.rate("EUR", "USD").orElseThrow().source());
    }

    @Test void aPastDayHasItsOwnRate() {
        pairs.quote("USD", "1.26");
        rates.complete(pairs, () -> true);

        assertEquals("1.1000", four(rates.rateOn("EUR", "USD", LocalDate.of(2026, 6, 8)).orElseThrow().value()));
        assertEquals("1.2500", four(rates.rateOn("EUR", "USD", LocalDate.of(2026, 6, 10)).orElseThrow().value()));
        assertEquals("1.2600", four(rates.rateOn("EUR", "USD", LocalDate.of(2026, 6, 11)).orElseThrow().value()), "today");
        assertTrue(rates.rateOn("EUR", "USD", LocalDate.of(2026, 6, 20)).isEmpty(), "nobody knows a rate to come");
        assertTrue(rates.rateOn("EUR", "USD", LocalDate.of(2026, 6, 1)).isEmpty());
        assertTrue(rates.rateOn("EUR", "EUR", LocalDate.of(1990, 6, 1)).isPresent());
    }

    @Test void readsPenceAsAHundredthOfAPound() {
        assertEquals("125.0000", four(rates.rate("GBX", "EUR").orElseThrow().value().multiply(BigDecimal.valueOf(10_000))));
        assertEquals("0.0100", four(rates.rate("GBX", "GBP").orElseThrow().value()));
        assertEquals("12.50", rates.convert(Money.of("1000", "GBX"), "EUR").orElseThrow().toCents().amount().toPlainString());
    }

    @Test void saysWhyThereIsNoRate() {
        assertEquals("", rates.missing("USD", "EUR"));
        assertEquals("Für XYZ gibt es keinen Wechselkurs.", rates.missing("XYZ", "EUR"));
        assertEquals("„Punkte“ ist keine Währung.", rates.missing("Punkte", "EUR"));
        assertEquals("Die Währung ist nicht bekannt.", rates.missing(null, "EUR"));
        assertEquals("Die Wechselkurse werden noch geladen.",
                new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.empty()), clock, Runnable::run).missing("USD", "EUR"));
        assertEquals("Keine Quelle für Wechselkurse.", CurrencyRates.none().missing("USD", "EUR"));
    }

    @Test void tellsWhenAPriceBeginsToRun() {
        AtomicInteger told = new AtomicInteger();
        rates.onChange(told::incrementAndGet);
        rates.complete(pairs, () -> true);
        rates.rate("EUR", "USD");
        assertEquals(0, told.get());

        pairs.quote("USD", "1.26");
        clock.forward(SharedCurrencyRates.MISS_LIFETIME);
        rates.rate("EUR", "USD");
        assertEquals(1, told.get());
        clock.forward(Duration.ofMinutes(2));
        rates.rate("EUR", "USD");
        assertEquals(1, told.get(), "a running price does not call for a new picture every minute");
    }

    private static String four(BigDecimal value) {
        return value.setScale(4, RoundingMode.HALF_UP).toPlainString();
    }

    /** Quotes euros against the currencies it was given and remembers what it was asked. */
    private final class Pairs implements FxSource {
        final List<String> asked = new ArrayList<>();
        private final Map<String, BigDecimal> perEuro = new HashMap<>();

        void quote(String currency, String rate) {
            perEuro.put(currency, new BigDecimal(rate));
        }

        @Override public Sourced<BigDecimal> rate(String base, String quote) {
            asked.add(base + quote);
            BigDecimal rate = "EUR".equals(base) ? perEuro.get(quote) : !"EUR".equals(quote) || !perEuro.containsKey(base) ? null
                    : BigDecimal.ONE.divide(perEuro.get(base), ExchangeRate.PRECISION);
            return rate == null ? Sourced.unavailable("Kursquelle", "Kein Paar") : Sourced.of(rate, clock.instant(), "Kursquelle", DataQuality.LIVE);
        }
    }

    private static final class MovingClock extends Clock {
        private Instant now;

        MovingClock(Instant now) {
            this.now = now;
        }

        void forward(Duration time) {
            now = now.plus(time);
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) {
            Clock self = this;
            return new Clock() {
                @Override public ZoneId getZone() { return zone; }
                @Override public Clock withZone(ZoneId other) { return self.withZone(other); }
                @Override public Instant instant() { return self.instant(); }
            };
        }
        @Override public Instant instant() { return now; }
    }
}
