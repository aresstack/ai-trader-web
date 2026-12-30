package demo.ui.fx.research.screener;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where the numbers stand behind the lines and the names of the months below them. */
class PercentPlotTest {
    private static double[] spread(double... places) {
        PercentPlot.spread(places, 10, 0, 100);
        return places;
    }

    @Test void numbersThatWouldLieOnEachOtherMoveApartAsLittleAsPossible() {
        assertArrayEquals(new double[] {10, 50, 90}, spread(10, 50, 90), 1e-9, "with room between them nothing moves");
        assertArrayEquals(new double[] {45, 55}, spread(50, 50), 1e-9, "each gives way by half");
        assertArrayEquals(new double[] {0, 10, 20}, spread(1, 2, 3), 1e-9, "the upper end is not left");
        assertArrayEquals(new double[] {80, 90, 100}, spread(98, 99, 100), 1e-9, "nor the lower one");
        assertArrayEquals(new double[] {20, 45, 55}, spread(20, 50, 50), 1e-9, "what is far enough away stays");
    }

    @Test void theyKeepTheirOrderHoweverManyThereAre() {
        double[] places = spread(30, 31, 38, 44, 90);
        for (int i = 1; i < places.length; i++) assertTrue(places[i] - places[i - 1] >= 10 - 1e-9, List.of(i, places[i - 1], places[i]).toString());
    }

    @Test void monthsAreNamedAtEvenDistances() {
        assertEquals(1, PercentPlot.months(80));
        assertEquals(12, PercentPlot.months(1), "of a long time only the years");
        int before = 1;
        for (double width = 80; width > 1; width -= 1) {
            int step = PercentPlot.months(width);
            assertTrue(step >= before, "less room never names more");
            assertEquals(0, 12 % step, "January is always among them");
            before = step;
        }
    }
}
