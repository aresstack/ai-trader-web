package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.EvidenceRanking;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What a line of the window "Trefferquoten" says about one signal. */
class HitRateLineTest {
    private static final String BUY = "pullback/deal", SELL = "indicator/macd", OPEN = "pattern/doji", RARE = "pattern/flag", NEVER = "pattern/kicking";

    private static HitRateLine line(String id, boolean warrants, LocalDate given) {
        InventedRecords records = new InventedRecords()
                .subject(BUY, EvidenceFamily.PULLBACK, "Rückgang um 10 %", Expectation.HIGHER).subject(SELL, EvidenceFamily.INDICATOR, "MACD fällt", Expectation.LOWER)
                .subject(OPEN, EvidenceFamily.CANDLE_PATTERN, "Doji", Expectation.OPEN).subject(RARE, EvidenceFamily.CHART_PATTERN, "Flagge", Expectation.HIGHER)
                .subject(NEVER, EvidenceFamily.CANDLE_PATTERN, "Kicking", Expectation.HIGHER);
        records.record(BUY, Situation.ANY, 4812, Verdict.BETTER, 1.7, 9).record(SELL, Situation.ANY, 3120, Verdict.BETTER, 0.8, 4)
                .record(OPEN, Situation.ANY, 900, Verdict.WORSE, -0.8, -9).record(RARE, Situation.ANY, 12, Verdict.TOO_FEW, 3, 20);
        EvidenceRanking ranking = EvidenceRanking.of(records, Situation.ANY, 10, Set.of());
        return ranking.rows().stream().filter(row -> row.subject().id().equals(id)).map(row -> new HitRateLine(0, row, warrants, 3, given)).findFirst().orElseThrow();
    }

    @Test void everyFigureStandsBesideTheUsualOne() {
        HitRateLine line = line(BUY, true, null);
        assertEquals("55 % höher", line.hits().above());
        assertEquals("sonst 52 %", line.hits().below());
        assertEquals("+2,3 %", line.mean().above());
        assertEquals("sonst +0,6 %", line.mean().below());
        assertEquals("+9 %", line.warrant().above());
        assertEquals("sonst −2 %", line.warrant().below());
        assertEquals("4.812", line.cases().above());
        assertEquals("3", line.shares().above());
        assertTrue(line.verdict().tip().startsWith("In der Vergangenheit ja. Nach zehn Handelstagen waren es im Mittel +2,3 %, nach Kosten +1,6 %."), line.verdict().tip());
    }

    @Test void aSignalForFallingPricesIsCountedByHowOftenTheyFell() {
        HitRateLine line = line(SELL, true, null);
        assertTrue(line.hits().above().endsWith(" tiefer"), line.hits().above());
        assertEquals("sonst 48 %", line.hits().below());
        assertEquals("messbar besser", line.verdict().above());
        assertEquals("anders als erwartet", line.verdict().below(), "the price rose after a signal to sell");
        assertEquals("messbar schlechter", line(OPEN, true, null).verdict().above());
        assertEquals("", line(OPEN, true, null).verdict().below(), "nobody expected a direction");
    }

    @Test void withoutEnoughCasesThereIsNoRateAndNothingToSortBy() {
        HitRateLine rare = line(RARE, true, null), never = line(NEVER, true, null);
        assertEquals("–", rare.hits().above());
        assertEquals("bisher 12", rare.verdict().below());
        assertNull(rare.rate());
        assertNull(rare.warrantMove());
        assertEquals("bisher keiner", never.verdict().below());
        assertEquals("0", never.cases().above());
        assertEquals("In dieser Lage kam das Signal bisher nicht vor.", never.hits().tip());
    }

    @Test void whoeverTradesNoWarrantsReadsNothingAboutThem() {
        assertEquals("–", line(BUY, false, null).warrant().above());
        assertNull(line(BUY, false, null).warrantMove());
    }

    @Test void theNameSaysWhatKindOfSignalItIsOrWhenTheShareGaveIt() {
        assertEquals("Rücksetzer für steigende Kurse", line(BUY, true, null).name().below());
        assertEquals("Kerzenmuster ohne Richtung", line(OPEN, true, null).name().below());
        assertEquals("am Di 29.12., Rücksetzer", line(BUY, true, LocalDate.of(2026, 12, 29)).name().below());
        assertEquals("So 03.01.", HitRateLine.day(LocalDate.of(2027, 1, 3)));
    }
}
