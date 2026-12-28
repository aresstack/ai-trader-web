package demo.ui.fx;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The program name in the title bar is shown whole or not at all. */
class TitleBackdropTest {
    private static final double X = 700, WIDTH = 60, GAP = MainWindow.TITLE_CLEARANCE;

    @Test void shownWhileBothSidesAreClear() {
        assertTrue(MainWindow.titleFits(X, WIDTH, 300, 1300));
        assertTrue(MainWindow.titleFits(X, WIDTH, X - GAP, X + WIDTH + GAP));
    }

    @Test void hiddenBeforeTheTabsTouchIt() {
        assertFalse(MainWindow.titleFits(X, WIDTH, X - GAP + 1, 1300));
        assertFalse(MainWindow.titleFits(X, WIDTH, X + 20, 1300));
        assertFalse(MainWindow.titleFits(X, WIDTH, X + WIDTH + 200, 1300));
    }

    @Test void hiddenBeforeTheRightControlsTouchIt() {
        assertFalse(MainWindow.titleFits(X, WIDTH, 300, X + WIDTH + GAP - 1));
        assertFalse(MainWindow.titleFits(X, WIDTH, 300, X + 10));
    }
}
