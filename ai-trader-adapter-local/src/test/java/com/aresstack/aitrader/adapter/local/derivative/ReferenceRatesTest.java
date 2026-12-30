package com.aresstack.aitrader.adapter.local.derivative;

import com.aresstack.aitrader.application.sources.RequestReport;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.application.trading.derivative.InterestRateSource;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Parsing and caching of the reference rates against synthetic answers shaped like the two publications. */
class ReferenceRatesTest {
    private static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final String ECB_CURVE = """
            KEY,FREQ,REF_AREA,CURRENCY,PROVIDER_FM,INSTRUMENT_FM,PROVIDER_FM_ID,DATA_TYPE_FM,TIME_PERIOD,OBS_VALUE,OBS_STATUS,TITLE
            YC.B.U2.EUR.4F.G_N_A.SV_C_YM.SR_3M,B,U2,EUR,4F,G_N_A,SV_C_YM,SR_3M,2026-02-26,2.10,A,"Yield curve spot rate, 3-month maturity"
            YC.B.U2.EUR.4F.G_N_A.SV_C_YM.SR_3M,B,U2,EUR,4F,G_N_A,SV_C_YM,SR_3M,2026-02-27,2.20,A,"Yield curve spot rate, 3-month maturity"
            YC.B.U2.EUR.4F.G_N_A.SV_C_YM.SR_1Y,B,U2,EUR,4F,G_N_A,SV_C_YM,SR_1Y,2026-02-27,3.00,A,"Yield curve spot rate, 1-year maturity"
            YC.B.U2.EUR.4F.G_N_A.SV_C_YM.SR_2Y,B,U2,EUR,4F,G_N_A,SV_C_YM,SR_2Y,2026-02-27,,M,"Yield curve spot rate, 2-year maturity"
            """;
    private static final String ECB_OVERNIGHT = """
            KEY,FREQ,BENCHMARK_ITEM,DATA_TYPE_EST,TIME_PERIOD,OBS_VALUE
            EST.B.EU000A2X2A25.WT,B,EU000A2X2A25,WT,2026-02-27,2.00
            EST.B.EU000A2X2A25.TT,B,EU000A2X2A25,TT,2026-02-27,55000
            """;
    private static final String TREASURY = """
            Date,"1 Mo","1.5 Month","3 Mo","6 Mo","1 Yr","2 Yr","30 Yr"
            02/27/2026,4.00,4.02,4.10,4.20,4.40,N/A,4.90
            02/26/2026,3.90,3.92,4.00,4.10,4.30,4.35,4.80
            """;

    @Test void readsTheEcbPublicationsByColumnNameAndSkipsEmptyCells() {
        var curve = PublishedRates.ecb(ECB_CURVE);
        assertEquals(List.of(LocalDate.of(2026, 2, 26), LocalDate.of(2026, 2, 27)), List.copyOf(curve.keySet()));
        assertEquals(new BigDecimal("2.20"), curve.get(LocalDate.of(2026, 2, 27)).get(91));
        assertEquals(new BigDecimal("3.00"), curve.get(LocalDate.of(2026, 2, 27)).get(365));
        assertEquals(2, curve.get(LocalDate.of(2026, 2, 27)).size(), "the empty two-year cell is skipped");
        var overnight = PublishedRates.ecb(ECB_OVERNIGHT);
        assertEquals(new BigDecimal("2.00"), overnight.get(LocalDate.of(2026, 2, 27)).get(1));
        assertEquals(1, overnight.get(LocalDate.of(2026, 2, 27)).size(), "only the rate itself, not the volume series");
        assertTrue(PublishedRates.ecb("<html>Wartung</html>").isEmpty());
        assertTrue(PublishedRates.ecb(null).isEmpty());
    }

    @Test void readsTheTreasuryTableWithItsTermTitles() {
        var curves = PublishedRates.treasury(TREASURY);
        var latest = curves.get(LocalDate.of(2026, 2, 27));
        assertEquals(new BigDecimal("4.00"), latest.get(30));
        assertEquals(new BigDecimal("4.02"), latest.get(46));
        assertEquals(new BigDecimal("4.10"), latest.get(91));
        assertEquals(new BigDecimal("4.40"), latest.get(365));
        assertFalse(latest.containsKey(731), "N/A is skipped");
        assertEquals(new BigDecimal("4.35"), curves.get(LocalDate.of(2026, 2, 26)).get(731));
        assertEquals(10958, PublishedRates.treasuryTenor("30 Yr"));
        assertNull(PublishedRates.treasuryTenor("Date"));
    }

