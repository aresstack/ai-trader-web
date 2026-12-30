package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import static com.aresstack.aitrader.application.tools.data.SmallMarket.CHIP;
import static com.aresstack.aitrader.application.tools.data.SmallMarket.INDEX;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "What usually happens after the figures?", asked by an advisor. Invented companies only. */
class EarningsToolsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant NOW = Instant.parse("2026-03-04T15:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);

    private EarningsRecord record;
    private UpcomingEvent next;

    private String ask(String security) {
        UpcomingEvents events = new UpcomingEvents() {
            @Override public List<UpcomingEvent> between(Instrument instrument, LocalDate from, LocalDate to) { return List.of(); }
            @Override public Optional<UpcomingEvent> nextReport(Instrument instrument) { return Optional.ofNullable(next); }
            @Override public boolean reportsKnown(Instrument instrument, LocalDate to) { return next != null; }
            @Override public boolean reports(Instrument instrument) { return !instrument.isIndex(); }
            @Override public List<UpcomingEvent> market(LocalDate from, LocalDate to) { return List.of(); }
            @Override public Optional<EarningsRecord> readHistory(Instrument instrument) { return Optional.ofNullable(record); }
            @Override public AutoCloseable onChange(Runnable listener) { return () -> { }; }
        };
        return new EarningsTools(new SmallMarket(NOW).securities(), () -> events, Clock.fixed(NOW, BERLIN), BERLIN).history(ToolArguments.of(Map.of("security", security)));
    }

    private static PastReport report(LocalDate day, String actual, String expected, Double reaction) {
        EventDetails.Earnings figures = new EventDetails.Earnings(new BigDecimal(expected), new BigDecimal(actual), null, new BigDecimal("3100000000"), "USD");
        return new PastReport(day, MarketPhase.AFTER_CLOSE, "", figures, ReportReactions.surprise(figures),
                reaction == null ? OptionalDouble.empty() : OptionalDouble.of(reaction), reaction == null ? null : day.plusDays(1), false, "");
    }

    @Test
    void theUsualMoveComesFirstAndEveryReportWithItsFigures() {
        next = new UpcomingEvent(UpcomingEvent.Type.REPORT, TODAY.plusDays(1), Optional.empty(), false, "", "Quartalszahlen morgen nach Börsenschluss (ab 22:00 Uhr).",
                OptionalDouble.empty(), Optional.empty());
        record = new EarningsRecord(EventSubject.company("DMC", CHIP.isin(), CHIP.name()), List.of(report(LocalDate.of(2025, 12, 3), "1.20", "1.10", -9.0),
                report(LocalDate.of(2025, 9, 3), "1.05", "1.10", 4.0), report(LocalDate.of(2025, 6, 4), "1.00", "1.00", null), report(LocalDate.of(2025, 3, 5), "0.90", "0.80", 6.0)), "", NOW);
        assertEquals("""
                Demo Chip Corp (WKN DEMO10, ISIN US0000000010):
                Der Kurs bewegt sich nach Zahlen meist um 6 %, zuletzt um −9 %. Nach 2 der letzten 3 Berichte ging es aufwärts. Die Erwartung wurde 2 von 4 Mal übertroffen.
                Als Nächstes: Quartalszahlen morgen nach Börsenschluss (ab 22:00 Uhr).
                Die letzten Berichte:
                - Mittwoch, 3. Dezember: Gewinn je Aktie 1,20 $ (erwartet 1,10 $), Umsatz 3,1 Mrd. $, besser als erwartet, Kurs danach −9 %
                - Mittwoch, 3. September 2025: Gewinn je Aktie 1,05 $ (erwartet 1,10 $), Umsatz 3,1 Mrd. $, schlechter als erwartet, Kurs danach +4 %
                - Mittwoch, 4. Juni 2025: Gewinn je Aktie 1,00 $ (erwartet 1,00 $), Umsatz 3,1 Mrd. $, wie erwartet, Kursbewegung danach nicht bekannt
                - Mittwoch, 5. März 2025: Gewinn je Aktie 0,90 $ (erwartet 0,80 $), Umsatz 3,1 Mrd. $, besser als erwartet, Kurs danach +6 %""", ask("DEMO10"));
    }

    @Test
    void howTheCompanyUsuallyReportsIsSaidAsLongAsTheTimeIsOpen() {
        record = new EarningsRecord(EventSubject.company("DMC", CHIP.isin(), CHIP.name()), List.of(report(LocalDate.of(2025, 12, 3), "1.20", "1.10", -9.0),
                report(LocalDate.of(2025, 9, 3), "1.05", "1.10", 4.0), report(LocalDate.of(2025, 6, 4), "1.00", "1.00", 6.0)), "", NOW);
        String usual = "Bisher kamen sie meist nach Handelsschluss der Heimatbörse.";
        assertTrue(ask("DEMO10").contains("Wann die nächsten Zahlen kommen, ist nicht bekannt.\n" + usual), ask("DEMO10"));

        next = report(MarketPhase.UNKNOWN);
        assertTrue(ask("DEMO10").contains("Als Nächstes: Quartalszahlen morgen.\n" + usual), ask("DEMO10"));

        next = report(MarketPhase.BEFORE_OPEN);
        assertFalse(ask("DEMO10").contains("Bisher kamen sie"), "the time is announced");
    }

    private static UpcomingEvent report(MarketPhase phase) {
        return new UpcomingEvent(UpcomingEvent.Type.REPORT, TODAY.plusDays(1), GermanMoment.of(EventTiming.us(TODAY.plusDays(1), phase)), !phase.known(), "",
                "Quartalszahlen morgen.", OptionalDouble.empty(), Optional.empty());
    }

    @Test
    void aWarrantNamesTheCompanyAndAGapIsSaid() {
        record = new EarningsRecord(EventSubject.company("DMC", CHIP.isin(), CHIP.name()), List.of(), "Zu früheren Berichten ist noch nichts bekannt.", NOW);
        assertEquals("Call Demo Chip 140 12/26 (WKN DEMO01, ISIN DE000DEMO018), Zahlen von Demo Chip Corp:\nWann die nächsten Zahlen kommen, ist nicht bekannt.\n"
                + "Zu früheren Berichten ist noch nichts bekannt.", ask("DEMO01"));
    }

    @Test
    void anIndexHasNoReports() {
        assertTrue(ask(INDEX.wkn()).contains("Dahinter steht keine Firma, die Quartalszahlen meldet."), ask(INDEX.wkn()));
        assertEquals("Dazu finde ich kein Wertpapier.", ask("Nirgendwo"));
    }
}
