package demo.ui.fx.shell;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the tabs of the perspectives share the title bar. */
class PerspectiveTabsTest {
    /** The second is in front: its cross shows and belongs to what has to be readable. */
    private static final double[] READABLE = {60, 84, 110, 52, 68}, WANTED = {80, 84, 130, 72, 88};

    @Test void withEnoughRoomEveryTabHasItsNameAndItsCross() {
        assertArrayEquals(WANTED, PerspectiveTabs.widths(WANTED, READABLE, 500));
    }

    @Test void theRoomOfHiddenCrossesGoesBeforeAnyName() {
        assertArrayEquals(READABLE, PerspectiveTabs.widths(WANTED, READABLE, 374));
        double[] between = PerspectiveTabs.widths(WANTED, READABLE, 414);
        for (int i = 0; i < between.length; i++) assertTrue(between[i] >= READABLE[i] && between[i] <= WANTED[i], Arrays.toString(between));
        assertEquals(84, between[1], "the tab in front has its cross all along");
        assertTrue(Arrays.stream(between).sum() <= 414);
    }

    @Test void theLongestNamesAreShortenedFirst() {
        double[] widths = PerspectiveTabs.widths(WANTED, READABLE, 344);
        assertArrayEquals(new double[]{60, 82, 82, 52, 68}, widths);
        widths = PerspectiveTabs.widths(WANTED, READABLE, 300);
        assertArrayEquals(new double[]{60, 62, 62, 52, 62}, widths);
    }

    @Test void aNameKeepsItsFirstLetters() {
        double[] widths = PerspectiveTabs.widths(WANTED, READABLE, 40);
        for (double width : widths) assertEquals(48, width);
    }
}