    private final List<String> told = new ArrayList<>();
    private final RequestReport bank = report("EZB");
    private final RequestReport treasury = report("US");

    private RequestReport report(String publisher) {
        return new RequestReport() {
            @Override public void answered(int items, Duration took) {
                told.add(publisher + ": " + items);
            }

            @Override public void failed(String reason, Duration took) {
                told.add(publisher + ": " + reason);
            }
        };
    }

    private static ReferenceRates.Transport answers(List<URI> asked) {
        return address -> {
            asked.add(address);
            String text = address.toString();
            if (text.contains("/YC/")) return ECB_CURVE;
            if (text.contains("/EST/")) return ECB_OVERNIGHT;
            if (text.contains("treasury.gov") && text.contains("/2026/")) return TREASURY;
            if (text.contains("treasury.gov")) return "Date,\"1 Mo\"\n";
            throw new IOException("unexpected " + address);
        };
    }

    @Test void aFailingOvernightPublicationDoesNotDiscardTheYieldCurve(@TempDir Path directory) {
        List<Runnable> queued = new ArrayList<>();
        ReferenceRates.Transport healthy = answers(new ArrayList<>());
        ReferenceRates rates = new ReferenceRates(directory, CLOCK, queued::add, bank, treasury, address -> {
            if (address.toString().contains("/EST/")) throw new IOException("offline");
            return healthy.get(address);
        });
        rates.rate("EUR", TODAY, 91);
        queued.get(0).run();
        assertEquals(0.022, rates.rate("EUR", TODAY, 91).value().doubleValue(), 1e-9);
        assertEquals("Die EZB ist nicht erreichbar.", rates.lastError());
        assertEquals(List.of("EZB: Die EZB ist nicht erreichbar.", "US: 1"), told, "each publisher is told of on its own");

        // The user asks again, before the next attempt is due.
        rates.rate("EUR", TODAY, 91);
        assertEquals(1, queued.size());
        rates.readAgain();
        assertEquals(2, queued.size());
    }

    @Test void fetchesInTheBackgroundStoresTheRatesAndAnswersFromTheFileAfterwards(@TempDir Path directory) {
        List<URI> asked = new ArrayList<>();
        List<Runnable> queued = new ArrayList<>();
        ReferenceRates rates = new ReferenceRates(directory, CLOCK, queued::add, bank, treasury, answers(asked));

        assertFalse(rates.rate("EUR", TODAY, 91).available(), "the first valuation does not wait for the network");
        assertEquals(1, queued.size());
        assertFalse(rates.rate("EUR", TODAY, 91).available());
        assertEquals(1, queued.size(), "one refresh at a time");
        queued.get(0).run();

        Sourced<BigDecimal> euro = rates.rate("EUR", TODAY, 91);
        assertEquals(0.022, euro.value().doubleValue(), 1e-9);
        assertEquals(DataQuality.DELAYED, euro.quality());
        assertTrue(euro.source().contains("EZB"));
        assertEquals(0.020, rates.rate("EUR", TODAY, 1).value().doubleValue(), 1e-9, "the overnight rate anchors the short end");
        Sourced<BigDecimal> dollar = rates.rate("USD", TODAY, 365);
        assertEquals(2 * Math.log(1.022), dollar.value().doubleValue(), 1e-6, "bond-equivalent 4.40 % as continuous rate");
        assertEquals(0.021, rates.rate("EUR", LocalDate.of(2026, 2, 26), 91).value().doubleValue(), 1e-9, "history for replays");
        assertEquals(NOW, rates.fetchedAt());
        assertEquals("", rates.lastError());
        assertEquals(List.of("EZB: 1", "US: 1"), told);
        rates.readAgain();
        assertEquals(1, queued.size(), "after a success there is nothing to ask again");
        assertTrue(asked.stream().anyMatch(address -> address.toString().contains("startPeriod=2023-03-02")), "three years of history on the first fetch");
        assertEquals(1, queued.size(), "fresh rates trigger no further request");

        List<Runnable> none = new ArrayList<>();
        ReferenceRates restarted = new ReferenceRates(directory, CLOCK, none::add, bank, treasury, address -> { throw new IOException("offline"); });
        assertEquals(0.022, restarted.rate("EUR", TODAY, 91).value().doubleValue(), 1e-9);
        assertTrue(none.isEmpty(), "the stored file is fresh enough");
    }

