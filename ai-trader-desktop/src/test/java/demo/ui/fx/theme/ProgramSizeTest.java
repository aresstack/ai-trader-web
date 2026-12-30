package demo.ui.fx.theme;

import demo.ui.fx.settings.MemoryPreferences;
import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** How large the program is drawn: on top of the system's own size, and never larger than a screen has room for. */
class ProgramSizeTest {
    static {
        MemoryPreferences.use();
    }

    /** A common notebook and a common desk screen, as large as they are at the usual size. */
    private static final Rectangle2D NOTEBOOK = new Rectangle2D(0, 0, 1366, 768), DESK = new Rectangle2D(0, 0, 1920, 1080);

    @Test void theSizeIsOnTopOfWhatTheSystemAsksFor() {
        assertEquals(1.5, ProgramSize.systemScale(null, 1.5, 1), "the system is asked first");
        assertEquals(1.25, ProgramSize.systemScale(null, 0, 1.25), "where it cannot be asked, the last run says it");
        assertEquals(2, ProgramSize.systemScale("2.0", 1.5, 1.25), "a scale given at the start stands for the system's");
        assertEquals(1.5, ProgramSize.systemScale("150%", 1.5, 1), "only a plain number is one");
        assertEquals(1, ProgramSize.systemScale(null, 0, 0));
    }

    @Test void aSizeNeedsRoomOnTheScreen() {
        assertTrue(ProgramSize.fits(125, 100, NOTEBOOK));
        assertFalse(ProgramSize.fits(150, 100, NOTEBOOK));
        assertTrue(ProgramSize.fits(175, 100, DESK));
        assertFalse(ProgramSize.fits(200, 100, DESK));
        // The same notebook while everything is drawn at 110 %: it shows less then.
        Rectangle2D enlarged = new Rectangle2D(0, 0, 1366 / 1.1, 768 / 1.1);
        assertTrue(ProgramSize.fits(125, 110, enlarged));
        assertFalse(ProgramSize.fits(150, 110, enlarged));
        Rectangle2D tiny = new Rectangle2D(0, 0, 640, 400);
        assertTrue(ProgramSize.fits(100, 100, tiny), "the usual size is always there");
        assertFalse(ProgramSize.fits(110, 100, tiny));
    }

    @Test void aSizeWithoutRoomIsMadeSmallerForTheNextStart() {
        // Chosen on a large screen, started on a small one: 200 % of the notebook.
        Rectangle2D notebook = new Rectangle2D(0, 0, 683, 384);
        assertEquals(125, ProgramSize.nextTime(200, List.of(notebook)));
        assertEquals(200, ProgramSize.nextTime(200, List.of(notebook, new Rectangle2D(683, 0, 1280, 720))), "another screen has room");
        assertEquals(80, ProgramSize.nextTime(80, List.of(notebook)), "small is never too large");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.WINDOWS})
    void theChosenSizeIsHandedToJavaFx() {
        String property = OS.WINDOWS.isCurrentOs() ? "glass.win.uiScale" : "glass.gtk.uiScale";
        String before = System.getProperty(property);
        try {
            System.clearProperty(property);
            ProgramSize.begin(() -> 1.5);
            assertNull(System.getProperty(property), "at the usual size each screen keeps the scale the system gives it");
            assertEquals(100, ProgramSize.running());

            ProgramSize.choose(125);
            assertEquals(100, ProgramSize.running(), "the present run stays as it is");
            ProgramSize.begin(() -> 1.5);
            assertEquals(1.875, Double.parseDouble(System.getProperty(property)));
            assertEquals(125, ProgramSize.running());
            assertThrows(IllegalArgumentException.class, () -> ProgramSize.choose(1000));
            assertEquals(125, ProgramSize.chosen());
        } finally {
            if (before == null) System.clearProperty(property);
            else System.setProperty(property, before);
        }
    }
}
