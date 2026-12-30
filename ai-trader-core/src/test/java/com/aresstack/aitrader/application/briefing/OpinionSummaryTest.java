package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.insider.InsiderTally;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static com.aresstack.aitrader.application.briefing.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

class OpinionSummaryTest {
    @Test void theProvidersTargetsAreSetAgainstThePrice() {
        var consensus = new AnalystConsensus(12, 5, 1, 18, number("150"), number("180"), number("110"), "USD", TODAY, false);
        OpinionSummary summary = OpinionSummary.of(opinions(consensus, List.of()), null, TODAY);
        assertEquals(25, summary.targets().distance(number("120"), "USD").orElseThrow(), 1e-9);
        assertTrue(summary.targets().distance(number("120"), "EUR").isEmpty(), "a target in dollars says nothing about a price in euros");
        assertEquals("12 von 18 raten zum Kauf", summary.advice().text());
        assertNull(summary.insiders());
        assertFalse(summary.isEmpty());
    }

    @Test void withoutAConsensusTheCallsOfTheLastYearAreCounted() {
        List<AnalystRating> ratings = List.of(rating("Demo Bank", TODAY.minusDays(3), Recommendation.BUY, Recommendation.HOLD, "140"),
                rating("Demo Research", TODAY.minusDays(40), Recommendation.HOLD, null, "100"),
                rating("Demo Alt", TODAY.minusYears(3), Recommendation.SELL, null, "10"));
        OpinionSummary summary = OpinionSummary.of(opinions(null, ratings), null, TODAY);
        assertEquals(number("120.00"), summary.targets().average());
        assertEquals(2, summary.advice().total(), "a call three years old describes another company");
        assertEquals("Demo Bank stuft auf Kaufen hoch, Kursziel 140,00 $", summary.latest().text());
    }

    @Test void targetsInPenceEurosAndDollarsAreAveragedInOneCurrency() {
        // Of a share of London some houses speak pence, others euros.
        List<AnalystRating> ratings = List.of(rating("Demo Bank", "3200", "GBX"), rating("Demo Research", "36", "EUR"), rating("Demo Capital", "3000", "GBX"),
                rating("Demo Invest", "33", "GBP"), rating("Demo Alt", "300", "NOK"), rating("Demo Kronen", "290", "Kronen"));
        CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(TODAY.minusDays(1)),
                Map.of("GBP", new double[]{0.8}))), Clock.fixed(Instant.parse("2026-03-04T19:30:00Z"), ZoneId.of("Europe/Berlin")), Runnable::run);
        OpinionSummary.Targets targets = OpinionSummary.of(opinions(null, ratings), null, TODAY, rates).targets();
        assertEquals("GBX", targets.currency(), "most of them are in pence");
        assertEquals(number("2880.00"), targets.low(), "36 euros are 28.80 pounds");
        assertEquals(number("3300.00"), targets.high(), "33 pounds");
        assertEquals(number("3095.00"), targets.average(), "3200, 2880, 3000 and 3300; for Norway there is no rate, and which kronen are meant nobody knows");
        OpinionSummary.Targets alone = OpinionSummary.of(opinions(null, ratings), null, TODAY).targets();
        assertEquals(number("3166.67"), alone.average(), "3200, 3000 and 3300: pence and pounds need no rate");
        assertEquals(number("3100.00"), opinions(null, ratings).derived().orElseThrow().averageTarget(), "the count of the calls alone knows pence only");
        assertEquals(6, opinions(null, ratings).derived().orElseThrow().analystCount());
    }

    private static AnalystRating rating(String house, String target, String currency) {
        return new AnalystRating(house, TODAY.minusDays(3), Recommendation.BUY, "", null, number(target), currency, "");
    }

    @Test void insidersAreCountedByPersonAndOnlyTheirOwnTrades() {
        List<InsiderRecord> records = List.of(trade("1", "Demo Person A", InsiderTransactionType.PURCHASE, 20, "100000"),
                trade("2", "Demo Person A", InsiderTransactionType.PURCHASE, 10, "50000"),
                trade("3", "Demo Person B", InsiderTransactionType.GRANT, 10, "900000"),
                trade("4", "Demo Person C", InsiderTransactionType.SALE, 400, "900000"));
        InsiderTally insiders = OpinionSummary.of(null, records, TODAY).insiders();
        assertEquals(1, insiders.buyers());
        assertEquals(0, insiders.sellers(), "a sale more than half a year ago is old");
        assertEquals("In 6 Monaten hat ein Insider für 150.000 $ gekauft, niemand hat verkauft", insiders.text());
        assertEquals("In 6 Monaten hat kein Insider gekauft oder verkauft", OpinionSummary.of(null, List.of(), TODAY).insiders().text());
    }

    @Test void adviceIsCountedInWords() {
        assertEquals("Alle 4 raten zum Halten", new OpinionSummary.Advice(0, 4, 0).text());
        assertEquals("Ein Analyst rät zum Verkauf", new OpinionSummary.Advice(0, 0, 1).text());
        assertEquals("", new OpinionSummary.Advice(0, 0, 0).text());
        assertTrue(OpinionSummary.of(null, null, TODAY).isEmpty());
    }

    private static AnalystRating rating(String house, LocalDate day, Recommendation now, Recommendation before, String target) {
        return new AnalystRating(house, day, now, "", before, number(target), "USD", "");
    }

    private static AnalystOpinions opinions(AnalystConsensus consensus, List<AnalystRating> ratings) {
        return new AnalystOpinions("XX0000000017", "Demo", Instant.parse("2026-03-01T10:00:00Z"), "Demo", "", DataAvailability.AVAILABLE, false,
                consensus, ratings, null);
    }

    private static InsiderRecord trade(String id, String person, InsiderTransactionType type, int daysAgo, String value) {
        LocalDate day = TODAY.minusDays(daysAgo);
        return new InsiderRecord(new InsiderTransaction(id, 1, "DMU", person, "", "Director", type, "", null, null, number(value), "USD", null, day,
                day.atStartOfDay(java.time.ZoneOffset.UTC).toInstant(), "", false, null, false), List.of(), null, false);
    }
}