    @Test void offlineKeepsTheStoredRatesAndTriesAgainLater(@TempDir Path directory) {
        List<Runnable> queued = new ArrayList<>();
        new ReferenceRates(directory, CLOCK, Runnable::run, RequestReport.none(), RequestReport.none(), answers(new ArrayList<>())).rate("EUR", TODAY, 91);

        Clock later = Clock.fixed(NOW.plusSeconds(20 * 86_400), ZoneOffset.UTC);
        ReferenceRates offline = new ReferenceRates(directory, later, queued::add, bank, treasury, address -> { throw new IOException("offline"); });
        LocalDate day = LocalDate.of(2026, 3, 22);
        Sourced<BigDecimal> stale = offline.rate("EUR", day, 91);
        assertEquals(DataQuality.STALE, stale.quality(), "23 days after the last publication");
        assertEquals(0.022, stale.value().doubleValue(), 1e-9);
        assertEquals(1, queued.size());
        queued.get(0).run();
        assertEquals("Die EZB ist nicht erreichbar. Das US-Finanzministerium ist nicht erreichbar.", offline.lastError());
        offline.rate("EUR", day, 91);
        assertEquals(1, queued.size(), "no retry storm: the next attempt waits");
        assertEquals(0.022, offline.rate("EUR", day, 91).value().doubleValue(), 1e-9);
    }

    @Test void aYearThatHasJustBegunHasNoRatesYet(@TempDir Path directory) {
        List<String> years = new ArrayList<>();
        ReferenceRates.Transport site = address -> {
            String text = address.toString();
            if (text.contains("/YC/")) return ECB_CURVE;
            if (text.contains("/EST/")) return ECB_OVERNIGHT;
            years.add(text.replaceAll(".*csv/(\\d+)/.*", "$1"));
            if (text.contains("/2027/")) throw new Unreached.Refused(404);
            return "Date,\"3 Mo\"\n12/31/2026,4.10\n";
        };
        ReferenceRates begun = new ReferenceRates(directory.resolve("begun"), at("2027-01-02T10:00:00Z"), Runnable::run, bank, treasury, site);
        begun.rate("USD", LocalDate.of(2027, 1, 2), 91);
        assertEquals(List.of("2024", "2025", "2026", "2027"), years);
        assertEquals("", begun.lastError());
        assertEquals(List.of("EZB: 1", "US: 1"), told);
        assertEquals(LocalDate.of(2026, 12, 31).atStartOfDay(ZoneOffset.UTC).toInstant(), begun.rate("USD", LocalDate.of(2027, 1, 2), 91).asOf());

        // Later in the year a missing page is trouble.
        told.clear();
        ReferenceRates late = new ReferenceRates(directory.resolve("late"), at("2027-01-12T10:00:00Z"), Runnable::run, bank, treasury, site);
        late.rate("USD", LocalDate.of(2027, 1, 12), 91);
        assertEquals(List.of("EZB: 1", "US: Das US-Finanzministerium hat den Abruf abgelehnt (HTTP 404)."), told);
    }

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }

    @Test void demoModeUsesAFixedCurveWithoutAnyRequest(@TempDir Path directory) {
        InterestRateSource demo = CarryStorage.rates(directory, TradingEnvironment.forTest(TradingMode.DEMO, CLOCK), bank, treasury);
        assertEquals(0.02, demo.rate("EUR", TODAY, 200).value().doubleValue(), 1e-9);
        assertEquals(0.04, demo.rate("USD", TODAY, 200).value().doubleValue(), 1e-9);
        assertEquals(DataQuality.FIXTURE, demo.rate("EUR", TODAY, 200).quality());
        assertFalse(directory.resolve("reference-rates.json").toFile().exists());
    }
}
