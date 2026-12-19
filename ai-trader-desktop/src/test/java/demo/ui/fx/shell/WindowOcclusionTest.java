package demo.ui.fx.shell;

import demo.ui.fx.shell.WindowOcclusion.Rect;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WindowOcclusionTest {
    private static final Rect WINDOW = new Rect(100, 100, 400, 200);

    @Test void nothingAboveMeansVisible() {
        assertEquals(0, WindowOcclusion.coveredFraction(WINDOW, List.of()));
        assertEquals(0, WindowOcclusion.coveredFraction(WINDOW, List.of(new Rect(600, 100, 50, 50))), "a window beside it");
        assertEquals(0, WindowOcclusion.coveredFraction(new Rect(0, 0, 0, 0), List.of(WINDOW)), "an empty window");
    }

    @Test void partialAndFullCover() {
        assertEquals(0.5, WindowOcclusion.coveredFraction(WINDOW, List.of(new Rect(100, 100, 200, 200))), 1e-9, "left half");
        assertEquals(1, WindowOcclusion.coveredFraction(WINDOW, List.of(new Rect(0, 0, 1000, 1000))), 1e-9, "a bigger window on top");
        assertEquals(0.25, WindowOcclusion.coveredFraction(WINDOW, List.of(new Rect(300, 200, 400, 400))), 1e-9, "a corner");
    }

    @Test void overlappingCoverersCountOnce() {
        // Two windows each hide 75 % and overlap each other in the middle: the union is the whole window, not 150 %.
        List<Rect> above = List.of(new Rect(100, 100, 300, 200), new Rect(200, 100, 300, 200));
        assertEquals(1, WindowOcclusion.coveredFraction(WINDOW, above), 1e-9);
        // Two quarters that do not touch add up.
        List<Rect> quarters = List.of(new Rect(100, 100, 200, 100), new Rect(300, 200, 200, 100));
        assertEquals(0.5, WindowOcclusion.coveredFraction(WINDOW, quarters), 1e-9);
    }

    @Test void thresholdDecidesTheState() {
        assertFalse(WindowOcclusion.isCovered(WINDOW, List.of(new Rect(100, 100, 280, 200))), "70 % stays visible");
        assertTrue(WindowOcclusion.isCovered(WINDOW, List.of(new Rect(100, 100, 300, 200))), "75 % counts as covered");
        assertTrue(WindowOcclusion.isCovered(WINDOW, List.of(new Rect(100, 100, 200, 200), new Rect(300, 100, 200, 100),
                new Rect(300, 200, 100, 100))), "several windows together");
    }
}
