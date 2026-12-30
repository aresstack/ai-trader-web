package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.domain.finder.ProductRules.Rule;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayRecord;
import com.aresstack.aitrader.domain.replay.ReplayResult;
import com.aresstack.aitrader.domain.replay.ReplayResult.Ending;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReplayFilesTest {
    @TempDir Path folder;

    @Test void resultsComeBackAsTheyWereAlsoWithoutAPurchase() {
        ReplayRecord bought = new ReplayRecord(ReplayExercise.FALLING_KNIFE, 2, Instant.parse("2026-03-02T19:30:00Z"), "DEMO0001", "Erfundene Werke",
                LocalDate.of(2019, 5, 6), new ReplayResult(Ending.STOPPED, -7.25, -1.05, 3, 101.5, 9, 95, 4.5, 1.25, false, 0.5, 3.5, 6.75, 2.1, true));
        ReplayRecord left = new ReplayRecord(ReplayExercise.BREAKOUT, 1, Instant.parse("2026-03-02T19:35:00Z"), "DEMO0002", "Erfundene Bahnen",
                LocalDate.of(2020, 1, 7), new ReplayResult(Ending.LEFT, 0, Double.NaN, 0, Double.NaN, 0, Double.NaN, -12, -2, true, 0.6, 0, -11, Double.NaN, false));
        ReplayRecord warrant = new ReplayRecord(ReplayExercise.WARRANT, 1, Instant.parse("2026-03-02T19:40:00Z"), "DEMO0003", "Erfundene Mühlen",
                LocalDate.of(2021, 2, 1), new ReplayResult(Ending.LAST_DAY, -80, Double.NaN, 0, 100, 20, 97, -20, -40, false, 0.333333, 5, 0, Double.NaN, false, Rule.TERM));
        ReplayRecord named = new ReplayRecord(ReplayExercise.PATTERN, 1, Instant.parse("2026-03-02T19:45:00Z"), "DEMO0004", "Erfundene Gärten",
                LocalDate.of(2022, 3, 1), new ReplayResult(Ending.ANSWERED, 0, Double.NaN, 0, Double.NaN, 0, Double.NaN, 4, 1, false, 0.25, 0, 4, Double.NaN, false),
                new ReplayRecord.Answer("rectangle", "double-top", "Doppeltop"));
        new ReplayFiles(folder).save(List.of(bought, left, warrant, named));
        assertEquals(List.of(bought, left, warrant, named), new ReplayFiles(folder).load());
    }

    @Test void everyExerciseLeadsToALessonThereIs() {
        for (ReplayExercise exercise : ReplayExercise.values()) {
            assertNotNull(ReplayFilesTest.class.getResource("/school/lessons/" + exercise.lesson() + ".json"), exercise.title() + ": " + exercise.lesson());
        }
    }

    @Test void whatCannotBeReadIsLeftOutAndTheRestStays() throws Exception {
        ReplayFiles files = new ReplayFiles(folder);
        assertTrue(files.load().isEmpty());
        assertTrue(files.look().isEmpty(), "nothing chosen so far");
        ReplayRecord kept = new ReplayRecord(ReplayExercise.STOP, 1, Instant.EPOCH, "DEMO0001", "Erfundene Werke", LocalDate.of(2019, 5, 6),
                new ReplayResult(Ending.LAST_DAY, 3, 0.5, 0, 100, 40, 104, 3, 1, true, 0.5, 5, 0, 2, false));
        files.save(List.of(kept, kept));
        Path results = folder.resolve("results.json");
        String text = Files.readString(results);
        int first = text.indexOf("LAST_DAY");
        Files.writeString(results, text.substring(0, first) + "NO_SUCH_END" + text.substring(first + "LAST_DAY".length()));
        assertEquals(List.of(kept), new ReplayFiles(folder).load());
    }

    @Test void theChartStaysTheWayTheUserLikesIt() {
        ReplayFiles.Look look = new ReplayFiles.Look(List.of(IndicatorSpec.of(IndicatorType.VOLUME), IndicatorSpec.of(IndicatorType.RSI)), true);
        new ReplayFiles(folder).save(look);
        assertEquals(look, new ReplayFiles(folder).look().orElseThrow());
    }
}
