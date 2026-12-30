package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.Condition.InSector;
import com.aresstack.aitrader.analysis.research.screener.Condition.PatternSeen;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Conditions are stored as text and written by advisors, so the text has to come back as the same condition. */
class ConditionTextTest {
    @Test void everyKindOfConditionComesBackFromItsText() {
        for (String text : List.of("change <= -4", "price >= sma(200)", "rsi(14) <= 30", "from_high between -12 and -5",
                "sma(50) crosses above sma(200) within 3", "macd(12,26,9) crosses below macd(12,26,9).signal within 1", "sma(200) rises 20",
                "volume_ratio falls 5", "pattern in 5", "pattern bullish in 3", "pattern in 5: double-bottom|hammer",
                "sector: Technologie|Halbleiter", "price <= bollinger(20,2.5).lower")) {
            Condition condition = ConditionText.read(text);
            assertEquals(condition, ConditionText.read(ConditionText.write(condition)), text);
            assertEquals(text, ConditionText.write(condition));
        }
    }

    @Test void whatAPersonOrAnAdvisorTypesIsUnderstood() {
        assertEquals(ConditionText.read("change <= -4"), ConditionText.read(" CHANGE < −4 % "));
        assertEquals(ConditionText.read("rsi(14) <= 30"), ConditionText.read("RSI < 30"));
        assertEquals(ConditionText.read("sma(200) rises 20"), ConditionText.read("SMA(period=200) rises"));
        assertEquals(new PatternSeen(Set.of(PatternKind.HAMMER), PatternDirection.BULLISH, 5), ConditionText.read("pattern bullish: hammer"));
        assertEquals(new InSector(Set.of(Sector.FINANCIALS), Set.of("Halbleiter")), ConditionText.read("Branche: finanzen | Halbleiter"));
        assertEquals(2, ConditionText.readAll("change < -4\n\nrsi(14) < 30\n").size());
    }

    @Test void whatIsNotUnderstoodSaysSo() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ConditionText.read("kgv < 10")).getMessage().contains("„kgv“"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ConditionText.read("kgv < 10")).getMessage().contains("dividend_yield"));
        assertThrows(IllegalArgumentException.class, () -> ConditionText.read("billig"));
        assertThrows(IllegalArgumentException.class, () -> ConditionText.read("pattern in 5: tassenkopf"));
        assertThrows(IllegalArgumentException.class, () -> ConditionText.read("rsi(vierzehn) < 30"));
        assertThrows(IllegalArgumentException.class, () -> ConditionText.read("fund_pe < 10"), "company figures over time are no daily number");
    }

    @Test void theUserReadsWordsNotCodes() {
        assertEquals("Veränderung am Tag höchstens −4 %", describe("change <= -4"));
        assertEquals("Kurs über der 200-Tage-Linie", describe("price >= sma(200)"));
        assertEquals("Kurs unter dem unteren Band (Bollinger 20/2)", describe("price <= bollinger(20,2).lower"));
        assertEquals("MACD kreuzt die Signallinie nach oben (letzte 3 Tage)", describe("macd(12,26,9) crosses above macd(12,26,9).signal within 3"));
        assertEquals("+DI (ADX 14) über -DI", describe("adx(14).plusDi >= adx(14).minusdi"));
        assertEquals("50-Tage-Linie kreuzt die 200-Tage-Linie nach oben (letzte 3 Tage)", describe("sma(50) crosses above sma(200) within 3"));
        assertEquals("200-Tage-Linie steigt (gegenüber vor 20 Tagen)", describe("sma(200) rises 20"));
        assertEquals("Dividendenrendite zwischen 3 % und 8 %", describe("dividend_yield between 3 and 8"));
        assertEquals("Umsatz gegenüber üblich mindestens 2,5-mal", describe("volume_ratio >= 2.5"));
        assertEquals("Börsenwert mindestens 1,5 Bio.", describe("market_cap >= 1500"));
        assertEquals("Doppelboden oder Hammer in den letzten 5 Tagen", describe("pattern in 5: double-bottom|hammer"));
        assertEquals("Muster für steigende Kurse in den letzten 3 Tagen", describe("pattern bullish in 3"));
        assertEquals("Branche Technologie oder Halbleiter", describe("sector: Technologie|Halbleiter"));
        assertEquals("Tage bis zu den Quartalszahlen höchstens 1 Tag", describe("earnings_in <= 1"));
    }

    private static String describe(String text) {
        return ConditionText.describe(ConditionText.read(text));
    }

    @Test void noDescriptionShowsAnInternalName() {
        for (Measure measure : Measure.values()) {
            String text = ConditionText.describe(Comparison.above(Operand.of(measure), Operand.of(1)));
            assertTrue(!text.contains("_") && !text.contains("NaN"), text);
        }
        for (StockSearch search : ReadySearches.all()) {
            for (Condition condition : search.conditions()) assertEquals(condition, ConditionText.read(ConditionText.write(condition)));
        }
    }
}
