package com.aresstack.aitrader.adapter.local.currency;

import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.sources.RequestReport;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.TradingMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The answers have the form of the data portal; the rates are invented. */
class EcbExchangeRatesTest {
    private static final String HEADER = "KEY,FREQ,CURRENCY,CURRENCY_DENOM,EXR_TYPE,EXR_SUFFIX,TIME_PERIOD,OBS_VALUE\n";

    @TempDir Path directory;
    private Instant now = Instant.parse("2026-06-10T15:00:00Z");
    private final List<String> asked = new ArrayList<>();
    private final List<String> told = new ArrayList<>();
    private final RequestReport requests = new RequestReport() {
        @Override public void answered(int items, Duration took) {
            told.add(String.valueOf(items));
        }

        @Override public void failed(String reason, Duration took) {
            told.add(reason);
        }
    };
    private String answer = HEADER + row("USD", "2026-06-08", "1.10") + row("USD", "2026-06-09", "1.20") + row("USD", "2026-06-10", "1.25")
            + row("GBP", "2026-06-08", "0.80") + row("GBP", "2026-06-09", "") + row("GBP", "2026-06-10", "NaN");

    @Test void fetchesTheWholeHistoryOnceAndThenOnlyWhatIsNew() {
        EcbExchangeRates rates = source();
        assertEquals(1, asked.size());
        assertFalse(asked.get(0).contains("startPeriod"));
        assertEquals(LocalDate.of(2026, 6, 10), rates.table().lastDay().orElseThrow());
        assertEquals("1.25", perEuro(rates, "USD", "2026-06-10"));
        assertEquals("0.8", perEuro(rates, "GBP", "2026-06-10"), "a day without a value takes the one before");

        now = Instant.parse("2026-06-11T13:00:00Z");
        rates.table();
        assertEquals(1, asked.size(), "the rates of the day are not out yet");

        now = Instant.parse("2026-06-11T14:30:00Z");
        answer = HEADER + row("USD", "2026-06-10", "1.26") + row("USD", "2026-06-11", "1.30");
        rates.table();
        assertEquals(2, asked.size());
        assertTrue(asked.get(1).endsWith("&startPeriod=2026-06-03"), asked.get(1));
        assertEquals("1.3", perEuro(rates, "USD", "2026-06-11"));
        assertEquals("1.26", perEuro(rates, "USD", "2026-06-10"), "a corrected rate replaces the first one");
        assertEquals("1.2", perEuro(rates, "USD", "2026-06-09"));
    }

    @Test void keepsTheRatesForTheNextStartAndWithoutTheNetwork() {
        source();
        answer = null;
        now = Instant.parse("2026-06-12T15:00:00Z");
        EcbExchangeRates again = source();

        assertEquals("1.25", perEuro(again, "USD", "2026-06-10"));
        assertEquals("1.1", perEuro(again, "USD", "2026-06-08"));
        assertEquals("Die Wechselkurse der EZB sind gerade nicht erreichbar.", again.problem());
        int before = asked.size();
        again.table();
        assertEquals(before, asked.size(), "not asked again at once");
        now = now.plus(EcbExchangeRates.RETRY_AFTER_FAILURE);
        answer = HEADER + row("USD", "2026-06-12", "1.31");
        again.table();
        assertEquals("1.31", perEuro(again, "USD", "2026-06-12"));
        assertEquals("", again.problem());
    }

    /** Whoever wants to know why there are no newer rates hears of every request, and may have the bank asked again. */
    @Test void tellsHowEachRequestWent() {
        EcbExchangeRates rates = source();
        assertEquals(List.of("2"), told, "two currencies came");
        rates.readAgain();
        assertEquals(1, asked.size(), "after a success there is nothing to ask again");

        now = Instant.parse("2026-06-11T15:00:00Z");
        answer = HEADER;
        rates.table();
        assertEquals("Die Antwort der EZB enthält keine Wechselkurse.", told.get(1));
        answer = null;
        rates.table();
        assertEquals(2, told.size(), "not asked again at once");
        rates.readAgain();
        assertEquals("Die EZB hat den Abruf abgelehnt (HTTP 503).", told.get(2));
        answer = HEADER + row("USD", "2026-06-11", "1.30");
        rates.readAgain();
        assertEquals("2", told.get(3));
        assertEquals("1.3", perEuro(rates, "USD", "2026-06-11"));
    }

