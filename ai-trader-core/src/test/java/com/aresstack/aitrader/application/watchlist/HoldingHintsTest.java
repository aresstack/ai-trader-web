package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HoldingHintsTest {
    private final HoldingHints hints = new HoldingHints();
    private final Watched value = Watching.watched(Watching.price("110", "100"));

    @Test void aHeldValueSaysHowManyPiecesAndHowTheyStand() {
        hints.held(Map.of("DEMO", new HoldingHints.Holding(d("25"), d("100"), "USD")));
        WatchHint hint = hints.hints(value).getFirst();
        assertEquals("im Depot, +10 %", hint.text(), "how it stands is what one wants to know at a glance");
        assertTrue(hint.detail().startsWith("Du hältst 25 Stück, gekauft zu im Mittel 100"), hint.detail());
        assertTrue(hint.detail().contains("+10"), hint.detail());
        assertFalse(hint.attention(), "a holding alone is no reason to look");
    }

    @Test void pricesOfTwoCurrenciesAreNotHeldAgainstEachOther() {
        hints.held(Map.of("DEMO", new HoldingHints.Holding(d("2.5"), d("90"), "EUR")));
        assertEquals("im Depot", hints.hints(value).getFirst().text());
        String detail = hints.hints(value).getFirst().detail();
        assertTrue(detail.contains("2,5 Stück"), detail);
        assertFalse(detail.contains("der Kurs steht"), detail);
    }

    @Test void aPriceInDollarsIsSetAgainstWhatWasPaidInEuros() {
        Rates rates = new Rates();
        HoldingHints depot = new HoldingHints(rates);
        AtomicInteger told = new AtomicInteger();
        depot.onChange(told::incrementAndGet);
        rates.arrive("1.25");
        assertEquals(0, told.get(), "a rate says nothing about an empty depot");
        depot.held(Map.of("DEMO", new HoldingHints.Holding(d("25"), d("80"), "EUR")));
        WatchHint hint = depot.hints(value).getFirst();
        assertEquals("im Depot, +10 %", hint.text(), "110 dollars are 88 euros, 80 were paid");
        assertEquals("Du hältst 25 Stück, gekauft zu im Mittel 80,00 €; in Euro gerechnet steht der Kurs seitdem bei +10 %.", hint.detail());
        rates.arrive("1.10");
        assertEquals(2, told.get(), "the position and the new rate");
        assertEquals("im Depot, +25 %", depot.hints(value).getFirst().text());
    }

    /** Dollars per euro that arrive one after the other. */
    private static final class Rates implements CurrencyRates {
        private Runnable listener = () -> { };
        private CurrencyRates now = CurrencyRates.none();

        void arrive(String dollars) {
            Clock clock = Clock.fixed(Instant.parse("2026-12-16T17:30:00Z"), ZoneOffset.UTC);
            now = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(LocalDate.of(2026, 12, 16)),
                    Map.of("USD", new double[]{Double.parseDouble(dollars)}))), clock, Runnable::run);
            listener.run();
        }

        @Override public Optional<ExchangeRate> rate(String from, String to) {
            return now.rate(from, to);
        }

        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
            return now.rateOn(from, to, day);
        }

        @Override public String missing(String from, String to) {
            return now.missing(from, to);
        }

        @Override public Subscription onChange(Runnable listener) {
            this.listener = listener;
            return () -> { };
        }
    }

    @Test void nothingIsSaidAboutWhatIsNotHeld() {
        assertEquals(List.of(), hints.hints(value));
        hints.held(Map.of("OTHER", new HoldingHints.Holding(d("1"), null, "USD"), "DEMO", new HoldingHints.Holding(d("0"), null, "USD")));
        assertEquals(List.of(), hints.hints(value), "a position of nothing is none");
    }

    @Test void aNewPositionIsAnnouncedOnce() {
        AtomicInteger told = new AtomicInteger();
        hints.onChange(told::incrementAndGet);
        Map<String, HoldingHints.Holding> depot = Map.of("DEMO", new HoldingHints.Holding(d("1"), null, "USD"));
        hints.held(depot);
        hints.held(Map.copyOf(depot));
        assertEquals(1, told.get());
    }
}
