package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.OtherCall;
import com.aresstack.aitrader.domain.Trend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Headlines and reports in the wording of the agencies, about an invented company with invented figures. */
class AnalystWordsTest {
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', nullValues = "-", value = {
            "UBS senkt Beispiel auf 'Neutral' - Ziel 19 Euro                         | UBS             | Neutral      | DOWN    | 19     | UNKNOWN | EUR",
            "UBS senkt Beispiel auf 'Neutral' - Ziel hoch auf 19 Euro                | UBS             | Neutral      | DOWN    | 19     | UP      | EUR",
            "Jefferies belässt Beispiel auf 'Buy' - Ziel 22,70 Euro                  | Jefferies       | Buy          | SAME    | 22.70  | SAME    | EUR",
            "DZ Bank hebt fairen Wert für Beispiel auf 20,50 Euro - 'Halten'         | DZ Bank         | Halten       | SAME    | 20.50  | UP      | EUR",
            "DZ Bank hebt Beispiel auf 'Kaufen' - Fairer Wert 16 Euro                | DZ Bank         | Kaufen       | UP      | 16     | UNKNOWN | EUR",
            "DZ Bank hebt fairen Wert für Beispiel - 'Kaufen'                        | DZ Bank         | Kaufen       | SAME    | -      | UP      | ~~",
            "Morgan Stanley senkt Ziel für Beispiel auf 17 Euro - 'Equal-weight'     | Morgan Stanley  | Equal-weight | SAME    | 17     | DOWN    | EUR",
            "Deutsche Bank Research hebt Ziel für Beispiel auf 21 Euro - 'Buy'       | Deutsche Bank   | Buy          | SAME    | 21     | UP      | EUR",
            "Goldman hebt Beispiel auf 'Buy' und Ziel auf 22 Euro                    | Goldman Sachs   | Buy          | UP      | 22     | UP      | EUR",
            "ANALYSE-FLASH: Barclays startet Beispiel mit 'Overweight' - Ziel 1.250 Pence | Barclays   | Overweight   | NEW     | 1250   | NEW     | GBX",
            "JPMorgan nimmt Beispiel mit 'Neutral' wieder auf - Ziel 12 Dollar       | JPMorgan        | Neutral      | NEW     | 12     | NEW     | USD",
            "WDH/ANALYSE-FLASH: Citigroup erhöht Kursziel für 3M auf 160 US-Dollar - 'Neutral' | Citigroup | Neutral  | SAME    | 160    | UP      | USD",
            "Bernstein belässt Beispiel auf Outperform - Ziel 80 Franken             | Bernstein       | Outperform   | SAME    | 80     | SAME    | CHF",
            "RBC belässt L'Exemple auf 'Outperform' - Ziel 400 Euro                  | RBC             | Outperform   | SAME    | 400    | SAME    | EUR",
            "HSBC stuft Beispiel auf 'Reduce' ab - Ziel 9.50 Euro                    | HSBC            | Reduce       | DOWN    | 9.50   | UNKNOWN | EUR"})
    void readsWhoSaysWhat(String title, String house, String verdict, Trend rating, BigDecimal target, Trend goal, String currency) {
        AnalystWords.Call call = AnalystWords.headline(title);
        assertEquals(house, call.house());
        assertEquals(verdict, call.verdict());
        assertEquals(rating, call.ratingTrend());
        assertEquals(target, call.target());
        assertEquals(goal, call.targetTrend());
        assertEquals(currency, call.currency());
    }

    @Test void theOldTargetStandsInBracketsOrBehindVon() {
        assertEquals(new BigDecimal("118"), AnalystWords.headline("UBS hebt Ziel für Beispiel auf 125,50 (118) Euro - 'Buy'").previousTarget());
        AnalystWords.Call call = AnalystWords.headline("UBS senkt Ziel für Beispiel von 118 auf 105,50 Euro - 'Buy'");
        assertEquals(new BigDecimal("118"), call.previousTarget());
        assertEquals(new BigDecimal("105.50"), call.target());
        assertNull(AnalystWords.headline("UBS hebt Ziel für Beispiel auf 105 (118) Euro - 'Buy'").previousTarget(), "a higher one before does not fit to raising");
    }

    @Test void whatIsNoAdviceStaysEmpty() {
        AnalystWords.Call list = AnalystWords.headline("JPMorgan setzt Beispiel auf 'Positive Catalyst Watch'");
        assertEquals("JPMorgan", list.house());
        assertEquals("", list.verdict());
        assertEquals(Trend.UNKNOWN, list.ratingTrend());
        assertEquals("Overweight", AnalystWords.headline("JPMorgan setzt Beispiel auf 'Positive Catalyst Watch' - 'Overweight'").verdict());
        AnalystWords.Call other = AnalystWords.headline("Beispiel SE: Gewinn steigt auf 40 Mio. Euro");
        assertFalse(other.known());
        assertEquals("", other.house());
        assertFalse(AnalystWords.headline("").known());
        assertFalse(AnalystWords.headline(null).known());
    }

    @Test void theReportNamesWhatWasBefore() {
        AnalystWords.Call moved = AnalystWords.report("Deutsche Bank Research hat das Kursziel für Beispiel von 20,50 auf 21,00 Euro angehoben "
                + "und die Einstufung auf \"Buy\" belassen. Der Umsatz stieg von 3 auf 4 Euro je Kunde.");
        assertEquals(new BigDecimal("20.50"), moved.previousTarget());
        assertEquals(new BigDecimal("21.00"), moved.target());
        assertEquals(Trend.UP, moved.targetTrend());
        assertEquals("", moved.previousVerdict());

        AnalystWords.Call regraded = AnalystWords.report("DZ Bank hebt Beispiel auf 'Halten' - Fairer Wert 11,85 Euro\nDie DZ Bank hat Beispiel nach den Zahlen von "
                + "„Verkaufen“ auf „Halten“ hochgestuft und den fairen Wert von 11,50 auf 11,85 Euro angehoben.");
        assertEquals("Verkaufen", regraded.previousVerdict());
        assertEquals("Halten", regraded.verdict());
        assertEquals(new BigDecimal("11.50"), regraded.previousTarget());

        assertFalse(AnalystWords.report("Das Analysehaus hat die Einstufung auf \"Buy\" mit einem Kursziel von 22,70 Euro belassen. "
                + "Die Dividende dürfte von 0,55 auf 0,60 Euro steigen.").known(), "the dividend is no target");
    }

    @Test void aRowOfTheListBecomesARating() {
        AnalystRating listed = AnalystWords.rating("Morgan Stanley senkt Beispiel auf 'Equal-weight' - Ziel 19 Euro", "MORGAN ST..",
                LocalDate.of(2026, 12, 14), LocalTime.of(9, 51), "https://example.test/1");
        assertNull(listed.previousTarget(), "the headline does not name it");
        AnalystRating rating = AnalystWords.completed(listed,
                "Morgan Stanley hat Beispiel von \"Overweight\" auf \"Equal-weight\" abgestuft und das Kursziel von 21 auf 19 Euro gesenkt.");
        assertEquals("Morgan Stanley", rating.house());
        assertEquals("Equal-weight", rating.rawRecommendation());
        assertEquals(Recommendation.HOLD, rating.recommendation());
        assertEquals(Recommendation.BUY, rating.previous());
        assertEquals(Trend.DOWN, rating.ratingTrend());
        assertEquals(new BigDecimal("19"), rating.targetPrice());
        assertEquals(new BigDecimal("21"), rating.previousTarget());
        assertEquals(Trend.DOWN, rating.targetTrend());
        assertEquals("EUR", rating.currency());
        assertEquals(LocalTime.of(9, 51), rating.time());
        assertEquals("Morgan Stanley senkt Beispiel auf 'Equal-weight' - Ziel 19 Euro", rating.note());
    }

    @Test void theReportOfAnotherCallAddsNothing() {
        AnalystRating rating = AnalystWords.completed(AnalystWords.rating("UBS hebt Ziel für Beispiel auf 21 Euro - 'Buy'", "UBS", null, null, ""),
                "Das Kursziel für Muster wurde von 40 auf 45 Euro angehoben.");
        assertEquals(new BigDecimal("21"), rating.targetPrice());
        assertNull(rating.previousTarget());
        assertEquals(Trend.UP, rating.targetTrend(), "the headline still says which way");
        assertEquals(Recommendation.BUY, rating.previous(), "raising the target leaves the advice as it was");
    }

    @Test void withoutAReadableHeadlineTheListNamesTheHouse() {
        AnalystRating rating = AnalystWords.rating("Neue Studie zu Beispiel", "GOLDMAN S..", LocalDate.of(2026, 5, 15), null, "");
        assertEquals("Goldman Sachs", rating.house());
        assertEquals(Recommendation.OTHER, rating.recommendation());
        assertNull(rating.targetPrice());
        assertEquals("", rating.currency());
        assertEquals("Neue Studie zu Beispiel", rating.note());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', nullValues = "-", value = {
            "RBC belässt Beispiel auf 'Outperform' - Ziel 400 Euro          | Beispiel        | BUY   | 400  | EUR",
            "RBC belässt Musterwerk auf 'Outp ..                            | Musterwerk      | BUY   | -    | ~~",
            "RBC belässt Musterwerk auf 'Sector P..                         | Musterwerk      | HOLD  | -    | ~~",
            "RBC belässt Musterwerk auf 'Se..                               | Musterwerk      | OTHER | -    | ~~",
            "RBC hebt Ziel für Beispiel Group auf 1.250 Pence - 'Sector ..  | Beispiel Group  | OTHER | 1250 | GBX",
            "RBC senkt Muster & Co - Ziel 21 ..                             | Muster & Co     | OTHER | -    | ~~",
            "RBC hebt Ziel für Beispiel von 18 auf 19 Euro                  | Beispiel        | OTHER | 19   | EUR",
            "RBC nimmt Beispiel mit 'Outperform' wieder auf                 | Beispiel        | BUY   | -    | ~~",
            "RBC senkt fairen Wert für L'Exemple - 'Halten'                 | L'Exemple       | HOLD  | -    | ~~",
            "Beispiel SE legt Zahlen vor                                    | ~~              | OTHER | -    | ~~"})
    void aCallOnAnotherShareIsTakenApart(String title, String share, Recommendation advice, BigDecimal target, String currency) {
        OtherCall call = AnalystWords.other(LocalDate.of(2026, 12, 9), title, "", "");
        assertEquals(share, call.share());
        assertEquals(advice, call.recommendation());
        assertEquals(target, call.target());
        assertEquals(currency, call.currency());
        assertEquals(title, call.title());
    }

    @Test void theAgencysTextLosesItsMarksAndItsNotice() {
        AgencyText text = AgencyText.of(List.of("MUSTERSTADT (Agentur Analyser) - Das Haus hat die Einstufung für Beispiel auf \"Buy\" belassen. Der Umsatz wachse./ab/cd/ef "
                + "Veröffentlichung der Original-Studie: 09.12.2026 / 17:27 / MEZ Hinweis: Informationen zur Offenlegungspflicht stehen woanders."));
        assertEquals("Das Haus hat die Einstufung für Beispiel auf \"Buy\" belassen. Der Umsatz wachse.", text.text());
        assertEquals("Veröffentlichung der Original-Studie: 09.12.2026 / 17:27 / MEZ Hinweis: Informationen zur Offenlegungspflicht stehen woanders.", text.disclosure());
        AgencyText plain = AgencyText.of(List.of("Erster Absatz (mit Klammer) - und mehr.", "Zweiter Absatz."));
        assertEquals("Erster Absatz (mit Klammer) - und mehr.\nZweiter Absatz.", plain.text(), "a sentence with brackets is no place");
        assertEquals("", plain.disclosure());
        assertEquals("", AgencyText.of(List.of()).text());
    }

    @ParameterizedTest
    @CsvSource({"JEFFERIES..,Jefferies", "RBC CAPIT..,RBC", "JP MORGAN,JPMorgan", "MORGAN ST..,Morgan Stanley", "DEUTSCHE ..,Deutsche Bank", "BARCLAYS ..,Barclays",
            "GOLDMAN S..,Goldman Sachs", "Goldman,Goldman Sachs", "Citi,Citigroup", "BofA,Bank of America", "DZ BANK,DZ Bank", "Barclays Capital,Barclays",
            "MUSTER RESEARCH,Muster Research", "Bankhaus Beispiel,Bankhaus Beispiel", "'',''"})
    void everyHouseHasOneName(String shown, String name) {
        assertEquals(name, AnalystHouses.name(shown));
    }
}
