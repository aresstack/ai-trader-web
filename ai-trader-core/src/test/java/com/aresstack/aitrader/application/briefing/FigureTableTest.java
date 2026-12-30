package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.FigureTable.Block;
import com.aresstack.aitrader.application.briefing.FigureTable.Cell;
import com.aresstack.aitrader.application.briefing.FigureTable.Row;
import com.aresstack.aitrader.application.briefing.FigureTable.Year;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure.Statement;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Balance sheet, forecast and dividends of invented companies the way the window shows them. */
class FigureTableTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);

    private static FundamentalFigure figure(String label, String period, String value, String unit) {
        return new FundamentalFigure(label, period, value == null ? null : new BigDecimal(value), unit, period.matches("\\d+e") ? Kind.ESTIMATE : Kind.HISTORICAL, value == null ? "--" : null);
    }

    private static CompanyFigures company(List<FundamentalFigure> figures, List<DividendRecord> dividends, InfoSection... sections) {
        return CompanyFigures.of(List.of(new SecurityFundamentals("XX0000000017", "", "Demo", Instant.parse("2026-03-01T10:00:00Z"), "Demo", "",
                DataAvailability.AVAILABLE, true, null, figures, dividends, DataAvailability.AVAILABLE, List.of(sections), null)));
    }

    private static List<String> texts(Row row) {
        return row.cells().stream().map(Cell::text).toList();
    }

    @Test void theBalanceIsReadInItsPartsWithTheNewestYearFirst() {
        FigureTable table = FigureTable.reported(company(List.of(
                figure("Bilanzsumme", "2024", "78.7", "Mrd. EUR"), figure("Bilanzsumme", "2025", "80.12", "Mrd. EUR"),
                figure("Umsatz", "2024", "36.75", "Mrd. EUR"), figure("Umsatz", "2025", "38.5", "Mrd. EUR"), figure("Umsatz", "2026e", "40", "Mrd. EUR"),
                figure("Mitarbeiter (Anzahl)", "2024", "76.1", "Tsd."), figure("Mitarbeiter (Anzahl)", "2025", "75", "Tsd."),
                figure("Ergebnisse je Aktie netto", "2024", "2.5", "EUR"), figure("Ergebnisse je Aktie netto", "2025", "3", "EUR"),
                figure("Eigenkapitalquote", "2025", "41.28", "%"), figure("Sonderdividende", "2024", null, "EUR"), figure("Rückstellungen", "2025", "812", "Mio. EUR")), List.of()));
        assertEquals("EUR", table.currency());
        assertEquals(List.of("2025", "2024"), table.years().stream().map(Year::label).toList(), "eine Schätzung ist keine Bilanz");
        assertEquals(List.of(Statement.EARNINGS, Statement.BALANCE, Statement.RATIOS), table.blocks().stream().map(Block::statement).toList());
        assertEquals(List.of("Umsatz", "Ergebnis je Aktie", "Mitarbeiter"), table.blocks().getFirst().rows().stream().map(Row::label).toList(), "eine Zeile ohne jeden Wert fehlt");
        assertEquals(List.of("38,5 Mrd.", "36,8 Mrd."), texts(table.row(CompanyFigure.REVENUE).orElseThrow()));
        assertEquals(List.of("3,00", "2,50"), texts(table.row(CompanyFigure.EPS).orElseThrow()));
        assertEquals(List.of("75.000", "76.100"), texts(table.row(CompanyFigure.EMPLOYEES).orElseThrow()));
        assertEquals(List.of("41,3 %", "–"), texts(table.row(CompanyFigure.EQUITY_RATIO).orElseThrow()));
        Row unknown = table.blocks().getLast().rows().getLast();
        assertEquals("Rückstellungen", unknown.label(), "was niemand erklärt hat, behält seinen Namen");
        assertTrue(unknown.explanation().isEmpty());
        FigureTable narrow = table.newest(1);
        assertEquals(1, narrow.years().size());
        assertEquals(List.of("38,5 Mrd."), texts(narrow.row(CompanyFigure.REVENUE).orElseThrow()));
    }

    @Test void aCompanyWithoutAWholeYearShowsItsQuarters() {
        List<FundamentalFigure> figures = new java.util.ArrayList<>(List.of(figure("Umsatz", "Q3 2026", "150", "Mio. USD"), figure("Umsatz", "Q3 2025", "100", "Mio. USD"),
                figure("Umsatz", "2026e", "600", "Mio. USD"), figure("Dividende je Aktie", "letzte 12 Monate", "0", "USD"), figure("Dividende je Aktie", "2025", "0", "USD"),
                figure("Bilanzsumme", "Q3 2026", "900", "Mio. USD"), figure("Bilanzsumme", "2025", "700", "Mio. USD"), figure("Bilanzsumme", "2026e", "950", "Mio. USD")));
        FigureTable table = FigureTable.reported(company(figures, List.of()));
        assertTrue(table.quarters());
        assertEquals(List.of("Q3 2026", "Q4 2025", "Q3 2025"), table.years().stream().map(Year::label).toList(), "a balance of the last day of 2025 is that of the fourth quarter");
        assertEquals(List.of("150 Mio.", "–", "100 Mio."), texts(table.row(CompanyFigure.REVENUE).orElseThrow()));
        assertEquals(List.of("900 Mio.", "700 Mio.", "–"), texts(table.row(CompanyFigure.TOTAL_ASSETS).orElseThrow()));
        assertTrue(table.row(CompanyFigure.DIVIDEND).isEmpty(), "what is said of a whole year belongs to no quarter");
        figures.add(figure("Umsatz", "2025", "390", "Mio. USD"));
        FigureTable grown = FigureTable.reported(company(figures, List.of()));
        assertFalse(grown.quarters());
        assertEquals(List.of("2025"), grown.years().stream().map(Year::label).toList());
    }

    @Test void moneyInAnotherCurrencyNamesItAndTwoRowsOfOneFigureKeepTheirNames() {
        FigureTable table = FigureTable.reported(company(List.of(
                figure("Umsatz", "2023/24", "900", "Mio. EUR"), figure("Umsatz", "2024/25", "1.1", "Mrd. USD"),
                figure("Finanzschulden", "2024/25", "200", "Mio. USD"), figure("Verzinsliche Schulden", "2024/25", "210", "Mio. USD")), List.of()));
        assertEquals("USD", table.currency());
        assertEquals(List.of("2024/25", "2023/24"), table.years().stream().map(Year::label).toList());
        assertEquals(List.of("1,1 Mrd.", "900 Mio. €"), texts(table.row(CompanyFigure.REVENUE).orElseThrow()));
        assertEquals(List.of("Finanzschulden", "Verzinsliche Schulden"), table.blocks().getLast().rows().stream().map(Row::label).toList());
    }

    @Test void theForecastStandsBesideTheLastReportedYear() {
        Expectations expected = Expectations.of(company(List.of(
                figure("Umsatz", "2024", "10", "Mrd. EUR"), figure("Umsatz", "2025", "11", "Mrd. EUR"), figure("Umsatz", "2026e", "12", "Mrd. EUR"), figure("Umsatz", "2027e", "13", "Mrd. EUR"),
                figure("Gewinn je Aktie", "2025", "4", "EUR"), figure("Gewinn je Aktie", "2026e", "4.48", "EUR"), figure("Gewinn je Aktie", "2027e", "5", "EUR"),
                figure("KGV", "2026e", "14.25", ""), figure("Bilanzsumme", "2025", "20", "Mrd. EUR")), List.of()));
        assertEquals(List.of("2027", "2026", "2025"), expected.table().years().stream().map(Year::label).toList());
        assertEquals(List.of(true, true, false), expected.table().years().stream().map(Year::expected).toList());
        assertTrue(expected.table().row(CompanyFigure.TOTAL_ASSETS).isEmpty(), "ohne Schätzung gehört eine Zeile nicht hierher");
        assertEquals(List.of("–", "14,3", "–"), texts(expected.table().row(CompanyFigure.PE).orElseThrow()));
        assertEquals("Analysten erwarten für 2026 einen Gewinn von 4,48 € je Aktie, 12 % mehr als 2025. Für 2027 sind es 5,00 €.", expected.sentence());
        assertTrue(expected.revisions().isEmpty());
        assertTrue(Expectations.of(CompanyFigures.none()).isEmpty());
    }

    @Test void lossesAreCalledLosses() {
        assertEquals("Analysten erwarten für 2026 wieder einen Gewinn: 0,40 $ je Aktie.", Expectations.of(company(List.of(
                figure("Gewinn je Aktie", "2025", "-1.2", "USD"), figure("Gewinn je Aktie", "2026e", "0.4", "USD")), List.of())).sentence());
        assertEquals("Analysten erwarten für 2026 einen Verlust von 0,30 $ je Aktie, nach einem Verlust 2025. Einen Gewinn erwarten sie erst für 2027.", Expectations.of(company(List.of(
                figure("Gewinn je Aktie", "2025", "-1.2", "USD"), figure("Gewinn je Aktie", "2026e", "-0.3", "USD"), figure("Gewinn je Aktie", "2027e", "0.2", "USD")), List.of())).sentence());
        assertEquals("Analysten erwarten für 2026 einen Umsatz von 2 Mrd. $, etwa so viel wie 2025.", Expectations.of(company(List.of(
                figure("Umsatz", "2025", "2", "Mrd. USD"), figure("Umsatz", "2026e", "2.01", "Mrd. USD")), List.of())).sentence());
    }

    @Test void revisionsSayWhetherTheAnalystsBecameMoreConfident() {
        InfoSection moved = new InfoSection(SecurityFundamentals.REVISIONS, List.of("Kennzahl", "Aktuell", "vor 1 Monat", "vor 3 Monaten", "vor 1 Jahr"), List.of(
                List.of("Gewinn je Aktie", "4,16", "4,10", "4,00", "5,00"), List.of("KGV", "14,28", "--", "15", "11,1"), List.of("Gewinnwachstum", "5,30%", "4,9%", "4%", "-3,25%"),
                List.of("Cashflow je Aktie", "--", "--", "--", "--")));
        Expectations.Revisions revisions = Expectations.of(company(List.of(figure("Umsatz", "2025", "2", "Mrd. EUR")), List.of(), moved)).revisions();
        assertEquals(List.of("heute", "vor 1 Monat", "vor 3 Monaten", "vor 1 Jahr"), revisions.columns());
        assertEquals("Die Analysten haben ihre Gewinnschätzung in den letzten drei Monaten um 4 % angehoben.", revisions.sentence());
        assertEquals(List.of("Ergebnis je Aktie", "KGV", "Gewinnwachstum"), revisions.rows().stream().map(Expectations.Row::label).toList());
        assertEquals(List.of("4,16", "4,10", "4,00", "5,00"), revisions.rows().getFirst().cells());
        assertEquals(List.of("14,3", "–", "15", "11,1"), revisions.rows().get(1).cells());
        assertEquals(List.of("5,3 %", "4,9 %", "4 %", "−3,3 %"), revisions.rows().get(2).cells());
        assertEquals(0, new BigDecimal("1234500000").compareTo(Expectations.number("1.234,5 Mio. EUR").orElseThrow()));
        assertTrue(Expectations.number("--").isEmpty());
    }

    private static DividendRecord paid(String period, LocalDate day, String amount) {
        return new DividendRecord(period, day, new BigDecimal(amount), "USD", null, "");
    }

    @Test void dividendsBecomeOneSumPerYearAndOneSentence() {
        DividendYears rising = DividendYears.of(company(List.of(figure("Umsatz", "2025", "2", "Mrd. USD")), List.of(paid("2022", null, "1"), paid("2023", null, "1.1"), paid("2024", null, "1.2"),
                paid("2025", null, "1.5"))), new BigDecimal("50"), "USD", TODAY);
        assertEquals("Für 2025 gab es 1,50 $ je Aktie, das sind 3 % vom aktuellen Kurs. Seit 2022 steigt sie jedes Jahr.", rising.sentence());
        assertEquals(List.of(2022, 2023, 2024, 2025), rising.years().stream().map(DividendYears.Paid::year).toList());
        assertEquals("2025", rising.payments().getFirst().period());

        DividendYears quarters = DividendYears.of(company(List.of(figure("Umsatz", "2025", "2", "Mrd. USD")), List.of(paid("", LocalDate.of(2024, 6, 3), "1"),
                paid("", LocalDate.of(2025, 2, 3), "0.4"), paid("", LocalDate.of(2025, 6, 3), "0.4"), paid("", LocalDate.of(2026, 2, 3), "0.5"))), new BigDecimal("50"), "EUR", TODAY);
        assertEquals(List.of(2024, 2025), quarters.years().stream().map(DividendYears.Paid::year).toList(), "das laufende Jahr ist noch nicht voll");
        assertEquals("Für 2025 gab es 0,80 $ je Aktie. Im Jahr davor waren es 1,00 $.", quarters.sentence(), "ohne gemeinsame Währung keine Rendite");
        assertEquals(LocalDate.of(2026, 2, 3), quarters.payments().getFirst().date());
    }

    @Test void aDividendThatIsOnlyAnnouncedIsNotInThePast() {
        DividendYears announced = DividendYears.of(company(List.of(figure("Umsatz", "2025", "2", "Mrd. USD")), List.of(paid("2024", TODAY.minusYears(1), "1"),
                paid("2025", TODAY.plusDays(20), "1.5"))), new BigDecimal("50"), "USD", TODAY);
        assertEquals("Für 2025 gibt es 1,50 $ je Aktie, das sind 3 % vom aktuellen Kurs.", announced.sentence());
    }

    @Test void aCompanyWithoutADividendSaysSo() {
        FundamentalFigure revenue = figure("Umsatz", "2025", "2", "Mrd. USD");
        for (String nothing : new String[]{null, "0"}) {
            assertEquals("Diese Firma hat zuletzt keine Dividende gezahlt.", DividendYears.of(company(List.of(revenue, figure("Dividende Stammaktien", "2025", nothing, "USD")), List.of()), null, null, TODAY).sentence());
        }
        assertEquals("Zur Dividende macht die Quelle keine Angabe.", DividendYears.of(company(List.of(revenue), List.of()), null, null, TODAY).sentence());
        assertEquals("", DividendYears.of(CompanyFigures.none(), null, null, TODAY).sentence(), "ohne Zahlen weiß es niemand");
        assertEquals("Die letzte Dividende gab es für 2021.", DividendYears.of(company(List.of(figure("Dividende je Aktie", "2021", "2", "EUR"), figure("Dividende je Aktie", "2024", "0", "EUR"),
                figure("Dividende je Aktie", "2025", "0", "EUR")), List.of()), null, null, TODAY).sentence());
        assertFalse(DividendYears.of(company(List.of(figure("Dividende je Aktie", "2024", "1", "EUR"), figure("Dividende je Aktie", "2025", "1", "EUR")), List.of()), null, null, TODAY).isEmpty());
    }

    /** What is said about a company whose source names no single payments, at a price of 30 dollars. */
    private static String dividend(FundamentalFigure... stated) {
        return DividendYears.of(company(List.of(stated), List.of()), new BigDecimal("30"), "USD", TODAY).sentence();
    }

    private static FundamentalFigure each(String period, String value) {
        return figure("Dividende je Aktie", period, value, "USD");
    }

    @Test void whatIsNewerThanTheLastYearIsSaidFirst() {
        FundamentalFigure profit = figure("Jahresüberschuss", "2025", "900", "Mio. USD");
        assertEquals("In den letzten zwölf Monaten gab es 0,45 $ je Aktie, das sind 1,5 % vom aktuellen Kurs.", dividend(profit, each("2024", "0"), each("2025", "0"), each("letzte 12 Monate", "0.45")));
        assertEquals("Im 1. Quartal 2026 gab es 0,15 $ je Aktie.", dividend(profit, each("2024", "2"), each("2025", "0"), each("Q4 2025", "0"), each("Q1 2026", "0.15")));
        assertEquals("Die letzte Dividende gab es für 2025.", dividend(profit, each("2024", "2"), each("2025", "2"), each("letzte 12 Monate", "0")), "die Firma zahlt nicht mehr");
        assertEquals("Für 2025 gab es 2,00 $ je Aktie, das sind 6,7 % vom aktuellen Kurs.", dividend(profit, each("2025", "2"), each("letzte 12 Monate", "2.1")));
    }

    @Test void nobodyIsSaidToPayNothingWhileOnlyTheAmountForEachShareIsMissing() {
        FundamentalFigure profit = figure("Jahresüberschuss", "2025", "900", "Mio. USD"), together = figure("Ausschüttungssumme", "2025", "716", "Mio. USD");
        String unknown = "Für 2025 hat die Firma ihren Aktionären zusammen 716 Mio. $ gezahlt. Wie viel es je Aktie war, sagt die Quelle nicht.";
        assertEquals(unknown, dividend(profit, together));
        assertEquals(unknown, dividend(profit, together, each("2022", "1.2")), "die ältere Angabe je Aktie sagt weniger");
        assertEquals("Diese Firma hat zuletzt keine Dividende gezahlt.", dividend(profit, figure("Ausschüttungssumme", "2025", "0", "Mio. USD"), each("2025", "0")));
        assertEquals("Die letzte bekannte Dividende gab es für 2021.", dividend(profit, each("2021", "1.2")), "danach sagt die Quelle nichts");
        assertEquals("Die letzte Dividende gab es für 2021.", dividend(profit, each("2021", "1.2"), each("2022", "0"), each("2023", "0"), each("2024", "0"), each("2025", "0")));
    }
}
