package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.Trend;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** A list of headlines as a provider shows it, with an invented company and invented figures. */
class AnalystListsTest {
    private static final AnalystConsensus COUNT = new AnalystConsensus(2, 1, 1, null, null, null, null, "", null, false);

    private static InfoSection list(String... signs) {
        return new InfoSection("Auswahl Analyse", List.of("Datum", "Trend", "Titel", "Quelle"), List.of(
                List.of("Mo, 14.12.26 09:51 Uhr", signs[0], "UBS senkt Beispiel auf 'Neutral' - Ziel 19 Euro", "UBS"),
                List.of("Mo, 30.11.26 09:19 Uhr", signs[1], "Jefferies belässt Beispiel auf 'Buy' - Ziel 22,70 Euro", "JEFFERIES.."),
                List.of("Do, 12.11.26", signs[2], "JPMorgan setzt Beispiel auf 'Positive Catalyst Watch'", "JP MORGAN"),
                List.of("Mi, 11.11.26 12:37 Uhr", signs[3], "HSBC hebt Ziel für Beispiel auf 15 Euro - 'Reduce'", "HSBC")));
    }

    @Test void everyRowBecomesOneRating() {
        List<AnalystRating> ratings = AnalystLists.ratings(list("", "", "", ""), (headline, when) -> "https://example.test/" + headline.substring(0, 3), null);
        assertEquals(4, ratings.size());
        AnalystRating first = ratings.get(0);
        assertEquals("UBS", first.house());
        assertEquals(LocalDate.of(2026, 12, 14), first.date());
        assertEquals(LocalTime.of(9, 51), first.time());
        assertEquals(Recommendation.HOLD, first.recommendation());
        assertEquals(Trend.DOWN, first.ratingTrend());
        assertEquals("https://example.test/UBS", first.link());
        assertEquals("UBS senkt Beispiel auf 'Neutral' - Ziel 19 Euro", AnalystLists.titles(list("", "", "", "")).get(0));
        assertNull(ratings.get(2).time());
        assertEquals("JPMorgan", ratings.get(2).house());
        assertEquals(Recommendation.OTHER, ratings.get(2).recommendation(), "without a sign the headline says no advice");
    }

    @Test void aSignStandsForTheAdviceWhenItAddsUp() {
        List<AnalystRating> ratings = AnalystLists.ratings(list("►", "▲", "▲", "▼"), (headline, when) -> "", COUNT);
        assertEquals(Recommendation.BUY, ratings.get(2).recommendation());
        assertEquals("Kaufen", ratings.get(2).rawRecommendation());
        assertEquals("Neutral", ratings.get(0).rawRecommendation(), "the headline's own word stays");
        assertEquals(Recommendation.BUY, AnalystLists.ratings(list("►", "▲", "▲", "▼")).get(2).recommendation(), "no headline contradicts its sign");
    }

    @Test void aSignOfTheChangeIsNoAdvice() {
        List<AnalystRating> ratings = AnalystLists.ratings(list("▼", "►", "►", "▲"), (headline, when) -> "", COUNT);
        assertEquals(Recommendation.OTHER, ratings.get(2).recommendation(), "lowered is not selling");
        assertEquals(Recommendation.OTHER, AnalystLists.ratings(list("▼", "▼", "▼", "▼")).get(2).recommendation(), "the headlines say otherwise");
    }

    @Test void aListOfNewsIsNoListOfCalls() {
        assertTrue(AnalystLists.ratings(new InfoSection("News", List.of("Datum", "Titel", "Quelle"),
                List.of(List.of("14.12.26", "Beispiel SE baut ein neues Werk", "Agentur")))).isEmpty());
        assertTrue(AnalystLists.ratings(new InfoSection("", List.of("Kennzahl", "2026e"), List.of(List.of("KGV", "18")))).isEmpty());
    }

    @Test void aSnapshotStoredWordForWordGetsItsRatings() {
        AnalystOpinions stored = new AnalystOpinions("DE0000000001", "Beispiel SE", Instant.EPOCH, "Seite", "", DataAvailability.AVAILABLE, true, COUNT, List.of(),
                List.of(new InfoSection("", List.of(), List.of(List.of("DAX 1.000 +0,1 %", "MDAX 2.000 +0,2 %"))),
                        new InfoSection("Auswahl Analyse", List.of("Datum Datum", "Trend Trend", "Titel", "Quelle Quelle"), list("", "", "", "").rows())), null);
        AnalystOpinions completed = AnalystLists.completed(stored);
        assertEquals(4, completed.ratings().size());
        assertEquals("Jefferies", completed.ratings().get(1).house());
        assertTrue(completed.sections().isEmpty(), "what stood around the list is dropped");
        assertEquals(COUNT, completed.provider().orElseThrow());
        assertSame(completed, AnalystLists.completed(completed));
    }

    @Test void aReportCompletesItsOwnCallOnly() {
        AnalystOpinions listed = new AnalystOpinions("DE0000000001", "Beispiel SE", Instant.EPOCH, "Seite", "", DataAvailability.AVAILABLE, true, null,
                AnalystLists.ratings(list("", "", "", "")), null);
        String text = "UBS hat Beispiel von \"Buy\" auf \"Neutral\" abgestuft, das Kursziel aber von 18 auf 19 Euro angehoben.";
        AnalystReport report = new AnalystReport("UBS senkt Beispiel auf 'Neutral' - Ziel 19 Euro", text, "", "UBS", LocalDate.of(2026, 12, 14), null, null, Instant.EPOCH);
        AnalystOpinions completed = AnalystLists.completed(listed, List.of(report));
        assertEquals(new BigDecimal("18"), completed.ratings().get(0).previousTarget());
        assertEquals(Recommendation.BUY, completed.ratings().get(0).previous());
        assertEquals(Trend.UP, completed.ratings().get(0).targetTrend(), "the direction follows from both targets");
        assertEquals(Trend.DOWN, completed.ratings().get(0).ratingTrend());
        assertEquals(listed.ratings().subList(1, 4), completed.ratings().subList(1, 4));
        AnalystReport older = new AnalystReport(report.title(), text, "", "UBS", LocalDate.of(2026, 6, 14), null, null, Instant.EPOCH);
        assertSame(listed, AnalystLists.completed(listed, List.of(older)), "the same words half a year ago are another call");
        assertSame(listed, AnalystLists.completed(listed, List.of()));
    }
}
