package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Copied or exported calendar tables become events; synthetic rows only. */
class EventTableImportTest {
    private static final Instant NOW = Instant.parse("2027-01-18T11:00:00Z");

    private static EventTableImport.Request request(EventTableImport.Table table) {
        return new EventTableImport.Request(table, "Testimport", "", MarketSession.NEW_YORK, null, NOW);
    }

    @Test void earningsRowsCarryPhaseClassificationAndMarketCapitalisation() {
        String table = """
                Ticker\tCompany\tSector\tIndustry\tMarket Cap\tEarnings\tEPS Estimate
                TESTA\tTest AG\tTechnologie\tTestbranche\t38.25B\tJan 20, 2027/a\t1.25
                TESTB\tBeispiel SE\tEnergie\tAndere Branche\t950M\t2027-01-21\t-
                TESTC\tOhne Jahr AG\tEnergie\tAndere Branche\t1.2B\tJan 05/b\t
                \tNamenlos\t\t\t\tJan 20, 2027\t
                TESTD\tOhne Termin AG\t\t\t\t-\t
                """;
        EventTableImport.Result result = EventTableImport.read(table, request(EventTableImport.Table.EARNINGS));
        assertTrue(result.ok());
        assertEquals(3, result.events().size());
        MarketEvent first = result.events().get(0);
        assertEquals(EventKind.EARNINGS_RELEASE, first.kind());
        assertEquals(LocalDate.of(2027, 1, 20), first.timing().date());
        assertEquals(MarketPhase.AFTER_CLOSE, first.timing().phase());
        assertNull(first.timing().exactTime());
        assertEquals("Jan 20, 2027/a", first.timing().rawText());
        assertEquals(0, new BigDecimal("38250000000").compareTo(first.subject().marketCap()));
        assertEquals("Testbranche", first.subject().industry());
        assertEquals(new BigDecimal("1.25"), ((EventDetails.Earnings) first.details()).epsEstimate());
        assertEquals(MarketPhase.UNKNOWN, result.events().get(1).timing().phase());
        assertEquals(EventDetails.NONE, result.events().get(1).details());
        // A day without a year is kept as text, never given a guessed year.
        assertFalse(result.events().get(2).timing().dated());
        assertEquals("Jan 05/b", result.events().get(2).timing().rawText());
        assertEquals(1, result.undated());
        assertEquals(2, result.skipped().size());
        assertEquals(LocalDate.of(2027, 1, 20), result.coverage().get(0).from());
        assertEquals(LocalDate.of(2027, 1, 21), result.coverage().get(0).to());
    }

    @Test void aDayListWithoutDateColumnUsesTheGivenDayAndTheTimeColumn() {
        String table = """
                Symbol;Name;Zeit
                TESTA;Test AG;AMC
                TESTB;Beispiel SE;Before Market Open
                TESTC;Dritte AG;10:00 AM
                """;
        var request = new EventTableImport.Request(EventTableImport.Table.EARNINGS, "Testimport", "", MarketSession.NEW_YORK,
                LocalDate.of(2027, 1, 20), NOW);
        List<MarketEvent> events = EventTableImport.read(table, request).events();
        assertEquals(MarketPhase.AFTER_CLOSE, events.get(0).timing().phase());
        assertEquals(MarketPhase.BEFORE_OPEN, events.get(1).timing().phase());
        assertEquals(LocalTime.of(10, 0), events.get(2).timing().exactTime());
        assertEquals(MarketPhase.DURING_SESSION, events.get(2).timing().phase());
        assertEquals(LocalDate.of(2027, 1, 20), events.get(2).timing().date());
    }

    @Test void dividendRowsGiveSeparateExAndPaymentEvents() {
        String table = """
                Symbol,Company,Ex-Dividend Date,Payment Date,Dividend,Currency
                TESTA,"Test AG, Inc.",01/19/2027,02/02/2027,0.50,USD
                TESTB,Beispiel SE,01/20/2027,,0.10,USD
                """;
        EventTableImport.Result result = EventTableImport.read(table, request(EventTableImport.Table.DIVIDENDS));
        assertTrue(result.ok());
        assertEquals(List.of(EventKind.EX_DIVIDEND, EventKind.DIVIDEND_PAYMENT, EventKind.EX_DIVIDEND),
                result.events().stream().map(MarketEvent::kind).toList());
        assertEquals(LocalDate.of(2027, 1, 19), result.events().get(0).timing().date());
        assertEquals(LocalDate.of(2027, 2, 2), result.events().get(1).timing().date());
        assertEquals("Test AG, Inc.", result.events().get(0).subject().name());
        assertEquals(new BigDecimal("0.50"), ((EventDetails.Dividend) result.events().get(0).details()).amount());
        assertEquals(Set.of(EventKind.EX_DIVIDEND), result.coverage().get(0).kinds());
    }

    @Test void economicRowsKeepOnlyWhatIsDocumented() {
        String table = """
                Datum;Zeit;Land;Ereignis;Periode;Vorher;Konsens;Ist;Status
                20.01.2027;08:30;US;Testindex;Dez;3,1%;3,0%;3,4%;bestätigt
                20.01.2027;;US;Anderer Index;Dez;210K;;;
                """;
        EventTableImport.Result result = EventTableImport.read(table, request(EventTableImport.Table.ECONOMIC));
        assertTrue(result.ok(), result.problem());
        MarketEvent first = result.events().get(0);
        assertEquals("US", first.subject().country());
        assertEquals(LocalTime.of(8, 30), first.timing().exactTime());
        assertEquals(LocalTime.of(14, 30), first.timing().exactIn(MarketSession.BERLIN).orElseThrow().toLocalTime());
        assertEquals(EventStatus.CONFIRMED, first.status());
        EventDetails.Economic figure = (EventDetails.Economic) first.details();
        assertEquals(new BigDecimal("0.4"), figure.surprise().orElseThrow());
        MarketEvent second = result.events().get(1);
        assertNull(second.timing().exactTime());
        EventDetails.Economic open = (EventDetails.Economic) second.details();
        assertEquals("K", open.previous().unit());
        assertNull(open.consensus());
        assertNull(open.actual());
        assertTrue(open.surprise().isEmpty());
    }

    @Test void aTableWithoutTheNeededColumnsIsRefusedWithAReason() {
        assertFalse(EventTableImport.read("Name\tDatum\nTest AG\t2027-01-20\n", request(EventTableImport.Table.EARNINGS)).ok());
        assertFalse(EventTableImport.read("Ticker\tName\nTESTA\tTest AG\n", request(EventTableImport.Table.EARNINGS)).ok());
        assertFalse(EventTableImport.read("", request(EventTableImport.Table.EARNINGS)).ok());
        assertTrue(EventTableImport.read("Ticker\tDate\tUnbekannt\nTESTA\t2027-01-20\tx\n", request(EventTableImport.Table.EARNINGS))
                .unknownColumns().contains("Unbekannt"));
    }

    @Test void numbersAreReadInEnglishAndGermanNotation() {
        assertEquals(new BigDecimal("1234.5"), EventTableImport.number("1,234.5"));
        assertEquals(new BigDecimal("1234.5"), EventTableImport.number("1.234,5"));
        assertEquals(new BigDecimal("-0.42"), EventTableImport.number("−0,42"));
        assertNull(EventTableImport.number("-"));
        assertEquals(0, new BigDecimal("1200000000").compareTo(EventTableImport.magnitude("1,2 Mrd.")));
    }
}
