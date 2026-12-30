package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.analysts.RatingRow;
import com.aresstack.aitrader.application.briefing.CompanyFacts.Fact;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.HouseRecord;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a rating says in words: in the note of its line, to an advisor and behind the line. */
class RatingWordsTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    private static BigDecimal number(String text) {
        return text == null ? null : new BigDecimal(text);
    }

    private static HouseRecord house(Integer forecasts, String hitRate) {
        return new HouseRecord("Musterbank", forecasts, number(hitRate), List.of(), null);
    }

    private static AnalystRating rating(String raw, Recommendation before, String target, String earlier) {
        return new AnalystRating("Musterbank", LocalDate.of(2026, 2, 23), null, raw, before, number(target), "USD", "", null, number(earlier), null, LocalTime.of(8, 5), "");
    }

    @Test void theNoteSaysWhatTheLineHasNoRoomFor() {
        RatingRow raised = new RatingRow(rating("Outperform", Recommendation.HOLD, "120", "100"), house(58, "71"), number("96"), 12.5, "", "");
        String told = RatingLine.told(raised, "EUR", TODAY);
        assertEquals(List.of("23. Februar, 08:05 Uhr", "Kaufen, im Original „Outperform“, vorher Halten", "Kursziel 120,00 $, umgerechnet 96,00 €, angehoben von 100,00 $"),
                told.lines().toList());

        RatingRow pale = new RatingRow(rating("Halten", null, null, null), house(3, null), null, null, "", "Von diesem Haus sind erst 3 Prognosen gezählt");
        assertEquals("Von diesem Haus sind erst 3 Prognosen gezählt. Deshalb blasser.", RatingLine.told(pale, "EUR", TODAY).lines().findFirst().orElseThrow());
        assertFalse(RatingLine.told(pale, "EUR", TODAY).contains("im Original"), "the same word is not said twice");
        assertFalse(RatingLine.told(pale, "EUR", TODAY).contains("Kursziel"), "no target, no line about one");

        RatingRow unknown = new RatingRow(rating("Tactical", null, "120", null), house(null, null), null, null, "Für USD gibt es gerade keinen Wechselkurs.", "");
        String gap = RatingLine.told(unknown, "EUR", TODAY);
        assertTrue(gap.contains("Tactical") && !gap.contains("im Original"), "a word that is none of the three stands as it is: " + gap);
        assertTrue(gap.endsWith("Für USD gibt es gerade keinen Wechselkurs."), gap);
    }

    @Test void anAdvisorHearsTheWholeLineInOneSentence() {
        RatingRow row = new RatingRow(rating("Sell", Recommendation.SELL, "80", "80"), house(1_214, "61.6"), number("80"), -9.04, "", "Älter als 6 Monate");
        assertEquals("Musterbank, 23.02.26: Verkaufen, Kursziel 80,00 $, unverändert, −9 % vom Kurs heute, Trefferquote 62 % von 1.214 Prognosen, blasser: Älter als 6 Monate",
                RatingLine.spoken(row, "USD"));
        RatingRow bare = new RatingRow(new AnalystRating("", null, null, "", null, null, "", ""), HouseRecord.UNKNOWN, null, null, "", "");
        assertEquals("Unbekannt: ohne Urteil, kein Kursziel", RatingLine.spoken(bare, "USD"));
    }

    @Test void behindTheLineTheHouseIsMeasured() {
        RatingRow row = new RatingRow(rating("Outperform", null, "120", null), house(58, "71"), number("120"), 3.0, "", "");
        List<Fact> before = RatingDetails.facts(row, null, "", "USD", TODAY);
        assertEquals(List.of("Quelle", "Zeitpunkt", "Urteil", "Kursziel", "Trefferquote"), before.stream().map(Fact::name).toList());
        assertEquals("Musterbank", before.getFirst().value(), "until the report is there the house stands for the source");
        assertEquals("71 % von 58 Prognosen", before.getLast().value());
        assertTrue(before.getLast().explanation().contains("comdirect erklärt nicht"), "nobody says what counts as right, so the program does not guess");

        AnalystReport report = new AnalystReport("Titel", "Text", "", "Demo Agentur", TODAY, null, new HouseRecord("Musterbank", 1, null, List.of(), null), Instant.EPOCH);
        List<Fact> after = RatingDetails.facts(row, report, "Eingetroffen heißt: Das Ziel wurde erreicht.", "USD", TODAY);
        assertEquals("Demo Agentur", after.getFirst().value());
        assertEquals("noch keine, gezählt 1 Prognose", after.getLast().value(), "the report's own count is the newer one");
        assertTrue(after.getLast().explanation().endsWith("Eingetroffen heißt: Das Ziel wurde erreicht."));

        RatingRow nobody = new RatingRow(rating("Halten", null, null, null), HouseRecord.UNKNOWN, null, null, "", "");
        assertEquals(List.of("Quelle", "Zeitpunkt", "Urteil"), RatingDetails.facts(nobody, null, "", "USD", TODAY).stream().map(Fact::name).toList());
    }
}
