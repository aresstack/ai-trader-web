package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.analysts.RatingColumn;
import com.aresstack.aitrader.application.analysts.RatingLimits;
import com.aresstack.aitrader.application.analysts.RatingOrder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The order and the limits of ratings outlive the program; a file nobody can read changes nothing for the user. */
class RatingSettingsTest {
    @TempDir Path folder;

    @Test void whatTheUserChoseIsThereAfterARestart() {
        RatingSettings first = new RatingSettings(folder, Runnable::run);
        assertEquals(RatingLimits.USUAL, first.weight().limits());
        assertEquals(RatingOrder.USUAL, first.order(), "the newest first");

        RatingOrder byRate = new RatingOrder(RatingColumn.HIT_RATE, true);
        first.order(byRate);
        first.weight().change(new RatingLimits(3, 0));

        RatingSettings second = new RatingSettings(folder, Runnable::run);
        assertEquals(byRate, second.order());
        assertEquals(new RatingLimits(3, 0), second.weight().limits());
    }

    @Test void aBrokenFileLeavesTheUsualValues() throws Exception {
        Files.writeString(folder.resolve("ratings.json"), "{ kaputt");
        RatingSettings settings = new RatingSettings(folder, Runnable::run);
        assertEquals(RatingLimits.USUAL, settings.weight().limits());
        assertEquals(RatingOrder.USUAL, settings.order());
    }
}
