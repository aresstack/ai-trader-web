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

    @Test void theSearchMayTakeWhatTheNamesOfTheTabsLeave() {
        assertEquals(640, widestSearch(1400, 760));
        assertEquals(USUAL - 30, widestSearch(760 + USUAL - 30, 760), "names go before its usual width");
    }

    @Test void itNeverGetsNarrowerThanItsLeast() {
        assertEquals(LEAST, widestSearch(800, 760));
        assertEquals(LEAST, widestSearch(-40, 760), "a window without a size yet");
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
