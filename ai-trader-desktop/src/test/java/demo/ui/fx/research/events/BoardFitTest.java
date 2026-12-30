package demo.ui.fx.research.events;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.DoubleStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How many dates a part of a day shows, so that a week fits its window. */
class BoardFitTest {
    private static double[] dates(int count) {
        return DoubleStream.generate(() -> 20).limit(count).toArray();
    }

    @Test void everythingIsShownWhereThereIsRoom() {
        List<List<double[]>> week = List.of(List.of(dates(4), dates(2)), List.of(dates(1), dates(3)));
        assertTrue(BoardFit.limit(week, 0, 10, 50, 1000, 1) >= 4);
        assertEquals(4 * 20 + 3 * 20, BoardFit.height(week, 0, 10, 4));
    }

    @Test void aLowWindowLeavesOutTheLessImportantOnesEverywhereAlike() {
        List<List<double[]>> week = List.of(List.of(dates(10), dates(2)), List.of(dates(1), dates(10)));
        int limit = BoardFit.limit(week, 0, 10, 50, 200, 1);
        assertEquals(3, limit, "two rows of three dates and a line for the rest: 50 + 2 * (60 + 10)");
        assertEquals(200 - 10, 50 + BoardFit.height(week, 0, 10, limit), 0.01);
    }

    @Test void aSingleDateLeftOverIsShownInsteadOfCounted() {
        assertEquals(4, BoardFit.shown(4, 3), "\"+ 1 weiterer\" would take the same room");
        assertEquals(3, BoardFit.shown(5, 3));
        assertEquals(2, BoardFit.shown(2, 3));
    }

    @Test void aFewAreShownEvenWhenTheWindowHasToBeScrolled() {
        List<List<double[]>> week = List.of(List.of(dates(30)), List.of(dates(30)), List.of(dates(30)));
        assertEquals(3, BoardFit.limit(week, 0, 10, 50, 100, 3));
        assertEquals(1, BoardFit.minimum(200));
        assertEquals(2, BoardFit.minimum(500));
        assertEquals(3, BoardFit.minimum(800));
    }
}