    @Test void aBankHolidayIsAskedForSeldom() {
        EcbExchangeRates rates = source();
        AtomicInteger changes = new AtomicInteger();
        rates.onChange(changes::incrementAndGet);
        now = Instant.parse("2026-06-11T15:00:00Z");
        rates.table();
        now = now.plusSeconds(3600);
        rates.table();
        assertEquals(2, asked.size());
        assertEquals(0, changes.get(), "nothing changed");
        now = now.plusSeconds(3600);
        rates.table();
        assertEquals(3, asked.size());
    }

    @Test void aDamagedFileIsFetchedAnew() throws IOException {
        Files.writeString(directory.resolve(EcbExchangeRates.FILE), "{\"schema\":1,\"data\":{\"days\":[\"gestern\"],\"perEuro\":{\"USD\":[1]}}}");
        EcbExchangeRates rates = source();

        assertEquals("1.25", perEuro(rates, "USD", "2026-06-10"));
        assertFalse(asked.get(0).contains("startPeriod"));
    }

    @Test void anUnknownAnswerIsNoRate() {
        answer = "<html>Wartung</html>\n";
        assertTrue(source().table().isEmpty());
        answer = HEADER;
        assertTrue(source().table().isEmpty());
    }

    @Test void knowsWhichDayIsOut() {
        assertEquals(LocalDate.of(2026, 6, 9), EcbExchangeRates.lastPublished(Instant.parse("2026-06-10T14:00:00Z")));
        assertEquals(LocalDate.of(2026, 6, 10), EcbExchangeRates.lastPublished(Instant.parse("2026-06-10T14:15:00Z")));
        assertEquals(LocalDate.of(2026, 6, 12), EcbExchangeRates.lastPublished(Instant.parse("2026-06-14T18:00:00Z")), "Sunday");
        assertEquals(LocalDate.of(2026, 6, 12), EcbExchangeRates.lastPublished(Instant.parse("2026-06-15T09:00:00Z")), "Monday morning");
    }

    /** The demo asks nobody and has every currency its data uses. */
    @Test void theDemoHasItsOwnCourse() {
        SharedCurrencyRates demo = CurrencyStorage.rates(directory, TradingEnvironment.forTest(TradingMode.DEMO, clock()), requests);

        ExchangeRate today = demo.rate("EUR", "USD").orElseThrow();
        assertEquals("1 EUR = 1,2500 USD, Referenzkurs (Demo) vom 10.06.2026", today.describe());
        assertTrue(demo.rateOn("CHF", "USD", LocalDate.of(2019, 3, 3)).isPresent());
        assertTrue(demo.rateOn("EUR", "USD", LocalDate.of(2020, 1, 6)).orElseThrow().value().doubleValue() != 1.25);
        assertFalse(Files.exists(directory.resolve(EcbExchangeRates.FILE)));
        assertEquals(0, asked.size());
        assertEquals(List.of(), told);
    }

    private EcbExchangeRates source() {
        return new EcbExchangeRates(directory, clock(), Runnable::run, requests, address -> {
            asked.add(address.toString());
            if (answer == null) throw new Unreached.Refused(503);
            return new BufferedReader(new StringReader(answer));
        });
    }

    private Clock clock() {
        return new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
            @Override public Instant instant() { return now; }
        };
    }

    private static String perEuro(EcbExchangeRates rates, String currency, String day) {
        return rates.table().on("EUR", currency, LocalDate.parse(day)).orElseThrow().value().toPlainString();
    }

    private static String row(String currency, String day, String value) {
        return "EXR.D." + currency + ".EUR.SP00.A,D," + currency + ",EUR,SP00,A," + day + "," + value + "\n";
    }
}
