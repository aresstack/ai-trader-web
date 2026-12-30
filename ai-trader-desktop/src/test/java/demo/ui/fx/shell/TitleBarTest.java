package demo.ui.fx.shell;

import org.junit.jupiter.api.Test;

import static demo.ui.fx.shell.TitleBar.widestSearch;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How tabs and search share the title bar, and when the program name shows. */
class TitleBarTest {
    private static final double X = 700, WIDTH = 60, GAP = TitleBar.TITLE_CLEARANCE;
    private static final double USUAL = SearchFieldWidth.DEFAULT_RESTING, LEAST = SearchFieldWidth.LEAST;

    @Test void theSearchMayTakeWhatTheTabsDoNotKeep() {
        assertEquals(640, widestSearch(1400, 760, 560));
    }

    @Test void itsUsualWidthGoesBeforeAShortNameOnEveryTab() {
        assertEquals(USUAL, widestSearch(800, 760, 560));
        assertEquals(USUAL, widestSearch(560 + USUAL, 760, 560));
    }

    @Test void theLeastOfTheTabsGoesBeforeTheUsualWidth() {
        assertEquals(USUAL - 30, widestSearch(560 + USUAL - 30, 760, 560));
    }

    @Test void itNeverGetsNarrowerThanItsLeast() {
        assertEquals(LEAST, widestSearch(500, 760, 560));
        assertEquals(LEAST, widestSearch(-40, 760, 560), "a window without a size yet");
    }

    @Test void theNameShowsWhileBothSidesAreClear() {
        assertTrue(TitleBar.titleFits(X, WIDTH, 300, 1300));
        assertTrue(TitleBar.titleFits(X, WIDTH, X - GAP, X + WIDTH + GAP));
    }

    @Test void theNameHidesBeforeTheTabsTouchIt() {
        assertFalse(TitleBar.titleFits(X, WIDTH, X - GAP + 1, 1300));
        assertFalse(TitleBar.titleFits(X, WIDTH, X + 20, 1300));
        assertFalse(TitleBar.titleFits(X, WIDTH, X + WIDTH + 200, 1300));
    }

    @Test void theNameHidesBeforeTheSearchTouchesIt() {
        assertFalse(TitleBar.titleFits(X, WIDTH, 300, X + WIDTH + GAP - 1));
        assertFalse(TitleBar.titleFits(X, WIDTH, 300, X + 10));
    }
}
